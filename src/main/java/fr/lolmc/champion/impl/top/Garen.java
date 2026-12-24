package fr.lolmc.champion.impl.top;

import java.util.List;
import java.util.ArrayList;
import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.util.TargetingUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

public final class Garen extends BaseChampion {
    public Garen() {
        super("garen", "Garen", ChampionRole.TOP,
            new ChampionStats(690,69,0,38,32,0.625,0,340,1.75,8));
        getStats().setGrowthStats(98,4.5,4.2,1.55,0.0365,0.5);
        setLolAttackRange(175); // stats LoL (wiki)
    }
    @Override protected void registerAbilities() {
        setAbility(0,new AA()); setAbility(1,new Q());
        setAbility(2,new W()); setAbility(3,new E()); setAbility(4,new R());
        initSystems(8, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
    }

    // Passif Persévérance (wiki) : 1.5 % → 10.1 % des PV max toutes les 5 s (selon le niveau),
    // perdu 8 s après avoir subi des dégâts. Appelé chaque seconde (avant : 1.5 %/s dès le niveau 1).
    public static void tickGarenPassive(fr.lolmc.champion.base.BaseChampion champ) {
        if (champ.getHPSystem().msSinceLastDamage() < 8000L) return;
        int lvl = champ.getLevelSystem().getLevel();
        // Données du jeu : 1.5 %, +0.2/niveau, +0.8/niveau dès 7, +0.4/niveau dès 14 (10.1 % au 18)
        double pctPer5s = (lvl <= 6 ? 1.5 + 0.2 * (lvl - 1) : lvl <= 13 ? 2.5 + 0.8 * (lvl - 6) : 8.1 + 0.4 * (lvl - 13)) / 100.0;
        champ.getHPSystem().heal(champ.getHPSystem().getMaxHP() * pctPer5s / 5.0);
    }

    // Passif de Courage (wiki) : chaque ennemi tué par Garen (champion, sbire, monstre) donne
    // +0.2 armure et +0.2 RM bonus, jusqu'à 30 (150 éliminations) ; il faut avoir appris le W
    private int courageStacks = 0;
    public static void onKill(Player killer) {
        var cm = LolPlugin.getInstance().getChampionManager();
        if (!cm.hasChampion(killer) || !(cm.getChampion(killer) instanceof Garen g)) return;
        if (g.getLevelSystem().getAbilityRank(2) <= 0 || g.courageStacks >= 150) return;
        g.courageStacks++;
        g.getStats().addBonusArmor(0.2);
        g.getStats().addBonusMR(0.2);
    }
    /** Épée tenue à bout de bras, tranche à plat, pour le tournoiement (3,25 blocs de rayon). */
    private static final List<Fx.Part> SPIN = List.of(new Fx.Part(Material.IRON_BLOCK, 0, 1, 2.1, 0.5, 0.1, 2), new Fx.Part(Material.QUARTZ_BLOCK, 0, 1, 2.1, 0.16, 0.14, 2), new Fx.Part(Material.IRON_BLOCK, 0, 1, 3.15, 0.28, 0.1, 0.25),
            new Fx.Part(Material.GOLD_BLOCK, 0, 1, 1.05, 1, 0.2, 0.18), new Fx.Part(Material.BLUE_CONCRETE, 0, 1, 0.75, 0.16, 0.16, 0.5));
    /** Épée géante de Demacia, pointe en bas. */
    private static final List<Fx.Part> JUSTICE = List.of(new Fx.Part(Material.QUARTZ_BLOCK, 0, 2, 0, 0.75, 3, 0.16), new Fx.Part(Material.GOLD_BLOCK, 0, 2.1, 0, 0.2, 2.6, 0.2), new Fx.Part(Material.QUARTZ_BLOCK, 0, 0.35, 0, 0.45, 0.4, 0.15), new Fx.Part(Material.QUARTZ_BLOCK, 0, 0.05, 0, 0.2, 0.3, 0.14),
            new Fx.Part(Material.GOLD_BLOCK, 0, 3.6, 0, 2, 0.3, 0.35), new Fx.Part(Material.GOLD_BLOCK, 0.95, 3.85, 0, 0.25, 0.4, 0.3), new Fx.Part(Material.GOLD_BLOCK, -0.95, 3.85, 0, 0.25, 0.4, 0.3), new Fx.Part(Material.BLUE_CONCRETE, 0, 4.25, 0, 0.25, 1, 0.25),
            new Fx.Part(Material.GOLD_BLOCK, 0, 4.85, 0, 0.42, 0.35, 0.42), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 2, 0, 1.15, 3.4, 0.45));

    static class AA extends BasicAttackAbility {
        AA(){super("garen",Material.IRON_SWORD,2.5f,DamageType.PHYSICAL);}
    }

    // Q — Jugement Décisif
    static class Q extends BaseAbility {
        private final List<Display> ready=new ArrayList<>(); // épée dorée tant que le coup est prêt
        Q(){super("q_garen","Jugement Décisif",Material.GOLDEN_SWORD,AbilitySlot.Q,
            new double[]{8,8,8,8,8},5,0,DamageType.PHYSICAL);
            resourceCost = 0;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : la prochaine attaque dans les 4.5 s est renforcée (remise à zéro de l'attaque) :
            // 30-150 + 150 % AD au total, silence 1.5 s. Avant : frappe immédiate de la cible visée.
            double[] base=fr.lolmc.util.Balance.base("q_garen",new double[]{30,60,90,120,150});
            final double flat=base[getLevel()-1];
            // +35 % vitesse pendant 1.4/1.95/2.5/3.05/3.6 s (wiki) ; retire les ralentissements
            double[] msDur={1.4,1.95,2.5,3.05,3.6};
            fr.lolmc.LolPlugin.getInstance().getCCManager().clearSlows(c.getUniqueId());
            c.removePotionEffect(PotionEffectType.SLOWNESS);
            fr.lolmc.LolPlugin.getInstance().getCCManager().speedPct(c, 0.35, (int)(msDur[getLevel()-1]*20));
            Fx.clear(ready);
            ready.addAll(Fx.itemOn(c, Material.GOLDEN_SWORD, 2.8, 0.9, 90));
            Fx.rise(c, Material.YELLOW_STAINED_GLASS, 8);
            Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, (int)(msDur[getLevel()-1]*20)/2);
            c.getWorld().playSound(c.getLocation(), Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 0.7f);
            fr.lolmc.champion.base.EmpoweredAttack.arm(c, 4500L, (att, tgt, normal) -> {
                Fx.clear(ready);
                double dmg=flat+s.getFinalAD()*fr.lolmc.util.Balance.ratio("q_garen","ad",1.5);
                TargetingUtil.dealDamage(att, tgt, dmg, TargetingUtil.DmgType.PHYSICAL);
                var cc = LolPlugin.getInstance().getCCManager();
                if (cc != null) cc.silence(tgt, 30);
                if(tgt instanceof Player _tp)_tp.sendActionBar(Component.text("⚠ Silence — Garen Q",NamedTextColor.RED));
                Fx.slash(att, 3, 150, Material.YELLOW_STAINED_GLASS);
                Fx.cut(tgt, Material.QUARTZ_BLOCK, 2);
                Fx.icon(tgt, Material.BARRIER, 30); // réduit au silence
                att.getWorld().playSound(att.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1f);
                return true;
            });
            c.sendActionBar(Component.text("⚔ Coup Décisif : prochaine attaque renforcée (4.5s)",NamedTextColor.GOLD));
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("q_garen",new double[]{30,60,90,120,150});
            return String.format("%.0f dégâts physiques (+150%%AD). Silence 1.5s + 35%% vitesse.",base[getLevel()-1]+s.getFinalAD()*fr.lolmc.util.Balance.ratio("q_garen","ad",1.5));
        }
    }

    // W — Courage
    static class W extends BaseAbility {
        W(){super("w_garen","Courage",Material.SHIELD,AbilitySlot.W,
            new double[]{22,19.5,17,14.5,12},0,0,DamageType.TRUE);
            resourceCost = 0;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : 25-41 % de réduction de dégâts 4 s ; bouclier 65-145 (+18 % PV bonus) et
            // 60 % de ténacité pendant 0.75 s
            double[] dr={0.25,0.29,0.33,0.37,0.41};
            double red=dr[getLevel()-1];
            s.addPercentDamageReduction(red);
            double[] shieldBase={65,85,105,125,145};
            double shield=shieldBase[getLevel()-1]+s.getBonusHP()*0.18;
            s.addShield(shield);
            s.addTenacity(0.60);
            new org.bukkit.scheduler.BukkitRunnable(){@Override public void run(){ s.addShield(-shield); s.addTenacity(-0.60); }}
                    .runTaskLater(LolPlugin.getInstance(), 15L);
            new org.bukkit.scheduler.BukkitRunnable(){@Override public void run(){ s.addPercentDamageReduction(-red); }}
                    .runTaskLater(LolPlugin.getInstance(), 80L);
            Fx.shield(c, Material.YELLOW_STAINED_GLASS, 15);
            Fx.orbit(c, Material.SHIELD, 3, 1, 80); // réduction de dégâts pendant 4 s
            c.getWorld().playSound(c.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1.2f);
            c.sendActionBar(Component.text("🛡 Courage actif!",NamedTextColor.GOLD));
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] dr={25,29,33,37,41};double[] sb={65,85,105,125,145};
            return String.format("-%.0f%% de dégâts 4s + bouclier %.0f (+18%% PV bonus) et 60%% ténacité 0.75s.",
                    dr[getLevel()-1], sb[getLevel()-1]+s.getBonusHP()*0.18);
        }
    }

    // E — Tournoiement (Jugement) : 7 frappes sur 3s, +25% au plus proche
    static class E extends BaseAbility {
        E(){super("e_garen","Jugement",Material.COMPASS,AbilitySlot.E,
            new double[]{9,8.25,7.5,6.75,6},5,4,DamageType.PHYSICAL);
            resourceCost = 0;}
        private boolean spinning=false, stop=false;
        private long since;
        @Override public void cast(Player c,ChampionStats s,Player t){
            if(spinning){ // relance : arrête le tournoiement, possible après 1 s
                if(System.currentTimeMillis()-since>=1000) stop=true;
                cancelCast();
                return;
            }
            deferCooldown(); // posée à la fin, mais comptée depuis le lancer
            spinning=true; stop=false; since=System.currentTimeMillis();
            c.sendActionBar(Component.text("⚔ Jugement!",NamedTextColor.GOLD));
            // Wiki : 4/7/10/13/16 (+40-52 % AD) par tour ; +25 % sur l'ennemi le plus proche
            double[] baseTick={4,7,10,13,16};
            double[] adRatio={0.40,0.43,0.46,0.49,0.52};
            int rank=getLevel()-1;
            double perTick=baseTick[rank]+s.getFinalAD()*adRatio[rank];
            // 7 tours (+1 par 25 % de vitesse d'attaque bonus) en 3 s exactement, chaque tour frappe
            // quand il se termine ; un champion touché 6 fois perd 25 % d'armure pendant 6 s
            final int spins=Math.min(60, 7+(int)Math.floor(Math.max(0, s.getBonusAttackSpeedRatio())/0.25));
            final java.util.Map<java.util.UUID,Integer> hitCount=new java.util.HashMap<>();
            final Fx.Model sword=Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 64, SPIN);
            final float yaw0=c.getLocation().getYaw();
            new BukkitRunnable(){
                int age=0;
                @Override public void run(){
                    if(stop || age>=60 || !Kit.alive(c) || !Kit.hasChampion(c)){
                        cancel(); sword.remove(); spinning=false;
                        triggerCooldown(c, s);
                        reduceCooldown(c, (System.currentTimeMillis()-since)/1000.0);
                        return;
                    }
                    age++;
                    sword.move(c.getLocation());
                    sword.pose(yaw0+age*360.0*spins/60, 0, 1, 1);
                    if(age%5==1) Kit.disarm(c, 7); // pas d'attaque de base en tournant
                    if(age*spins/60==(age-1)*spins/60) return;
                    var around=TargetingUtil.enemiesAround(c, 3.9); // rayon 325 + collision (65)
                    org.bukkit.entity.LivingEntity nearest=null; double nd=Double.MAX_VALUE;
                    for(var e2 : around){ double d=e2.getLocation().distanceSquared(c.getLocation()); if(d<nd){nd=d;nearest=e2;} }
                    for(var __t : around){
                        double dmg=perTick;
                        if(__t.equals(nearest)) dmg*=1.25;
                        TargetingUtil.dealDamage(c, __t, dmg, TargetingUtil.DmgType.PHYSICAL);
                        Fx.cut(__t, Material.WHITE_STAINED_GLASS, 1);
                        int n=hitCount.merge(__t.getUniqueId(), 1, Integer::sum);
                        if(n%6==0 && __t instanceof Player sp) armorShred(sp);
                    }
                    Kit.ring(c.getLocation(), 3.25, Material.LIGHT_GRAY_STAINED_GLASS, 7);
                    c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.7f, 0.9f);
                }
            }.runTaskTimer(LolPlugin.getInstance(),0L,1L);
        }
        /** Jugement : -25 % d'armure pendant 6 s (rafraîchi tous les 6 coups). */
        private static final java.util.Map<java.util.UUID, double[]> shred = new java.util.concurrent.ConcurrentHashMap<>();
        private static void armorShred(Player p) {
            var cm=LolPlugin.getInstance().getChampionManager();
            if(!cm.hasChampion(p)) return;
            var st=cm.getChampion(p).getStats();
            double[] cur=shred.get(p.getUniqueId());
            long until=System.currentTimeMillis()+6000L;
            if(cur!=null){ cur[1]=until; return; }
            double amount=Math.max(0, st.getFinalArmor())*0.25;
            st.addBonusArmor(-amount);
            double[] state={amount, until};
            shred.put(p.getUniqueId(), state);
            new BukkitRunnable(){@Override public void run(){
                if(System.currentTimeMillis()<state[1]) return;
                st.addBonusArmor(state[0]); shred.remove(p.getUniqueId()); cancel();
            }}.runTaskTimer(LolPlugin.getInstance(), 20L, 10L);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] baseTick={4,7,10,13,16};double[] adRatio={0.40,0.43,0.46,0.49,0.52};int r=getLevel()-1;
            int spins=7+(int)Math.floor(Math.max(0, s.getBonusAttackSpeedRatio())/0.25);
            double total=(baseTick[r]+s.getFinalAD()*adRatio[r])*spins;
            return String.format("%d tours sur 3s (+1 par 25%% de vitesse d'attaque bonus), total %.0f dégâts. Plus proche : +25%%. 6 coups : -25%% d'armure 6s. Relance après 1 s : arrêt.",spins,total);
        }
    }

    // R — Exécution
    static class R extends BaseAbility {
        R(){super("r_garen","Exécution",Material.NETHERITE_SWORD,AbilitySlot.R,
            new double[]{120,100,80},25,0,DamageType.TRUE);
            resourceCost = 0;}
        private boolean casting=false;
        @Override public void cast(Player c,ChampionStats s,Player t){
            if(casting){cancelCast();return;}
            // Justice Démacienne : porté plus loin (sort à distance moyenne), cible visée
            org.bukkit.entity.LivingEntity tgt = (t!=null && TargetingUtil.isEnemy(c,t))?t:TargetingUtil.getTargetedEnemy(c,5.5); if(tgt==null){cancelCast();c.sendActionBar(Component.text("☠ Aucune cible visée",NamedTextColor.GRAY));return;}
            double[] base=fr.lolmc.util.Balance.base("r_garen",new double[]{125,200,275});
            int r=Math.min(getLevel()-1,2);
            // Reveal de la cible pendant 1s (20 ticks) au début du cast
            tgt.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING,20,0,false,false));
            c.sendActionBar(Component.text("☠ Justice Démacienne en préparation...",NamedTextColor.DARK_RED));
            final org.bukkit.entity.LivingEntity ftgt=tgt; final int fr_=r;
            // Lancer de 0,435 s (9 ticks) : l'épée tombe du ciel et frappe à la fin. Cible morte, intouchable
            // ou hors de vue avant : sort annulé, sans recharge
            deferCooldown();
            casting=true;
            Kit.slow(c, 0.95, 9);
            final float yaw=c.getLocation().getYaw();
            final Fx.Model sword=Fx.model(ftgt.getLocation().add(0,7,0), yaw, 0.2, 34, JUSTICE);
            Fx.ringOn(ftgt, 1.3, Material.YELLOW_STAINED_GLASS, 9); // suit la cible
            c.getWorld().playSound(ftgt.getLocation(), Sound.ITEM_TRIDENT_THUNDER, 0.7f, 1.5f);
            Kit.later(1, () -> sword.pose(yaw, 0, 1.25, 3));
            Kit.repeat(0, 1, 9, i -> {
                if(!casting) return;
                if(!Kit.alive(c) || !Kit.alive(ftgt) || !c.getWorld().equals(ftgt.getWorld())
                        || fr.lolmc.util.Untargetable.is(ftgt) || ftgt instanceof Player seen && !c.canSee(seen)){
                    casting=false; sword.remove(); return;
                }
                double h=i<4 ? 7 : 7*(8-i)/5.0; // suspendue, puis chute jusqu'à l'impact
                sword.move(ftgt.getLocation().add(0,h,0));
                if(i<8) return;
                casting=false;
                triggerCooldown(c, s);
                var cm=LolPlugin.getInstance().getChampionManager();
                double missingHP=0;
                if((ftgt instanceof Player && cm.hasChampion((Player)ftgt))){var hp=cm.getChampion((Player)ftgt).getHPSystem();missingHP=hp.getMaxHP()-hp.getCurrentHP();}
                double[] missPct={0.25,0.30,0.35}; // wiki
                double dmg=base[fr_]+missingHP*missPct[fr_];
                Location at=ftgt.getLocation();
                Fx.explode(at, 2, Material.YELLOW_STAINED_GLASS, Material.QUARTZ_BLOCK);
                Fx.pillar(at, 0.9, 9, Material.YELLOW_STAINED_GLASS, 14);
                for(int k=0;k<4;k++) Fx.crack(at, new org.bukkit.util.Vector(1,0,0).rotateAroundY(Math.PI/2*k+0.4), 2.4, Material.GOLD_BLOCK, 12);
                at.getWorld().playSound(at, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.2f, 0.7f);
                Kit.later(14, () -> sword.pose(yaw, 0, 0.02, 5)); // l'épée reste plantée un instant
                TargetingUtil.dealDamage(c, ftgt, dmg, TargetingUtil.DmgType.TRUE);
                if(ftgt instanceof Player _tp)_tp.sendMessage(Component.text("☠ DEMACIA! Exécution de Garen!",NamedTextColor.DARK_RED));
            });
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("r_garen",new double[]{125,200,275});int r=Math.min(getLevel()-1,2);double[] mp={25,30,35};return String.format("%.0f dégâts vrais + %.0f%% des PV manquants (cast 0,435 s).",base[r],mp[r]);
        }
    }
}