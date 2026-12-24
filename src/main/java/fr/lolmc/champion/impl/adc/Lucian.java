package fr.lolmc.champion.impl.adc;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import fr.lolmc.LolPlugin;
import fr.lolmc.util.DamageUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Lucian, valeurs du wiki LoL. */
public final class Lucian extends BaseChampion {

    private long doubleUntil = 0;      // Pistolero : prochaine attaque double
    private boolean secondShot = false;
    private int vigilance = 0;         // tirs renforcés en réserve (4 au plus)
    private long vigilanceUntil = 0;
    private double lastShield = 0;
    private final Set<UUID> controlled = new HashSet<>();
    private final Map<UUID, Long> blazed = new HashMap<>(); // cible → fin de la marque de Flamboiement
    private long nextRush = 0;
    private final List<Display> ready = new ArrayList<>();             // attaque double prête
    private final Map<UUID, List<Display>> blazeIcons = new HashMap<>(); // marque visible

    public Lucian() {
        super("lucian", "Lucian", ChampionRole.ADC,
                new ChampionStats(641, 60, 0, 28, 33, 0.638, 0, 335, 5, 3.75));
        getStats().setGrowthStats(100, 2.9, 4.2, 1.1, 0.025, 0.65);
        setLolAttackRange(500);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.75, ResourceSystem.ResourceType.MANA, 320, 43, 7, 0.8);
    }

    // ── Passif : Pistolero et Vigilance ──

    @Override public void onAbilityCast(Player c, int slot) {
        doubleUntil = System.currentTimeMillis() + 3500;
        Fx.clear(ready);
        ready.addAll(Fx.itemOn(c, Material.SPECTRAL_ARROW, 2.7, 0.6, 70));
    }

    private void addVigilance() {
        vigilance = Math.min(4, (System.currentTimeMillis() < vigilanceUntil ? vigilance : 0) + 2);
        vigilanceUntil = System.currentTimeMillis() + 6000;
    }
    @Override public void onTick(Player c) {
        for (Player p : Kit.enemyChampions(c, c.getLocation(), 10)) {
            if (!Kit.immobilized(p)) controlled.remove(p.getUniqueId());
            else if (controlled.add(p.getUniqueId())) addVigilance();
        }
        // Nouveau bouclier alors qu'un allié est proche
        double shield = getStats().getShield();
        if (shield > lastShield + 1 && !Kit.allies(c, c.getLocation(), 12, false).isEmpty()) addVigilance();
        lastShield = shield;
    }
    /** Un tir du passif a touché : la Poursuite inlassable revient plus vite. */
    private void refundDash(Player c, LivingEntity t) {
        if (getAbility(3) != null) getAbility(3).reduceCooldown(c, Kit.isChampion(t) ? 2 : 1);
    }
    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) {
        long now = System.currentTimeMillis();
        if (now < nextRush || blazed.getOrDefault(t.getUniqueId(), 0L) < now) return;
        nextRush = now + 1000;
        Kit.speed(c, Kit.at(Kit.rank(c, 2), 60, 65, 70, 75, 80) / getStats().getFinalMovementSpeed(), 20);
    }
    private boolean culling() { return getAbility(4) instanceof R r && r.channel != null; }

    class AA extends BasicAttackAbility {
        AA() { super("lucian", Material.CROSSBOW, 6.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (vigilance > 0 && now < vigilanceUntil) {
                vigilance--;
                Kit.magic(c, t, 5 + 0.15 * s.getFinalAD());
            }
            if (secondShot || now >= doubleUntil) return;
            doubleUntil = 0;
            Fx.clear(ready);
            refundDash(c, t);
            double pct = Kit.isMinion(t) ? 1 : Kit.byStep(c, new int[]{7, 13}, 0.50, 0.55, 0.60);
            Kit.later(5, () -> {
                if (!Kit.alive(c) || !Kit.alive(t) || !Kit.isEnemy(c, t)) return;
                Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 0.7f, 1.6f);
                Kit.homing(c, t, 28, Material.SPECTRAL_ARROW, () -> {
                    if (!Kit.hasChampion(c) || !Kit.alive(t) || !Kit.isEnemy(c, t)) return;
                    double crit = Math.random() < s.getFinalCritChance() ? s.getFinalCritDamage() : 1;
                    refundDash(c, t);
                    DamageUtil.damageEntity(c, t, pct * s.getFinalAD() * crit, false, DamageUtil.Type.PHYSICAL);
                    secondShot = true; // ce tir ne relance pas le passif
                    try { Kit.onHitEffects(c, t); } finally { secondShot = false; }
                });
            });
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_lucian", "Lumière perforante", Material.END_ROD, AbilitySlot.Q,
                    new double[]{9, 8, 7, 6, 5}, 5, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{48, 56, 64, 72, 80};
            previewLine(10, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 90, 130, 170, 210, 250) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = culling() ? null : Kit.aimed(c, 5.65);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            int cast = (int) Math.round(Kit.byLevel(c, 8, 5));
            Vector[] dir = {Kit.toward(c.getLocation(), e.getLocation())};
            Kit.slow(c, 0.95, cast);
            Fx.beam(c.getLocation().add(0, 1.1, 0), dir[0], 10, 0.25, Material.WHITE_STAINED_GLASS, null, cast); // visée
            Kit.later(cast, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                if (Kit.alive(e) && e.getWorld().equals(c.getWorld())) dir[0] = Kit.toward(c.getLocation(), e.getLocation());
                Fx.beam(c.getLocation().add(0, 1.1, 0).add(dir[0].clone().multiply(0.6)), dir[0], 9.4, 1.2, Material.SEA_LANTERN, Material.WHITE_STAINED_GLASS, 10);
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 1.5f);
                for (LivingEntity x : Kit.inLine(c, c.getLocation(), dir[0], 10, 0.6)) Kit.phys(c, x, dmg);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vise un ennemi et tire un rayon de 10 blocs à travers lui : %.0f dégâts physiques à tous les ennemis sur la ligne.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_lucian", "Flamboiement", Material.BLAZE_POWDER, AbilitySlot.W,
                    new double[]{14, 13, 12, 11, 10}, 9, 0, DamageType.MAGICAL);
            resourceCost = 60;
            previewLine(9, 1.1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 110, 145, 180, 215) + 0.90 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (culling()) { cancelCast(); return; }
            double dmg = dmg(s);
            Vector f = Kit.facing(c), side = new Vector(-f.getZ(), 0, f.getX());
            Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 1f, 1.5f);
            Kit.shot(c, 9, 0.55, 16, false, Material.NETHER_STAR, null, (hit, at) -> {
                if (!Kit.hasChampion(c)) return;
                // Explosion en étoile : deux branches perpendiculaires
                Set<LivingEntity> all = new HashSet<>(hit);
                Location low = at.clone().subtract(0, 1, 0);
                for (Vector d : new Vector[]{f, side}) {
                    Location from = low.clone().subtract(d.clone().multiply(1.75));
                    all.addAll(Kit.inLine(c, from, d, 3.5, 0.4));
                    Fx.beam(from.clone().add(0, 1, 0), d, 3.5, 0.8, Material.SEA_LANTERN, Material.LIGHT_BLUE_STAINED_GLASS, 12);
                }
                Fx.sphere(at, 0.8, Material.WHITE_STAINED_GLASS, 9);
                Kit.reveal(c, at, 3, 20);
                for (LivingEntity e : all) {
                    Kit.magic(c, e, dmg);
                    List<Display> old = blazeIcons.remove(e.getUniqueId());
                    if (old != null) Fx.clear(old);
                    if (Kit.alive(e)) blazeIcons.put(e.getUniqueId(), Fx.itemOn(e, Material.NETHER_STAR, 2.7, 0.6, 120));
                    blazed.put(e.getUniqueId(), System.currentTimeMillis() + 6000);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tir qui explose en étoile : %.0f dégâts magiques et marque (6 s). Blesser une cible marquée donne %.0f de vitesse pendant 1 s.",
                    dmg(s), Kit.at(getLevel(), 60, 65, 70, 75, 80));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_lucian", "Poursuite inlassable", Material.FEATHER, AbilitySlot.E,
                    new double[]{16, 15.5, 15, 14.5, 14}, 4.25, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{32, 24, 16, 8, 0};
            previewLine(4.25, 1);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, 8);
            Kit.dashForward(c, 4.25, 13.5, null);
            var aa = LolPlugin.getInstance().getAutoAttackManager();
            if (aa != null) aa.resetAttackTimer(c);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.8f, 1.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Ruée rapide qui réinitialise l'attaque de base. Chaque tir du passif qui touche réduit la recharge de 1 s (2 s sur un champion).";
        }
    }

    class R extends BaseAbility {
        private BukkitTask channel;
        private Fx.Model lane; // couloir de tir au sol
        private long since = 0;
        R() {
            super("r_lucian", "Déluge de balles", Material.FIREWORK_ROCKET, AbilitySlot.R,
                    new double[]{110, 100, 90}, 12, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(12, 1.1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 15, 30, 45) + 0.25 * s.getFinalAD() + 0.15 * s.getFinalAP(); }
        private int shots(ChampionStats s) { return 22 + (int) Math.round(8 * Math.min(1, s.getFinalCritChance())); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (channel != null) {
                if (System.currentTimeMillis() - since < 750) { cancelCast(); return; }
                end(c, s);
                return;
            }
            deferCooldown(); overrideCost(0);
            since = System.currentTimeMillis();
            Vector dir = c.getEyeLocation().getDirection(); // direction fixée au lancer
            int n = shots(s);
            int[] fired = {0};
            float yaw = c.getLocation().setDirection(Kit.flat(dir)).getYaw();
            Material y = Material.YELLOW_STAINED_GLASS;
            Fx.Model path = lane = Fx.model(c.getLocation(), yaw, 1, 62, List.of(new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 0.04, 6, 1.9, 0.02, 12),
                    new Fx.Part(y, 0.95, 0.07, 6, 0.08, 0.08, 12), new Fx.Part(y, -0.95, 0.07, 6, 0.08, 0.08, 12)));
            channel = Kit.channel(c, 60, 1, false, i -> {
                path.move(c.getLocation());
                if (i % 5 == 0) {
                    Kit.disarm(c, 6);
                    Kit.msg(c, "🔫 Déluge de balles", NamedTextColor.GOLD);
                }
                while (fired[0] < (i + 1) * n / 60) {
                    double off = fired[0]++ % 2 == 0 ? 0.35 : -0.35; // un pistolet après l'autre
                    Location from = c.getEyeLocation().add(Kit.flat(dir).setY(0).crossProduct(new Vector(0, 1, 0)).multiply(off));
                    double d = dmg(s);
                    Fx.thrust(from.clone().subtract(0, 0.35, 0).add(dir.clone().multiply(0.6)), dir, 1.4, 0.3, fired[0] % 2 == 0 ? Material.YELLOW_STAINED_GLASS : Material.WHITE_STAINED_GLASS); // flamme du canon
                    Kit.shotFrom(c, from, dir, 12, 0.6, 28, false, Material.SPECTRAL_ARROW, null,
                            e -> Kit.phys(c, e, Kit.isMinion(e) ? d * 2 : d), null);
                    if (fired[0] % 2 == 0) Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 0.5f, 1.6f);
                }
            }, done -> end(c, s));
        }
        private void end(Player c, ChampionStats s) {
            if (channel == null) return;
            channel.cancel(); channel = null;
            if (lane != null) { lane.remove(); lane = null; }
            clearCostOverride();
            triggerCooldown(c, s);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tire %d balles en 3 s dans une direction fixe, en restant mobile : %.0f dégâts physiques par balle (doublés sur les sbires). Relance : arrêter.", shots(s), dmg(s));
        }
    }
}
