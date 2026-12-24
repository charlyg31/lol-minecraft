package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Pantheon, valeurs du wiki LoL. */
public final class Pantheon extends BaseChampion {

    // Passif Ardeur mortelle : 5 attaques ou sorts renforcent le prochain sort de base
    private int will = 5;
    private boolean spent = false; // le sort en cours a consommé les cumuls : il n'en rend pas
    private Vector guard;          // direction du bouclier levé (E), ou null
    private double appliedPen = 0;

    public Pantheon() {
        super("pantheon", "Pantheon", ChampionRole.SUPPORT,
                new ChampionStats(650, 64, 0, 40, 28, 0.658, 0, 345, 1.75, 6));
        getStats().setGrowthStats(109, 3.3, 4.95, 2.05, 0.0295, 0.65);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 317, 31, 7.35, 0.45);
    }

    // ── Passif ──

    private void gainWill(Player c) {
        if (will >= 5) return;
        if (++will == 5) Kit.msg(c, "🔥 Ardeur mortelle prête !", NamedTextColor.GOLD);
    }
    private boolean useWill() {
        if (will < 5) return false;
        will = 0; spent = true;
        return true;
    }
    @Override public void onAbilityCast(Player c, int slot) { if (spent) spent = false; else gainWill(c); }
    @Override public void onDeath(Player c, Player killer) { will = 5; guard = null; } // cumuls pleins à la réapparition

    @Override public void onAbilityRanksChanged() {
        int r = getLevelSystem().getAbilityRank(4);
        double pen = r <= 0 ? 0 : Kit.at(r, 0.10, 0.20, 0.30);
        getStats().addBonusArmorPenPercent(pen - appliedPen);
        appliedPen = pen;
    }

    /** Bouclier levé : aucun dégât des champions placés devant. */
    @Override public double incomingMultiplier(Player c, Player attacker, DamageUtil.Type type, boolean ability) {
        if (guard == null || attacker == null || !attacker.getWorld().equals(c.getWorld())) return 1;
        return Kit.toward(c.getLocation(), attacker.getLocation()).dot(guard) > 0 ? 0 : 1;
    }

    private static List<LivingEntity> fixedCone(Player c, Vector dir, double range, double angle) {
        List<LivingEntity> l = new ArrayList<>(Kit.enemies(c, c.getLocation(), range));
        double min = Math.cos(Math.toRadians(angle / 2));
        l.removeIf(e -> Kit.flatDistance(c.getLocation(), e.getLocation()) > 0.8 && Kit.toward(c.getLocation(), e.getLocation()).dot(dir) < min);
        return l;
    }

    class AA extends BasicAttackAbility {
        AA() { super("pantheon", Material.TRIDENT, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { gainWill(c); }
    }

    class Q extends BaseAbility {
        private final Recast charge = new Recast();
        private BukkitTask channel;
        private long startedAt;
        private double paid;
        Q() {
            super("q_pantheon", "Lance astrale", Material.TRIDENT, AbilitySlot.Q,
                    new double[]{11, 10.25, 9.5, 8.75, 8}, 12, 0, DamageType.PHYSICAL);
            resourceCost = 25;
            previewLine(12, 1.2);
        }
        private double base(ChampionStats s) { return Kit.at(getLevel(), 70, 100, 130, 160, 190) + 1.15 * s.getBonusAD(); }
        private double execute(ChampionStats s) { return Kit.at(getLevel(), 155, 230, 305, 380, 455) + 2.30 * s.getBonusAD(); }
        private double damage(LivingEntity e, ChampionStats s, double ap, double bonus, double k) {
            double d = Kit.hpRatio(e) < 0.20 ? execute(s) + 2 * ap : base(s) + ap; // presque double sous 20 % des PV
            return (d + bonus) * k * (Kit.isMonster(e) ? 0.80 : Kit.isMinion(e) ? 0.70 : 1);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charge.active()) { release(c, s); return; }
            spent = true; // le cumul est donné au lancer, pas à la charge
            paid = getResourceCost();
            deferCooldown();
            startedAt = System.currentTimeMillis();
            charge.open(100, null); // la canalisation (4 s) se termine toujours avant
            Kit.later(1, () -> { if (charge.active()) overrideCost(0); });
            Kit.msg(c, "🔱 Relance : tout de suite = estoc, plus tard = lancer", NamedTextColor.GOLD);
            channel = Kit.channel(c, 80, 5, false, i -> {
                Kit.slow(c, 0.10, 6);
                if (i % 2 == 0) Kit.beam(c.getLocation().add(0, 0.3, 0), Kit.facing(c), i < 2 ? 5.75 : 12, Material.YELLOW_STAINED_GLASS, 6);
            }, done -> {
                if (!charge.active()) return;
                end(c, s); // interrompu : pleine recharge, moitié du mana rendue
                Kit.resource(c, paid * 0.5);
            });
        }
        private void end(Player c, ChampionStats s) {
            charge.close();
            clearCostOverride();
            triggerCooldown(c, s);
        }
        private void release(Player c, ChampionStats s) {
            if (channel != null) channel.cancel();
            deferCooldown();
            end(c, s);
            double bonus = useWill() ? Kit.byLevel(c, 20, 240) + 1.15 * s.getBonusAD() : 0;
            if (System.currentTimeMillis() - startedAt <= 500) { // estoc : 60 % de la recharge rendue
                reduceCooldown(c, getRemainingCooldown(c) * 0.60);
                for (var e : Kit.inLine(c, c.getLocation(), Kit.facing(c), 5.75, 0.6)) Kit.phys(c, e, damage(e, s, 0, bonus, 1));
                Kit.beam(c.getLocation().add(0, 1, 0), Kit.facing(c), 5.75, Material.GOLD_BLOCK, 5);
                Kit.sound(c, Sound.ITEM_TRIDENT_HIT, 1f, 1.2f);
                return;
            }
            double ap = 0.50 * s.getFinalAP();
            boolean[] first = {true};
            Kit.shot(c, 12, 0.6, 27, true, Material.TRIDENT, e -> {
                double k = first[0] ? 1 : 0.5;
                first[0] = false;
                Kit.phys(c, e, damage(e, s, ap, bonus, k));
            }, null);
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.9f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Relance aussitôt : estoc proche (60%% de la recharge rendue). Relance plus tard : lance à longue portée, moitié des dégâts "
                    + "après la première cible. %.0f dégâts physiques, %.0f sous 20%% des PV. Renforcé : dégâts bonus.", base(s), execute(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_pantheon", "Assaut martial", Material.SHIELD, AbilitySlot.W,
                    new double[]{13, 12, 11, 10, 9}, 6.65, 0, DamageType.PHYSICAL);
            resourceCost = 55;
        }
        private double pct(ChampionStats s) {
            return Kit.at(getLevel(), 0.06, 0.065, 0.07, 0.075, 0.08) + 0.015 * s.getFinalAP() / 100 + 0.004 * s.getBonusHP() / 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = t != null && c.getLocation().distance(t.getLocation()) <= 6.65 ? t : Kit.aimed(c, 6.65);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible à portée", NamedTextColor.GRAY); return; }
            double pct = pct(s);
            boolean strong = useWill();
            Kit.sound(c, Sound.ENTITY_GOAT_LONG_JUMP, 1f, 0.7f);
            Kit.dashTo(c, target, 14, () -> {
                double d = pct * Kit.maxHp(target);
                Kit.phys(c, target, Kit.isChampion(target) ? d : Math.max(60, Math.min(150, d)));
                Kit.stun(target, 20);
                Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 0.7f);
                if (!strong) return;
                EmpoweredAttack.arm(c, 4000, (a, e, normal) -> { // 3 coups
                    double hit = Kit.byLevel(a, 0.40, 0.55) * s.getFinalAD();
                    Kit.phys(a, e, hit);
                    Kit.repeat(3, 3, 2, i -> { if (Kit.alive(a) && Kit.alive(e)) { Kit.phys(a, e, hit); Kit.impact(e, Material.GOLD_BLOCK); } });
                    return true;
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur la cible : %.1f%% de ses PV max en dégâts physiques et étourdit 1 s. Renforcé : la prochaine attaque frappe 3 fois.", pct(s) * 100);
        }
    }

    class E extends BaseAbility {
        private final Recast hold = new Recast();
        private long startedAt;
        private boolean strong;
        private BukkitTask task;
        E() {
            super("e_pantheon", "Égide impénétrable", Material.GOLDEN_CHESTPLATE, AbilitySlot.E,
                    new double[]{22, 21, 20, 19, 18}, 0, 5.25, DamageType.PHYSICAL);
            resourceCost = 80;
        }
        private double slam(ChampionStats s) { return Kit.at(getLevel(), 55, 105, 155, 205, 255) + 1.50 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (hold.active()) { // relance (après 0,3 s) : coup de bouclier
                if (System.currentTimeMillis() - startedAt < 300) { cancelCast(); return; }
                deferCooldown();
                spent = true; // même sort : pas de second cumul
                finish(c, s, true);
                return;
            }
            deferCooldown();
            startedAt = System.currentTimeMillis();
            strong = useWill();
            Vector dir = Kit.facing(c);
            guard = dir;
            hold.open(60, () -> finish(c, s, false));
            Kit.later(1, () -> { if (hold.active()) overrideCost(0); });
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_GOLD, 1f, 0.7f);
            // 12 coups de 8,3 % AD en 1,5 s, donnés par deux ; les contrôles ne l'interrompent pas
            task = Kit.repeat(2, 5, 6, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { finish(c, s, false); return; }
                for (var e : fixedCone(c, dir, 5.25, 60)) Kit.phys(c, e, 2 * 0.083 * s.getFinalAD() * (Kit.isMinion(e) ? 0.5 : 1));
                Kit.burst(c.getLocation().add(dir.clone().multiply(1)), Material.GOLD_BLOCK, 0.6);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.6f, 1.5f);
                if (i == 5) Kit.later(3, () -> { if (hold.active()) finish(c, s, true); });
            });
        }
        private void finish(Player c, ChampionStats s, boolean slam) {
            hold.close();
            if (task != null) { task.cancel(); task = null; }
            Vector dir = guard;
            guard = null;
            clearCostOverride();
            triggerCooldown(c, s);
            if (!slam || dir == null || !Kit.alive(c)) return;
            for (var e : fixedCone(c, dir, 5.25, 60)) Kit.phys(c, e, slam(s));
            Kit.beam(c.getLocation().add(0, 0.5, 0), dir, 5.25, Material.GOLD_BLOCK, 6);
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 0.5f);
            if (!strong) return;
            double res = Kit.byLevel(c, 5, 30) + 0.025 * s.getBonusHP();
            Kit.resist(c, res, res, 80);
            Kit.speed(c, 0.60, 30);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lève son bouclier 1,5 s : invulnérable aux champions devant lui et frappe en cône. À la fin ou à la relance : %.0f dégâts physiques. "
                    + "Renforcé : armure, RM et vitesse bonus.", slam(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_pantheon", "Météore", Material.FIRE_CHARGE, AbilitySlot.R,
                    new double[]{180, 165, 150}, 55, 4.5, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(55, 4.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 300, 500, 700) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int q = getLevelSystem().getAbilityRank(1);
            double spear = (q <= 0 ? 40 : Kit.at(q, 70, 100, 130, 160, 190)) + 1.15 * s.getBonusAD() + 0.50 * s.getFinalAP();
            Location at = Kit.ground(c, 55);
            deferCooldown();
            Kit.sound(c, Sound.ITEM_TRIDENT_THUNDER, 1f, 0.7f);
            Kit.channel(c, 40, 10, true, i -> Kit.ring(c.getLocation(), 1.2, Material.ORANGE_STAINED_GLASS, 11), done -> {
                triggerCooldown(c, s);
                if (!done) { reduceCooldown(c, getRemainingCooldown(c) - 30); return; } // annulé : 30 s
                fall(c, at, dmg, spear);
            });
        }
        /** Disparaît, sa lance frappe d'abord, puis il s'écrase au point visé. */
        private void fall(Player c, Location at, double dmg, double spear) {
            Kit.untargetable(c, 30);
            Kit.stun(c, 30);
            Kit.ring(at, 4.5, Material.ORANGE_STAINED_GLASS, 30);
            Kit.ring(at, 2.25, Material.RED_STAINED_GLASS, 30);
            Kit.blast(c, at, 1.25, 16, Material.GOLD_BLOCK, hits -> {
                for (var e : hits) { Kit.phys(c, e, spear); Kit.slow(e, 0.50, 40); }
            });
            Kit.later(30, () -> {
                if (!Kit.alive(c) || Kit.champ(c) != Pantheon.this) return;
                Kit.cleanse(c);
                Kit.blinkTo(c, at);
                for (var e : Kit.enemies(c, at, 4.5)) // pleins dégâts au centre, moitié au bord
                    Kit.magic(c, e, Kit.flatDistance(at, e.getLocation()) <= 2.25 ? dmg : dmg * 0.5);
                will = 5;
                Kit.burst(at, Material.MAGMA_BLOCK, 4.5);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : %.0f%% de pénétration d'armure. Canalise 2 s puis s'écrase au loin : %.0f dégâts magiques au centre, moitié au bord. "
                    + "Rend l'Ardeur mortelle.", Kit.at(getLevel(), 10, 20, 30), dmg(s));
        }
    }
}
