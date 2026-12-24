package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.util.TargetingUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;
import java.util.*;

public final class Yasuo extends BaseChampion implements fr.lolmc.champion.base.StatefulChampion {
    public Yasuo() {
        super("yasuo", "Yasuo", ChampionRole.MID,
            new ChampionStats(590,60,0,32,32,0.697,0,345,1.75,6.5));
        getStats().setGrowthStats(110,2.5,4.6,2.05,0.035,0.9);
        setLolAttackRange(175); // stats LoL (wiki)
    }
    @Override protected void registerAbilities() {
        setAbility(0,new AA()); setAbility(1,new Q());
        setAbility(2,new W()); setAbility(3,new E()); setAbility(4,new R());
        initSystems(6.5, ResourceSystem.ResourceType.FLOW, 100, 0, 0, 0);
        // Passif Voie du Vagabond : double la chance de critique des objets (plafonnée à 100 %)
        getStats().setCritChanceMultiplier(2.0);
        // Ses critiques font 95 % des dégâts critiques normaux (190 % au lieu de 200 %, wiki)
        getStats().setCritDamageScale(0.95);
    }

    public static final Map<UUID,Integer> qCasts=new java.util.concurrent.ConcurrentHashMap<>();
    // Dernier Souffle : 15 s pendant lesquelles ses critiques ignorent 60 % de l'armure bonus
    private static final Map<UUID,Long> lastBreathUntil=new java.util.concurrent.ConcurrentHashMap<>();
    // Fin du bond de Lame Déferlante : un Q lancé pendant ce temps frappe en cercle (E-Q)
    private static final Map<UUID,Long> eDashUntil=new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Critiques sous Dernier Souffle (wiki) : ignorent 60 % de l'armure bonus de la cible. Modélisé
     * en augmentant le coup avant la réduction par l'armure. Avant : 60 % de pénétration de l'armure
     * totale, sur toutes ses attaques et ses sorts.
     */
    @Override public double basicAttackDamage(Player attacker, org.bukkit.entity.LivingEntity target, double ad, boolean crit) {
        double dmg = super.basicAttackDamage(attacker, target, ad, crit);
        if (!crit || lastBreathUntil.getOrDefault(attacker.getUniqueId(), 0L) <= System.currentTimeMillis()) return dmg;
        var cm = LolPlugin.getInstance().getChampionManager();
        if (!(target instanceof Player tp) || !cm.hasChampion(tp)) return dmg;
        var ts = cm.getChampion(tp).getStats();
        double armor = ts.getFinalArmor(), ignored = Math.max(0, ts.getBonusArmor()) * 0.60;
        if (armor <= 0 || ignored <= 0) return dmg;
        return dmg * (100.0 + armor) / (100.0 + Math.max(0, armor - ignored));
    }
    // Les charges de Tempête d'Acier se perdent 6 s après la dernière (wiki ; avant : jamais)
    private static final Map<UUID,Long> qStackUntil=new java.util.concurrent.ConcurrentHashMap<>();

    // ── Mur du Vent : segment au sol qui détruit les projectiles ennemis (skillshots, AA à distance) ──
    private record WindWall(fr.lolmc.team.TeamManager.Team team, org.bukkit.World world,
                            double cx, double cy, double cz, double ax, double az, double half, long until) {}
    private static final List<WindWall> walls = new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * Un projectile du lanceur allant de {@code from} à {@code to} traverse-t-il un Mur du Vent
     * ennemi ? (intersection de segments sur le plan horizontal, hauteur du mur ~4 blocs)
     */
    public static boolean blocksProjectile(Player caster, Location from, Location to) {
        if (fr.lolmc.champion.kit.ProjectileBlock.blocks(caster, to)) return true;
        if (walls.isEmpty()) return false;
        long now = System.currentTimeMillis();
        walls.removeIf(w -> w.until() < now);
        var team = LolPlugin.getInstance().getTeamManager().getTeam(caster);
        for (WindWall w : walls) {
            if (w.team() == team || !w.world().equals(from.getWorld())) continue;
            double px = from.getX(), pz = from.getZ(), rx = to.getX() - px, rz = to.getZ() - pz;
            double qx = w.cx() - w.ax() * w.half(), qz = w.cz() - w.az() * w.half();
            double sx = w.ax() * 2 * w.half(), sz = w.az() * 2 * w.half();
            double denom = rx * sz - rz * sx;
            if (Math.abs(denom) < 1e-9) continue;
            double tt = ((qx - px) * sz - (qz - pz) * sx) / denom;
            double uu = ((qx - px) * rz - (qz - pz) * rx) / denom;
            if (tt < 0 || tt > 1 || uu < 0 || uu > 1) continue;
            double y = from.getY() + tt * (to.getY() - from.getY());
            if (y < w.cy() - 1 || y > w.cy() + 4) continue;
            fr.lolmc.util.VisualEffectUtil.impact(from.getWorld(),
                    new Location(from.getWorld(), px + rx * tt, y, pz + rz * tt), Material.WHITE_STAINED_GLASS, 0.3f, 4L);
            return true;
        }
        return false;
    }
    // E : chaque cible ne peut être traversée qu'une fois par 10/9/8/7/6 s (LoL)
    private static final Map<String,Long> eLockout=new java.util.concurrent.ConcurrentHashMap<>();
    /** Reinitialise l'etat de ce joueur (fin de partie / deconnexion). */
    @Override public void resetState(UUID id){ qCasts.remove(id); qStackUntil.remove(id); eStacks.remove(id); eLastCast.remove(id); lastBreathUntil.remove(id); eDashUntil.remove(id); }
    @Override public void resetAllState(){ qCasts.clear(); eStacks.clear(); eLastCast.clear(); walls.clear(); eLockout.clear(); lastBreathUntil.clear(); eDashUntil.clear(); }

    // Passif Voie du Vagabond : au double crit chance passif (déjà configuré via ChampionStats)
    // Voie du vagabond (données du jeu) : chaque 1 % de chances de critique au-delà de 100 % donne 0.5 AD
    private double critToAD = 0;
    public static void tickWindShield(org.bukkit.entity.Player p, fr.lolmc.champion.base.BaseChampion champ) {
        if (champ instanceof Yasuo y) {
            double want = Math.max(0, y.getStats().getUncappedCritChance() - 1.0) * 100 * 0.5;
            if (Math.abs(want - y.critToAD) > 1e-6) { y.getStats().addBonusAD(want - y.critToAD); y.critToAD = want; }
        }
    }
    /** Flux plein : le bouclier se lève au premier coup d'un champion ou d'un monstre, et tient 1 s (wiki). */
    @Override public double incomingMultiplier(Player self, Player attacker, fr.lolmc.util.DamageUtil.Type type, boolean ability) {
        if (getResourceSystem().getCurrent() >= getResourceSystem().getMax()
                && (attacker != null || monsterNear(self))) windShield(self, this);
        return 1;
    }
    /** Un coup sans joueur vient d'un sbire, d'une tourelle ou d'un monstre : seuls les monstres comptent. */
    private static boolean monsterNear(Player p) {
        for (var e : p.getWorld().getNearbyLivingEntities(p.getLocation(), 8)) if (Kit.isMonster(e)) return true;
        return false;
    }
    private static void windShield(Player p, BaseChampion champ) {
        var res = champ.getResourceSystem();
        if (res.getType() == fr.lolmc.stats.ResourceSystem.ResourceType.FLOW
                && res.getCurrent() >= res.getMax()) {
            int lvl = champ.getLevelSystem().getLevel();
            // 125 → 600 du niveau 1 au 18 (données du jeu ; 674 est la valeur du niveau 20)
            int n = Math.max(0, Math.min(17, lvl - 1)); // courbe de croissance des stats (données du jeu)
            double shield = 125 + (600 - 125) * n * (0.7025 + 0.0175 * n) / 17.0;
            res.setCurrent(0);
            Kit.shield(p, p, shield, 20);
            Fx.shield(p, Material.WHITE_STAINED_GLASS, 20);
            p.sendActionBar(net.kyori.adventure.text.Component.text(
                "💨 Bouclier de Vent! +" + (int)shield, net.kyori.adventure.text.format.NamedTextColor.WHITE));
        }
    }

    static class AA extends BasicAttackAbility {
        AA(){super("yasuo",Material.IRON_SWORD,2.5f,DamageType.PHYSICAL);}
    }

    /** Tornade : anneaux de vent de plus en plus larges vers le haut. */
    private static List<Fx.Part> whirlwind() {
        List<Fx.Part> l=new ArrayList<>();
        for(int i=0;i<16;i++){
            double k=i/16.0, a=i*1.9, r=0.25+1.1*k;
            l.add(new Fx.Part(i%3==0?Material.LIGHT_GRAY_STAINED_GLASS:Material.WHITE_STAINED_GLASS,
                    Math.cos(a)*r, 0.15+3.4*k, Math.sin(a)*r, 0.5+0.9*k, 0.2, 0.5+0.9*k));
        }
        l.add(new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 1.2, 0, 0.5, 2.4, 0.5));
        return l;
    }

    static class Q extends BaseAbility {
        // Lame prête : objet affiché tant que les 2 charges tiennent
        private final List<org.bukkit.entity.Display> ready=new ArrayList<>();
        private void stacked(Player c, int n){
            qCasts.put(c.getUniqueId(), n);
            qStackUntil.put(c.getUniqueId(), System.currentTimeMillis()+6000L);
            Fx.clear(ready);
            if(n>=2) ready.addAll(Fx.itemOn(c, Material.WIND_CHARGE, 2.7, 0.7, 120));
        }
        Q(){super("q_yasuo","Tempête d'Acier",Material.BLAZE_POWDER,AbilitySlot.Q,
            new double[]{4,4,4,4,4},20,6,DamageType.PHYSICAL);
            resourceCost = 0;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : la recharge de 4 s baisse de 1 % par 1.67 % de vitesse d'attaque bonus, jusqu'à
            // 1.33 s (avant : 4 s fixes)
            setDynamicCooldown(4.0*(1.0-Math.min(0.6667, Math.max(0, s.getBonusAttackSpeedRatio())/1.67)));
            // 2 coups touchés → le 3e Q est une tornade (avant : chaque lancer, même raté, comptait)
            int qStacks=qStackUntil.getOrDefault(c.getUniqueId(),0L)>System.currentTimeMillis()
                    ? qCasts.getOrDefault(c.getUniqueId(),0) : 0;
            // LoL : coup d'estoc en ligne. 20/45/70/95/120 + 100% AD (peut critiquer)
            double[] base=fr.lolmc.util.Balance.base("q_yasuo",new double[]{20,45,70,95,120});
            // Peut critiquer : 105 % AD × dégâts critiques (données du jeu)
            double adPart=s.getFinalAD()*fr.lolmc.util.Balance.ratio("q_yasuo","ad",1.05);
            if(Math.random()<s.getFinalCritChance()) adPart*=s.getFinalCritDamage();
            double dmg=base[getLevel()-1]+adPart;
            boolean tornado = qStacks>=2;
            if(tornado) Fx.clear(ready);
            // E-Q (wiki) : un Q lancé pendant le bond de Lame Déferlante frappe en cercle autour de
            // Yasuo à l'arrivée ; avec 2 charges, il projette les ennemis touchés en l'air. Manquait.
            if(eDashUntil.getOrDefault(c.getUniqueId(),0L)>System.currentTimeMillis()){
                // Le coup part à la fin du bond, là où Yasuo s'arrête
                int left=(int)Math.ceil((eDashUntil.remove(c.getUniqueId())-System.currentTimeMillis())/50.0);
                if(tornado) qCasts.put(c.getUniqueId(),0);
                Kit.later(left, () -> {
                if(!Kit.alive(c)||!Kit.hasChampion(c)) return;
                var ccQ = LolPlugin.getInstance().getCCManager();
                var around = TargetingUtil.enemiesAround(c, 2.6); // rayon 215 + rayons des unités
                for(var __t : around){
                    TargetingUtil.dealDamage(c, __t, dmg, TargetingUtil.DmgType.PHYSICAL);
                    if(tornado && ccQ!=null) ccQ.setAirborne(__t, 18); // projeté 0.9 s
                }
                if(!tornado&&!around.isEmpty()) stacked(c, Math.min(2, qStacks+1));
                Fx.slash(c, 2.6, 360, Material.WHITE_STAINED_GLASS);
                if(tornado) Fx.tornado(c.getLocation(), 2.2, 3, Material.WHITE_STAINED_GLASS, 14);
                c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.9f);
                });
                return;
            }
            // Incantation : 0,35 s, réduite par la vitesse d'attaque jusqu'à 0,175 s (0,28 s pour la
            // tornade) ; Yasuo est cloué sur place et la direction est fixée au lancer
            double haste=Math.max(0, s.getBonusAttackSpeedRatio())/1.67;
            int wait=(int)Math.round(7*(1-Math.min(tornado?0.2:0.5, haste)));
            final Vector dir=Kit.facing(c);
            Kit.slow(c, 0.95, wait);
            if(tornado) qCasts.put(c.getUniqueId(),0);
            Kit.later(wait, () -> {
            if(!Kit.alive(c)||!Kit.hasChampion(c)) return;
            if(tornado){
                // Tornade : skillshot plus long qui projette en l'air
                // Projectile réel : tornade de 1150 unités à 1200/s qui traverse
                var ccQ = LolPlugin.getInstance().getCCManager();
                final Location from=c.getLocation();
                final Fx.Model wind=Fx.model(from, 0, 0.4, 22, whirlwind());
                Kit.repeat(0,1,20,i->{ // 0,6 bloc par tick, comme le projectile
                    if(!wind.alive()) return;
                    wind.move(from.clone().add(dir.clone().multiply(Math.min(11, 0.6*(i+1)))));
                    if(i%2==0) wind.pose(75*(i/2+1), 0, Math.min(1, 0.6+0.1*i), 2);
                });
                Kit.shotFrom(c, from.clone().add(0,0.6,0), dir, 11.0, 1.5, 12.0, true, null, null, // 1100 unités
                        __t -> {
                            TargetingUtil.dealDamage(c, __t, dmg, TargetingUtil.DmgType.PHYSICAL);
                            if(ccQ!=null) ccQ.setAirborne(__t, 18); // projeté 0.9 s (wiki)
                            if(__t instanceof Player __p)__p.sendActionBar(Component.text("🌪 TORNADE Yasuo!",NamedTextColor.YELLOW));
                        }, (hits, at) -> wind.remove());
                c.getWorld().playSound(c.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 1.2f);
            } else {
                // Estoc en ligne droite
                var hits=Kit.inLine(c, c.getLocation(), dir, 4.5, 0.5); // 450 unités
                Location hand=c.getLocation().add(0,1.1,0);
                Fx.thrust(hand, dir, 4.5, 1.0, Material.WHITE_STAINED_GLASS);
                Fx.thrust(hand, dir, 4.5, 0.25, Material.IRON_BLOCK);
                for(var __t : hits) TargetingUtil.dealDamage(c, __t, dmg, TargetingUtil.DmgType.PHYSICAL);
                if(!hits.isEmpty()) stacked(c, Math.min(2, qStacks+1));
                c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.1f);
            }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("q_yasuo",new double[]{20,45,70,95,120});
            return String.format("%.0f dégâts en ligne (+100%%AD). 2 stacks = tornade qui projette.",base[getLevel()-1]+s.getFinalAD());
        }
    }

    static class W extends BaseAbility {
        W(){super("w_yasuo","Mur du Vent",Material.WHITE_WOOL,AbilitySlot.W,
            new double[]{25,23,21,19,17},0,6,DamageType.TRUE);
            resourceCost = 0;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Mur perpendiculaire au regard, 2 blocs devant, largeur 3.2-5.2 blocs (320-520 unités),
            // 4 s. Avant : simple potion de Résistance, aucun projectile bloqué.
            Location base=c.getLocation();
            org.bukkit.util.Vector fwd=base.getDirection().setY(0);
            if(fwd.lengthSquared()<1e-6) fwd=new org.bukkit.util.Vector(1,0,0);
            fwd.normalize();
            // Données du jeu : le mur part de Yasuo à 850 unités/s et ralentit de 1200 unités/s²
            // (10 unités/s minimum), sur 450 unités au plus ; il dure 4 s
            final Location origin=base.clone();
            final org.bukkit.util.Vector ffwd=fwd.clone();
            double[] widths={3.2,3.9,4.6,5.3,6.0}; // 320-600 unités (wiki)
            final double half=widths[getLevel()-1]/2.0;
            final double ax=-fwd.getZ(), az=fwd.getX();
            final var team=LolPlugin.getInstance().getTeamManager().getTeam(c);
            final long until=System.currentTimeMillis()+4000L;
            // Rideau de vent de la largeur exacte du mur, haut de 4 blocs, déplacé avec lui
            List<Fx.Part> veil=new ArrayList<>();
            int cols=(int)Math.ceil(2*half/0.62);
            for(int i=0;i<cols;i++){
                double x=-half+(i+0.5)*2*half/cols, z=i%2==0?0.12:-0.12, up=0.15*(i%3);
                veil.add(new Fx.Part(Material.WHITE_STAINED_GLASS, x, 1.0+up, z, 2*half/cols+0.06, 1.9, 0.14));
                veil.add(new Fx.Part(i%2==0?Material.LIGHT_GRAY_STAINED_GLASS:Material.WHITE_STAINED_GLASS, x, 2.9+up, -z, 2*half/cols+0.06, 1.8, 0.1));
            }
            veil.add(new Fx.Part(Material.QUARTZ_BLOCK, 0, 0.06, 0, 2*half, 0.1, 0.22));
            final double yaw=base.getYaw();
            final Fx.Model curtain=Fx.model(origin, yaw, 0.15, 80, veil);
            new BukkitRunnable(){ int n=0; double dist=0; WindWall cur=null;
                @Override public void run(){
                    if(cur!=null) walls.remove(cur);
                    if(n++>=80){cancel();return;}
                    double v=Math.max(10, 850-1200*(n/20.0)); // unités/s
                    dist=Math.min(450, dist+v/20.0);
                    Location center=origin.clone().add(ffwd.clone().multiply(dist/100.0));
                    cur=new WindWall(team, origin.getWorld(), center.getX(), center.getY(), center.getZ(), ax, az, half, until);
                    walls.add(cur);
                    curtain.move(center);
                    if(n==2) curtain.pose(yaw, 0, 1, 3);
                    else if(n>=6&&n%6==0) curtain.pose(yaw, n%12==0?5:-5, 1, 6); // il ondule
                }}.runTaskTimer(LolPlugin.getInstance(),0L,1L);
            c.sendActionBar(Component.text("💨 Mur du Vent 4s!",NamedTextColor.WHITE));
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PHANTOM_FLAP, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s){return "Mur devant toi : détruit les projectiles ennemis (sorts et attaques à distance) 4s.";}
    }

    // Stacks de dégâts E (Lame Déferlante) par joueur
    public static final Map<UUID,Integer> eStacks=new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<UUID,Long> eLastCast=new java.util.concurrent.ConcurrentHashMap<>();

    static class E extends BaseAbility {
        E(){super("e_yasuo","Lame Déferlante",Material.FEATHER,AbilitySlot.E,
            new double[]{0.5,0.4,0.3,0.2,0.1},5,0,DamageType.MAGICAL);
            resourceCost = 0;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // LoL : dash à travers la cible, dégâts magiques + 25% par stack (max 4 = +100%)
            org.bukkit.entity.LivingEntity tgt = (t!=null && TargetingUtil.isEnemy(c,t))?t:TargetingUtil.getTargetedEnemy(c,5.4); if(tgt==null){cancelCast();c.sendActionBar(Component.text("🍃 Aucune cible",NamedTextColor.GRAY));return;}
            // Une même cible ne peut être traversée qu'une fois par 10/9/8/7/6 s (avant : E à volonté)
            String lockKey=c.getUniqueId()+":"+tgt.getUniqueId();
            if(eLockout.getOrDefault(lockKey,0L)>System.currentTimeMillis()){
                c.sendActionBar(Component.text("🍃 Cible déjà traversée récemment",NamedTextColor.GRAY));
                cancelCast(); return;
            }
            double[] lockSec={10,9,8,7,6};
            eLockout.put(lockKey, System.currentTimeMillis()+(long)(lockSec[getLevel()-1]*1000));
            int stacks=Math.min(eStacks.getOrDefault(c.getUniqueId(),0),4);
            double[] base=fr.lolmc.util.Balance.base("e_yasuo",new double[]{70,85,100,115,130});
            double dmg=(base[getLevel()-1]+s.getBonusAD()*0.20+s.getFinalAP()*0.60)*(1.0+0.25*stacks); // AD bonus (wiki)
            // Wiki : ruée d'une distance fixe (475) vers et à travers la cible, à 750 + 60 % de la vitesse
            Vector dirE=tgt.getLocation().toVector().subtract(c.getLocation().toVector()).setY(0);
            if(dirE.lengthSquared()<1e-6) dirE=c.getLocation().getDirection().setY(0);
            dirE.normalize();
            double dashSpeed=750+0.6*s.getFinalMovementSpeed();
            dashToward(c, c.getLocation().add(dirE.multiply(4.75)), dashSpeed, null);
            TargetingUtil.dealDamage(c, tgt, dmg, TargetingUtil.DmgType.MAGICAL);
            eStacks.merge(c.getUniqueId(),1,Integer::sum);
            // Reset des stacks 5 s après le DERNIER E (avant : le reset du 1er E effaçait les suivants)
            final long castAt=System.currentTimeMillis();
            eLastCast.put(c.getUniqueId(), castAt);
            new BukkitRunnable(){@Override public void run(){
                if(eLastCast.getOrDefault(c.getUniqueId(),0L)==castAt) eStacks.put(c.getUniqueId(),0);
            }}.runTaskLater(LolPlugin.getInstance(),100L); // 5 s (wiki)
            int dashTicks=(int)Math.ceil(475/dashSpeed*20);
            Fx.trail(c, Material.WHITE_STAINED_GLASS, dashTicks+1);
            Fx.cut(tgt, Material.WHITE_STAINED_GLASS, 2);
            // Plume au-dessus de la cible : elle ne peut pas être retraversée tant qu'elle est là
            if(Kit.alive(tgt)) Fx.itemOn(tgt, Material.FEATHER, 2.6, 0.45, (int)(lockSec[getLevel()-1]*20));
            eDashUntil.put(c.getUniqueId(), System.currentTimeMillis()+(long)(475/dashSpeed*1000)+50L); // Q pendant la ruée : E-Q
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("e_yasuo",new double[]{70,85,100,115,130});
            return String.format("Dash à travers la cible: %.0f dégâts (+20%%AD bonus +60%%AP, +25%%/stack max +100%%).",base[getLevel()-1]+s.getBonusAD()*0.20+s.getFinalAP()*0.60);
        }
    }

    static class R extends BaseAbility {
        R(){super("r_yasuo","Dernier Souffle",Material.ELYTRA,AbilitySlot.R,
            new double[]{70,50,30},5,4,DamageType.PHYSICAL);
            resourceCost = 0;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // LoL : se TP sur un ennemi (idéalement aérien), dégâts + maintient en l'air
            // Wiki : Dernier Souffle ne vise qu'un ennemi PROJETÉ EN L'AIR à moins de 1400 unités
            // (avant : n'importe quelle cible)
            var cc = LolPlugin.getInstance().getCCManager();
            org.bukkit.entity.LivingEntity tgt = null;
            if (t != null && TargetingUtil.isEnemy(c, t) && cc != null && cc.isAirborne(t.getUniqueId())) tgt = t;
            if (tgt == null) {
                var aimed = TargetingUtil.getTargetedEnemy(c, 14.0);
                if (aimed != null && cc != null && cc.isAirborne(aimed.getUniqueId())) tgt = aimed;
            }
            if (tgt == null && cc != null) {
                double best = 14.0 * 14.0;
                for (var e : TargetingUtil.enemiesAround(c, 14.0)) {
                    if (!cc.isAirborne(e.getUniqueId())) continue;
                    double d = e.getLocation().distanceSquared(c.getLocation());
                    if (d < best) { best = d; tgt = e; }
                }
            }
            if(tgt==null){cancelCast();c.sendActionBar(Component.text("⚔ Aucun ennemi projeté en l'air",NamedTextColor.GRAY));return;}
            // Dash sur la cible
            dashTo(c, tgt, -1.0);
            double[] base=fr.lolmc.util.Balance.base("r_yasuo",new double[]{200,350,500});
            int r=Math.min(getLevel()-1,2);
            double dmg=base[r]+s.getBonusAD()*fr.lolmc.util.Balance.ratio("r_yasuo","ad",1.5); // AD bonus (wiki)
            // Frappe tous les ennemis projetés en l'air autour de la cible (rayon 400) et les y maintient
            for(var __t : TargetingUtil.entitiesInRadius(c, tgt.getLocation(), 4.0)){
                if (cc != null && !cc.isAirborne(__t.getUniqueId()) && !__t.equals(tgt)) continue;
                TargetingUtil.dealDamage(c, __t, dmg, TargetingUtil.DmgType.PHYSICAL);
                if (cc != null) cc.setAirborne(__t, 20); // 1 s en l'air (wiki)
                if(__t instanceof Player __p)
                    __p.sendActionBar(Component.text("⚔ DERNIER SOUFFLE! Propulsé!",NamedTextColor.DARK_GRAY));
            }

            // Flow max + crits ignorent 60% armure pendant 15s (LoL)
            var cm=LolPlugin.getInstance().getChampionManager();
            if(cm.hasChampion(c)){
                var champ=cm.getChampion(c);
                if(champ.getResourceSystem()!=null) champ.getResourceSystem().setCurrent(champ.getResourceSystem().getMax());
                lastBreathUntil.put(c.getUniqueId(), System.currentTimeMillis()+15_000L);
            }
            // 1 s de coups dans les airs, puis une lame de vent géante cloue tout le monde au sol
            final Location spot=tgt.getLocation();
            final Vector side=Kit.facing(c);
            Kit.ring(spot, 4, Material.WHITE_STAINED_GLASS, 20);
            Kit.repeat(1,4,4,i->{
                if(!Kit.alive(c)) return;
                Fx.slash(spot.clone().add(0,1.0+0.5*(i%3),0), side.clone().rotateAroundY(i*2.1), 2.8, 170,
                        i%2==0?Material.WHITE_STAINED_GLASS:Material.LIGHT_GRAY_STAINED_GLASS);
                spot.getWorld().playSound(spot, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.2f+0.15f*i);
            });
            final Fx.Model blade=Fx.model(spot.clone().add(0,7,0), c.getLocation().getYaw(), 0.2, 30, List.of(
                    new Fx.Part(Material.IRON_BLOCK,0,1.9,0,0.45,3.2,0.1), new Fx.Part(Material.WHITE_STAINED_GLASS,0,1.8,0,0.8,3.5,0.25),
                    new Fx.Part(Material.IRON_BLOCK,0.06,0.2,0,0.25,0.5,0.08), new Fx.Part(Material.GOLD_BLOCK,0,3.6,0,0.75,0.12,0.4),
                    new Fx.Part(Material.BLUE_CONCRETE,0,4.2,0,0.2,1.1,0.2), new Fx.Part(Material.WHITE_CONCRETE,0,4.2,0,0.23,0.2,0.23)));
            final double by=c.getLocation().getYaw();
            Kit.later(3, () -> blade.pose(by,0,1.2,6));
            Kit.repeat(15,1,5,i -> blade.move(spot.clone().add(0,7*(1-(i+1)/5.0)-0.3,0)));
            Kit.later(20, () -> {
                Fx.wave(spot, 4, Material.WHITE_STAINED_GLASS, 9);
                Fx.scatter(spot, 3.5, Material.LIGHT_GRAY_CONCRETE, 12);
                for(int i=0;i<3;i++) Fx.crack(spot, side.clone().rotateAroundY(i*2.09), 3, Material.STONE, 8);
                spot.getWorld().playSound(spot, Sound.ENTITY_GENERIC_EXPLODE, 0.9f, 1.4f);
            });
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.5f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("r_yasuo",new double[]{200,350,500});int r=Math.min(getLevel()-1,2);
            return String.format("Sur un ennemi projeté en l'air: %.0f dégâts (+150%%AD bonus) + maintient en l'air 1s.",base[r]+s.getBonusAD()*fr.lolmc.util.Balance.ratio("r_yasuo","ad",1.5));
        }
    }
}