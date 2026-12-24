package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;

/** Rumble, valeurs du wiki LoL. La chaleur (jauge) monte à chaque sort de base. */
public final class Rumble extends BaseChampion {

    // Passif Titan de bric-à-brac : zone de danger dès 50 de chaleur (sorts +50 %), surchauffe à 150
    private long coolAfter, overheatUntil;
    private final Stacks harpoons = new Stacks(2, 2000);

    public Rumble() {
        super("rumble", "Rumble", ChampionRole.TOP,
                new ChampionStats(640, 64, 0, 36, 28, 0.644, 0, 345, 1.25, 7));
        getStats().setGrowthStats(105, 3.2, 4.7, 1.55, 0.0185, 0.6);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.FURY, 150, 0, 0, 0);
    }

    private boolean overheated() { return System.currentTimeMillis() < overheatUntil; }
    /** Multiplicateur de la zone de danger, à lire avant d'ajouter la chaleur du sort. */
    private double danger() { return getResourceSystem().getCurrent() >= 50 ? 1.5 : 1; }

    private void heat(Player c) {
        coolAfter = System.currentTimeMillis() + 4000;
        Kit.resource(c, 20);
        if (getResourceSystem().getCurrent() < 150) return;
        overheatUntil = System.currentTimeMillis() + 4000;
        Kit.attackSpeed(c, Kit.byLevel(c, 0.30, 1.00), 80);
        Kit.msg(c, "🔥 Surchauffe ! Sorts bloqués 4 s", NamedTextColor.RED);
        Kit.sound(c, Sound.BLOCK_LAVA_EXTINGUISH, 1f, 0.7f);
        Fx.explode(c.getLocation(), 1.5, Material.RED_STAINED_GLASS, Material.MAGMA_BLOCK);
        Fx.itemOn(c, Material.MAGMA_CREAM, 2.8, 0.8, 80); // visible de tous tant qu'il ne peut plus lancer de sort
    }
    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        if (overheated()) getResourceSystem().setCurrent(150.0 * (overheatUntil - now) / 4000);
        else if (overheatUntil > 0) { overheatUntil = 0; getResourceSystem().setCurrent(0); }
        else if (now >= coolAfter) Kit.resource(c, -2.5);
    }
    @Override public void onDeath(Player c, Player killer) { overheatUntil = 0; getResourceSystem().setCurrent(0); }

    class AA extends BasicAttackAbility {
        AA() { super("rumble", Material.IRON_INGOT, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!overheated()) return;
            double pct = 0.04 * Kit.maxHp(t);
            double bonus = Kit.byLevel(c, 5, 40) + 0.25 * s.getFinalAP() + pct;
            if (Kit.isMonster(t)) bonus = Math.min(bonus, Kit.byLevel(c, 90, 175));
            Kit.magic(c, t, bonus);
            Kit.impact(t, Material.MAGMA_BLOCK);
        }
    }

    /** Sort bloqué pendant la surchauffe. */
    abstract class HeatAbility extends BaseAbility {
        HeatAbility(String id, String name, Material icon, AbilitySlot slot, double[] cd, double range, double radius) {
            super(id, name, icon, slot, cd, range, radius, DamageType.MAGICAL);
        }
        @Override public final void cast(Player c, ChampionStats s, Player t) {
            if (overheated()) { cancelCast(); Kit.msg(c, "🔥 En surchauffe", NamedTextColor.RED); return; }
            fire(c, s);
        }
        abstract void fire(Player c, ChampionStats s);
    }

    class Q extends HeatAbility {
        Q() {
            super("q_rumble", "Lance-flammes", Material.BLAZE_POWDER, AbilitySlot.Q, new double[]{10, 9, 8, 7, 6}, 6, 0);
        }
        /** Dégâts d'une impulsion (tous les 0,25 s), hors PV de la cible. */
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 4.167, 6.25, 8.333, 10.417, 12.5) + 0.0875 * s.getFinalAP(); }
        @Override void fire(Player c, ChampionStats s) {
            double boost = danger(), flat = tick(s), pct = Kit.at(getLevel(), 0.005, 0.00542, 0.00583, 0.00625, 0.00667);
            double cap = Kit.at(getLevel(), 65, 123.75, 182.5, 241.25, 300) / 15; // monstres : total plafonné
            heat(c);
            Map<LivingEntity, Integer> burning = new HashMap<>(); // cible → dernière impulsion de brûlure
            Kit.repeat(0, 5, 15, i -> {
                if (!hasBody(c)) return;
                if (i < 12 && Kit.alive(c)) { // 3 s de flammes, puis la brûlure s'éteint
                    // Une gerbe de feu par impulsion, qui s'étend jusqu'au bout du cône
                    Location nozzle = c.getLocation().add(0, 1, 0);
                    double yaw = nozzle.clone().setDirection(Kit.facing(c)).getYaw() + (i % 2 == 0 ? 3 : -3);
                    Fx.Model puff = Fx.model(nozzle, yaw, 0.1, 8, flames(boost > 1));
                    Kit.later(1, () -> puff.pose(yaw, 0, 1, 6));
                    for (var e : Kit.cone(c, 6, 64)) burning.put(e, i + 3);
                    if (i % 2 == 0) Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 0.5f, 1.4f);
                }
                burning.forEach((e, until) -> {
                    if (until < i || !Kit.alive(e)) return;
                    double dmg = (flat + pct * Kit.maxHp(e)) * boost;
                    if (Kit.isMinion(e)) dmg *= 0.70;
                    if (Kit.isMonster(e)) dmg = Math.min(dmg, cap * boost);
                    Kit.magic(c, e, dmg);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Flammes devant lui pendant 3 s : jusqu'à %.0f dégâts magiques + %.1f%% des PV max. Zone de danger : +50%%. +20 de chaleur.",
                    tick(s) * 15, Kit.at(getLevel(), 7.5, 8.1, 8.75, 9.4, 10));
        }
    }
    /** Cône de flammes de 64° et 6 blocs ; plus vif en zone de danger. */
    private static List<Part> flames(boolean danger) {
        Material[] m = danger ? new Material[]{Material.SHROOMLIGHT, Material.YELLOW_STAINED_GLASS, Material.RED_STAINED_GLASS}
                : new Material[]{Material.YELLOW_STAINED_GLASS, Material.ORANGE_STAINED_GLASS, Material.RED_STAINED_GLASS};
        List<Part> l = new ArrayList<>();
        for (int row = 1; row <= 4; row++) for (int k = 0; k < row; k++) {
            double r = 1.4 * row - 0.1, a = Math.toRadians(row == 1 ? 0 : -26 + 52.0 * k / (row - 1)), size = 0.35 + 0.2 * row;
            l.add(new Part(m[(row + k) % 3], Math.sin(a) * r, (k % 2) * 0.2, Math.cos(a) * r, size, size, size, 0.5 + k));
        }
        return l;
    }
    private boolean hasBody(Player c) { return c.isOnline() && Kit.champ(c) == this; }

    class W extends HeatAbility {
        W() { super("w_rumble", "Bouclier recyclé", Material.IRON_CHESTPLATE, AbilitySlot.W, new double[]{6}, 0, 0); }
        private double amount(ChampionStats s) {
            return Kit.at(getLevel(), 25, 55, 85, 115, 145) + 0.30 * s.getFinalAP() + 0.04 * s.getFinalMaxHP();
        }
        @Override void fire(Player c, ChampionStats s) {
            double boost = danger();
            Kit.shield(c, c, amount(s) * boost, 30);
            Kit.speed(c, Kit.at(getLevel(), 0.10, 0.15, 0.20, 0.25, 0.30) * boost, 20);
            Fx.shield(c, boost > 1 ? Material.ORANGE_STAINED_GLASS : Material.LIGHT_GRAY_STAINED_GLASS, 30);
            Fx.orbit(c, Material.IRON_TRAPDOOR, 4, 1.15, 30); // plaques de ferraille
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 0.8f);
            heat(c);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f (1,5 s) et vitesse +%.0f%% (1 s). Zone de danger : +50%%. +20 de chaleur.",
                    amount(s), Kit.at(getLevel(), 10, 15, 20, 25, 30));
        }
    }

    /** Harpon électrifié. */
    private static final List<Part> HARPOON = List.of(
            new Part(Material.GRAY_CONCRETE, 0, 0, -0.2, 0.14, 0.14, 1.5), new Part(Material.IRON_BLOCK, 0, 0, 0.65, 0.3, 0.12, 0.35),
            new Part(Material.IRON_BLOCK, 0, 0, 0.9, 0.14, 0.12, 0.3), new Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, 0.45, 0.45, 0.45, 0.45, 0.78),
            new Part(Material.SEA_LANTERN, 0, 0, -0.9, 0.24, 0.24, 0.24));

    class E extends HeatAbility {
        E() {
            super("e_rumble", "Harpon électrique", Material.TRIDENT, AbilitySlot.E, new double[]{6}, 9.5, 0);
            maxCharges = 2; chargeLockout = 0.5;
            previewLine(9.5, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 55, 80, 105, 130, 155) + 0.50 * s.getFinalAP(); }
        @Override void fire(Player c, ChampionStats s) {
            double boost = danger(), dmg = dmg(s) * boost;
            double shred = Kit.at(getLevel(), 0.10, 0.12, 0.14, 0.16, 0.18) * boost;
            double slow = Kit.at(getLevel(), 0.15, 0.20, 0.25, 0.30, 0.35) * boost;
            heat(c);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.3f);
                Location eye = c.getEyeLocation();
                Fx.Model harpoon = fly(eye, eye.getDirection(), 20, 9.5, 1, HARPOON);
                Kit.shotFrom(c, eye, eye.getDirection(), 9.5, 0.6, 20, false, null, null, e -> {
                    Fx.cut(e, Material.LIGHT_BLUE_STAINED_GLASS, 2);
                    Fx.itemOn(e, Material.LIGHTNING_ROD, 2.7, 0.8, 40); // harpon planté : ralenti
                    Kit.magic(c, e, dmg);
                    Kit.shredMR(e, shred, 80);
                    Kit.slow(e, Math.min(0.99, slow * harpoons.add(e)), 40); // le 2e harpon double le ralentissement
                }, (l, at) -> harpoon.remove());
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Harpon (2 charges) : %.0f dégâts magiques, ralentissement de %.0f%% (2 s) et résistance magique réduite (4 s), cumulables. Zone de danger : +50%%.",
                    dmg(s), Kit.at(getLevel(), 15, 20, 25, 30, 35));
        }
    }

    /** Roquette, nez vers l'avant. */
    private static final List<Part> ROCKET = List.of(
            new Part(Material.RED_CONCRETE, 0, 0, -0.9, 0.42, 0.42, 1.2), new Part(Material.IRON_BLOCK, 0, 0, -0.15, 0.28, 0.28, 0.4),
            new Part(Material.GRAY_CONCRETE, 0, 0, -1.4, 1, 0.08, 0.4), new Part(Material.GRAY_CONCRETE, 0, 0, -1.4, 0.08, 1, 0.4),
            new Part(Material.ORANGE_STAINED_GLASS, 0, 0, -1.9, 0.36, 0.36, 0.7));

    class R extends HeatAbility {
        private static final double LENGTH = 13.1, HALF = 2;
        R() {
            super("r_rumble", "Éradication", Material.FIREWORK_ROCKET, AbilitySlot.R, new double[]{130, 105, 80}, 17, 0);
            previewCircle(17, HALF);
        }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 30, 50, 70) + 0.12 * s.getFinalAP(); }
        @Override void fire(Player c, ChampionStats s) {
            double dmg = tick(s);
            Vector dir = Kit.facing(c);
            Location from = Kit.ground(c, 17).subtract(dir.clone().multiply(1.75));
            coolAfter = Math.max(coolAfter, System.currentTimeMillis() + 2000);
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1.5f, 0.6f);
            Kit.slow(c, 0.95, 12);
            lane(from, dir, LENGTH, 2 * HALF, Material.RED_STAINED_GLASS, 14);
            Kit.later(12, () -> { if (Kit.alive(c) && hasBody(c)) barrage(c, from, dir, dmg); });
        }
        /** La première roquette touche 0,13 s après l'incantation, la dernière 0,75 s plus tard ; chaque portion brûle 4,5 s. */
        private void barrage(Player c, Location from, Vector dir, double dmg) {
            double part = LENGTH / 5;
            for (int k = 0; k < 5; k++) {
                Location at = from.clone().add(dir.clone().multiply((k + 0.5) * part));
                int impact = 2 + (int) Math.round(3.75 * k);
                rocket(at, dir, impact);
                Kit.later(impact, () -> {
                    Fx.explode(at, 1.9, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
                    at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
                    burnGround(at, dir, part);
                });
            }
            Map<LivingEntity, Integer> burning = new HashMap<>();
            Kit.repeat(2, 5, 23, i -> {
                if (!hasBody(c)) return;
                double lo = LENGTH * Math.max(0, i - 16) / 4, hi = LENGTH * Math.min(4, i + 1) / 4; // portion de sol en feu
                if (hi > lo) for (var e : Kit.inLine(c, from.clone().add(dir.clone().multiply(lo)), dir, hi - lo, HALF)) burning.put(e, i + 3);
                burning.forEach((e, until) -> {
                    if (until < i || !Kit.alive(e)) return;
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.35, 7);
                });
            });
        }
        /** Roquette qui plonge du ciel et touche dans {@code impact} ticks. */
        private void rocket(Location at, Vector dir, int impact) {
            int fall = Math.min(8, impact);
            Vector way = new Vector(0, -1.5, 0).add(dir.clone().multiply(0.35));
            Kit.later(Math.max(1, impact - fall), () -> {
                Location p = at.clone().subtract(way.clone().multiply(fall)).setDirection(way);
                Fx.Model m = Fx.model(p, p.getYaw(), 1.3, fall + 1, ROCKET);
                m.pose(p.getYaw(), p.getPitch(), 1.3, 0);
                Kit.repeat(0, 1, fall, i -> m.move(p.add(way)));
            });
        }
        /** Sol en feu : flammes qui vacillent pendant 4,5 s. */
        private void burnGround(Location at, Vector dir, double length) {
            float yaw = at.clone().setDirection(dir).getYaw();
            Fx.Model m = Fx.model(at, yaw, 0.2, 90, List.of(
                    new Part(Material.ORANGE_STAINED_GLASS, 0, 0.05, 0, 2 * HALF, 0.05, length),
                    new Part(Material.MAGMA_BLOCK, -0.9, 0.05, 0.4, 1.1, 0.1, 0.9), new Part(Material.MAGMA_BLOCK, 0.8, 0.05, -0.5, 1, 0.1, 1.1),
                    new Part(Material.ORANGE_STAINED_GLASS, -1.3, 0.5, -0.6, 0.35, 1, 0.35), new Part(Material.YELLOW_STAINED_GLASS, -0.3, 0.35, 0.5, 0.3, 0.7, 0.3),
                    new Part(Material.RED_STAINED_GLASS, 0.6, 0.6, -0.1, 0.35, 1.2, 0.35), new Part(Material.ORANGE_STAINED_GLASS, 1.4, 0.4, 0.7, 0.3, 0.8, 0.3)));
            Kit.repeat(1, 7, 13, i -> m.pose(yaw, 0, i % 2 == 0 ? 1 : 0.92, i == 0 ? 3 : 7));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Barrage de roquettes en ligne : le sol brûle 4,5 s, %.0f dégâts magiques par seconde et ralentissement de 35%%.", tick(s) * 4);
        }
    }

    /** Modèle qui file droit avec un projectile ; à retirer quand le projectile s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double speed, double range, double scale, List<Part> parts) {
        Location p = from.clone().setDirection(dir);
        Vector step = dir.clone().normalize().multiply(speed / 20);
        int n = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(p, p.getYaw(), scale, n + 2, parts);
        m.pose(p.getYaw(), p.getPitch(), scale, 0);
        Kit.repeat(0, 1, n, i -> m.move(p.add(step)));
        return m;
    }

    /** Bande au sol : montre la ligne touchée jusqu'à l'impact. */
    private static void lane(Location from, Vector dir, double length, double width, Material m, int ticks) {
        Fx.model(from, from.clone().setDirection(dir).getYaw(), 1, ticks, List.of(new Part(m, 0, 0.06, length / 2, width, 0.04, length)));
    }
}
