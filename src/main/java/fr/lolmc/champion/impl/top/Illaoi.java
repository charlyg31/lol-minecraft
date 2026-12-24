package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Guardian;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Illaoi, valeurs du wiki LoL. */
public final class Illaoi extends BaseChampion {

    private static final String TENTACLE = "Tentacule", SPIRIT = "Esprit arraché";
    private static final double SLAM_RANGE = 8;

    // Passif Prophétesse d'un dieu ancestral : des tentacules poussent près des murs et frappent
    private long nextTentacle = 0;
    private long leapUntil = 0; // R actif : recharge du W divisée par deux
    private final Stacks recentSlams = new Stacks(2, 660);
    private final Map<Summon, Fx.Model> bodies = new HashMap<>(); // corps visible de chaque tentacule
    private final List<Display> lessonMark = new ArrayList<>();   // Âpre leçon prête

    private static final double IDLE = 0.45; // taille d'une tentacule au repos
    /** Tentacule de 8 blocs couchée vers l'avant : elle se dresse et s'abat en changeant d'inclinaison. */
    private static final List<Fx.Part> TENTACLE_PARTS = tentacleParts();
    private static List<Fx.Part> tentacleParts() {
        List<Fx.Part> l = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double w = 1.15 - 0.12 * i, x = 0.14 * Math.sin(i * 1.1);
            l.add(new Fx.Part(i % 2 == 0 ? Material.DARK_PRISMARINE : Material.PRISMARINE_BRICKS, x, 0.5, i + 0.5, w, w * 0.8, 1.1));
            if (i % 2 == 1) l.add(new Fx.Part(Material.SEA_LANTERN, x, 0.5 - w * 0.42, i + 0.5, w * 0.45, 0.1, 0.45)); // ventouses
        }
        return l;
    }
    /** Idole dorée qu'Illaoi abat avec Acte de foi. */
    private static final List<Fx.Part> IDOL = List.of(
            new Fx.Part(Material.GOLD_BLOCK, 0, 1.0, 0, 1.5, 1.5, 1.2), new Fx.Part(Material.GOLD_BLOCK, 0, 0.2, 0, 1.1, 0.5, 0.9),
            new Fx.Part(Material.RAW_GOLD_BLOCK, 0, 1.95, 0, 1.1, 0.5, 0.9), new Fx.Part(Material.DARK_PRISMARINE, 0.4, 1.2, 0.6, 0.35, 0.3, 0.15),
            new Fx.Part(Material.DARK_PRISMARINE, -0.4, 1.2, 0.6, 0.35, 0.3, 0.15), new Fx.Part(Material.SEA_LANTERN, 0, 0.7, 0.62, 0.8, 0.2, 0.12),
            new Fx.Part(Material.PRISMARINE_BRICKS, 0.95, 0.9, 0, 0.4, 0.4, 0.9, 0.6), new Fx.Part(Material.PRISMARINE_BRICKS, -0.95, 0.9, 0, 0.4, 0.4, 0.9, 0.6));
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }

    @Override public void onDeath(Player c, Player killer) { Fx.clear(lessonMark); }

    public Illaoi() {
        super("illaoi", "Illaoi", ChampionRole.TOP,
                new ChampionStats(656, 65, 0, 35, 32, 0.625, 0, 350, 2.5, 9.5));
        getStats().setGrowthStats(115, 5, 5, 2.05, 0.025, 0.8);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9.5, ResourceSystem.ResourceType.MANA, 350, 50, 7.5, 0.75);
    }

    // ── Tentacules ──

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        if (now < nextTentacle) return;
        nextTentacle = growAtWall(c, c.getLocation()) ? now + (long) (Kit.byLevel(c, 18, 7) * 1000) : now + 1000;
    }

    /** Fait pousser une tentacule contre le mur le plus proche ; faux s'il n'y a ni mur ni place. */
    private boolean growAtWall(Player c, Location center) {
        List<Summon> mine = Summon.of(c, TENTACLE);
        Location best = null; double bestD = 10;
        for (int a = 0; a < 16; a++) {
            Vector d = new Vector(Math.cos(a * Math.PI / 8), 0, Math.sin(a * Math.PI / 8));
            for (double x = 1.5; x < bestD; x += 0.5) {
                Location at = center.clone().add(d.clone().multiply(x));
                if (Kit.free(at) && !Kit.wallAhead(at, d, 1)) continue;
                Location spot = Kit.free(at) ? at : at.subtract(d);
                if (Kit.free(spot) && spot.clone().subtract(0, 1, 0).getBlock().getType().isSolid() && mine.stream().noneMatch(s -> s.location().distance(spot) < 7)) { best = spot; bestD = x; }
                break;
            }
        }
        if (best == null) return false;
        Location spot = best;
        Kit.ring(spot, 1, Material.PRISMARINE, 40);
        Kit.later(40, () -> { if (Kit.alive(c) && Kit.hasChampion(c)) tentacle(c, spot, 600, false); });
        return true;
    }

    private void tentacle(Player c, Location at, int life, boolean ultimate) {
        Summon s = Summon.of(c, at, Guardian.class, TENTACLE).hp(Kit.byLevel(c, 130, 400)).life(life).fixed().scale(1.3);
        if (ultimate) s.untargetable();
        // Elle reste tant qu'Illaoi est à moins de 20 blocs, puis disparaît 30 s plus tard
        else s.onTick(x -> { if (Kit.alive(c) && x.location().distance(c.getLocation()) <= 20) x.extend(5); });
        s.spawn();
        Kit.burst(at, Material.PRISMARINE, 1);
        // Corps de la tentacule : dressé tant qu'elle vit, recréé s'il disparaît
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Kit.repeat(1, 5, Integer.MAX_VALUE, i -> {
            Fx.Model m = bodies.get(s);
            if (!s.alive()) { if (m != null) m.remove(); bodies.remove(s); task[0].cancel(); return; }
            if (m != null && m.alive()) return;
            Fx.Model body = Fx.model(s.location(), 0, 0.05, 6000, TENTACLE_PARTS);
            bodies.put(s, body);
            Kit.later(1, () -> body.pose(0, -84, IDLE, 5)); // jaillit en 0,25 s
        });
    }

    private double slamDamage(ChampionStats s) {
        int rank = getLevelSystem().getAbilityRank(1);
        double bonus = rank <= 0 ? 0 : Kit.at(rank, 0.10, 0.15, 0.20, 0.25, 0.30);
        double base = 9 + (180 - 9) * (getLevelSystem().getLevel() - 1) / 17.0;
        return (base + 1.10 * s.getFinalAD() + 0.40 * s.getFinalAP()) * (1 + bonus);
    }

    /** La tentacule se dresse, puis touche le sol exactement au bout de {@code delay} ticks. */
    private void strike(Fx.Model body, Location at, Vector d, int delay) {
        boolean once = body == null || !body.alive();
        Fx.Model m = once ? Fx.model(at, yaw(d), 0.05, delay + 13, TENTACLE_PARTS) : body;
        double y = yaw(d);
        Kit.later(1, () -> m.pose(y, -78, 1, Math.max(3, delay - 6)));
        Kit.later(delay - 4, () -> m.pose(y, -42, 1, 2));
        Kit.later(delay - 2, () -> m.pose(y, 0, 1, 2));
        Kit.later(delay + 6, () -> m.pose(y, once ? 0 : -84, once ? 0.03 : IDLE, 6));
    }

    private void slam(Player c, Location from, Vector dir, int delay, Fx.Model body) {
        Location at = from.clone();
        Vector d = Kit.flat(dir);
        // Bande au sol : la zone frappée, visible jusqu'à l'impact
        Fx.model(at, yaw(d), 1, delay, List.of(new Fx.Part(Material.CYAN_STAINED_GLASS, 0, 0.06, SLAM_RANGE / 2, 2, 0.04, SLAM_RANGE)));
        strike(body, at, d, delay);
        Kit.later(delay, () -> {
            if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
            double dmg = slamDamage(getStats());
            boolean healed = false;
            for (var e : Kit.inLine(c, at, d, SLAM_RANGE, 1)) {
                // Chaque coup reçu dans les 0,66 s réduit le suivant de moitié (75 % au plus)
                double mult = Math.pow(0.5, recentSlams.get(e));
                recentSlams.add(e);
                Kit.phys(c, e, dmg * mult);
                healed |= Kit.isChampion(e) || isSpirit(e);
            }
            if (healed) Kit.heal(c, c, 0.05 * Kit.missingHp(c));
            Fx.crack(at, d, SLAM_RANGE, Material.DARK_PRISMARINE, 6);
            Fx.scatter(at.clone().add(d.clone().multiply(SLAM_RANGE * 0.7)), 1.6, Material.PRISMARINE, 8);
            c.getWorld().playSound(at, Sound.ENTITY_GENERIC_SPLASH, 1f, 0.6f);
        });
    }

    private boolean isSpirit(LivingEntity e) { return e instanceof Allay && Summon.get(e) != null; }

    /** Les tentacules à portée frappent la cible. */
    private void command(Player c, LivingEntity t) {
        for (Summon s : Summon.of(c, TENTACLE))
            if (Kit.flatDistance(s.location(), t.getLocation()) <= SLAM_RANGE + 1)
                slam(c, s.location(), Kit.toward(s.location(), t.getLocation()), leapUntil > System.currentTimeMillis() ? 10 : 15, bodies.get(s));
    }

    class AA extends BasicAttackAbility {
        AA() { super("illaoi", Material.GOLD_BLOCK, 2.5, DamageType.PHYSICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_illaoi", "Coup de tentacule", Material.PRISMARINE_SHARD, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 8, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
            previewLine(8, 2);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.slow(c, 0.95, 15); // immobile pendant le coup
            slam(c, c.getLocation(), Kit.facing(c), 15, null);
            Kit.sound(c, Sound.ENTITY_ELDER_GUARDIAN_AMBIENT_LAND, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Une tentacule s'abat devant Illaoi : %.0f dégâts physiques. Passif : dégâts des tentacules +%.0f%%. "
                    + "Toucher un champion soigne 5%% des PV manquants.", slamDamage(s), Kit.at(getLevel(), 10, 15, 20, 25, 30));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_illaoi", "Âpre leçon", Material.HEART_OF_THE_SEA, AbilitySlot.W,
                    new double[]{4, 4, 4, 4, 4}, 4.8, 0, DamageType.PHYSICAL);
            resourceCost = 30;
        }
        private double pct(ChampionStats s) { return Kit.at(getLevel(), 0.03, 0.035, 0.04, 0.045, 0.05) + 0.035 * s.getFinalAD() / 100; }
        private double min() { return Kit.at(getLevel(), 20, 30, 40, 50, 60); }
        @Override public double getCurrentCooldown(ChampionStats s) {
            return super.getCurrentCooldown(s) * (System.currentTimeMillis() < leapUntil ? 0.5 : 1);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double min = min();
            Fx.clear(lessonMark);
            lessonMark.addAll(Fx.itemOn(c, Material.HEART_OF_THE_SEA, 2.7, 0.7, 120));
            EmpoweredAttack.arm(c, 6000, (a, e, normal) -> {
                Fx.clear(lessonMark);
                double bonus = Math.max(min, pct(s) * Kit.maxHp(e));
                if (!Kit.isChampion(e)) bonus = Math.min(300, bonus);
                command(a, e);
                Kit.phys(a, e, bonus);
                Fx.cut(e, Material.GOLD_BLOCK, 1);
                Fx.wave(e.getLocation(), 1.4, Material.CYAN_STAINED_GLASS, 7);
                return false;
            });
            // Cible visée hors de portée d'attaque : Illaoi bondit sur elle
            LivingEntity far = Kit.aimed(c, 4.8);
            if (far != null && Kit.flatDistance(c.getLocation(), far.getLocation()) > getAutoAttackRange()) {
                Fx.trail(c, Material.CYAN_STAINED_GLASS, 9);
                Kit.dashTo(c, far, 12, null);
            }
            Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur la cible visée ; la prochaine attaque inflige en plus %.1f%% des PV max (au moins %.0f) "
                    + "en dégâts physiques et les tentacules proches frappent la cible.", pct(s) * 100, min());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_illaoi", "Épreuve de l'esprit", Material.SOUL_LANTERN, AbilitySlot.E,
                    new double[]{16, 15, 14, 13, 12}, 9.5, 0, DamageType.TRUE);
            resourceCosts = new double[]{35, 40, 45, 50, 55};
            previewLine(9.5, 1);
        }
        private double echo(ChampionStats s) {
            return Math.min(1, Kit.at(getLevel(), 0.25, 0.30, 0.35, 0.40, 0.45) + 0.08 * s.getFinalAD() / 100);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double echo = echo(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.shot(c, 9.5, 0.5, 19, false, Material.SOUL_LANTERN, e -> {
                    if (Kit.isChampion(e)) tearSpirit(c, (Player) e, echo);
                }, null);
                Kit.sound(c, Sound.ENTITY_VEX_CHARGE, 1f, 0.6f);
            });
        }
        /** L'esprit appartient à la victime : Illaoi et ses alliés peuvent donc l'attaquer. */
        private void tearSpirit(Player c, Player victim, double echo) {
            Vector d = Kit.toward(c.getLocation(), victim.getLocation());
            Location at = c.getLocation().add(d.multiply(Math.min(3, Kit.flatDistance(c.getLocation(), victim.getLocation()))));
            if (!Kit.free(at)) at = c.getLocation();
            ChampionStats vs = Kit.stats(victim);
            double[] last = {Math.max(1, Kit.hp(victim))};
            boolean[] broken = {false};
            int[] beats = {0};
            int rhythm = (int) (4 * Kit.byStep(c, new int[]{7, 13}, 4.5, 4, 3.5)); // passages (5 ticks) entre deux coups des tentacules
            Location torn = victim.getLocation();
            Fx.link(c, victim, Material.CYAN_STAINED_GLASS, 0.22, 15); // la vrille arrache l'esprit
            Summon spirit = Summon.of(victim, torn, Allay.class, SPIRIT).hp(last[0]).resist(vs.getFinalArmor(), vs.getFinalMagicResist())
                    .fixed().scale(2.5).life(140)
                    .onTick(x -> {
                        double hp = Kit.hp(x.mob()), lost = last[0] - hp;
                        last[0] = hp;
                        if (lost > 0.5) echoDamage(c, victim, lost * echo);
                        if (!Kit.alive(victim) || !Kit.alive(c)) x.end();
                        else if (x.location().distance(victim.getLocation()) > 15) { broken[0] = true; x.end(); }
                        else {
                            if (!fr.lolmc.champion.kit.Stealth.is(victim)) Fx.link(x.mob(), victim, Material.LIGHT_BLUE_STAINED_GLASS, 0.14, 7);
                            if (++beats[0] % rhythm == 4) command(c, x.mob());
                        }
                    })
                    .onEnd(x -> {
                        if (!broken[0] && Kit.hp(x.mob()) <= 0) { // esprit détruit
                            echoDamage(c, victim, last[0] * echo);
                            broken[0] = true;
                        }
                        if (broken[0]) vessel(c, victim);
                    }).spawn();
            Vector pull = at.toVector().subtract(torn.toVector());
            Kit.repeat(0, 1, 15, i -> { if (spirit.alive()) spirit.mob().teleport(torn.clone().add(pull.clone().multiply((i + 1) / 15.0))); }); // tiré en 0,75 s
            Kit.msg(victim, "👻 Illaoi t'arrache ton esprit : éloigne-toi !", NamedTextColor.DARK_AQUA);
        }
        private void echoDamage(Player c, Player victim, double amount) {
            if (Kit.alive(c) && Kit.hasChampion(c) && Kit.isEnemy(c, victim)) Kit.pure(c, victim, amount);
        }
        /** Réceptacle : ralenti, et les tentacules proches le frappent pendant 4 s. */
        private void vessel(Player c, Player victim) {
            if (!Kit.alive(c) || !Kit.hasChampion(c) || !Kit.alive(victim)) return;
            Kit.slow(victim, 0.80, 30);
            Kit.msg(victim, "🐙 Réceptacle : les tentacules te traquent !", NamedTextColor.DARK_AQUA);
            Fx.itemOn(victim, Material.SOUL_LANTERN, 2.7, 0.8, 80);
            Fx.scatter(victim.getLocation(), 1.5, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            growAtWall(c, victim.getLocation());
            int period = (int) (20 * Kit.byStep(c, new int[]{7, 13}, 4.5, 4, 3.5));
            Kit.repeat(5, period, 1 + 75 / period, i -> { if (Kit.alive(c) && Kit.alive(victim)) command(c, victim); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Arrache 7 s l'esprit du champion touché : %.0f%% des dégâts infligés à l'esprit frappent la cible. "
                    + "Esprit détruit ou cible à plus de 15 blocs : elle est ralentie de 80%% et traquée par les tentacules.", echo(s) * 100);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_illaoi", "Acte de foi", Material.TRIDENT, AbilitySlot.R,
                    new double[]{120, 95, 70}, 0, 5, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.50 * s.getBonusAD(); }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.slow(c, 0.95, 10);
            Location land = c.getLocation();
            Kit.ring(land, 5, Material.GOLD_BLOCK, 10);
            Fx.disc(land, 5, Material.CYAN_STAINED_GLASS, 10);
            // L'idole géante monte puis s'écrase avec elle
            Fx.Model idol = Fx.model(land, land.getYaw(), 0.1, 30, IDOL);
            Kit.repeat(0, 1, 11, i -> {
                if (!Kit.alive(c)) { idol.remove(); return; }
                idol.move(land.clone().add(0, i <= 5 ? 2.5 + 0.7 * i : 6 - 1.2 * (i - 5), 0));
                if (i == 1) idol.pose(land.getYaw(), 0, 1.6, 5);
            });
            c.setVelocity(new Vector(0, 0.42, 0)); // bond de 0,5 s
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                leapUntil = System.currentTimeMillis() + 8000;
                Fx.explode(land, 5, Material.CYAN_STAINED_GLASS, Material.GOLD_BLOCK);
                Kit.later(12, () -> idol.pose(land.getYaw(), 0, 0.03, 5));
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.6f);
                List<Vector> dirs = new ArrayList<>();
                for (var e : Kit.enemies(c, c.getLocation(), 5)) {
                    if ((Kit.isChampion(e) || isSpirit(e)) && dirs.size() < 6) dirs.add(Kit.toward(c.getLocation(), e.getLocation()));
                    Kit.phys(c, e, dmg);
                }
                double base = dirs.isEmpty() ? 0 : Math.atan2(dirs.get(0).getZ(), dirs.get(0).getX());
                int[] order = {0, 60, 300, 120, 240, 180};
                for (int i = 0; i < dirs.size(); i++) {
                    double a = base + Math.toRadians(order[i]);
                    Location at = c.getLocation().add(Math.cos(a) * 7, 0, Math.sin(a) * 7);
                    for (double r = 6; r >= 1 && !Kit.free(at); r--) at = c.getLocation().add(Math.cos(a) * r, 0, Math.sin(a) * r);
                    if (Kit.free(at)) tentacle(c, at, 165, true);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts physiques autour d'Illaoi et une tentacule intouchable (8 s) par champion touché. "
                    + "Pendant 8 s, Âpre leçon se recharge deux fois plus vite.", dmg(s));
        }
    }
}
