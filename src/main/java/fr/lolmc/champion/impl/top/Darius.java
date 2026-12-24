package fr.lolmc.champion.impl.top;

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
import org.bukkit.util.Vector;

public final class Darius extends BaseChampion implements fr.lolmc.champion.base.StatefulChampion {
    public Darius() {
        super("darius", "Darius", ChampionRole.TOP,
            new ChampionStats(652,64,0,37,32,0.625,0,340,1.75,10));
        getStats().setGrowthStats(114,5,5.2,2.05,0.01,0.95);
        setLolAttackRange(175); // stats LoL (wiki)
    }
    // Passif du E (wiki) : 20/25/30/35/40 % de pénétration d'armure dès que le sort est appris
    private double appliedPen = 0;
    @Override public void onAbilityRanksChanged() {
        int r = getLevelSystem().getAbilityRank(3);
        double pen = r > 0 ? 0.15 + 0.05 * r : 0;
        getStats().addBonusArmorPenPercent(pen - appliedPen);
        appliedPen = pen;
    }

    @Override protected void registerAbilities() {
        setAbility(0,new AA()); setAbility(1,new Q());
        setAbility(2,new W()); setAbility(3,new E()); setAbility(4,new R());
        initSystems(10, ResourceSystem.ResourceType.MANA, 263, 58, 6.6, 0.35);
    }

    /** Hache de guerre tenue par le bout du manche, tranchant vers le bas. */
    private static final java.util.List<Fx.Part> AXE = java.util.List.of(
            new Fx.Part(Material.STRIPPED_DARK_OAK_LOG, 0, 0, 0.95, 0.16, 0.16, 2.3), new Fx.Part(Material.POLISHED_BLACKSTONE, 0, -0.4, 1.75, 0.14, 0.75, 0.75),
            new Fx.Part(Material.IRON_BLOCK, 0, -0.85, 1.75, 0.1, 0.25, 1.1), new Fx.Part(Material.POLISHED_BLACKSTONE, 0, 0.4, 1.75, 0.14, 0.5, 0.55),
            new Fx.Part(Material.IRON_BLOCK, 0, 0.7, 1.75, 0.09, 0.18, 0.75), new Fx.Part(Material.RED_CONCRETE, 0, 0, 1.3, 0.24, 0.24, 0.16),
            new Fx.Part(Material.IRON_BLOCK, 0, 0, 2.25, 0.12, 0.12, 0.4));
    private static float yaw(Vector dir) { return (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())); }

    // Passif Hémorragie (LoL) : les AA et sorts appliquent 1 stack (max 5, 5 s, rafraîchi) ; chaque
    // stack inflige 13-30 (+30 % AD bonus) dégâts physiques sur 5 s. À 5 stacks : Puissance noxienne,
    // +30-230 AD pendant 5 s, et toute nouvelle application met directement la cible à 5 stacks.
    // Avant : rien sous 5 stacks, puis remise à 0 (le R ne profitait donc jamais des 5 stacks).
    private static final java.util.Map<java.util.UUID, Integer> bleedStacks
        = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, Long> bleedExpire
        = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, org.bukkit.scheduler.BukkitTask> bleedTasks
        = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<java.util.UUID, Long> noxianMightUntil
        = new java.util.concurrent.ConcurrentHashMap<>();
    @Override public void resetState(java.util.UUID id) { bleedStacks.remove(id); bleedExpire.remove(id); noxianMightUntil.remove(id); }
    @Override public void resetAllState() {
        bleedStacks.clear(); bleedExpire.clear(); noxianMightUntil.clear();
        bleedTasks.values().forEach(t -> { if (t != null) t.cancel(); }); bleedTasks.clear();
    }

    /** Stacks d'Hémorragie actifs sur la cible (0 s'ils ont expiré). */
    public static int getBleedStacks(java.util.UUID vid) {
        Long exp = bleedExpire.get(vid);
        if (exp == null || System.currentTimeMillis() > exp) return 0;
        return bleedStacks.getOrDefault(vid, 0);
    }

    public static void applyBleed(Player darius, org.bukkit.entity.LivingEntity victim) {
        java.util.UUID vid = victim.getUniqueId();
        long now = System.currentTimeMillis();
        boolean might = noxianMightUntil.getOrDefault(darius.getUniqueId(), 0L) > now;
        int stacks = might ? 5 : Math.min(5, getBleedStacks(vid) + 1);
        bleedStacks.put(vid, stacks);
        bleedExpire.put(vid, now + 5000L);
        if (victim instanceof Player vp)
            vp.sendActionBar(net.kyori.adventure.text.Component.text(
                "🩸 Hémorragie " + stacks + "/5", net.kyori.adventure.text.format.NamedTextColor.DARK_RED));
        var cm = LolPlugin.getInstance().getChampionManager();
        int lvl = cm.hasChampion(darius) ? cm.getChampion(darius).getLevelSystem().getLevel() : 1;

        // Saignement : une seule tâche par cible, 4 ticks de 1.25 s (données du jeu), ×2.5 contre les monstres
        if (!bleedTasks.containsKey(vid)) {
            bleedTasks.put(vid, new org.bukkit.scheduler.BukkitRunnable() {
                @Override public void run() {
                    int st = getBleedStacks(vid);
                    if (st <= 0 || victim.isDead() || !darius.isOnline()) {
                        bleedTasks.remove(vid); cancel(); return;
                    }
                    double bonusAD = cm.hasChampion(darius) ? cm.getChampion(darius).getStats().getBonusAD() : 0;
                    double perStack = 13 + 17.0 * (lvl - 1) / 17.0 + bonusAD * 0.30; // sur 5 s
                    double monster = fr.lolmc.game.JungleManager.isJungleMonster(victim) ? 2.5 : 1.0;
                    fr.lolmc.util.DamageUtil.damageEntity(darius, victim, st * perStack / 4.0 * monster, false,
                            fr.lolmc.util.DamageUtil.Type.PHYSICAL);
                    Fx.scatter(victim.getLocation().add(0, 0.8, 0), 0.5, Material.REDSTONE_BLOCK, 2 + st); // une goutte par effet
                }
            }.runTaskTimer(LolPlugin.getInstance(), 25L, 25L));
        }

        // Puissance noxienne : +30-230 AD pendant 5 s
        if (stacks == 5 && !might && victim instanceof Player && cm.hasChampion(darius)) {
            // Données du jeu : 30, +5/niveau, +10/niveau dès 11, +25/niveau dès 14 (230 au 18)
            double bonus = lvl <= 10 ? 30 + 5 * (lvl - 1) : lvl <= 13 ? 75 + 10 * (lvl - 10) : 105 + 25 * (lvl - 13);
            var stats = cm.getChampion(darius).getStats();
            stats.addBonusAD(bonus);
            Fx.rise(darius, Material.RED_STAINED_GLASS, 12);
            Fx.ringOn(darius, 0.9, Material.RED_CONCRETE, 100);
            Fx.itemOn(darius, Material.NETHERITE_AXE, 2.75, 0.85, 100);
            noxianMightUntil.put(darius.getUniqueId(), now + 5000L);
            new org.bukkit.scheduler.BukkitRunnable() {
                @Override public void run() { stats.addBonusAD(-bonus); }
            }.runTaskLater(LolPlugin.getInstance(), 100L);
            darius.sendActionBar(net.kyori.adventure.text.Component.text(
                "💪 PUISSANCE NOXIENNE! +" + (int) bonus + " AD", net.kyori.adventure.text.format.NamedTextColor.DARK_RED));
        }
    }

    static class AA extends BasicAttackAbility {
        AA(){super("darius",Material.IRON_AXE,2.5f,DamageType.PHYSICAL);}
        @Override protected void onHit(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt, double dmg) {
            applyBleed(c, tgt);
        }
    }

    static class Q extends BaseAbility {
        Q(){super("q_darius","Décimation",Material.NETHERITE_AXE,AbilitySlot.Q,
            new double[]{9,7.75,6.5,5.25,4},5,5,DamageType.PHYSICAL);
            resourceCost = 25; resourceCosts = new double[]{25,30,35,40,45};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // LoL : bord 14/24.5/35/45.5/56 + 35-49% AD (plein), centre (manche) = 35% des dégâts
            // LoL : bord 20/35/50/65/80 + 100/110/120/130/140% AD, manche = 66%
            // Wiki : lame 50-170 (+100-140 % AD), manche (rayon 240) 35 %, rayon 460
            double[] base=fr.lolmc.util.Balance.base("q_darius",new double[]{50,80,110,140,170});
            double[] adR={1.00,1.10,1.20,1.30,1.40};
            int rank=getLevel()-1;
            double edgeDmg=base[rank]+s.getFinalAD()*adR[rank];
            // Windup 0.75s (15 ticks) avant la frappe — LoL
            c.sendActionBar(Component.text("🪓 Décimation...",NamedTextColor.DARK_RED));
            // Annonce qui suit Darius jusqu'à la frappe : lame entre les deux cercles, manche au centre
            Fx.ringOn(c, 4.6, Material.RED_STAINED_GLASS, 15);
            Fx.ringOn(c, 2.4, Material.GRAY_STAINED_GLASS, 15);
            float start=yaw(Kit.facing(c));
            Fx.Model axe=Fx.model(c.getLocation().add(0,1.1,0), start+60, 1.3, 24, AXE);
            Kit.repeat(1, 1, 21, i -> { // armée en arrière, puis un tour complet à l'impact
                if(!Kit.alive(c)){axe.remove();return;}
                axe.move(c.getLocation().add(0,1.1,0));
                axe.pose(start+(i<12?60+i*3:96-(i-11)*48), i<12?-25:0, i<12?1.3:1.9, 1);
            });
            new BukkitRunnable(){@Override public void run(){
                if(!Kit.alive(c) || !Kit.hasChampion(c)) return;
                int hitChamps=0;
                for(var __t : TargetingUtil.enemiesAround(c, 5.25)){ // rayon 460 + collision (65)
                    double dist=__t.getLocation().distance(c.getLocation());
                    double dmg = dist<2.4 ? edgeDmg*0.35 : edgeDmg; // manche 35 %
                    TargetingUtil.dealDamage(c, __t, dmg, TargetingUtil.DmgType.PHYSICAL);
                    applyBleed(c, __t); // Hémorragie : appliquée par tous les sorts qui blessent (oubliée avant)
                    if(dist>=2.4 && __t instanceof Player) hitChamps++; // soin seulement au bord
                }
                // Soin : 17% PV manquants par champion touché au bord (max 51%)
                if(hitChamps>0){
                    var cm=LolPlugin.getInstance().getChampionManager();
                    if(cm.hasChampion(c)){
                        var hp=cm.getChampion(c).getHPSystem();
                        double missing=hp.getMaxHP()-hp.getCurrentHP();
                        double healPct=Math.min(0.51, 0.17*hitChamps);
                        hp.heal(missing*healPct);
                    }
                }
                Fx.slash(c.getLocation().add(0,1,0), Kit.facing(c), 4.6, 360, Material.RED_STAINED_GLASS);
                if(hitChamps>0) Fx.rise(c, Material.REDSTONE_BLOCK, 8);
                c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
            }}.runTaskLater(LolPlugin.getInstance(), 15L);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("q_darius",new double[]{50,80,110,140,170});double[] adR={1.00,1.10,1.20,1.30,1.40};int r=getLevel()-1;
            return String.format("Bord: %.0f dégâts (windup 0.75s). Manche: 35%%. Soigne 17%%/champion.",base[r]+s.getFinalAD()*adR[r]);
        }
    }

    static class W extends BaseAbility {
        W(){super("w_darius","Frappe Estropiante",Material.GOLDEN_AXE,AbilitySlot.W,
            new double[]{5,5,5,5,5},5,0,DamageType.PHYSICAL);
            resourceCost = 40;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : la prochaine attaque (4 s, remise à zéro de l'attaque) inflige 140-160 % AD et
            // ralentit de 90 % pendant 1 s. Avant : frappe immédiate de la cible visée.
            double[] adMult={1.40,1.45,1.50,1.55,1.60};
            final double mult=adMult[getLevel()-1];
            final BaseAbility wThis=this;
            final var ready=Fx.itemOn(c, Material.GOLDEN_AXE, 2.75, 0.85, 80); // hache prête pendant 4 s
            fr.lolmc.champion.base.EmpoweredAttack.arm(c, 4000L, (att, tgt, normal) -> {
                Fx.clear(ready);
                TargetingUtil.dealDamage(att, tgt, s.getFinalAD()*mult, TargetingUtil.DmgType.PHYSICAL);
                // (l'Hémorragie est appliquée par l'attaque de base elle-même)
                fr.lolmc.LolPlugin.getInstance().getCCManager().slowPct(tgt, 0.90, 20); // 90 % 1 s (wiki)
                if(tgt instanceof Player __p) __p.sendActionBar(Component.text("🪓 Estropié! (ralenti 90%%)",NamedTextColor.DARK_RED));
                // Wiki : un kill rend le mana et la moitié de la recharge
                new BukkitRunnable(){@Override public void run(){
                    boolean killed=tgt.isDead()||TargetingUtil.getRealHealth(tgt)<=0;
                    if(!killed) return;
                    wThis.reduceCooldown(att, wThis.getRemainingCooldown(att)*0.5);
                    var cmW=LolPlugin.getInstance().getChampionManager();
                    if(cmW.hasChampion(att)&&cmW.getChampion(att).getResourceSystem()!=null)
                        cmW.getChampion(att).getResourceSystem().addCurrent(wThis.getResourceCost());
                    att.sendActionBar(Component.text("🪓 Frappe Estropiante : mana rendu, -50% de recharge",NamedTextColor.DARK_RED));
                }}.runTaskLater(LolPlugin.getInstance(),1L);
                Fx.slash(att.getLocation().add(0,0.7,0), Kit.toward(att.getLocation(), tgt.getLocation()), 2.6, 100, Material.RED_STAINED_GLASS);
                Fx.cut(tgt, Material.IRON_BLOCK, 2);
                Fx.ringOn(tgt, 0.8, Material.GRAY_CONCRETE, 20); // jambes entravées le temps du ralentissement
                att.getWorld().playSound(att.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.8f);
                return true;
            });
            c.sendActionBar(Component.text("🪓 Frappe Estropiante : prochaine attaque renforcée",NamedTextColor.DARK_RED));
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] adMult={1.40,1.45,1.50,1.55,1.60};
            return String.format("Attaque renforcée: %.0f dégâts (%.0f%%AD) + slow 90%% 1s. Kill : mana rendu, -50%% de recharge.",s.getFinalAD()*adMult[getLevel()-1],adMult[getLevel()-1]*100);
        }
    }

    static class E extends BaseAbility {
        E(){super("e_darius","Appréhension",Material.TRIPWIRE_HOOK,AbilitySlot.E,
            new double[]{26,23.5,21,18.5,16},5,5,DamageType.PHYSICAL);
            resourceCost = 70; resourceCosts = new double[]{70,60,50,40,30};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Wiki : 0,25 s de lancement, puis le cône de 50° ramène les ennemis en 0,5 s ; le
            // ralentissement de 40 % (1 s) commence à la fin de la traction
            final Vector dir=Kit.facing(c);
            final float yaw=yaw(dir);
            Fx.model(c.getLocation(), yaw-25, 1, 6, EDGE); Fx.model(c.getLocation(), yaw+25, 1, 6, EDGE); // bords du cône
            Fx.Model axe=Fx.model(c.getLocation().add(0,1.1,0), yaw-40, 1.2, 14, AXE);
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_FISHING_BOBBER_THROW, 1f, 0.6f);
            Kit.later(1, () -> axe.pose(yaw+25, 0, 2.4, 4));
            Kit.later(5, () -> {
                if(!Kit.alive(c) || !Kit.hasChampion(c)){axe.remove();return;}
                axe.pose(yaw, 15, 0.9, 7); // la hache revient avec ses prises
                Fx.slash(c.getLocation().add(0,0.6,0), dir, 5.35, 50, Material.GRAY_STAINED_GLASS);
                boolean any=false;
                for(var __t : Kit.enemies(c, c.getLocation(), 6.0)){ // 535 unités + collision (65)
                    if(Kit.flatDistance(c.getLocation(), __t.getLocation())>0.8
                            && Kit.toward(c.getLocation(), __t.getLocation()).dot(dir)<Math.cos(Math.toRadians(25))) continue;
                    any=true;
                    double pull=Kit.flatDistance(c.getLocation(), __t.getLocation())-1.5;
                    Kit.pullTo(__t, c, Math.max(4, pull/0.5));
                    Fx.link(c, __t, Material.IRON_BLOCK, 0.12, 10);
                    Kit.later(10, () -> { if(Kit.alive(__t) && Kit.isEnemy(c, __t)) Kit.slow(__t, 0.40, 20); });
                    if(__t instanceof Player __p) __p.sendActionBar(Component.text("🪝 Appréhension!",NamedTextColor.DARK_RED));
                }
                if(!any) c.sendActionBar(Component.text("🪝 Personne à attraper",NamedTextColor.GRAY));
            });
        }
        private static final java.util.List<Fx.Part> EDGE=java.util.List.of(new Fx.Part(Material.RED_STAINED_GLASS, 0, 0.08, 2.7, 0.14, 0.1, 5.35));
        @Override public String getDynamicDescription(ChampionStats s){return "Tire les ennemis dans un cône devant (5.5 blocs) + ralentit 40% 1s.";}
    }

    static class R extends BaseAbility {
        R(){super("r_darius","Guillotine Noxienne",Material.NETHERITE_AXE,AbilitySlot.R,
            new double[]{120,100,80},5,0,DamageType.TRUE);
            resourceCost = 100; resourceCosts = new double[]{100,100,0};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // LoL : exécution, bond sur la cible, dégâts vrais 100/200/300 + 75% AD bonus
            org.bukkit.entity.LivingEntity tgt = (t!=null && TargetingUtil.isEnemy(c,t))?t:TargetingUtil.getTargetedEnemy(c,5.5); if(tgt==null){cancelCast();c.sendActionBar(Component.text("☠ Aucune cible visée",NamedTextColor.GRAY));return;}
            double[] base=fr.lolmc.util.Balance.base("r_darius",new double[]{125,250,375});
            int r=Math.min(getLevel()-1,2);
            double dmg=base[r]+s.getBonusAD()*fr.lolmc.util.Balance.ratio("r_darius","ad",0.75); // AD bonus (wiki)
            // +0-100%% de dégâts selon les stacks d'Hémorragie sur la cible
            final double rawDmg=dmg; // +20 % par effet d'Hémorragie, compté à l'impact
            // Wiki : 0.3667 s de lancement, puis bond sur la cible et dégâts bruts
            final org.bukkit.entity.LivingEntity finalTgt = tgt;
            final BaseAbility thisAbility = this;
            Kit.slow(c, 0.95, 7);
            Kit.ring(finalTgt.getLocation(), 1, Material.RED_STAINED_GLASS, 8);
            // Hache géante levée derrière la cible, qui s'abat exactement à l'impact
            final Vector dir = Kit.toward(c.getLocation(), finalTgt.getLocation());
            final float yaw = yaw(dir);
            final Fx.Model axe = Fx.model(finalTgt.getLocation().subtract(dir.clone().multiply(2.6)).add(0, 1.4, 0), yaw, 0.3, 18, AXE);
            Kit.repeat(1, 1, 7, i -> {
                if (!Kit.alive(c) || !Kit.alive(finalTgt)) { axe.remove(); return; }
                axe.move(finalTgt.getLocation().subtract(dir.clone().multiply(2.6)).add(0, 1.4, 0));
                if (i == 0) axe.pose(yaw, -110, 1.7, 3);
                if (i == 3) axe.pose(yaw, 25, 1.7, 3);
            });
            new org.bukkit.scheduler.BukkitRunnable() { @Override public void run() {
            if (!Kit.alive(c) || !Kit.hasChampion(c) || !Kit.alive(finalTgt)) return;
            var tgt = finalTgt;
            double dmg = rawDmg * (1.0 + 0.20 * getBleedStacks(tgt.getUniqueId())); // 5 effets = +100 %
            dashTo(c, tgt, -1.2);
            Fx.explode(tgt.getLocation(), 2, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
            Fx.crack(tgt.getLocation(), dir, 3.5, Material.BLACKSTONE, 14);
            c.getWorld().playSound(tgt.getLocation(), Sound.BLOCK_ANVIL_LAND, 1f, 0.5f);
            TargetingUtil.dealDamage(c, tgt, dmg, TargetingUtil.DmgType.TRUE);
            if(tgt instanceof Player _tp)_tp.sendMessage(Component.text("☠ GUILLOTINE NOXIENNE!",NamedTextColor.DARK_RED));
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.5f, 0.5f);
            // Recharge rendue si la cible meurt dans les 0,15 s (wiki)
            new org.bukkit.scheduler.BukkitRunnable() {
                int n = 0;
                @Override public void run() {
                    if (++n > 3) { cancel(); return; }
                    boolean killed = finalTgt.isDead() || finalTgt.getHealth() <= 0;
                    if (!killed && finalTgt instanceof Player pTgt) {
                        var cm = LolPlugin.getInstance().getChampionManager();
                        if (cm.hasChampion(pTgt)) killed = cm.getChampion(pTgt).getHPSystem().isDead();
                    }
                    if (killed) {
                        cancel();
                        // Délai remis à zéro (Juggernaut) ; le coût est déjà payé (LoL : relance gratuite 20 s)
                        thisAbility.reduceCooldown(c, thisAbility.getRemainingCooldown(c));
                        c.sendActionBar(Component.text("☠ JUGGERNAUT — Guillotine reset!", NamedTextColor.DARK_RED));
                    }
                }
            }.runTaskTimer(LolPlugin.getInstance(), 1L, 1L);
            }}.runTaskLater(LolPlugin.getInstance(), 7L);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("r_darius",new double[]{125,250,375});int r=Math.min(getLevel()-1,2);
            return String.format("%.0f dégâts vrais (+75%%AD bonus, +20%%/stack Hémorragie). Reset si kill.",base[r]+s.getBonusAD()*fr.lolmc.util.Balance.ratio("r_darius","ad",0.75));
        }
    }
}