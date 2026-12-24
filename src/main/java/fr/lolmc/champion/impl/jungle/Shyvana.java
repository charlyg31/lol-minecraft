package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.game.MinionManager;
import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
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
        for (int i = 1; i <= 4; i++) refreshSlot(c, i);
    }
    private void humanForm(Player c) {
        dragon = false;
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
            getAbility(1).reduceCooldown(c, 0.5);
            double bonus = (0.01 + 0.011 * s.getBonusAD() / 100) * Kit.maxHp(t);
            Kit.magic(c, t, Kit.isChampion(t) ? bonus : Math.max(10, Math.min(200, bonus)));
        }
    }

    class Q extends BaseAbility {
        private final Recast recast = new Recast();
        private long lastCast;
        Q() {
            super("q_shyvana", "Frappe de braise", Material.IRON_SWORD, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 0, 0, DamageType.PHYSICAL);
        }
        private double area(ChampionStats s) {
            return Kit.at(getLevel(), 10, 15, 20, 25, 30) + 1.10 * s.getFinalAD() + 0.30 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int stage = recast.step();
            if (stage > 0 && qReady && System.currentTimeMillis() - lastCast < 1500) { cancelCast(); return; }
            lastCast = System.currentTimeMillis();
            qReady = true; qReadyUntil = lastCast + 6000;
            updateRange();
            EmpoweredAttack.arm(c, 6000, (att, target, normal) -> {
                qReady = false; updateRange();
                strike(att, s, target, stage, normal / Math.max(1, s.getFinalAD()));
                return true;
            });
            Kit.sound(c, Sound.ITEM_FLINTANDSTEEL_USE, 1f, 0.8f + 0.2f * stage);
            if (stage < (dragon ? 2 : 1)) {
                deferCooldown();
                recast.open(110, () -> triggerCooldown(c, s)); // 1,5 s puis 4 s pour enchaîner
            } else recast.close();
        }
        private void strike(Player c, ChampionStats s, LivingEntity target, int stage, double crit) {
            if (stage >= 2) { // morsure du dragon
                Kit.pure(c, target, area(s) * 1.5);
                Kit.impact(target, Material.WHITE_STAINED_GLASS);
                return;
            }
            double dmg = area(s) * Math.max(1, crit);
            var hit = stage == 0 ? Kit.cone(c, 3.4, 110) : Kit.enemies(c, target.getLocation(), 2.75);
            if (!hit.contains(target)) hit.add(target);
            for (LivingEntity e : hit) Kit.phys(c, e, dmg + (Kit.isMonster(e) ? 10 : 0));
            Kit.burst(target.getLocation(), Material.ORANGE_STAINED_GLASS, 1.5);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, stage == 0 ? 1f : 0.7f);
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
            Kit.aura(c, 3.5, 50, 10, Material.ORANGE_STAINED_GLASS, l -> { });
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
            if (!Kit.alive(c)) return;
            boolean champion = false;
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 3.5)) {
                Kit.magic(c, e, dmg(s));
                champion |= Kit.isChampion(e);
            }
            if (dragon && champion) Kit.heal(c, c, Kit.byLevel(c, 60, 100) + Kit.byLevel(c, 0.04, 0.08) * Kit.missingHp(c));
            Kit.burst(c.getLocation(), Material.ORANGE_STAINED_GLASS, 3.5);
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
                        if (hit.isEmpty()) return;
                        Set<LivingEntity> all = new HashSet<>(hit);
                        all.addAll(Kit.enemies(c, at, 1.5));
                        for (LivingEntity e : all) burnHit(c, e, dmg, 1);
                        Kit.burst(at, Material.ORANGE_STAINED_GLASS, 1.5);
                    });
                    return;
                }
                Set<UUID> done = new HashSet<>();
                Kit.shot(c, 10, 1, 16, true, Material.MAGMA_BLOCK, e -> {
                    if (Kit.isChampion(e) || Kit.isMonster(e) && large(e)) explode(c, e.getLocation(), dmg, burn, done);
                    else if (done.add(e.getUniqueId())) burnHit(c, e, dmg, 1.25);
                }, (hit, at) -> explode(c, at, dmg, burn, done));
            });
        }
        private void burnHit(Player c, LivingEntity e, double dmg, double mult) {
            Kit.magic(c, e, (dmg + 0.05 * Kit.maxHp(e)) * mult);
            Kit.slow(e, 0.30, 40);
        }
        private void explode(Player c, Location at, double dmg, double burn, Set<UUID> done) {
            for (LivingEntity e : Kit.enemies(c, at, 3)) burnHit(c, e, dmg, done.add(e.getUniqueId()) ? 1.25 : 0.50); // 40 % ensuite
            Kit.burst(at, Material.RED_STAINED_GLASS, 3);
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
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.dashThrough(c, dir, dist, 11, 1.75, e -> { breath(c, e, dmg, hit); return false; }, () -> {
                    for (LivingEntity e : Kit.enemies(c, c.getLocation(), 4))
                        if (Kit.toward(c.getLocation(), e.getLocation()).dot(dir) > 0.7) breath(c, e, dmg, hit);
                    Kit.burst(c.getLocation(), Material.ORANGE_STAINED_GLASS, 3);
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
