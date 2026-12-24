package fr.lolmc.champion.impl.top;

import org.bukkit.entity.Display;
import java.util.List;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.Untargetable;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/** Dr. Mundo, valeurs du wiki LoL. Ses sorts coûtent des PV. */
public final class DrMundo extends BaseChampion {

    private long passiveReadyAt = 0;        // Il va où il veut : prochaine immunité
    private Location lastHitFrom;           // d'où vient le dernier coup (la capsule part par là)
    private double passiveAD = 0;           // AD du passif de Contusion déjà appliqué
    private double doseHP = 0;              // PV de base donnés par Dosage maximal
    private BukkitTask doseRegen;

    private static final List<Fx.Part> SAW = List.of( // scie de boucher couverte de poison
            new Fx.Part(Material.IRON_BLOCK, 0, 0, 0.25, 0.08, 0.55, 1.1), new Fx.Part(Material.LIME_CONCRETE, 0, 0.16, 0.35, 0.1, 0.14, 0.7),
            new Fx.Part(Material.LIGHT_GRAY_CONCRETE, 0, -0.33, 0, 0.07, 0.16, 0.16, 0.78), new Fx.Part(Material.LIGHT_GRAY_CONCRETE, 0, -0.33, 0.3, 0.07, 0.16, 0.16, 0.78),
            new Fx.Part(Material.LIGHT_GRAY_CONCRETE, 0, -0.33, 0.6, 0.07, 0.16, 0.16, 0.78), new Fx.Part(Material.BROWN_TERRACOTTA, 0, 0.05, -0.55, 0.14, 0.24, 0.5));
    private static final List<Fx.Part> CANISTER = List.of(
            new Fx.Part(Material.LIME_CONCRETE, 0, 0.4, 0, 0.42, 0.55, 0.42), new Fx.Part(Material.IRON_BLOCK, 0, 0.08, 0, 0.52, 0.16, 0.52),
            new Fx.Part(Material.IRON_BLOCK, 0, 0.72, 0, 0.52, 0.14, 0.52), new Fx.Part(Material.PURPLE_CONCRETE, 0, 0.86, 0, 0.22, 0.16, 0.22));
    private static final List<Fx.Part> SYRINGE = List.of( // seringue géante, aiguille vers le bas
            new Fx.Part(Material.IRON_BLOCK, 0, 0.45, 0, 0.08, 0.9, 0.08), new Fx.Part(Material.LIGHT_GRAY_CONCRETE, 0, 0.95, 0, 0.3, 0.16, 0.3),
            new Fx.Part(Material.LIME_CONCRETE, 0, 1.5, 0, 0.36, 0.95, 0.36), new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 1.75, 0, 0.56, 1.5, 0.56),
            new Fx.Part(Material.IRON_BLOCK, 0, 2.5, 0, 0.95, 0.1, 0.3), new Fx.Part(Material.IRON_BLOCK, 0, 2.75, 0, 0.14, 0.6, 0.14),
            new Fx.Part(Material.PURPLE_CONCRETE, 0, 3.05, 0, 0.55, 0.12, 0.55));

    public DrMundo() {
        super("drmundo", "Dr. Mundo", ChampionRole.TOP,
                new ChampionStats(640, 61, 0, 32, 29, 0.67, 0, 345, 1.75, 7));
        getStats().setGrowthStats(103, 2.5, 4.5, 2.3, 0.033, 0.5);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
    }

    /** PV bonus (objets et effets), sans les PV de base donnés par l'ultime. */
    private double bonusHP() {
        return Math.max(0, getHPSystem().getMaxHP() - getStats().getFinalMaxHP() + getStats().getBonusHP() - doseHP);
    }

    /** Paie un coût en PV, sans jamais se tuer. */
    private void payHP(double cost) {
        double hp = getHPSystem().getCurrentHP();
        getHPSystem().setCurrentHP(Math.max(Math.min(1, hp), hp - cost));
    }

    // ── Passif : régénération et immunité à la prochaine immobilisation ──
    @Override public void onTick(Player c) {
        double max = getHPSystem().getMaxHP();
        getHPSystem().tickRegenForced(max * Kit.byLevel(c, 0.004, 0.023) / 20); // par 5 s
        double ad = Kit.rank(c, 3) > 0 ? max * Kit.at(Kit.rank(c, 3), 0.02, 0.023, 0.026, 0.029, 0.032) : 0;
        if (Math.abs(ad - passiveAD) > 0.01) { getStats().addBonusAD(ad - passiveAD); passiveAD = ad; }

        long now = System.currentTimeMillis();
        if (now < passiveReadyAt || !Kit.immobilized(c) || Untargetable.is(c)) return;
        passiveReadyAt = now + (long) (Kit.byLevel(c, 60, 15) * 1000);
        LolPlugin.getInstance().getCCManager().cleanse(c);
        payHP(getHPSystem().getCurrentHP() * 0.04);
        Kit.msg(c, "💊 Mundo va où il veut !", NamedTextColor.LIGHT_PURPLE);
        Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 0.7f);
        Vector dir = lastHitFrom != null && lastHitFrom.getWorld().equals(c.getWorld())
                ? Kit.toward(c.getLocation(), lastHitFrom) : Kit.facing(c);
        Fx.shield(c, Material.LIME_STAINED_GLASS, 12);
        dropCanister(c, dir);
    }

    private void dropCanister(Player c, Vector dir) {
        Location at = c.getLocation();
        for (double d = 0; d < 5.25 && Kit.free(at.clone().add(dir)); d++) at.add(dir);
        Location start = c.getLocation();
        Fx.Model can = Fx.model(start, 0, 1, 150, CANISTER);
        Vector way = at.toVector().subtract(start.toVector());
        Kit.repeat(0, 1, 5, i -> can.move(start.clone().add(way.clone().multiply((i + 1) / 5.0)).add(0, 1.2 * Math.sin(Math.PI * (i + 1) / 5), 0)));
        boolean[] gone = {false};
        Kit.repeat(5, 5, 28, i -> {
            if (gone[0]) return;
            if (i % 4 == 0) Kit.ring(at, 1.4, Material.LIME_STAINED_GLASS, 21);
            if (Kit.alive(c) && c.getWorld().equals(at.getWorld()) && c.getLocation().distance(at) < 1.6) {
                gone[0] = true;
                Kit.heal(c, c, getHPSystem().getMaxHP() * 0.04);
                passiveReadyAt -= 15_000;
                Fx.rise(c, Material.LIME_CONCRETE, 8);
                Kit.msg(c, "💊 Capsule ramassée", NamedTextColor.GREEN);
            } else if (!c.isOnline() || !Kit.enemyChampions(c, at, 1.4).isEmpty()) gone[0] = true; // écrasée
            if (gone[0] || i == 27) can.remove();
        });
    }

    @Override public void onDamageTaken(Player c, Player attacker, double taken, boolean ability) {
        if (attacker != null) lastHitFrom = attacker.getLocation();
        if (getAbility(2) instanceof W w) w.store(c, taken);
    }

    @Override public void onDeath(Player c, Player killer) {
        passiveReadyAt = 0;
        if (doseRegen != null) { doseRegen.cancel(); doseRegen = null; }
        ((E) getAbility(3)).endRange();
    }

    class AA extends BasicAttackAbility {
        AA() { super("drmundo", Material.IRON_AXE, 2.55, DamageType.PHYSICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_drmundo", "Scie souillée", Material.IRON_AXE, AbilitySlot.Q,
                    new double[]{4, 4, 4, 4, 4}, 10.5, 0, DamageType.MAGICAL);
            previewLine(10.5, 1.2);
        }
        private double pct() { return Kit.at(getLevel(), 0.20, 0.225, 0.25, 0.275, 0.30); }
        private double min() { return Kit.at(getLevel(), 80, 130, 180, 230, 280); }
        private double cost() { return Kit.at(getLevel(), 50, 60, 70, 80, 90); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double pct = pct(), min = min(), cost = cost(), cap = Kit.at(getLevel(), 250, 325, 400, 475, 550);
            payHP(cost);
            Location eye = c.getEyeLocation();
            Fx.Model saw = Fx.model(eye, eye.getYaw(), 1.1, 14, SAW);
            Vector v = eye.getDirection();
            Kit.repeat(0, 1, 13, i -> { // la scie tournoie jusqu'à sa cible
                if (!saw.alive()) return;
                saw.move(eye.clone().add(v.clone().multiply(i + 1)));
                saw.pose(eye.getYaw(), eye.getPitch() + 65 * (i + 1), 1.1, 1);
            });
            Kit.shot(c, 10.5, 0.6, 20, false, null, e -> {
                double dmg = Math.max(min, pct * Kit.hp(e));
                boolean monster = Kit.isMonster(e);
                Kit.magic(c, e, monster ? Math.min(cap, dmg) : dmg);
                Kit.slow(e, 0.40, 40);
                Fx.cut(e, Material.LIME_STAINED_GLASS, 2);
                Fx.scatter(e.getLocation().add(0, 0.8, 0), 1.1, Material.PURPLE_CONCRETE, 6);
                Kit.heal(c, c, Kit.isChampion(e) || monster ? cost : cost * 0.5);
            }, (hit, at) -> saw.remove());
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coûte %.0f PV. Scie : %.1f%% des PV actuels du premier ennemi en dégâts magiques (au moins %.0f), ralentit de 40%% (2 s). Rend le coût sur un champion ou un monstre, sinon la moitié.",
                    cost(), pct() * 100, min());
        }
    }

    class W extends BaseAbility {
        private boolean active = false;
        private long startedAt;
        private double grey;
        private BukkitTask task;
        private List<Display> field = new java.util.ArrayList<>(); // cercle électrique collé à Mundo
        W() {
            super("w_drmundo", "Défibrillateur", Material.LIGHTNING_ROD, AbilitySlot.W,
                    new double[]{17, 16.5, 16, 15.5, 15}, 0, 3.25, DamageType.MAGICAL);
        }
        private double burst() { return Kit.at(getLevel(), 20, 35, 50, 65, 80) + 0.07 * bonusHP(); }
        /** Une part des dégâts subis devient des PV gris (25 % seulement après 0,75 s). */
        void store(Player c, double taken) {
            if (!active) return;
            grey += taken * (System.currentTimeMillis() - startedAt <= 750 ? Kit.byLevel(c, 0.80, 0.95) : 0.25);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (active) {
                if (System.currentTimeMillis() - startedAt < 500) { cancelCast(); return; }
                detonate(c); // la recharge part ici
                return;
            }
            payHP(getHPSystem().getCurrentHP() * 0.08);
            active = true; grey = 0; startedAt = System.currentTimeMillis();
            deferCooldown();
            double tick = Kit.at(getLevel(), 5, 8.75, 12.5, 16.25, 20);
            field = Fx.ringOn(c, 3.25, Material.LIGHT_BLUE_STAINED_GLASS, 61);
            Fx.icon(c, Material.LIGHTNING_ROD, 12);
            task = Kit.repeat(5, 5, 12, i -> {
                if (!active) return;
                if (Kit.alive(c)) {
                    if (i % 2 == 0) Fx.orbit(c, Material.LIGHTNING_ROD, 4, 1.1, 10);
                    int arcs = 0;
                    for (LivingEntity e : Kit.enemies(c, c.getLocation(), 3.25)) {
                        if (arcs++ < 5) Fx.link(c, e, Material.LIGHT_BLUE_STAINED_GLASS, 0.09, 3); // décharge
                        Kit.magic(c, e, tick);
                    }
                }
                if (i == 11 || !Kit.alive(c)) { detonate(c); triggerCooldown(c, s); }
            });
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.6f);
        }
        private void detonate(Player c) {
            if (!active) return;
            active = false;
            if (task != null) { task.cancel(); task = null; }
            Fx.clear(field);
            if (!Kit.alive(c)) return;
            boolean big = false;
            double dmg = burst();
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 3.25)) {
                big |= Kit.isChampion(e) || Kit.isMonster(e);
                Kit.magic(c, e, dmg);
            }
            Kit.heal(c, c, grey * (big ? 1 : 0.5));
            grey = 0;
            Fx.explode(c.getLocation(), 3.25, Material.LIGHT_BLUE_STAINED_GLASS, Material.YELLOW_STAINED_GLASS);
            for (int i = 0; i < 6; i++) Fx.crack(c.getLocation(), new Vector(Math.cos(i * Math.PI / 3), 0, Math.sin(i * Math.PI / 3)), 3.1, Material.YELLOW_STAINED_GLASS, 3);
            Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.8f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coûte 8%% des PV actuels. Électrocute autour de lui (%.0f dégâts magiques en 3 s) et met de côté une part des dégâts subis. Relance ou fin : %.0f dégâts magiques et soin de 50%% de cette réserve (100%% si un champion ou un monstre est touché).",
                    Kit.at(getLevel(), 5, 8.75, 12.5, 16.25, 20) * 12, burst());
        }
    }

    class E extends BaseAbility {
        private BukkitTask rangeTask;
        private List<Display> ready = new java.util.ArrayList<>(); // massue au-dessus de la tête tant que le coup est armé
        E() {
            super("e_drmundo", "Contusion", Material.BONE, AbilitySlot.E,
                    new double[]{9, 8.25, 7.5, 6.75, 6}, 0, 0, DamageType.PHYSICAL);
        }
        private double min() { return Kit.at(getLevel(), 5, 15, 25, 35, 45) + 0.05 * bonusHP(); }
        private void endRange() {
            if (rangeTask == null) return;
            rangeTask.cancel(); rangeTask = null;
            Fx.clear(ready);
            setAutoAttackRange(getAutoAttackRange() - 0.5);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            payHP(Kit.at(getLevel(), 10, 25, 40, 55, 70));
            double min = min();
            endRange();
            setAutoAttackRange(getAutoAttackRange() + 0.5);
            rangeTask = Kit.later(80, this::endRange);
            ready = Fx.itemOn(c, Material.BONE, 2.6, 0.9, 80);
            Fx.rise(c, Material.PURPLE_STAINED_GLASS, 6);
            EmpoweredAttack.arm(c, 4000, (a, target, normal) -> {
                endRange();
                double dmg = min * (1 + 0.4 * (1 - Kit.hpRatio(a)));
                Kit.phys(a, target, Kit.isChampion(target) ? dmg : dmg * 1.4);
                Fx.slash(a, 2.6, 130, Material.PURPLE_STAINED_GLASS);
                Fx.scatter(target.getLocation().add(0, 0.8, 0), 1.3, Material.BONE_BLOCK, 8);
                Kit.sound(a, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1f, 0.6f);
                // Cible achevée par l'attaque : elle est projetée et blesse ceux qu'elle traverse
                Location from = target.getLocation().add(0, 1, 0);
                Vector dir = Kit.toward(a.getLocation(), target.getLocation());
                double fling = s.getFinalAD() + min;
                if (!Kit.isEpic(target)) Kit.later(1, () -> {
                    if (Kit.alive(target) && Kit.hp(target) > 0 || !Kit.alive(a)) return;
                    Kit.shotFrom(a, from, dir, 6.5, 0.8, 20, true, Material.ROTTEN_FLESH, e -> !e.equals(target),
                            e -> Kit.phys(a, e, fling), null);
                });
                return false;
            });
            Kit.msg(c, "🦴 Prochaine attaque renforcée (4 s)", NamedTextColor.GOLD);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : AD bonus égale à %.1f%% des PV max. Actif (%.0f PV) : la prochaine attaque inflige %.0f à %.0f dégâts physiques bonus selon les PV manquants (140%% aux sbires et monstres). Une cible achevée est projetée.",
                    Kit.at(getLevel(), 2, 2.3, 2.6, 2.9, 3.2), Kit.at(getLevel(), 10, 25, 40, 55, 70), min(), min() * 1.4);
        }
    }

    class R extends BaseAbility {
        /** La seringue géante s'abat sur Mundo, se vide, puis disparaît. */
        private void inject(Player c) {
            Fx.Model needle = Fx.model(c.getLocation().add(0, 4.5, 0), 0, 1.1, 26, SYRINGE);
            Kit.repeat(0, 1, 24, i -> {
                if (!Kit.alive(c)) { needle.remove(); return; }
                needle.move(c.getLocation().add(0, i < 6 ? 4.5 - 0.5 * i : 1.5, 0));
                if (i == 6) {
                    Fx.explode(c.getLocation(), 2, Material.LIME_STAINED_GLASS, Material.PURPLE_CONCRETE);
                    Kit.sound(c, Sound.ENTITY_WITCH_DRINK, 1f, 0.5f);
                }
                if (i == 18) needle.pose(0, 0, 0.05, 5);
            });
        }
        R() {
            super("r_drmundo", "Dosage maximal", Material.SPLASH_POTION, AbilitySlot.R,
                    new double[]{120, 120, 120}, 0, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double boost = getLevel() >= 3 ? 1 + 0.05 * Kit.enemyChampions(c, c.getLocation(), 12).size() : 1;
            double bonus = Kit.at(getLevel(), 0.15, 0.20, 0.25) * boost * Kit.missingHp(c);
            // PV max en plus : les PV actuels montent d'autant
            Kit.buff(200, () -> { s.addBonusHP(bonus); doseHP += bonus; getHPSystem().getMaxHP(); },
                    () -> { s.addBonusHP(-bonus); doseHP -= bonus; getHPSystem().getMaxHP(); });
            Kit.speed(c, Kit.at(getLevel(), 0.15, 0.25, 0.35), 200);
            double regen = Kit.at(getLevel(), 0.01, 0.02, 0.03) * boost;
            if (doseRegen != null) doseRegen.cancel();
            doseRegen = Kit.repeat(10, 10, 20, i -> {
                if (!Kit.alive(c)) return;
                Kit.heal(c, c, regen * getHPSystem().getMaxHP());
                if (i % 2 == 0) Fx.rise(c, i % 4 == 0 ? Material.LIME_STAINED_GLASS : Material.PURPLE_STAINED_GLASS, 6);
            });
            inject(c);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 10 s : %.0f%% des PV manquants en PV de base, +%.0f%% de vitesse et %.0f%% des PV max régénérés au total.%s",
                    Kit.at(getLevel(), 15, 20, 25), Kit.at(getLevel(), 15, 25, 35), Kit.at(getLevel(), 20, 40, 60),
                    getLevel() >= 3 ? " +5% de PV et de soin par champion ennemi proche." : "");
        }
    }
}
