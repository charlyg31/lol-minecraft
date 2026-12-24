package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.game.MinionManager;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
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

/** Sion, valeurs du wiki LoL. */
public final class Sion extends BaseChampion {

    // Passif Gloire posthume : réanimé, il perd ses PV de plus en plus vite
    private boolean undead = false, decaying = false;
    private int decayTicks = 0;
    private double asMult = 1;
    private Player killer;
    private BaseAbility[] living; // sorts normaux, rendus à la fin du passif

    public Sion() {
        super("sion", "Sion", ChampionRole.TOP,
                new ChampionStats(655, 68, 0, 36, 32, 0.679, 0, 345, 1.75, 9));
        getStats().setGrowthStats(95, 4, 4.2, 2.05, 0.013, 0.8);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 400, 52, 8, 0.6);
    }

    /** Hache géante : manche vers l'avant, tranchant au bout. */
    private static final List<Fx.Part> AXE = List.of(
            new Fx.Part(Material.DARK_OAK_PLANKS, 0, 0, 1.6, 0.18, 0.18, 3.4),
            new Fx.Part(Material.NETHERITE_BLOCK, 0, 0, 3.1, 0.3, 0.7, 0.8),
            new Fx.Part(Material.IRON_BLOCK, 0, -0.75, 3.1, 0.14, 0.9, 1.5),
            new Fx.Part(Material.REDSTONE_BLOCK, 0, -1.2, 3.1, 0.08, 0.2, 1.8),
            new Fx.Part(Material.IRON_BLOCK, 0, 0.6, 3.1, 0.14, 0.6, 0.5));
    /** Onde du cri : trois arcs en chevron. */
    private static final List<Fx.Part> ROAR = List.of(
            new Fx.Part(Material.REDSTONE_BLOCK, 0, 0, 0.4, 0.7, 0.8, 0.15),
            new Fx.Part(Material.RED_STAINED_GLASS, 0.55, 0, 0.1, 0.5, 1.0, 0.15), new Fx.Part(Material.RED_STAINED_GLASS, -0.55, 0, 0.1, 0.5, 1.0, 0.15),
            new Fx.Part(Material.RED_STAINED_GLASS, 0, 0, -0.4, 0.6, 0.7, 0.12),
            new Fx.Part(Material.RED_STAINED_GLASS, 0.5, 0, -0.7, 0.4, 0.8, 0.12), new Fx.Part(Material.RED_STAINED_GLASS, -0.5, 0, -0.7, 0.4, 0.8, 0.12));
    /** Bélier de la charge : plaque et cornes basses, pour ne pas lui boucher la vue. */
    private static final List<Fx.Part> RAM = List.of(
            new Fx.Part(Material.NETHERITE_BLOCK, 0, 0.55, 0.9, 1.7, 0.7, 0.3, -0.3),
            new Fx.Part(Material.REDSTONE_BLOCK, 0, 0.55, 1.08, 0.5, 0.4, 0.15, -0.3),
            new Fx.Part(Material.BONE_BLOCK, 0.75, 0.8, 1.35, 0.2, 0.2, 0.9, -0.4), new Fx.Part(Material.BONE_BLOCK, -0.75, 0.8, 1.35, 0.2, 0.2, 0.9, -0.4),
            new Fx.Part(Material.RED_STAINED_GLASS, 0.8, 0.8, -0.5, 0.15, 0.5, 1.6), new Fx.Part(Material.RED_STAINED_GLASS, -0.8, 0.8, -0.5, 0.15, 0.5, 1.6),
            new Fx.Part(Material.RED_STAINED_GLASS, 0, 0.15, -0.9, 0.9, 0.12, 2.0));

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

    // ── Passif ──

    @Override public boolean preventDeath(Player c, Player by) {
        if (undead) return false;
        undead = true; decaying = false; decayTicks = 0; killer = by;
        getHPSystem().setCurrentHP(1);
        Kit.untargetable(c, 30);
        Kit.cleanse(c);
        Kit.stun(c, 30);
        living = getAbilities().clone();
        Surge surge = new Surge();
        for (int i = 1; i <= 4; i++) { setAbility(i, surge); refreshSlot(c, i); }
        getStats().addBonusLifeSteal(1);
        Kit.msg(c, "💀 Gloire posthume !", NamedTextColor.DARK_RED);
        Fx.pillar(c.getLocation(), 1.6, 5, Material.RED_STAINED_GLASS, 30);
        Fx.crack(c.getLocation(), Kit.facing(c), 3, Material.REDSTONE_BLOCK, 24);
        Fx.crack(c.getLocation(), Kit.facing(c).multiply(-1), 3, Material.REDSTONE_BLOCK, 24);
        Kit.sound(c, Sound.ENTITY_WITHER_SPAWN, 0.7f, 0.7f);
        Kit.later(30, () -> {
            if (!undead || !Kit.alive(c)) return;
            getHPSystem().setCurrentHP(getHPSystem().getMaxHP());
            decaying = true;
            Fx.explode(c.getLocation(), 2, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
        });
        return true;
    }

    @Override public void onTick(Player c) {
        if (living == null && getAbility(2) instanceof W w) w.checkBroken(c);
        if (!decaying) return;
        if (decayTicks % 6 == 0) Fx.rise(c, Material.REDSTONE_BLOCK, 4); // il se consume
        // Vitesse d'attaque fixée à 1,75
        double as = getStats().getFinalAttackSpeed();
        if (Math.abs(as - 1.75) > 0.01) { getStats().multiplyAS(1.75 / as); asMult *= 1.75 / as; }
        double base = Kit.byLevel(c, 2, 19), hp = getHPSystem().getCurrentHP();
        double loss = base * (1 + 0.70 * decayTicks++);
        if (loss < hp && decayTicks < 240) { getHPSystem().setCurrentHP(hp - loss); return; }
        getHPSystem().setCurrentHP(1);
        getStats().clearShields();
        DamageUtil.damage(killer != null && killer.isOnline() ? killer : null, c, 50, false, DamageUtil.Type.TRUE);
    }

    @Override public void onDeath(Player c, Player by) {
        if (!undead) return;
        undead = decaying = false;
        killer = null;
        getStats().multiplyAS(1 / asMult);
        asMult = 1;
        getStats().addBonusLifeSteal(-1);
        for (int i = 1; i <= 4; i++) { setAbility(i, living[i]); refreshSlot(c, i); }
        living = null;
    }

    // ── Feu intérieur : PV permanents ──

    private void gainHP(Player c, double hp) { if (Kit.rank(c, 2) > 0) getStats().addBonusHP(hp); }
    @Override public void onUnitKill(Player c, LivingEntity v) {
        String type = MinionManager.getMinionTypeTag(v);
        boolean large = "cannon".equals(type) || "super".equals(type) || Kit.isMonster(v) && Kit.maxHp(v) >= 1000;
        gainHP(c, large ? 15 : 4);
    }
    @Override public void onTakedown(Player c, Player victim, boolean kill) { gainHP(c, 15); }

    class AA extends BasicAttackAbility {
        AA() { super("sion", Material.NETHERITE_AXE, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!decaying) return;
            double bonus = 0.10 * Kit.maxHp(t);
            Kit.phys(c, t, Kit.isChampion(t) ? bonus : Math.min(75, bonus));
            Fx.cut(t, Material.RED_STAINED_GLASS, 2);
        }
    }

    /** Ruée mortelle : remplace tous les sorts pendant Gloire posthume. */
    class Surge extends BaseAbility {
        Surge() {
            super("q2_sion", "Ruée mortelle", Material.WITHER_SKELETON_SKULL, AbilitySlot.Q,
                    new double[]{100}, 0, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.speedDecaying(c, 0.67, 48);
            Fx.trail(c, Material.RED_STAINED_GLASS, 48);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Gloire posthume : +67% de vitesse de déplacement, qui décroît sur 2,4 s.";
        }
    }

    class Q extends BaseAbility {
        private BukkitTask charge;
        private long start;
        private Location from;
        private Vector dir;
        private Fx.Model axe;
        private final List<Fx.Model> cone = new ArrayList<>(); // zone annoncée au sol, qui s'allonge
        Q() {
            super("q_sion", "Fracas meurtrier", Material.NETHERITE_AXE, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 8.5, 0, DamageType.PHYSICAL);
            resourceCost = 45;
            previewLine(8.5, 3.4);
        }
        private double min(ChampionStats s) {
            return Kit.at(getLevel(), 30, 45, 60, 75, 90) + Kit.at(getLevel(), 0.4, 0.5, 0.6, 0.7, 0.8) * s.getFinalAD();
        }
        private double max(ChampionStats s) {
            return Kit.at(getLevel(), 90, 155, 220, 285, 350) + Kit.at(getLevel(), 1.2, 1.5, 1.8, 2.1, 2.4) * s.getFinalAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (charge != null) { charge.cancel(); release(c, s); return; }
            start = System.currentTimeMillis();
            from = c.getLocation().clone();
            dir = Kit.facing(c);
            overrideCost(0);
            float yaw = c.getLocation().getYaw();
            axe = Fx.model(from.clone().add(0, 1.6, 0), yaw, 1, 60, AXE);
            axe.pose(yaw, -75, 1, 4);
            Kit.later(5, () -> { if (charge != null) axe.pose(yaw, -115, 1.2, 34); }); // il l'arme par-dessus l'épaule
            clearCone();
            for (int z = 0; z < 5; z++) row(z, z + 1, Material.RED_STAINED_GLASS);
            charge = Kit.channel(c, 40, 5, true, i -> {
                Kit.disarm(c, 6);
                if (i == 4) { // 1 s : le coup projettera
                    clearCone();
                    for (int z = 0; z < 5; z++) row(z, z + 1, Material.REDSTONE_BLOCK);
                    row(5, 6.31, Material.REDSTONE_BLOCK);
                    Fx.wave(from, 1.5, Material.REDSTONE_BLOCK, 6);
                    Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 0.6f, 0.6f);
                }
                if (i > 0) row(5 + 0.4375 * (i - 1), 5 + 0.4375 * i, i < 4 ? Material.RED_STAINED_GLASS : Material.REDSTONE_BLOCK);
                Kit.msg(c, String.format("🪓 Charge : %.0f%%", charged() * 100), NamedTextColor.RED);
            }, done -> {
                if (done) { release(c, s); return; }
                axe.remove(); clearCone();
                end(c, s);
                reduceCooldown(c, getRemainingCooldown(c) - 2); // interrompu : 2 s
            });
        }
        private double charged() { return Math.min(1, (System.currentTimeMillis() - start) / 2000.0); }
        /** Bande du cône entre deux distances, à sa vraie largeur. */
        private void row(double a, double b, Material m) {
            double z = (a + b) / 2;
            cone.add(Fx.model(from, from.getYaw(), 1, 60, List.of(new Fx.Part(m, 0, 0.06, z, 2 * (8 + z) * 0.1405, 0.05, b - a - 0.06))));
        }
        private void clearCone() { cone.forEach(Fx.Model::remove); cone.clear(); }
        private void end(Player c, ChampionStats s) { charge = null; clearCostOverride(); triggerCooldown(c, s); }
        private void release(Player c, ChampionStats s) {
            double f = charged(), length = 5 + 3.5 * f, dmg = min(s) + (max(s) - min(s)) * f;
            end(c, s);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.7f);
            Kit.slow(c, 0.95, 5); // le temps d'abattre la hache
            clearCone();
            Fx.Model blade = axe;
            blade.pose(from.getYaw(), 18, 1.4, 3);
            Kit.later(9, blade::remove);
            Fx.crack(from, dir, length, Material.REDSTONE_BLOCK, 10);
            Fx.scatter(from.clone().add(dir.clone().multiply(length * 0.6)), 2, Material.COARSE_DIRT, 12);
            Fx.wave(from.clone().add(dir.clone().multiply(length * 0.6)), 1.8, Material.RED_STAINED_GLASS, 8);
            for (LivingEntity e : Kit.inLine(c, from, dir, length, 2.3)) {
                // Cône de 16° dont la pointe est 8 blocs derrière Sion
                Vector to = e.getLocation().toVector().subtract(from.toVector()).setY(0);
                double along = to.dot(dir);
                if (to.subtract(dir.clone().multiply(along)).length() > (8 + along) * 0.1405 + 0.5) continue;
                Kit.phys(c, e, dmg * (Kit.isMinion(e) ? 0.60 : Kit.isMonster(e) ? 1.25 : 1));
                if (f < 0.5) { Kit.slow(e, 0.50, 5); continue; }
                double k = (f - 0.5) * 2;
                Kit.knockup(e, (int) (10 + 10 * k));
                Kit.stun(e, (int) (25 + 20 * k));
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge jusqu'à 2 s (relance pour frapper) : %.0f à %.0f dégâts physiques. "
                    + "Après 1 s de charge, projette et étourdit de 1,25 à 2,25 s ; sinon ralentit.", min(s), max(s));
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private long start;
        private final List<Display> soul = new ArrayList<>(); // bulle du bouclier, puis cercle de l'explosion
        W() {
            super("w_sion", "Feu intérieur", Material.MAGMA_BLOCK, AbilitySlot.W,
                    new double[]{15, 14, 13, 12, 11}, 0, 5.25, DamageType.MAGICAL);
            resourceCosts = new double[]{75, 80, 85, 90, 95};
        }
        private double shield(ChampionStats s) {
            return Kit.at(getLevel(), 60, 75, 90, 105, 120) + 0.40 * s.getFinalAP()
                    + Kit.at(getLevel(), 0.08, 0.10, 0.12, 0.14, 0.16) * getHPSystem().getMaxHP();
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 65, 90, 115, 140) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (recast.active()) {
                if (System.currentTimeMillis() - start < 3000) {
                    consumeDeferred(); cancelCast();
                    Kit.msg(c, "Explosion possible après 3 s", NamedTextColor.GRAY);
                    return;
                }
                recast.close();
                explode(c, s);
                return;
            }
            start = System.currentTimeMillis();
            overrideCost(0);
            Kit.shield(c, c, shield(s), 120);
            Fx.clear(soul);
            soul.addAll(Fx.itemOn(c, Material.RED_STAINED_GLASS, 1, 1.9, 120));
            Fx.rise(c, Material.MAGMA_BLOCK, 8);
            long id = start;
            Kit.later(60, () -> { // explosion possible : sa portée s'affiche
                if (recast.active() && start == id) soul.addAll(Fx.ringOn(c, 5.25, Material.ORANGE_STAINED_GLASS, 60));
            });
            Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 0.7f);
            recast.open(119, () -> explode(c, s));
        }
        private void end(Player c, ChampionStats s) { // la recharge part quand le bouclier disparaît
            Fx.clear(soul);
            clearCostOverride();
            triggerCooldown(c, s);
        }
        /** Bouclier brisé : pas d'explosion. */
        void checkBroken(Player c) {
            if (!recast.active() || getStats().getShield() > 0) return;
            recast.close();
            end(c, getStats());
        }
        private void explode(Player c, ChampionStats s) {
            boolean intact = s.getShield() > 0;
            end(c, s);
            if (!intact || !Kit.alive(c)) return;
            Fx.explode(c.getLocation(), 5.25, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 5.25)) {
                double d = dmg(s) + 0.14 * Kit.maxHp(e);
                Kit.magic(c, e, Kit.isChampion(e) ? d : Math.min(400, d));
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : +4 PV max par ennemi tué (+15 : champion, gros sbire ou monstre). Actif : bouclier de %.0f (6 s) ; "
                    + "s'il tient, relance après 3 s : %.0f dégâts magiques + 14%% des PV max.", shield(s), dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_sion", "Cri du tueur", Material.GOAT_HORN, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 8, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{35, 40, 45, 50, 55};
            previewLine(8, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 100, 135, 170, 205) + 0.55 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            Vector dir = Kit.facing(c);
            Location from = c.getLocation().clone();
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 1f);
            Fx.Model wave = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 18, 8, ROAR);
            Kit.shot(c, 8, 0.8, 18, false, null, e -> {
                roar(c, e, dmg, slow);
                if (Kit.isChampion(e) || Kit.isEpic(e) || !Kit.alive(e)) return;
                // Un sbire ou un monstre est projeté et devient lui-même le projectile
                Kit.stun(e, 15);
                Location at = e.getLocation().clone();
                double dist = Math.max(1, 13.5 - Kit.flatDistance(from, at));
                Fx.trail(e, Material.RED_STAINED_GLASS, 15);
                Set<LivingEntity> struck = new HashSet<>(Set.of(e));
                boolean[] flying = {true};
                Kit.push(e, dir, dist, 18, blocked -> flying[0] = false);
                Kit.repeat(1, 1, 17, i -> { // touche ceux qu'il traverse, au passage
                    if (!flying[0] || !Kit.alive(e) || !c.isOnline() || !Kit.hasChampion(c)) return;
                    for (LivingEntity o : Kit.enemies(c, e.getLocation(), 1.3)) if (struck.add(o)) roar(c, o, dmg, slow);
                });
            }, (hit, end) -> wave.remove());
        }
        private void roar(Player c, LivingEntity e, double dmg, double slow) {
            Kit.magic(c, e, dmg);
            Kit.slow(e, slow, 50);
            Kit.shredArmor(e, 0.25, 80);
            Fx.cut(e, Material.RED_STAINED_GLASS, 2);
            Fx.itemOn(e, Material.IRON_CHESTPLATE, 2.6, 0.6, 80); // armure réduite
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Onde : %.0f dégâts magiques, ralentit de %.0f%% (2,5 s) et retire 25%% d'armure (4 s). "
                            + "Un sbire touché est projeté sur les ennemis derrière lui.",
                    dmg(s), Kit.at(getLevel(), 40, 45, 50, 55, 60));
        }
    }

    class R extends BaseAbility {
        private BukkitTask run;
        private long start;
        private Vector dir;
        private Fx.Model ram;
        R() {
            super("r_sion", "Assaut inarrêtable", Material.RAVAGER_SPAWN_EGG, AbilitySlot.R,
                    new double[]{140, 100, 60}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        /** Dégâts et étourdissement au maximum après 3 s de course. */
        private double charged() { return Math.min(1, (System.currentTimeMillis() - start) / 3000.0); }
        private double dmg(ChampionStats s, double f) {
            return Kit.at(getLevel(), 150, 300, 450) * (1 + 2 * f) + (0.40 + 0.80 * f) * s.getBonusAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (run != null) {
                if (run.isCancelled() || System.currentTimeMillis() - start < 400) { cancelCast(); return; }
                leap(c, s);
                return;
            }
            start = System.currentTimeMillis();
            dir = Kit.facing(c);
            overrideCost(0);
            Map<UUID, Long> trampled = new HashMap<>();
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1.5f, 0.6f);
            Fx.explode(c.getLocation(), 1.5, Material.RED_STAINED_GLASS, Material.COARSE_DIRT);
            Fx.Model front = ram = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 190, RAM);
            run = Kit.repeat(0, 1, 160, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || undead) { stop(c, s); return; }
                Kit.ccImmune(c, 2); // insensible aux contrôles pendant la charge
                if (i % 5 == 0) Kit.disarm(c, 6);
                if (i % 20 == 0) Kit.sound(c, Sound.ENTITY_RAVAGER_STEP, 1f, 0.7f);
                // Il tourne lentement vers le regard
                dir = Kit.flat(dir.clone().add(Kit.facing(c).multiply(0.06)));
                double speed = Math.min(9.5, s.getFinalMovementSpeed() / 100 + 0.2 * i);
                Location next = c.getLocation().add(dir.clone().multiply(speed / 20));
                if (!Kit.free(next)) {
                    next.add(0, 1, 0);
                    if (!Kit.free(next)) { slam(c, s); Kit.stun(c, 10); return; }
                } else if (Kit.free(next.clone().subtract(0, 0.4, 0))) next.subtract(0, 0.4, 0);
                c.teleport(next);
                front.move(next);
                if (i % 2 == 0) front.pose(next.clone().setDirection(dir).getYaw(), 0, 1, 2);
                if (i % 10 == 0) Fx.trail(c, Material.RED_STAINED_GLASS, 10);
                long now = System.currentTimeMillis();
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 1.6)) {
                    if (Kit.isChampion(e)) { slam(c, s); return; }
                    if (trampled.getOrDefault(e.getUniqueId(), 0L) > now) continue;
                    trampled.put(e.getUniqueId(), now + 1000);
                    Kit.phys(c, e, dmg(s, charged()));
                }
                if (i == 159) leap(c, s); // fin de course : il bondit
            });
        }
        private void stop(Player c, ChampionStats s) {
            if (run != null) run.cancel();
            run = null;
            if (ram != null) ram.remove();
            clearCostOverride();
            triggerCooldown(c, s);
        }
        private void leap(Player c, ChampionStats s) {
            run.cancel();
            Kit.ccImmune(c, 12);
            Kit.ring(c.getLocation().add(dir.clone().multiply(3)), 3.5, Material.RED_STAINED_GLASS, 11);
            Kit.dash(c, c.getLocation().add(dir.clone().multiply(3)), 5.5, () -> { if (run != null) slam(c, s); });
            Kit.later(16, () -> { if (run != null && run.isCancelled()) stop(c, s); }); // mort pendant le bond
        }
        private void slam(Player c, ChampionStats s) {
            double f = charged(), dmg = dmg(s, f), slow = Kit.at(getLevel(), 0.40, 0.45, 0.50);
            stop(c, s);
            Location at = c.getLocation().clone();
            Fx.explode(at, 3.5, Material.RED_STAINED_GLASS, Material.COARSE_DIRT); // zone d'étourdissement
            Fx.wave(at, 6, Material.RED_STAINED_GLASS, 12); // zone de ralentissement
            for (int i = 0; i < 3; i++) Fx.crack(at, dir.clone().rotateAroundY(Math.toRadians(120 * i)), 4, Material.REDSTONE_BLOCK, 16);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.6f);
            for (LivingEntity e : Kit.enemies(c, at, 6)) {
                Kit.slow(e, slow, 60);
                if (Kit.flatDistance(e.getLocation(), at) > 3.5) continue;
                Kit.phys(c, e, dmg);
                Kit.pull(e, at, 2, 5);
                Kit.stun(e, (int) (5 + 30 * f));
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge insensible aux contrôles (8 s max), dirigée au regard, jusqu'au premier champion ou mur : "
                    + "%.0f à %.0f dégâts physiques, étourdit de 0,25 à 1,75 s et ralentit 3 s. Puissance maximale après 3 s de course. Relance pour bondir.", dmg(s, 0), dmg(s, 1));
        }
    }
}
