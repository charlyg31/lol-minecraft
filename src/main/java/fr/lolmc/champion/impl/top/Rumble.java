package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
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
                    Vector d = Kit.facing(c);
                    for (int a = -1; a <= 1; a++)
                        Kit.beam(c.getEyeLocation().subtract(0, 0.5, 0), d.clone().rotateAroundY(Math.toRadians(24 * a)), 5.5,
                                boost > 1 ? Material.SHROOMLIGHT : Material.ORANGE_STAINED_GLASS, 4);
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
            Kit.ring(c.getLocation(), 1.2, Material.IRON_BLOCK, 20);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 0.8f);
            heat(c);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f (1,5 s) et vitesse +%.0f%% (1 s). Zone de danger : +50%%. +20 de chaleur.",
                    amount(s), Kit.at(getLevel(), 10, 15, 20, 25, 30));
        }
    }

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
                Kit.shot(c, 9.5, 0.6, 20, false, Material.TRIDENT, e -> {
                    Kit.magic(c, e, dmg);
                    Kit.shredMR(e, shred, 80);
                    Kit.slow(e, Math.min(0.99, slow * harpoons.add(e)), 40); // le 2e harpon double le ralentissement
                }, null);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Harpon (2 charges) : %.0f dégâts magiques, ralentissement de %.0f%% (2 s) et résistance magique réduite (4 s), cumulables. Zone de danger : +50%%.",
                    dmg(s), Kit.at(getLevel(), 15, 20, 25, 30, 35));
        }
    }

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
            Map<LivingEntity, Integer> burning = new HashMap<>();
            // Les roquettes tombent le long de la ligne en 0,75 s, puis le sol brûle 4,5 s
            Kit.repeat(12, 5, 20, i -> {
                if (!hasBody(c)) return;
                double len = LENGTH * Math.min(1, (i + 1) / 3.0);
                if (i < 17) {
                    if (i < 3) from.getWorld().playSound(from.clone().add(dir.clone().multiply(len)), Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
                    if (i < 3 || i % 2 == 0) for (double x = 1.3; x <= len; x += 2.6)
                        Kit.ring(from.clone().add(dir.clone().multiply(x)), 1.6, Material.MAGMA_BLOCK, 12);
                    for (var e : Kit.inLine(c, from, dir, len, HALF)) burning.put(e, i + 3);
                }
                burning.forEach((e, until) -> {
                    if (until < i || !Kit.alive(e)) return;
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.35, 7);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Barrage de roquettes en ligne : le sol brûle 4,5 s, %.0f dégâts magiques par seconde et ralentissement de 35%%.", tick(s) * 4);
        }
    }
}
