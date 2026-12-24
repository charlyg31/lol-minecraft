package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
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
    // Épée affichée au-dessus des cibles instables
    private final Map<UUID, List<Display>> marks = new HashMap<>();

    private static final Material GLASS = Material.LIGHT_BLUE_STAINED_GLASS;
    /** Lame de la garde d'Irelia, plantée pointe en bas. */
    private static final List<Fx.Part> BLADE = List.of(
            new Fx.Part(Material.IRON_BLOCK, 0, 1.0, 0, 0.3, 1.5, 0.08), new Fx.Part(Material.LIGHT_BLUE_CONCRETE, 0, 1.0, 0, 0.1, 1.4, 0.12),
            new Fx.Part(Material.IRON_BLOCK, 0, 0.15, 0, 0.16, 0.3, 0.07), new Fx.Part(Material.GOLD_BLOCK, 0, 1.8, 0, 0.55, 0.12, 0.16),
            new Fx.Part(Material.RED_CONCRETE, 0, 2.0, 0, 0.12, 0.35, 0.12));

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

    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Fait avancer un modèle en ligne droite, à la vitesse du projectile qu'il représente. */
    private static void fly(Fx.Model m, Location from, Vector dir, double speed, double range) {
        Vector step = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, (int) Math.ceil(range / speed * 20), i -> { if (m.alive()) m.move(from.clone().add(step.clone().multiply(i + 1))); });
    }
    /** Fait glisser un modèle d'un point à l'autre en {@code ticks}. */
    private static void slide(Fx.Model m, Location from, Location to, int ticks) {
        Vector v = to.toVector().subtract(from.toVector());
        Kit.repeat(0, 1, ticks, i -> { if (m.alive()) m.move(from.clone().add(v.clone().multiply((i + 1) / (double) ticks))); });
    }
    /** Éventail de lames qui vole en avant (large de 3,2 blocs). */
    private static List<Fx.Part> volley() {
        List<Fx.Part> l = new java.util.ArrayList<>();
        for (int i = -3; i <= 3; i++) {
            double x = 0.48 * i, z = -0.25 * Math.abs(i);
            l.add(new Fx.Part(Material.IRON_BLOCK, x, 0, z, 0.2, 0.08, 1.5));
            l.add(new Fx.Part(GLASS, x, 0, z - 0.9, 0.28, 0.2, 0.7));
        }
        return l;
    }
    /** Cercle de lames plantées (périmètre de l'ultime, garde). */
    private static List<Fx.Part> bladeRing(int n, double radius, double height, double width) {
        List<Fx.Part> l = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n, x = Math.cos(a) * radius, z = Math.sin(a) * radius;
            l.add(new Fx.Part(i % 2 == 0 ? Material.IRON_BLOCK : Material.LIGHT_BLUE_CONCRETE, x, height / 2, z, width, height, width));
        }
        return l;
    }

    /** Un sort a touché : un cumul par champion, ou un seul s'il n'y a que des unités. */
    private void spellHit(Player c, List<LivingEntity> hits) {
        if (hits.isEmpty()) return;
        int n = (int) hits.stream().filter(Kit::isChampion).count();
        boolean full = fervor == 4;
        fervor = Math.min(4, fervor + Math.max(1, n));
        fervorUntil = System.currentTimeMillis() + 6000;
        syncFervor();
        if (fervor < 4 || full) return;
        Kit.msg(c, "⚔ Ferveur ionienne au maximum !", NamedTextColor.AQUA);
        Fx.rise(c, GLASS, 8);
    }
    private void syncFervor() {
        if (!dancing && fervorUntil < System.currentTimeMillis()) fervor = 0;
        double want = fervor * lvl(0.10, 0.25);
        if (want == appliedAs) return;
        getStats().addBonusAttackSpeed(want - appliedAs);
        appliedAs = want;
    }
    private void mark(LivingEntity e) {
        if (!Kit.isChampion(e) && !Kit.isMonster(e)) return;
        unsteady.put(e.getUniqueId(), System.currentTimeMillis() + 5000);
        unmark(e);
        if (Kit.alive(e)) marks.put(e.getUniqueId(), Fx.itemOn(e, Material.IRON_SWORD, 2.75, 0.7, 100));
    }
    private void unmark(LivingEntity e) {
        var old = marks.remove(e.getUniqueId());
        if (old != null) Fx.clear(old);
    }

    @Override public void onTick(Player self) {
        if (dancing) fervorUntil = Math.max(fervorUntil, System.currentTimeMillis() + 1000);
        syncFervor();
        unsteady.values().removeIf(t -> t < System.currentTimeMillis());
        marks.keySet().removeIf(id -> !unsteady.containsKey(id)); // l'épée s'efface seule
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
            Fx.cut(t, GLASS, 1);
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
            double speed = 14 + s.getFinalMovementSpeed() / 100;
            Fx.trail(c, GLASS, (int) Math.ceil((Kit.flatDistance(c.getLocation(), e.getLocation()) + 1) / speed * 20) + 1);
            Kit.dashTo(c, e, speed, () -> {
                Vector dir = Kit.toward(c.getLocation(), e.getLocation());
                boolean marked = unsteady.remove(e.getUniqueId()) != null;
                unmark(e);
                Fx.cut(e, Material.IRON_BLOCK, marked ? 4 : 2);
                Kit.phys(c, e, dmg);
                Kit.onHitEffects(c, e);
                Kit.heal(c, c, heal);
                spellHit(c, List.of(e));
                if (!Kit.alive(e)) resetCooldown(c);
                else if (marked) reduceCooldown(c, getRemainingCooldown(c) - 0.2);
                Kit.dash(c, c.getLocation().add(dir.multiply(2.4)), speed, null); // traverse la cible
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
            // Lames qui tournent autour d'elle : leur ronde s'arrête avec la garde
            Fx.Model guard = Fx.model(c.getLocation(), 0, 1, 32, bladeRing(8, 1.1, 1.4, 0.14));
            Kit.repeat(0, 1, 32, i -> {
                if (!guard.alive()) return;
                if (!dancing || !Kit.alive(c) || fr.lolmc.champion.kit.Stealth.is(c)) { guard.remove(); return; }
                guard.move(c.getLocation().add(0, 0.35, 0));
                if (i % 2 == 0) guard.pose(24 * i, 0, 1, 2);
            });
            Kit.repeat(0, 2, 15, i -> {
                if (!dancing || !recast.active()) return;
                if (!Kit.alive(c)) { dancing = false; return; }
                Kit.slow(c, 0.95, 3); // immobile pendant la garde
                Kit.disarm(c, 4);
                Kit.msg(c, "🛡 Danse de défi " + Math.min(100, (int) ((System.currentTimeMillis() - startedAt) / 7.5)) + " %", NamedTextColor.AQUA);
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
            Location from = c.getLocation().add(0, 1, 0);
            Fx.thrust(from, Kit.facing(c), 8, 2.4, GLASS);
            Fx.thrust(from, Kit.facing(c), 8, 0.6, Material.IRON_BLOCK);
            Fx.slash(c, 2.4, 140, Material.WHITE_STAINED_GLASS);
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
        private Fx.Model blade;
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
            Fx.Model b = blade = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 90, BLADE);
            Location spot = first;
            slide(b, c.getLocation(), spot, 5); // vol : 0,26 s
            Kit.repeat(5, 10, 7, _ -> { if (blade == b) Kit.ring(spot, 0.7, GLASS, 11); });
            recast.open(70, () -> { converge(c, s, c.getLocation()); triggerCooldown(c, s); });
            Kit.msg(c, "Première lame posée : relance pour la seconde", NamedTextColor.AQUA);
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.4f);
        }
        private void converge(Player c, ChampionStats s, Location second) {
            clearCostOverride();
            Fx.Model old = blade; blade = null;
            Location a = first;
            if (!Kit.alive(c) || !a.getWorld().equals(second.getWorld())) { if (old != null) old.remove(); return; }
            Fx.Model other = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 14, BLADE);
            slide(other, c.getLocation(), second, 5);
            double dmg = dmg(s);
            Kit.later(5, () -> { // les lames se rejoignent le long d'une ligne visible avant l'impact
                Vector v = second.toVector().subtract(a.toVector());
                Location mid = a.clone().add(v.clone().multiply(0.5));
                if (old != null) slide(old, a, mid, 5);
                slide(other, second, mid, 5);
                if (v.length() > 0.3) Fx.beam(a.clone().add(0, 0.15, 0), v, v.length(), 0.35, Material.LIGHT_BLUE_CONCRETE, null, 7);
            });
            Kit.later(10, () -> { // vol de la lame (0,26 s) puis convergence (0,25 s)
                if (old != null) old.remove();
                other.remove();
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Vector v = second.toVector().subtract(a.toVector());
                double len = Kit.flatDistance(a, second);
                if (len > 0.3) Fx.beam(a.clone().add(0, 0.8, 0), v, v.length(), 1.2, Material.WHITE_STAINED_GLASS, GLASS, 8);
                Fx.wave(a.clone().add(v.clone().multiply(0.5)), 1.2, GLASS, 7);
                var hits = len > 0.3 ? Kit.inLine(c, a, v, len, 0.7) : Kit.enemies(c, a, 1.2);
                for (var e : hits) {
                    Kit.magic(c, e, dmg);
                    Kit.stun(e, 15);
                    Fx.cut(e, Material.WHITE_STAINED_GLASS, 2);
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
            // Les lames se rassemblent derrière elle pendant l'incantation, puis partent
            Fx.Model blades = Fx.model(c.getEyeLocation(), yaw(dir), 0.3, 30, volley());
            Kit.repeat(1, 1, 7, i -> {
                if (!Kit.alive(c)) { blades.remove(); return; }
                blades.move(c.getEyeLocation().subtract(dir.clone().multiply(0.8)).add(0, 0.5, 0));
                if (i == 0) blades.pose(yaw(dir), 0, 1, 6);
            });
            Kit.later(8, () -> {
                if (!Kit.alive(c)) { blades.remove(); return; }
                fly(blades, c.getEyeLocation(), dir, 20, 10);
                Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 1f, 1.3f);
                // S'arrête sur le premier champion touché, ou en bout de course
                Kit.shotFrom(c, c.getEyeLocation(), dir, 10, 1.6, 20, false, null, Kit::isChampion, null,
                        (touched, at) -> { blades.remove(); if (c.isOnline() && Kit.hasChampion(c)) land(c, at.clone().subtract(0, 1.5, 0), touched, dmg); });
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
            Fx.wave(at, 3, Material.WHITE_STAINED_GLASS, 8);
            Fx.scatter(at, 3, Material.IRON_BLOCK, 10);
            // Muraille de lames qui sort du sol sur le bord exact de la zone
            Fx.Model wall = Fx.model(at.clone().subtract(0, 1.8, 0), 0, 1, 50, bladeRing(18, 3, 1.6, 0.22));
            slide(wall, at.clone().subtract(0, 1.8, 0), at, 4);
            Kit.ring(at, 3, GLASS, 50);
            // Périmètre de lames : le franchir inflige les dégâts une fois et ralentit
            Map<UUID, Boolean> inside = new HashMap<>();
            Set<UUID> cut = new HashSet<>();
            Kit.repeat(0, 2, 25, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (var e : Kit.enemies(c, at, 5)) {
                    boolean in = Kit.flatDistance(e.getLocation(), at) <= 3;
                    Boolean before = inside.put(e.getUniqueId(), in);
                    if (before == null || before == in || !cut.add(e.getUniqueId())) continue;
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.90, 30);
                    Fx.cut(e, Material.IRON_BLOCK, 3);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance ses lames : %.0f dégâts magiques, cibles instables. Elles forment un périmètre 2,5 s ; le franchir inflige encore %.0f dégâts et ralentit de 90%% (1,5 s).", dmg(s), dmg(s));
        }
    }
}
