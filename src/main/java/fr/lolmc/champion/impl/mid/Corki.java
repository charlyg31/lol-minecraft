package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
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

    private static final List<Fx.Part> BOMB = List.of(
            new Fx.Part(Material.GLOWSTONE, 0, 0, 0, 0.5, 0.5, 0.7), new Fx.Part(Material.IRON_BLOCK, 0, 0, 0.4, 0.35, 0.35, 0.25),
            new Fx.Part(Material.GRAY_CONCRETE, 0, 0, -0.5, 0.7, 0.08, 0.3), new Fx.Part(Material.GRAY_CONCRETE, 0, 0, -0.5, 0.08, 0.7, 0.3));
    /** Petit avion, sous ses pieds pendant la Valkyrie. */
    private static final List<Fx.Part> PLANE = List.of(
            new Fx.Part(Material.ORANGE_TERRACOTTA, 0, 0.35, 0, 0.8, 0.6, 2.4), new Fx.Part(Material.IRON_BLOCK, 0, 0.35, 1.35, 0.6, 0.45, 0.4),
            new Fx.Part(Material.BLACK_CONCRETE, 0, 0.35, 1.62, 1.3, 0.1, 0.06), new Fx.Part(Material.ORANGE_TERRACOTTA, 0, 0.45, 0.3, 3.4, 0.1, 0.8),
            new Fx.Part(Material.WHITE_CONCRETE, 1.45, 0.47, 0.3, 0.3, 0.12, 0.82), new Fx.Part(Material.WHITE_CONCRETE, -1.45, 0.47, 0.3, 0.3, 0.12, 0.82),
            new Fx.Part(Material.ORANGE_TERRACOTTA, 0, 0.5, -1.2, 1.3, 0.08, 0.4), new Fx.Part(Material.WHITE_CONCRETE, 0, 0.8, -1.25, 0.08, 0.6, 0.4));
    private static List<Fx.Part> missile(double k, Material head) {
        return List.of(new Fx.Part(Material.WHITE_CONCRETE, 0, 0, 0, 0.3 * k, 0.3 * k, 0.9 * k), new Fx.Part(head, 0, 0, 0.55 * k, 0.24 * k, 0.24 * k, 0.3 * k),
                new Fx.Part(head, 0, 0, -0.4 * k, 0.75 * k, 0.06 * k, 0.25 * k), new Fx.Part(head, 0, 0, -0.4 * k, 0.06 * k, 0.75 * k, 0.25 * k),
                new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0, -0.8 * k, 0.24 * k, 0.24 * k, 0.6 * k));
    }

    /** Modèle qui avance avec le projectile ; à retirer quand celui-ci s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double speed, double range, List<Fx.Part> parts) {
        Location l = from.clone().setDirection(dir);
        int ticks = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(from, l.getYaw(), 1, ticks + 3, parts);
        m.pose(l.getYaw(), l.getPitch(), 1, 1);
        Vector step = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, ticks, i -> m.move(from.clone().add(step.clone().multiply(i + 1))));
        return m;
    }

    /** Fait voler un modèle en cloche jusqu'à {@code to}, où il arrive après {@code ticks}. */
    private static void lob(Location from, Location to, int ticks, double height, List<Fx.Part> parts) {
        Fx.Model m = Fx.model(from, 0, 1, ticks + 3, parts);
        Vector v = to.toVector().subtract(from.toVector());
        Kit.repeat(1, 1, ticks, i -> {
            double k = (i + 1.0) / ticks;
            m.move(from.clone().add(v.clone().multiply(k)).add(0, 4 * height * k * (1 - k), 0));
            if (i % 2 == 0) m.pose(i * 25, i * 40, 1, 2);
            if (i + 1 >= ticks) m.remove();
        });
    }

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
            int delay = 5 + (int) Math.max(5, Kit.flatDistance(c.getLocation(), at) / 11 * 20);
            lob(c.getEyeLocation(), at, delay, 2, BOMB);
            Kit.blast(c, at, 2.75, delay, Material.YELLOW_STAINED_GLASS, l -> {
                for (LivingEntity e : l) { Kit.magic(c, e, dmg); Kit.reveal(c, e, 120); }
                Kit.reveal(c, at, 2.75, 120);
                Fx.sphere(at.clone().add(0, 0.6, 0), 1.7, Material.YELLOW_STAINED_GLASS, 10);
                Fx.scatter(at, 2.75, Material.GLOWSTONE, 10);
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
            Vector dir = Kit.facing(c);
            double speed = 6.5 + s.getFinalMovementSpeed() / 100;
            int flight = (int) Math.ceil(dist / speed * 20) + 1, n = (int) Math.ceil(dist / 2);
            boolean[] flying = {true};
            Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, flight + 4, PLANE).ride(c, 1, flight);
            Kit.dashForward(c, dist, speed, () -> flying[0] = false);
            // Les flammes tombent au passage ; chacune brûle 2,5 s
            Map<Location, Integer> fires = new HashMap<>(); // foyer → instant de sa chute
            Map<LivingEntity, Integer> burning = new HashMap<>(); // brûle encore 1 s après être sorti
            int[] first = {-1};
            Kit.repeat(0, 1, flight + 75, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                if (flying[0] && i <= flight && Kit.alive(c)) {
                    double done = Kit.flatDistance(from, c.getLocation());
                    while (fires.size() < n && done >= (fires.size() + 0.5) * dist / n) {
                        Location l = from.clone().add(dir.clone().multiply((fires.size() + 0.5) * dist / n));
                        fires.put(l, i);
                        if (first[0] < 0) first[0] = i;
                        Kit.ring(l, 2, Material.MAGMA_BLOCK, 50);
                        Fx.disc(l, 2, Material.ORANGE_STAINED_GLASS, 50);
                        Fx.spikes(l, 1.7, 5, Material.ORANGE_STAINED_GLASS, 40);
                    }
                }
                if (first[0] < 0 || (i - first[0]) % 10 != 0) return;
                Set<LivingEntity> in = new HashSet<>();
                fires.forEach((l, since) -> { if (i - since < 50) in.addAll(Kit.enemies(c, l, 2)); });
                burning.replaceAll((e, left) -> left - 1);
                for (LivingEntity e : in) burning.put(e, 2);
                burning.entrySet().removeIf(x -> x.getValue() < 0 || !Kit.isEnemy(c, x.getKey()));
                for (LivingEntity e : List.copyOf(burning.keySet())) Kit.magic(c, e, dmg);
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
                // Rafale balayant le cône, dont les bords sont tracés au sol
                Location gun = c.getEyeLocation().subtract(0, 0.5, 0);
                Vector look = Kit.facing(c);
                for (int k = -1; k <= 1; k++)
                    Fx.thrust(gun, look.clone().rotateAroundY(Math.toRadians(11 * k + (i % 3 - 1) * 5)), 6.9, 0.12, k == 0 ? Material.YELLOW_CONCRETE : Material.YELLOW_STAINED_GLASS);
                for (int k = -1; k <= 1; k += 2)
                    Fx.beam(c.getLocation().add(0, 0.1, 0), look.clone().rotateAroundY(Math.toRadians(17.5 * k)), 6.9, 0.12, Material.ORANGE_STAINED_GLASS, null, 7);
                Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_SNARE, 0.5f, 1.6f);
                for (LivingEntity e : Kit.cone(c, 6.9, 35)) {
                    Kit.phys(c, e, dmg);
                    shred(e, per * gatling.add(e));
                    if (i % 4 == 3) Fx.scatter(e.getLocation().add(0, 0.8, 0), 0.9, Material.IRON_BLOCK, 4); // éclats d'armure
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
            Fx.Model rocket = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 20, big ? 15 : 13, missile(big ? 2.2 : 1.2, big ? Material.RED_CONCRETE : Material.ORANGE_CONCRETE));
            Kit.shot(c, big ? 15 : 13, 0.4, 20, false, null, null, (hit, at) -> {
                rocket.remove();
                Set<LivingEntity> all = new HashSet<>(hit);
                all.addAll(Kit.enemies(c, at, radius));
                for (LivingEntity e : all) Kit.phys(c, e, dmg);
                Fx.explode(at.clone().subtract(0, 0.8, 0), radius, Material.ORANGE_STAINED_GLASS, big ? Material.MAGMA_BLOCK : Material.GRAY_CONCRETE);
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, big ? 1.3f : 0.7f, big ? 0.8f : 1.4f);
            });
            if (missiles == 2) Fx.itemOn(c, Material.TNT, 2.7, 0.7, 60);
            if (missiles == 2) Kit.msg(c, "🚀 Prochain projectile : le gros !", NamedTextColor.GOLD);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Roquette explosive (4 charges) : %.0f dégâts physiques. Une sur trois est énorme : %.0f. "
                    + "Attaquer un champion accélère le rechargement.", dmg(s), dmg(s) * 2);
        }
    }
}
