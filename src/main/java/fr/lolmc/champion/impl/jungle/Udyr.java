package fr.lolmc.champion.impl.jungle;

import java.util.ArrayList;
import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx.Part;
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
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Udyr, valeurs du wiki LoL : quatre postures de 6 rangs, sans ultime, et leur version éveillée. */
public final class Udyr extends BaseChampion {

    private static final double BASE_RANGE = 2.55;

    // Posture en cours (1=Q … 4=R) et attaques renforcées restantes
    private int stance = 0, stanceHits = 0;
    private long stanceAt = 0, stanceUntil = 0;
    private boolean awakened = false;
    private double lifesteal = 0;

    // Canalisation des esprits : recharge commune de l'éveil et délai de 1,5 s entre deux postures
    private long awakenReadyAt = 0, lockUntil = 0;
    private boolean awakenTold = false;

    // Entraînement monastique : +30 % de vitesse d'attaque sur les deux prochaines attaques
    private int monkHits = 0;
    private long monkUntil = 0;
    private boolean monkAS = false;

    private long clawUntil = 0;                                  // Q : dégâts à l'impact
    private final Map<UUID, Long> stunImmune = new HashMap<>();  // E : délai par cible
    private BukkitTask blizzard;                                 // R en cours

    private final List<Display> aura = new ArrayList<>();        // cercle de la posture en cours

    /** Couleur de chaque esprit : ours ambré, sanglier vert, bélier de braise, phénix de glace. */
    private static Material tint(int slot) {
        return switch (slot) { case 1 -> Material.ORANGE_STAINED_GLASS; case 2 -> Material.LIME_STAINED_GLASS;
            case 3 -> Material.RED_STAINED_GLASS; default -> Material.LIGHT_BLUE_STAINED_GLASS; };
    }
    /** La tête de l'esprit animal surgit au-dessus d'Udyr pendant une seconde ; plus grande à l'éveil. */
    private void spirit(Player c, int slot, boolean awaken) {
        Material fur = switch (slot) { case 1 -> Material.ORANGE_TERRACOTTA; case 2 -> Material.GREEN_TERRACOTTA;
            case 3 -> Material.RED_TERRACOTTA; default -> Material.LIGHT_BLUE_CONCRETE; };
        Material light = awaken ? Material.SEA_LANTERN : Material.WHITE_CONCRETE;
        List<Part> l = new ArrayList<>(List.of(new Part(fur, 0, 2.9, 0, 0.8, 0.7, 0.7), new Part(fur, 0, 2.75, 0.55, 0.45, 0.4, 0.5),
                new Part(light, 0.22, 3.05, 0.36, 0.14, 0.1, 0.04), new Part(light, -0.22, 3.05, 0.36, 0.14, 0.1, 0.04)));
        for (int k = -1; k <= 1; k += 2) switch (slot) {
            case 1 -> { l.add(new Part(fur, 0.35 * k, 3.35, -0.1, 0.25, 0.25, 0.15)); // oreilles et crocs
                l.add(new Part(light, 0.13 * k, 2.5, 0.72, 0.08, 0.2, 0.08)); }
            case 2 -> { l.add(new Part(Material.BONE_BLOCK, 0.3 * k, 2.8, 0.75, 0.1, 0.4, 0.1, 0.5)); // défenses
                l.add(new Part(fur, 0.3 * k, 3.3, -0.1, 0.15, 0.3, 0.1)); }
            case 3 -> { l.add(new Part(Material.BONE_BLOCK, 0.55 * k, 3.15, -0.1, 0.3, 0.3, 0.6)); // cornes enroulées
                l.add(new Part(Material.BONE_BLOCK, 0.65 * k, 2.8, -0.3, 0.22, 0.5, 0.25)); l.add(new Part(Material.BONE_BLOCK, 0.65 * k, 2.6, 0.1, 0.18, 0.18, 0.5)); }
            default -> { l.add(new Part(Material.BLUE_ICE, 1.1 * k, 3, -0.3, 1.4, 0.12, 0.7)); // ailes
                l.add(new Part(Material.LIGHT_BLUE_STAINED_GLASS, 1.9 * k, 3.1, -0.4, 0.8, 0.1, 0.45)); }
        }
        double size = awaken ? 1.35 : 1;
        Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.4, 24, l).ride(c, size, awaken ? 22 : 16);
    }

    public Udyr() {
        super("udyr", "Udyr", ChampionRole.JUNGLE,
                new ChampionStats(664, 62, 0, 31, 32, 0.65, 0, 350, 1.25, 6));
        getStats().setGrowthStats(92, 4, 4.7, 2.05, 0.03, 0.75);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 271, 50, 7.5, 0.45);
    }

    private double bonusHp() { return Math.max(0, hpSystem.getMaxHP() - (stats.getFinalMaxHP() - stats.getBonusHP())); }
    private double awakenCooldownMs(Player c) {
        return 1000 * Kit.byStep(c, new int[]{6, 11, 16}, 50, 40, 30, 20) * getStats().getUltimateCooldownMultiplier();
    }

    /** Quatre sorts de base jusqu'au rang 6 (niveaux 1, 3, 5, 7, 9 puis 16). */
    @Override public boolean levelUpAbility(Player player, int slot) {
        if (slot < 1 || slot > 4 || levelSystem.getSkillPoints() <= 0) return false;
        int rank = levelSystem.getAbilityRank(slot);
        if (rank >= 6 || levelSystem.getLevel() < (rank == 5 ? 16 : 2 * rank + 1)) return false;
        int[] ranks = levelSystem.getAbilityRanks().clone();
        ranks[slot]++;
        levelSystem.setAbilityRanks(ranks);
        levelSystem.setSkillPoints(levelSystem.getSkillPoints() - 1);
        getAbility(slot).setLevel(ranks[slot]);
        refreshSlot(player, slot);
        onAbilityRanksChanged();
        return true;
    }

    private void enter(Player c, int slot, boolean awaken) {
        endStance();
        long now = System.currentTimeMillis();
        stance = slot; stanceHits = 2; awakened = awaken; stanceUntil = now + 4000;
        lockUntil = now + 1500;
        if (awaken) { awakenReadyAt = now + (long) awakenCooldownMs(c); awakenTold = false; stanceAt = 0; }
        else stanceAt = now;
        setAutoAttackRange(BASE_RANGE + (slot == 1 ? 0.5 : slot == 3 && awaken ? 0.75 : 0));
        monkHits = 2; monkUntil = now + 4000;
        if (!monkAS) { monkAS = true; getStats().addBonusAttackSpeed(0.30); }
        spirit(c, slot, awaken);
        Fx.rise(c, tint(slot), awaken ? 14 : 8);
        aura.addAll(Fx.ringOn(c, awaken ? 1.1 : 0.8, tint(slot), 80)); // s'efface après la dernière attaque renforcée
        if (awaken) { Fx.explode(c.getLocation(), 1.6, tint(slot), Material.SEA_LANTERN); Kit.msg(c, "✨ Éveil !", NamedTextColor.AQUA); }
    }

    /** Fin des attaques renforcées ; l'éveil reste possible 5 s après l'entrée en posture. */
    private void endStance() {
        stanceHits = 0; stanceUntil = 0;
        Fx.clear(aura);
        if (lifesteal > 0) { getStats().addBonusLifeSteal(-lifesteal); lifesteal = 0; }
        setAutoAttackRange(BASE_RANGE);
    }
    private void endMonk() { monkHits = 0; if (monkAS) { monkAS = false; getStats().addBonusAttackSpeed(-0.30); } }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (awakenReadyAt == 0) awakenReadyAt = now + (long) awakenCooldownMs(self); // commence en recharge
        if (!awakenTold && now >= awakenReadyAt) { awakenTold = true; Kit.msg(self, "✨ Éveil prêt : relance une posture", NamedTextColor.AQUA); }
        if (stanceUntil > 0 && now >= stanceUntil) endStance();
        if (monkAS && now >= monkUntil) endMonk();
    }
    @Override public void onDeath(Player self, Player killer) { endStance(); endMonk(); stanceAt = 0; }

    /** Posture : relancée 0,25 à 5 s plus tard, elle s'éveille gratuitement si l'éveil est prêt. */
    abstract class Stance extends BaseAbility {
        private final int slotIndex;
        Stance(String id, String name, Material icon, AbilitySlot slot, int index, DamageType type) {
            super(id, name, icon, slot, new double[]{6}, 0, 0, type);
            slotIndex = index;
            resourceCosts = new double[]{40, 36.6, 33.2, 29.8, 26.4, 23};
        }
        @Override public void setLevel(int l) { level = Math.clamp(l, 1, 6); }
        private boolean canAwaken() {
            long now = System.currentTimeMillis();
            return stance == slotIndex && awakenReadyAt > 0 && now >= awakenReadyAt && now >= stanceAt + 250 && now <= stanceAt + 5000;
        }
        @Override public boolean isOnCooldown(Player p) {
            return !canAwaken() && (System.currentTimeMillis() < lockUntil || super.isOnCooldown(p));
        }
        @Override public double getRemainingCooldown(Player p) {
            return canAwaken() ? 0 : Math.max(super.getRemainingCooldown(p), (lockUntil - System.currentTimeMillis()) / 1000.0);
        }
        @Override public double getResourceCost() { return canAwaken() ? 0 : super.getResourceCost(); }
        /** Tous sont des sorts de base : accélération normale, même pour R. */
        @Override public double getCurrentCooldown(ChampionStats s) { return 6 * (s == null ? 1 : s.getCooldownMultiplier()); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean awaken = canAwaken();
            if (awaken) deferCooldown(); // la recharge normale continue
            enter(c, slotIndex, awaken);
            start(c, s, awaken);
        }
        protected abstract void start(Player c, ChampionStats s, boolean awaken);
    }

    class AA extends BasicAttackAbility {
        AA() { super("udyr", Material.LEATHER, BASE_RANGE, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (monkHits > 0 && now < monkUntil) {
                if (awakenReadyAt - now > 1000) awakenReadyAt -= (long) (0.05 * awakenCooldownMs(c));
                if (--monkHits == 0) endMonk();
            }
            if (now < clawUntil)
                Kit.phys(c, t, Kit.at(Kit.rank(c, 1), 6, 12, 18, 24, 30, 36) + 0.20 * s.getBonusAD() + Kit.byLevel(c, 0.01, 0.02) * bonusHp());
            if (stanceHits <= 0 || now >= stanceUntil) return;
            int rank = Kit.rank(c, stance);
            boolean awake = awakened;
            switch (stance) {
                case 1 -> clawHit(c, s, t, rank, awake);
                case 2 -> {
                    double heal = (awake ? 0.024 : 0.012) * hpSystem.getMaxHP() + (awake ? 0.16 : 0.08) * s.getFinalAP();
                    Kit.heal(c, c, Kit.isMinion(t) ? 0.6 * heal : heal);
                    Fx.cut(t, Material.LIME_CONCRETE, 1);
                    Fx.rise(c, Material.LIME_STAINED_GLASS, awake ? 9 : 5);
                }
                case 3 -> { // étourdit chaque cible une fois ; toutes les attaques de la posture comptent
                    if (stunImmune.getOrDefault(t.getUniqueId(), 0L) <= now) {
                        stunImmune.put(t.getUniqueId(), now + (long) (1000 * Kit.at(rank, 6, 5.6, 5.2, 4.8, 4.4, 4)));
                        Fx.explode(t.getLocation(), 1.1, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
                        Kit.stun(t, 15);
                        Kit.sound(c, Sound.ENTITY_GOAT_RAM_IMPACT, 1f, 0.8f);
                    }
                    return;
                }
                default -> {
                    double d = Kit.at(rank, 10, 16, 22, 28, 34, 40) + 0.35 * s.getFinalAP();
                    Fx.wave(c.getLocation(), 3.7, Material.LIGHT_BLUE_STAINED_GLASS, 8); // battement d'ailes
                    Fx.scatter(t.getLocation(), 1.2, Material.BLUE_ICE, 6);
                    for (var e : Kit.enemies(c, c.getLocation(), 3.7)) Kit.magic(c, e, d);
                }
            }
            if (--stanceHits == 0) endStance();
        }
    }

    private void clawHit(Player c, ChampionStats s, LivingEntity t, int rank, boolean awake) {
        double pct = Kit.at(rank, 0.03, 0.04, 0.05, 0.06, 0.07, 0.08) + 0.035 * s.getBonusAD() / 100;
        if (awake) pct += Kit.byLevel(c, 0.02, 0.04) + 0.015 * s.getBonusAD() / 100 + 0.001 * bonusHp() / 100;
        double cap = 15 + s.getBonusAD() + 0.50 * s.getFinalAP();
        double d = pct * Kit.maxHp(t);
        Kit.phys(c, t, Kit.isMonster(t) ? Math.min(d, cap) : d);
        Fx.cut(t, Material.ORANGE_CONCRETE, 3); // trois griffures
        if (!awake) return;
        // Éveil : six éclairs en 1 s, qui rebondissent entre 3 ennemis au plus
        List<LivingEntity> near = Kit.enemies(c, t.getLocation(), 4.5);
        near.remove(t); near.addFirst(t);
        List<LivingEntity> chain = List.copyOf(near.subList(0, Math.min(3, near.size())));
        double bolt = Kit.byLevel(c, 0.015, 0.03) + 0.006 * s.getFinalAP() / 100, min = Kit.byLevel(c, 40, 160) / 6;
        Kit.repeat(0, 4, 6, i -> {
            LivingEntity e = chain.get(i % chain.size());
            if (!Kit.alive(e)) e = chain.getFirst();
            if (!Kit.alive(e) || !Kit.isEnemy(c, e)) return;
            double b = bolt * Kit.maxHp(e);
            Kit.magic(c, e, Kit.isMinion(e) ? Math.max(b, min) : Kit.isMonster(e) ? Math.min(b, cap) : b);
            Fx.bolt(e.getLocation(), Material.LIGHT_BLUE_STAINED_GLASS);
        });
        Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.6f, 1.5f);
    }

    class Q extends Stance {
        Q() {
            super("q_udyr", "Griffe sauvage", Material.POLAR_BEAR_SPAWN_EGG, AbilitySlot.Q, 1, DamageType.PHYSICAL);
            resourceCosts = new double[]{20};
        }
        @Override protected void start(Player c, ChampionStats s, boolean awaken) {
            clawUntil = System.currentTimeMillis() + 4000;
            Kit.attackSpeed(c, awaken ? Kit.byLevel(c, 0.20, 0.70) : Kit.at(getLevel(), 0.20, 0.32, 0.44, 0.56, 0.68, 0.80), 80);
            Kit.sound(c, Sound.ENTITY_POLAR_BEAR_WARNING, 1f, 1.1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Griffe (4 s) : +%.0f%% de vitesse d'attaque ; deux attaques à %.1f%% des PV max. Éveil : encore plus vite, avec des éclairs en chaîne.",
                    Kit.at(getLevel(), 20, 32, 44, 56, 68, 80), Kit.at(getLevel(), 3, 4, 5, 6, 7, 8) + 0.035 * s.getBonusAD());
        }
    }

    class W extends Stance {
        W() { super("w_udyr", "Cape de fer", Material.IRON_CHESTPLATE, AbilitySlot.W, 2, DamageType.PHYSICAL); }
        private double shield(ChampionStats s) {
            return Kit.at(getLevel(), 45, 65, 85, 105, 125, 145) + 0.50 * s.getBonusAD() + 0.40 * s.getFinalAP()
                    + Kit.at(getLevel(), 0.02, 0.023, 0.026, 0.029, 0.032, 0.035) * hpSystem.getMaxHP();
        }
        private double steal() { return Kit.at(getLevel(), 0.15, 0.16, 0.17, 0.18, 0.19, 0.20); }
        @Override protected void start(Player c, ChampionStats s, boolean awaken) {
            lifesteal = steal() * (awaken ? 2 : 1);
            s.addBonusLifeSteal(lifesteal);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 0.8f);
            Fx.shield(c, Material.LIME_STAINED_GLASS, 80);
            if (!awaken) { Kit.shield(c, c, shield(s), 80); return; }
            double max = hpSystem.getMaxHP();
            Kit.shield(c, c, Kit.byLevel(c, 20, 150) + s.getBonusAD() + 0.65 * s.getFinalAP() + 0.08 * max, 80);
            double heal = Kit.byLevel(c, 10, 75) + 0.50 * s.getBonusAD() + 0.325 * s.getFinalAP() + 0.04 * max;
            Kit.repeat(5, 5, 16, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Kit.heal(c, c, heal / 16);
                if (i % 4 == 0) Fx.rise(c, Material.LIME_CONCRETE, 4);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cape (4 s) : bouclier de %.0f ; deux attaques avec %.0f%% de vol de vie et un soin. Éveil : bouclier et soins supplémentaires, vol de vie doublé.",
                    shield(s), steal() * 100);
        }
    }

    class E extends Stance {
        E() { super("e_udyr", "Piétinement flamboyant", Material.BLAZE_POWDER, AbilitySlot.E, 3, DamageType.PHYSICAL); }
        private double speed(ChampionStats s) { return Kit.at(getLevel(), 0.25, 0.31, 0.37, 0.43, 0.49, 0.55) + 0.05 * s.getBonusAD() / 100; }
        @Override protected void start(Player c, ChampionStats s, boolean awaken) {
            double p = awaken ? Kit.byLevel(c, 0.30, 0.40) + 0.10 * s.getBonusAD() / 100 : speed(s);
            // Décroît jusqu'à 30 % de l'effet en 1,5 s, puis reste 4 s au total
            Kit.speed(c, 0.3 * p, 80);
            Kit.speedDecaying(c, 0.7 * p, 30);
            Fx.trail(c, awaken ? Material.SHROOMLIGHT : Material.ORANGE_STAINED_GLASS, 80); // sillage de braises
            if (awaken) { Kit.ccImmune(c, 30); Fx.shield(c, Material.RED_STAINED_GLASS, 30); } // insensible aux contrôles
            Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 0.8f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Piétinement (4 s) : +%.0f%% de vitesse (décroissant) ; chaque cible frappée est étourdie 0,75 s. Éveil : plus rapide et insensible aux contrôles 1,5 s.", speed(s) * 100);
        }
    }

    class R extends Stance {
        R() { super("r_udyr", "Tempête spirituelle", Material.PHANTOM_MEMBRANE, AbilitySlot.R, 4, DamageType.MAGICAL); }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 10, 18, 26, 34, 42, 50) + 0.175 * s.getFinalAP(); }
        private double slow() { return Kit.at(getLevel(), 0.15, 0.18, 0.21, 0.24, 0.27, 0.30); }
        @Override protected void start(Player c, ChampionStats s, boolean awaken) {
            double tick = tick(s), slow = slow(), minion = Kit.byLevel(c, 0.50, 0.80);
            if (blizzard != null) blizzard.cancel();
            Kit.sound(c, Sound.ENTITY_BREEZE_WIND_BURST, 1f, 0.7f);
            if (!awaken) {
                blizzard = Kit.aura(c, 3.7, 80, 10, Material.LIGHT_BLUE_STAINED_GLASS, l -> {
                    Fx.scatter(c.getLocation(), 3.7, Material.SNOW_BLOCK, 10); // rafales de neige
                    for (var e : l) { Kit.magic(c, e, Kit.isMinion(e) ? tick * minion : tick); Kit.slow(e, slow, 12); }
                });
                return;
            }
            // Éveil : la tempête quitte Udyr et poursuit l'ennemi le plus proche
            double pct = Kit.byLevel(c, 0.01, 0.0175) + 0.004375 * s.getFinalAP() / 100;
            double lo = Kit.byLevel(c, 5, 35), hi = Kit.byLevel(c, 10, 50), step = Kit.byLevel(c, 1.095, 2.5) / 2;
            Location at = c.getLocation();
            blizzard = Kit.repeat(0, 10, 8, i -> {
                if (!Kit.hasChampion(c) || !at.getWorld().equals(c.getWorld())) return;
                LivingEntity near = null; double best = 13;
                for (var e : Kit.enemies(c, at, 13)) {
                    double d = Kit.flatDistance(e.getLocation(), at) + (Kit.isChampion(e) ? 0 : 4); // champions d'abord
                    if (d < best) { best = d; near = e; }
                }
                if (near != null) at.add(Kit.toward(at, near.getLocation()).multiply(Math.min(step, Kit.flatDistance(at, near.getLocation()))));
                Kit.ring(at, 3.7, Material.BLUE_ICE, 12);
                Fx.tornado(at, 2.4, 4, i % 2 == 0 ? Material.LIGHT_BLUE_STAINED_GLASS : Material.WHITE_STAINED_GLASS, 12);
                Fx.scatter(at, 3.7, Material.BLUE_ICE, 6);
                for (var e : Kit.enemies(c, at, 3.7)) {
                    double extra = pct * Kit.maxHp(e);
                    if (Kit.isMonster(e)) extra = Math.max(lo, Math.min(hi, extra));
                    Kit.magic(c, e, (Kit.isMinion(e) ? tick * minion : tick) + extra);
                    Kit.slow(e, slow + 0.05, 12);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Blizzard autour d'Udyr (4 s) : %.0f dégâts magiques toutes les 0,5 s et ralentissement de %.0f%%. Éveil : la tempête poursuit les ennemis et inflige aussi un pourcentage de leurs PV max.", tick(s), slow() * 100);
        }
    }
}
