package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.champion.kit.Stacks;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Corki, valeurs du wiki LoL. */
public final class Corki extends BaseChampion {

    /** Réduction d'armure et de RM en cours sur un champion (Gatling). */
    private record Shred(ChampionStats stats, double value, BukkitTask expiry) {}
    private final Map<UUID, Shred> shreds = new HashMap<>();
    private final Stacks gatling = new Stacks(4, 2000);
    private int missiles = 0; // le troisième projectile est un gros

    public Corki() {
        super("corki", "Corki", ChampionRole.MID,
                new ChampionStats(610, 52, 0, 27, 33, 0.644, 0, 325, 5.5, 5.5));
        getStats().setGrowthStats(100, 2.5, 4.5, 1.1, 0.028, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 350, 40, 7.4, 0.7);
    }

    class AA extends BasicAttackAbility {
        AA() { super("corki", Material.IRON_NUGGET, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            Kit.pure(c, t, 0.20 * dmg); // Munitions Hextech, critique compris
            if (Kit.isChampion(t) && Kit.rank(c, 4) > 0) getAbility(4).reduceCooldown(c, 2 + 4 * s.getFinalCritChance());
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_corki", "Bombe au phosphore", Material.GLOWSTONE, AbilitySlot.Q,
                    new double[]{9, 8.5, 8, 7.5, 7}, 8.25, 2.75, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewCircle(8.25, 2.75);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 60, 105, 150, 195, 240) + 1.25 * s.getBonusAD() + s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 8.25);
            double dmg = dmg(s);
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.8f);
            Kit.blast(c, at, 2.75, 5 + (int) Math.max(5, Kit.flatDistance(c.getLocation(), at) / 11 * 20), Material.YELLOW_STAINED_GLASS, l -> {
                for (LivingEntity e : l) { Kit.magic(c, e, dmg); Kit.reveal(c, e, 120); }
                Kit.reveal(c, at, 2.75, 120);
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bombe : %.0f dégâts magiques dans la zone ; les champions touchés sont révélés 6 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_corki", "Valkyrie", Material.ELYTRA, AbilitySlot.W,
                    new double[]{20, 18, 16, 14, 12}, 6, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{80, 85, 90, 95, 100};
            previewLine(6, 2);
        }
        private double tick(ChampionStats s) {
            return Kit.at(getLevel(), 30, 45, 60, 75, 90) + 0.40 * s.getBonusAD() + 0.30 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location from = c.getLocation().clone();
            double dist = Math.max(3, Math.min(6, Kit.flatDistance(from, Kit.ground(c, 6))));
            double dmg = tick(s);
            Kit.sound(c, Sound.ITEM_ELYTRA_FLYING, 0.6f, 1.6f);
            Kit.dashForward(c, dist, 6.5 + s.getFinalMovementSpeed() / 100, () -> {
                double done = Kit.flatDistance(from, c.getLocation());
                int n = (int) Math.max(1, Math.min(3, Math.ceil(done / 2)));
                List<Location> fires = new ArrayList<>();
                for (int i = 0; i < n; i++)
                    fires.add(from.clone().add(c.getLocation().toVector().subtract(from.toVector()).multiply((i + 0.5) / n)));
                Map<LivingEntity, Integer> burning = new HashMap<>(); // brûle encore 1 s après être sorti
                Kit.repeat(0, 10, 7, i -> {
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    Set<LivingEntity> in = new HashSet<>();
                    if (i < 5) for (Location l : fires) {
                        Kit.ring(l, 2, Material.MAGMA_BLOCK, 11);
                        in.addAll(Kit.enemies(c, l, 2));
                    }
                    burning.replaceAll((e, left) -> left - 1);
                    for (LivingEntity e : in) burning.put(e, 2);
                    burning.entrySet().removeIf(x -> x.getValue() < 0 || !Kit.isEnemy(c, x.getKey()));
                    for (LivingEntity e : burning.keySet()) Kit.magic(c, e, dmg);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vol en ligne qui laisse des flammes 2,5 s : %.0f dégâts magiques toutes les 0,5 s.", tick(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_corki", "Gatling", Material.IRON_HOE, AbilitySlot.E,
                    new double[]{12, 12, 12, 12, 12}, 6.9, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 5, 8.125, 11.25, 14.375, 17.5) + 0.15 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = tick(s), per = Kit.at(getLevel(), 3, 3.5, 4, 4.5, 5);
            Kit.repeat(0, 5, 16, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Kit.beam(c.getEyeLocation().subtract(0, 0.4, 0), Kit.facing(c), 6.5, Material.YELLOW_STAINED_GLASS, 3);
                Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_SNARE, 0.5f, 1.6f);
                for (LivingEntity e : Kit.cone(c, 6.9, 35)) {
                    Kit.phys(c, e, dmg);
                    shred(e, per * gatling.add(e));
                }
            });
        }
        /** Remplace la réduction en cours et repart pour 2 s. */
        private void shred(LivingEntity e, double value) {
            if (!Kit.isChampion(e)) return;
            UUID id = e.getUniqueId();
            Shred old = shreds.remove(id);
            if (old != null) { old.expiry().cancel(); add(old.stats(), old.value()); }
            ChampionStats st = Kit.stats((Player) e);
            add(st, -value);
            shreds.put(id, new Shred(st, value, Kit.later(40, () -> { shreds.remove(id); add(st, value); })));
        }
        private void add(ChampionStats st, double v) { st.addBonusArmor(v); st.addBonusMR(v); }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Mitraille devant lui 4 s : %.0f dégâts physiques au total et jusqu'à -%.0f armure et RM.",
                    tick(s) * 16, 4 * Kit.at(getLevel(), 3, 3.5, 4, 4.5, 5));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_corki", "Barrage de projectiles", Material.FIREWORK_ROCKET, AbilitySlot.R,
                    new double[]{20, 20, 20}, 13, 0, DamageType.PHYSICAL);
            resourceCost = 35; maxCharges = 4; chargeLockout = 2;
            previewLine(13, 0.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 190, 280) + 0.90 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean big = ++missiles >= 3;
            if (big) missiles = 0;
            double dmg = dmg(s) * (big ? 2 : 1), radius = big ? 3 : 1.5;
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, big ? 0.6f : 1.1f);
            Kit.shot(c, big ? 15 : 13, 0.4, 20, false, big ? Material.TNT : Material.FIREWORK_ROCKET, null, (hit, at) -> {
                Set<LivingEntity> all = new HashSet<>(hit);
                all.addAll(Kit.enemies(c, at, radius));
                for (LivingEntity e : all) Kit.phys(c, e, dmg);
                Kit.burst(at, Material.ORANGE_STAINED_GLASS, radius);
            });
            if (missiles == 2) Kit.msg(c, "🚀 Prochain projectile : le gros !", NamedTextColor.GOLD);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Roquette explosive (4 charges) : %.0f dégâts physiques. Une sur trois est énorme : %.0f. "
                    + "Attaquer un champion accélère le rechargement.", dmg(s), dmg(s) * 2);
        }
    }
}
