package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Xin Zhao, valeurs du wiki LoL. */
public final class XinZhao extends BaseChampion {

    private int determination = 0;      // passif : 3e coup renforcé
    private int talons = 0;             // attaques restantes de Frappe des trois serres
    private long talonsUntil = 0;
    private LivingEntity challenged;    // cible défiée
    private long challengedUntil = 0, guardUntil = 0;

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
        Kit.impact(t, Material.GOLD_BLOCK);
    }

    /** Garde circulaire : les champions éloignés ne peuvent pas le blesser. */
    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        return System.currentTimeMillis() < guardUntil && attacker != null && attacker.getWorld().equals(self.getWorld())
                && Kit.flatDistance(self.getLocation(), attacker.getLocation()) > 4.5 ? 0 : 1;
    }
    @Override public void onDeath(Player self, Player killer) { determination = 0; talons = 0; guardUntil = 0; }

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
            if (talons == 0) { Kit.knockup(t, 15); Kit.impact(t, Material.WHITE_STAINED_GLASS); }
        }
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
            Kit.repeat(0, 1, 4, i -> {
                if (!Kit.alive(c)) return;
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
                Kit.beam(from.clone().add(0, 1, 0), dir, 10, Material.WHITE_STAINED_GLASS, 5);
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.9f);
                LivingEntity far = null;
                for (LivingEntity e : Kit.inLine(c, from, dir, 10, 0.4)) {
                    if (Kit.isChampion(e) || Kit.isMonster(e))
                        if (far == null || Kit.flatDistance(from, e.getLocation()) > Kit.flatDistance(from, far.getLocation())) far = e;
                    Kit.phys(c, e, Kit.isMinion(e) ? thrust * minion : thrust);
                    Kit.slow(e, 0.50, slow);
                    if (first[1]) { first[1] = false; determination(c, e); }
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
            Kit.dashTo(c, target, 25, () -> {
                for (LivingEntity x : Kit.enemies(c, target.getLocation(), 2.5)) {
                    Kit.magic(c, x, dmg);
                    Kit.slow(x, 0.30, 10);
                }
                if (Kit.rank(c, 4) > 0) challenge(target);
                Kit.attackSpeed(c, as, 100);
                Kit.burst(target.getLocation(), Material.GOLD_BLOCK, 1.5);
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
            Kit.later(7, () -> {
                if (!Kit.alive(c)) return;
                Location at = c.getLocation();
                guardUntil = System.currentTimeMillis() + 4000;
                Kit.burst(at, Material.GOLD_BLOCK, 5);
                for (LivingEntity e : Kit.enemies(c, at, 5)) {
                    double v = dmg + 0.15 * Kit.hp(e);
                    Kit.phys(c, e, Kit.isChampion(e) ? v : Math.min(600, v));
                    if (isChallenged(e)) continue;
                    Kit.stun(e, 15);
                    Kit.knockback(e, at, 7, 9.3);
                }
                Kit.repeat(0, 10, 8, i -> { if (Kit.alive(c)) Kit.ring(c.getLocation(), 4.5, Material.YELLOW_STAINED_GLASS, 11); });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Balaie autour de lui : %.0f + 15%% des PV actuels en dégâts physiques, repousse et étourdit 0,75 s tous les ennemis non défiés. Pendant 4 s, les champions éloignés ne peuvent pas le blesser.", dmg(s));
        }
    }
}
