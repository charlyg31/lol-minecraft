package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Cassiopeia, valeurs du wiki LoL. */
public final class Cassiopeia extends BaseChampion {

    // Passif Grâce serpentine : bonus de vitesse plus efficaces selon le niveau
    private double appliedGrace = 0;
    private final Map<UUID, Long> poisoned = new HashMap<>();
    private final Map<UUID, BukkitTask> blastDots = new HashMap<>();

    private static final Material VENOM = Material.LIME_STAINED_GLASS;
    /** Goutte de venin. */
    private static final List<Fx.Part> DROP = List.of(
            new Fx.Part(Material.SLIME_BLOCK, 0, 0, 0, 0.35, 0.35, 0.5), new Fx.Part(VENOM, 0, 0, -0.4, 0.22, 0.22, 0.5));
    /** Nappe de miasmes et ses volutes. */
    private static final List<Fx.Part> MIASMA = List.of(
            new Fx.Part(Material.GREEN_STAINED_GLASS, 0, 0.05, 0, 3.3, 0.08, 3.3), new Fx.Part(VENOM, 0.6, 0.45, 0.4, 1.0, 0.6, 1.0, 0.4),
            new Fx.Part(Material.GREEN_STAINED_GLASS, -0.7, 0.7, -0.3, 0.7, 0.7, 0.7, 0.7));
    /** Cobra à la coiffe dressée, gueule ouverte. */
    private static final List<Fx.Part> COBRA = List.of(
            new Fx.Part(Material.LIME_TERRACOTTA, 0, 0, -0.35, 2.4, 1.9, 0.25), new Fx.Part(Material.YELLOW_TERRACOTTA, 0, -0.1, -0.2, 1.4, 1.5, 0.15),
            new Fx.Part(Material.GREEN_TERRACOTTA, 0, 1.0, -0.35, 1.5, 0.4, 0.25), new Fx.Part(Material.LIME_TERRACOTTA, 0, -1.5, -0.4, 1.0, 1.5, 0.4, 0.25),
            new Fx.Part(Material.GREEN_TERRACOTTA, 0, 0.55, 0.45, 1.1, 0.5, 1.4, -0.2), new Fx.Part(Material.GREEN_TERRACOTTA, 0, -0.2, 0.35, 0.95, 0.2, 1.2, 0.45),
            new Fx.Part(Material.RED_CONCRETE, 0, 0.1, 0.2, 0.7, 0.5, 0.7), new Fx.Part(Material.SEA_LANTERN, 0.42, 0.75, 0.75, 0.25, 0.2, 0.35),
            new Fx.Part(Material.SEA_LANTERN, -0.42, 0.75, 0.75, 0.25, 0.2, 0.35), new Fx.Part(Material.QUARTZ_BLOCK, 0.32, 0.2, 1.05, 0.12, 0.5, 0.12),
            new Fx.Part(Material.QUARTZ_BLOCK, -0.32, 0.2, 1.05, 0.12, 0.5, 0.12));
    /** Gangue de pierre autour d'une cible pétrifiée. */
    private static final List<Fx.Part> STATUE = List.of(
            new Fx.Part(Material.STONE, 0, 0.12, 0, 1.1, 0.24, 1.1), new Fx.Part(Material.ANDESITE, 0.16, 0.5, 0, 0.32, 0.7, 0.36),
            new Fx.Part(Material.STONE, -0.16, 0.45, 0, 0.32, 0.6, 0.36), new Fx.Part(Material.STONE, 0, 1.1, 0, 0.6, 0.6, 0.38),
            new Fx.Part(Material.ANDESITE, 0.42, 1.1, 0.05, 0.28, 0.75, 0.32), new Fx.Part(Material.COBBLESTONE, -0.42, 1.0, 0.05, 0.28, 0.55, 0.32),
            new Fx.Part(Material.STONE, 0, 1.85, -0.05, 0.56, 0.35, 0.5));

    public Cassiopeia() {
        super("cassiopeia", "Cassiopeia", ChampionRole.MID,
                new ChampionStats(610, 53, 0, 18, 32, 0.647, 0, 335, 5.5, 5.5));
        getStats().setGrowthStats(98, 3, 4.7, 1.3, 0.015, 0.5);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("cassiopeia", Material.SPIDER_EYE, 6.8, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W());
        setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 450, 40, 8, 0.8);
    }

    private double lvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }
    /** Lance un modèle en cloche : il arrive en {@code to} après exactement {@code ticks}, en tournant sur lui-même. */
    private static void lob(Fx.Model m, Location from, Location to, double height, double scale, int ticks) {
        Vector v = to.toVector().subtract(from.toVector());
        double yaw = Math.toDegrees(Math.atan2(-v.getX(), v.getZ()));
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            double x = (i + 1) / (double) ticks;
            m.move(from.clone().add(v.clone().multiply(x)).add(0, 4 * height * x * (1 - x), 0));
            if (i % 2 == 0) m.pose(yaw, i >= ticks - 2 ? 0 : 30 * i, scale, 2);
        });
    }
    private void poison(LivingEntity e, int ticks) {
        poisoned.merge(e.getUniqueId(), System.currentTimeMillis() + ticks * 50L, Math::max);
    }
    private boolean isPoisoned(LivingEntity e) { return poisoned.getOrDefault(e.getUniqueId(), 0L) > System.currentTimeMillis(); }

    @Override public void onTick(Player self) {
        double want = lvl(0.05, 0.356);
        if (want != appliedGrace) { getStats().addMsBonusEfficiency(want - appliedGrace); appliedGrace = want; }
        poisoned.values().removeIf(t -> t < System.currentTimeMillis());
    }

    class Q extends BaseAbility {
        Q() {
            super("q_cassiopeia", "Bombe nocive", Material.POISONOUS_POTATO, AbilitySlot.Q,
                    new double[]{3.5, 3.5, 3.5, 3.5, 3.5}, 8.5, 2, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewCircle(8.5, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 100, 135, 170, 205) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), ms = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            Location at = Kit.ground(c, 8.5);
            Kit.sound(c, Sound.ENTITY_SPIDER_AMBIENT, 0.8f, 1.4f);
            Kit.blast(c, at, 2, 13, Material.GREEN_STAINED_GLASS, l -> { // incantation 0,25 s et délai 0,4 s
                Fx.sphere(at.clone().add(0, 0.5, 0), 1.3, VENOM, 9);
                Fx.spikes(at, 1.8, 9, Material.SLIME_BLOCK, 3);
                boolean champion = false;
                for (var e : l) {
                    champion |= Kit.isChampion(e);
                    poison(e, 60);
                    // Un nouveau poison remplace le précédent
                    // 7 coups en 3 s : un tous les 0,429 s
                    BukkitTask old = blastDots.put(e.getUniqueId(), Kit.repeat(1, 1, 60, i -> {
                        if ((i + 1) * 7 / 60 > i * 7 / 60 && Kit.alive(e) && Kit.isEnemy(c, e)) Kit.magic(c, e, dmg / 7);
                    }));
                    if (Kit.alive(e)) Fx.itemOn(e, Material.SPIDER_EYE, 2.7, 0.55, 60);
                    if (old != null) old.cancel();
                }
                if (champion && Kit.alive(c)) Kit.speedDecaying(c, ms, 60);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Explosion toxique : empoisonne 3 s pour %.0f dégâts magiques. Toucher un champion accélère Cassiopeia de %.0f%%.",
                    dmg(s), Kit.at(getLevel(), 30, 35, 40, 45, 50));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_cassiopeia", "Miasmes", Material.LINGERING_POTION, AbilitySlot.W,
                    new double[]{24, 22, 20, 18, 16}, 7, 2, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
            previewCircle(7, 2);
        }
        private double dps(ChampionStats s) { return Kit.at(getLevel(), 20, 25, 30, 35, 40) + 0.10 * s.getFinalAP(); }
        private double slow() { return Kit.at(getLevel(), 0.40, 0.50, 0.60, 0.70, 0.80); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double tick = dps(s) / 4, slow = slow();
            Location aim = Kit.ground(c, 7);
            double dist = Math.max(5, Kit.flatDistance(c.getLocation(), aim));
            // 7 jets en arc de cercle devant elle
            List<Location> spots = new ArrayList<>();
            for (int i = -3; i <= 3; i++) {
                Location p = c.getLocation().add(Kit.facing(c).rotateAroundY(Math.toRadians(15 * i)).multiply(dist));
                p.setY(aim.getY());
                spots.add(p);
            }
            Kit.sound(c, Sound.ENTITY_LLAMA_SPIT, 1f, 0.6f);
            int flight = Math.max(3, (int) Math.round(dist / 30 * 20));
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                for (Location p : spots) {
                    Fx.Model drop = Fx.model(c.getEyeLocation(), 0, 1, flight + 1, DROP);
                    lob(drop, c.getEyeLocation(), p, 0.8, 1, flight);
                }
            });
            Kit.later(5 + flight, () -> {
                for (int k = 0; k < 7; k++) {
                    double yaw = 15 * k + 90 * (k % 4);
                    Fx.Model cloud = Fx.model(spots.get(k).clone().add(0, 0.012 * k, 0), yaw, 0.2, 100, MIASMA);
                    Kit.later(2, () -> cloud.pose(yaw, 0, 1, 5));
                    Kit.later(8, () -> cloud.pose(yaw + 60, 0, 1, 85));
                    Kit.later(94, () -> cloud.pose(yaw + 60, 0, 0.1, 5));
                }
                Kit.repeat(0, 1, 100, i -> {
                    if (i > 0 && i * 19 / 100 == (i - 1) * 19 / 100) return; // 19 coups en 5 s (un tous les 0,263 s)
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    Set<LivingEntity> in = new LinkedHashSet<>();
                    for (Location p : spots) in.addAll(Kit.enemies(c, p, 2));
                    for (var e : in) {
                        poison(e, 10);
                        Kit.slow(e, slow * (1 - i / 100.0), 7);
                        Kit.magic(c, e, tick);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Nuages toxiques en arc pendant 5 s : %.0f dégâts magiques par seconde, poison et ralentissement de %.0f%% (dégressif).", dps(s), 100 * slow());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_cassiopeia", "Morsure fatale", Material.GHAST_TEAR, AbilitySlot.E,
                    new double[]{0.75, 0.75, 0.75, 0.75, 0.75}, 7, 0, DamageType.MAGICAL);
            resourceCost = 45;
        }
        private double base(ChampionStats s) { return lvl(50, 120) + 0.20 * s.getFinalAP(); }
        private double bonus(ChampionStats s) { return Kit.at(getLevel(), 20, 45, 70, 95, 120) + 0.45 * s.getFinalAP(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 0.10, 0.115, 0.13, 0.145, 0.16) * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 7.65);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible", NamedTextColor.GRAY); return; }
            double base = base(s), bonus = bonus(s), heal = heal(s), cost = getResourceCost();
            Kit.sound(c, Sound.ENTITY_CAT_HISS, 0.5f, 1.6f);
            Kit.homing(c, e, 25, Material.GHAST_TEAR, () -> {
                if (!Kit.alive(e)) return;
                Fx.cut(e, isPoisoned(e) ? VENOM : Material.WHITE_STAINED_GLASS, 2); // deux crocs
                boolean venom = isPoisoned(e);
                Kit.magic(c, e, base + (venom ? bonus : 0));
                if (venom) {
                    Kit.impact(e, Material.LIME_STAINED_GLASS);
                    Kit.heal(c, c, Kit.isChampion(e) || Kit.isEpic(e) ? heal : heal / 4);
                }
                if (!Kit.alive(e)) Kit.resource(c, cost); // coup fatal : mana rendu
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts magiques. Cible empoisonnée : %.0f de plus et %.0f PV rendus. Le mana est rendu si la cible meurt.", base(s), bonus(s), heal(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_cassiopeia", "Regard de la Méduse", Material.ENDER_EYE, AbilitySlot.R,
                    new double[]{120, 100, 80}, 8.5, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(8.5, 7);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 125, 225, 325) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.slow(c, 0.95, 10); // immobile pendant l'incantation
            Vector dir = Kit.facing(c); // direction fixée au lancer, comme l'annonce au sol
            double yaw = Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
            for (int side = -1; side <= 1; side += 2)
                Fx.beam(c.getLocation().add(0, 0.12, 0), dir.clone().rotateAroundY(Math.toRadians(40 * side)), 8.5, 0.3, Material.LIME_CONCRETE, null, 10);
            // Le cobra se dresse derrière elle, puis se jette vers l'avant
            Fx.Model cobra = Fx.model(c.getLocation(), yaw, 0.15, 22, COBRA);
            Location[] base = {c.getLocation()};
            Kit.repeat(1, 1, 19, i -> {
                if (!cobra.alive()) return;
                if (i < 9) {
                    if (!Kit.alive(c)) { cobra.remove(); return; }
                    base[0] = c.getLocation();
                    if (i == 0) cobra.pose(yaw, -15, 1, 8);
                } else if (i == 9) cobra.pose(yaw, 20, 1.25, 3);
                else if (i == 14) cobra.pose(yaw, 20, 0.05, 4);
                double ahead = i < 9 ? -0.9 : Math.min(3, -0.9 + 1.1 * (i - 8));
                cobra.move(base[0].clone().add(dir.clone().multiply(ahead)).add(0, 0.8 + 0.2 * Math.min(9, i), 0));
            });
            Kit.sound(c, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.7f, 1.3f);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation();
                for (double r : new double[]{3, 5.5, 8.5}) Fx.slash(from.clone().add(0, 0.9, 0), dir, r, 80, VENOM);
                for (int a = -30; a <= 30; a += 15) Fx.crack(from, dir.clone().rotateAroundY(Math.toRadians(a)), 8.5, Material.STONE, 4);
                int statues = 0;
                for (var e : Kit.enemies(c, from, 8.5)) {
                    if (Kit.flatDistance(from, e.getLocation()) > 0.8 && Kit.toward(from, e.getLocation()).dot(dir) < Math.cos(Math.toRadians(40))) continue;
                    boolean facing = Kit.flat(e.getLocation().getDirection()).dot(Kit.toward(e.getLocation(), c.getLocation())) > 0;
                    Kit.magic(c, e, dmg);
                    if (facing) Kit.stun(e, 40); else Kit.slow(e, 0.40, 40);
                    if (facing && Kit.alive(e) && statues++ < 6) petrify(e);
                }
            });
        }
        /** La pierre enveloppe la cible aussi longtemps que dure son étourdissement. */
        private void petrify(LivingEntity e) {
            double yaw = e.getLocation().getYaw();
            Fx.Model stone = Fx.model(e.getLocation(), yaw, 0.6, 42, STATUE);
            Kit.later(2, () -> stone.pose(yaw, 0, 1.1, 3));
            Kit.repeat(1, 1, 41, i -> {
                if (!stone.alive()) return;
                if (i >= 40 || !Kit.alive(e) || !Kit.immobilized(e) || e instanceof Player p && fr.lolmc.champion.kit.Stealth.is(p)) {
                    stone.remove();
                    Fx.scatter(e.getLocation(), 1.2, Material.COBBLESTONE, 8);
                } else stone.move(e.getLocation());
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cône de %.0f dégâts magiques : pétrifie 2 s les ennemis qui la regardent, ralentit les autres de 40%%.", dmg(s));
        }
    }
}
