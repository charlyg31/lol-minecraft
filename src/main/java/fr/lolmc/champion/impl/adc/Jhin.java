package fr.lolmc.champion.impl.adc;

import fr.lolmc.LolPlugin;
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
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Jhin, valeurs du wiki LoL. */
public final class Jhin extends BaseChampion {

    private static final double[] AD_BY_LEVEL = {0.04, 0.05, 0.06, 0.07, 0.08, 0.09, 0.10, 0.11, 0.12, 0.14, 0.16, 0.20, 0.24, 0.28, 0.32, 0.36, 0.40, 0.44};

    // Passif Murmure : 4 balles, la dernière est toujours critique, puis 2,5 s de rechargement
    private int bullets = 4;
    private long lastShotAt = 0;
    private boolean critShot = false;
    private double removedAS = 0, adMult = 1;
    private final Map<UUID, Long> marked = new HashMap<>(); // champions blessés depuis 4 s (enracinés par le W)
    private final Map<UUID, Long> bloomed = new HashMap<>(); // touchés par un piège depuis 1 s
    private final Deque<Kit.Trap> traps = new ArrayDeque<>();

    public Jhin() {
        super("jhin", "Jhin", ChampionRole.ADC,
                new ChampionStats(655, 61, 0, 24, 33, 0.625, 0, 330, 5.5, 3.75));
        getStats().setGrowthStats(107, 4.4, 4.7, 1.1, 0.03, 0.55);
        getStats().setCritDamageScale(0.75);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.75, ResourceSystem.ResourceType.MANA, 300, 50, 6, 0.8);
    }

    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }

    // ── Passif : cadence fixe, la vitesse d'attaque et les critiques deviennent de l'AD ──

    @Override public void onTick(Player c) {
        ChampionStats s = getStats();
        double extra = s.getBonusAttackSpeedRatio() - s.growthAt(0.03) + removedAS; // hors croissance de niveau
        s.addBonusAttackSpeed(removedAS - extra);
        removedAS = extra;
        double m = 1 + AD_BY_LEVEL[Math.max(1, Math.min(18, Kit.level(c))) - 1] + 0.30 * s.getFinalCritChance() + 0.25 * Math.max(0, extra);
        if (Math.abs(m - adMult) > 1e-9) { s.multiplyAD(m / adMult); adMult = m; }
        if (bullets > 0 && bullets < 4 && System.currentTimeMillis() - lastShotAt > 10_000) bullets = 4; // recharge hors combat
    }

    private void haste(Player c) { Kit.speed(c, 0.14 + 0.44 * Math.max(0, removedAS), 40); }

    @Override public double basicAttackDamage(Player c, LivingEntity t, double ad, boolean crit) {
        lastShotAt = System.currentTimeMillis();
        boolean fourth = bullets == 1;
        bullets = Math.max(0, bullets - 1);
        critShot = fourth || crit;
        double dmg = critShot ? ad * getStats().getFinalCritDamage() : ad;
        if (fourth) {
            double missing = Kit.byStep(c, new int[]{6, 11}, 0.15, 0.20, 0.25) * Kit.missingHp(t);
            dmg += Kit.isMonster(t) ? Math.min(800, missing) : missing;
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1f, 0.7f);
            Fx.explode(t.getLocation(), 1.2, Material.RED_STAINED_GLASS, Material.GOLD_BLOCK);
            Kit.disarm(c, 50);
            Kit.later(50, () -> { bullets = 4; if (Kit.alive(c)) Kit.msg(c, "🔫 Rechargé", NamedTextColor.GREEN); });
        } else {
            if (bullets == 1 && !fr.lolmc.champion.kit.Stealth.is(c)) Fx.icon(c, Material.FIREWORK_ROCKET, 25); // quatrième balle chargée
            Kit.msg(c, "🔫 " + bullets + " balle(s)" + (bullets == 1 ? " : la prochaine est critique !" : ""), NamedTextColor.LIGHT_PURPLE);
        }
        return dmg;
    }

    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) { mark(t); }
    private void mark(LivingEntity t) { if (Kit.isChampion(t)) marked.put(t.getUniqueId(), System.currentTimeMillis() + 4000); }

    // Passif du E : un champion tué laisse un piège qui éclot sur place
    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        if (kill && getLevelSystem().getAbilityRank(3) > 0 && getAbility(3) instanceof E e) e.bloom(c, victim.getLocation());
    }

    class AA extends BasicAttackAbility {
        AA() { super("jhin", Material.CROSSBOW, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!critShot) return;
            critShot = false;
            haste(c);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_jhin", "Grenade dansante", Material.FIREWORK_STAR, AbilitySlot.Q,
                    new double[]{7, 6.5, 6, 5.5, 5}, 6.15, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 44, 69, 94, 119, 144) + Kit.at(getLevel(), 0.44, 0.515, 0.59, 0.665, 0.74) * s.getFinalAD() + 0.60 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = t != null && c.getLocation().distance(t.getLocation()) <= 6.15 ? t : Kit.aimed(c, 6.15);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible à portée", NamedTextColor.GRAY); return; }
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.8f, 1.3f);
            bounce(c, c.getEyeLocation(), target, 18, dmg(s), new HashSet<>());
        }
        private void bounce(Player c, Location from, LivingEntity e, double speed, double dmg, Set<UUID> hit) {
            hit.add(e.getUniqueId());
            Kit.homingFrom(c, from, e, speed, Material.FIREWORK_STAR, () -> {
                Location at = e.getLocation();
                Kit.phys(c, e, dmg);
                Fx.explode(at, 1, hit.size() % 2 == 0 ? Material.YELLOW_STAINED_GLASS : Material.PINK_STAINED_GLASS, Material.MAGENTA_CONCRETE);
                double next = Kit.alive(e) ? dmg : dmg * 1.35; // +35 % par ennemi tué
                if (hit.size() >= 4) return;
                Kit.enemies(c, at, 4.5).stream().filter(x -> !hit.contains(x.getUniqueId()) && c.canSee(x))
                        .min(Comparator.comparingDouble(x -> x.getLocation().distanceSquared(at)))
                        .ifPresent(n -> bounce(c, at.clone().add(0, 1, 0), n, 6, next, hit));
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Grenade qui rebondit sur 4 ennemis : %.0f dégâts physiques, +35%% par ennemi tué en chemin.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_jhin", "Floraison mortelle", Material.BLAZE_ROD, AbilitySlot.W,
                    new double[]{12, 12, 12, 12, 12}, 25.2, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(25.2, 0.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 105, 140, 175, 210) + 0.50 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int root = (int) Kit.at(getLevel(), 25, 30, 35, 40, 45);
            Vector dir = c.getEyeLocation().getDirection();
            Kit.slow(c, 0.95, 15);
            Fx.beam(c.getEyeLocation().subtract(0, 0.25, 0), dir, 25.2, 0.25, Material.PINK_STAINED_GLASS, null, 15); // ligne de visée
            Fx.rise(c, Material.PINK_STAINED_GLASS, 6);
            Kit.later(15, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getEyeLocation();
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1f, 1.4f);
                // Traverse sbires et monstres (-25 %), s'arrête sur le premier champion
                // Balle instantanée : toute la ligne est parcourue dans le même tick
                Kit.shotFrom(c, from, dir, 25.2, 0.4, 2000, false, null, Kit::isChampion, e -> {
                    boolean caught = marked.getOrDefault(e.getUniqueId(), 0L) > System.currentTimeMillis();
                    Kit.phys(c, e, dmg);
                    Fx.cut(e, Material.PINK_CONCRETE, 2);
                    if (!caught) return;
                    haste(c);
                    if (!Kit.alive(e)) return;
                    Kit.root(e, root);
                    Fx.ringOn(e, 0.9, Material.PINK_CONCRETE, root); // couronne de fleurs tant qu'il est enraciné
                    Fx.itemOn(e, Material.PINK_TULIP, 2.6, 0.8, root);
                }, (hits, end) -> {
                    double len = Math.max(1, from.distance(end));
                    Fx.beam(from.clone().subtract(0, 0.25, 0), dir, len, 0.8, Material.WHITE_CONCRETE, Material.PINK_STAINED_GLASS, 9);
                    Fx.explode(end.clone().subtract(0, 1, 0), 1, Material.PINK_STAINED_GLASS, Material.PINK_CONCRETE);
                    for (var e : Kit.inLine(c, from, dir, Kit.flatDistance(from, end), 0.4))
                        if (!Kit.isChampion(e) && Math.abs(e.getLocation().getY() - c.getLocation().getY()) < 4) Kit.phys(c, e, dmg * 0.75);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tir à très longue portée : %.0f dégâts physiques au premier champion (75%% aux sbires). "
                    + "Immobilise %.2f s un champion blessé par Jhin ou pris dans un piège depuis 4 s.", dmg(s), Kit.at(getLevel(), 1.25, 1.5, 1.75, 2, 2.25));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_jhin", "Public captif", Material.WITHER_ROSE, AbilitySlot.E,
                    new double[]{24, 21.5, 19, 16.5, 14}, 7.5, 2.6, DamageType.MAGICAL);
            resourceCost = 30; maxCharges = 2; chargeLockout = 2;
            previewCircle(7.5, 2.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 20, 80, 140, 200, 260) + 1.20 * s.getFinalAD() + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 7.5);
            traps.removeIf(x -> !x.active());
            while (traps.size() >= 12) traps.poll().remove();
            Kit.Trap trap = Kit.trap(c, at, 1.6, 20, 3600, Material.PINK_CONCRETE, true, e -> { mark(e); bloom(c, at); });
            traps.add(trap);
            Kit.ring(at, 1.6, Material.PINK_STAINED_GLASS, 20); // s'arme en 1 s, puis devient invisible aux ennemis
            Kit.later(20, () -> { if (trap.active() && c.isOnline()) trap.hidden(c); });
            Kit.sound(c, Sound.BLOCK_AZALEA_PLACE, 1f, 0.8f);
        }
        /** Le lotus s'ouvre : révèle, ralentit, puis explose après 2 s. */
        private void bloom(Player c, Location at) {
            setLevel(Math.max(1, getLevelSystem().getAbilityRank(3)));
            double dmg = dmg(getStats());
            Kit.reveal(c, at, 2.6, 80);
            lotus(at);
            Kit.zone(c, at, 2.6, 40, 5, Material.PINK_STAINED_GLASS, l -> l.forEach(e -> Kit.slow(e, 0.35, 6)));
            Kit.later(40, () -> {
                if (!c.isOnline() || Kit.champ(c) != Jhin.this) return;
                long now = System.currentTimeMillis();
                for (var e : Kit.enemies(c, at, 2.6)) {
                    boolean less = Kit.isMinion(e) || bloomed.getOrDefault(e.getUniqueId(), 0L) > now;
                    bloomed.put(e.getUniqueId(), now + 1000);
                    Kit.magic(c, e, less ? dmg * 0.65 : dmg);
                }
                bloomed.values().removeIf(x -> x < now);
                Fx.explode(at, 2.6, Material.PINK_STAINED_GLASS, Material.MAGENTA_CONCRETE);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.4f);
            });
        }
        /** Lotus géant dont les huit pétales s'ouvrent pendant les 2 s qui précèdent l'explosion. */
        private static void lotus(Location at) {
            for (int k = 0; k < 8; k++) {
                double yaw = 45 * k, tall = k % 2 == 0 ? 1.9 : 1.4;
                Fx.Model petal = Fx.model(at, yaw, 0.2, 41, List.of(
                        new Fx.Part(k % 2 == 0 ? Material.PINK_CONCRETE : Material.MAGENTA_CONCRETE, 0, tall / 2, 0.15, 0.6, tall, 0.08),
                        new Fx.Part(Material.WHITE_CONCRETE, 0, tall, 0.15, 0.3, 0.3, 0.09)));
                Kit.later(1, () -> petal.pose(yaw, 5, 1, 8));
                Kit.later(12, () -> petal.pose(yaw, 72, 1.1, 27));
            }
            Fx.model(at, 0, 1, 41, List.of(new Fx.Part(Material.SHROOMLIGHT, 0, 0.35, 0, 0.45, 0.6, 0.45)));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Piège lotus (3 min, 2 charges) : révèle, ralentit de 35%%, puis explose après 2 s : %.0f dégâts magiques. "
                    + "Un champion tué par Jhin fait éclore un lotus.", dmg(s));
        }
    }

    class R extends BaseAbility {
        private BukkitTask channel;
        private Vector stage; // axe de la scène : cône de 60°
        private int shots;
        private final List<Fx.Model> scene = new ArrayList<>(); // bords de la scène et canon
        private long lastAt;
        R() {
            super("r_jhin", "Rappel de rideau", Material.SPYGLASS, AbilitySlot.R,
                    new double[]{120, 105, 90}, 35, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(35, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 64, 128, 192) + 0.25 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (channel != null) { fire(c, s); return; }
            deferCooldown();
            stage = Kit.facing(c);
            shots = 0;
            lastAt = System.currentTimeMillis(); // 1 s d'installation
            LolPlugin.getInstance().getAutoAttackManager().clearLock(c);
            Kit.later(1, () -> { if (channel != null) overrideCost(0); });
            Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 0.6f);
            for (int side = -1; side <= 1; side += 2) // rideaux rouges aux bords du cône de 60°
                scene.add(Fx.model(c.getLocation(), yaw(stage) + 30 * side, 1, 222, List.of(
                        new Fx.Part(Material.RED_STAINED_GLASS, 0, 0.3, 17.5, 0.12, 0.5, 35), new Fx.Part(Material.GOLD_BLOCK, 0, 0.6, 17.5, 0.08, 0.08, 35))));
            for (int a = -24; a <= 24; a += 12)
                scene.add(Fx.model(c.getLocation(), yaw(stage) + a, 1, 222, List.of(new Fx.Part(Material.RED_STAINED_GLASS, 0, 0.1, 35, 7.4, 0.1, 0.2))));
            Fx.Model gun = cannon(c);
            gun.ride(c, 1, 220);
            scene.add(gun);
            channel = Kit.channel(c, 220, 10, true, i -> {
                Kit.msg(c, "🎭 Relance pour tirer : " + (4 - shots) + " balle(s)", NamedTextColor.LIGHT_PURPLE);
            }, done -> finish(c, s));
        }
        /** Long canon doré porté à l'épaule. */
        private static Fx.Model cannon(Player c) {
            return Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 222, List.of(
                    new Fx.Part(Material.IRON_BLOCK, 0.5, 1.25, 1.2, 0.18, 0.18, 2.6), new Fx.Part(Material.GOLD_BLOCK, 0.5, 1.25, 2.5, 0.3, 0.3, 0.2),
                    new Fx.Part(Material.GOLD_BLOCK, 0.5, 1.25, 0.6, 0.26, 0.3, 0.25), new Fx.Part(Material.DARK_OAK_WOOD, 0.5, 1.15, -0.2, 0.22, 0.35, 0.7),
                    new Fx.Part(Material.RED_CONCRETE, 0.5, 1.5, 0.3, 0.12, 0.14, 0.5)));
        }
        private void fire(Player c, ChampionStats s) {
            if (System.currentTimeMillis() - lastAt < 1000) { cancelCast(); return; }
            if (Kit.facing(c).dot(stage) < Math.cos(Math.toRadians(30))) { cancelCast(); Kit.msg(c, "Vise dans la scène", NamedTextColor.RED); return; }
            deferCooldown();
            lastAt = System.currentTimeMillis();
            double dmg = dmg(s);
            boolean last = ++shots == 4;
            double crit = last ? 2 + 0.30 * s.getBonusCritDamage() : 1; // la 4e balle est toujours critique
            Location from = c.getEyeLocation();
            Vector dir = from.getDirection();
            Material glow = last ? Material.YELLOW_STAINED_GLASS : Material.RED_STAINED_GLASS;
            boolean[] over = {false};
            Fx.Model shell = Fx.model(from, yaw(Kit.flat(dir)), 1, 18, List.of(new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0.3, 0.35, 0.35, 0.9),
                    new Fx.Part(last ? Material.SHROOMLIGHT : Material.REDSTONE_BLOCK, 0, 0, 0.9, 0.2, 0.2, 0.4), new Fx.Part(glow, 0, 0, -0.9, 1.2, 1.2, 1.8)));
            Kit.repeat(0, 1, 16, i -> { if (over[0] || i == 15) shell.remove(); else shell.move(from.clone().add(dir.clone().multiply(2.5 * (i + 1)))); });
            Kit.shotFrom(c, from, dir, 35, 0.8, 50, false, null, Kit::isChampion, e -> {
                Kit.phys(c, e, dmg * (1 + 3 * (1 - Kit.hpRatio(e))) * crit); // jusqu'à x4 selon les PV manquants
                Kit.slow(e, 0.80, 10);
                Kit.reveal(c, e, 40);
                if (last) haste(c);
            }, (hits, end) -> {
                over[0] = true;
                Fx.explode(end.clone().subtract(0, 1, 0), last ? 2.4 : 1.5, glow, last ? Material.GOLD_BLOCK : Material.RED_CONCRETE);
            });
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1.5f, last ? 0.5f : 0.9f);
            if (last) finish(c, s);
        }
        private void finish(Player c, ChampionStats s) {
            if (channel == null) return;
            scene.forEach(Fx.Model::remove); scene.clear();
            channel.cancel(); channel = null;
            clearCostOverride();
            triggerCooldown(c, s);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("S'installe 10 s et tire 4 balles (relance) dans un cône à très longue portée : %.0f à %.0f dégâts physiques selon les PV manquants, "
                    + "ralentit de 80%%. La 4e est critique.", dmg(s), dmg(s) * 4);
        }
    }

    // Lancer un autre sort met fin au Rappel de rideau
    @Override public void onAbilityCast(Player c, int slot) {
        if (slot != 4 && getAbility(4) instanceof R r) r.finish(c, getStats());
    }
}
