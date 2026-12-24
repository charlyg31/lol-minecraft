package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import fr.lolmc.champion.kit.Stacks;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Vi, valeurs du wiki LoL. */
public final class Vi extends BaseChampion {

    /** Bonus temporaire qu'on peut relancer : l'ancien est toujours retiré avant le nouveau. */
    private static final class Timed {
        private BukkitTask task;
        private Runnable revert;
        void set(int ticks, Runnable apply, Runnable undo) {
            clear();
            apply.run();
            revert = undo;
            task = Kit.later(ticks, this::clear);
        }
        void clear() {
            if (task != null) task.cancel();
            Runnable r = revert;
            task = null; revert = null;
            if (r != null) r.run();
        }
    }

    private long shieldReadyAt = 0; // passif Bouclier antichoc
    private final Stacks dents = new Stacks(3, 4000);
    private final Timed dentAS = new Timed();
    private final Map<UUID, Timed> broken = new HashMap<>();

    public Vi() {
        super("vi", "Vi", ChampionRole.JUNGLE,
                new ChampionStats(655, 61, 0, 30, 32, 0.644, 0, 340, 10, 10));
        getStats().setGrowthStats(105, 3.5, 4.7, 2.05, 0.02, 1);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(10, ResourceSystem.ResourceType.MANA, 295, 65, 8, 0.65);
    }

    /** Un sort vient de toucher : bouclier de 10 % des PV max s'il est prêt. */
    private void blastShield(Player c) {
        long now = System.currentTimeMillis();
        if (now < shieldReadyAt) return;
        shieldReadyAt = now + (long) (1000 * Kit.byLevel(c, 16, 12));
        Kit.shield(c, c, 0.10 * getStats().getFinalMaxHP(), 60);
        Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 0.8f, 1.4f);
    }

    /** Coups fracassants : le 3e coup sur la même cible brise son armure. */
    private void dent(Player c, LivingEntity t) {
        int rank = Kit.rank(c, 2);
        if (rank <= 0 || dents.add(t) < 3) return;
        dents.consume(t);
        ChampionStats s = getStats();
        double dmg = dentPct(rank, s) * Kit.maxHp(t);
        Kit.phys(c, t, Kit.isChampion(t) ? dmg : Math.min(300, dmg));
        if (t instanceof Player p && Kit.hasChampion(p)) {
            Timed b = broken.computeIfAbsent(p.getUniqueId(), _ -> new Timed());
            b.clear();
            ChampionStats ts = Kit.stats(p);
            double armor = 0.20 * ts.getFinalArmor();
            b.set(80, () -> ts.addBonusArmor(-armor), () -> ts.addBonusArmor(armor));
        }
        double as = Kit.at(rank, 0.30, 0.35, 0.40, 0.45, 0.50);
        dentAS.set(80, () -> s.addBonusAttackSpeed(as), () -> s.addBonusAttackSpeed(-as));
        shieldReadyAt -= 4000;
        Kit.impact(t, Material.PINK_STAINED_GLASS);
        Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 0.6f, 1.4f);
    }

    private static double dentPct(int rank, ChampionStats s) {
        return Kit.at(rank, 0.04, 0.05, 0.06, 0.07, 0.08) + 0.035 * s.getBonusAD() / 100;
    }

    @Override public void onTick(Player self) {
        setLolAttackRange(EmpoweredAttack.isArmed(self.getUniqueId()) ? 175 : 125);
    }

    class AA extends BasicAttackAbility {
        AA() { super("vi", Material.NETHERITE_INGOT, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { dent(c, t); }
    }

    class Q extends BaseAbility {
        private BukkitTask charging;
        private int charge; // ticks de charge
        Q() {
            super("q_vi", "Brise-coffre", Material.IRON_BLOCK, AbilitySlot.Q,
                    new double[]{12, 10.5, 9, 7.5, 6}, 7.25, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
            previewLine(7.25, 1.1);
        }
        private double dmg(ChampionStats s, double f) {
            return (Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.60 * s.getBonusAD()) * (1 + 1.5 * f);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (charging != null) { release(c, s); return; }
            charge = 0;
            overrideCost(0);
            charging = Kit.channel(c, 80, 1, false, i -> {
                charge = i;
                if (i % 5 == 0) {
                    Kit.slow(c, 0.15, 7);
                    Kit.msg(c, String.format("👊 Charge : %.0f%% (relance pour frapper)", Math.min(1, i / 25.0) * 100), NamedTextColor.LIGHT_PURPLE);
                }
            }, done -> { // relâché trop tard ou interrompu : moitié du mana rendue
                stop(c, s);
                Kit.resource(c, getResourceCost() / 2);
                if (!done) reduceCooldown(c, getRemainingCooldown(c) - 3);
            });
            Kit.sound(c, Sound.BLOCK_PISTON_EXTEND, 1f, 0.7f);
        }
        private void stop(Player c, ChampionStats s) {
            charging = null;
            clearCostOverride();
            triggerCooldown(c, s);
        }
        private void release(Player c, ChampionStats s) {
            charging.cancel();
            stop(c, s);
            double f = Math.min(1, charge / 25.0), dmg = dmg(s, f);
            Vector dir = Kit.facing(c);
            Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.8f);
            Kit.dashThrough(c, dir, 2.5 + 4.75 * f, 14.5, 0.9, e -> {
                Kit.phys(c, e, dmg);
                dent(c, e);
                blastShield(c);
                Kit.impact(e, Material.PINK_STAINED_GLASS);
                if (!Kit.isChampion(e)) { Kit.pull(e, c.getLocation().add(dir.clone().multiply(2)), 1.5, 8); return false; }
                Kit.knockup(e, 15);
                Kit.push(e, dir, 1.5, 6, null);
                return true;
            }, null);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge un coup (1,25 s au maximum de puissance), relance pour te ruer : %.0f à %.0f dégâts physiques. S'arrête sur un champion et le repousse (0,75 s).",
                    dmg(s, 0), dmg(s, 1));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_vi", "Coups fracassants", Material.CRACKED_STONE_BRICKS, AbilitySlot.W,
                    new double[]{0.5}, 0, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            cancelCast();
            Kit.msg(c, "Coups fracassants est passif", NamedTextColor.GRAY);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : le 3e coup sur une cible inflige %.1f%% de ses PV max, réduit son armure de 20%% et donne %.0f%% de vitesse d'attaque (4 s).",
                    dentPct(getLevel(), s) * 100, Kit.at(getLevel(), 30, 35, 40, 45, 50));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_vi", "Force implacable", Material.PISTON, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 0, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{26, 32, 38, 44, 50};
            maxCharges = 2; chargeLockout = 1;
        }
        private double flat(ChampionStats s) { return Kit.at(getLevel(), 10, 35, 60, 85, 110) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double flat = flat(s);
            EmpoweredAttack.arm(c, 6000, (a, target, normal) -> {
                Vector dir = Kit.toward(a.getLocation(), target.getLocation());
                Kit.phys(a, target, flat + 1.10 * normal);
                blastShield(a);
                Kit.beam(target.getLocation().add(0, 1, 0), dir, 4, Material.PINK_STAINED_GLASS, 5);
                for (var e : Kit.enemies(a, target.getLocation(), 6)) { // cône derrière la cible
                    if (e.equals(target)) continue;
                    if (Kit.toward(a.getLocation(), e.getLocation()).dot(dir) > 0.85
                            && Kit.flatDistance(a.getLocation(), e.getLocation()) <= 6.65) Kit.phys(a, e, flat + 1.10 * s.getFinalAD());
                }
                Kit.sound(a, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.5f);
                return true;
            });
            setLolAttackRange(175);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque (6 s) : %.0f dégâts physiques à la cible et aux ennemis derrière elle. 2 charges.",
                    flat(s) + 1.10 * s.getFinalAD());
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_vi", "Mise en demeure", Material.IRON_CHAIN, AbilitySlot.R,
                    new double[]{140, 115, 90}, 8, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.90 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player target = Kit.aimedChampion(c, 8.65);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Kit.reveal(c, target, 60);
            Kit.msg(target, "👊 Vi fonce sur toi !", NamedTextColor.RED);
            Kit.later(5, () -> {
                if (!Kit.alive(c) || !Kit.alive(target)) return;
                Set<UUID> passed = new HashSet<>();
                BukkitTask path = Kit.repeat(0, 1, 42, i -> { // ennemis traversés
                    if (!Kit.alive(c)) return;
                    for (var e : Kit.enemies(c, c.getLocation(), 1.6)) {
                        if (e.equals(target) || !passed.add(e.getUniqueId())) continue;
                        Kit.phys(c, e, dmg);
                        Kit.knockback(e, c.getLocation(), 3.5, 14);
                        Kit.stun(e, 15);
                    }
                });
                Kit.dashTo(c, target, 11, () -> {
                    path.cancel();
                    Kit.knockup(target, 26);
                    blastShield(c);
                    Kit.later(15, () -> {
                        if (!Kit.alive(c) || !Kit.alive(target)) return;
                        Kit.phys(c, target, dmg);
                        Kit.burst(target.getLocation(), Material.PINK_STAINED_GLASS, 1.5);
                        Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
                    });
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Poursuit un champion et le projette en l'air 1,3 s : %.0f dégâts physiques. Les ennemis traversés subissent les mêmes dégâts et sont repoussés et étourdis.", dmg(s));
        }
    }
}
