package fr.lolmc.champion.impl.mid;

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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Brand, valeurs du wiki LoL. */
public final class Brand extends BaseChampion {

    // Passif Flammes : chaque sort embrase (3 cumuls, 4 s) ; au 3e cumul la cible explose
    private final Stacks blaze = new Stacks(3, 4000);
    private final Map<UUID, LivingEntity> burning = new HashMap<>();
    private final Set<UUID> exploding = new HashSet<>();
    private final Map<UUID, Long> immune = new HashMap<>();
    private int tick = 0;

    public Brand() {
        super("brand", "Brand", ChampionRole.MID,
                new ChampionStats(570, 57, 0, 24, 30, 0.681, 0, 340, 6.8, 5.5));
        getStats().setGrowthStats(105, 3, 4.2, 1.3, 0.0136, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 469, 21, 11, 0.6);
    }

    private boolean ablaze(LivingEntity t) { return blaze.get(t) > 0; }

    /** Embrase la cible ; au 3e cumul, un champion ou un monstre explose 2 s plus tard. */
    private void ignite(Player c, LivingEntity t) {
        if (!Kit.alive(t) || immune.getOrDefault(t.getUniqueId(), 0L) > System.currentTimeMillis()) return;
        int n = blaze.add(t);
        burning.put(t.getUniqueId(), t);
        if (n < 3 || !(Kit.isChampion(t) || Kit.isMonster(t)) || !exploding.add(t.getUniqueId())) return;
        Kit.ring(t.getLocation(), 1.2, Material.MAGMA_BLOCK, 40);
        Kit.later(40, () -> {
            exploding.remove(t.getUniqueId());
            if (!c.isOnline() || !Kit.hasChampion(c)) return;
            immune.values().removeIf(u -> u < System.currentTimeMillis());
            immune.put(t.getUniqueId(), System.currentTimeMillis() + 4000);
            Location at = t.getLocation();
            Kit.burst(at, Material.MAGMA_BLOCK, 4.75);
            Kit.ring(at, 4.75, Material.ORANGE_STAINED_GLASS, 10);
            at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
            double pct = Kit.byLevel(c, 0.06, 0.12) + 0.02 * getStats().getFinalAP() / 100;
            for (var e : Kit.enemies(c, at, 4.75)) {
                double dmg = pct * Kit.maxHp(e);
                if (Kit.isMonster(e)) dmg = Math.min(dmg, Kit.byStep(c, new int[]{6, 11, 16}, 270, 355, 440, 525));
                Kit.magic(c, e, dmg);
                if (e != t) ignite(c, e);
            }
            blaze.consume(t); burning.remove(t.getUniqueId()); // après les dégâts : une mort rend le mana
        });
    }

    @Override public void onTick(Player c) {
        if (burning.isEmpty() || ++tick % 4 != 0) return;
        // Brûlure : 2 % des PV max par cumul sur 4 s, une fois par seconde
        for (LivingEntity e : new ArrayList<>(burning.values())) {
            int n = blaze.get(e);
            if (n == 0 || !Kit.isEnemy(c, e)) { burning.remove(e.getUniqueId()); continue; }
            double dmg = 0.005 * n * Kit.maxHp(e);
            if (Kit.isMonster(e)) dmg = Math.min(dmg * 2.7, 40 * n);
            Kit.magic(c, e, dmg);
            Kit.impact(e, Material.ORANGE_STAINED_GLASS);
        }
    }

    // Tuer un ennemi embrasé rend du mana
    @Override public void onUnitKill(Player c, LivingEntity victim) { refund(c, victim); }
    @Override public void onTakedown(Player c, Player victim, boolean kill) { if (kill) refund(c, victim); }
    private void refund(Player c, LivingEntity victim) { if (blaze.consume(victim) > 0) Kit.resource(c, Kit.byLevel(c, 20, 40)); }

    class AA extends BasicAttackAbility {
        AA() { super("brand", Material.FIRE_CHARGE, 6.8, DamageType.MAGICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_brand", "Brûlure", Material.BLAZE_POWDER, AbilitySlot.Q,
                    new double[]{8, 7.5, 7, 6.5, 6}, 11, 0, DamageType.MAGICAL);
            resourceCost = 70;
            previewLine(11, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 100, 130, 160, 190) + 0.65 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.shot(c, 11, 0.6, 16, false, Material.FIRE_CHARGE, e -> {
                    if (ablaze(e)) Kit.stun(e, 35);
                    Kit.magic(c, e, dmg);
                    ignite(c, e);
                }, null);
                Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 1f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boule de feu : %.0f dégâts magiques au premier ennemi. Cible embrasée : étourdie 1,75 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_brand", "Colonne de flammes", Material.MAGMA_BLOCK, AbilitySlot.W,
                    new double[]{10, 9.5, 9, 8.5, 8}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
            previewCircle(9, 2.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 120, 165, 210, 255) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, 9);
            Kit.blast(c, at, 2.6, 18, Material.MAGMA_BLOCK, hit -> {
                for (var e : hit) {
                    Kit.magic(c, e, ablaze(e) ? dmg * 1.25 : dmg);
                    ignite(c, e);
                }
                Kit.beam(at, new org.bukkit.util.Vector(0, 1, 0), 4, Material.ORANGE_STAINED_GLASS, 8);
                at.getWorld().playSound(at, Sound.ENTITY_BLAZE_SHOOT, 1f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Colonne de feu après un court délai : %.0f dégâts magiques, %.0f si la cible est embrasée.", dmg(s), dmg(s) * 1.25);
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_brand", "Conflagration", Material.CAMPFIRE, AbilitySlot.E,
                    new double[]{13, 12, 11, 10, 9}, 6.75, 0, DamageType.MAGICAL);
            resourceCost = 90;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 55, 80, 105, 130, 155) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 7.4);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c) || !Kit.isEnemy(c, target)) return;
                double radius = ablaze(target) ? 6 : 3;
                Location at = target.getLocation();
                Kit.ring(at, radius, Material.ORANGE_STAINED_GLASS, 10);
                Set<LivingEntity> hit = new HashSet<>(Kit.enemies(c, at, radius));
                hit.add(target);
                for (var e : hit) { Kit.magic(c, e, dmg); ignite(c, e); }
                at.getWorld().playSound(at, Sound.ENTITY_BLAZE_SHOOT, 1f, 1.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Embrase la cible et les ennemis proches : %.0f dégâts magiques. Cible déjà embrasée : propagation deux fois plus large.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_brand", "Pyrolyse", Material.LAVA_BUCKET, AbilitySlot.R,
                    new double[]{100, 90, 80}, 7.5, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 175, 250) + 0.30 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 8.15);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.30, 0.45, 0.60);
            Kit.later(5, () -> { if (Kit.alive(c)) fly(c, c.getEyeLocation(), target, 4, dmg, slow); });
            Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 1f, 0.5f);
        }
        private void fly(Player c, Location from, LivingEntity to, int bounces, double dmg, double slow) {
            Kit.homingFrom(c, from, to, 15, Material.FIRE_CHARGE, () -> {
                if (!Kit.hasChampion(c)) return;
                if (to != c) {
                    if (!Kit.isEnemy(c, to)) return;
                    if (ablaze(to)) Kit.slow(to, slow, 5);
                    Kit.magic(c, to, dmg);
                    ignite(c, to);
                    Kit.impact(to, Material.MAGMA_BLOCK);
                }
                if (bounces <= 0) return;
                LivingEntity next = next(c, to);
                if (next != null) Kit.later(3, () -> fly(c, to.getLocation().add(0, 1, 0), next, bounces - 1, dmg, slow));
            });
        }
        /** Prochain rebond : un autre champion d'abord, puis une autre unité, sinon Brand lui-même. */
        private LivingEntity next(Player c, LivingEntity from) {
            LivingEntity best = null; double bestScore = Double.MAX_VALUE;
            for (var e : Kit.enemies(c, from.getLocation(), 6)) {
                if (e == from) continue;
                double score = e.getLocation().distance(from.getLocation()) + (Kit.isChampion(e) ? 0 : 100);
                if (score < bestScore) { bestScore = score; best = e; }
            }
            if (best == null && from != c && Kit.alive(c) && c.getWorld().equals(from.getWorld())
                    && c.getLocation().distance(from.getLocation()) <= 6) return c;
            return best;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boule de feu qui rebondit jusqu'à 4 fois entre les ennemis (ou sur Brand) : %.0f dégâts magiques par impact. Cible embrasée : ralentie de %.0f%%.",
                    dmg(s), Kit.at(getLevel(), 30, 45, 60));
        }
    }
}
