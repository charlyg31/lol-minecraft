package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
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

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Gnar, valeurs du wiki LoL : Mini Gnar à distance, Méga Gnar au corps à corps quand la rage est pleine. */
public final class Gnar extends BaseChampion {

    private static final long MEGA_MS = 15000, TIRED_MS = 15000, PENDING_MS = 4000;

    private BaseAbility[] miniSet, megaSet;
    private boolean mega;             // forme actuelle
    private long pendingUntil;        // rage pleine : le prochain sort transforme (0 = non)
    private long megaUntil, tiredUntil, rageUntil, lastCombat;
    private final double[] held = new double[5]; // bonus de Méga Gnar appliqués : PV, AD, armure, RM, vitesse d'attaque
    private double heldSpeed;         // vitesse de déplacement bonus de Mini Gnar
    private final Stacks hyper = new Stacks(3, 3500);

    public Gnar() {
        super("gnar", "Gnar", ChampionRole.TOP,
                new ChampionStats(540, 60, 0, 32, 30, 0.625, 0, 335, 4, 4.5));
        getStats().setGrowthStats(79, 3.2, 3.7, 1.3, 0.06, 1.25);
        setLolAttackRange(400);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(4.5, ResourceSystem.ResourceType.FURY, 100, 0, 0, 0);
    }

    // ── Rage génique (passif) ──

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        int lvl = getLevelSystem().getLevel();
        if (mega) {
            if (now >= megaUntil) { calmDown(c); return; }
            getResourceSystem().setCurrent(100.0 * (megaUntil - now) / MEGA_MS);
            holdMega(true); // suit les montées de niveau
            return;
        }
        setLolAttackRange(400 + 100 * (lvl - 1) / 17.0);
        holdSpeed(20 * (lvl - 1) / 17.0);
        if (pendingUntil > 0) {
            if (now >= pendingUntil) transform(c);
            return;
        }
        if (now < rageUntil) rage(c, Kit.byStep(c, new int[]{6, 11}, 4, 7, 11) / 8); // réparti sur 2 s
        else if (now - lastCombat > 13000) Kit.resource(c, -2.5);
    }

    private void rage(Player c, double amount) {
        if (mega || pendingUntil > 0 || System.currentTimeMillis() < tiredUntil) return;
        Kit.resource(c, amount);
        if (getResourceSystem().getCurrent() < 99.99) return;
        pendingUntil = System.currentTimeMillis() + PENDING_MS;
        useSet(c, true);
        Kit.msg(c, "🦖 Rage pleine : le prochain sort te transforme !", NamedTextColor.RED);
        Kit.sound(c, Sound.ENTITY_RAVAGER_AMBIENT, 1f, 1.3f);
    }
    private void combat() {
        long now = System.currentTimeMillis();
        lastCombat = now;
        if (!mega && now >= tiredUntil) rageUntil = now + 2000;
    }
    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) { combat(); }
    @Override public void onDamageTaken(Player c, Player attacker, double taken, boolean ability) { combat(); }

    /** Pose les sorts d'une forme (Q et E partagent leur recharge entre les deux). */
    private void useSet(Player c, boolean big) {
        if (miniSet == null) {
            miniSet = getAbilities().clone();
            megaSet = new BaseAbility[]{new MegaAA(), new MegaQ(miniSet[1]), new MegaW(), new MegaE(miniSet[3]), new MegaR()};
        }
        BaseAbility[] set = big ? megaSet : miniSet;
        for (int i = 0; i < 5; i++) {
            if (i > 0) set[i].setLevel(getLevelSystem().getAbilityRank(i));
            if (i == 0 && big && !mega) continue; // la patte de Méga Gnar vient avec la transformation
            setAbility(i, set[i]);
            refreshSlot(c, i);
        }
    }
    private void transform(Player c) {
        if (mega) return;
        pendingUntil = 0; rageUntil = 0;
        mega = true;
        megaUntil = System.currentTimeMillis() + MEGA_MS;
        useSet(c, true);
        holdSpeed(0);
        holdMega(true);
        getHPSystem().getMaxHP(); // les PV actuels montent avec les PV max
        setLolAttackRange(175);
        Kit.burst(c.getLocation(), Material.ORANGE_TERRACOTTA, 1.8);
        Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 0.9f);
    }
    private void calmDown(Player c) {
        double ratio = Kit.hpRatio(c);
        mega = false;
        pendingUntil = 0;
        tiredUntil = System.currentTimeMillis() + TIRED_MS;
        holdMega(false);
        getHPSystem().setCurrentHP(ratio * getHPSystem().getMaxHP()); // même pourcentage de PV
        getResourceSystem().setCurrent(0);
        useSet(c, false);
        setLolAttackRange(400 + 100 * (getLevelSystem().getLevel() - 1) / 17.0);
        if (getLevelSystem().getAbilityRank(2) > 0) Kit.speedDecaying(c, hyperSpeed(), 60);
        Kit.msg(c, "Gnar se calme…", NamedTextColor.GRAY);
    }
    @Override public void onDeath(Player c, Player killer) {
        if (mega) calmDown(c);
        else if (pendingUntil > 0) { pendingUntil = 0; useSet(c, false); }
        getResourceSystem().setCurrent(0);
        rageUntil = 0;
    }

    private void holdMega(boolean on) {
        ChampionStats s = getStats();
        double[] v = !on ? new double[5] : new double[]{100 + s.growthAt(43), 6 + s.growthAt(2.5),
                3.5 + s.growthAt(3), 3.5 + s.growthAt(3.5), -s.growthAt(0.055)};
        if (v[0] != held[0]) s.addBonusHP(v[0] - held[0]);
        s.addBonusAD(v[1] - held[1]);
        s.addBonusArmor(v[2] - held[2]);
        s.addBonusMR(v[3] - held[3]);
        s.addBonusAttackSpeed(v[4] - held[4]);
        System.arraycopy(v, 0, held, 0, 5);
    }
    private void holdSpeed(double v) { getStats().addBonusMoveSpeed(v - heldSpeed); heldSpeed = v; }
    /** L'AD de Méga Gnar compte comme AD de base. */
    private double trueBonusAD(ChampionStats s) { return s.getBonusAD() - held[1]; }

    // ── Agitation (passif du W) ──

    private double hyperSpeed() { int r = getLevelSystem().getAbilityRank(4); return r == 0 ? 0.20 : Kit.at(r, 0.40, 0.60, 0.80); }
    private void hyper(Player c, LivingEntity t) {
        int rank = getLevelSystem().getAbilityRank(2);
        if (mega || rank <= 0 || !Kit.alive(t) || hyper.add(t) < 3) return;
        hyper.consume(t);
        double dmg = Kit.at(rank, 0, 10, 20, 30, 40) + Kit.at(rank, 0.06, 0.08, 0.10, 0.12, 0.14) * Kit.maxHp(t) + getStats().getFinalAP();
        if (Kit.isMonster(t)) dmg = Math.min(300, dmg);
        Kit.magic(c, t, dmg);
        Kit.speedDecaying(c, hyperSpeed(), 60);
        Kit.impact(t, Material.LIGHT_BLUE_STAINED_GLASS);
    }

    // ══ Mini Gnar ═════════════════════════════════════════════════

    class AA extends BasicAttackAbility {
        AA() { super("gnar", Material.BONE, 5.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            rage(c, Kit.isChampion(t) ? Kit.byStep(c, new int[]{6, 11}, 2, 3.5, 5.5) : Kit.byStep(c, new int[]{6, 11}, 0.5, 0.875, 1.375));
            hyper(c, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_gnar", "Jet de boomerang", Material.BONE, AbilitySlot.Q,
                    new double[]{16, 14.5, 13, 11.5, 10}, 11.25, 0, DamageType.PHYSICAL);
            previewLine(11.25, 1.1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 5, 45, 85, 125, 165) + 1.35 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.15, 0.20, 0.25, 0.30, 0.35), refund = 0.40 * getCurrentCooldown(s);
            Set<UUID> hit = new HashSet<>();
            Kit.sound(c, Sound.ENTITY_WITCH_THROW, 1f, 1.3f);
            Kit.shot(c, 11.25, 0.55, 19, false, Material.BONE, e -> strike(c, e, dmg, slow, hit), (l, at) -> {
                // Retour vers la position de Gnar : moitié des dégâts, à rattraper
                if (!Kit.alive(c)) return;
                Vector back = c.getEyeLocation().toVector().subtract(at.toVector());
                double dist = Math.min(30, back.length());
                Runnable caught = () -> { reduceCooldown(c, refund); Kit.sound(c, Sound.ENTITY_ITEM_PICKUP, 1f, 1f); };
                if (dist < 1) { caught.run(); return; }
                Kit.shotFrom(c, at, back, dist, 0.75, 16, true, Material.BONE, e -> !hit.contains(e.getUniqueId()),
                        e -> strike(c, e, dmg * 0.5, slow, hit), (l2, end) -> {
                    if (Kit.alive(c) && Kit.flatDistance(end, c.getLocation()) <= 2) caught.run();
                });
            });
        }
        private void strike(Player c, LivingEntity e, double dmg, double slow, Set<UUID> hit) {
            hit.add(e.getUniqueId());
            Kit.phys(c, e, dmg);
            Kit.slow(e, slow, 40);
            hyper(c, e);
            rage(c, Kit.isChampion(e) ? Kit.byStep(c, new int[]{6, 11}, 1, 1.75, 2.75) : Kit.byStep(c, new int[]{6, 11}, 0.5, 0.875, 1.375));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boomerang : %.0f dégâts physiques et ralentissement 2 s, puis moitié au retour. Le rattraper rend 40%% de la recharge.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_gnar", "Agitation", Material.SUGAR, AbilitySlot.W, new double[]{0.5}, 0, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            cancelCast();
            Kit.msg(c, "Passif : 3 coups sur la même cible", NamedTextColor.GRAY);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : le 3e coup sur une cible inflige %.0f + %.0f%% de ses PV max en dégâts magiques et accélère Gnar 3 s.",
                    Kit.at(getLevel(), 0, 10, 20, 30, 40) + s.getFinalAP(), Kit.at(getLevel(), 6, 8, 10, 12, 14));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_gnar", "Rebond", Material.RABBIT_FOOT, AbilitySlot.E,
                    new double[]{22, 19.5, 17, 14.5, 12}, 4.75, 0, DamageType.PHYSICAL);
            previewCircle(4.75, 1.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 85, 120, 155, 190) + 0.06 * s.getFinalMaxHP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location to = Kit.ground(c, 4.75);
            Vector dir = to.toVector().subtract(c.getLocation().toVector()).setY(0);
            Vector go = dir.lengthSquared() < 0.01 ? Kit.facing(c) : Kit.flat(dir);
            Kit.attackSpeed(c, Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60), 120);
            Kit.sound(c, Sound.ENTITY_RABBIT_JUMP, 1f, 0.8f);
            Kit.dash(c, to, 12, () -> {
                if (!Kit.alive(c)) return;
                LivingEntity on = null; double best = 9;
                for (var e : Kit.enemies(c, c.getLocation(), 1.5)) {
                    double d = Kit.flatDistance(e.getLocation(), c.getLocation());
                    if (d < best) { best = d; on = e; }
                }
                if (on != null) { Kit.phys(c, on, dmg); Kit.slow(on, 0.80, 10); hyper(c, on); }
                else if (Kit.allies(c, c.getLocation(), 1.5, false).isEmpty()) return;
                Kit.sound(c, Sound.ENTITY_SLIME_JUMP, 1f, 1.2f);
                Kit.dash(c, c.getLocation().add(go.clone().multiply(5)), 12, null); // rebond
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bond et vitesse d'attaque +%.0f%% (6 s). Sur un ennemi : %.0f dégâts physiques, ralentissement 80%% et rebond plus loin.",
                    Kit.at(getLevel(), 40, 45, 50, 55, 60), dmg(s));
        }
    }

    class R extends BaseAbility {
        R() { super("r_gnar", "GNAR !", Material.TURTLE_SCUTE, AbilitySlot.R, new double[]{0.5}, 0, 0, DamageType.PHYSICAL); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            cancelCast();
            Kit.msg(c, "Il faut être Méga Gnar", NamedTextColor.GRAY);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : la vitesse d'Agitation passe à %.0f%%. En Méga Gnar : projette les ennemis proches.", Kit.at(getLevel(), 40, 60, 80));
        }
    }

    // ══ Méga Gnar ═════════════════════════════════════════════════

    class MegaAA extends BasicAttackAbility {
        MegaAA() { super("gnar", Material.BONE_BLOCK, 3.05, DamageType.PHYSICAL); }
    }

    /** Sort de Méga Gnar qui partage la recharge de sa version Mini. */
    abstract class Shared extends BaseAbility {
        private final BaseAbility twin;
        Shared(BaseAbility twin, String id, String name, Material icon, AbilitySlot slot, double range, double radius) {
            super(id, name, icon, slot, new double[]{1}, range, radius, DamageType.PHYSICAL);
            this.twin = twin;
        }
        @Override public void setLevel(int l) { super.setLevel(l); twin.setLevel(l); }
        @Override public boolean isOnCooldown(Player p) { return twin.isOnCooldown(p); }
        @Override public double getRemainingCooldown(Player p) { return twin.getRemainingCooldown(p); }
        @Override public double getCurrentCooldown(ChampionStats s) { return twin.getCurrentCooldown(s); }
        @Override public void triggerCooldown(Player p, ChampionStats s) { twin.triggerCooldown(p, s); }
        @Override public void triggerCooldown(Player p) { twin.triggerCooldown(p); }
        @Override public void reduceCooldown(Player p, double sec) { twin.reduceCooldown(p, sec); }
        @Override public void resetCooldown(Player p) { twin.resetCooldown(p); }
    }

    class MegaQ extends Shared {
        MegaQ(BaseAbility twin) {
            super(twin, "q2_gnar", "Jet de rocher", Material.COBBLESTONE, AbilitySlot.Q, 11.5, 2.5);
            previewLine(11.5, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 45, 90, 135, 180, 225) + 1.50 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            transform(c);
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50), refund = 0.70 * getCurrentCooldown(s);
            Kit.slow(c, 0.95, 10);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.7f);
                Kit.shot(c, 11.5, 0.9, 21, false, Material.COBBLESTONE, null, (hits, at) -> {
                    if (!hits.isEmpty()) {
                        Kit.burst(at, Material.COBBLESTONE, 2.5);
                        for (var e : Kit.enemies(c, at, 2.5)) { Kit.phys(c, e, dmg); Kit.slow(e, slow, 40); }
                    }
                    boulder(c, at, refund);
                });
            });
        }
        /** Le rocher reste 6 s au sol ; le ramasser rend 70 % de la recharge. */
        private void boulder(Player c, Location at, double refund) {
            Location g = at.clone();
            for (int i = 0; i < 6 && !g.clone().subtract(0, 0.6, 0).getBlock().getType().isSolid(); i++) g.subtract(0, 0.5, 0);
            var rock = Kit.display(g, Material.COBBLESTONE, 0.8f, 0.8f);
            BukkitTask[] task = new BukkitTask[1];
            task[0] = Kit.repeat(6, 2, 57, i -> {
                if (Kit.alive(c) && mega && Kit.flatDistance(c.getLocation(), g) <= 1.3) {
                    reduceCooldown(c, refund);
                    Kit.sound(c, Sound.BLOCK_STONE_PLACE, 1f, 0.7f);
                } else if (i < 56) return;
                rock.remove();
                task[0].cancel();
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rocher : %.0f dégâts physiques en zone et ralentissement 2 s. Le ramasser rend 70%% de la recharge.", dmg(s));
        }
    }

    class MegaW extends BaseAbility {
        MegaW() {
            super("w2_gnar", "Beigne", Material.MACE, AbilitySlot.W, new double[]{7}, 5.5, 0, DamageType.PHYSICAL);
            previewLine(5.5, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 45, 75, 105, 135, 165) + s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            transform(c);
            double dmg = dmg(s);
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, 12);
            Kit.beam(from.clone().add(0, 0.2, 0), dir, 5.5, Material.RED_STAINED_GLASS, 12);
            Kit.later(12, () -> {
                if (!Kit.alive(c)) return;
                Kit.beam(from.clone().add(0, 0.6, 0), dir, 5.5, Material.ORANGE_TERRACOTTA, 6);
                for (var e : Kit.inLine(c, from, dir, 5.5, 1)) { Kit.phys(c, e, dmg); Kit.stun(e, 25); }
                Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Frappe la ligne devant lui après 0,6 s : %.0f dégâts physiques et étourdissement 1,25 s.", dmg(s));
        }
    }

    class MegaE extends Shared {
        MegaE(BaseAbility twin) {
            super(twin, "e2_gnar", "Aplatissement", Material.ANVIL, AbilitySlot.E, 6.75, 3.75);
            previewCircle(6.75, 3.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 115, 150, 185, 220) + 0.06 * s.getFinalMaxHP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location to = Kit.ground(c, 6.75);
            transform(c);
            double dmg = dmg(s);
            Set<UUID> hit = new HashSet<>();
            Kit.dash(c, to, 14, () -> {
                if (!Kit.alive(c)) return;
                Location at = c.getLocation();
                Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 0.7f);
                crush(c, Kit.enemies(c, at, 2), dmg, hit);
                Kit.blast(c, at, 3.75, 5, Material.ORANGE_TERRACOTTA, l -> crush(c, l, dmg, hit));
            });
        }
        private void crush(Player c, List<LivingEntity> l, double dmg, Set<UUID> hit) {
            for (var e : l) if (hit.add(e.getUniqueId())) { Kit.phys(c, e, dmg); Kit.slow(e, 0.80, 10); }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Saute et s'écrase : %.0f dégâts physiques autour de l'impact et ralentissement de 80%%.", dmg(s));
        }
    }

    class MegaR extends BaseAbility {
        MegaR() {
            super("r2_gnar", "GNAR !", Material.DRAGON_HEAD, AbilitySlot.R, new double[]{90, 60, 30}, 0, 4.75, DamageType.PHYSICAL);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 200, 300, 400) + 0.50 * trueBonusAD(s) + s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            transform(c);
            double dmg = dmg(s);
            int cc = (int) Kit.at(getLevel(), 25, 30, 35);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1.5f, 0.6f);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Vector dir = Kit.facing(c); // direction visée
                Kit.burst(c.getLocation(), Material.ORANGE_TERRACOTTA, 4.75);
                for (var e : Kit.enemies(c, c.getLocation(), 4.75)) {
                    Kit.phys(c, e, dmg);
                    if (!Kit.alive(e)) continue;
                    Kit.push(e, dir, 5.9, 14.75, wall -> {
                        if (!Kit.alive(e)) return;
                        if (!wall) { Kit.slow(e, 0.45, cc); return; }
                        Kit.phys(c, e, dmg * 0.5); // contre un mur : +50 % et étourdissement
                        Kit.stun(e, cc);
                        Kit.impact(e, Material.STONE);
                    });
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projette les ennemis autour dans la direction visée : %.0f dégâts physiques et ralentissement. Contre un mur : +50%% de dégâts et étourdissement %.2f s.",
                    dmg(s), Kit.at(getLevel(), 1.25, 1.5, 1.75));
        }
    }
}
