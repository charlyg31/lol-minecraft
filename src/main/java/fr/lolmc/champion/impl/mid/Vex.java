package fr.lolmc.champion.impl.mid;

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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Vex, valeurs du wiki LoL. */
public final class Vex extends BaseChampion {

    private static final int[] STEPS = {6, 11, 16};

    // Malheur : le prochain sort de base effraie. Désespoir : marque des ennemis qui se ruent près d'elle.
    private long doomReadyAt = 0;
    private boolean announced = false;
    private final Map<UUID, Long> gloom = new HashMap<>();
    private final Map<UUID, List<Display>> gloomFx = new HashMap<>(); // éclat d'ombre au-dessus des marqués
    private final Map<UUID, Location> lastPos = new HashMap<>();
    private final Map<UUID, Long> dashedAt = new HashMap<>();          // dernière ruée repérée

    public Vex() {
        super("vex", "Vex", ChampionRole.MID,
                new ChampionStats(590, 54, 0, 23, 28, 0.669, 0, 335, 6.5, 6.5));
        getStats().setGrowthStats(104, 2.75, 4.45, 1.3, 0.01, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 490, 32, 6, 0.8);
    }

    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Fait avancer un modèle comme un projectile droit ({@code speed} blocs/s) jusqu'à ce que {@code over[0]} soit vrai. */
    private static void fly(Fx.Model m, Location from, Vector dir, double range, double speed, boolean[] over) {
        Vector step = dir.clone().normalize().multiply(speed / 20);
        int n = (int) Math.ceil(range / speed * 20) + 1;
        Kit.repeat(0, 1, n, i -> {
            if (over[0] || i == n - 1) { m.remove(); return; }
            m.move(from.clone().add(step.clone().multiply(i + 1)));
        });
    }
    /** Ombre de Vex : corps noir, ailes de brume, yeux violets. */
    private static Fx.Model shade(Location at, double yaw, double scale, int ticks) {
        Material k = Material.BLACK_CONCRETE, g = Material.BLACK_STAINED_GLASS, v = Material.MAGENTA_CONCRETE;
        return Fx.model(at, yaw, scale, ticks, List.of(new Fx.Part(k, 0, 0, 0, 0.9, 0.9, 1.2), new Fx.Part(g, 0, 0, -1, 0.6, 0.6, 1.2),
                new Fx.Part(g, 0.95, 0.2, -0.2, 1.1, 0.12, 1.0), new Fx.Part(g, -0.95, 0.2, -0.2, 1.1, 0.12, 1.0),
                new Fx.Part(k, 0.32, 0.65, 0.1, 0.16, 0.6, 0.16), new Fx.Part(k, -0.32, 0.65, 0.1, 0.16, 0.6, 0.16),
                new Fx.Part(v, 0.24, 0.12, 0.62, 0.2, 0.14, 0.05), new Fx.Part(v, -0.24, 0.12, 0.62, 0.2, 0.14, 0.05)));
    }

    // ── Passif ──

    private double doomCooldown(Player c) { return Kit.byStep(c, STEPS, 25, 22, 19, 16); }
    /** Consomme Malheur : durée de peur en ticks, 0 s'il n'est pas prêt. */
    private int takeDoom(Player c) {
        long now = System.currentTimeMillis();
        if (now < doomReadyAt) return 0;
        doomReadyAt = now + (long) (doomCooldown(c) * 1000);
        announced = false;
        return (int) Kit.byStep(c, STEPS, 15, 20, 25, 30);
    }
    private void refundDoom(Player c, double pct) { doomReadyAt -= (long) (doomCooldown(c) * 1000 * pct); }
    private void fear(LivingEntity e, Location from, int ticks) {
        if (ticks <= 0 || !Kit.alive(e)) return;
        Kit.fear(e, from, ticks);
        Fx.ringOn(e, 0.8, Material.PURPLE_STAINED_GLASS, ticks); // effrayé
    }
    private void mark(LivingEntity e) {
        gloom.put(e.getUniqueId(), System.currentTimeMillis() + 6000);
        unmark(e.getUniqueId());
        gloomFx.put(e.getUniqueId(), Fx.itemOn(e, Material.ECHO_SHARD, 2.6, 0.7, 120));
    }
    private void unmark(UUID id) { var l = gloomFx.remove(id); if (l != null) Fx.clear(l); }
    /** Attaque ou sort de base : fait éclater la marque de Désespoir. */
    private void detonate(Player c, LivingEntity e) {
        Long until = gloom.remove(e.getUniqueId());
        unmark(e.getUniqueId());
        if (until == null || until < System.currentTimeMillis() || !Kit.alive(e)) return;
        double dmg = Kit.byLevel(c, 40, 150) + 0.25 * getStats().getFinalAP();
        boolean champ = Kit.isChampion(e);
        Kit.magic(c, e, champ ? dmg : dmg * Kit.byLevel(c, 0.40, 0.60));
        refundDoom(c, champ ? 0.25 : 0.10);
        Fx.explode(e.getLocation(), 1.1, Material.PURPLE_STAINED_GLASS, Material.BLACK_CONCRETE);
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        if (now >= doomReadyAt && !announced) { announced = true; if (!fr.lolmc.champion.kit.Stealth.is(c)) Fx.rise(c, Material.BLACK_STAINED_GLASS, 8); Kit.msg(c, "🖤 Malheur est prêt : ton prochain sort effraie", NamedTextColor.DARK_PURPLE); }
        // Ruée ou téléportation courte : bien plus loin qu'une course en un quart de seconde
        for (Player p : Kit.allEnemies(c)) {
            Location at = p.getLocation(), old = lastPos.put(p.getUniqueId(), at.clone());
            if (old == null || !old.getWorld().equals(at.getWorld()) || !Kit.alive(p) || Kit.immobilized(p)) continue;
            double d = Kit.flatDistance(old, at);
            if (d >= 2.6 && d <= 14 && Kit.flatDistance(c.getLocation(), at) <= 16) { dashedAt.put(p.getUniqueId(), now); mark(p); }
        }
        gloom.values().removeIf(t -> t < now);
    }
    @Override public void onDeath(Player c, Player killer) { doomReadyAt = 0; }
    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        if (getAbility(4) instanceof R r) r.takedown(c, victim);
    }

    class AA extends BasicAttackAbility {
        AA() { super("vex", Material.COAL, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { detonate(c, t); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_vex", "Mistral perdant", Material.WIND_CHARGE, AbilitySlot.Q,
                    new double[]{8, 7, 6, 5, 4}, 12, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{45, 50, 55, 60, 65};
            previewLine(12, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 115, 160, 205, 250) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int doom = takeDoom(c);
            Location from = c.getEyeLocation(), src = c.getLocation().clone();
            Vector dir = from.getDirection();
            Set<UUID> hit = new HashSet<>();
            Consumer<LivingEntity> onHit = e -> {
                if (!hit.add(e.getUniqueId())) return;
                Kit.magic(c, e, dmg);
                detonate(c, e);
                fear(e, src, doom);
            };
            Kit.sound(c, Sound.ENTITY_BREEZE_SHOOT, 1f, 0.7f);
            // Large et lente sur 5 blocs, puis étroite et rapide
            boolean[] slow = {false}, fast = {false};
            fly(mist(from, dir, 1), from, dir, 5, 6, slow);
            Kit.shotFrom(c, from, dir, 5, 1.8, 6, true, null, null, onHit, (h, end) -> {
                slow[0] = true;
                if (end.distance(from) <= 4.9 || !c.isOnline()) return;
                fly(mist(end, dir, 0.45), end, dir, 7, 32, fast);
                Kit.shotFrom(c, end, dir, 7, 0.8, 32, true, null, null, onHit, (h2, e2) -> fast[0] = true);
            });
        }
        /** Vague de brume : 3,6 blocs de large à l'échelle 1. */
        private static Fx.Model mist(Location at, Vector dir, double scale) {
            Material g = Material.BLACK_STAINED_GLASS, v = Material.PURPLE_STAINED_GLASS;
            return Fx.model(at, yaw(Kit.flat(dir)), scale, 24, List.of(new Fx.Part(v, 0, 0, 0.2, 1.2, 1.0, 0.5), new Fx.Part(g, 0, 0, 0, 1.8, 1.6, 0.4),
                    new Fx.Part(g, 1.3, 0, -0.35, 1.0, 1.2, 0.4), new Fx.Part(g, -1.3, 0, -0.35, 1.0, 1.2, 0.4),
                    new Fx.Part(v, 0.9, 0.2, -0.9, 0.5, 0.5, 1.0), new Fx.Part(v, -0.9, -0.2, -0.9, 0.5, 0.5, 1.0), new Fx.Part(g, 0, 0, -1.1, 0.7, 0.7, 1.4)));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vague de brume, large et lente puis fine et rapide : %.0f dégâts magiques. Fait éclater Désespoir.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_vex", "Lâchez-moi !", Material.SCULK_SHRIEKER, AbilitySlot.W,
                    new double[]{16, 15, 14, 13, 12}, 0, 4.75, DamageType.MAGICAL);
            resourceCost = 75;
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.75 * s.getFinalAP(); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.30 * s.getFinalAP(); }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int doom = takeDoom(c);
            Kit.shield(c, c, shield(s), 50);
            Fx.shield(c, Material.PURPLE_STAINED_GLASS, 50);
            Fx.sphere(c.getLocation().add(0, 1, 0), 1.6, Material.BLACK_STAINED_GLASS, 9);
            Fx.wave(c.getLocation(), 4.75, Material.BLACK_STAINED_GLASS, 9);
            Fx.wave(c.getLocation(), 2.6, Material.PURPLE_STAINED_GLASS, 7);
            Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.6f, 1.6f);
            long now = System.currentTimeMillis();
            for (var e : Kit.enemies(c, c.getLocation(), 5.5)) {
                // 4,75 blocs, ou 5,5 contre un ennemi en pleine ruée
                if (now - dashedAt.getOrDefault(e.getUniqueId(), 0L) > 400 && !Kit.enemies(c, c.getLocation(), 4.75).contains(e)) continue;
                Kit.magic(c, e, dmg);
                detonate(c, e);
                fear(e, c.getLocation(), doom);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f PV (2,5 s) et onde de choc : %.0f dégâts magiques autour de Vex. Fait éclater Désespoir.", shield(s), dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_vex", "Ténèbres imminentes", Material.INK_SAC, AbilitySlot.E,
                    new double[]{12, 12, 12, 12, 12}, 8, 3, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 80, 90, 100, 110};
            previewCircle(8, 3);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 50, 70, 90, 110, 130) + Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60) * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            int doom = takeDoom(c);
            Location at = Kit.ground(c, 8);
            double dist = Math.min(8, Kit.flatDistance(c.getLocation(), at));
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 0.6f);
            // L'ombre grandit avec la distance parcourue : 2 à 3 blocs de rayon
            int flight = Math.max(1, (int) Math.round(dist / 13 * 20));
            Location from = c.getEyeLocation();
            Fx.Model bird = shade(from, yaw(Kit.toward(from, at)), 0.7, flight + 8);
            Vector path = at.toVector().subtract(from.toVector());
            Kit.repeat(1, 1, flight, i -> {
                double k = (i + 1.0) / flight; // vol en cloche, puis piqué sur la zone
                bird.move(from.clone().add(path.clone().multiply(k)).add(0, 1.6 * Math.sin(Math.PI * k), 0));
                bird.pose(yaw(Kit.flat(path)), -30 + 90 * k, 0.7 + 0.5 * k, 2);
            });
            Kit.later(flight + 1, bird::remove);
            Kit.blast(c, at, 2 + dist / 8, flight, Material.PURPLE_STAINED_GLASS, hits -> {
                Fx.spikes(at, 1.6 + dist / 10, 9, Material.BLACK_CONCRETE, 6);
                for (var e : hits) {
                    boolean champ = Kit.isChampion(e);
                    Kit.magic(c, e, dmg);
                    if (!Kit.alive(e) || Kit.hp(e) <= 0) { refundDoom(c, champ ? 0.25 : 0.10); continue; }
                    Kit.slow(e, slow, 40);
                    mark(e);
                    fear(e, at, doom);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ombre s'abat sur la zone : %.0f dégâts magiques, ralentit de %.0f%% (2 s) et marque de Désespoir.", dmg(s), Kit.at(getLevel(), 30, 35, 40, 45, 50));
        }
    }

    class R extends BaseAbility {
        private Player marked;                 // champion touché, relance possible
        private boolean flying = false, free = false;
        private long readyAt = 0, takedownUntil = 0;
        private UUID prey;                     // cible dont l'élimination rend le sort
        private BukkitTask window;
        private long freeAt = 0;               // relance gratuite 0,5 s après l'élimination
        private final List<Display> aim = new ArrayList<>();
        R() {
            super("r_vex", "Déferlement d'Ombre", Material.ECHO_SHARD, AbilitySlot.R,
                    new double[]{140, 120, 100}, 30, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(20, 2.6);
        }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 75, 125, 175) + 0.20 * s.getFinalAP(); }
        private double second(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.50 * s.getFinalAP(); }

        /** Fin du sort : la recharge compte depuis {@link #readyAt} (premier lancer). */
        private void finish(Player c, ChampionStats s) {
            marked = null; flying = false;
            Fx.clear(aim);
            if (window != null) { window.cancel(); window = null; }
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, getRemainingCooldown(c) - Math.max(0, readyAt - System.currentTimeMillis()) / 1000.0);
        }
        void takedown(Player c, Player victim) {
            long now = System.currentTimeMillis();
            if (!victim.getUniqueId().equals(prey) || now > takedownUntil) return;
            prey = null;
            if (marked != null) finish(c, getStats());
            free = true; freeAt = now + 500;
            resetCooldown(c); overrideCost(0);
            Kit.msg(c, "🌑 Déferlement d'Ombre à nouveau disponible !", NamedTextColor.GOLD);
            window = Kit.later(240, () -> { window = null; if (free) { free = false; finish(c, getStats()); } });
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (flying || free && System.currentTimeMillis() < freeAt) { cancelCast(); return; }
            if (marked != null) { surge(c, s); return; }
            if (free) { free = false; if (window != null) { window.cancel(); window = null; } }
            else readyAt = System.currentTimeMillis() + (long) (getCurrentCooldown(s) * 1000);
            double dmg = first(s);
            flying = true;
            deferCooldown(); overrideCost(0);
            Location from = c.getEyeLocation();
            Vector dir = from.getDirection();
            double range = Kit.at(getLevel(), 20, 25, 30);
            boolean[] over = {false};
            Kit.sound(c, Sound.ENTITY_WARDEN_ROAR, 1f, 1.5f);
            fly(shade(from, yaw(Kit.flat(dir)), 1.2, (int) (range / 16 * 20) + 6), from, dir, range, 16, over);
            Kit.shotFrom(c, from, dir, range, 1.3, 16, false, null, Kit::isChampion, e -> {
                prey = e.getUniqueId(); takedownUntil = System.currentTimeMillis() + 8000;
                marked = (Player) e;
                Kit.magic(c, e, dmg);
                if (!Kit.alive(e)) { marked = null; return; }
                Kit.reveal(c, e, 80);
                Fx.clear(aim); // marque visible tant que Vex peut le rejoindre (4 s)
                aim.addAll(Fx.ringOn(e, 1.3, Material.PURPLE_STAINED_GLASS, 80));
                aim.addAll(Fx.itemOn(e, Material.ENDER_EYE, 3.2, 0.9, 80));
            }, (hits, end) -> {
                over[0] = true;
                Fx.explode(end.clone().subtract(0, 1, 0), 1.5, Material.BLACK_STAINED_GLASS, Material.PURPLE_STAINED_GLASS);
                if (!flying) return; // déjà terminé par une élimination
                flying = false;
                if (marked == null) { finish(c, s); return; }
                window = Kit.later(80, () -> { window = null; if (marked != null) finish(c, s); });
            });
        }
        private void surge(Player c, ChampionStats s) {
            Player target = marked;
            if (!Kit.alive(target) || !Kit.isEnemy(c, target) || !c.getWorld().equals(target.getWorld()) || Kit.immobilized(c)) { cancelCast(); return; }
            double dmg = second(s);
            deferCooldown();
            finish(c, s);
            takedownUntil = System.currentTimeMillis() + 8000;
            Runnable strike = () -> {
                if (!Kit.alive(target)) return;
                Kit.magic(c, target, dmg);
                Fx.explode(target.getLocation(), 1.8, Material.PURPLE_STAINED_GLASS, Material.BLACK_CONCRETE);
                Fx.spikes(target.getLocation(), 1.4, 8, Material.BLACK_CONCRETE, 6);
                Kit.sound(c, Sound.ENTITY_WITHER_BREAK_BLOCK, 0.8f, 1.2f);
            };
            Vector to = Kit.toward(c.getLocation(), target.getLocation());
            // L'ombre traverse les murs : téléportation si un mur barre la route
            if (Kit.wallAhead(c.getLocation(), to, Kit.flatDistance(c.getLocation(), target.getLocation()))) {
                if (Kit.blinkTo(c, target.getLocation())) strike.run();
            } else {
                // Vex chevauche son ombre
                int ticks = (int) Math.ceil(Kit.flatDistance(c.getLocation(), target.getLocation()) / 22 * 20);
                Fx.Model mount = shade(c.getLocation(), yaw(to), 1.3, 45);
                mount.ride(c, 1.3, ticks + 5);
                Fx.trail(c, Material.BLACK_STAINED_GLASS, ticks);
                Kit.dashTo(c, target, 22, () -> { mount.remove(); strike.run(); });
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ombre lancée très loin : %.0f dégâts magiques au premier champion, marqué 4 s. Relance : Vex le rejoint, %.0f dégâts. S'il meurt dans les 8 s, le sort peut être relancé gratuitement.", first(s), second(s));
        }
    }
}
