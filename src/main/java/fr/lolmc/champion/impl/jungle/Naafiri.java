package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import fr.lolmc.util.VirtualHP;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Naafiri, valeurs du wiki LoL. */
public final class Naafiri extends BaseChampion {

    private static final int[] PACK_LEVELS = {9, 12, 15};

    // La meute s'agrandit
    private final List<Summon> pack = new ArrayList<>(), extras = new ArrayList<>();
    private boolean fillPack = true;            // meute complète au départ et à la réapparition
    private long nextPackAt = 0;
    private final Map<Summon, Integer> drive = new HashMap<>(); // attaques renforcées restantes
    private long driveUntil = 0;
    // Hallali
    private long huntUntil = 0, huntMax = 0;
    private double huntAD = 0;

    public Naafiri() {
        super("naafiri", "Naafiri", ChampionRole.JUNGLE,
                new ChampionStats(610, 55, 0, 28, 32, 0.663, 0, 340, 6.5, 6.25));
        getStats().setGrowthStats(105, 2, 4.2, 2.05, 0.021, 0.6);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.25, ResourceSystem.ResourceType.MANA, 400, 55, 7.5, 1);
    }

    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }

    // ── Meute ──

    private List<Summon> hounds() {
        List<Summon> l = new ArrayList<>();
        for (Summon s : pack) if (s.alive()) l.add(s);
        for (Summon s : extras) if (s.alive()) l.add(s);
        return l;
    }
    private double houndDamage(Player c) { return Kit.byLevel(c, 10, 20) + 0.04 * getStats().getBonusAD(); }

    private Summon hound(Player c, int life) {
        double res = Kit.byLevel(c, 0, 30.6);
        Location at = c.getLocation().add(Math.random() * 2 - 1, 0, Math.random() * 2 - 1);
        return Summon.of(c, Kit.free(at) ? at : c.getLocation(), Wolf.class, "Chien de meute")
                .hp(Kit.byLevel(c, 80, 301)).resist(res, res).scale(0.8).speed(1.5).life(life).aggro(8)
                .attack(houndDamage(c), getStats().getFinalAttackSpeed(), 1.9, DmgType.PHYSICAL)
                .onHit((pet, t) -> {
                    double base = houndDamage(c), extra = Kit.isMonster(t) ? base * 0.55 : 0;
                    int n = System.currentTimeMillis() < driveUntil ? drive.getOrDefault(pet, 0) : 0;
                    if (n > 0) {
                        drive.put(pet, n - 1);
                        extra += 0.30 * (base + extra) + Kit.byLevel(c, 13, 26) + 0.052 * getStats().getBonusAD();
                    }
                    if (extra > 0 && Kit.alive(t)) Kit.phys(c, t, extra);
                })
                .onEnd(drive::remove).spawn();
    }

    /** Un sort de Naafiri touche un champion ou un gros monstre : la meute revient plus vite. */
    private void abilityHit(LivingEntity e) {
        if (Kit.isChampion(e) || Kit.isMonster(e)) nextPackAt -= 4000;
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        pack.removeIf(s -> !s.alive()); extras.removeIf(s -> !s.alive());
        int cap = (int) Kit.byStep(c, PACK_LEVELS, 2, 3, 4, 5);
        long cd = (long) (1000 * Kit.byStep(c, new int[]{4, 7, 10, 13}, 30, 25, 20, 15, 10));
        if (fillPack) {
            fillPack = false;
            while (pack.size() < cap) pack.add(hound(c, 1_000_000));
            nextPackAt = now + cd;
        }
        if (pack.size() >= cap) nextPackAt = Math.max(nextPackAt, now + cd); // la recharge attend une place libre
        else if (now >= nextPackAt) { pack.add(hound(c, 1_000_000)); nextPackAt = now + cd; }
        for (Summon s : hounds()) s.setDamage(houndDamage(c));
        if (huntAD != 0 && now >= huntUntil) endHunt();
    }

    private void endHunt() {
        getStats().addBonusAD(-huntAD); huntAD = 0; huntUntil = 0;
        for (Summon s : new ArrayList<>(extras)) s.end();
        extras.clear();
    }

    @Override public void onAbilityCast(Player c, int slot) {
        if (System.currentTimeMillis() >= driveUntil) drive.clear();
        driveUntil = System.currentTimeMillis() + 3000;
        for (Summon s : hounds()) drive.merge(s, 1, (a, b) -> Math.min(3, a + b));
    }
    @Override public void onUnitKill(Player c, LivingEntity v) { nextPackAt -= 1000; }
    @Override public void onDeath(Player c, Player killer) {
        endHunt();
        for (Summon s : new ArrayList<>(pack)) s.end();
        pack.clear(); drive.clear();
        fillPack = true;
    }
    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        nextPackAt -= 1000;
        if (getAbility(4) instanceof R r) r.takedown(c);
    }

    class AA extends BasicAttackAbility {
        AA() { super("naafiri", Material.BONE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            for (Summon h : hounds()) h.focus(t); // la meute se jette sur sa proie
        }
    }

    /** Deux dagues côte à côte, lame vers l'avant. */
    private static List<Fx.Part> daggers(Material blade) {
        List<Fx.Part> l = new ArrayList<>();
        for (double x : new double[]{0.28, -0.28}) {
            l.add(new Fx.Part(blade, x, 0, 0.35, 0.16, 0.05, 1.0));
            l.add(new Fx.Part(Material.REDSTONE_BLOCK, x, 0, -0.2, 0.34, 0.1, 0.1));
            l.add(new Fx.Part(Material.POLISHED_BLACKSTONE, x, 0, -0.45, 0.1, 0.1, 0.4));
        }
        return l;
    }
    private static final List<Fx.Part> DAGGERS = daggers(Material.IRON_BLOCK), DAGGERS_RED = daggers(Material.RED_CONCRETE);
    /** Fait avancer un modèle comme un projectile droit ({@code speed} blocs/s) jusqu'à ce que {@code over[0]} soit vrai. */
    private static void fly(Fx.Model m, Location from, Vector dir, double range, double speed, boolean[] over) {
        Vector step = dir.clone().normalize().multiply(speed / 20);
        int n = (int) Math.ceil(range / speed * 20) + 1;
        Kit.repeat(0, 1, n, i -> {
            if (over[0] || i == n - 1) { m.remove(); return; }
            m.move(from.clone().add(step.clone().multiply(i + 1)));
        });
    }

    class Q extends BaseAbility {
        private final Map<UUID, Bleed> bleeds = new HashMap<>();
        private final Recast recast = new Recast();
        private long recastAt = 0;
        private final class Bleed { double left; BukkitTask task; List<Display> drop = new ArrayList<>(); }
        Q() {
            super("q_naafiri", "Dagues des Darkin", Material.IRON_SWORD, AbilitySlot.Q,
                    new double[]{9, 8.5, 8, 7.5, 7}, 9, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
            previewLine(9, 1);
        }
        private double hit(ChampionStats s) { return Kit.at(getLevel(), 35, 40, 45, 50, 55) + 0.20 * s.getBonusAD(); }
        private double bleed(ChampionStats s) { return Kit.at(getLevel(), 35, 60, 85, 110, 135) + 0.80 * s.getBonusAD(); }
        private double burst(ChampionStats s, double missing) {
            return Kit.at(getLevel(), 30, 42.5, 55, 67.5, 80) * (1 + missing) + 0.40 * s.getBonusAD() * (1 + 2.5 * missing);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (System.currentTimeMillis() < recastAt) { cancelCast(); return; }
                recast.close(); clearCostOverride();
                daggers(c, s, true);
                return;
            }
            daggers(c, s, false);
            recastAt = System.currentTimeMillis() + 500;
            deferCooldown(); overrideCost(0);
            recast.open(80, () -> { clearCostOverride(); triggerCooldown(c, s); });
        }
        private void daggers(Player c, ChampionStats s, boolean second) {
            double hit = hit(s), total = bleed(s), heal = Kit.at(getLevel(), 55, 70, 85, 100, 115) + 0.45 * s.getBonusAD();
            boolean[] healed = {false};
            Kit.sound(c, Sound.ENTITY_WITCH_THROW, 1f, 0.7f);
            Vector dir = c.getEyeLocation().getDirection();
            boolean[] over = {false};
            fly(Fx.model(c.getEyeLocation(), yaw(Kit.flat(dir)), 1, 14, second ? DAGGERS_RED : DAGGERS), c.getEyeLocation(), dir, 9, 17, over);
            Kit.shotFrom(c, c.getEyeLocation(), dir, 9, 0.5, 17, true, null, null, e -> {
                abilityHit(e);
                Bleed b = bleeds.get(e.getUniqueId());
                if (second && b != null) {
                    b.task.cancel(); Fx.clear(b.drop); bleeds.remove(e.getUniqueId());
                    Kit.phys(c, e, b.left + burst(s, 1 - Kit.hpRatio(e)));
                    if (!healed[0] && (Kit.isChampion(e) || Kit.isMonster(e))) { healed[0] = true; Kit.heal(c, c, heal); }
                    Fx.cut(e, Material.REDSTONE_BLOCK, 3);
                    Fx.explode(e.getLocation(), 1.1, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
                } else {
                    Fx.cut(e, Material.RED_STAINED_GLASS, 1);
                    Kit.phys(c, e, hit);
                    if (Kit.alive(e)) startBleed(c, e, total);
                }
                // Achève les sbires et petits monstres presque morts
                if (Kit.alive(e) && (Kit.isMinion(e) || Kit.isMonster(e) && !Kit.isEpic(e)) && Kit.hp(e) < Kit.byLevel(c, 30, 70))
                    Kit.pure(c, e, Kit.hp(e) * 5 + 50);
            }, (hits, end) -> over[0] = true);
        }
        private void startBleed(Player c, LivingEntity e, double total) {
            Bleed old = bleeds.remove(e.getUniqueId());
            if (old != null) { old.task.cancel(); Fx.clear(old.drop); }
            Bleed b = new Bleed();
            b.left = total;
            b.drop.addAll(Fx.itemOn(e, Material.REDSTONE, 2.6, 0.6, 100)); // saigne : la relance fera mal
            b.task = Kit.repeat(10, 10, 10, i -> {
                if (!Kit.alive(e) || !c.isOnline() || !Kit.hasChampion(c)) { b.task.cancel(); Fx.clear(b.drop); bleeds.remove(e.getUniqueId(), b); return; }
                b.left -= total / 10;
                if (i == 9) bleeds.remove(e.getUniqueId(), b);
                if (Kit.isEnemy(c, e)) Kit.phys(c, e, total / 10);
            });
            bleeds.put(e.getUniqueId(), b);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Dagues : %.0f dégâts physiques puis %.0f en 5 s. Relance : sur une cible qui saigne, inflige d'un coup le saignement restant plus %.0f à %.0f dégâts selon ses PV manquants, et soigne Naafiri.",
                    hit(s), bleed(s), burst(s, 0), burst(s, 1));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_naafiri", "Hallali", Material.GOAT_HORN, AbilitySlot.W,
                    new double[]{26, 24, 22, 20, 18}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 60;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double ms = Kit.at(getLevel(), 0.20, 0.225, 0.25, 0.275, 0.30);
            Kit.sound(c, Sound.ENTITY_WOLF_GROWL, 1.2f, 0.6f);
            Fx.wave(c.getLocation(), 2, Material.RED_STAINED_GLASS, 14); // hurlement : 0,75 s pendant lesquelles elle peut bouger
            Kit.repeat(0, 5, 3, i -> { if (Kit.alive(c)) Fx.rise(c, Material.BLACK_STAINED_GLASS, 6); });
            Kit.later(15, () -> { if (Kit.alive(c) && Kit.hasChampion(c)) hunt(c, s, ms); });
        }
        private void hunt(Player c, ChampionStats s, double ms) {
            if (huntAD != 0) endHunt();
            huntAD = s.getFinalAD() * 0.22;
            s.addBonusAD(huntAD);
            huntUntil = System.currentTimeMillis() + 5000;
            huntMax = 5000;
            Fx.explode(c.getLocation(), 2, Material.BLACK_STAINED_GLASS, Material.RED_STAINED_GLASS);
            Kit.sound(c, Sound.ENTITY_WOLF_GROWL, 1f, 0.4f);
            Kit.untargetable(c, 20); // la meute se fond dans l'ombre, puis reparaît près d'elle
            Kit.speed(c, ms, 100);
            for (Summon h : hounds()) Kit.untargetable(h.mob(), 18);
            Kit.later(18, () -> { if (Kit.alive(c)) for (Summon h : hounds()) h.mob().teleport(c.getLocation()); });
            Kit.later(20, () -> { if (Kit.alive(c) && huntAD != 0) Fx.wave(c.getLocation(), 1.8, Material.RED_STAINED_GLASS, 8); });
            Kit.later(25, () -> {
                if (!Kit.alive(c) || huntAD == 0) return;
                for (int i = 0; i < 2; i++) extras.add(hound(c, 400)); // retirés à la fin de la chasse
                Fx.rise(c, Material.REDSTONE_BLOCK, 8);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 0,75 s, chasse de 5 s : intouchable 1 s, +%.0f dégâts d'attaque, +%.1f%% de vitesse de déplacement et deux chiens supplémentaires.",
                    s.getFinalAD() * 0.22, Kit.at(getLevel(), 20, 22.5, 25, 27.5, 30));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_naafiri", "Éviscération", Material.WOLF_ARMOR, AbilitySlot.E,
                    new double[]{11, 10, 9, 8, 7}, 4.5, 0, DamageType.PHYSICAL);
            resourceCost = 40;
            previewLine(4.5, 1);
        }
        private double dash(ChampionStats s) { return Kit.at(getLevel(), 15, 25, 35, 45, 55) + 0.40 * s.getBonusAD(); }
        private double flurry(ChampionStats s) { return Kit.at(getLevel(), 60, 85, 110, 135, 160) + 0.80 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dash = dash(s), flurry = flurry(s);
            double dist = Math.clamp(Kit.flatDistance(c.getLocation(), Kit.ground(c, 4.5)), 2.5, 4.5);
            for (Summon h : hounds()) Kit.untargetable(h.mob(), 10);
            Fx.trail(c, Material.RED_STAINED_GLASS, (int) Math.ceil(dist / 9 * 20));
            Kit.dashThrough(c, Kit.facing(c), dist, 9, 0.5, e -> { abilityHit(e); Kit.phys(c, e, dash); Fx.cut(e, Material.REDSTONE_BLOCK, 1); return false; }, () -> {
                if (!Kit.alive(c)) return;
                // Tourbillon de lames sur tout le rayon de l'explosion
                Fx.slash(c.getLocation().add(0, 0.7, 0), Kit.facing(c), 2.3, 360, Material.RED_STAINED_GLASS);
                Fx.slash(c.getLocation().add(0, 1.3, 0), Kit.facing(c).multiply(-1), 1.7, 200, Material.IRON_BLOCK);
                Fx.scatter(c.getLocation(), 2.3, Material.REDSTONE_BLOCK, 8);
                for (var e : Kit.enemies(c, c.getLocation(), 2.3)) { abilityHit(e); Kit.phys(c, e, flurry); }
                for (Summon h : hounds()) { h.mob().teleport(c.getLocation()); VirtualHP.healFull(h.mob()); }
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée : %.0f dégâts physiques aux ennemis traversés, puis %.0f autour du point d'arrivée. La meute la suit et retrouve tous ses PV.", dash(s), flurry(s));
        }
    }

    class R extends BaseAbility {
        private long castAt = 0, readyAt = 0;
        private boolean first = false, free = false;
        private BukkitTask window;
        R() {
            super("r_naafiri", "Appel de la meute", Material.WOLF_SPAWN_EGG, AbilitySlot.R,
                    new double[]{110, 95, 80}, 9, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 125, 200, 275) + s.getBonusAD(); }

        /** Élimination dans les 7 s : une relance gratuite pendant 12 s. */
        void takedown(Player c) {
            long now = System.currentTimeMillis();
            if (!first || now > castAt + 7000) return;
            first = false; free = true;
            readyAt = now + (long) (getRemainingCooldown(c) * 1000);
            resetCooldown(c); overrideCost(0);
            for (Player p : Kit.enemyChampions(c, c.getLocation(), 21)) Kit.reveal(c, p, 80);
            Kit.msg(c, "🐺 Appel de la meute à nouveau disponible !", NamedTextColor.GOLD);
            window = Kit.later(240, () -> { if (free) { free = false; restore(c); } });
        }
        private void restore(Player c) {
            clearCostOverride();
            triggerCooldown(c, getStats());
            reduceCooldown(c, getRemainingCooldown(c) - Math.max(0, readyAt - System.currentTimeMillis()) / 1000.0);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player target = Kit.aimedChampion(c, 9.65);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            if (free) {
                free = false;
                if (window != null) window.cancel();
                deferCooldown(); restore(c);
                Kit.shield(c, c, Kit.at(getLevel(), 100, 150, 200) + 1.5 * s.getBonusAD(), 60);
            } else { first = true; castAt = System.currentTimeMillis(); }
            double dmg = dmg(s), each = Kit.at(getLevel(), 12.5, 20, 27.5) + 0.10 * s.getBonusAD();
            if (huntAD != 0) huntUntil = Math.min(huntUntil + 1750, System.currentTimeMillis() + huntMax);
            Kit.reveal(c, target, 60);
            Kit.sound(c, Sound.ENTITY_WOLF_GROWL, 1.5f, 0.5f);
            List<Display> aim = new ArrayList<>(Fx.itemOn(target, Material.REDSTONE_TORCH, 2.8, 0.9, 40)); // proie désignée
            aim.addAll(Fx.ringOn(target, 1.1, Material.RED_STAINED_GLASS, 40));
            Fx.link(c, target, Material.RED_STAINED_GLASS, 0.1, 15);
            Fx.rise(c, Material.BLACK_STAINED_GLASS, 10);
            Kit.channel(c, 15, 5, true, null, done -> { // 0,75 s immobile
                if (!done || !Kit.alive(target)) { Fx.clear(aim); return; }
                for (Summon h : hounds()) h.focus(target);
                Fx.Model beast = beast(c);
                beast.ride(c, 1, 16);
                Kit.later(20, () -> Fx.clear(aim));
                Kit.dashTo(c, target, 18, () -> {
                    int n = hounds().size();
                    abilityHit(target);
                    Kit.phys(c, target, dmg + n * each);
                    beast.remove(); Fx.clear(aim);
                    jaws(target.getLocation(), yaw(Kit.facing(c)));
                    Fx.cut(target, Material.REDSTONE_BLOCK, 3);
                    Kit.sound(c, Sound.ENTITY_WOLF_GROWL, 1.2f, 1.4f);
                    if (Kit.alive(target)) Kit.slow(target, 0.99, 5);
                    for (Summon h : hounds()) h.mob().teleport(target.getLocation());
                });
            });
        }
        /** Molosse d'ombre qui court avec Naafiri pendant la ruée. */
        private static Fx.Model beast(Player c) {
            Material k = Material.BLACK_CONCRETE, r = Material.RED_CONCRETE;
            return Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 60, List.of(
                    new Fx.Part(Material.BLACK_STAINED_GLASS, 0, 1.1, -0.4, 1.1, 1.0, 2.4), new Fx.Part(k, 0, 1.5, 1.3, 0.8, 0.75, 0.8), new Fx.Part(k, 0, 1.35, 1.95, 0.45, 0.35, 0.7),
                    new Fx.Part(k, 0.28, 2.05, 1.15, 0.2, 0.5, 0.15), new Fx.Part(k, -0.28, 2.05, 1.15, 0.2, 0.5, 0.15),
                    new Fx.Part(r, 0.25, 1.65, 1.71, 0.18, 0.12, 0.06), new Fx.Part(r, -0.25, 1.65, 1.71, 0.18, 0.12, 0.06),
                    new Fx.Part(k, 0.4, 0.4, 0.8, 0.22, 0.9, 0.22, -0.6), new Fx.Part(k, -0.4, 0.4, 0.8, 0.22, 0.9, 0.22, -0.6),
                    new Fx.Part(k, 0.4, 0.4, -1.4, 0.22, 0.9, 0.22, 0.6), new Fx.Part(k, -0.4, 0.4, -1.4, 0.22, 0.9, 0.22, 0.6),
                    new Fx.Part(r, 0, 1.6, -1.9, 0.2, 0.2, 1.0, 0.4)));
        }
        /** Mâchoires qui se referment sur la proie. */
        private static void jaws(Location at, double yaw) {
            for (int side = 0; side < 2; side++) {
                double y = yaw + 180 * side;
                Fx.Model m = Fx.model(at, y, 1, 14, List.of(
                        new Fx.Part(Material.RED_CONCRETE, 0, 1.0, -1.1, 1.7, 0.3, 0.3), new Fx.Part(Material.BONE_BLOCK, 0.6, 1.0, -0.75, 0.25, 0.25, 0.6),
                        new Fx.Part(Material.BONE_BLOCK, 0, 1.0, -0.75, 0.25, 0.25, 0.8), new Fx.Part(Material.BONE_BLOCK, -0.6, 1.0, -0.75, 0.25, 0.25, 0.6)));
                Kit.later(1, () -> m.pose(y, 0, 0.45, 4));
                Kit.later(8, () -> m.pose(y, 0, 0.02, 4));
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 0,75 s immobile, la meute fond sur un champion : %.0f dégâts physiques, plus %.0f par chien, et ralentit de 99%% (0,25 s). Une élimination dans les 7 s permet une relance gratuite avec un bouclier.",
                    dmg(s), Kit.at(getLevel(), 12.5, 20, 27.5) + 0.10 * s.getBonusAD());
        }
    }
}
