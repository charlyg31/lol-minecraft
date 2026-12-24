package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Riven, valeurs du wiki LoL. */
public final class Riven extends BaseChampion {

    // Passif Lame runique : chaque sort charge une attaque (3 au plus, 6 s)
    private int charges = 0;
    private long chargesUntil = 0;
    private long exileUntil = 0; // Lame de l'exilée active : portées augmentées

    public Riven() {
        super("riven", "Riven", ChampionRole.TOP,
                new ChampionStats(630, 64, 0, 33, 32, 0.625, 0, 340, 1.25, 8.5));
        getStats().setGrowthStats(100, 3, 4.4, 2.05, 0.035, 0.5);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
    }

    private boolean exile() { return System.currentTimeMillis() < exileUntil; }

    @Override public void onAbilityCast(Player self, int slot) {
        if (System.currentTimeMillis() > chargesUntil) charges = 0;
        charges = Math.min(3, charges + 1);
        chargesUntil = System.currentTimeMillis() + 6000;
    }

    class AA extends BasicAttackAbility {
        AA() { super("riven", Material.NETHERITE_SWORD, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (charges <= 0 || System.currentTimeMillis() > chargesUntil) return;
            charges--;
            chargesUntil = System.currentTimeMillis() + 6000;
            // dmg contient déjà le critique : le bonus en profite aussi
            Kit.phys(c, t, Kit.byLevel(c, 0.30, 0.45) * dmg + (Kit.isMonster(t) ? 50 : 0));
            Kit.impact(t, Material.LIME_STAINED_GLASS);
        }
    }

    class Q extends BaseAbility {
        private final Recast recast = new Recast();
        private long nextAt = 0;
        Q() {
            super("q_riven", "Ailes brisées", Material.FEATHER, AbilitySlot.Q,
                    new double[]{13, 13, 13, 13, 13}, 2.25, 0, DamageType.PHYSICAL);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 45, 75, 105, 135, 165) + Kit.at(getLevel(), 0.60, 0.65, 0.70, 0.75, 0.80) * s.getBonusAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (System.currentTimeMillis() < nextAt) { cancelCast(); return; }
            nextAt = System.currentTimeMillis() + 313;
            boolean third = recast.step() == 2;
            if (third) recast.close();
            else { deferCooldown(); recast.open(80, () -> triggerCooldown(c, s)); }
            double dmg = dmg(s);
            double radius = third ? (exile() ? 3.0 : 2.5) : (exile() ? 2.0 : 1.5);
            Vector dir = Kit.facing(c);
            Runnable slash = () -> {
                Location at = c.getLocation().add(dir.clone().multiply(third ? 0.5 : 1.0));
                for (var e : Kit.enemies(c, at, radius + 0.5)) {
                    Kit.phys(c, e, dmg);
                    if (third) Kit.knockback(e, c.getLocation(), 0.75, 1.5);
                }
                Kit.burst(at, Material.LIME_STAINED_GLASS, radius);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, third ? 0.7f : 1.1f);
                LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            };
            // Le troisième bond passe par-dessus les murs
            Location over = c.getLocation().add(dir.clone().multiply(2.25));
            if (third && Kit.wallAhead(c.getLocation(), dir, 2.25) && Kit.blinkTo(c, over)) { slash.run(); return; }
            Kit.dashForward(c, 2.25, 11, slash);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Trois bonds successifs (4 s pour relancer) : %.0f dégâts physiques chacun. Le dernier frappe plus large, repousse et franchit les murs.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_riven", "Décharge de ki", Material.LIME_DYE, AbilitySlot.W,
                    new double[]{11, 10, 9, 8, 7}, 0, 3.0, DamageType.PHYSICAL);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 95, 125, 155, 185) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double r = exile() ? 3.6 : 3.0, dmg = dmg(s);
            for (var e : Kit.enemies(c, c.getLocation(), r)) { Kit.phys(c, e, dmg); Kit.stun(e, 15); }
            Kit.burst(c.getLocation(), Material.LIME_STAINED_GLASS, r);
            Kit.sound(c, Sound.ENTITY_EVOKER_CAST_SPELL, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Autour de Riven : %.0f dégâts physiques et étourdissement de 0,75 s.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_riven", "Bravoure", Material.SHIELD, AbilitySlot.E,
                    new double[]{10, 9, 8, 7, 6}, 2.5, 0, DamageType.PHYSICAL);
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 70, 95, 120, 145, 170) + 1.10 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.shield(c, c, shield(s), 30);
            Kit.dashForward(c, 2.5, 12, null);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Courte ruée et bouclier de %.0f pendant 1,5 s.", shield(s));
        }
    }

    class R extends BaseAbility {
        private final Recast recast = new Recast();
        private long castAt = 0;
        R() {
            super("r_riven", "Lame de l'exilée", Material.EMERALD, AbilitySlot.R,
                    new double[]{120, 90, 60}, 11, 0, DamageType.PHYSICAL);
            previewLine(11, 3.5);
        }
        private double min(ChampionStats s) { return Kit.at(getLevel(), 100, 150, 200) + 0.55 * s.getBonusAD(); }
        /** La recharge compte depuis le premier lancer. */
        private void startCooldown(Player c, ChampionStats s) {
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - castAt) / 1000.0);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (recast.active()) {
                if (System.currentTimeMillis() < castAt + 500) { cancelCast(); return; }
                recast.close();
                startCooldown(c, s);
                windSlash(c, min(s));
                return;
            }
            castAt = System.currentTimeMillis();
            double ad = 0.20 * s.getFinalAD();
            recast.open(310, () -> startCooldown(c, s));
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                exileUntil = System.currentTimeMillis() + 15_000;
                Kit.buff(300, () -> { s.addBonusAD(ad); autoAttackRange += 0.75; },
                        () -> { s.addBonusAD(-ad); autoAttackRange -= 0.75; });
                Kit.msg(c, "⚔ Lame reforgée ! Relance pour la Vague de vent", NamedTextColor.GREEN);
            });
        }
        private void windSlash(Player c, double min) {
            Set<UUID> hit = new HashSet<>();
            for (int a = -9; a <= 9; a += 9)
                Kit.shotFrom(c, c.getEyeLocation(), Kit.facing(c).rotateAroundY(Math.toRadians(a)), 11, 1.0, 16, true,
                        Material.LIME_STAINED_GLASS_PANE, e -> !hit.contains(e.getUniqueId()), e -> {
                    hit.add(e.getUniqueId());
                    // Maximum (x3) quand il manque 75 % des PV
                    Kit.phys(c, e, min * (1 + Math.min(2, 2.667 * (1 - Kit.hpRatio(e)))));
                }, null);
            Kit.sound(c, Sound.ENTITY_BREEZE_SHOOT, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("15 s : +20%% d'AD et plus de portée. Relance, Vague de vent : cône de %.0f à %.0f dégâts physiques selon les PV manquants.",
                    min(s), 3 * min(s));
        }
    }
}
