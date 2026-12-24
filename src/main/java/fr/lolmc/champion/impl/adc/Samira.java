package fr.lolmc.champion.impl.adc;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.ProjectileBlock;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Samira, valeurs du wiki LoL. */
public final class Samira extends BaseChampion {

    private static final String[] GRADES = {"-", "E", "D", "C", "B", "A", "S"};

    // Passif Élan téméraire : varier les coups monte le style de E à S (6), qui débloque le R
    private int style;
    private long styleUntil;
    private String lastMove = "";
    private double heldSpeed;
    private final Map<UUID, Long> flurryReady = new HashMap<>(); // rafale sur cible immobilisée : 10 s par cible
    private UUID flurryTarget;
    private final Map<UUID, Long> hurt = new HashMap<>();        // champions blessés récemment (recharge du E)
    private double vamp;               // part du vol de vie appliquée au coup de sort en cours
    private long whirlUntil;           // Tourbillon de lame en cours
    private boolean dashing, bombs;    // Q lancé pendant le E : explosifs sur le trajet
    private boolean firing;            // R en cours
    private List<Display> gradeS;      // flamme au-dessus d'elle au style S

    public Samira() {
        super("samira", "Samira", ChampionRole.ADC,
                new ChampionStats(630, 57, 0, 26, 33, 0.658, 0, 335, 5, 3.25));
        getStats().setGrowthStats(108, 3, 4.7, 1.1, 0.033, 0.55);
        setLolAttackRange(500);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.25, ResourceSystem.ResourceType.MANA, 349, 38, 8.2, 0.7);
    }

    /** Modèle qui accompagne un projectile à la même vitesse, jusqu'à ce que {@code over[0]} soit vrai. */
    private static void fly(Fx.Model m, Location from, Vector dir, double range, double speed, double scale, double spin, boolean[] over) {
        Vector d = dir.clone().normalize();
        double yaw = Math.toDegrees(Math.atan2(-d.getX(), d.getZ())), pitch = -Math.toDegrees(Math.asin(d.getY()));
        m.pose(yaw, pitch, scale, 0);
        Kit.repeat(0, 1, (int) Math.ceil(range / speed * 20) + 3, i -> {
            if (over[0] || !m.alive()) { m.remove(); return; }
            m.move(from.clone().add(d.clone().multiply(Math.min(range, speed / 20 * (i + 1)))));
            if (spin != 0) m.pose(yaw + spin * (i + 1), pitch, scale, 1);
        });
    }
    /** Balle traçante de {@code from} vers {@code to}. */
    private static void tracer(Location from, Location to, Material m) {
        Vector v = to.toVector().subtract(from.toVector());
        if (v.lengthSquared() > 0.25) Fx.beam(from, v, v.length(), 0.16, m, null, 6);
    }

    // ── Style ──

    private void style(Player c, LivingEntity t, String move) {
        if (!Kit.isChampion(t) || firing) return;
        styleUntil = System.currentTimeMillis() + 6000;
        if (move.equals(lastMove) || style >= 6) return;
        lastMove = move;
        style++;
        Kit.msg(c, "✦ Style : " + GRADES[style], style == 6 ? NamedTextColor.GOLD : NamedTextColor.YELLOW);
        if (style < 6) return;
        Kit.sound(c, Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.6f);
        Fx.rise(c, Material.ORANGE_STAINED_GLASS, 12);
        gradeS = Fx.itemOn(c, Material.BLAZE_POWDER, 2.7, 0.8, 600);
    }
    private void clearStyle() {
        style = 0; lastMove = "";
        if (gradeS != null) { Fx.clear(gradeS); gradeS = null; }
    }
    private void holdSpeed(double v) { getStats().addBonusMoveSpeed(v - heldSpeed); heldSpeed = v; }

    @Override public void onTick(Player c) {
        if (style > 0 && !firing && System.currentTimeMillis() >= styleUntil) clearStyle();
        double pct = style * Kit.byStep(c, new int[]{6, 11, 16}, 0.0275, 0.03, 0.0325, 0.035) - (firing ? 0.30 : 0);
        holdSpeed(335 * pct);
        // Cible verrouillée et immobilisée un peu trop loin : Samira se rue à portée
        var aa = LolPlugin.getInstance().getAutoAttackManager();
        if (dashing || firing || Kit.immobilized(c)) return;
        for (var e : Kit.enemies(c, c.getLocation(), Kit.byStep(c, new int[]{4, 8, 12, 16}, 6.5, 7.25, 8, 8.75, 9.5) + 1.3)) {
            if (!aa.isLockedOn(c, e) || !canFlurry(e) || !c.canSee(e)) continue;
            double gap = c.getLocation().distance(e.getLocation()) - getAutoAttackRange();
            if (gap > 0) Kit.dash(c, c.getLocation().add(Kit.toward(c.getLocation(), e.getLocation()).multiply(gap + 0.5)), 20.5, null);
            if (gap > 0) Fx.trail(c, Material.RED_STAINED_GLASS, 8);
            return;
        }
    }
    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) {
        if (Kit.isChampion(t)) hurt.put(t.getUniqueId(), System.currentTimeMillis());
        if (vamp > 0) Kit.heal(c, c, dealt * vamp * getStats().getFinalLifeSteal());
    }
    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        if (System.currentTimeMillis() - hurt.getOrDefault(victim.getUniqueId(), 0L) <= 3000) getAbility(3).resetCooldown(c);
    }
    @Override public void onDeath(Player c, Player killer) {
        clearStyle(); holdSpeed(0);
        dashing = false; whirlUntil = 0;
        ProjectileBlock.remove(c);
    }

    /** Dégâts physiques de sort qui profitent du vol de vie. */
    private void leech(Player c, LivingEntity t, double dmg, double share) {
        vamp = share;
        try { Kit.phys(c, t, dmg); } finally { vamp = 0; }
    }
    /** Bonus de lame au corps à corps, doublé sur une cible presque morte. */
    private void blade(Player c, LivingEntity t) {
        if (!Kit.alive(t)) return;
        double base = Kit.byLevel(c, 2, 19) + Kit.byLevel(c, 0.035, 0.105) * getStats().getFinalAD();
        Kit.magic(c, t, base * (2 - Kit.hpRatio(t)));
    }
    private boolean canFlurry(LivingEntity t) {
        return Kit.immobilized(t) && flurryReady.getOrDefault(t.getUniqueId(), 0L) <= System.currentTimeMillis();
    }
    private boolean crit() { return Math.random() < getStats().getFinalCritChance(); }

    /** Cible immobilisée : la rafale remplace l'attaque normale (voir AA.onHit). */
    @Override public double basicAttackDamage(Player c, LivingEntity t, double ad, boolean crit) {
        flurryTarget = canFlurry(t) ? t.getUniqueId() : null;
        return flurryTarget != null ? 0 : super.basicAttackDamage(c, t, ad, crit);
    }

    class AA extends BasicAttackAbility {
        AA() { super("samira", Material.CROSSBOW, 6.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            style(c, t, "aa");
            if (c.getLocation().distance(t.getLocation()) <= 3.3) { blade(c, t); Fx.slash(c, 2.6, 100, Material.RED_STAINED_GLASS); }
            if (!t.getUniqueId().equals(flurryTarget)) return;
            flurryTarget = null;
            flurryReady.put(t.getUniqueId(), System.currentTimeMillis() + 10000);
            if (Kit.isMonster(t) && !Kit.isEpic(t) || LolPlugin.getInstance().getCCManager().isAirborne(t.getUniqueId())) Kit.knockup(t, 10);
            Kit.repeat(0, 2, 6, i -> { // 6 balles en 0,5 s, chacune avec sa chance de critique
                if (!Kit.alive(c) || !Kit.alive(t) || !Kit.isEnemy(c, t)) return;
                double shot = 0.17 * s.getFinalAD() * (crit() ? s.getFinalCritDamage() : 1);
                DamageUtil.damageEntity(c, t, shot, false, DamageUtil.Type.PHYSICAL);
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.5f, 1.8f);
                tracer(c.getEyeLocation().subtract(0, 0.4, 0), t.getLocation().add(0, 0.7 + 0.15 * i, 0), Material.ORANGE_CONCRETE);
            });
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_samira", "Panache", Material.IRON_SWORD, AbilitySlot.Q, new double[]{6, 5, 4, 3, 2}, 9.5, 0, DamageType.PHYSICAL);
            resourceCost = 30;
            previewLine(9.5, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 0, 5, 10, 15, 20) + 1.10 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (dashing) { bombs = true; return; } // explosifs, déclenchés à la fin de la ruée
            if (firing || System.currentTimeMillis() < whirlUntil) { cancelCast(); return; }
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                if (dashing) { bombs = true; return; }
                double dmg = strength(s);
                List<LivingEntity> close = Kit.cone(c, 4, 100);
                if (!close.isEmpty()) { // ennemi au contact : coup de lame en arc
                    for (var e : close) { leech(c, e, dmg, 1); blade(c, e); style(c, e, "q"); }
                    Fx.slash(c, 4, 100, Material.RED_STAINED_GLASS);
                    for (int i = 0; i < Math.min(4, close.size()); i++) Fx.cut(close.get(i), Material.RED_CONCRETE, 2);
                    Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.2f);
                    return;
                }
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 1.3f);
                Location from = c.getEyeLocation();
                Vector dir = from.getDirection();
                boolean[] over = {false};
                // Balle de gros calibre et sa traînée de feu
                fly(Fx.model(from, 0, 1, 20, List.of(new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0, 0.3, 0.3, 0.7), new Fx.Part(Material.RED_CONCRETE, 0, 0, 0.45, 0.2, 0.2, 0.3),
                        new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0, -1.2, 0.4, 0.4, 1.8), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, -2.4, 0.2, 0.2, 1.4))), from, dir, 9.5, 26, 1.2, 0, over);
                Kit.shotFrom(c, from, dir, 9.5, 0.6, 26, false, null, null, e -> {
                    leech(c, e, dmg, 1); style(c, e, "q");
                    Kit.impact(e, Material.ORANGE_STAINED_GLASS);
                }, (l, at) -> over[0] = true);
            });
        }
        /** Dégâts du coup, critique compris (125 % + bonus). */
        private double strength(ChampionStats s) { return dmg(s) * (crit() ? 1.25 + s.getBonusCritDamage() : 1); }
        void detonate(Player c, ChampionStats s, List<LivingEntity> passed) {
            double dmg = strength(s);
            for (var e : passed) if (Kit.alive(e)) {
                leech(c, e, dmg, 1); blade(c, e); style(c, e, "q");
                Kit.burst(e.getLocation(), Material.ORANGE_STAINED_GLASS, 0.8);
                Fx.sphere(e.getLocation().add(0, 0.8, 0), 1.1, Material.RED_STAINED_GLASS, 9);
            }
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tir, ou coup de lame si un ennemi est au contact : %.0f dégâts physiques. Pendant Charge sauvage : explosifs sur les ennemis traversés.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_samira", "Tourbillon de lame", Material.NETHERITE_SWORD, AbilitySlot.W, new double[]{30, 28, 26, 24, 22}, 0, 3.25, DamageType.PHYSICAL);
            resourceCost = 60;
        }
        @Override public org.bukkit.Location getAoeTargetFor(Player p) { return p.getLocation(); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 20, 35, 50, 65, 80) + 0.50 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (firing) { cancelCast(); return; }
            double dmg = dmg(s);
            whirlUntil = System.currentTimeMillis() + 750;
            ProjectileBlock.around(c, 3.25, 15);
            List<Display> circle = Fx.ringOn(c, 3.25, Material.RED_STAINED_GLASS, 16);
            Fx.orbit(c, Material.NETHERITE_SWORD, 4, 2.6, 15);
            BukkitTask[] task = new BukkitTask[1];
            task[0] = Kit.repeat(0, 1, 16, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || firing) { ProjectileBlock.remove(c); Fx.clear(circle); task[0].cancel(); return; }
                LolPlugin.getInstance().getAutoAttackManager().triggerCooldown(c); // pas d'attaque pendant le tourbillon
                if (i == 0 || i == 15) {
                    Fx.slash(c, 3.25, 360, i == 0 ? Material.LIGHT_GRAY_STAINED_GLASS : Material.RED_STAINED_GLASS);
                    Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.8f);
                    for (var e : Kit.enemies(c, c.getLocation(), 3.25)) { Kit.phys(c, e, dmg); blade(c, e); style(c, e, "w"); }
                }
                if (i == 15) LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tournoie 0,75 s : 2 coups de %.0f dégâts physiques autour d'elle, et détruit les projectiles ennemis.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_samira", "Charge sauvage", Material.LEATHER_BOOTS, AbilitySlot.E, new double[]{20, 18, 16, 14, 12}, 7.15, 0, DamageType.MAGICAL);
            resourceCost = 40;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 60, 70, 80, 90) + 0.20 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = dashing || Kit.immobilized(c) ? null : Kit.aimed(c, 7.15);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucun ennemi visé", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            List<LivingEntity> passed = new java.util.ArrayList<>();
            dashing = true; bombs = false;
            Kit.attackSpeed(c, Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40), 100);
            Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 0.8f, 1.5f);
            Fx.trail(c, Material.RED_STAINED_GLASS, 10);
            Kit.dashThrough(c, Kit.toward(c.getLocation(), e.getLocation()), 6.5, 16, 1.25, x -> {
                passed.add(x);
                Kit.magic(c, x, dmg); blade(c, x); style(c, x, "e");
                Fx.cut(x, Material.ORANGE_STAINED_GLASS, 2);
                return false;
            }, () -> {
                dashing = false;
                if (bombs && Samira.this.getAbility(1) instanceof Q q) q.detonate(c, s, passed);
                bombs = false;
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Traverse la cible : %.0f dégâts magiques et vitesse d'attaque +%.0f%% (5 s). Une élimination remet la recharge à zéro.",
                    dmg(s), Kit.at(getLevel(), 20, 25, 30, 35, 40));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_samira", "Gâchette infernale", Material.BLAZE_ROD, AbilitySlot.R, new double[]{5}, 0, 6, DamageType.PHYSICAL);
        }
        @Override public org.bukkit.Location getAoeTargetFor(Player p) { return p.getLocation(); }
        /** Recharge fixe. */
        @Override public double getCurrentCooldown(ChampionStats s) { return 5; }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 20, 40, 60) + 0.30 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (firing) { cancelCast(); return; }
            if (style < 6) { cancelCast(); Kit.msg(c, "Style S requis (" + GRADES[style] + ")", NamedTextColor.GRAY); return; }
            if (Kit.isDisarmed(c.getUniqueId()) || Kit.enemies(c, c.getLocation(), 6).stream().noneMatch(c::canSee)) {
                cancelCast(); Kit.msg(c, "Aucun ennemi à portée", NamedTextColor.GRAY); return;
            }
            deferCooldown();
            firing = true;
            BukkitTask[] task = new BukkitTask[1];
            List<Display> circle = Fx.ringOn(c, 6, Material.RED_CONCRETE, 46);
            Fx.disc(c.getLocation(), 6, Material.RED_STAINED_GLASS, 10);
            Fx.Model guns = guns(c.getLocation());
            Runnable end = () -> {
                guns.remove(); Fx.clear(circle);
                if (!firing) return;
                firing = false;
                clearStyle();
                triggerCooldown(c, s);
                if (c.isOnline() && Kit.hasChampion(c)) refreshSlot(c, 4);
            };
            task[0] = Kit.channel(c, 46, 1, false, i -> { // 2,28 s
                if (Kit.isDisarmed(c.getUniqueId())) { task[0].cancel(); end.run(); return; }
                LolPlugin.getInstance().getAutoAttackManager().triggerCooldown(c); // pas d'attaque pendant le tir
                guns.move(c.getLocation().add(0, 1.1, 0));
                guns.pose(36 * i, 0, 1, 1);
                if (i < 5 || i > 41 || (i - 5) % 4 != 0) return; // 10 tirs par ennemi, toutes les 0,2 s
                Location muzzle = c.getLocation().add(0, 1.1, 0);
                for (int k = 0; k < 3; k++) { // balles perdues, tout autour
                    double a = Math.toRadians(36 * i + 120 * k);
                    tracer(muzzle, muzzle.clone().add(6 * Math.cos(a), 0, 6 * Math.sin(a)), Material.YELLOW_STAINED_GLASS);
                }
                int shown = 0;
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.8f, 1.4f);
                for (var e : Kit.enemies(c, c.getLocation(), 6)) {
                    if (!c.canSee(e)) continue;
                    double dmg = dmg(s) * (Kit.isMinion(e) ? 0.25 : 1) * (crit() ? s.getFinalCritDamage() : 1);
                    leech(c, e, dmg, 0.5);
                    if (shown++ >= 8) continue; // au-delà, plus de traçantes
                    tracer(muzzle, e.getLocation().add(0, 1.1, 0), Material.ORANGE_CONCRETE);
                    Kit.impact(e, Material.ORANGE_STAINED_GLASS);
                }
            }, done -> end.run());
        }
        /** Deux pistolets qui tournoient, canons crachant le feu. */
        private Fx.Model guns(Location at) {
            List<Fx.Part> l = new java.util.ArrayList<>();
            for (int d = -1; d <= 1; d += 2) {
                l.add(new Fx.Part(Material.POLISHED_BLACKSTONE, 0, 0.1, 1.2 * d, 0.22, 0.24, 1.0));
                l.add(new Fx.Part(Material.GOLD_BLOCK, 0, 0.1, 1.75 * d, 0.28, 0.3, 0.16));
                l.add(new Fx.Part(Material.RED_CONCRETE, 0, -0.2, 0.8 * d, 0.2, 0.5, 0.22));
                l.add(new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0.1, 2.15 * d, 0.45, 0.45, 0.6));
            }
            return Fx.model(at, 0, 1, 48, l);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Style S requis. Tire 2,3 s sur tous les ennemis autour : 10 tirs de %.0f dégâts physiques chacun. Consomme le style.", dmg(s));
        }
    }
}
