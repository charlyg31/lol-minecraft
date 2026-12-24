package fr.lolmc.champion.impl.adc;

import fr.lolmc.util.TargetingUtil;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Xayah, valeurs du wiki LoL. */
public final class Xayah extends BaseChampion {

    /** Plume plantée au sol pendant 6 s. */
    private record Feather(Location at, Fx.Model model) {}
    private static final List<Fx.Part> QUILL = List.of( // plume-lame en vol, pointe vers l'avant
            new Fx.Part(Material.PURPLE_CONCRETE, 0, 0, 0, 0.12, 0.06, 1.0), new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0, -0.1, 0.32, 0.03, 0.65));
    private static final List<Fx.Part> PLANTED = List.of(
            new Fx.Part(Material.PURPLE_CONCRETE, 0, 0.42, 0, 0.13, 0.95, 0.06, 0.3), new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0.6, 0.05, 0.34, 0.6, 0.03, 0.3));
    private static final List<Fx.Part> WINGS = List.of(
            new Fx.Part(Material.PURPLE_CONCRETE, 0.6, 1.5, -0.3, 0.8, 0.9, 0.08), new Fx.Part(Material.PURPLE_CONCRETE, -0.6, 1.5, -0.3, 0.8, 0.9, 0.08),
            new Fx.Part(Material.PURPLE_STAINED_GLASS, 1.3, 1.85, -0.4, 0.7, 0.7, 0.07), new Fx.Part(Material.PURPLE_STAINED_GLASS, -1.3, 1.85, -0.4, 0.7, 0.7, 0.07),
            new Fx.Part(Material.MAGENTA_STAINED_GLASS, 1.9, 2.2, -0.5, 0.6, 0.45, 0.06), new Fx.Part(Material.MAGENTA_STAINED_GLASS, -1.9, 2.2, -0.5, 0.6, 0.45, 0.06),
            new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0.9, 0.95, -0.35, 0.9, 0.35, 0.06), new Fx.Part(Material.MAGENTA_STAINED_GLASS, -0.9, 0.95, -0.35, 0.9, 0.35, 0.06));
    private final List<Feather> feathers = new ArrayList<>();

    // Passif Plumes perçantes : attaques qui lancent une plume
    private int cuts = 0;
    private long cutsUntil = 0;
    private long plumageUntil = 0; // W

    public Xayah() {
        super("xayah", "Xayah", ChampionRole.ADC,
                new ChampionStats(630, 60, 0, 25, 33, 0.658, 0, 330, 5.25, 3.25));
        getStats().setGrowthStats(107, 3, 4.2, 1.1, 0.039, 0.75);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.25, ResourceSystem.ResourceType.MANA, 340, 40, 8.25, 0.8);
    }

    // Appel des lames en cours : une plume encore en vol est rappelée dès qu'elle se plante
    private long recalledAt = 0;
    private java.util.function.Consumer<Feather> recall;

    private void plant(Location end, long thrown) {
        Location at = end.clone();
        for (int i = 0; i < 4 && !at.clone().subtract(0, 0.6, 0).getBlock().getType().isSolid(); i++) at.subtract(0, 0.5, 0);
        Feather f = new Feather(at, Fx.model(at, (float) (Math.random() * 360), 1, 125, PLANTED));
        if (recall != null && thrown <= recalledAt && System.currentTimeMillis() - recalledAt < 1000) {
            f.model().remove();
            recall.accept(f);
            return;
        }
        feathers.add(f);
        Kit.later(120, () -> { if (feathers.remove(f)) f.model().remove(); });
    }
    private void clearFeathers() {
        for (Feather f : feathers) f.model().remove();
        feathers.clear();
    }

    /** Projectile dont le modèle avance exactement avec la zone de dégâts. */
    private static void fly(Player c, Location from, Vector dir, double range, double width, double speed, boolean pierce,
                            double scale, List<Fx.Part> parts, java.util.function.Predicate<LivingEntity> canHit,
                            java.util.function.Consumer<LivingEntity> onHit,
                            java.util.function.BiConsumer<List<LivingEntity>, Location> onEnd) {
        Vector d = dir.lengthSquared() < 1e-6 ? Kit.facing(c) : dir.clone().normalize();
        Location look = from.clone().setDirection(d);
        Fx.Model m = Fx.model(from, look.getYaw(), scale, (int) (range / speed * 20) + 10, parts);
        m.pose(look.getYaw(), look.getPitch(), scale, 0);
        TargetingUtil.launchSkillshot(c, from, d, range, width, pierce, done -> {
            m.move(from.clone().add(d.clone().multiply(Math.min(range, done + speed / 20))));
            return speed;
        }, null, 1f, null, canHit, onHit, (hits, at) -> { m.remove(); if (onEnd != null) onEnd.accept(hits, at); });
    }

    @Override public void onAbilityCast(Player self, int slot) {
        long now = System.currentTimeMillis();
        cuts = Math.min(5, (now < cutsUntil ? cuts : 0) + 3);
        cutsUntil = now + 8000;
    }
    @Override public void onDeath(Player self, Player killer) { clearFeathers(); recall = null; cuts = 0; plumageUntil = 0; }

    class AA extends BasicAttackAbility {
        AA() { super("xayah", Material.FEATHER, 6.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (now < plumageUntil) { // Plumage mortel : seconde lame
                Kit.phys(c, t, 0.25 * dmg);
                Fx.cut(t, Material.MAGENTA_STAINED_GLASS, 1);
                if (Kit.isChampion(t)) Kit.speed(c, 0.30, 30);
            }
            if (cuts <= 0 || now >= cutsUntil) return;
            cuts--;
            double side = Kit.byStep(c, new int[]{7, 13}, 0.35, 0.45, 0.55) * Math.max(s.getFinalAD(), dmg); // critique compris
            Vector dir = Kit.toward(c.getLocation(), t.getLocation());
            fly(c, c.getLocation().add(0, 1.1, 0), dir, 10, 0.6, 40, true, 1, QUILL,
                    e -> !e.equals(t), e -> Kit.phys(c, e, side), (hits, at) -> plant(at, now));
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_xayah", "Dagues jumelles", Material.IRON_SWORD, AbilitySlot.Q,
                    new double[]{10, 9.5, 9, 8.5, 8}, 11, 0, DamageType.PHYSICAL);
            resourceCost = 35;
            previewLine(11, 1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 45, 60, 75, 90, 105) + 0.50 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            // Incantation raccourcie par la vitesse d'attaque bonus (0,25 à 0,1 s)
            int delay = (int) Math.round(Math.max(2, 5 - 3 * Math.min(1, s.getBonusAttackSpeedRatio())));
            Kit.repeat(delay, 3, 2, i -> {
                if (!Kit.alive(c)) return;
                boolean[] first = {true};
                long now = System.currentTimeMillis();
                fly(c, c.getLocation().add(0, 1.1, 0), dir, 11, 0.5, 25, true, 1.5, QUILL, null, e -> {
                    Kit.phys(c, e, first[0] ? dmg : 0.50 * dmg);
                    first[0] = false;
                    Fx.cut(e, Material.MAGENTA_STAINED_GLASS, 1);
                }, (hits, at) -> plant(at, now));
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance deux dagues : %.0f dégâts physiques chacune (moitié après le premier ennemi). Elles laissent deux plumes au sol.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_xayah", "Plumage mortel", Material.PURPLE_DYE, AbilitySlot.W,
                    new double[]{18, 17, 16, 15, 14}, 0, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{60, 55, 50, 45, 40};
        }
        private double haste() { return Kit.at(getLevel(), 0.35, 0.40, 0.45, 0.50, 0.55); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            plumageUntil = System.currentTimeMillis() + 4000;
            Kit.attackSpeed(c, haste(), 80);
            for (Player a : Kit.allies(c, c.getLocation(), 10, false))
                if (Kit.champ(a).getId().equals("rakan")) Kit.attackSpeed(a, haste(), 80);
            Fx.rise(c, Material.MAGENTA_STAINED_GLASS, 10);
            Fx.orbit(c, Material.AMETHYST_SHARD, 5, 1.1, 80);
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 4 s : +%.0f%% de vitesse d'attaque et une seconde lame à 25%% des dégâts ; toucher un champion donne +30%% de vitesse.", haste() * 100);
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_xayah", "Appel des lames", Material.PRISMARINE_SHARD, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 20;
        }
        private double dmg(ChampionStats s) {
            return (Kit.at(getLevel(), 50, 65, 80, 95, 110) + 0.40 * s.getBonusAD()) * (1 + 0.50 * Math.min(1, s.getFinalCritChance()));
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            feathers.removeIf(f -> { if (f.at().getWorld().equals(c.getWorld())) return false; f.model().remove(); return true; });
            if (feathers.isEmpty()) { cancelCast(); Kit.msg(c, "Aucune plume au sol", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Map<UUID, Integer> hits = new HashMap<>();
            recalledAt = System.currentTimeMillis();
            recall = f -> {
                if (!Kit.alive(c) || !f.at().getWorld().equals(c.getWorld())) return;
                Location to = c.getLocation().add(0, 1, 0);
                Location from = f.at().clone().add(0, 0.8, 0);
                Vector dir = to.toVector().subtract(from.toVector());
                double dist = Math.max(0.5, dir.length());
                Fx.beam(from, dir, dist, 0.14, Material.MAGENTA_STAINED_GLASS, null, 7); // trajectoire du retour
                fly(c, from, dir, dist, 0.8, 40, true, 1.4, QUILL, null, e -> {
                    int n = hits.merge(e.getUniqueId(), 1, Integer::sum);
                    // Chaque plume suivante inflige 5 % de moins, jusqu'à 10 %
                    double d = dmg * Math.max(0.10, 1 - 0.05 * (n - 1));
                    Kit.phys(c, e, Kit.isMinion(e) ? 0.50 * d : d);
                    if (n == 3) { // immobilisée par un cercle de plumes plantées
                        Kit.root(e, 25);
                        Fx.spikes(e.getLocation(), 0.9, 8, Material.PURPLE_CONCRETE, 20);
                    }
                }, null);
            };
            for (Feather f : new ArrayList<>(feathers)) recall.accept(f);
            clearFeathers();
            Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rappelle toutes les plumes : %.0f dégâts physiques par plume (dégressif, moitié aux sbires). Trois plumes ou plus immobilisent 1,25 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_xayah", "Rafale de plumes", Material.PHANTOM_MEMBRANE, AbilitySlot.R,
                    new double[]{140, 120, 100}, 10.6, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 300, 400) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            // Intouchable 1,5 s : elle bouge, mais n'attaque pas et ne lance aucun sort
            Kit.untargetable(c, 30);
            Kit.disarm(c, 30);
            Kit.silence(c, 30);
            Kit.msg(c, "🪶 Intouchable", NamedTextColor.LIGHT_PURPLE);
            Fx.wave(c.getLocation(), 1.6, Material.PURPLE_STAINED_GLASS, 8);
            // Grandes ailes, et cinq lignes au sol qui montrent le cône et suivent le regard jusqu'au tir
            Fx.Model wings = Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.3, 32, WINGS);
            List<Fx.Model> lanes = new ArrayList<>();
            for (int k = 0; k < 5; k++) lanes.add(Fx.model(c.getLocation(), c.getLocation().getYaw() - 15 + 7.5 * k, 1, 22,
                    List.of(new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0.06, 5.8, 0.35, 0.03, 9.6))));
            Kit.repeat(0, 1, 30, i -> {
                if (i == 29 || !Kit.alive(c) || Stealth.is(c)) { wings.remove(); lanes.forEach(Fx.Model::remove); return; }
                Location at = c.getLocation();
                wings.move(at);
                if (i % 5 == 0) wings.pose(at.getYaw(), i % 10 == 0 ? -8 : 14, 1.25, 5); // battement d'ailes
                for (int k = 0; k < 5; k++) { lanes.get(k).move(at); lanes.get(k).pose(at.getYaw() - 15 + 7.5 * k, 0, 1, 1); }
            });
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 0.7f);
            Kit.later(20, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Set<UUID> hit = new HashSet<>(); // la rafale ne blesse chaque ennemi qu'une fois
                long now = System.currentTimeMillis();
                lanes.forEach(Fx.Model::remove);
                Fx.slash(c, 2.5, 30, Material.MAGENTA_STAINED_GLASS);
                for (int i = -2; i <= 2; i++) {
                    Vector dir = Kit.facing(c).rotateAroundY(Math.toRadians(7.5 * i));
                    fly(c, c.getLocation().add(0, 1.1, 0), dir, 10.6, 0.7, 30, true, 2.2, QUILL, null,
                            e -> { if (hit.add(e.getUniqueId())) Kit.phys(c, e, dmg); }, (hits, at) -> plant(at, now));
                }
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit, intouchable 1,5 s, et lance 5 plumes en cône : %.0f dégâts physiques. Les plumes restent au sol.", dmg(s));
        }
    }
}
