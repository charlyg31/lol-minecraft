package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.game.MinionManager;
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

/** Shyvana (version refondue), valeurs du wiki LoL. */
public final class Shyvana extends BaseChampion {

    private boolean dragon = false;
    private double dragonHP = 0, dragonRange = 0;
    private boolean learnedR = false;
    private boolean qReady = false; // prochaine attaque renforcée par le Q
    private long qReadyUntil = 0;
    private long wUntil = 0;
    private final Map<UUID, Long> scorched = new HashMap<>(); // un seul sol brûlant à la fois par cible

    public Shyvana() {
        super("shyvana", "Shyvana", ChampionRole.JUNGLE,
                new ChampionStats(625, 62, 0, 35, 32, 0.638, 0, 350, 1.5, 7));
        getStats().setGrowthStats(95, 4, 4, 2.05, 0.02, 0.65);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.FURY, 100, 0, 0, 0);
    }

    // ── Modèles ──
    private static final Material HIDE = Material.RED_TERRACOTTA, MEMBRANE = Material.ORANGE_STAINED_GLASS, HORN = Material.BONE_BLOCK;
    /** Ailes et queue portées dans le dos en forme de dragon. */
    private static final List<Fx.Part> WINGS = List.of(
            new Fx.Part(HIDE, 0.8, 1.6, -0.45, 1.3, 0.14, 0.14), new Fx.Part(HIDE, -0.8, 1.6, -0.45, 1.3, 0.14, 0.14),
            new Fx.Part(MEMBRANE, 0.75, 1.15, -0.5, 1.1, 0.85, 0.06, 0.2), new Fx.Part(MEMBRANE, -0.75, 1.15, -0.5, 1.1, 0.85, 0.06, 0.2),
            new Fx.Part(MEMBRANE, 1.55, 1.3, -0.55, 0.6, 0.55, 0.06, 0.2), new Fx.Part(MEMBRANE, -1.55, 1.3, -0.55, 0.6, 0.55, 0.06, 0.2),
            new Fx.Part(HIDE, 0, 0.7, -0.8, 0.28, 0.28, 0.9, -0.35), new Fx.Part(HIDE, 0, 0.45, -1.5, 0.18, 0.18, 0.8, -0.15), new Fx.Part(HORN, 0, 0.5, -1.95, 0.3, 0.1, 0.25));
    /** Dragon entier du vol, au-dessus d'elle. */
    private static final List<Fx.Part> DRAGON = List.of(
            new Fx.Part(HIDE, 0, 2.9, 0, 1.0, 0.9, 2.4), new Fx.Part(Material.ORANGE_TERRACOTTA, 0, 2.45, 0, 0.8, 0.15, 2.2),
            new Fx.Part(HIDE, 0, 3.2, 1.6, 0.5, 0.5, 1.1, -0.35), new Fx.Part(HIDE, 0, 3.5, 2.4, 0.7, 0.55, 1.0),
            new Fx.Part(HORN, 0.25, 3.95, 2.0, 0.12, 0.12, 0.6, 0.5), new Fx.Part(HORN, -0.25, 3.95, 2.0, 0.12, 0.12, 0.6, 0.5),
            new Fx.Part(HIDE, 1.6, 3.35, 0.2, 2.4, 0.16, 0.25), new Fx.Part(HIDE, -1.6, 3.35, 0.2, 2.4, 0.16, 0.25),
            new Fx.Part(MEMBRANE, 1.6, 3.3, -0.6, 2.3, 0.06, 1.5), new Fx.Part(MEMBRANE, -1.6, 3.3, -0.6, 2.3, 0.06, 1.5),
            new Fx.Part(HIDE, 0, 2.9, -1.8, 0.45, 0.45, 1.4), new Fx.Part(HIDE, 0, 2.95, -2.9, 0.25, 0.25, 1.1),
            new Fx.Part(Material.SHROOMLIGHT, 0, 3.4, 3.0, 0.4, 0.25, 0.25));
    /** Boule de magma de la forme de dragon. */
    private static final List<Fx.Part> MAGMA = List.of(
            new Fx.Part(Material.MAGMA_BLOCK, 0, 0, 0, 1.3, 1.3, 1.3, 0.6), new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0, 0, 1.6, 1.6, 1.6, 0.2),
            new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0, -1.2, 1.0, 1.0, 1.0, 0.4), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, -2.0, 0.6, 0.6, 0.9));
    private static final List<Fx.Part> JAW = List.of(
            new Fx.Part(HIDE, 0, 0.3, 0.6, 1.2, 0.35, 1.6),
            new Fx.Part(HORN, 0.45, 0, 1.2, 0.15, 0.4, 0.15), new Fx.Part(HORN, -0.45, 0, 1.2, 0.15, 0.4, 0.15), new Fx.Part(HORN, 0.15, 0, 1.3, 0.15, 0.4, 0.15),
            new Fx.Part(HORN, -0.15, 0, 1.3, 0.15, 0.4, 0.15));
    private static final List<Fx.Part> LOWER_JAW = List.of(
            new Fx.Part(HIDE, 0, -0.3, 0.6, 1.1, 0.3, 1.5),
            new Fx.Part(HORN, 0.3, -0.05, 1.15, 0.15, 0.35, 0.15), new Fx.Part(HORN, -0.3, -0.05, 1.15, 0.15, 0.35, 0.15), new Fx.Part(HORN, 0, -0.05, 1.25, 0.15, 0.35, 0.15));

    private Fx.Model wings;

    /** Modèle qui avance avec le projectile ; à retirer quand celui-ci s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double speed, double range, List<Fx.Part> parts) {
        Location l = from.clone().setDirection(dir);
        int ticks = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(from, l.getYaw(), 1, ticks + 3, parts);
        m.pose(l.getYaw(), l.getPitch(), 1, 1);
        Vector step = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, ticks, i -> m.move(from.clone().add(step.clone().multiply(i + 1))));
        return m;
    }

    /** PV bonus (objets et effets), sans la base ni la croissance. */
    private double bonusHP() { return Math.max(0, getHPSystem().getMaxHP() - 625 - getStats().growthAt(95)); }

    // ── Passif : armure et RM permanentes ──

    private void scales(int n) { getStats().addBonusArmor(0.3 * n); getStats().addBonusMR(0.3 * n); }
    private static boolean large(LivingEntity e) {
        String type = MinionManager.getMinionTypeTag(e);
        return "cannon".equals(type) || "super".equals(type) || Kit.isMonster(e) && Kit.maxHp(e) >= 1000;
    }
    @Override public void onUnitKill(Player c, LivingEntity v) { if (Kit.isEpic(v)) scales(3); else if (large(v)) scales(1); }
    @Override public void onTakedown(Player c, Player victim, boolean kill) { scales(3); }

    // ── Fureur draconique et forme de dragon ──

    @Override public void onAbilityRanksChanged() {
        if (learnedR || getLevelSystem().getAbilityRank(4) == 0) return;
        learnedR = true;
        getResourceSystem().addCurrent(100.0);
    }

    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) {
        if (Kit.rank(c, 4) > 0) Kit.resource(c, (Kit.isChampion(t) ? 1.25 : 0.3125) * (dragon ? 3 : 1));
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        int rank = Kit.rank(c, 4);
        if (dragon) {
            Kit.resource(c, -1.65);
            if (getResourceSystem().getCurrent() <= 0) humanForm(c);
            else if (Stealth.is(c)) wings.remove(); // ne pas trahir sa position
            else if (!wings.alive()) growWings(c);
        } else if (rank > 0) Kit.resource(c, Kit.at(rank, 0.125, 0.1875, 0.25));
        if (qReady && now > qReadyUntil) { qReady = false; updateRange(); }
        if (now < wUntil) {
            for (Player p : Kit.enemyChampions(c, c.getLocation(), 20))
                if (c.canSee(p) && Kit.toward(c.getLocation(), p.getLocation()).dot(Kit.facing(c)) > 0.7) { Kit.speed(c, 0.1875, 5); break; }
        }
        if (getAbility(2) instanceof W w) w.checkBroken(c);
        scorched.values().removeIf(v -> v < now);
    }

    @Override public void onDeath(Player c, Player killer) {
        if (dragon) { getResourceSystem().setCurrent(0); humanForm(c); }
        qReady = false; wUntil = 0;
        if (getAbility(1) instanceof Q q) q.interrupt(c);
        updateRange();
        EmpoweredAttack.clear(c.getUniqueId());
    }

    private void dragonForm(Player c, int rank) {
        dragon = true;
        dragonHP = Kit.at(rank, 150, 250, 350);
        dragonRange = Kit.at(rank, 0.25, 0.50, 0.75);
        getStats().addBonusHP(dragonHP);
        getResourceSystem().setCurrent(100);
        updateRange();
        growWings(c);
        for (int i = 1; i <= 4; i++) refreshSlot(c, i);
    }
    private void growWings(Player c) {
        wings = Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.2, 605, WINGS);
        wings.ride(c, 1, 600);
    }
    private void humanForm(Player c) {
        dragon = false;
        wings.remove();
        getStats().addBonusHP(-dragonHP);
        dragonHP = dragonRange = 0;
        updateRange();
        for (int i = 1; i <= 4; i++) refreshSlot(c, i);
        Kit.msg(c, "Forme humaine", NamedTextColor.GRAY);
    }
    /** Plafonnée à 4 blocs : au-delà, elle serait traitée comme une tireuse. */
    private void updateRange() { setAutoAttackRange(Math.min(4.0, 2.8 + dragonRange + (qReady ? 0.5 : 0))); }

    class AA extends BasicAttackAbility {
        AA() { super("shyvana", Material.BLAZE_POWDER, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (Kit.rank(c, 1) == 0) return;
            if (getAbility(1) instanceof Q q) q.onAttack();
            getAbility(1).reduceCooldown(c, 0.5);
            double bonus = (0.01 + 0.011 * s.getBonusAD() / 100) * Kit.maxHp(t);
            Kit.magic(c, t, Kit.isChampion(t) ? bonus : Math.max(10, Math.min(200, bonus)));
        }
    }

    class Q extends BaseAbility {
        private int stage = 0;           // lancers déjà faits dans la série
        private long nextAt = 0;         // relance possible à partir de cette date
        private boolean struck = false;  // l'attaque en cours est celle du sort
        private BukkitTask expiry;
        private final List<Display> ready = new ArrayList<>();
        Q() {
            super("q_shyvana", "Frappe de braise", Material.IRON_SWORD, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 0, 0, DamageType.PHYSICAL);
        }
        private double area(ChampionStats s) {
            return Kit.at(getLevel(), 10, 15, 20, 25, 30) + 1.10 * s.getFinalAD() + 0.30 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int n = stage;
            if (n > 0 && (qReady || System.currentTimeMillis() < nextAt)) { cancelCast(); return; }
            if (n >= (dragon ? 3 : 2)) { cancelCast(); reset(); triggerCooldown(c, s); return; } // redevenue humaine entre-temps
            qReady = true; qReadyUntil = System.currentTimeMillis() + 6000;
            updateRange();
            Fx.clear(ready);
            ready.addAll(Fx.itemOn(c, Material.BLAZE_POWDER, 2.7, 0.7, 120));
            Fx.rise(c, Material.ORANGE_STAINED_GLASS, 4 + 2 * n);
            boolean last = n + 1 >= (dragon ? 3 : 2);
            EmpoweredAttack.arm(c, 6000, (att, target, normal) -> {
                qReady = false; updateRange();
                struck = true;
                Fx.clear(ready);
                strike(att, s, target, n, normal / Math.max(1, s.getFinalAD()));
                if (!last) { // relance 1,5 s après l'attaque (ou dès l'attaque suivante), pendant 4 s
                    nextAt = System.currentTimeMillis() + 1500;
                    expire(c, s, 110);
                }
                return true;
            });
            Kit.sound(c, Sound.ITEM_FLINTANDSTEEL_USE, 1f, 0.8f + 0.2f * n);
            if (last) { stop(); stage = 0; }
            else { deferCooldown(); stage = n + 1; expire(c, s, 121); } // attaque jamais portée : fin de la série
        }
        private void stop() { if (expiry != null) { expiry.cancel(); expiry = null; } }
        private void expire(Player c, ChampionStats s, int ticks) {
            stop();
            expiry = Kit.later(ticks, () -> { expiry = null; stage = 0; triggerCooldown(c, s); });
        }
        /** Attaque de base normale : la relance est tout de suite possible. */
        void onAttack() { if (struck) struck = false; else nextAt = 0; }
        /** Mort au milieu d'une série : la recharge part. */
        void interrupt(Player c) { boolean open = stage > 0; reset(); if (open) triggerCooldown(c, getStats()); }
        private void reset() {
            Fx.clear(ready);
            nextAt = 0; struck = false;
            stop(); stage = 0;
        }
        private void strike(Player c, ChampionStats s, LivingEntity target, int stage, double crit) {
            if (stage >= 2) { // morsure du dragon
                Kit.pure(c, target, area(s) * 1.5);
                bite(c, target);
                return;
            }
            double dmg = area(s) * Math.max(1, crit);
            var hit = stage == 0 ? Kit.cone(c, 3.4, 110) : Kit.enemies(c, target.getLocation(), 2.75);
            if (!hit.contains(target)) hit.add(target);
            for (LivingEntity e : hit) Kit.phys(c, e, dmg + (Kit.isMonster(e) ? 10 : 0));
            if (stage == 0) { // griffes
                Fx.slash(c, 3.4, 110, Material.ORANGE_STAINED_GLASS);
                Fx.slash(c.getLocation().add(0, 1.4, 0), Kit.facing(c), 2.8, 100, Material.RED_STAINED_GLASS);
            } else { // coup de queue
                Fx.explode(target.getLocation(), 2.75, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
            }
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, stage == 0 ? 1f : 0.7f);
        }
        /** Deux mâchoires qui se referment sur la cible. */
        private void bite(Player c, LivingEntity target) {
            Vector dir = Kit.toward(c.getLocation(), target.getLocation());
            Location at = target.getLocation().add(0, 1.1, 0).subtract(dir.clone().multiply(0.8)).setDirection(dir);
            Fx.Model up = Fx.model(at, at.getYaw(), 1.3, 14, JAW), low = Fx.model(at, at.getYaw(), 1.3, 14, LOWER_JAW);
            up.pose(at.getYaw(), -50, 1.3, 1); low.pose(at.getYaw(), 50, 1.3, 1);
            Kit.later(3, () -> { up.pose(at.getYaw(), 0, 1.3, 3); low.pose(at.getYaw(), 0, 1.3, 3); });
            Fx.scatter(target.getLocation(), 1.4, Material.MAGMA_BLOCK, 10);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Renforce les %d prochaines attaques (une par lancer) : %.0f dégâts physiques de zone%s. "
                            + "Passif : chaque attaque inflige 1%% des PV max et réduit la recharge de 0,5 s.",
                    dragon ? 3 : 2, area(s), dragon ? String.format(", puis morsure de %.0f dégâts bruts", area(s) * 1.5) : "");
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private long start;
        private BukkitTask area;
        private final List<Display> aegis = new ArrayList<>();
        W() {
            super("w_shyvana", "Égide infernale", Material.FIRE_CORAL_BLOCK, AbilitySlot.W,
                    new double[]{13, 12.25, 11.5, 10.75, 10}, 0, 3.5, DamageType.MAGICAL);
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 60, 80, 100, 120, 140) + 0.12 * bonusHP(); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 100, 120, 140, 160) + 0.65 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (System.currentTimeMillis() - start < 1000) { cancelCast(); return; }
                recast.close();
                deferCooldown();
                explode(c, s);
                return;
            }
            start = System.currentTimeMillis();
            wUntil = start + 2500;
            deferCooldown();
            int near = Kit.enemyChampions(c, c.getLocation(), 6).size();
            Kit.shield(c, c, shield(s) * (1 + 0.30 * near), 51);
            Kit.speed(c, 0.25, 50);
            Fx.clear(aegis);
            aegis.addAll(Fx.itemOn(c, Material.ORANGE_STAINED_GLASS, 1, 1.9, 50));
            Fx.rise(c, Material.MAGMA_BLOCK, 8);
            area = Kit.aura(c, 3.5, 50, 10, Material.ORANGE_STAINED_GLASS, l -> { });
            Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 0.9f);
            recast.open(50, () -> explode(c, s));
        }
        /** L'égide explose d'elle-même quand le bouclier est brisé. */
        void checkBroken(Player c) {
            if (!recast.active() || getStats().getShield() > 0) return;
            recast.close();
            explode(c, getStats());
        }
        private void explode(Player c, ChampionStats s) {
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - start) / 1000.0);
            Fx.clear(aegis);
            area.cancel();
            if (!Kit.alive(c)) return;
            boolean champion = false;
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 3.5)) {
                Kit.magic(c, e, dmg(s));
                champion |= Kit.isChampion(e);
            }
            if (dragon && champion) Kit.heal(c, c, Kit.byLevel(c, 60, 100) + Kit.byLevel(c, 0.04, 0.08) * Kit.missingHp(c));
            Fx.explode(c.getLocation(), 3.5, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f (+30%% par champion ennemi proche) et +25%% de vitesse 2,5 s, puis explosion : "
                    + "%.0f dégâts magiques%s. Relance après 1 s.", shield(s), dmg(s), dragon ? " et soin si un champion est touché" : "");
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_shyvana", "Explosion de magma", Material.FIRE_CHARGE, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 8, 0, DamageType.MAGICAL);
            previewLine(8, 1.2);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 50, 65, 80, 95, 110) + Kit.at(getLevel(), 0.60, 0.65, 0.70, 0.75, 0.80) * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            boolean form = dragon;
            double burn = Kit.at(Math.max(1, Kit.rank(c, 4)), 3.75, 5, 6.25) + 0.0125 * s.getFinalAP();
            Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 1f, form ? 0.6f : 1f);
            Kit.later(form ? 7 : 5, () -> {
                if (!Kit.alive(c)) return;
                if (!form) {
                    Kit.shot(c, 8, 0.6, 15, false, Material.FIRE_CHARGE, null, (hit, at) -> {
                        Set<LivingEntity> all = new HashSet<>(hit);
                        all.addAll(Kit.enemies(c, at, 1.5));
                        for (LivingEntity e : all) burnHit(c, e, dmg, 1);
                        Fx.explode(at.clone().subtract(0, 0.6, 0), 1.5, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
                    });
                    return;
                }
                Set<UUID> done = new HashSet<>();
                Fx.Model ball = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 16, 10, MAGMA);
                Kit.shot(c, 10, 1, 16, true, null, e -> {
                    if (Kit.isChampion(e) || Kit.isMonster(e) && large(e)) explode(c, e.getLocation(), dmg, burn, done);
                    else if (done.add(e.getUniqueId())) burnHit(c, e, dmg, 1.25);
                }, (hit, at) -> { ball.remove(); explode(c, at, dmg, burn, done); });
            });
        }
        private void burnHit(Player c, LivingEntity e, double dmg, double mult) {
            Kit.magic(c, e, (dmg + 0.05 * Kit.maxHp(e)) * mult);
            Kit.slow(e, 0.30, 40);
        }
        private void explode(Player c, Location at, double dmg, double burn, Set<UUID> done) {
            for (LivingEntity e : Kit.enemies(c, at, 3)) burnHit(c, e, dmg, done.add(e.getUniqueId()) ? 1.25 : 0.50); // 40 % ensuite
            Fx.explode(at, 3, Material.RED_STAINED_GLASS, Material.MAGMA_BLOCK);
            Kit.zone(c, at, 3, 40, 5, Material.MAGMA_BLOCK, l -> {
                long now = System.currentTimeMillis();
                for (LivingEntity e : l) {
                    if (scorched.getOrDefault(e.getUniqueId(), 0L) > now) continue;
                    scorched.put(e.getUniqueId(), now + 200);
                    Kit.magic(c, e, burn);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boule de feu : %.0f dégâts magiques + %.2f%% des PV max, ralentit de 30%% (2 s).%s",
                    dmg(s) * (dragon ? 1.25 : 1), dragon ? 6.25 : 5.0,
                    dragon ? " Traverse les ennemis, explose sur les champions et laisse un sol brûlant 2 s." : "");
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_shyvana", "Vol du dragon", Material.DRAGON_HEAD, AbilitySlot.R,
                    new double[]{1, 1, 1}, 10.5, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(10.5, 3.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (dragon) { cancelCast(); Kit.msg(c, "Déjà sous forme de dragon", NamedTextColor.GRAY); return; }
            Location aim = Kit.ground(c, 10.5);
            double dist = Math.max(4, Math.min(10.5, Kit.flatDistance(c.getLocation(), aim)));
            Vector dir = Kit.facing(c);
            double dmg = dmg(s);
            dragonForm(c, getLevel());
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_GROWL, 1f, 1f);
            Kit.msg(c, "🐉 Forme de dragon !", NamedTextColor.RED);
            Set<UUID> hit = new HashSet<>();
            int flight = 5 + (int) Math.ceil(dist / 11 * 20);
            Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.3, flight + 12, DRAGON).ride(c, 1, flight + 6);
            Fx.explode(c.getLocation(), 2, Material.RED_STAINED_GLASS, Material.MAGMA_BLOCK);
            Fx.crack(c.getLocation(), dir, dist, Material.MAGMA_BLOCK, flight); // trajectoire annoncée
            Kit.ring(c.getLocation().add(dir.clone().multiply(dist)), 3, Material.ORANGE_STAINED_GLASS, flight);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Fx.trail(c, Material.ORANGE_STAINED_GLASS, flight - 5);
                Kit.dashThrough(c, dir, dist, 11, 1.75, e -> { breath(c, e, dmg, hit); return false; }, () -> {
                    for (LivingEntity e : Kit.enemies(c, c.getLocation(), 4))
                        if (Kit.toward(c.getLocation(), e.getLocation()).dot(dir) > 0.7) breath(c, e, dmg, hit);
                    for (double r : new double[]{2, 4}) Fx.slash(c.getLocation().add(0, 0.8, 0), dir, r, 90, r < 3 ? Material.YELLOW_STAINED_GLASS : Material.ORANGE_STAINED_GLASS); // souffle
                    Fx.scatter(c.getLocation().add(dir.clone().multiply(2)), 2, Material.MAGMA_BLOCK, 12);
                    Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
                });
            });
        }
        private void breath(Player c, LivingEntity e, double dmg, Set<UUID> hit) {
            if (!hit.add(e.getUniqueId())) return;
            Kit.magic(c, e, dmg);
            Kit.fear(e, c.getLocation(), 15);
            Kit.slow(e, 0.99, 15);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("À 100 de fureur : vole en crachant du feu (%.0f dégâts magiques, effraie 0,75 s) et devient un dragon "
                            + "(+%.0f PV, sorts améliorés) tant qu'il reste de la fureur.", dmg(s), Kit.at(getLevel(), 150, 250, 350));
        }
    }
}
