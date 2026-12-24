package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.game.JungleManager;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Aatrox, valeurs du wiki LoL. */
public final class Aatrox extends BaseChampion {

    private long stanceReadyAt = 0; // Posture du massacreur
    // Fossoyeur des mondes
    private long rUntil = 0;
    private double rAD = 0, rHeal = 0, rSpeed = 0;
    private Fx.Model wings;
    private boolean stanceShown = false;

    /** Épée des Darkin, lame vers l'avant, longue de 6,2 blocs. */
    private static final List<Part> SWORD = List.of(
            new Part(Material.BLACK_CONCRETE, 0, 0, 0, 0.14, 0.14, 1), new Part(Material.NETHERITE_BLOCK, 0, 0, 0.6, 1.4, 0.22, 0.25),
            new Part(Material.REDSTONE_BLOCK, 0, 0, 0.62, 0.32, 0.32, 0.32), new Part(Material.POLISHED_BLACKSTONE, 0, 0, 2.9, 0.62, 0.1, 4.4),
            new Part(Material.REDSTONE_BLOCK, 0, 0, 2.9, 0.2, 0.16, 4.4), new Part(Material.POLISHED_BLACKSTONE, 0, 0, 5.4, 0.42, 0.1, 0.7),
            new Part(Material.REDSTONE_BLOCK, 0, 0, 5.95, 0.18, 0.12, 0.5));
    /** Ailes déployées dans le dos (R). */
    private static final List<Part> WINGS = wings();
    private static List<Part> wings() {
        List<Part> l = new ArrayList<>();
        for (int side = -1; side <= 1; side += 2) {
            l.add(new Part(Material.NETHERITE_BLOCK, side * 0.6, 1.75, -0.4, 0.8, 0.2, 0.14));
            l.add(new Part(Material.NETHERITE_BLOCK, side * 1.4, 2.05, -0.5, 0.9, 0.2, 0.14));
            l.add(new Part(Material.REDSTONE_BLOCK, side * 0.6, 1.3, -0.42, 0.5, 0.8, 0.08));
            l.add(new Part(Material.RED_NETHER_BRICKS, side * 1.15, 1.4, -0.47, 0.5, 1.2, 0.08));
            l.add(new Part(Material.REDSTONE_BLOCK, side * 1.7, 1.55, -0.52, 0.45, 1.0, 0.08));
        }
        return l;
    }
    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }

    public Aatrox() {
        super("aatrox", "Aatrox", ChampionRole.TOP,
                new ChampionStats(650, 60, 0, 38, 32, 0.651, 0, 345, 1.75, 3));
        getStats().setGrowthStats(114, 5, 4.8, 2.05, 0.025, 0.5);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
    }

    private static boolean largeMonster(LivingEntity e) {
        if (!Kit.isMonster(e)) return false;
        var type = JungleManager.getMonsterType(e);
        return type == null || type.groupCount == 1 || Kit.isEpic(e) || e.getPersistentDataContainer()
                .has(new NamespacedKey(LolPlugin.getInstance(), "camp_large"), PersistentDataType.BYTE);
    }
    private static boolean important(LivingEntity e) { return Kit.isChampion(e) || largeMonster(e); }
    private void hastenStance(double seconds) { stanceReadyAt -= (long) (seconds * 1000); }

    @Override public void onTick(Player self) {
        boolean stance = System.currentTimeMillis() >= stanceReadyAt;
        setAutoAttackRange(stance ? 3.55 : 3.05);
        if (stance && !stanceShown && Kit.alive(self) && !Stealth.is(self)) Fx.icon(self, Material.NETHERITE_SWORD, 25); // posture prête
        stanceShown = stance;
        if (wings != null && Stealth.is(self)) { wings.remove(); wings = null; }
        if (rUntil == 0) return;
        if (System.currentTimeMillis() >= rUntil) { endR(); return; }
        Kit.speed(self, rSpeed, 5);
        rSpeed *= 0.90; // perd 10 % de sa valeur toutes les 0,25 s
    }
    private void endR() {
        if (wings != null) { wings.remove(); wings = null; }
        if (rUntil == 0) return;
        rUntil = 0;
        getStats().addBonusAD(-rAD); getStats().addRuneHealAmp(-rHeal);
        rAD = 0; rHeal = 0; rSpeed = 0;
    }
    @Override public void onDeath(Player self, Player killer) { endR(); }
    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (rUntil > 0) rUntil = Math.min(rUntil + 5000, System.currentTimeMillis() + 10000);
    }
    /** Passif de Ruée obscure : soin sur les dégâts infligés aux champions. */
    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (getLevelSystem().getAbilityRank(3) > 0 && Kit.isChampion(target))
            Kit.heal(self, self, dealt * (0.16 + 0.013 * getStats().getBonusHP() / 100));
    }

    class AA extends BasicAttackAbility {
        AA() { super("aatrox", Material.NETHERITE_SWORD, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (System.currentTimeMillis() < stanceReadyAt) {
                if (important(t)) hastenStance(2);
                return;
            }
            stanceReadyAt = System.currentTimeMillis() + (long) (Kit.byLevel(c, 22, 10) * 1000);
            double bonus = Kit.maxHp(t) * Kit.byLevel(c, 0.04, 0.10);
            if (Kit.isMonster(t)) bonus = Math.min(bonus, Kit.byLevel(c, 100, 320));
            double before = Kit.hp(t);
            Kit.magic(c, t, bonus);
            double dealt = Math.max(0, before - (t.isDead() ? 0 : Kit.hp(t)));
            Kit.heal(c, c, Kit.isMinion(t) ? dealt * 0.25 : dealt);
            Fx.cut(t, Material.REDSTONE_BLOCK, 3);
            Fx.rise(c, Material.RED_STAINED_GLASS, 6);
            Kit.sound(c, Sound.ENTITY_WITHER_HURT, 0.5f, 0.7f);
        }
    }

    class Q extends BaseAbility {
        private static final double[] BASE = {10, 25, 40, 55, 70}, AD = {0.60, 0.675, 0.75, 0.825, 0.90};
        private final Recast recast = new Recast();
        private long lastCast = 0;
        Q() {
            super("q_aatrox", "Épée des Darkin", Material.NETHERITE_SWORD, AbilitySlot.Q,
                    new double[]{14, 12, 10, 8, 6}, 6.25, 0, DamageType.PHYSICAL);
            previewLine(6.25, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), BASE) + Kit.at(getLevel(), AD) * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int n = recast.step();
            long now = System.currentTimeMillis();
            if (n > 0 && now - lastCast < 1000) { cancelCast(); return; } // 1 s entre deux coups
            lastCast = now;
            if (n < 2) { deferCooldown(); recast.open(80, () -> triggerCooldown(c, s)); }
            else recast.close();
            double dmg = dmg(s) * (1 + 0.25 * n);
            Vector dir = Kit.facing(c);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.5f);
            Kit.slow(c, 0.95, 12); // immobile pendant le lancer, sauf Ruée obscure
            windUp(c, dir, n);
            Kit.later(12, () -> { if (Kit.alive(c)) strike(c, dir, n, dmg); }); // suit Ruée obscure
        }
        /** L'épée se lève et la zone se dessine au sol pendant les 0,6 s du lancer. */
        private void windUp(Player c, Vector dir, int n) {
            double yaw = yaw(dir), size = n == 0 ? 1 : n == 1 ? 0.8 : 0.7;
            Vector ahead = dir.clone().multiply(n == 2 ? 2 : 0);
            Fx.Model zone = Fx.model(c.getLocation(), yaw, 1, 13, area(n));
            Fx.Model sword = Fx.model(c.getLocation().add(ahead).add(0, n == 2 ? 7.5 : 1.1, 0), yaw, size, 18, SWORD);
            sword.pose(n == 1 ? yaw - 80 : yaw, n == 0 ? -100 : n == 1 ? 0 : 90, size, 3);
            Kit.repeat(1, 1, 12, i -> {
                if (!Kit.alive(c)) { zone.remove(); sword.remove(); return; }
                zone.move(c.getLocation());
                sword.move(c.getLocation().add(ahead).add(0, n == 2 ? 4.3 + 3.2 * Math.min(1, (11 - i) / 4.0) : 1.1, 0));
                if (n == 0 && i == 8) sword.pose(yaw, 8, size, 3);
                if (n == 1 && i == 7) sword.pose(yaw - 10, 0, size, 2);
                if (n == 1 && i == 9) sword.pose(yaw + 60, 0, size, 2);
            });
        }
        /** Zone du coup {@code n} ; le bout de la lame (ou le centre du 3e coup) est plein. */
        private static List<Part> area(int n) {
            Material edge = Material.RED_STAINED_GLASS, sweet = Material.REDSTONE_BLOCK;
            List<Part> l = new ArrayList<>();
            if (n == 0) {
                l.add(new Part(edge, 0, 0.05, 2.25, 1.8, 0.03, 4.5));
                l.add(new Part(sweet, 0, 0.05, 5.375, 1.8, 0.03, 1.75));
            } else if (n == 1) for (int i = 0; i < 6; i++) {
                double z = -1 + 5.75 * (i + 0.5) / 6;
                l.add(new Part(z > 3 ? sweet : edge, 0, 0.05, z, 2 * (1.5 + (z + 1) / 5.75), 0.03, 5.75 / 6));
            } else {
                disc(l, edge, 3, 0.05);
                disc(l, sweet, 1.8, 0.08);
            }
            return l;
        }
        private static void disc(List<Part> l, Material m, double r, double y) {
            for (int i = 0; i < 8; i++) {
                double z = r * (-1 + (i + 0.5) / 4);
                l.add(new Part(m, 0, y, 2 + z, 2 * Math.sqrt(r * r - z * z), 0.03, r / 4));
            }
        }
        private void strike(Player c, Vector dir, int n, double dmg) {
            Location from = c.getLocation();
            if (n == 0) {
                Fx.crack(from, dir, 6.25, Material.REDSTONE_BLOCK, 8);
                Fx.scatter(from.clone().add(dir.clone().multiply(5.4)), 1.3, Material.RED_NETHER_BRICKS, 8);
            } else if (n == 1) Fx.slash(from.clone().add(0, 0.9, 0), dir, 4.75, 65, Material.REDSTONE_BLOCK);
            else Fx.explode(from.clone().add(dir.clone().multiply(2)), 3, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
            boolean any = false, sweetAny = false;
            for (LivingEntity e : Kit.enemies(c, from, 8)) {
                Vector to = e.getLocation().toVector().subtract(from.toVector()).setY(0);
                double along = to.dot(dir), lat = to.clone().subtract(dir.clone().multiply(along)).length();
                boolean hit, sweet;
                if (n == 0) { hit = along > -0.3 && along < 6.75 && lat < 1.4; sweet = along > 4.5; }
                else if (n == 1) {
                    double half = 1.5 + Math.max(0, Math.min(1, (along + 1) / 5.75));
                    hit = along > -1.3 && along < 5.25 && lat < half + 0.5; sweet = along > 3.0;
                } else {
                    double d = Math.hypot(along - 2, lat);
                    hit = d < 3.5; sweet = d < 2.1;
                }
                if (!hit) continue;
                double v = dmg * (sweet ? 1.75 : 1);
                if (Kit.isMinion(e)) v *= Kit.byStep(c, new int[]{6, 11, 16}, 0.55, 0.60, 0.65, 0.70);
                if (Kit.isMonster(e) && n == 0) v += 25;
                if (important(e)) { any = true; sweetAny |= sweet; }
                Kit.phys(c, e, v);
                if (sweet) { Kit.knockup(e, Kit.isMonster(e) ? 10 : 5); Kit.impact(e, Material.REDSTONE_BLOCK); }
            }
            if (any) hastenStance(sweetAny ? 4 : 2);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            double d = dmg(s);
            return String.format("Trois coups d'épée : %.0f, %.0f puis %.0f dégâts physiques. Le bout de la lame (ou le centre du 3e coup) fait 75%% de dégâts en plus et projette en l'air.",
                    d, d * 1.25, d * 1.5);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_aatrox", "Chaînes infernales", Material.IRON_CHAIN, AbilitySlot.W,
                    new double[]{18, 16.5, 15, 13.5, 12}, 8.25, 0, DamageType.PHYSICAL);
            previewLine(8.25, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 40, 50, 60, 70) + 0.40 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.25, 0.275, 0.30, 0.325, 0.35);
            Kit.sound(c, Sound.BLOCK_CHAIN_BREAK, 1f, 0.6f);
            Kit.shot(c, 8.25, 0.8, 18, false, Material.IRON_CHAIN, e -> {
                Location at = e.getLocation();
                Kit.phys(c, e, Kit.isMinion(e) ? dmg * 2 : dmg);
                Kit.slow(e, slow, 30);
                if (!important(e)) return;
                hastenStance(2);
                Kit.reveal(c, e, 30);
                Kit.ring(at, 3.5, Material.RED_STAINED_GLASS, 30);
                // Pieu planté au sol, relié à la cible tant que la chaîne tient
                BlockDisplay stake = Kit.display(at.clone().subtract(0, 0.9, 0), Material.NETHERITE_BLOCK, 0.45f, 1.3f);
                Fx.link(stake, e, Material.POLISHED_BLACKSTONE, 0.2, 30);
                Fx.link(stake, e, Material.RED_STAINED_GLASS, 0.32, 30);
                Kit.repeat(1, 1, 30, i -> {
                    if (!stake.isValid()) return;
                    if (!Kit.alive(c) || !Kit.alive(e) || !e.getWorld().equals(at.getWorld())
                            || Kit.flatDistance(e.getLocation(), at) > 3.5) { stake.remove(); return; } // chaîne brisée
                    if (i < 29) return;
                    stake.remove();
                    Kit.phys(c, e, dmg);
                    Fx.explode(at, 1.5, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
                    double d = Kit.flatDistance(e.getLocation(), at);
                    if (d > 0.4) Kit.push(e, Kit.toward(e.getLocation(), at), d, 14, null);
                    hastenStance(2);
                });
                Kit.later(32, () -> { if (stake.isValid()) stake.remove(); });
            }, null);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Chaîne : %.0f dégâts physiques et ralentissement au premier ennemi. S'il reste dans la zone 1,5 s, il subit à nouveau ces dégâts et est ramené au centre.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_aatrox", "Ruée obscure", Material.WITHER_SKELETON_SKULL, AbilitySlot.E,
                    new double[]{9, 8, 7, 6, 5}, 3, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Fx.trail(c, Material.BLACK_STAINED_GLASS, 9);
            Kit.dashForward(c, 3, 8, null);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : soigne de %.1f%% des dégâts infligés aux champions. Actif : ruée, possible pendant les autres sorts.",
                    16 + 1.3 * s.getBonusHP() / 100);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_aatrox", "Fossoyeur des mondes", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{120, 100, 80}, 0, 6, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endR();
            rAD = s.getFinalAD() * Kit.at(getLevel(), 0.20, 0.30, 0.40);
            rHeal = Kit.at(getLevel(), 0.50, 0.75, 1.00);
            rSpeed = Kit.at(getLevel(), 0.60, 0.80, 1.00);
            s.addBonusAD(rAD); s.addRuneHealAmp(rHeal);
            rUntil = System.currentTimeMillis() + 10000;
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 6)) {
                if (Kit.isChampion(e) || Kit.isEpic(e)) continue;
                Kit.fear(e, c.getLocation(), 60);
                Kit.slowDecaying(e, 0.99, 60);
            }
            wings = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1.1, 1200, WINGS);
            wings.ride(c, 1.1, 1200); // retirées par endR
            Fx.wave(c.getLocation(), 6, Material.REDSTONE_BLOCK, 14);
            Fx.pillar(c.getLocation(), 1.4, 6, Material.RED_STAINED_GLASS, 16);
            Fx.rise(c, Material.REDSTONE_BLOCK, 10);
            Kit.sound(c, Sound.ENTITY_WITHER_SPAWN, 0.8f, 1.1f);
            Kit.msg(c, "🩸 Fossoyeur des mondes !", NamedTextColor.DARK_RED);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("10 s : +%.0f%% de dégâts d'attaque, +%.0f%% de soins et vitesse accrue qui décroît. Effraie les sbires et monstres. Une élimination prolonge l'effet de 5 s.",
                    Kit.at(getLevel(), 20, 30, 40), Kit.at(getLevel(), 50, 75, 100));
        }
    }
}
