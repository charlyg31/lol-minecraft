package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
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
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Xin Zhao, valeurs du wiki LoL. */
public final class XinZhao extends BaseChampion {

    private int determination = 0;      // passif : 3e coup renforcé
    private int talons = 0;             // attaques restantes de Frappe des trois serres
    private long talonsUntil = 0;
    private LivingEntity challenged;    // cible défiée
    private long challengedUntil = 0, guardUntil = 0;

    private List<Display> talonShown = new ArrayList<>(), challengeShown = new ArrayList<>();
    private Fx.Model guard; // lances dressées autour de lui (R)

    /** Lance pointée vers l'avant, longue de 4 blocs. */
    private static final List<Part> SPEAR = List.of(
            new Part(Material.DARK_OAK_PLANKS, 0, 0, 1.4, 0.12, 0.12, 2.8), new Part(Material.GOLD_BLOCK, 0, 0, 2.85, 0.45, 0.2, 0.2),
            new Part(Material.IRON_BLOCK, 0, 0, 3.3, 0.36, 0.1, 0.8), new Part(Material.IRON_BLOCK, 0, 0, 3.85, 0.16, 0.08, 0.4),
            new Part(Material.RED_CONCRETE, 0, -0.18, 2.7, 0.1, 0.35, 0.1));
    private static final List<Part> GUARD = guard();
    private static List<Part> guard() {
        List<Part> l = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * i / 4, x = Math.cos(a) * 4.5, z = Math.sin(a) * 4.5;
            l.add(new Part(Material.DARK_OAK_PLANKS, x, 0.6, z, 0.1, 1.2, 0.1));
            l.add(new Part(Material.GOLD_BLOCK, x, 1.35, z, 0.22, 0.4, 0.22));
        }
        return l;
    }
    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    private void clearGuard() { if (guard != null) { guard.remove(); guard = null; } }

    public XinZhao() {
        super("xinzhao", "Xin Zhao", ChampionRole.JUNGLE,
                new ChampionStats(620, 63, 0, 35, 32, 0.645, 0, 345, 1.75, 8));
        getStats().setGrowthStats(106, 3, 4.4, 2.05, 0.035, 0.7);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 274, 55, 7.25, 0.45);
    }

    private void challenge(LivingEntity t) {
        if (!Kit.isChampion(t) && !Kit.isMonster(t)) return;
        challenged = t; challengedUntil = System.currentTimeMillis() + 3000;
        Fx.clear(challengeShown);
        if (Kit.alive(t)) challengeShown = Fx.itemOn(t, Material.GOLDEN_HELMET, 2.7, 0.6, 60);
    }
    private boolean isChallenged(LivingEntity t) { return t.equals(challenged) && System.currentTimeMillis() < challengedUntil; }

    /** Détermination : la 3e frappe fait plus mal et soigne. */
    private void determination(Player c, LivingEntity t) {
        if (++determination < 3) return;
        determination = 0;
        ChampionStats s = getStats();
        int[] steps = {6, 11, 16};
        Kit.phys(c, t, Kit.byStep(c, steps, 0.15, 0.30, 0.45, 0.60) * s.getFinalAD() + Kit.byStep(c, steps, 0.05, 0.10, 0.15, 0.20) * s.getFinalAP());
        int[] healSteps = {6, 11};
        Kit.heal(c, c, Kit.byStep(c, healSteps, 0.02, 0.035, 0.05) * s.getFinalMaxHP() + Kit.byStep(c, healSteps, 0.40, 0.50, 0.70) * s.getFinalAP());
        Fx.cut(t, Material.GOLD_BLOCK, 2);
        Fx.rise(c, Material.LIME_STAINED_GLASS, 5);
    }

    /** Garde circulaire : les champions éloignés ne peuvent pas le blesser. */
    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        return System.currentTimeMillis() < guardUntil && attacker != null && attacker.getWorld().equals(self.getWorld())
                && Kit.flatDistance(self.getLocation(), attacker.getLocation()) > 4.5 ? 0 : 1;
    }
    @Override public void onDeath(Player self, Player killer) { determination = 0; talons = 0; guardUntil = 0; Fx.clear(talonShown); clearGuard(); }

    class AA extends BasicAttackAbility {
        AA() { super("xinzhao", Material.IRON_SPEAR, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (Kit.rank(c, 4) > 0) challenge(t);
            determination(c, t);
            if (talons <= 0 || System.currentTimeMillis() > talonsUntil) return;
            talons--;
            talonsUntil = System.currentTimeMillis() + 5000;
            Kit.phys(c, t, ((Q) getAbility(1)).dmg(s));
            for (int i = 2; i <= 4; i++) getAbility(i).reduceCooldown(c, 1);
            showTalons(c);
            Vector dir = Kit.toward(c.getLocation(), t.getLocation());
            Fx.thrust(c.getLocation().add(0, 1.2, 0), dir, Math.max(2, Kit.flatDistance(c.getLocation(), t.getLocation())), 0.35, Material.GOLD_BLOCK);
            if (talons == 0) {
                Kit.knockup(t, 15);
                Fx.wave(t.getLocation(), 1.6, Material.WHITE_STAINED_GLASS, 8);
                Fx.pillar(t.getLocation(), 0.8, 3.5, Material.YELLOW_STAINED_GLASS, 12);
            }
        }
    }

    /** Lance dorée au-dessus de la tête, plus petite à chaque attaque renforcée. */
    private void showTalons(Player c) {
        Fx.clear(talonShown);
        if (talons > 0) talonShown = Fx.itemOn(c, Material.GOLDEN_SPEAR, 2.8, 0.4 + 0.2 * talons, 100);
    }

    class Q extends BaseAbility {
        Q() {
            super("q_xinzhao", "Frappe des trois serres", Material.GOLDEN_SPEAR, AbilitySlot.Q,
                    new double[]{7, 6.5, 6, 5.5, 5}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 30;
        }
        double dmg(ChampionStats s) { return Kit.at(getLevel(), 15, 30, 45, 60, 75) + 0.45 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            talons = 3;
            talonsUntil = System.currentTimeMillis() + 5000;
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            showTalons(c);
            Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Les 3 prochaines attaques infligent %.0f dégâts physiques bonus et réduisent les autres recharges de 1 s. La 3e projette en l'air 0,75 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_xinzhao", "Vent et foudre", Material.TRIDENT, AbilitySlot.W,
                    new double[]{12, 11, 10, 9, 8}, 10, 0, DamageType.PHYSICAL);
            resourceCost = 60;
            previewLine(10, 0.8);
        }
        private double slash(ChampionStats s) { return Kit.at(getLevel(), 30, 40, 50, 60, 70) + 0.30 * s.getFinalAD(); }
        private double thrust(ChampionStats s) {
            return (Kit.at(getLevel(), 50, 85, 120, 155, 190) + 0.90 * s.getFinalAD() + 0.65 * s.getFinalAP())
                    * (1 + 0.333 * Math.min(1, s.getFinalCritChance()));
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double slash = slash(s) / 4, thrust = thrust(s), minion = Kit.byLevel(c, 0.50, 1.0);
            int slow = (int) Math.round(30 + 10 * s.getFinalAP() / 100);
            Vector dir = Kit.facing(c);
            boolean[] first = {true, true}; // un cumul de passif pour la 1re entaille, un pour l'estoc
            Kit.slow(c, 0.95, 10); // immobile pendant le lancer
            double yaw = yaw(dir);
            Fx.Model lane = Fx.model(c.getLocation(), yaw, 1, 11, List.of(new Part(Material.YELLOW_STAINED_GLASS, 0, 0.05, 5, 0.8, 0.03, 10)));
            Fx.Model spear = Fx.model(c.getLocation().add(0, 1.2, 0), yaw, 1, 18, SPEAR);
            Kit.repeat(1, 1, 14, i -> { // la lance recule, puis part avec l'estoc
                if (!Kit.alive(c)) { lane.remove(); spear.remove(); return; }
                if (i < 10) lane.move(c.getLocation());
                double z = i < 9 ? -1.8 * i / 9 : -1.8 + 3.1 * (i - 8);
                spear.move(c.getLocation().add(0, 1.2, 0).add(dir.clone().multiply(Math.min(6, z))));
            });
            Kit.repeat(0, 1, 4, i -> {
                if (!Kit.alive(c)) return;
                if (i % 2 == 0) Fx.slash(c.getLocation().add(0, 0.8 + 0.3 * i, 0), dir, 3.25, 160, i == 0 ? Material.WHITE_STAINED_GLASS : Material.YELLOW_STAINED_GLASS);
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 3.25)) {
                    if (Kit.toward(c.getLocation(), e.getLocation()).dot(dir) < Math.cos(Math.toRadians(80))) continue;
                    Kit.phys(c, e, Kit.isMinion(e) ? slash * minion : slash);
                    if (first[0]) { first[0] = false; determination(c, e); }
                }
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.6f, 1.2f + i * 0.1f);
            });
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation();
                Fx.thrust(from.clone().add(0, 1, 0), dir, 10, 0.8, Material.WHITE_STAINED_GLASS);
                Fx.beam(from.clone().add(0, 1, 0), dir, 10, 0.5, Material.GOLD_BLOCK, null, 8);
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.9f);
                LivingEntity far = null;
                for (LivingEntity e : Kit.inLine(c, from, dir, 10, 0.4)) {
                    if (Kit.isChampion(e) || Kit.isMonster(e))
                        if (far == null || Kit.flatDistance(from, e.getLocation()) > Kit.flatDistance(from, far.getLocation())) far = e;
                    Runnable pierce = () -> {
                        if (!Kit.alive(e) || !Kit.isEnemy(c, e)) return;
                        Kit.phys(c, e, Kit.isMinion(e) ? thrust * minion : thrust);
                        Kit.slow(e, 0.50, slow);
                        if (first[1]) { first[1] = false; determination(c, e); }
                    };
                    int travel = (int) (Kit.flatDistance(from, e.getLocation()) / 3.125); // 62,5 blocs/s
                    if (travel == 0) pierce.run(); else Kit.later(travel, pierce);
                }
                if (far != null) { challenge(far); Kit.reveal(c, far, 60); }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Entailles proches : %.0f dégâts physiques, puis estoc en ligne : %.0f dégâts et ralentissement de 50%%. Défie le champion le plus éloigné touché.",
                    slash(s), thrust(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_xinzhao", "Charge audacieuse", Material.FEATHER, AbilitySlot.E,
                    new double[]{11, 11, 11, 11, 11}, 7.15, 0, DamageType.MAGICAL);
            resourceCost = 60;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 1.20 * s.getFinalAP(); }
        private double speed(ChampionStats s) { return Kit.at(getLevel(), 0.38, 0.46, 0.54, 0.62, 0.70) + 0.10 * s.getFinalAP() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 7.15);
            if (e == null) { // portée de 11 blocs sur une cible défiée
                LivingEntity far = Kit.aimed(c, 11.65);
                if (far != null && isChallenged(far)) e = far;
            }
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible", NamedTextColor.GRAY); return; }
            LivingEntity target = e;
            double dmg = dmg(s), as = speed(s) + 0.25 * s.getBonusAttackSpeedRatio();
            Fx.trail(c, Material.YELLOW_STAINED_GLASS, 10);
            Kit.dashTo(c, target, 25, () -> {
                for (LivingEntity x : Kit.enemies(c, target.getLocation(), 2.5)) {
                    Kit.magic(c, x, dmg);
                    Kit.slow(x, 0.30, 10);
                }
                if (Kit.rank(c, 4) > 0) challenge(target);
                Kit.attackSpeed(c, as, 100);
                Fx.wave(target.getLocation(), 2.5, Material.YELLOW_STAINED_GLASS, 9);
                Fx.scatter(target.getLocation(), 2.3, Material.GOLD_BLOCK, 10);
                Fx.rise(c, Material.GOLD_BLOCK, 6);
            });
            Kit.sound(c, Sound.ENTITY_HORSE_GALLOP, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge une cible (plus loin si elle est défiée) : %.0f dégâts magiques autour, ralentissement de 30%%, puis +%.0f%% de vitesse d'attaque 5 s.",
                    dmg(s), 100 * speed(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_xinzhao", "Garde circulaire", Material.SHIELD, AbilitySlot.R,
                    new double[]{120, 110, 100}, 0, 5, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 175, 275) + s.getBonusAD() + 1.10 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_3, 1f, 0.8f);
            Kit.slow(c, 0.95, 7); // immobile pendant le lancer
            Fx.ringOn(c, 5, Material.YELLOW_STAINED_GLASS, 7);
            Fx.Model spear = Fx.model(c.getLocation().add(0, 1, 0), c.getLocation().getYaw(), 1.25, 14, SPEAR);
            Kit.repeat(1, 1, 13, i -> { // tour complet de la lance
                if (!Kit.alive(c)) { spear.remove(); return; }
                spear.move(c.getLocation().add(0, 1, 0));
                spear.pose(c.getLocation().getYaw() + (i < 5 ? -10.0 * i : -50 + 55.0 * (i - 4)), 0, 1.25, 1);
            });
            Kit.later(7, () -> {
                if (!Kit.alive(c)) return;
                Location at = c.getLocation();
                guardUntil = System.currentTimeMillis() + 4000;
                Fx.slash(at.clone().add(0, 0.8, 0), Kit.facing(c), 5, 360, Material.GOLD_BLOCK);
                Fx.wave(at, 5, Material.YELLOW_STAINED_GLASS, 10);
                for (LivingEntity e : Kit.enemies(c, at, 5)) {
                    double v = dmg + 0.15 * Kit.hp(e);
                    Kit.phys(c, e, Kit.isChampion(e) ? v : Math.min(600, v));
                    if (isChallenged(e)) continue;
                    Kit.stun(e, 15);
                    Kit.knockback(e, at, 7, 9.3);
                }
                clearGuard();
                guard = Fx.model(at, at.getYaw(), 1, 82, GUARD);
                guard.ride(c, 1, 80);
                Fx.ringOn(c, 4.5, Material.YELLOW_STAINED_GLASS, 80);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Balaie autour de lui : %.0f + 15%% des PV actuels en dégâts physiques, repousse et étourdit 0,75 s tous les ennemis non défiés. Pendant 4 s, les champions éloignés ne peuvent pas le blesser.", dmg(s));
        }
    }
}
