package fr.lolmc.champion.impl.jungle;

import java.util.ArrayList;
import org.bukkit.entity.Display;
import java.util.List;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Husk;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Wukong, valeurs du wiki LoL. */
public final class Wukong extends BaseChampion {

    // Passif Peau de pierre : armure et régénération, doublées puis plus à chaque cumul (5 max, 5 s)
    private int stone = 0;
    private long stoneUntil;
    private double armorApplied;

    private double qRange = 0;              // portée ajoutée tant qu'Écrasement est prêt
    private Summon clone;
    private double clonePct;
    private boolean cloneQ = false;
    private LivingEntity lastTarget;        // le clone attaque en priorité le dernier ennemi blessé
    private BukkitTask spin;
    private final List<Display> qReady = new ArrayList<>(); // bâton au-dessus de la tête tant qu'Écrasement est prêt

    /** Bâton géant : manche rouge, embouts dorés, le long de l'axe avant. */
    private static List<Fx.Part> staff(double half, double y) {
        return List.of(new Fx.Part(Material.RED_CONCRETE, 0, y, 0, 0.22, 0.22, half * 1.5),
                new Fx.Part(Material.GOLD_BLOCK, 0, y, half * 0.87, 0.36, 0.36, half * 0.26), new Fx.Part(Material.GOLD_BLOCK, 0, y, -half * 0.87, 0.36, 0.36, half * 0.26));
    }
    private static final List<Fx.Part> SLAM = List.of(new Fx.Part(Material.RED_CONCRETE, 0, 0, 1.4, 0.25, 0.25, 2.6), new Fx.Part(Material.GOLD_BLOCK, 0, 0, 3, 0.45, 0.45, 0.8));
    /** Nuage doré sous les pieds pendant la ruée. */
    private static final List<Fx.Part> CLOUD = List.of(new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0.1, 0, 1.4, 0.3, 1.6), new Fx.Part(Material.WHITE_WOOL, 0.4, 0.12, -0.5, 0.7, 0.35, 0.7),
            new Fx.Part(Material.WHITE_WOOL, -0.4, 0.12, -0.5, 0.7, 0.35, 0.7), new Fx.Part(Material.WHITE_WOOL, 0, 0.1, 0.6, 0.8, 0.3, 0.6));

    public Wukong() {
        super("wukong", "Wukong", ChampionRole.JUNGLE,
                new ChampionStats(610, 66, 0, 31, 28, 0.69, 0, 340, 1.75, 5.5));
        getStats().setGrowthStats(99, 3.5, 4.7, 2.05, 0.03, 0.65);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 330, 65, 8, 0.8);
    }

    private boolean cloneAlive() { return clone != null && clone.alive(); }

    @Override public void onTick(Player self) {
        if (stone > 0 && System.currentTimeMillis() > stoneUntil) { stone--; stoneUntil = System.currentTimeMillis() + 1000; } // un cumul perdu par seconde
        double armor = Kit.byLevel(self, 4.5, 10) * (1 + stone);
        if (armor != armorApplied) { getStats().addBonusArmor(armor - armorApplied); armorApplied = armor; }
        getHPSystem().tickRegenForced(Kit.maxHp(self) * 0.0035 * (1 + stone) / 20); // par 5 s, versé toutes les 5 ticks
        if (qRange > 0 && !EmpoweredAttack.isArmed(self.getUniqueId())) { setQRange(0); Fx.clear(qReady); }
        if (cloneAlive() && Kit.alive(lastTarget)) clone.focus(lastTarget);
    }

    private void setQRange(double v) { setAutoAttackRange(getAutoAttackRange() + v - qRange); qRange = v; }

    // Compte aussi les coups du clone, attribués à Wukong
    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        lastTarget = target;
        getAbility(1).reduceCooldown(self, 0.5);
        if (!Kit.isChampion(target) && !Kit.isMonster(target)) return;
        stone = Math.min(5, stone + 1);
        stoneUntil = System.currentTimeMillis() + 5000;
    }

    @Override public void onDeath(Player self, Player killer) {
        stone = 0;
        setQRange(0);
        Fx.clear(qReady);
        if (spin != null) { spin.cancel(); spin = null; }
    }

    // Lancer un autre sort arrête Cyclone
    @Override public void onAbilityCast(Player self, int slot) {
        if (slot != 4 && spin != null) { spin.cancel(); spin = null; }
    }

    class AA extends BasicAttackAbility {
        AA() { super("wukong", Material.BLAZE_ROD, 3.05, DamageType.PHYSICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_wukong", "Écrasement", Material.GOLDEN_SHOVEL, AbilitySlot.Q,
                    new double[]{8, 7.5, 7, 6.5, 6}, 3, 0, DamageType.PHYSICAL);
            resourceCost = 20;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 20, 45, 70, 95, 120) + 0.50 * s.getBonusAD(); }
        private double shred() { return Kit.at(getLevel(), 0.10, 0.15, 0.20, 0.25, 0.30); }
        void smash(Player c, LivingEntity t, double mult) {
            Kit.phys(c, t, dmg(getStats()) * mult);
            Kit.shredArmor(t, shred(), 60);
            // Le bâton s'abat sur la cible
            Location at = t.getLocation(), from = at.clone().subtract(Kit.toward(c.getLocation(), at).multiply(2.6)).add(0, 0.5, 0);
            from.setDirection(Kit.toward(c.getLocation(), at));
            Fx.Model staff = Fx.model(from, from.getYaw(), 1, 12, SLAM);
            staff.pose(from.getYaw(), -100, 1, 1);
            Kit.later(2, () -> staff.pose(from.getYaw(), 5, 1, 3));
            Kit.later(5, () -> { Fx.crack(at, from.getDirection(), 2.5, Material.GOLD_BLOCK, 8); Fx.scatter(at, 1.4, Material.YELLOW_STAINED_GLASS, 8); });
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            setQRange(Kit.at(getLevel(), 1.35, 1.45, 1.55, 1.65, 1.75));
            cloneQ = cloneAlive();
            EmpoweredAttack.arm(c, 5000, (a, target, normal) -> {
                setQRange(0);
                Fx.clear(qReady);
                smash(a, target, 1);
                Kit.sound(a, Sound.ITEM_MACE_SMASH_GROUND, 0.8f, 1.2f);
                return false;
            });
            Fx.clear(qReady);
            qReady.addAll(Fx.itemOn(c, Material.BLAZE_ROD, 2.8, 0.9, 100));
            Fx.rise(c, Material.YELLOW_STAINED_GLASS, 6);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_GOLD, 1f, 0.8f);
            Kit.msg(c, "🐒 Écrasement prêt", NamedTextColor.GOLD);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque : portée accrue, +%.0f dégâts physiques et armure réduite de %.0f%% (3 s). "
                    + "Chaque coup de Wukong ou de son clone réduit la recharge de 0,5 s.", dmg(s), shred() * 100);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_wukong", "Guerrier espiègle", Material.PLAYER_HEAD, AbilitySlot.W,
                    new double[]{22, 21, 20, 19, 18}, 3, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{60, 55, 50, 45, 40};
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (Kit.immobilized(c)) { cancelCast(); return; }
            clonePct = Kit.at(getLevel(), 0.35, 0.40, 0.45, 0.50, 0.55);
            cloneQ = false;
            if (cloneAlive()) clone.end();
            clone = Summon.of(c, c.getLocation(), Husk.class, c.getName()).hp(Kit.maxHp(c)).resist(s.getFinalArmor(), s.getFinalMagicResist())
                    .attack(s.getFinalAD() * clonePct, s.getFinalAttackSpeed(), 2.5, DmgType.PHYSICAL).life(80).aggro(8)
                    .onHit((pet, e) -> {
                        if (!cloneQ || !Kit.alive(e)) return;
                        cloneQ = false;
                        ((Q) getAbility(1)).smash(c, e, clonePct);
                    }).spawn();
            var gear = clone.mob().getEquipment();
            if (gear != null) {
                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                if (head.getItemMeta() instanceof SkullMeta m) { m.setOwningPlayer(c); head.setItemMeta(m); }
                gear.setHelmet(head);
                gear.setItemInMainHand(new ItemStack(Material.BLAZE_ROD));
            }
            Fx.sphere(c.getLocation().add(0, 1, 0), 1.2, Material.WHITE_STAINED_GLASS, 14); // nuage de fumée laissé sur place
            Fx.scatter(c.getLocation(), 1.8, Material.WHITE_WOOL, 12);
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1f, 1.2f);
            fr.lolmc.champion.kit.SkinFx.leave(c, 2);
            Stealth.invisible(c, 20);
            Kit.dashForward(c, 3, 9, null);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Wukong se rue, invisible 1 s, et laisse un clone 4 s qui attaque et imite Écrasement et Cyclone à %.0f%% de ses dégâts.",
                    Kit.at(getLevel(), 35, 40, 45, 50, 55));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_wukong", "Nimbus", Material.WIND_CHARGE, AbilitySlot.E,
                    new double[]{10, 9.25, 8.5, 7.75, 7}, 6.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{30, 35, 40, 45, 50};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 7.15);
            if (target == null || Kit.immobilized(c)) { cancelCast(); Kit.msg(c, "Aucune cible à portée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s), as = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            Kit.sound(c, Sound.ENTITY_BREEZE_JUMP, 1f, 1.2f);
            Fx.Model cloud = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 14, CLOUD);
            cloud.ride(c, 1, 12);
            Fx.trail(c, Material.YELLOW_STAINED_GLASS, 8);
            Kit.dashTo(c, target, 14, () -> {
                cloud.remove();
                if (!Kit.hasChampion(c)) return;
                Kit.attackSpeed(c, as, 100);
                int[] extra = {2}; // deux images frappent les ennemis proches
                for (var e : Kit.enemies(c, target.getLocation(), 2.5)) {
                    if (!e.equals(target) && extra[0]-- <= 0) continue;
                    Kit.magic(c, e, dmg);
                    // Chaque image frappe d'un coup de bâton
                    Fx.thrust(c.getLocation().add(0, 1.1, 0), Kit.toward(c.getLocation(), e.getLocation()), 2.4, 0.4, Material.GOLD_BLOCK);
                    Fx.cut(e, Material.YELLOW_STAINED_GLASS, 2);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se rue sur la cible : %.0f dégâts magiques à elle et à deux ennemis proches, puis +%.0f%% de vitesse d'attaque (5 s).",
                    dmg(s), Kit.at(getLevel(), 40, 45, 50, 55, 60));
        }
    }

    class R extends BaseAbility {
        private final Recast recast = new Recast();
        private long castAt;
        R() {
            super("r_wukong", "Cyclone", Material.BREEZE_ROD, AbilitySlot.R,
                    new double[]{130, 120, 110}, 0, 3.15, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double pct() { return Kit.at(getLevel(), 0.01, 0.015, 0.02); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (spin != null) { // relance pendant le tour : l'arrête (après 0,5 s) sans perdre le second lancer
                    if (System.currentTimeMillis() - castAt >= 500) { spin.cancel(); spin = null; }
                    cancelCast(); return;
                }
                if (System.currentTimeMillis() - castAt < 1000) { cancelCast(); return; }
                recast.close(); clearCostOverride(); // la recharge part ici
            } else {
                castAt = System.currentTimeMillis();
                deferCooldown(); overrideCost(0);
                recast.open(160, () -> { clearCostOverride(); triggerCooldown(c, s); });
            }
            spin(c, s);
        }
        private void spin(Player c, ChampionStats s) {
            if (spin != null) spin.cancel();
            double pct = pct(), cap = Kit.at(getLevel(), 50, 100, 150); // 200/400/600 par seconde sur les monstres
            Set<UUID> lifted = new HashSet<>();
            BukkitTask[] self = new BukkitTask[1];
            boolean copy = cloneAlive();
            Fx.Model mine = Fx.model(c.getLocation(), 0, 1, 42, staff(3.15, 1.1)), other = copy ? Fx.model(clone.location(), 0, 1, 42, staff(3.15, 1.1)) : null;
            Kit.repeat(0, 1, 41, i -> { // les bâtons tournent tant que le tour dure
                if (!Kit.alive(c) || i >= 40 || i > 0 && i < 36 && spin != self[0]) { mine.remove(); if (other != null) other.remove(); return; }
                mine.move(c.getLocation());
                if (i % 2 == 0) mine.pose(i * 35, 0, 1, 2);
                if (other == null) return;
                if (!cloneAlive()) { other.remove(); return; }
                other.move(clone.location());
                if (i % 2 == 0) other.pose(i * 35, 0, 1, 2);
            });
            self[0] = spin = Kit.repeat(0, 5, 8, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Kit.speed(c, 0.20, 5);
                Kit.disarm(c, 6);
                whirl(c, c.getLocation(), pct, 0.34375 * s.getFinalAD(), cap, 1, lifted);
                if (cloneAlive()) whirl(c, clone.location(), pct, 0.34375 * s.getFinalAD(), cap, clonePct, lifted);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.8f, 0.8f + i * 0.05f);
                if (i == 7 && spin == self[0]) spin = null;
            });
        }
        private void whirl(Player c, Location at, double pct, double flat, double cap, double mult, Set<UUID> lifted) {
            Kit.ring(at, 3.15, Material.YELLOW_STAINED_GLASS, 6);
            for (var e : Kit.enemies(c, at, 3.3)) {
                double part = pct * Kit.maxHp(e);
                Kit.phys(c, e, ((Kit.isMonster(e) ? Math.min(cap, part) : part) + flat) * mult);
                if (Kit.alive(e) && lifted.add(e.getUniqueId())) Kit.knockup(e, 12);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tournoie 2 s : %.0f dégâts physiques + %.0f%% des PV max au total, projette en l'air (0,6 s) et +20%% de vitesse. "
                    + "Relançable une fois dans les 8 s.", 2.75 * s.getFinalAD(), pct() * 800);
        }
    }
}
