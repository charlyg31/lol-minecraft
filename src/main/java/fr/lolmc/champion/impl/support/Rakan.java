package fr.lolmc.champion.impl.support;

import fr.lolmc.champion.kit.Stealth;
import org.bukkit.entity.Display;
import org.bukkit.util.Vector;
import java.util.List;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.champion.kit.Recast;
import org.bukkit.Location;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Rakan, valeurs du wiki LoL. */
public final class Rakan extends BaseChampion {

    // Passif Plumes enchantées : bouclier qui revient tout seul
    private long shieldAt = 0;
    private boolean shielded = false;

    private static final List<Part> QUILL = List.of(
            new Part(Material.WHITE_CONCRETE, 0, 0, 0, 0.1, 0.1, 1.7), new Part(Material.GOLD_BLOCK, 0.18, 0, 0.1, 0.32, 0.06, 1.1), new Part(Material.GOLD_BLOCK, -0.18, 0, 0.1, 0.32, 0.06, 1.1),
            new Part(Material.RED_CONCRETE, 0, 0, 0.85, 0.3, 0.08, 0.5), new Part(Material.YELLOW_STAINED_GLASS, 0, 0, -0.2, 0.9, 0.04, 0.9));
    private static final List<Part> WINGS = List.of( // cape de plumes déployée
            new Part(Material.GOLD_BLOCK, 0.5, 1.4, -0.35, 0.4, 1.3, 0.1), new Part(Material.GOLD_BLOCK, -0.5, 1.4, -0.35, 0.4, 1.3, 0.1),
            new Part(Material.RED_CONCRETE, 0.9, 1.6, -0.42, 0.38, 1.3, 0.1), new Part(Material.RED_CONCRETE, -0.9, 1.6, -0.42, 0.38, 1.3, 0.1),
            new Part(Material.GOLD_BLOCK, 1.3, 1.85, -0.5, 0.36, 1.2, 0.1), new Part(Material.GOLD_BLOCK, -1.3, 1.85, -0.5, 0.36, 1.2, 0.1),
            new Part(Material.YELLOW_CONCRETE, 1.65, 2.15, -0.58, 0.32, 1.0, 0.1), new Part(Material.YELLOW_CONCRETE, -1.65, 2.15, -0.58, 0.32, 1.0, 0.1));

    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Modèle qui avance avec un projectile ; celui-ci le retire en s'arrêtant. */
    private static Fx.Model fly(Location start, Vector dir, double speed, double range, List<Part> parts) {
        Location from = start.clone();
        Vector d = dir.clone().normalize();
        double yaw = yaw(d), pitch = -Math.toDegrees(Math.asin(Math.clamp(d.getY(), -1, 1)));
        int life = (int) (range / speed * 20) + 3;
        Fx.Model m = Fx.model(from, yaw, 1, life, parts);
        m.pose(yaw, pitch, 1, 1);
        Kit.repeat(0, 1, life, i -> { if (m.alive()) m.move(from.clone().add(d.clone().multiply(speed / 20 * (i + 1)))); });
        return m;
    }

    public Rakan() {
        super("rakan", "Rakan", ChampionRole.SUPPORT,
                new ChampionStats(610, 62, 0, 30, 32, 0.635, 0, 335, 3, 5));
        getStats().setGrowthStats(99, 3.5, 4.9, 2.05, 0.03, 0.5);
        setLolAttackRange(300);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5, ResourceSystem.ResourceType.MANA, 315, 50, 8.75, 0.5);
    }

    @Override public void onTick(Player self) {
        ChampionStats s = getStats();
        long now = System.currentTimeMillis();
        double full = Kit.byLevel(self, 30, 225) + 0.95 * s.getFinalAP();
        if (shielded) {
            if (s.getShield() <= 0.5) { // brisé : il revient après sa recharge
                shielded = false;
                shieldAt = now + (long) (1000 * Kit.byLevel(self, 40, 14.5));
            } else if (getHPSystem().msSinceLastDamage() > 5000 && s.getShield() < full - 1) s.addShield(full - s.getShield());
        } else if (now >= shieldAt) {
            shielded = true;
            s.addShield(full);
            Fx.shield(self, Material.YELLOW_STAINED_GLASS, 20);
            Kit.sound(self, Sound.ITEM_ARMOR_EQUIP_GOLD, 0.7f, 1.5f);
        }
    }
    /** Chaque champion touché réduit la recharge du bouclier d'1 s. */
    private void feather(LivingEntity e) { if (Kit.isChampion(e)) shieldAt -= 1000; }

    class AA extends BasicAttackAbility {
        AA() { super("rakan", Material.FEATHER, 4.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { feather(t); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_rakan", "Rémige rayonnante", Material.FEATHER, AbilitySlot.Q,
                    new double[]{11, 10, 9, 8, 7}, 9, 0, DamageType.MAGICAL);
            resourceCost = 45;
            previewLine(9, 1.3);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 115, 160, 205, 250) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getEyeLocation(); Vector dir = from.getDirection();
            Fx.Model quill = fly(from, dir, 18.5, 9, QUILL);
            Kit.shotFrom(c, from, dir, 9, 0.65, 18.5, false, null, null, e -> {
                Kit.magic(c, e, dmg);
                feather(e);
                Kit.impact(e, Material.YELLOW_STAINED_GLASS);
                if (Kit.isChampion(e) || Kit.isEpic(e)) bloom(c, Kit.byLevel(c, 40, 210) + 0.55 * s.getFinalAP());
            }, (hits, end) -> quill.remove());
            Kit.sound(c, Sound.ENTITY_BREEZE_SHOOT, 1f, 1.5f);
        }
        /** Soin de zone autour de Rakan : au contact d'un champion allié, sinon après 3 s. */
        private void bloom(Player c, double heal) {
            boolean[] done = {false};
            List<Display> ring = Fx.ringOn(c, 2, Material.YELLOW_STAINED_GLASS, 60);
            Kit.repeat(5, 5, 12, i -> {
                if (done[0] || !Kit.alive(c) || !Kit.hasChampion(c)) return;
                if (i < 11 && Kit.allies(c, c.getLocation(), 1.8, false).isEmpty()) return;
                done[0] = true;
                Fx.clear(ring);
                Fx.wave(c.getLocation(), 2, Material.LIME_STAINED_GLASS, 10);
                for (Player a : Kit.allies(c, c.getLocation(), 2, true)) { Kit.heal(c, a, heal); Fx.rise(a, Material.LIME_STAINED_GLASS, 10); }
                Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Plume : %.0f dégâts magiques. Toucher un champion ou un monstre épique soigne Rakan et ses alliés au contact (ou après 3 s).", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_rakan", "Entrée triomphale", Material.GOLDEN_BOOTS, AbilitySlot.W,
                    new double[]{14, 13, 12, 11, 10}, 6.5, 2.75, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
            previewCircle(6.5, 2.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 120, 170, 220, 270) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Fx.trail(c, Material.GOLD_BLOCK, 9);
            Kit.sound(c, Sound.ENTITY_BREEZE_JUMP, 1f, 1.3f);
            Kit.dash(c, Kit.ground(c, 6.5), 17, () -> {
                if (!Kit.alive(c)) return;
                Kit.ring(c.getLocation(), 2.75, Material.YELLOW_STAINED_GLASS, 7); // 0,35 s avant l'envol
                Fx.disc(c.getLocation(), 2.75, Material.YELLOW_STAINED_GLASS, 7);
                Kit.later(7, () -> {
                    if (!Kit.alive(c)) return;
                    for (var e : Kit.enemies(c, c.getLocation(), 2.75)) {
                        Kit.magic(c, e, dmg);
                        feather(e);
                        if (Kit.alive(e)) Kit.knockup(e, 20);
                    }
                    Fx.explode(c.getLocation(), 2.75, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
                    Fx.rise(c, Material.RED_CONCRETE, 10);
                    Kit.sound(c, Sound.ENTITY_BREEZE_WIND_BURST, 1f, 1.2f);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fonce au point visé puis s'élève : %.0f dégâts magiques et projection en l'air 1 s.", dmg(s));
        }
    }

    class E extends BaseAbility {
        private final Recast again = new Recast();
        E() {
            super("e_rakan", "Valse guerrière", Material.GOLDEN_CHESTPLATE, AbilitySlot.E,
                    new double[]{20, 18, 16, 14, 12}, 7, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.70 * s.getFinalAP(); }
        private Player partner(Player c) { // Xayah : portée de 10 blocs
            Player far = Kit.aimedAlly(c, 10.65);
            return far != null && Kit.champ(far).getId().equals("xayah") ? far : Kit.aimedAlly(c, 7.65);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = partner(c);
            if (ally == null) { cancelCast(); Kit.msg(c, "Aucun allié visé", NamedTextColor.GRAY); return; }
            Kit.shield(c, ally, shield(s), 60);
            Kit.dashTo(c, ally, 12.5 + 0.8 * s.getFinalMovementSpeed() / 100, null);
            Fx.trail(c, Material.GOLD_BLOCK, 14);
            Fx.link(c, ally, Material.YELLOW_STAINED_GLASS, 0.12, 12);
            Fx.shield(ally, Material.YELLOW_STAINED_GLASS, 60);
            Kit.sound(c, Sound.ITEM_ELYTRA_FLYING, 0.4f, 1.8f);
            Kit.later(8, () -> c.stopSound(Sound.ITEM_ELYTRA_FLYING));
            if (again.active()) { again.close(); clearCostOverride(); return; }
            deferCooldown(); overrideCost(0);
            again.open(100, () -> { clearCostOverride(); triggerCooldown(c, s); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rejoint un allié et lui donne un bouclier de %.0f (3 s). Relance gratuite pendant 5 s.", shield(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_rakan", "Danse ultime", Material.GOLDEN_HELMET, AbilitySlot.R,
                    new double[]{130, 110, 90}, 0, 1.5, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 200, 300) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int charm = (int) Kit.at(getLevel(), 20, 25, 30);
            Set<UUID> hit = new HashSet<>();
            int[] end = {80};              // durée, +0,25 s par champion touché
            boolean[] first = {true};
            Kit.slow(c, 0.95, 10); // 0,5 s de lancer
            Fx.rise(c, Material.GOLD_BLOCK, 12);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_ELYTRA, 1f, 1.2f);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Fx.Model wings = Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.4, 125, WINGS);
                List<Display> ring = Fx.ringOn(c, 1.5, Material.GOLD_BLOCK, 125);
                Kit.speed(c, 0.75, 80);
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1.2f);
                Kit.repeat(0, 2, 60, i -> {
                    int now = i * 2;
                    if (now >= end[0] || !Kit.alive(c) || !Kit.hasChampion(c)) { wings.remove(); Fx.clear(ring); return; }
                    Location at = c.getLocation();
                    if (Stealth.is(c)) wings.remove();
                    wings.move(at);
                    wings.pose(at.getYaw(), 0, 1 + 0.12 * Math.sin(i * 0.8), 2); // battement
                    if (i % 3 == 0 && !Stealth.is(c)) Fx.trail(c, Material.YELLOW_STAINED_GLASS, 2);
                    for (var e : Kit.enemies(c, at, 1.5)) {
                        if (!hit.add(e.getUniqueId())) continue;
                        Kit.magic(c, e, dmg);
                        feather(e);
                        Fx.itemOn(e, Material.PINK_TULIP, 2.7, 0.8, charm);
                        Kit.impact(e, Material.PINK_STAINED_GLASS);
                        Kit.slow(e, 0.75, charm);
                        Kit.charm(e, c, charm);
                        if (!Kit.isChampion(e)) continue;
                        int left = end[0] - now;
                        end[0] += 5;
                        Kit.later(left, () -> { if (Kit.alive(c)) Kit.speed(c, 0.75, 5); });
                        if (first[0]) { first[0] = false; Kit.speedDecaying(c, 0.75, 40); }
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("+75%% de vitesse pendant 4 s. Chaque ennemi touché subit %.0f dégâts magiques, est charmé %.2f s et ralenti. Prolongé par champion touché.",
                    dmg(s), Kit.at(getLevel(), 1, 1.25, 1.5));
        }
    }
}
