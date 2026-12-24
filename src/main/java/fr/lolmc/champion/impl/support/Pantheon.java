package fr.lolmc.champion.impl.support;

import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx;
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

    /** Lance à pointe d'or, tenue par le milieu. */
    private static final List<Fx.Part> SPEAR = List.of(
            new Fx.Part(Material.STRIPPED_OAK_LOG, 0, 0, -0.2, 0.1, 0.1, 2.4), new Fx.Part(Material.GOLD_BLOCK, 0, 0, 1.2, 0.28, 0.09, 0.5),
            new Fx.Part(Material.YELLOW_CONCRETE, 0, 0, 1.6, 0.14, 0.07, 0.4), new Fx.Part(Material.RED_CONCRETE, 0, 0, 0.85, 0.2, 0.2, 0.16),
            new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0, 0.7, 0.45, 0.45, 2.2));
    /** Bouclier rond : bronze, cercle d'or et cimier rouge (centre du bouclier à l'origine). */
    private static final List<Fx.Part> AEGIS = List.of(
            new Fx.Part(Material.WAXED_CUT_COPPER, 0, 0, 0, 1.1, 1.3, 0.12), new Fx.Part(Material.WAXED_CUT_COPPER, 0, 0, 0, 1.4, 0.9, 0.11),
            new Fx.Part(Material.GOLD_BLOCK, 0, 0.7, 0, 0.9, 0.12, 0.16), new Fx.Part(Material.GOLD_BLOCK, 0, -0.7, 0, 0.9, 0.12, 0.16),
            new Fx.Part(Material.GOLD_BLOCK, 0.75, 0, 0, 0.12, 0.8, 0.16), new Fx.Part(Material.GOLD_BLOCK, -0.75, 0, 0, 0.12, 0.8, 0.16),
            new Fx.Part(Material.RED_CONCRETE, 0, 0, 0.08, 0.18, 1.1, 0.06), new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0.12, 0.4, 0.4, 0.1));
    private static final List<Fx.Part> CONE_EDGE = List.of(new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0.08, 2.7, 0.12, 0.1, 5.1));

    private static float yaw(Vector dir) { return (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())); }
    /** Couloir au sol de 1,2 bloc de large. */
    private static List<Fx.Part> lane(double length) {
        return List.of(new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0.05, length / 2, 1.2, 0.03, length),
                new Fx.Part(Material.GOLD_BLOCK, 0.6, 0.07, length / 2, 0.06, 0.06, length), new Fx.Part(Material.GOLD_BLOCK, -0.6, 0.07, length / 2, 0.06, 0.06, length));
    }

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
        if (++will < 5) return;
        Kit.msg(c, "🔥 Ardeur mortelle prête !", NamedTextColor.GOLD);
        Fx.rise(c, Material.GOLD_BLOCK, 8);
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
        private Fx.Model lane, held;
        private void clearAim() {
            if (lane != null) { lane.remove(); lane = null; }
            if (held != null) { held.remove(); held = null; }
        }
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
            clearAim();
            channel = Kit.channel(c, 80, 1, false, tick -> {
                if (tick % 5 == 0) Kit.slow(c, 0.10, 6);
                Location at = c.getLocation();
                Vector side = new Vector(-Kit.facing(c).getZ(), 0, Kit.facing(c).getX()).multiply(0.5);
                if (tick == 0) { // portée d'estoc, puis de lancer après 0,35 s
                    lane = Fx.model(at, at.getYaw(), 1, 82, lane(5.75));
                    held = Fx.model(at, at.getYaw(), 1, 82, SPEAR);
                } else if (tick == 7) { lane.remove(); lane = Fx.model(at, at.getYaw(), 1, 76, lane(12)); }
                lane.move(at); lane.pose(at.getYaw(), 0, 1, 1);
                held.move(at.clone().add(side).add(0, 1.5, 0)); held.pose(at.getYaw(), at.getPitch(), 1, 1);
            }, done -> {
                clearAim();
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
            clearAim();
            deferCooldown();
            end(c, s);
            double bonus = useWill() ? Kit.byLevel(c, 20, 240) + 1.15 * s.getBonusAD() : 0;
            if (System.currentTimeMillis() - startedAt <= 350) { // estoc (moins de 0,35 s) : 60 % de la recharge rendue
                reduceCooldown(c, getRemainingCooldown(c) * 0.60);
                for (var e : Kit.inLine(c, c.getLocation(), Kit.facing(c), 5.75, 0.6)) Kit.phys(c, e, damage(e, s, 0, bonus, 1));
                Fx.thrust(c.getLocation().add(0, 1, 0), Kit.facing(c), 5.75, 0.5, Material.GOLD_BLOCK);
                Fx.thrust(c.getLocation().add(0, 1, 0), Kit.facing(c), 5.75, 1.2, Material.ORANGE_STAINED_GLASS);
                Kit.sound(c, Sound.ITEM_TRIDENT_HIT, 1f, 1.2f);
                return;
            }
            double ap = 0.50 * s.getFinalAP();
            boolean[] first = {true};
            Location from = c.getEyeLocation();
            Vector step = from.getDirection().multiply(1.35);
            Fx.Model spear = Fx.model(from, from.getYaw(), 1.2, 14, SPEAR);
            spear.pose(from.getYaw(), from.getPitch(), 1.2, 1);
            Kit.repeat(0, 1, 9, i -> { if (spear.alive()) spear.move(from.clone().add(step.clone().multiply(Math.min(i + 1, 8.9)))); });
            Kit.shotFrom(c, from, from.getDirection(), 12, 0.6, 27, true, null, null, e -> {
                Fx.cut(e, Material.GOLD_BLOCK, 1);
                double k = first[0] ? 1 : 0.5;
                first[0] = false;
                Kit.phys(c, e, damage(e, s, ap, bonus, k));
            }, (hits, end) -> {
                spear.remove();
                Fx.scatter(end, 0.8, Material.ORANGE_STAINED_GLASS, 8);
            });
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
            Fx.trail(c, Material.ORANGE_STAINED_GLASS, 12);
            Kit.dashTo(c, target, 14, () -> {
                Location blow = c.getLocation().add(Kit.toward(c.getLocation(), target.getLocation()).multiply(0.9)).add(0, 1, 0);
                Fx.Model shield = Fx.model(blow, yaw(Kit.toward(c.getLocation(), target.getLocation())), 0.4, 10, AEGIS);
                Kit.later(1, () -> shield.pose(yaw(Kit.toward(c.getLocation(), target.getLocation())), 0, 1.3, 3));
                Fx.wave(target.getLocation(), 1.4, Material.YELLOW_STAINED_GLASS, 8);
                Fx.itemOn(target, Material.BELL, 2.75, 0.6, 20); // étourdi 1 s
                double d = pct * Kit.maxHp(target);
                Kit.phys(c, target, Kit.isChampion(target) ? d : Math.max(60, Math.min(150, d)));
                Kit.stun(target, 20);
                Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 0.7f);
                if (!strong) return;
                List<Display> ready = Fx.itemOn(c, Material.GOLDEN_SWORD, 2.75, 0.8, 80);
                EmpoweredAttack.arm(c, 4000, (a, e, normal) -> { // 3 coups
                    Fx.clear(ready);
                    Fx.cut(e, Material.GOLD_BLOCK, 3);
                    double hit = Kit.byLevel(a, 0.40, 0.55) * s.getFinalAD();
                    Kit.phys(a, e, hit);
                    Kit.repeat(3, 3, 2, i -> { if (Kit.alive(a) && Kit.alive(e)) { Kit.phys(a, e, hit); Fx.cut(e, Material.YELLOW_STAINED_GLASS, 1); } });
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
        private List<Fx.Model> shield = List.of(); // bouclier et bords du cône
        private void clearShield() { shield.forEach(Fx.Model::remove); }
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
            float yaw = yaw(dir);
            clearShield();
            shield = List.of(Fx.model(c.getLocation(), yaw, 1.15, 33, AEGIS),
                    Fx.model(c.getLocation(), yaw - 30, 1, 33, CONE_EDGE), Fx.model(c.getLocation(), yaw + 30, 1, 33, CONE_EDGE));
            // 12 coups de 8,3 % AD en 1,5 s (un toutes les 0,125 s) ; les contrôles ne l'interrompent pas
            task = Kit.repeat(0, 1, 31, tick -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { finish(c, s, false); return; }
                if (tick == 30) { finish(c, s, true); return; }
                shield.get(0).move(c.getLocation().add(dir.clone().multiply(0.95)).add(0, 0.75, 0));
                shield.get(1).move(c.getLocation()); shield.get(2).move(c.getLocation());
                if (tick * 2 % 5 >= 2) return;
                for (var e : fixedCone(c, dir, 5.25, 60)) Kit.phys(c, e, 0.083 * s.getFinalAD() * (Kit.isMinion(e) ? 0.5 : 1));
                Vector jab = dir.clone().rotateAroundY(Math.toRadians((tick * 37 % 50) - 25));
                Fx.thrust(c.getLocation().add(0, 1.1, 0), jab, 5.25, 0.22, Material.GOLD_BLOCK);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.5f, 1.5f);
            });
        }
        private void finish(Player c, ChampionStats s, boolean slam) {
            hold.close();
            if (task != null) { task.cancel(); task = null; }
            clearShield();
            Vector dir = guard;
            guard = null;
            clearCostOverride();
            triggerCooldown(c, s);
            if (!slam || dir == null || !Kit.alive(c)) return;
            for (var e : fixedCone(c, dir, 5.25, 60)) Kit.phys(c, e, slam(s));
            Fx.slash(c.getLocation().add(0, 0.8, 0), dir, 5.25, 60, Material.ORANGE_STAINED_GLASS);
            Fx.Model bash = Fx.model(c.getLocation().add(dir.clone().multiply(0.95)).add(0, 0.9, 0), yaw(dir), 1.15, 9, AEGIS);
            Kit.repeat(1, 1, 7, i -> bash.move(c.getLocation().add(dir.clone().multiply(0.95 + 0.6 * i)).add(0, 0.9, 0))); // le coup traverse le cône
            Fx.crack(c.getLocation(), dir, 5, Material.GOLD_BLOCK, 5);
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 0.5f);
            if (!strong) return;
            double res = Kit.byLevel(c, 5, 30) + 0.025 * s.getBonusHP();
            Kit.resist(c, res, res, 80);
            Kit.speed(c, 0.60, 30);
            Fx.shield(c, Material.YELLOW_STAINED_GLASS, 80);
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
            Fx.orbit(c, Material.GOLDEN_SWORD, 4, 1.3, 42);
            // 0,1 s de lancement et 2 s de canalisation
            Kit.channel(c, 42, 1, true, i -> {
                if (i % 10 == 0) Kit.ring(c.getLocation(), 1.4, Material.ORANGE_STAINED_GLASS, 11);
                if (i % 14 == 0) Fx.rise(c, Material.YELLOW_STAINED_GLASS, 8);
            }, done -> {
                triggerCooldown(c, s);
                if (!done) { reduceCooldown(c, getRemainingCooldown(c) - 30); return; } // annulé : 30 s
                fall(c, at, dmg, spear);
            });
        }
        /** Météore : bouclier en avant, traîne de flammes. */
        private static final List<Fx.Part> METEOR = List.of(
                new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0.9, 1.1, 1.1, 0.2), new Fx.Part(Material.WAXED_CUT_COPPER, 0, 0, 0.75, 1.4, 1.4, 0.15),
                new Fx.Part(Material.RED_CONCRETE, 0, 0, 1.02, 0.25, 0.9, 0.1), new Fx.Part(Material.MAGMA_BLOCK, 0, 0, 0, 0.9, 0.9, 1.3),
                new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0, -0.6, 1.5, 1.5, 2.4), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, -1.4, 1.0, 1.0, 3.0),
                new Fx.Part(Material.RED_STAINED_GLASS, 0, 0, -2.6, 0.6, 0.6, 3.4));
        /** Disparaît, sa lance frappe d'abord, puis il s'écrase au point visé. */
        private void fall(Player c, Location at, double dmg, double spear) {
            // Seconde canalisation de 2,25 s : lance à 1 s, onde de choc de 1,55 s à 2,25 s, puis il touche terre
            Vector dir = Kit.toward(c.getLocation(), at);
            float yaw = yaw(dir);
            Kit.untargetable(c, 45);
            Kit.stun(c, 45);
            Fx.pillar(c.getLocation(), 1.4, 12, Material.YELLOW_STAINED_GLASS, 14); // il bondit vers le ciel
            Fx.wave(c.getLocation(), 2, Material.ORANGE_STAINED_GLASS, 9);
            Kit.ring(at, 4.5, Material.ORANGE_STAINED_GLASS, 45);
            Fx.disc(at, 4.5, Material.ORANGE_STAINED_GLASS, 45);
            Kit.ring(at, 2.25, Material.RED_STAINED_GLASS, 45);
            Kit.later(16, () -> { // la lance part à 0,8 s et vole 0,2 s
                if (!Kit.alive(c)) return;
                Fx.Model lance = Fx.model(at.clone().add(0, 14, 0), yaw, 2, 30, SPEAR);
                lance.pose(yaw, 80, 2, 1);
                Kit.repeat(0, 1, 5, i -> lance.move(at.clone().add(0, 1.6 + 3.1 * (4 - i), 0))); // reste plantée jusqu'à l'atterrissage
            });
            Kit.blast(c, at, 1.25, 20, Material.GOLD_BLOCK, hits -> {
                for (var e : hits) { Kit.phys(c, e, spear); Kit.slow(e, 0.50, 40); }
            });
            Kit.later(31, () -> { // il fond sur la zone en ouvrant une traînée de feu
                if (!Kit.alive(c) || Kit.champ(c) != Pantheon.this) return;
                Location start = at.clone().subtract(dir.clone().multiply(13.5));
                Fx.crack(start, dir, 13.5, Material.MAGMA_BLOCK, 12);
                Fx.Model meteor = Fx.model(start.clone().add(0, 12, 0), yaw, 1.6, 18, METEOR);
                meteor.pose(yaw, 40, 1.6, 1);
                Kit.repeat(0, 1, 14, i -> {
                    double k = (i + 1) / 14.0;
                    meteor.move(start.clone().add(dir.clone().multiply(13.5 * k)).add(0, 12 * (1 - k) + 0.6, 0));
                    if (i == 13) meteor.remove();
                });
            });
            Kit.later(45, () -> {
                if (!Kit.alive(c) || Kit.champ(c) != Pantheon.this) return;
                Kit.cleanse(c);
                Kit.blinkTo(c, at);
                for (var e : Kit.enemies(c, at, 4.5)) // pleins dégâts au centre, moitié au bord
                    Kit.magic(c, e, Kit.flatDistance(at, e.getLocation()) <= 2.25 ? dmg : dmg * 0.5);
                will = 5;
                Fx.explode(at, 4.5, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
                Fx.spikes(at, 2.25, 10, Material.GOLD_BLOCK, 8); // centre : pleins dégâts
                Fx.pillar(at, 1.6, 7, Material.YELLOW_STAINED_GLASS, 12);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : %.0f%% de pénétration d'armure. Canalise 2 s puis s'écrase au loin 2,25 s plus tard : %.0f dégâts magiques au centre, moitié au bord. "
                    + "Rend l'Ardeur mortelle.", Kit.at(getLevel(), 10, 20, 30), dmg(s));
        }
    }
}
