package fr.lolmc.champion.impl.support;

import java.util.List;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.entity.LivingEntity;
import fr.lolmc.champion.impl.mid.Yasuo;
import fr.lolmc.champion.kit.Stealth;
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
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

public final class Janna extends BaseChampion {
    public Janna() {
        super("janna", "Janna", ChampionRole.SUPPORT,
            new ChampionStats(570,47,0,28,30,0.625,0,325,5.5,5.5));
        getStats().setGrowthStats(90,2.5,4.5,1.3,0.03,0.55);
        setLolAttackRange(550); // stats LoL (wiki)
    }
    /** Tornade : couches de vent qui s'évasent, 2,4 blocs de large au sommet. */
    private static final List<Fx.Part> FUNNEL = List.of(
            new Fx.Part(Material.WHITE_STAINED_GLASS, -0.06, 0.15, -0.05, 0.45, 0.3, 0.45),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0.06, 0.57, 0.05, 0.72, 0.3, 0.72),
            new Fx.Part(Material.WHITE_STAINED_GLASS, -0.06, 0.99, 0.05, 0.99, 0.3, 0.99),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0.06, 1.41, -0.05, 1.26, 0.3, 1.26),
            new Fx.Part(Material.WHITE_STAINED_GLASS, -0.06, 1.83, 0.05, 1.53, 0.3, 1.53),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0.06, 2.25, 0.05, 1.8, 0.3, 1.8),
            new Fx.Part(Material.WHITE_STAINED_GLASS, -0.06, 2.67, -0.05, 2.07, 0.3, 2.07),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0.06, 3.09, 0.05, 2.34, 0.3, 2.34));
    /** Tempête de la Mousson : trois couronnes de vent autour de Janna. */
    private static final List<Fx.Part> STORM = List.of(
            new Fx.Part(Material.WHITE_STAINED_GLASS, 1.6, 0.5, 0, 0.16, 0.3, 1.76),
            new Fx.Part(Material.WHITE_STAINED_GLASS, -1.6, 0.5, 0, 0.16, 0.3, 1.76),
            new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 0.5, 1.6, 1.76, 0.3, 0.16),
            new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 0.5, -1.6, 1.76, 0.3, 0.16),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 2.3, 1.7, 0, 0.16, 0.3, 2.53),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, -2.3, 1.7, 0, 0.16, 0.3, 2.53),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 1.7, 2.3, 2.53, 0.3, 0.16),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 1.7, -2.3, 2.53, 0.3, 0.16),
            new Fx.Part(Material.WHITE_STAINED_GLASS, 3.0, 3.0, 0, 0.16, 0.3, 3.3),
            new Fx.Part(Material.WHITE_STAINED_GLASS, -3.0, 3.0, 0, 0.16, 0.3, 3.3),
            new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 3.0, 3.0, 3.3, 0.3, 0.16),
            new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 3.0, -3.0, 3.3, 0.3, 0.16));
    /** Élémentaire d'air en forme d'oiseau. */
    private static final List<Fx.Part> BIRD = List.of(
            new Fx.Part(Material.WHITE_WOOL, 0, 0, 0, 0.24, 0.22, 0.7), new Fx.Part(Material.WHITE_WOOL, 0, 0.12, 0.42, 0.2, 0.2, 0.22),
            new Fx.Part(Material.ORANGE_CONCRETE, 0, 0.08, 0.6, 0.07, 0.07, 0.16), new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0.5, 0.06, -0.05, 0.8, 0.06, 0.36),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, -0.5, 0.06, -0.05, 0.8, 0.06, 0.36), new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 0.02, -0.5, 0.36, 0.05, 0.4));

    private Runnable stopMonsoon; // arrête la canalisation en cours

    private void interruptMonsoon() { if (stopMonsoon != null) stopMonsoon.run(); }

    /** Lancer un autre sort interrompt la Mousson. */
    @Override public void onAbilityCast(Player self, int slot) { if (slot != 4) interruptMonsoon(); }

    /** Modèle à tête chercheuse, à {@code speed} blocs/s ; s'arrête si la cible ou le lanceur disparaît. */
    private static void chase(Player c, LivingEntity t, Fx.Model m, Location from, double scale, double speed, Runnable onArrive) {
        new BukkitRunnable() { Location pos = from.clone(); int n = 0; @Override public void run() {
            if (!Kit.alive(t) || !c.isOnline() || !pos.getWorld().equals(t.getWorld()) || n++ > 100) { m.remove(); cancel(); return; }
            Vector to = t.getLocation().add(0, 1, 0).toVector().subtract(pos.toVector());
            double d = to.length(), st = Math.min(d, speed / 20);
            Location next = d < 1e-3 ? pos.clone() : pos.clone().add(to.clone().multiply(st / d));
            if (Yasuo.blocksProjectile(c, pos, next)) { m.remove(); cancel(); return; }
            pos = next;
            m.move(pos);
            if (d > 1e-3) { Location look = pos.clone().setDirection(to); m.pose(look.getYaw(), look.getPitch(), scale, 1); }
            if (d <= speed / 20) { m.remove(); cancel(); onArrive.run(); }
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }

    @Override protected void registerAbilities() {
        setAbility(0,new AA()); setAbility(1,new Q());
        setAbility(2,new W()); setAbility(3,new E()); setAbility(4,new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 360, 50, 11.5, 0.4);
    }

    // Passif Vent Arrière (wiki) : Janna et ses alliés à moins de 12 blocs (1200 unités) ont +6 %
    // de vitesse de déplacement. Appelé chaque seconde : effet d'une seconde, renouvelé.
    // (avant : « 8 % de la vitesse d'attaque » ajoutés en vitesse plate, soit quasiment rien)
    public static void tickJannaPassive(Player janna) {
        var cc = LolPlugin.getInstance().getCCManager();
        var tm = LolPlugin.getInstance().getTeamManager();
        var cm = LolPlugin.getInstance().getChampionManager();
        // Données du jeu : +6 % aux alliés (pas à Janna) qui se DIRIGENT vers elle
        for (Player p : janna.getWorld().getPlayers()) {
            if (p.equals(janna) || !cm.hasChampion(p) || !tm.areAllies(janna, p)) continue;
            Location prev = tailwindLast.put(p.getUniqueId(), p.getLocation().clone());
            if (prev == null || !prev.getWorld().equals(p.getWorld())) continue;
            Vector moved = p.getLocation().toVector().subtract(prev.toVector()).setY(0);
            Vector toJanna = janna.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
            if (moved.lengthSquared() > 0.01 && moved.dot(toJanna) > 0) cc.speedPct(p, 0.06, 20);
        }
        // Passif de Zéphyr (données du jeu) : +6-10 % (+2 % par 100 AP) de vitesse pour Janna
        // (avant : potion Vitesse II quand le sort touchait)
        if (cm.hasChampion(janna)) {
            var champ = cm.getChampion(janna);
            int wr = champ.getLevelSystem().getAbilityRank(2);
            if (wr > 0) cc.speedPct(janna, new double[]{0.06,0.07,0.08,0.09,0.10}[wr-1]
                    + 0.0002 * champ.getStats().getFinalAP(), 20);
        }
    }

    private static final java.util.Map<java.util.UUID, Location> tailwindLast = new java.util.concurrent.ConcurrentHashMap<>();

    /** Passif (données du jeu) : dégâts magiques bonus = 30 % de la vitesse de déplacement bonus de Janna. */
    static double tailwindDamage(ChampionStats s) {
        return Math.max(0, s.getFinalMovementSpeed() - 325) * 0.30;
    }

    /** Ralentir ou projeter un champion avec un sort rend 20 % de la recharge restante de l'E, une fois par lancer. */
    static void eRefundOnCC(Player janna) {
        var cm = LolPlugin.getInstance().getChampionManager();
        if (!cm.hasChampion(janna)) return;
        var e = cm.getChampion(janna).getAbility(3);
        if (e != null && e.isOnCooldown(janna)) e.reduceCooldown(janna, e.getRemainingCooldown(janna) * 0.20);
    }

    class AA extends BasicAttackAbility {
        AA(){super("janna",Material.FEATHER,5.5f,DamageType.MAGICAL);}
        @Override protected void onHit(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt, double dmg) {
            interruptMonsoon();
            double bonus = tailwindDamage(s);
            if (bonus > 0) TargetingUtil.dealDamage(c, tgt, bonus, TargetingUtil.DmgType.MAGICAL);
        }
    }

    class Q extends BaseAbility {
        Q(){super("q_janna","Bourrasque Hurlante",Material.WHITE_DYE,AbilitySlot.Q,
            new double[]{14,14,14,14,14},20,2,DamageType.MAGICAL);
            resourceCost = 90; resourceCosts = new double[]{90,95,100,105,110};}
        private Location spot;      // tornade en charge (null : aucune)
        private Vector heading;     // direction choisie au premier lancer
        private long since;
        private Fx.Model funnel;
        private BukkitTask expiry, spin;

        // 1re activation : la tornade se forme sur place et charge (3 s au plus) ; 2e : elle part.
        // Dégâts +10-30 (+10 % AP) et projection +0,25 s par seconde de charge ; portée 11 blocs,
        // +20 % par seconde ; trajet en 1,25 s.
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (spot != null) { release(c, s, Math.min(3.0, (System.currentTimeMillis() - since) / 1000.0)); return; }
            deferCooldown();
            overrideCost(0); // la relance est gratuite
            since = System.currentTimeMillis();
            spot = c.getLocation();
            heading = Kit.facing(c);
            Fx.Model f = funnel = Fx.model(spot, 0, 0.3, 100, FUNNEL);
            spin = Kit.repeat(1, 2, 32, i -> f.pose(70 * i, 0, 0.45 + 0.55 * Math.min(1, i / 30.0), 2)); // grossit en chargeant
            expiry = Kit.later(60, () -> release(c, s, 3.0));
            c.sendActionBar(Component.text("🌪 Bourrasque : charge… (relancer pour lâcher)", NamedTextColor.WHITE));
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 0.8f, 1.2f);
        }
        private void release(Player c, ChampionStats s, double charged) {
            Location from = spot;
            Vector dir = heading;
            Fx.Model f = funnel;
            spot = null; funnel = null;
            expiry.cancel(); spin.cancel();
            clearCostOverride();
            triggerCooldown(c, s);
            if (!c.isOnline() || !Kit.hasChampion(c)) { f.remove(); return; }
            int r = getLevel() - 1;
            double[] base = fr.lolmc.util.Balance.base("q_janna", new double[]{55,90,125,160,195});
            double dmg = base[r] + s.getFinalAP() * fr.lolmc.util.Balance.ratio("q_janna", "ap", 0.5)
                    + charged * (new double[]{10,15,20,25,30}[r] + s.getFinalAP() * 0.10);
            int knockTicks = (int) Math.round((0.5 + 0.25 * charged) * 20);
            double range = 11.0 * (1 + 0.20 * charged), speed = range / 1.25;
            int[] age = {0};
            boolean[] refunded = {false};
            TargetingUtil.launchSkillshot(c, from.clone().add(0, 0.6, 0), dir, range, 1.2, true, done -> {
                f.move(from.clone().add(dir.clone().multiply(Math.min(range, done + speed / 20))));
                if (age[0]++ % 2 == 0) f.pose(age[0] * 35, 0, 1, 2);
                return speed;
            }, null, 1f, null, null, e -> {
                TargetingUtil.dealDamage(c, e, dmg, TargetingUtil.DmgType.MAGICAL);
                Kit.knockup(e, knockTicks);
                Fx.tornado(e.getLocation(), 0.9, 2.4, Material.WHITE_STAINED_GLASS, knockTicks); // la cible tourbillonne en l'air
                if (e instanceof Player && !refunded[0]) { refunded[0] = true; eRefundOnCC(c); }
            }, (hits, at) -> {
                f.remove();
                Fx.wave(at.clone().subtract(0, 0.6, 0), 1.4, Material.WHITE_STAINED_GLASS, 8);
            });
            from.getWorld().playSound(from, Sound.ENTITY_PHANTOM_FLAP, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("q_janna",new double[]{55,90,125,160,195});
            return String.format("Charge sur place (3 s max, relancer pour lâcher dans la direction du premier lancer) : tornade de %.0f dégâts (+50%%AP), +%.0f/s de charge, projette 0.5 s (+0.25 s/s).",
                    base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("q_janna","ap",0.5), new double[]{10,15,20,25,30}[getLevel()-1]+s.getFinalAP()*0.10);
        }
    }
    class W extends BaseAbility {
        W(){super("w_janna","Zéphyr",Material.CYAN_DYE,AbilitySlot.W,
            new double[]{8,7.5,7,6.5,6},20,0,DamageType.MAGICAL);
            resourceCost = 50; resourceCosts = new double[]{50,55,60,65,70};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // LoL : envoie un élémentaire qui inflige des dégâts + ralentit. 60/105/150/195/240 + 60% AP
            final LivingEntity tgt = (t!=null && TargetingUtil.isEnemy(c,t))?t:TargetingUtil.getTargetedEnemy(c,6.2); if(tgt==null){cancelCast();c.sendActionBar(Component.text("💨 Aucune cible",NamedTextColor.GRAY));return;} // 550 unités
            double[] base=fr.lolmc.util.Balance.base("w_janna",new double[]{55,85,115,145,175});double dmg=base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("w_janna","ap",0.5);
            // Élémentaire d'air à tête chercheuse (1600 unités/s)
            Location from = c.getEyeLocation();
            chase(c, tgt, Fx.model(from, from.getYaw(), 1.2, 110, BIRD), from, 1.2, 16, () -> zephyrHit(c, s, tgt, dmg));
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_PHANTOM_AMBIENT, 1f, 1.4f);
        }

        private void zephyrHit(Player c, ChampionStats s, org.bukkit.entity.LivingEntity tgt, double dmg){
            TargetingUtil.dealDamage(c, tgt, dmg + tailwindDamage(s), TargetingUtil.DmgType.MAGICAL); // + passif
            Kit.slow(tgt, new double[]{0.20,0.24,0.28,0.32,0.36}[getLevel()-1]+0.06*s.getFinalAP()/100.0, 40); // wiki
            if (tgt instanceof Player) eRefundOnCC(c);
            Fx.cut(tgt, Material.WHITE_STAINED_GLASS, 3);
            Fx.wave(tgt.getLocation(), 1.2, Material.LIGHT_BLUE_STAINED_GLASS, 7);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] base=fr.lolmc.util.Balance.base("w_janna",new double[]{55,85,115,145,175});
            return String.format("%.0f dégâts (+50%%AP) + ralentit 2s. Passif : Janna gagne de la vitesse.",base[getLevel()-1]+s.getFinalAP()*fr.lolmc.util.Balance.ratio("w_janna","ap",0.5));
        }
    }

    class E extends BaseAbility {
        E(){super("e_janna","Oeil de la Tempête",Material.LIGHT_BLUE_DYE,AbilitySlot.E,
            new double[]{16,15,14,13,12},0,0,DamageType.TRUE);
            resourceCost = 70; resourceCosts = new double[]{70,75,80,85,90};}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Bouclier et dégâts d'attaque bonus pendant 4 s, sur un allié ou soi-même
            Player dest = (t!=null && LolPlugin.getInstance().getTeamManager().areAllies(c,t)
                    && t.getLocation().distance(c.getLocation()) <= 8.65) ? t : c; // allié visé à 800 unités au plus (+ collision), sinon soi
            double[] shieldBase={80,120,160,200,240};
            double shield=shieldBase[getLevel()-1]+s.getFinalAP()*0.55;
            var cm=LolPlugin.getInstance().getChampionManager();
            if(cm.hasChampion(dest)) {
                var destStats = cm.getChampion(dest).getStats();
                destStats.addShield(shield);
                fr.lolmc.item.ItemEffects.onAllyHealShield(c, dest, 0, shield); // objets de soin/bouclier
                // Wiki : bouclier 4 s, +10-30 (+10 % AP) AD tant qu'il tient
                double bonusAD=new double[]{10,15,20,25,30}[getLevel()-1]+s.getFinalAP()*0.10;
                destStats.addBonusAD(bonusAD);
                new org.bukkit.scheduler.BukkitRunnable(){@Override public void run(){ destStats.addShield(-shield); destStats.addBonusAD(-bonusAD); }}
                        .runTaskLater(LolPlugin.getInstance(), 80L);
            }
            Fx.shield(dest, Material.LIGHT_BLUE_STAINED_GLASS, 80);
            if (!Stealth.is(dest)) { // ne pas trahir un allié invisible
                Fx.orbit(dest, Material.FEATHER, 4, 1.1, 80);
                Fx.wave(dest.getLocation(), 1.4, Material.WHITE_STAINED_GLASS, 8);
            }
            dest.sendActionBar(Component.text("🌀 Œil de la Tempête! Bouclier "+(int)shield,NamedTextColor.AQUA));
            c.getWorld().playSound(c.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 1.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] shieldBase={80,120,160,200,240};
            return String.format("Bouclier %.0f (+55%%AP) + AD bonus sur soi ou un allié 4s.",shieldBase[getLevel()-1]+s.getFinalAP()*0.55);
        }
    }

    class R extends BaseAbility {
        R(){super("r_janna","Mousson",Material.HEART_OF_THE_SEA,AbilitySlot.R,
            new double[]{130,115,100},20,4,DamageType.TRUE);
            resourceCost = 100;}
        @Override public void cast(Player c,ChampionStats s,Player t){
            // Repousse les ennemis jusqu'à 8,75 blocs de Janna en 0,5 s, puis canalise 3 s en soignant les alliés
            Location anchor = c.getLocation();
            boolean champion = false;
            for (var e : TargetingUtil.enemiesAround(c, 7.0)) { // rayon 700 (wiki)
                double dist = Math.max(0.5, 8.75 - Kit.flatDistance(anchor, e.getLocation()));
                Kit.knockback(e, anchor, dist, dist / 0.5);
                if (e instanceof Player p) { champion = true; p.sendActionBar(Component.text("🌪 MOUSSON! Repoussé", NamedTextColor.WHITE)); }
            }
            if (champion) eRefundOnCC(c);
            Fx.wave(anchor, 7, Material.WHITE_STAINED_GLASS, 10);
            // Total 300/450/600 (+150 % AP), en 12 soins espacés de 0,25 s
            double[] healTotal={300,450,600};int r=Math.min(getLevel()-1,2); // wiki
            double healPerTick=(healTotal[r]+s.getFinalAP()*1.5)/12.0;
            var cm=LolPlugin.getInstance().getChampionManager();
            interruptMonsoon();
            Fx.Model storm = Fx.model(anchor, 0, 0.4, 70, STORM);
            BukkitTask ground = Kit.zone(c, anchor, 7, 60, 20, Material.LIGHT_BLUE_STAINED_GLASS, l -> {});
            BukkitTask[] channel = {null};
            Runnable stop = () -> { channel[0].cancel(); ground.cancel(); storm.remove(); stopMonsoon = null; };
            channel[0] = Kit.repeat(1, 1, 61, i -> {
                // Interrompue par un déplacement, une attaque, un autre sort, un contrôle ou la mort
                if (i == 60 || !Kit.alive(c) || !cm.hasChampion(c) || !c.getWorld().equals(anchor.getWorld())
                        || Kit.flatDistance(c.getLocation(), anchor) > 0.6
                        || !LolPlugin.getInstance().getCCManager().canCastAbility(c.getUniqueId())) { stop.run(); return; }
                if (i % 2 == 0) storm.pose(28 * i, 0, Math.min(1, 0.5 + 0.05 * i), 2);
                if (i % 5 != 4) return;
                // Arcaniste axiomatique : soins de l'ultime +12 % (zone : +8 %)
                double healR=healPerTick*LolPlugin.getInstance().getRuneManager().ultimateHealShieldMultiplier(c, true);
                for (Player ally : Kit.allies(c, anchor, 7, true)) {
                    if (!Kit.alive(ally)) continue;
                    cm.getChampion(ally).getHPSystem().heal(healR);
                    if (!ally.equals(c)) fr.lolmc.item.ItemEffects.onAllyHealShield(c, ally, healR, 0);
                    if (i % 20 == 4 && !Stealth.is(ally)) Fx.rise(ally, Material.LIME_STAINED_GLASS, 6);
                }
            });
            stopMonsoon = stop;
            c.sendActionBar(Component.text("🌪 MOUSSON! Soin de zone",NamedTextColor.WHITE));
            c.getWorld().playSound(c.getLocation(), Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s){
            double[] healTotal={300,450,600};int r=Math.min(getLevel()-1,2);
            return String.format("Repousse les ennemis + soigne les alliés (total %.0f, +150%%AP) sur 3s.",healTotal[r]+s.getFinalAP()*1.5);
        }
    }
}