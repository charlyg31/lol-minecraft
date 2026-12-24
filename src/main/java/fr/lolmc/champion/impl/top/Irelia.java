package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Irelia, valeurs du wiki LoL. */
public final class Irelia extends BaseChampion {

    // Passif Ferveur ionienne : jusqu'à 4 cumuls de vitesse d'attaque, dégâts à l'impact au maximum
    private int fervor = 0;
    private long fervorUntil = 0;
    private double appliedAs = 0;
    // Cibles « instables » (E et R) : le Q se recharge aussitôt sur elles
    private final Map<UUID, Long> unsteady = new HashMap<>();
    // Danse de défi
    private boolean dancing = false;
    private long guardUntil = 0;
    private int guardRank = 1;

    public Irelia() {
        super("irelia", "Irelia", ChampionRole.TOP,
                new ChampionStats(630, 65, 0, 36, 30, 0.656, 0, 335, 2.0, 3.5));
        getStats().setGrowthStats(115, 3.5, 4.7, 2.05, 0.025, 0.85);
        setLolAttackRange(200);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.5, ResourceSystem.ResourceType.MANA, 350, 50, 8, 0.8);
    }

    private double lvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }

    /** Un sort a touché : un cumul par champion, ou un seul s'il n'y a que des unités. */
    private void spellHit(Player c, List<LivingEntity> hits) {
        if (hits.isEmpty()) return;
        int n = (int) hits.stream().filter(Kit::isChampion).count();
        fervor = Math.min(4, fervor + Math.max(1, n));
        fervorUntil = System.currentTimeMillis() + 6000;
        syncFervor();
        if (fervor == 4) Kit.msg(c, "⚔ Ferveur ionienne au maximum !", NamedTextColor.AQUA);
    }
    private void syncFervor() {
        if (!dancing && fervorUntil < System.currentTimeMillis()) fervor = 0;
        double want = fervor * lvl(0.10, 0.25);
        if (want == appliedAs) return;
        getStats().addBonusAttackSpeed(want - appliedAs);
        appliedAs = want;
    }
    private void mark(LivingEntity e) {
        if (Kit.isChampion(e) || Kit.isMonster(e)) unsteady.put(e.getUniqueId(), System.currentTimeMillis() + 5000);
    }

    @Override public void onTick(Player self) {
        if (dancing) fervorUntil = Math.max(fervorUntil, System.currentTimeMillis() + 1000);
        syncFervor();
        unsteady.values().removeIf(t -> t < System.currentTimeMillis());
    }

    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        if (!dancing && guardUntil < System.currentTimeMillis()) return 1;
        double red = Math.min(1, lvl(0.40, 0.70) + 0.08 * getStats().getFinalAP() / 100);
        return type == DamageUtil.Type.PHYSICAL ? 1 - red : type == DamageUtil.Type.MAGICAL ? 1 - red / 2 : 1;
    }

    class AA extends BasicAttackAbility {
        AA() { super("irelia", Material.IRON_SWORD, 3.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (fervor > 0 && (Kit.isChampion(t) || Kit.isMonster(t))) fervorUntil = System.currentTimeMillis() + 6000;
            if (fervor < 4) return;
            Kit.magic(c, t, lvl(10, 61) + 0.20 * s.getBonusAD());
            Kit.impact(t, Material.LIGHT_BLUE_STAINED_GLASS);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_irelia", "Rush fatal", Material.DIAMOND_SWORD, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 6, 0, DamageType.PHYSICAL);
            resourceCost = 15;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 5, 25, 45, 65, 85) + 0.80 * s.getFinalAD(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 0.09, 0.10, 0.11, 0.12, 0.13) * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 6.65);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible", NamedTextColor.GRAY); return; }
            double dmg = dmg(s) + (Kit.isMinion(e) ? lvl(50, 237) : 0), heal = heal(s);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.5f);
            Kit.dashTo(c, e, 14 + s.getFinalMovementSpeed() / 100, () -> {
                Vector dir = Kit.toward(c.getLocation(), e.getLocation());
                boolean marked = unsteady.remove(e.getUniqueId()) != null;
                Kit.phys(c, e, dmg);
                Kit.onHitEffects(c, e);
                Kit.heal(c, c, heal);
                spellHit(c, List.of(e));
                if (!Kit.alive(e)) resetCooldown(c);
                else if (marked) reduceCooldown(c, getRemainingCooldown(c) - 0.2);
                Kit.dash(c, c.getLocation().add(dir.multiply(2.4)), 20, null); // traverse la cible
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fonce sur un ennemi : %.0f dégâts physiques (+%.0f aux sbires), effets à l'impact et %.0f PV rendus. Relançable si la cible est instable ou meurt.",
                    dmg(s), lvl(50, 237), heal(s));
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private long startedAt;
        W() {
            super("w_irelia", "Danse de défi", Material.SHIELD, AbilitySlot.W,
                    new double[]{20, 18, 16, 14, 12}, 8, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
            previewLine(8, 2.4);
        }
        private double min(ChampionStats s) {
            return Kit.at(getLevel(), 10, 20, 30, 40, 50) + 0.40 * s.getFinalAD() + 0.50 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) { recast.close(); release(c, s); return; } // la recharge part ici
            deferCooldown(); overrideCost(0);
            startedAt = System.currentTimeMillis();
            dancing = true;
            recast.open(30, () -> { release(c, s); triggerCooldown(c, s); });
            Kit.repeat(0, 2, 15, i -> {
                if (!dancing || !recast.active()) return;
                if (!Kit.alive(c)) { dancing = false; return; }
                Kit.slow(c, 0.95, 3); // immobile pendant la garde
                Kit.disarm(c, 4);
                Kit.msg(c, "🛡 Danse de défi " + Math.min(100, (int) ((System.currentTimeMillis() - startedAt) / 7.5)) + " %", NamedTextColor.AQUA);
                if (i % 5 == 0) Kit.ring(c.getLocation(), 1.2, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            });
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 1.4f);
        }
        private void release(Player c, ChampionStats s) {
            clearCostOverride();
            dancing = false;
            if (!Kit.alive(c)) return;
            guardUntil = System.currentTimeMillis() + 500;
            double charge = Math.min(1, (System.currentTimeMillis() - startedAt) / 750.0);
            double dmg = min(s) * (1 + 2 * charge);
            Kit.beam(c.getLocation().add(0, 1, 0), Kit.facing(c), 8, Material.LIGHT_BLUE_STAINED_GLASS, 6);
            var hits = Kit.inLine(c, c.getLocation(), Kit.facing(c), 8, 1.2);
            for (var e : hits) Kit.phys(c, e, dmg);
            spellHit(c, hits);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se met en garde 1,5 s au plus (dégâts physiques subis -%.0f%%, magiques -%.0f%%), puis frappe devant elle : %.0f à %.0f dégâts physiques selon la charge. Relance pour frapper.",
                    Math.min(100, lvl(40, 70) + 0.08 * s.getFinalAP()), Math.min(100, lvl(40, 70) + 0.08 * s.getFinalAP()) / 2, min(s), 3 * min(s));
        }
    }

    class E extends BaseAbility {
        private final Recast recast = new Recast();
        private Location first;
        private BlockDisplay blade;
        E() {
            super("e_irelia", "Duo parfait", Material.IRON_BARS, AbilitySlot.E,
                    new double[]{16, 14.5, 13, 11.5, 10}, 7.75, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewCircle(7.75, 0.7);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 110, 150, 190, 230) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) { recast.close(); converge(c, s, Kit.ground(c, 7.75)); return; }
            deferCooldown(); overrideCost(0);
            first = Kit.ground(c, 7.75);
            blade = Kit.display(first, Material.IRON_BLOCK, 0.2f, 1.6f);
            recast.open(70, () -> { converge(c, s, c.getLocation()); triggerCooldown(c, s); });
            Kit.msg(c, "Première lame posée : relance pour la seconde", NamedTextColor.AQUA);
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.4f);
        }
        private void converge(Player c, ChampionStats s, Location second) {
            clearCostOverride();
            BlockDisplay old = blade; blade = null;
            Location a = first;
            if (!Kit.alive(c) || !a.getWorld().equals(second.getWorld())) { if (old != null) old.remove(); return; }
            BlockDisplay other = Kit.display(second, Material.IRON_BLOCK, 0.2f, 1.6f);
            double dmg = dmg(s);
            Kit.later(10, () -> { // vol de la lame (0,26 s) puis convergence (0,25 s)
                if (old != null) old.remove();
                other.remove();
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Vector v = second.toVector().subtract(a.toVector());
                double len = Kit.flatDistance(a, second);
                if (len > 0.3) Kit.beam(a.clone().add(0, 0.8, 0), v, v.length(), Material.WHITE_STAINED_GLASS, 6);
                var hits = len > 0.3 ? Kit.inLine(c, a, v, len, 0.7) : Kit.enemies(c, a, 1.2);
                for (var e : hits) {
                    Kit.magic(c, e, dmg);
                    Kit.stun(e, 15);
                    Kit.reveal(c, e, 20);
                    mark(e);
                }
                spellHit(c, hits);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pose deux lames (relance dans les 3,5 s) qui se rejoignent : %.0f dégâts magiques, étourdissement de 0,75 s ; les champions et monstres deviennent instables 5 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_irelia", "Pointe de l'avant-garde", Material.NETHERITE_SWORD, AbilitySlot.R,
                    new double[]{125, 105, 85}, 10, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(10, 3.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 125, 200, 275) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, 8);
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 1f, 1.3f);
                // S'arrête sur le premier champion touché, ou en bout de course
                Kit.shotFrom(c, c.getEyeLocation(), dir, 10, 1.6, 20, false, Material.IRON_SWORD, Kit::isChampion, null,
                        (touched, at) -> { if (c.isOnline() && Kit.hasChampion(c)) land(c, at.clone().subtract(0, 1.5, 0), touched, dmg); });
            });
        }
        private void land(Player c, Location at, List<LivingEntity> touched, double dmg) {
            Set<LivingEntity> hits = new HashSet<>(Kit.enemies(c, at, 3));
            hits.addAll(touched);
            for (var e : hits) {
                Kit.magic(c, e, dmg);
                Kit.reveal(c, e, 20);
                mark(e);
            }
            spellHit(c, List.copyOf(hits));
            Kit.burst(at, Material.WHITE_STAINED_GLASS, 3);
            // Périmètre de lames : le franchir inflige les dégâts une fois et ralentit
            Map<UUID, Boolean> inside = new HashMap<>();
            Set<UUID> cut = new HashSet<>();
            Kit.repeat(0, 2, 25, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                if (i % 5 == 0) Kit.ring(at, 3, Material.IRON_BLOCK, 12);
                for (var e : Kit.enemies(c, at, 5)) {
                    boolean in = Kit.flatDistance(e.getLocation(), at) <= 3;
                    Boolean before = inside.put(e.getUniqueId(), in);
                    if (before == null || before == in || !cut.add(e.getUniqueId())) continue;
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.90, 30);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance ses lames : %.0f dégâts magiques, cibles instables. Elles forment un périmètre 2,5 s ; le franchir inflige encore %.0f dégâts et ralentit de 90%% (1,5 s).", dmg(s), dmg(s));
        }
    }
}
