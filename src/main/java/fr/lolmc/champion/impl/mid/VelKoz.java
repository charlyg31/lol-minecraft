package fr.lolmc.champion.impl.mid;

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
        Kit.impact(t, Material.MAGENTA_STAINED_GLASS);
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
        private static final double SEGMENT = 2.55; // le projectile avance par tronçons, il peut se diviser entre deux
        private boolean flying, splitAsked;
        private long launchedAt;
        private int manaBack;
        Q() {
            super("q_velkoz", "Fission du plasma", Material.PRISMARINE_CRYSTALS, AbilitySlot.Q,
                    new double[]{7, 7, 7, 7, 7}, 11, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
            previewLine(11, 1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.90 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (flying && System.currentTimeMillis() - launchedAt < 3000) { // relance : division
                if (System.currentTimeMillis() - launchedAt < 450) { cancelCast(); return; } // 0,25 s après le tir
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
                fly(c, s, c.getEyeLocation(), c.getEyeLocation().getDirection(), 11, dmg, slow);
            });
        }
        private void fly(Player c, ChampionStats s, Location from, Vector dir, double left, double dmg, int slow) {
            double len = Math.min(SEGMENT, left);
            Kit.shotFrom(c, from, dir, len, 0.5, 17, false, Material.PRISMARINE_CRYSTALS, null, e -> strike(c, e, dmg, slow), (hits, end) -> {
                boolean wall = hits.isEmpty() && end.distance(from) < len - 0.3;
                if (hits.isEmpty() && !wall && !splitAsked && left - len > 0.05) { fly(c, s, end, dir, left - len, dmg, slow); return; }
                finish(c, s);
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Set<UUID> done = new HashSet<>(); // un ennemi n'est touché qu'une fois
                hits.forEach(e -> done.add(e.getUniqueId()));
                Vector f = Kit.flat(dir);
                for (int side = -1; side <= 1; side += 2)
                    Kit.shotFrom(c, end, new Vector(-f.getZ() * side, 0, f.getX() * side), 11, 0.45, 21, false, Material.PRISMARINE_CRYSTALS,
                            e -> !done.contains(e.getUniqueId()), e -> { done.add(e.getUniqueId()); strike(c, e, dmg, slow); }, null);
                Kit.burst(end, Material.PURPLE_STAINED_GLASS, 0.6);
            });
        }
        private void strike(Player c, LivingEntity e, double dmg, int slow) {
            Kit.magic(c, e, dmg);
            Kit.slowDecaying(e, 0.70, slow);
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
                Kit.later(5 + i * 4, () -> rip(c, part, dir, d1, opened, Material.PURPLE_STAINED_GLASS, 15));
                Kit.later(20 + i * 4, () -> rip(c, part, dir, d2, closed, Material.MAGENTA_STAINED_GLASS, 6));
            }
        }
        private void rip(Player c, Location part, Vector dir, double dmg, Set<UUID> hit, Material block, int ticks) {
            if (!c.isOnline() || !Kit.hasChampion(c)) return;
            Kit.beam(part.clone().add(0, 0.2, 0), dir, 2.75, block, ticks);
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
            Kit.blast(c, at, 2.25, 10 + (int) (6 * Math.min(1, dist / 8)), Material.PURPLE_STAINED_GLASS, hits -> {
                for (var e : hits) {
                    Kit.magic(c, e, dmg);
                    Kit.knockup(e, 15);
                    if (dist <= 3.5) Kit.push(e, dir, 1.5, 6, null); // lancé au contact : repousse un peu
                    stack(c, e);
                }
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.3f);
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
        R() {
            super("r_velkoz", "Désintégrateur de formes de vie", Material.END_CRYSTAL, AbilitySlot.R,
                    new double[]{100, 90, 80}, 15.5, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(15.5, 1.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 45, 70, 95) + 0.125 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (ray.active()) { // relance après 1 s : arrête le rayon
                if (System.currentTimeMillis() - startedAt < 1000) { cancelCast(); return; }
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
            channel = Kit.channel(c, 55, 5, true, i -> {
                if (i == 0) return; // 0,25 s de préparation
                dir[0] = Kit.flat(dir[0].clone().multiply(0.6).add(Kit.facing(c).multiply(0.4))); // suit le regard avec un retard
                Kit.beam(c.getLocation().add(0, 1, 0), dir[0], 15.5, i % 2 == 0 ? Material.MAGENTA_STAINED_GLASS : Material.PURPLE_STAINED_GLASS, 6);
                for (var e : Kit.inLine(c, c.getLocation(), dir[0], 15.5, 0.875)) {
                    if (isResearched(e)) Kit.pure(c, e, dmg); else Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.20, 20);
                    if (ticksOn.merge(e.getUniqueId(), 1, Integer::sum) % 3 == 0) stack(c, e); // un cumul toutes les 0,7 s environ
                }
            }, done -> stop(c, s));
        }
        private void stop(Player c, ChampionStats s) {
            channel = null;
            clearCostOverride();
            ray.close();
            if (!isOnCooldown(c)) triggerCooldown(c, s);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rayon qui suit le regard pendant 2,5 s : %.0f dégâts magiques par quart de seconde et ralentissement de 20%%. "
                    + "Dégâts bruts contre un champion étudié (3 cumuls du passif). Relance pour arrêter.", dmg(s));
        }
    }
}
