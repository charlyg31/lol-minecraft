package fr.lolmc.champion.impl.mid;

import fr.lolmc.util.TargetingUtil;
import java.util.List;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Vel'Koz, valeurs du wiki LoL. */
public final class VelKoz extends BaseChampion {

    // Passif Décomposition organique : 3 sorts = dégâts bruts ; un champion ainsi étudié (7 s) subit le R en dégâts bruts
    private final Stacks stacks = new Stacks(3, 7000);
    private final Map<UUID, Long> researched = new HashMap<>();

    /** Boule de plasma à noyau clair. */
    private static final List<Fx.Part> PLASMA = List.of(
            new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0, 0, 0.9, 0.9, 0.9), new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0, 0, 0.85, 0.85, 0.85, 0.78),
            new Fx.Part(Material.PEARLESCENT_FROGLIGHT, 0, 0, 0, 0.45, 0.45, 0.45), new Fx.Part(Material.MAGENTA_CONCRETE, 0, 0, -0.7, 0.25, 0.25, 0.7));
    /** Rayon de 15,5 blocs, large comme la zone de dégâts, sorti d'un œil à trois tentacules. */
    private static final List<Fx.Part> RAY = List.of(
            new Fx.Part(Material.WHITE_CONCRETE, 0, 0, 8.4, 0.35, 0.35, 14.2), new Fx.Part(Material.PINK_STAINED_GLASS, 0, 0, 8.4, 0.8, 0.6, 14.2),
            new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0, 8.5, 1.75, 0.8, 14), new Fx.Part(Material.PURPLE_CONCRETE, 0, 0, 0.85, 0.8, 0.8, 0.35),
            new Fx.Part(Material.PEARLESCENT_FROGLIGHT, 0, 0, 1.05, 0.5, 0.5, 0.2), new Fx.Part(Material.PURPLE_CONCRETE, 0, 0.75, 1.0, 0.2, 0.2, 1.2, 0.35),
            new Fx.Part(Material.PURPLE_CONCRETE, 0.7, -0.35, 1.0, 0.2, 0.2, 1.2, -0.2), new Fx.Part(Material.PURPLE_CONCRETE, -0.7, -0.35, 1.0, 0.2, 0.2, 1.2, -0.2));

    private static float yaw(Vector dir) { return (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())); }
    /** Boule de plasma qui file à {@code perTick} blocs par tick ; à retirer à l'arrêt du projectile. */
    private static Fx.Model plasma(Location from, Vector dir, double perTick, double range, double scale) {
        int ticks = (int) Math.ceil(range / perTick);
        float yaw = from.clone().setDirection(dir).getYaw(), pitch = from.clone().setDirection(dir).getPitch();
        Fx.Model m = Fx.model(from, yaw, scale, ticks + 2, PLASMA);
        m.pose(yaw, pitch, scale, 1);
        Vector step = dir.clone().normalize().multiply(perTick);
        Kit.repeat(0, 1, ticks, i -> { if (m.alive()) m.move(from.clone().add(step.clone().multiply(i + 1))); });
        return m;
    }

    public VelKoz() {
        super("velkoz", "Vel'Koz", ChampionRole.MID,
                new ChampionStats(590, 55, 0, 22, 30, 0.643, 0, 340, 5.25, 5.5));
        getStats().setGrowthStats(102, 3.1416, 4.7, 1.3, 0.0159, 0.55);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 469, 21, 8, 0.8);
    }

    private void stack(Player c, LivingEntity t) {
        if (!Kit.alive(t) || stacks.add(t) < 3) return;
        stacks.consume(t);
        Kit.pure(c, t, Kit.byLevel(c, 35, 205) + 0.65 * getStats().getFinalAP());
        Fx.explode(t.getLocation(), 1.3, Material.MAGENTA_STAINED_GLASS, Material.PURPLE_CONCRETE);
        if (Kit.isChampion(t)) Fx.itemOn(t, Material.ENDER_EYE, 2.75, 0.75, 140); // étudié pendant 7 s
        if (Kit.isChampion(t)) researched.put(t.getUniqueId(), System.currentTimeMillis() + 7000);
    }
    private boolean isResearched(LivingEntity t) { return researched.getOrDefault(t.getUniqueId(), 0L) > System.currentTimeMillis(); }

    class AA extends BasicAttackAbility {
        AA() { super("velkoz", Material.AMETHYST_SHARD, 6.55, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (stacks.get(t) > 0) stacks.add(t.getUniqueId(), 0); // l'attaque prolonge les cumuls
        }
    }

    class Q extends BaseAbility {
        private boolean flying, splitAsked;
        private long launchedAt;
        private int manaBack;
        private Fx.Model bolt;
        Q() {
            super("q_velkoz", "Fission du plasma", Material.PRISMARINE_CRYSTALS, AbilitySlot.Q,
                    new double[]{7, 7, 7, 7, 7}, 11, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
            previewLine(11, 1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.90 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (flying && System.currentTimeMillis() - launchedAt < 3000) { // relance : division
                if (System.currentTimeMillis() - launchedAt < 500) { cancelCast(); return; } // 0,25 s après le tir
                deferCooldown();
                splitAsked = true;
                return;
            }
            flying = true; splitAsked = false; manaBack = 0;
            launchedAt = System.currentTimeMillis();
            deferCooldown();
            double dmg = dmg(s);
            int slow = (int) Kit.at(getLevel(), 20, 28, 36, 44, 52);
            Kit.later(1, () -> { if (flying) overrideCost(0); });
            Kit.later(5, () -> {
                if (!Kit.alive(c)) { finish(c, s); return; }
                Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 0.8f, 1.6f);
                Location from = c.getEyeLocation();
                bolt = plasma(from, from.getDirection(), 0.65, 11, 0.8);
                fly(c, s, from, from.getDirection(), dmg, slow);
            });
        }
        private void fly(Player c, ChampionStats s, Location from, Vector dir, double dmg, int slow) {
            boolean[] cut = {false}; // divisé par la relance : le projectile d'origine ne touche plus rien
            TargetingUtil.launchSkillshot(c, from, dir, 11, 0.5, false, travelled -> {
                if (splitAsked && !cut[0]) {
                    cut[0] = true;
                    split(c, s, from.clone().add(dir.clone().normalize().multiply(travelled)), dir, List.of(), dmg, slow);
                }
                return cut[0] ? 1e6 : 13; // achève aussitôt la course devenue inutile
            }, null, 0, null, e -> !cut[0], e -> strike(c, e, dmg, slow), (hits, end) -> {
                if (!cut[0]) split(c, s, end, dir, hits, dmg, slow);
            });
        }
        private void split(Player c, ChampionStats s, Location end, Vector dir, List<LivingEntity> hits, double dmg, int slow) {
            finish(c, s);
            bolt.remove();
            if (!c.isOnline() || !Kit.hasChampion(c)) return;
            Set<UUID> done = new HashSet<>(); // un ennemi n'est touché qu'une fois
            hits.forEach(e -> done.add(e.getUniqueId()));
            Vector f = Kit.flat(dir);
            Vector side = new Vector(-f.getZ(), 0, f.getX());
            // La boule enfle 0,25 s, en montrant les deux directions, puis se divise
            Fx.sphere(end, 0.7, Material.MAGENTA_STAINED_GLASS, 8);
            Fx.beam(end.clone().subtract(side.clone().multiply(1.5)), side, 3, 0.2, Material.PINK_STAINED_GLASS, null, 7);
            Kit.later(5, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (int k = -1; k <= 1; k += 2) {
                    Vector out = side.clone().multiply(k);
                    Fx.Model half = plasma(end, out, 1.05, 11, 0.6);
                    Kit.shotFrom(c, end, out, 11, 0.45, 21, false, null, e -> !done.contains(e.getUniqueId()),
                            e -> { done.add(e.getUniqueId()); strike(c, e, dmg, slow); }, (h, stop) -> half.remove());
                }
            });
        }
        private void strike(Player c, LivingEntity e, double dmg, int slow) {
            Kit.magic(c, e, dmg);
            Kit.slowDecaying(e, 0.70, slow);
            Fx.scatter(e.getLocation().add(0, 0.8, 0), 0.9, Material.MAGENTA_STAINED_GLASS, 8);
            stack(c, e);
            if (!Kit.alive(e) && manaBack++ < 3) Kit.resource(c, Kit.at(getLevel(), 20, 22.5, 25, 27.5, 30));
        }
        private void finish(Player c, ChampionStats s) {
            if (!flying) return;
            flying = false;
            clearCostOverride();
            triggerCooldown(c, s);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projectile qui se divise en deux à angle droit en touchant, en fin de course ou à la relance : "
                    + "%.0f dégâts magiques et ralentissement de 70%% qui s'estompe.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_velkoz", "Ouverture de faille", Material.CRYING_OBSIDIAN, AbilitySlot.W,
                    new double[]{19, 18, 17, 16, 15}, 11, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            maxCharges = 2; chargeLockout = 1.5;
            previewLine(11, 1.75);
        }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 30, 50, 70, 90, 110) + 0.20 * s.getFinalAP(); }
        private double second(ChampionStats s) { return Kit.at(getLevel(), 45, 75, 105, 135, 165) + 0.25 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double d1 = first(s), d2 = second(s);
            Location from = c.getLocation().clone();
            Vector dir = Kit.facing(c);
            Set<UUID> opened = new HashSet<>(), closed = new HashSet<>();
            Kit.sound(c, Sound.BLOCK_PORTAL_TRIGGER, 0.4f, 1.8f);
            for (int i = 0; i < 4; i++) { // la faille s'ouvre de proche en proche, puis explose 0,75 s plus tard
                Location part = from.clone().add(dir.clone().multiply(2.75 * i));
                Kit.later(5 + i * 4, () -> rip(c, part, dir, d1, opened, false));
                Kit.later(20 + i * 4, () -> rip(c, part, dir, d2, closed, true));
            }
        }
        /** Faille ouverte sur un tronçon : sol noir bordé de violet, fissuré au milieu. */
        private static final List<Fx.Part> RIFT = List.of(
                new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0.04, 1.375, 1.75, 0.04, 2.75), new Fx.Part(Material.BLACK_CONCRETE, 0, 0.07, 1.375, 0.9, 0.04, 2.75),
                new Fx.Part(Material.MAGENTA_CONCRETE, 0.87, 0.1, 1.375, 0.09, 0.14, 2.75), new Fx.Part(Material.MAGENTA_CONCRETE, -0.87, 0.1, 1.375, 0.09, 0.14, 2.75));
        private void rip(Player c, Location part, Vector dir, double dmg, Set<UUID> hit, boolean explode) {
            if (!c.isOnline() || !Kit.hasChampion(c)) return;
            Location mid = part.clone().add(dir.clone().multiply(1.375));
            if (explode) {
                Fx.spikes(mid, 0.95, 5, Material.MAGENTA_STAINED_GLASS, 4);
                Fx.scatter(mid, 1, Material.PURPLE_CONCRETE, 5);
            } else {
                Fx.model(part, yaw(dir), 1, 15, RIFT); // reste ouverte jusqu'à l'explosion
                Fx.crack(part, dir, 2.75, Material.PEARLESCENT_FROGLIGHT, 8);
            }
            for (var e : Kit.inLine(c, part, dir, 2.75, 0.875))
                if (hit.add(e.getUniqueId())) { Kit.magic(c, e, dmg); stack(c, e); }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ouvre une faille : %.0f dégâts magiques, puis elle explose : %.0f. 2 charges.", first(s), second(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_velkoz", "Dislocation tectonique", Material.POINTED_DRIPSTONE, AbilitySlot.E,
                    new double[]{12, 11.5, 11, 10.5, 10}, 8, 2.25, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewCircle(8, 2.25);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 100, 130, 160, 190) + 0.30 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, 8);
            double dist = Kit.flatDistance(c.getLocation(), at);
            Vector dir = Kit.toward(c.getLocation(), at);
            Kit.sound(c, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 0.7f, 1.5f);
            // 0,25 s de lancement, puis l'annonce apparaît et l'impact suit 0,25 à 0,55 s après selon la distance
            int travel = 5 + (int) Math.round(6 * Math.min(1, dist / 8));
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location eye = c.getEyeLocation();
                Fx.Model orb = Fx.model(eye, 0, 0.7, travel + 1, PLASMA);
                Vector path = at.clone().add(0, 0.5, 0).toVector().subtract(eye.toVector());
                Kit.repeat(0, 1, travel, i -> {
                    double k = (i + 1.0) / travel;
                    orb.move(eye.clone().add(path.clone().multiply(k)).add(0, 6 * k * (1 - k), 0));
                });
                Kit.blast(c, at, 2.25, travel, Material.PURPLE_STAINED_GLASS, hits -> {
                    Fx.spikes(at, 1.9, 10, Material.PURPLE_CONCRETE, 7);
                    Fx.pillar(at, 1.2, 3.5, Material.MAGENTA_STAINED_GLASS, 10);
                    for (var e : hits) {
                        Kit.magic(c, e, dmg);
                        Kit.knockup(e, 15);
                        if (dist <= 3.5) Kit.push(e, dir, 1.5, 6, null); // lancé au contact : repousse un peu
                        stack(c, e);
                    }
                    Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.3f);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fait exploser une zone : %.0f dégâts magiques et projection en l'air (0,75 s).", dmg(s));
        }
    }

    class R extends BaseAbility {
        private final Recast ray = new Recast();
        private BukkitTask channel;
        private long startedAt;
        private Fx.Model beam;
        R() {
            super("r_velkoz", "Désintégrateur de formes de vie", Material.END_CRYSTAL, AbilitySlot.R,
                    new double[]{100, 90, 80}, 15.5, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(15.5, 1.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 45, 70, 95) + 0.125 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (ray.active()) { // relance après 1 s : arrête le rayon
                if (System.currentTimeMillis() - startedAt < 1250) { cancelCast(); return; } // 0,25 s de préparation comprise
                deferCooldown();
                if (channel != null) channel.cancel();
                stop(c, s);
                return;
            }
            deferCooldown();
            startedAt = System.currentTimeMillis();
            ray.open(120, () -> stop(c, s));
            Kit.later(1, () -> { if (ray.active()) overrideCost(0); });
            double dmg = dmg(s);
            Vector[] dir = {Kit.facing(c)};
            Map<UUID, Integer> ticksOn = new HashMap<>();
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.4f);
            Fx.orbit(c, Material.AMETHYST_SHARD, 3, 1.1, 5);
            Fx.sphere(c.getLocation().add(0, 1, 0).add(dir[0].clone().multiply(1.2)), 0.7, Material.MAGENTA_STAINED_GLASS, 8);
            // 0,25 s de préparation puis 2,6 s de rayon, un coup tous les quarts de seconde dès l'ouverture
            channel = Kit.channel(c, 57, 1, true, tick -> {
                if (tick < 5) return;
                dir[0] = Kit.flat(dir[0].clone().multiply(0.9).add(Kit.facing(c).multiply(0.1))); // suit le regard avec un retard
                Location eye = c.getLocation().add(0, 0.8, 0); // sous les yeux : ne bouche pas la vue
                if (beam == null) beam = Fx.model(eye, yaw(dir[0]), 1, 58, RAY);
                beam.move(eye);
                beam.pose(yaw(dir[0]), 0, 1, 1);
                if (tick % 5 != 0) return;
                Fx.scatter(eye.clone().add(dir[0].clone().multiply(15)).subtract(0, 0.8, 0), 1, Material.MAGENTA_STAINED_GLASS, 4);
                for (var e : Kit.inLine(c, c.getLocation(), dir[0], 15.5, 0.875)) {
                    if (isResearched(e)) Kit.pure(c, e, dmg); else Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.20, 20);
                    if (ticksOn.merge(e.getUniqueId(), 1, Integer::sum) % 3 == 0) stack(c, e); // un cumul toutes les 0,7 s environ
                }
            }, done -> stop(c, s));
        }
        private void stop(Player c, ChampionStats s) {
            channel = null;
            if (beam != null) { beam.remove(); beam = null; }
            clearCostOverride();
            ray.close();
            if (!isOnCooldown(c)) triggerCooldown(c, s);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rayon qui suit le regard pendant 2,6 s : %.0f dégâts magiques par quart de seconde et ralentissement de 20%%. "
                    + "Dégâts bruts contre un champion étudié (3 cumuls du passif). Relance pour arrêter.", dmg(s));
        }
    }
}
