package fr.lolmc.champion.impl.top;

import java.util.List;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Urgot, valeurs du wiki LoL. */
public final class Urgot extends BaseChampion {

    // Passif Flammes purificatrices : six canons, un par secteur de 60°, chacun avec sa recharge
    private final long[] legReadyAt = new long[6];

    // W Géhenne : tir automatique tant que le sort est actif
    private boolean purging = false;
    private long purgeStart, purgeBlockedUntil;
    private double shots, slowResist;
    private int bullets;
    private LivingEntity mark;
    private long markUntil;
    private Fx.Model gun;

    /** Mitrailleuse montée sur le bras droit pendant Géhenne. */
    private static final List<Fx.Part> GUN = List.of(new Fx.Part(Material.POLISHED_BLACKSTONE, 0.7, 1.1, 0.3, 0.4, 0.4, 0.9),
            new Fx.Part(Material.IRON_BLOCK, 0.6, 1.18, 1.1, 0.12, 0.12, 0.9), new Fx.Part(Material.IRON_BLOCK, 0.8, 1.18, 1.1, 0.12, 0.12, 0.9),
            new Fx.Part(Material.IRON_BLOCK, 0.7, 1.02, 1.1, 0.12, 0.12, 0.9), new Fx.Part(Material.LIME_STAINED_GLASS, 0.7, 1.4, 0.2, 0.25, 0.25, 0.5));
    /** Bidon chimique de la torpille. */
    private static final List<Fx.Part> CANISTER = List.of(new Fx.Part(Material.LIME_CONCRETE, 0, 0, 0, 0.45, 0.45, 0.8),
            new Fx.Part(Material.POLISHED_BLACKSTONE, 0, 0, 0.45, 0.55, 0.55, 0.15), new Fx.Part(Material.POLISHED_BLACKSTONE, 0, 0, -0.45, 0.55, 0.55, 0.15));
    /** Foreuse chimtech : tête conique en étages, moteur et réservoirs. */
    private static final List<Fx.Part> DRILL = List.of(new Fx.Part(Material.IRON_BLOCK, 0, 0, 1.15, 0.12, 0.12, 0.4), new Fx.Part(Material.IRON_BLOCK, 0, 0, 0.85, 0.28, 0.28, 0.3),
            new Fx.Part(Material.POLISHED_BLACKSTONE, 0, 0, 0.55, 0.48, 0.48, 0.3), new Fx.Part(Material.IRON_BLOCK, 0, 0, 0.25, 0.68, 0.68, 0.3),
            new Fx.Part(Material.RED_CONCRETE, 0, 0, -0.2, 0.5, 0.5, 0.6), new Fx.Part(Material.LIME_STAINED_GLASS, 0.35, 0, -0.3, 0.2, 0.3, 0.6),
            new Fx.Part(Material.LIME_STAINED_GLASS, -0.35, 0, -0.3, 0.2, 0.3, 0.6));

    /** Modèle qui vole en ligne droite avec son projectile, jusqu'à la portée ou jusqu'à {@code done[0]}. */
    private static void fly(Location from, Vector dir, double speed, double range, boolean[] done, List<Fx.Part> parts) {
        if (dir.lengthSquared() < 1e-9) return;
        Vector d = dir.clone().normalize();
        Location at = from.clone().setDirection(d);
        double step = speed / 20;
        int n = (int) Math.ceil(range / step);
        Fx.Model m = Fx.model(from, at.getYaw(), 1, n + 5, parts);
        m.pose(at.getYaw(), at.getPitch(), 1, 1);
        Kit.repeat(0, 1, n + 1, i -> {
            if (done[0] || i >= n) { m.remove(); return; }
            m.move(from.clone().add(d.clone().multiply(Math.min(range, (i + 1) * step))));
        });
    }

    public Urgot() {
        super("urgot", "Urgot", ChampionRole.TOP,
                new ChampionStats(655, 63, 0, 36, 32, 0.625, 0, 330, 3.5, 7.5));
        getStats().setGrowthStats(102, 4, 5, 2.05, 0.0375, 0.7);
        setLolAttackRange(350);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.MANA, 340, 45, 7.25, 0.8);
    }

    /** Les autres sorts marquent un champion 5 s : Géhenne le vise en priorité. */
    private void mark(LivingEntity t) {
        if (!Kit.isChampion(t)) return;
        mark = t; markUntil = System.currentTimeMillis() + 5000;
    }

    /** Le canon tourné vers la cible tire un cône de feu s'il est prêt. */
    private void legs(Player c, LivingEntity t) {
        Vector dir = Kit.toward(c.getLocation(), t.getLocation());
        int leg = (int) Math.floor((Math.toDegrees(Math.atan2(dir.getZ(), dir.getX())) + 360) % 360 / 60) % 6;
        long now = System.currentTimeMillis();
        if (now < legReadyAt[leg]) return;
        legReadyAt[leg] = now + (long) (1000 * Kit.byStep(c, new int[]{6, 9, 11, 13}, 30, 20, 10, 5, 2.5));
        double flat = Kit.byLevel(c, 0.40, 1.00) * getStats().getFinalAD(), pct = Kit.byLevel(c, 0.02, 0.06), cap = Kit.byLevel(c, 100, 360);
        for (int a = -24; a <= 24; a += 12) // cône de feu craché par le genou
            Fx.thrust(c.getLocation().add(0, 0.6, 0), dir.clone().rotateAroundY(Math.toRadians(a)), 7, 0.9, a % 24 == 0 ? Material.ORANGE_STAINED_GLASS : Material.YELLOW_STAINED_GLASS);
        Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.5f);
        for (var e : Kit.enemies(c, c.getLocation(), 7.3)) {
            if (!e.equals(t) && Kit.toward(c.getLocation(), e.getLocation()).dot(dir) < 0.866) continue;
            double part = pct * Kit.maxHp(e);
            Kit.phys(c, e, flat + (Kit.isMonster(e) ? Math.min(cap, part) : part));
        }
    }

    // ── Géhenne ──

    private void startPurge(Player c) {
        purging = true;
        purgeStart = System.currentTimeMillis();
        shots = 1;
        getStats().addBonusMoveSpeed(-125);
        double before = getStats().getFinalSlowResist();
        getStats().addSlowResist(0.40);
        slowResist = getStats().getFinalSlowResist() - before;
        Kit.sound(c, Sound.BLOCK_PISTON_EXTEND, 1f, 0.6f);
    }
    private void stopPurge() {
        if (!purging) return;
        purging = false;
        if (gun != null) { gun.remove(); gun = null; }
        getStats().addBonusMoveSpeed(125);
        getStats().addSlowResist(-slowResist);
        ((W) getAbility(2)).free(false);
    }
    @Override public void onDeath(Player self, Player killer) {
        if (purging) getAbility(2).triggerCooldown(self, getStats());
        stopPurge();
    }

    @Override public void onTick(Player self) {
        if (!purging) return;
        long now = System.currentTimeMillis();
        if (Kit.rank(self, 2) < 5 && now - purgeStart >= 4000) {
            stopPurge();
            getAbility(2).triggerCooldown(self, getStats());
            return;
        }
        if (gun == null || !gun.alive()) { // recréée tant que le sort dure
            gun = Fx.model(self.getLocation(), self.getLocation().getYaw(), 1, 202, GUN);
            gun.ride(self, 1, 200);
        }
        Kit.disarm(self, 8); // les tirs automatiques remplacent les attaques
        Kit.msg(self, "🔥 Géhenne", NamedTextColor.GOLD);
        shots = Math.min(1.75, shots + 0.75); // 3 tirs par seconde
        if (shots < 1 || now < purgeBlockedUntil || Kit.impaired(self) && !fr.lolmc.LolPlugin.getInstance().getCCManager().canAutoAttack(self.getUniqueId())) return;
        LivingEntity best = null; double bestD = 1e9;
        for (var e : Kit.enemies(self, self.getLocation(), 5.7)) {
            if (e instanceof Player p && !self.canSee(p)) continue;
            double d = e.equals(mark) && now < markUntil ? -1 : e.getLocation().distance(self.getLocation());
            if (d < bestD) { best = e; bestD = d; }
        }
        if (best == null) return;
        shots -= 1;
        LivingEntity t = best;
        double dmg = 12 + Kit.at(Kit.rank(self, 2), 0.20, 0.235, 0.27, 0.305, 0.34) * getStats().getFinalAD();
        boolean onHit = ++bullets % 2 == 0; // effets à l'impact à 50 % : un tir sur deux
        Kit.homing(self, t, 25, Material.GOLD_NUGGET, () -> {
            if (!Kit.alive(t) || !Kit.hasChampion(self)) return;
            Kit.phys(self, t, Kit.isChampion(t) ? dmg : Math.max(50, dmg));
            if (Kit.alive(t)) legs(self, t);
            if (onHit) Kit.onHitEffects(self, t);
        });
        Kit.sound(self, Sound.ENTITY_BLAZE_SHOOT, 0.35f, 1.9f);
    }

    class AA extends BasicAttackAbility {
        AA() { super("urgot", Material.IRON_NUGGET, 4.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { legs(c, t); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_urgot", "Torpille corrosive", Material.FIRE_CHARGE, AbilitySlot.Q,
                    new double[]{10, 9.5, 9, 8.5, 8}, 8, 2.1, DamageType.PHYSICAL);
            resourceCost = 70;
            previewCircle(8, 2.1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 25, 70, 115, 160, 205) + 0.70 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.45, 0.50, 0.55, 0.60, 0.65);
            Location at = Kit.ground(c, 8), from = c.getEyeLocation();
            Kit.blast(c, at, 2.1, 16, Material.LIME_STAINED_GLASS, l -> {
                Fx.sphere(at.clone().add(0, 0.6, 0), 1.4, Material.GREEN_STAINED_GLASS, 10);
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.2f);
                l.forEach(e -> { Kit.phys(c, e, dmg); Kit.slow(e, slow, 25); mark(e); });
            });
            // Le bidon vole en cloche, touche le sol à 0,5 s et explose 0,3 s plus tard
            Fx.Model can = Fx.model(from, from.getYaw(), 1, 18, CANISTER);
            Vector path = at.clone().add(0, 0.3, 0).toVector().subtract(from.toVector());
            Kit.repeat(0, 1, 17, i -> {
                if (i >= 16) { can.remove(); return; }
                double p = Math.min(1, (i + 1) / 10.0);
                can.move(from.clone().add(path.clone().multiply(p)).add(0, Math.sin(Math.PI * p) * 2, 0));
                if (i == 0) can.pose(from.getYaw(), 70, 1, 9);
            });
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Torpille : %.0f dégâts physiques et ralentissement de %.0f%% (1,25 s).",
                    dmg(s), Kit.at(getLevel(), 45, 50, 55, 60, 65));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_urgot", "Géhenne", Material.BLAZE_ROD, AbilitySlot.W,
                    new double[]{12, 9, 6, 3, 0}, 4.9, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{40, 30, 20, 10, 0};
        }
        void free(boolean on) { if (on) overrideCost(0); else clearCostOverride(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (purging) {
                if (System.currentTimeMillis() - purgeStart < 500) { cancelCast(); return; }
                stopPurge(); // la recharge part ici
                return;
            }
            deferCooldown();
            startPurge(c);
            free(true);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tire 3 fois par seconde sur l'ennemi le plus proche (marqué en priorité) : %.0f dégâts physiques par tir. Urgot est ralenti. %s "
                    + "Relance : arrêt.", 12 + Kit.at(getLevel(), 0.20, 0.235, 0.27, 0.305, 0.34) * s.getFinalAD(),
                    getLevel() >= 5 ? "Durée illimitée." : "Dure 4 s.");
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_urgot", "Mépris", Material.SHIELD, AbilitySlot.E,
                    new double[]{16, 15.5, 15, 14.5, 14}, 4.75, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
            previewLine(4.75, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 90, 120, 150, 180, 210) + s.getBonusAD(); }
        private double shield(ChampionStats s) {
            return Kit.at(getLevel(), 55, 75, 95, 115, 135) + 1.35 * s.getBonusAD() + 0.135 * s.getBonusHP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (Kit.immobilized(c)) { cancelCast(); return; }
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            purgeBlockedUntil = System.currentTimeMillis() + 1250;
            Kit.shield(c, c, shield(s), 80);
            Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.6f);
            Kit.slow(c, 0.95, 9);
            Fx.shield(c, Material.ORANGE_STAINED_GLASS, 80);
            Fx.beam(c.getLocation().add(0, 0.15, 0), dir, 4.5, 0.5, Material.RED_STAINED_GLASS, null, 9); // couloir de la charge
            Kit.later(9, () -> {
                if (!Kit.alive(c) || Kit.immobilized(c)) return;
                Fx.trail(c, Material.LIME_STAINED_GLASS, 6);
                Kit.dashThrough(c, dir, 4.5, 12 + s.getFinalMovementSpeed() / 100, 1, e -> {
                    Kit.phys(c, e, dmg);
                    mark(e);
                    Fx.scatter(e.getLocation(), 1.2, Material.POLISHED_BLACKSTONE, 6);
                    if (!Kit.alive(e)) return Kit.isChampion(e);
                    if (Kit.isChampion(e)) { // saisi puis jeté derrière Urgot
                        Kit.stun(e, 30);
                        Fx.cut(e, Material.IRON_BLOCK, 3);
                        Kit.later(5, () -> { if (Kit.alive(e)) Kit.push(e, dir.clone().multiply(-1), 2.5, 12, null); });
                        return true;
                    }
                    Kit.stun(e, 20);
                    Vector side = dir.clone().rotateAroundY(Math.PI / 2);
                    if (side.dot(Kit.toward(c.getLocation(), e.getLocation())) < 0) side.multiply(-1);
                    Kit.push(e, side, 1.5, 12, null);
                    return false;
                }, null);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f (4 s) puis charge : %.0f dégâts physiques et étourdissement de 1 s. Le premier champion est étourdi 1,5 s et jeté derrière Urgot.",
                    shield(s), dmg(s));
        }
    }

    class R extends BaseAbility {
        private final Recast recast = new Recast();
        private LivingEntity victim;
        private Fx.Model drill; // foreuse plantée dans la cible
        private void unhook() { if (drill != null) { drill.remove(); drill = null; } }
        R() {
            super("r_urgot", "Règne de la terreur", Material.TRIDENT, AbilitySlot.R,
                    new double[]{100, 85, 70}, 25, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(25, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 225, 350) + 0.50 * s.getBonusAD(); }
        private boolean ready() { return Kit.alive(victim) && Kit.hpRatio(victim) < 0.25; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (!ready()) { cancelCast(); Kit.msg(c, "La cible doit être sous 25 % de ses PV", NamedTextColor.GRAY); return; }
                recast.close(); clearCostOverride();
                execute(c, victim);
                return; // la recharge part ici
            }
            deferCooldown();
            triggerCooldown(c, s); // rendue si la foreuse accroche un champion
            double dmg = dmg(s);
            purgeBlockedUntil = System.currentTimeMillis() + 800;
            Kit.slow(c, 0.95, 10);
            Vector dir = c.getEyeLocation().getDirection(); // direction fixée au lancer
            Fx.beam(c.getEyeLocation().subtract(0, 0.5, 0), dir, 25, 0.16, Material.RED_STAINED_GLASS, null, 10);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                boolean[] done = {false};
                fly(c.getEyeLocation(), dir, 32, 25, done, DRILL);
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1.2f, 0.6f);
                Kit.shotFrom(c, c.getEyeLocation(), dir, 25, 0.8, 32, false, null, Kit::isChampion, e -> {
                    Kit.phys(c, e, dmg);
                    mark(e);
                    if (!Kit.alive(e)) return;
                    victim = e;
                    unhook();
                    Location eye = e.getLocation().add(0, 1.1, 0);
                    Location hook = eye.clone().setDirection(dir);
                    Fx.Model stuck = drill = Fx.model(eye, hook.getYaw(), 0.8, 115, DRILL);
                    Kit.reveal(c, e, 80);
                    resetCooldown(c); overrideCost(0);
                    recast.open(80, () -> { // sous le seuil à la fin : exécution automatique
                        clearCostOverride(); triggerCooldown(c, s);
                        if (Kit.alive(c) && ready()) execute(c, e); else unhook();
                    });
                    Kit.repeat(0, 1, 114, i -> { // la foreuse et sa chaîne suivent la cible jusqu'à la fin
                        if (!Kit.alive(e) || !Kit.alive(c)) { stuck.remove(); return; }
                        if (!stuck.alive()) return;
                        stuck.move(e.getLocation().add(0, 1.1, 0));
                        if (i % 5 == 0 && c.getWorld().equals(e.getWorld())) Fx.link(c, e, Material.POLISHED_BLACKSTONE, 0.14, 6);
                    });
                    Kit.repeat(0, 5, 16, i -> {
                        if (!recast.active() || !Kit.alive(e)) return;
                        Kit.slow(e, 0.75 * (1 - Kit.hpRatio(e)), 6);
                        if (ready()) Kit.msg(c, "☠ Relance Règne de la terreur pour exécuter !", NamedTextColor.RED);
                    });
                }, null);
            });
        }
        /** Treuil de 1,5 s puis exécution ; les ennemis proches fuient de terreur. */
        private void execute(Player c, LivingEntity e) {
            purgeBlockedUntil = System.currentTimeMillis() + 1500;
            Kit.untargetable(e, 28);
            Kit.sound(c, Sound.BLOCK_PISTON_CONTRACT, 1.2f, 0.5f); // personne ne peut voler l'exécution
            Kit.repeat(0, 1, 30, i -> {
                if (!Kit.alive(c) || !Kit.alive(e) || !c.getWorld().equals(e.getWorld())) return;
                Location a = c.getLocation(), b = e.getLocation();
                double d = Kit.flatDistance(a, b);
                if (i % 5 == 0) Kit.stun(e, 8);
                if (i % 10 == 0) Fx.scatter(b, 1, Material.REDSTONE_BLOCK, 5);
                if (d > 1.6) {
                    Location next = b.clone().add(Kit.toward(b, a).multiply(Math.min(d - 1.5, Math.max(0.2, (d - 1.5) / (30 - i)))));
                    next.setY(b.getY() + (a.getY() - b.getY()) / (30 - i));
                    if (Kit.free(next)) e.teleport(next);
                }
            });
            Kit.later(30, () -> {
                unhook();
                if (!Kit.alive(c) || !Kit.alive(e)) return;
                double shield = e instanceof Player p && Kit.hasChampion(p) ? Kit.stats(p).getShield() : 0;
                Kit.pure(c, e, (Kit.maxHp(e) + shield) * 3);
                Kit.sound(c, Sound.ENTITY_WITHER_BREAK_BLOCK, 1f, 0.7f);
                Fx.explode(c.getLocation(), 2.5, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
                Fx.wave(c.getLocation(), 6, Material.BLACK_STAINED_GLASS, 12); // portée de la terreur
                for (var o : Kit.enemies(c, c.getLocation(), 6)) {
                    if (o.equals(e)) continue;
                    Kit.fear(o, c.getLocation(), 30);
                    Kit.slow(o, 0.75, 30);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Foreuse : %.0f dégâts physiques au premier champion, accroché 4 s et ralenti jusqu'à 75%% selon ses PV manquants. "
                    + "Sous 25%% de ses PV, relance pour l'exécuter et effrayer les ennemis proches (1,5 s).", dmg(s));
        }
    }
}
