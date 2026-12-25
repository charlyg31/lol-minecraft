package fr.lolmc.champion.impl.jungle;

import org.bukkit.Location;
import java.util.List;
import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.SkinFx;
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

    /** Gantelet Hextech, poing vers l'avant. */
    private static final List<Fx.Part> FIST = List.of(
            new Fx.Part(Material.POLISHED_DEEPSLATE, 0, 0, 0, 0.6, 0.5, 0.6), new Fx.Part(Material.CUT_COPPER, 0, 0.06, 0.38, 0.64, 0.36, 0.24),
            new Fx.Part(Material.CUT_COPPER, 0, 0, -0.55, 0.72, 0.62, 0.5), new Fx.Part(Material.POLISHED_DEEPSLATE, -0.36, -0.1, 0.2, 0.16, 0.22, 0.42),
            new Fx.Part(Material.PINK_STAINED_GLASS, 0, 0.27, -0.2, 0.24, 0.14, 0.7));

    /** Place du gantelet : juste devant Vi. */
    private static Location fistSpot(Player c, double ahead) { return c.getLocation().add(0, 0.9, 0).add(Kit.facing(c).multiply(ahead)); }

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
        Fx.shield(c, Material.PINK_STAINED_GLASS, 60);
        Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 0.8f, 1.4f);
    }

    /** Coups fracassants : le 3e coup sur la même cible brise son armure. */
    private void dent(Player c, LivingEntity t) {
        int rank = Kit.rank(c, 2);
        if (rank <= 0 || dents.add(t) < 3) return;
        dents.consume(t);
        SkinFx.proc(c, 2, t);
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
        Fx.cut(t, Material.PINK_STAINED_GLASS, 3); // armure brisée
        Fx.scatter(t.getLocation().add(0, 0.6, 0), 1.3, Material.IRON_BLOCK, 7);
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
        private Fx.Model fist;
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
            fist = Fx.model(fistSpot(c, 0.9), c.getLocation().getYaw(), 0.6, 100, FIST);
            charging = Kit.channel(c, 80, 1, false, i -> {
                charge = i;
                fist.move(fistSpot(c, 0.9)); // le gantelet grossit avec la charge
                if (i % 2 == 0) fist.pose(c.getLocation().getYaw(), 0, 0.6 + 0.8 * Math.min(1, i / 25.0), 2);
                if (i == 25) Fx.rise(c, Material.PINK_STAINED_GLASS, 8); // pleine puissance
                if (i % 5 == 0) {
                    Kit.slow(c, 0.15, 7);
                    Kit.msg(c, String.format("👊 Charge : %.0f%% (relance pour frapper)", Math.min(1, i / 25.0) * 100), NamedTextColor.LIGHT_PURPLE);
                }
            }, done -> { // relâché trop tard ou interrompu : moitié du mana rendue
                fist.remove();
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
            double dist = 2.5 + 4.75 * f, speed = 14.5 + 0.9 * f;
            Fx.Model punch = fist;
            float yaw = c.getLocation().setDirection(dir).getYaw();
            punch.pose(yaw, 0, 1.4, 1);
            int last = (int) (dist / speed * 20) + 3;
            Kit.repeat(0, 1, last + 1, i -> { // le poing mène la ruée
                if (i == last || !Kit.alive(c)) punch.remove();
                else punch.move(c.getLocation().add(0, 0.9, 0).add(dir.clone().multiply(1.1)));
            });
            Fx.trail(c, Material.PINK_STAINED_GLASS, last);
            Kit.dashThrough(c, dir, dist, speed, 0.9, e -> {
                Kit.phys(c, e, dmg);
                dent(c, e);
                blastShield(c);
                Fx.wave(e.getLocation().add(0, 0.6, 0), 1.6, Material.PINK_STAINED_GLASS, 7);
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
        private List<Display> mark; // coup prêt, retiré à l'impact
        private double flat(ChampionStats s) { return Kit.at(getLevel(), 10, 35, 60, 85, 110) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double flat = flat(s);
            if (mark != null) Fx.clear(mark);
            mark = Fx.itemOn(c, Material.PISTON, 2.7, 0.7, 120);
            EmpoweredAttack.arm(c, 6000, (a, target, normal) -> {
                Fx.clear(mark);
                Vector dir = Kit.toward(a.getLocation(), target.getLocation());
                Kit.phys(a, target, flat + 1.10 * normal);
                blastShield(a);
                Location from = a.getLocation(); // onde en cône, de la portée exacte des dégâts
                Fx.slash(from.clone().add(0, 1, 0), dir, 6.5, 64, Material.PINK_STAINED_GLASS);
                Fx.slash(from.clone().add(0, 1, 0), dir, 3.8, 64, Material.PINK_STAINED_GLASS);
                for (int k = -1; k <= 1; k++) Fx.crack(from.clone().add(dir), dir.clone().rotateAroundY(0.4 * k), 5.3, Material.COBBLED_DEEPSLATE, 6);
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
            List<Display> hunted = new java.util.ArrayList<>(Fx.itemOn(target, Material.TARGET, 2.7, 0.8, 60)); // proie désignée
            hunted.addAll(Fx.ringOn(target, 1.2, Material.PINK_STAINED_GLASS, 60));
            Kit.later(5, () -> {
                if (!Kit.alive(c) || !Kit.alive(target)) { Fx.clear(hunted); return; }
                Fx.Model fist = Fx.model(fistSpot(c, 1.1), c.getLocation().getYaw(), 1.4, 60, FIST);
                Set<UUID> passed = new HashSet<>();
                BukkitTask path = Kit.repeat(0, 1, 42, i -> { // ennemis traversés
                    if (i == 41 || !Kit.alive(c) || !Kit.alive(target)) { fist.remove(); Fx.clear(hunted); return; }
                    Vector to = Kit.toward(c.getLocation(), target.getLocation());
                    fist.move(c.getLocation().add(0, 0.9, 0).add(to.clone().multiply(1.1)));
                    if (i % 2 == 0) {
                        fist.pose(c.getLocation().setDirection(to).getYaw(), 0, 1.4, 2);
                        Fx.trail(c, Material.PINK_STAINED_GLASS, 2);
                    }
                    for (var e : Kit.enemies(c, c.getLocation(), 1.6)) {
                        if (e.equals(target) || !passed.add(e.getUniqueId())) continue;
                        Kit.phys(c, e, dmg);
                        Kit.knockback(e, c.getLocation(), 3.5, 14);
                        Kit.stun(e, 15);
                    }
                });
                Kit.dashTo(c, target, 11, () -> {
                    path.cancel();
                    Fx.clear(hunted);
                    Kit.slow(c, 0.95, 21); // Vi reste sur sa proie pendant la prise (1,05 s)
                    Location spot = target.getLocation();
                    Kit.ring(spot, 1.5, Material.PINK_STAINED_GLASS, 15);
                    fist.move(spot.clone().add(0, 0.6, 0));
                    fist.pose(0, -90, 1.6, 2); // uppercut, puis le poing retombe pile à l'instant des dégâts
                    Kit.repeat(0, 1, 23, i -> {
                        if (i == 11) fist.pose(0, 90, 2.4, 3);
                        double h = i <= 5 ? 0.6 + 0.7 * i : i <= 11 ? 4.1 : Math.max(0.9, 4.1 - 1.1 * (i - 11));
                        if (i == 22 || !Kit.alive(c)) fist.remove(); else fist.move(spot.clone().add(0, h, 0));
                    });
                    Kit.knockup(target, 26);
                    blastShield(c);
                    Kit.later(15, () -> {
                        if (!Kit.alive(c) || !Kit.alive(target)) return;
                        Kit.phys(c, target, dmg);
                        Fx.explode(target.getLocation(), 2, Material.PINK_STAINED_GLASS, Material.COBBLED_DEEPSLATE);
                        for (int k = 0; k < 4; k++) Fx.crack(target.getLocation(), new Vector(1, 0, 0).rotateAroundY(Math.PI / 2 * k + 0.5), 3, Material.COBBLED_DEEPSLATE, 12);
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
