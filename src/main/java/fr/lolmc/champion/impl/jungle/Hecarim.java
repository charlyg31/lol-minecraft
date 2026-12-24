package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.Compat;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.bukkit.entity.Display;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Hecarim, valeurs du wiki LoL. */
public final class Hecarim extends BaseChampion {

    private static final double BASE_SPEED = 345, ATTACK_RANGE = 3.05;

    private double warpathAD = 0;              // AD donnée par le passif
    private int rampage = 0;                   // cumuls de Carnage
    private long rampageUntil = 0;
    private long dreadUntil = 0;               // Essence de la peur
    private double unitHealLeft = 0;
    private long chargeStart = 0;              // Charge dévastatrice (0 : inactive)
    private double chargeSpeed = 0;
    private final List<Display> spear = new ArrayList<>(); // lance prête pendant la charge

    public Hecarim() {
        super("hecarim", "Hecarim", ChampionRole.JUNGLE,
                new ChampionStats(625, 66, 0, 32, 32, 0.67, 0, 345, 1.75, 7));
        getStats().setGrowthStats(106, 3.7, 5.45, 2.05, 0.025, 0.75);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("hecarim", Material.IRON_SPEAR, 3.05, BaseAbility.DamageType.PHYSICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.MANA, 280, 40, 7, 0.8);
    }

    /** Vitesse bonus réelle, accélérations en % comprises. */
    private double bonusSpeed(Player c) {
        double ms = getStats().getFinalMovementSpeed();
        var attr = c.getAttribute(Compat.movementSpeed());
        var mod = attr == null ? null : attr.getModifier(new NamespacedKey(LolPlugin.getInstance(), "lol_movespeed"));
        if (mod != null) ms = Math.max(ms, (1 + mod.getAmount()) * BASE_SPEED);
        return Math.max(0, ms - BASE_SPEED);
    }

    private double chargeRatio() { return Math.min(1, (System.currentTimeMillis() - chargeStart) / 4000.0); }

    private void setChargeSpeed(double v) { getStats().addBonusMoveSpeed(v - chargeSpeed); chargeSpeed = v; }

    private void endCharge() {
        if (chargeStart == 0) return;
        chargeStart = 0;
        Fx.clear(spear);
        setChargeSpeed(0);
        setAutoAttackRange(ATTACK_RANGE);
    }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (chargeStart > 0) {
            if (now - chargeStart >= 4000) endCharge();
            else {
                setChargeSpeed((0.25 + 0.40 * chargeRatio()) * (getStats().getFinalMovementSpeed() - chargeSpeed));
                setAutoAttackRange(ATTACK_RANGE + Math.min(0.9, 0.5 + 2 * chargeRatio())); // au-delà de 4 blocs, l'attaque deviendrait un tir
            }
        }
        if (rampage > 0 && now >= rampageUntil) { rampage--; rampageUntil = now + 1000; }
        double ad = Kit.byLevel(self, 0.12, 0.24) * bonusSpeed(self);
        getStats().addBonusAD(ad - warpathAD);
        warpathAD = ad;
    }

    @Override public void onDeath(Player self, Player killer) { endCharge(); rampage = 0; dreadUntil = 0; }

    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (System.currentTimeMillis() >= dreadUntil || !self.getWorld().equals(target.getWorld())
                || target.getLocation().distance(self.getLocation()) > 5.75) return;
        double heal = 0.25 * dealt;
        if (!Kit.isChampion(target)) { heal = Math.min(heal, unitHealLeft); unitHealLeft -= heal; }
        Kit.heal(self, self, heal);
    }

    class Q extends BaseAbility {
        Q() {
            super("q_hecarim", "Carnage", Material.IRON_AXE, AbilitySlot.Q,
                    new double[]{4, 4, 4, 4, 4}, 0, 3.75, DamageType.PHYSICAL);
            resourceCosts = new double[]{28, 26, 24, 22, 20};
        }
        @Override public double getCurrentCooldown(ChampionStats s) {
            return (4 - 0.75 * rampage) * (s == null ? 1 : s.getCooldownMultiplier());
        }
        private double dmg(ChampionStats s) {
            return (Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.90 * s.getBonusAD()) * (1 + rampage * 0.03 * (1 + s.getBonusAD() / 100));
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            var hits = Kit.enemies(c, c.getLocation(), 3.75);
            for (var e : hits) Kit.phys(c, e, Kit.isMinion(e) ? 0.60 * dmg : dmg);
            if (!hits.isEmpty()) { rampage = Math.min(3, rampage + 1); rampageUntil = System.currentTimeMillis() + 8000; }
            Fx.slash(c, 3.75, 360, rampage >= 3 ? Material.SEA_LANTERN : Material.CYAN_STAINED_GLASS);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Frappe autour de lui : %.0f dégâts physiques (60%% aux sbires). Toucher donne un cumul (3 max) : plus de dégâts et 0,75 s de recharge en moins.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_hecarim", "Essence de la peur", Material.SOUL_LANTERN, AbilitySlot.W,
                    new double[]{14, 14, 14, 14, 14}, 0, 5.25, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 20, 30, 40, 50, 60) + 0.20 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double tick = tick(s), res = Kit.at(getLevel(), 5, 10, 15, 20, 25);
            dreadUntil = System.currentTimeMillis() + 4000;
            unitHealLeft = Kit.at(getLevel(), 120, 150, 180, 210, 240);
            Kit.resist(c, res, res, 80);
            Fx.ringOn(c, 5.25, Material.CYAN_STAINED_GLASS, 80);
            Fx.orbit(c, Material.SOUL_LANTERN, 4, 1.6, 80);
            Kit.aura(c, 5.25, 80, 20, null, in -> {
                for (var e : in) { Fx.link(e, c, Material.CYAN_STAINED_GLASS, 0.12, 9); Kit.magic(c, e, tick); }
            });
            Kit.sound(c, Sound.PARTICLE_SOUL_ESCAPE, 2f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 4 s : %.0f dégâts magiques par seconde autour de lui, armure et résistance magique +%.0f, et soin égal à 25%% des dégâts qu'il inflige dans la zone.",
                    tick(s), Kit.at(getLevel(), 5, 10, 15, 20, 25));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_hecarim", "Charge dévastatrice", Material.IRON_HORSE_ARMOR, AbilitySlot.E,
                    new double[]{20, 19, 18, 17, 16}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 60;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 45, 60, 75, 90) + 0.50 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endCharge();
            long start = chargeStart = System.currentTimeMillis();
            spear.addAll(Fx.itemOn(c, Material.IRON_SPEAR, 2.8, 0.9, 80));
            Kit.repeat(0, 5, 16, i -> { if (chargeStart == start) Fx.trail(c, Material.CYAN_STAINED_GLASS, 5); });
            EmpoweredAttack.arm(c, 4000, (a, e, normal) -> {
                double r = chargeStart > 0 ? chargeRatio() : 1;
                endCharge();
                Kit.phys(a, e, dmg(s) * (1 + r));
                Fx.explode(e.getLocation(), 1 + r, Material.CYAN_STAINED_GLASS, Material.PRISMARINE_BRICKS);
                Fx.thrust(a.getLocation().add(0, 1, 0), Kit.toward(a.getLocation(), e.getLocation()), 3, 0.35, Material.SEA_LANTERN);
                var dir = Kit.toward(a.getLocation(), e.getLocation());
                double dist = 1.5 + 2 * r;
                Kit.dash(a, e.getLocation().subtract(dir.clone().multiply(1.4)), 14, null);
                if (Kit.alive(e)) Kit.push(e, dir, dist, 15, blocked -> { if (Kit.alive(e)) Kit.stun(e, 5); });
                Kit.sound(a, Sound.ENTITY_RAVAGER_ATTACK, 1f, 0.9f);
                return false;
            });
            Kit.sound(c, Sound.ENTITY_HORSE_GALLOP, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Accélère de 25%% à 65%% en 4 s. La prochaine attaque inflige %.0f à %.0f dégâts physiques bonus et repousse la cible, selon la durée de la charge.", dmg(s), 2 * dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_hecarim", "Légion des ombres", Material.WITHER_SKELETON_SKULL, AbilitySlot.R,
                    new double[]{140, 120, 100}, 10, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(10, 4.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getLocation(), aim = Kit.ground(c, 10);
            double dist = Math.clamp(Kit.flatDistance(from, aim), 3, 10);
            Location dest = Kit.flatDistance(from, aim) >= 3 ? aim : from.clone().add(Kit.facing(c).multiply(dist));
            Kit.sound(c, Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.4f);
            int time = (int) Math.ceil(dist / 11 * 20), started = Bukkit.getCurrentTick();
            Kit.ccImmune(c, time); // inarrêtable pendant la charge
            riders(c, from, Kit.toward(from, dest), dmg);
            Kit.dashThrough(c, Kit.toward(from, dest), dist, 11, 2.4, e -> false,
                    () -> Kit.later(time - (Bukkit.getCurrentTick() - started), () -> arrive(c, dest, dist)));
        }
        private void arrive(Player c, Location dest, double dist) {
            if (!Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(dest.getWorld())) return;
            if (Kit.flatDistance(c.getLocation(), dest) > 1 && Kit.free(dest)) Kit.blinkTo(c, dest); // la charge traverse les murs
            Location at = c.getLocation();
            Fx.explode(at, 3.15, Material.CYAN_STAINED_GLASS, Material.SOUL_SAND);
            Kit.sound(c, Sound.ENTITY_WITHER_SHOOT, 1f, 0.5f);
            int fear = (int) Math.round(15 + 15 * (dist - 3) / 7);
            for (var e : Kit.enemies(c, at, 3.15)) {
                Kit.slow(e, 0.99 * Math.min(1, Kit.flatDistance(at, e.getLocation()) / 3.15), fear);
                Kit.fear(e, at, fear);
                Fx.icon(e, Material.WITHER_SKELETON_SKULL, fear);
            }
        }
        /** Cinq cavaliers en pointe de flèche : ils parcourent 15,1 blocs et blessent ceux qu'ils rattrapent. */
        private void riders(Player c, Location from, Vector dir, double dmg) {
            Material ghost = Material.CYAN_STAINED_GLASS, bone = Material.PRISMARINE_BRICKS;
            List<Fx.Part> spec = List.of(
                    new Fx.Part(ghost, 0, 0.95, 0, 0.6, 0.65, 1.5), new Fx.Part(ghost, 0, 1.5, 0.85, 0.35, 0.9, 0.4, 0.4),
                    new Fx.Part(bone, 0, 1.9, 1.2, 0.35, 0.35, 0.7, 0.3), new Fx.Part(ghost, 0, 0.35, 0.55, 0.5, 0.7, 0.18, -0.4),
                    new Fx.Part(ghost, 0, 0.35, -0.55, 0.5, 0.7, 0.18, 0.4), new Fx.Part(bone, 0, 1.75, -0.1, 0.55, 0.9, 0.35),
                    new Fx.Part(Material.SEA_LANTERN, 0, 2.4, -0.1, 0.35, 0.35, 0.35), new Fx.Part(Material.IRON_BLOCK, 0.45, 1.7, 0.8, 0.1, 0.1, 2.6));
            float yaw = from.clone().setDirection(dir).getYaw();
            Vector side = dir.clone().rotateAroundY(Math.PI / 2);
            double[] lateral = {0, 1.05, -1.05, 2.1, -2.1};
            List<Fx.Model> riders = new ArrayList<>();
            for (double x : lateral) riders.add(Fx.model(spot(from, dir, side, 0, x), yaw, 0.9, 32, spec));
            Set<UUID> hit = new HashSet<>();
            BukkitTask[] run = new BukkitTask[1];
            run[0] = Kit.repeat(0, 1, 28, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) { riders.forEach(Fx.Model::remove); run[0].cancel(); return; }
                double front = Math.min(15.1, 0.55 * (i + 1));
                for (int k = 0; k < riders.size(); k++) riders.get(k).move(spot(from, dir, side, front, lateral[k]));
                for (var e : Kit.inLine(c, from, dir, front, 2.4)) {
                    double off = Math.abs(e.getLocation().toVector().subtract(from.toVector()).setY(0).dot(side));
                    double along = e.getLocation().toVector().subtract(from.toVector()).setY(0).dot(dir);
                    if (along > front - 1.2 * off + 0.8 || !hit.add(e.getUniqueId())) continue; // les ailes arrivent après la pointe
                    Kit.magic(c, e, dmg);
                    Kit.reveal(c, e, 50);
                    Kit.impact(e, Material.CYAN_STAINED_GLASS);
                }
                if (i == 27) riders.forEach(Fx.Model::remove);
            });
        }
        private Location spot(Location from, Vector dir, Vector side, double front, double x) {
            return from.clone().add(dir.clone().multiply(front - 1.2 * Math.abs(x))).add(side.clone().multiply(x));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge avec des cavaliers spectraux : %.0f dégâts magiques aux ennemis que les cavaliers traversent (15 blocs). À l'arrivée, les ennemis proches sont effrayés de 0,75 à 1,5 s.", dmg(s));
        }
    }
}
