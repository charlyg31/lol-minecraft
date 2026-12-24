package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Mordekaiser, valeurs du wiki LoL. La jauge montre le bouclier potentiel d'Indestructible. */
public final class Mordekaiser extends BaseChampion {

    // Vortex de ténèbres
    private int stacks = 0;
    private long stacksUntil = 0;
    private List<Display> aura = new ArrayList<>(); // cercle collé à Mordekaiser
    // Indestructible
    private double potential = 0;
    private long lastCombat = 0;
    private final List<Double> shieldParts = new ArrayList<>();
    private double penApplied = 0; // passif d'Emprise funeste
    private Fx.Model bubble; // armure spectrale du bouclier
    private Duel duel;

    /** Masse Crépuscule, tête à 5,4 blocs de la main. */
    private static final List<Part> MACE = List.of(
            new Part(Material.POLISHED_DEEPSLATE, 0, 0, 2.4, 0.22, 0.22, 4.8), new Part(Material.NETHERITE_BLOCK, 0, 0, 5.4, 1.1, 1.1, 1.3),
            new Part(Material.EMERALD_BLOCK, 0, 0, 5.4, 1.2, 0.35, 1.4), new Part(Material.EMERALD_BLOCK, 0, 0, 5.4, 0.35, 1.2, 1.4),
            new Part(Material.IRON_BLOCK, 0.75, 0, 5.4, 0.5, 0.25, 0.25), new Part(Material.IRON_BLOCK, -0.75, 0, 5.4, 0.5, 0.25, 0.25),
            new Part(Material.IRON_BLOCK, 0, 0.75, 5.4, 0.25, 0.5, 0.25), new Part(Material.IRON_BLOCK, 0, 0, 6.2, 0.25, 0.25, 0.5));
    /** Main spectrale, doigts vers l'avant. */
    private static final List<Part> CLAW = List.of(
            new Part(Material.EMERALD_BLOCK, 0, 1, -0.4, 1.6, 0.5, 1), new Part(Material.GREEN_STAINED_GLASS, 0, 1, -1.4, 0.8, 0.6, 1.2),
            new Part(Material.BONE_BLOCK, 0.65, 1, 0.5, 0.22, 0.25, 1.1, 0.4), new Part(Material.BONE_BLOCK, 0.22, 1, 0.6, 0.22, 0.25, 1.2, 0.4),
            new Part(Material.BONE_BLOCK, -0.22, 1, 0.6, 0.22, 0.25, 1.2, 0.4), new Part(Material.BONE_BLOCK, -0.65, 1, 0.5, 0.22, 0.25, 1.1, 0.4),
            new Part(Material.EMERALD_BLOCK, 0.65, 0.5, 1.1, 0.18, 0.18, 0.8, 1.1), new Part(Material.EMERALD_BLOCK, 0.22, 0.5, 1.25, 0.18, 0.18, 0.8, 1.1),
            new Part(Material.EMERALD_BLOCK, -0.22, 0.5, 1.25, 0.18, 0.18, 0.8, 1.1), new Part(Material.EMERALD_BLOCK, -0.65, 0.5, 1.1, 0.18, 0.18, 0.8, 1.1));
    private static final List<Part> PLATES = List.of(
            new Part(Material.GREEN_STAINED_GLASS, 0, 1.05, 0.8, 1.4, 1.9, 0.08), new Part(Material.GREEN_STAINED_GLASS, 0, 1.05, -0.8, 1.4, 1.9, 0.08),
            new Part(Material.GREEN_STAINED_GLASS, 0.8, 1.05, 0, 0.08, 1.9, 1.4), new Part(Material.GREEN_STAINED_GLASS, -0.8, 1.05, 0, 0.08, 1.9, 1.4),
            new Part(Material.EMERALD_BLOCK, 0.8, 1.05, 0.8, 0.12, 2.1, 0.12), new Part(Material.EMERALD_BLOCK, -0.8, 1.05, 0.8, 0.12, 2.1, 0.12),
            new Part(Material.EMERALD_BLOCK, 0.8, 1.05, -0.8, 0.12, 2.1, 0.12), new Part(Material.EMERALD_BLOCK, -0.8, 1.05, -0.8, 0.12, 2.1, 0.12));
    /** Bande au sol de la zone d'un sort en ligne. */
    private static List<Part> lane(double length, double width) {
        return List.of(new Part(Material.GREEN_STAINED_GLASS, 0, 0.05, length / 2, width, 0.03, length));
    }
    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    private void clearBubble() { if (bubble != null) { bubble.remove(); bubble = null; } }

    public Mordekaiser() {
        super("mordekaiser", "Mordekaiser", ChampionRole.TOP,
                new ChampionStats(645, 61, 0, 37, 32, 0.625, 0, 335, 1.75, 5));
        getStats().setGrowthStats(104, 4, 4.2, 2.05, 0.01, 0.75);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5, ResourceSystem.ResourceType.FURY, 100, 0, 0, 0);
    }

    private void addStack(Player c) {
        boolean on = stacks >= 3 && System.currentTimeMillis() < stacksUntil;
        stacks = System.currentTimeMillis() < stacksUntil ? Math.min(3, stacks + 1) : 1;
        stacksUntil = System.currentTimeMillis() + 4000;
        if (stacks == 3 && !on) Kit.sound(c, Sound.ENTITY_WITHER_AMBIENT, 0.6f, 0.7f);
    }

    @Override public void onTick(Player self) {
        boolean rising = stacks >= 3 && System.currentTimeMillis() < stacksUntil && Kit.alive(self);
        if (rising) {
            Kit.speed(self, Kit.byStep(self, new int[]{6, 11}, 0.03, 0.06, 0.09), 5);
            for (LivingEntity e : Kit.enemies(self, self.getLocation(), 3.75)) { // toutes les 0,25 s
                double perSec = 5 + 0.30 * getStats().getFinalAP() + Kit.maxHp(e) * Kit.byLevel(self, 0.01, 0.05);
                if (Kit.isMonster(e)) perSec = Math.min(perSec, Kit.byLevel(self, 40, 200));
                Kit.magic(self, e, perSec / 4);
            }
        }
        if (!rising) Fx.clear(aura);
        else if ((aura.isEmpty() || !aura.getFirst().isValid()) && !Stealth.is(self)) aura = Fx.ringOn(self, 3.75, Material.GREEN_STAINED_GLASS, 600);
        double max = getStats().getFinalMaxHP(), cap = 0.30 * max;
        if (System.currentTimeMillis() - lastCombat > 1000) potential -= Kit.byLevel(self, 8, 25) / 4;
        boolean ready = getLevelSystem().getAbilityRank(2) > 0 && !getAbility(2).isOnCooldown(self) && shieldParts.isEmpty();
        potential = Math.max(ready ? 0.05 * max : 0, Math.min(cap, potential));
        getResourceSystem().setCurrent(100 * potential / cap);
    }
    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        store(dealt * 0.45 * (Kit.isChampion(target) ? 1 : 0.25));
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        // 7,5 % des dégâts avant réduction : on remonte à partir de l'armure
        store(taken * (1 + Math.max(0, getStats().getFinalArmor()) / 100) * 0.075 * (attacker != null ? 1 : 0.25));
    }
    private void store(double v) {
        lastCombat = System.currentTimeMillis();
        if (getLevelSystem().getAbilityRank(2) > 0) potential += v;
    }
    @Override public void onAbilityRanksChanged() {
        int r = getLevelSystem().getAbilityRank(3);
        double want = r == 0 ? 0 : Kit.at(r, 0.05, 0.075, 0.10, 0.125, 0.15);
        getStats().addBonusMagicPenPercent(want - penApplied);
        penApplied = want;
    }
    // Royaume des morts : seul l'adversaire du duel échange des dégâts avec Mordekaiser
    @Override public double outgoingMultiplier(Player self, LivingEntity target, DamageUtil.Type type, boolean ability) {
        return duel != null && duel.running && !target.equals(duel.target) ? 0 : 1;
    }
    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        return duel != null && duel.running && !duel.target.equals(attacker) ? 0 : 1;
    }
    @Override public void onDeath(Player self, Player killer) {
        stacks = 0; potential = 0;
        Fx.clear(aura); clearBubble();
        if (!shieldParts.isEmpty()) { // bouclier en cours perdu, sort en recharge
            for (double v : shieldParts) getStats().addShield(-v);
            shieldParts.clear();
            getAbility(2).triggerCooldown(self, getStats());
        }
        if (duel != null) { duel.finish(false); duel.returnStats(); }
    }

    class AA extends BasicAttackAbility {
        AA() { super("mordekaiser", Material.MACE, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            addStack(c);
            Kit.magic(c, t, 0.40 * s.getFinalAP());
        }
    }

    class Q extends BaseAbility {
        private static final double[] BASE = {80, 115, 150, 185, 220}, ISO = {0.30, 0.35, 0.40, 0.45, 0.50};
        Q() {
            super("q_mordekaiser", "Oblitération", Material.MACE, AbilitySlot.Q,
                    new double[]{8, 7, 6, 5, 4}, 6.25, 0, DamageType.MAGICAL);
            previewLine(6.25, 1.6);
        }
        private double dmg(ChampionStats s) {
            return 63 * (s.getChampionLevel() - 1) / 17.0 + Kit.at(getLevel(), BASE) + 1.20 * s.getBonusAD() + 0.70 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), iso = 1 + Kit.at(getLevel(), ISO);
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, 10); // immobile pendant le lancer
            double yaw = yaw(dir);
            Fx.Model zone = Fx.model(c.getLocation(), yaw, 1, 11, lane(6.25, 1.6));
            Fx.Model mace = Fx.model(c.getLocation().add(0, 1.2, 0), yaw, 1, 17, MACE);
            mace.pose(yaw, -115, 1, 3);
            Kit.repeat(1, 1, 10, i -> {
                if (!Kit.alive(c)) { zone.remove(); mace.remove(); return; }
                zone.move(c.getLocation()); mace.move(c.getLocation().add(0, 1.2, 0));
                if (i == 6) mace.pose(yaw, 8, 1, 3);
            });
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Fx.crack(c.getLocation(), dir, 6.25, Material.EMERALD_BLOCK, 8);
                Fx.scatter(c.getLocation().add(dir.clone().multiply(5.4)), 1.4, Material.GREEN_STAINED_GLASS, 10);
                Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 0.7f);
                List<LivingEntity> hit = Kit.inLine(c, c.getLocation(), dir, 6.25, 0.8);
                for (LivingEntity e : hit) { Kit.magic(c, e, hit.size() == 1 ? dmg * iso : dmg); addStack(c); }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coup de masse : %.0f dégâts magiques en ligne, +%.0f%% si un seul ennemi est touché.",
                    dmg(s), 100 * Kit.at(getLevel(), ISO));
        }
    }

    class W extends BaseAbility {
        private int serial = 0;
        private long openedAt = 0;
        W() {
            super("w_mordekaiser", "Indestructible", Material.NETHERITE_CHESTPLATE, AbilitySlot.W,
                    new double[]{12, 11, 10, 9, 8}, 0, 0, DamageType.MAGICAL);
        }
        /** Part encore debout du bouclier d'Indestructible. */
        private double left(ChampionStats s) {
            double sum = 0;
            for (double v : shieldParts) sum += v;
            return Math.min(sum, s.getShield());
        }
        private void drop(ChampionStats s) {
            for (double v : shieldParts) s.addShield(-v);
            shieldParts.clear();
            clearBubble();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!shieldParts.isEmpty()) { // relance : le reste devient un soin
                if (System.currentTimeMillis() - openedAt < 500) { cancelCast(); return; }
                double heal = left(s) * Kit.at(getLevel(), 0.35, 0.375, 0.40, 0.425, 0.45);
                serial++;
                drop(s);
                Kit.heal(c, c, heal);
                Fx.rise(c, Material.EMERALD_BLOCK, 12);
                Kit.sound(c, Sound.BLOCK_BEACON_DEACTIVATE, 0.8f, 0.7f);
                return;
            }
            if (potential < 1) { cancelCast(); Kit.msg(c, "Aucun bouclier en réserve", NamedTextColor.GRAY); return; }
            deferCooldown();
            openedAt = System.currentTimeMillis();
            int id = ++serial;
            // 8 parts de plus en plus petites, une perdue toutes les 0,5 s : décroissance exponentielle
            double total = 0;
            for (int i = 0; i < 8; i++) total += Math.pow(0.7, i);
            for (int i = 0; i < 8; i++) {
                double part = potential * Math.pow(0.7, i) / total;
                shieldParts.add(part); s.addShield(part);
            }
            potential = 0;
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_NETHERITE, 1f, 0.6f);
            clearBubble();
            bubble = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 82, PLATES);
            bubble.ride(c, 1, 80);
            Kit.repeat(10, 10, 8, i -> {
                if (serial != id || shieldParts.isEmpty()) return;
                s.addShield(-shieldParts.removeFirst());
                if (shieldParts.isEmpty()) { clearBubble(); triggerCooldown(c, s); }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : stocke 45%% des dégâts infligés et 7,5%% des dégâts subis (max %.0f). Actif : bouclier de ce montant qui s'estompe en 4 s ; relance : soigne de %.1f%% du reste.",
                    0.30 * s.getFinalMaxHP(), Kit.at(getLevel(), 35, 37.5, 40, 42.5, 45));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_mordekaiser", "Emprise funeste", Material.SKELETON_SKULL, AbilitySlot.E,
                    new double[]{16, 14, 12, 10, 8}, 9, 0, DamageType.MAGICAL);
            previewLine(9, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 80, 100, 120, 140) + 0.45 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            // La griffe sort du sol au bout de la ligne, puis revient vers le lanceur en raflant tout
            Fx.model(from, yaw(dir), 1, 15, lane(9, 2));
            Fx.Model claw = Fx.model(from.clone().add(dir.clone().multiply(9)).subtract(0, 1.8, 0), yaw(dir) + 180, 1.1, 24, CLAW);
            Kit.repeat(1, 1, 21, i -> {
                double z = i < 15 ? 9 : 9 - 1.5 * (i - 14), y = i < 15 ? -1.8 + 1.8 * Math.min(1, i / 10.0) : 0;
                claw.move(from.clone().add(dir.clone().multiply(z)).add(0, y, 0));
                if (i == 20) claw.remove();
            });
            Kit.sound(c, Sound.ENTITY_WITHER_SHOOT, 0.7f, 0.5f);
            Kit.later(15, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(from.getWorld())) return;
                for (LivingEntity e : Kit.inLine(c, from, dir, 9, 1)) {
                    Kit.magic(c, e, dmg);
                    Kit.pull(e, from, 2.5, 12);
                    addStack(c);
                }
                Fx.crack(from, dir, 9, Material.EMERALD_BLOCK, 6);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : %.1f%% de pénétration magique. Actif : griffe qui inflige %.0f dégâts magiques et attire les ennemis.",
                    Kit.at(getLevel(), 5, 7.5, 10, 12.5, 15), dmg(s));
        }
    }

    class R extends BaseAbility {
        private boolean casting = false;
        R() {
            super("r_mordekaiser", "Royaume des morts", Material.SOUL_LANTERN, AbilitySlot.R,
                    new double[]{120, 110, 100}, 7.15, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player target = casting ? null : Kit.aimedChampion(c, 7.15);
            if (target == null) { cancelCast(); if (!casting) Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            deferCooldown(); // pas de recharge si la cible disparaît pendant le lancer
            casting = true;
            Kit.slow(c, 0.95, 10);
            Kit.slow(target, 0.75, 10);
            Kit.reveal(c, target, 10);
            Fx.link(c, target, Material.GREEN_STAINED_GLASS, 0.3, 10);
            Fx.link(c, target, Material.EMERALD_BLOCK, 0.12, 10);
            Fx.itemOn(target, Material.SOUL_LANTERN, 2.7, 0.9, 10);
            Kit.sound(c, Sound.BLOCK_END_PORTAL_SPAWN, 0.6f, 0.7f);
            Kit.later(10, () -> {
                casting = false;
                if (!Kit.alive(c) || !Kit.alive(target) || !Kit.hasChampion(target) || !c.getWorld().equals(target.getWorld())) return;
                triggerCooldown(c, s);
                if (LolPlugin.getInstance().getCCManager().isCcImmune(target)) return;
                if (duel != null) { duel.finish(false); duel.returnStats(); }
                duel = new Duel(c, target);
                duel.start();
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Emmène un champion dans un duel de 7 s : aucun des deux ne peut sortir de l'arène et les autres ne peuvent pas blesser Mordekaiser. Il vole 10% des stats de sa cible, gardées jusqu'à sa réapparition s'il la tue.";
        }
    }

    /** Duel du Royaume des morts : arène de 12 blocs et stats volées. */
    private final class Duel {
        final Player c, target;
        final ChampionStats mine, theirs;
        final Location center;
        final double ad, ap, hp, armor, mr, as;
        Location mineAt, theirsAt;
        boolean running, stolen;
        // Bord du royaume : cercle d'émeraude et stèles funéraires
        BlockDisplay altar;
        List<Display> edge = new ArrayList<>();
        Fx.Model tombs;

        Duel(Player c, Player target) {
            this.c = c; this.target = target;
            mine = getStats(); theirs = Kit.stats(target);
            center = target.getLocation();
            ad = 0.10 * theirs.getFinalAD(); ap = 0.10 * theirs.getFinalAP(); hp = 0.10 * theirs.getFinalMaxHP();
            armor = 0.10 * theirs.getFinalArmor(); mr = 0.10 * theirs.getFinalMagicResist();
            as = 0.10 * (1 + theirs.getBonusAttackSpeedRatio());
        }
        private void give(ChampionStats s, double sign) {
            s.addBonusAD(sign * ad); s.addBonusAP(sign * ap); s.addBonusHP(sign * hp);
            s.addBonusArmor(sign * armor); s.addBonusMR(sign * mr); s.addBonusAttackSpeed(sign * as);
        }
        void start() {
            running = stolen = true;
            Kit.heal(c, c, hp);
            give(mine, 1); give(theirs, -1);
            mineAt = c.getLocation(); theirsAt = target.getLocation();
            Kit.msg(target, "💀 Royaume des morts !", NamedTextColor.DARK_GREEN);
            altar = Kit.display(center, Material.SCULK, 1.6f, 0.08f);
            edge = Fx.ringOn(altar, 12, Material.EMERALD_BLOCK, 141);
            List<Part> stones = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                double a = Math.PI * i / 5, x = Math.cos(a) * 12.3, z = Math.sin(a) * 12.3;
                stones.add(new Part(Material.POLISHED_DEEPSLATE, x, 1.6, z, 0.9, 3.2, 0.9));
                stones.add(new Part(Material.EMERALD_BLOCK, x, 3.4, z, 0.5, 0.5, 0.5));
            }
            tombs = Fx.model(center, 0, 1, 142, stones);
            Fx.wave(center, 12, Material.GREEN_STAINED_GLASS, 16);
            Kit.repeat(1, 1, 140, i -> {
                if (!running) return;
                if (!Kit.alive(target) || !target.getWorld().equals(center.getWorld())) { finish(!Kit.alive(target)); return; }
                if (!Kit.alive(c) || !c.getWorld().equals(center.getWorld())) { finish(false); return; }
                if (i % 20 == 0) Fx.link(target, c, Material.GREEN_STAINED_GLASS, 0.08, 20); // âme drainée
                mineAt = hold(c, mineAt); theirsAt = hold(target, theirsAt);
                if (i == 139) finish(false);
            });
        }
        /** Ramène le joueur à sa dernière position dans l'arène. */
        private Location hold(Player p, Location last) {
            if (Kit.flatDistance(p.getLocation(), center) <= 12) return p.getLocation();
            Location back = last.clone();
            back.setYaw(p.getLocation().getYaw()); back.setPitch(p.getLocation().getPitch());
            p.teleport(back);
            return last;
        }
        /** @param keep la cible est morte dans le royaume : stats gardées jusqu'à sa réapparition (100 s au plus) */
        void finish(boolean keep) {
            if (!running) return;
            running = false;
            Fx.clear(edge); tombs.remove(); altar.remove();
            give(theirs, 1);
            if (!keep) { returnStats(); return; }
            Kit.repeat(20, 20, 100, i -> { if (i == 99 || Kit.alive(target) || !target.isOnline()) returnStats(); });
        }
        void returnStats() { if (stolen) { stolen = false; give(mine, -1); } }
    }
}
