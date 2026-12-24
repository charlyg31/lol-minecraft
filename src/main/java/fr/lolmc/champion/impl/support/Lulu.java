package fr.lolmc.champion.impl.support;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Lulu, valeurs du wiki LoL. */
public final class Lulu extends BaseChampion {

    // Passif Pix : il suit Lulu, ou la cible de « Pix à la rescousse ! »
    private LivingEntity pixHost;
    private long pixUntil = 0, nextAssist = 0;
    private int ticks = 0;
    private final Map<UUID, Double> lastHp = new HashMap<>(); // PV des ennemis, pour assister l'allié

    public Lulu() {
        super("lulu", "Lulu", ChampionRole.SUPPORT,
                new ChampionStats(565, 47, 0, 26, 30, 0.625, 0, 330, 5.5, 6));
        getStats().setGrowthStats(92, 2.6, 4.6, 1.3, 0.0225, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 350, 55, 11, 0.6);
    }

    /** Porteur actuel de Pix : la cible de E tant que l'effet dure, sinon Lulu. */
    private LivingEntity host(Player c) {
        return pixHost != null && System.currentTimeMillis() < pixUntil && Kit.alive(pixHost)
                && pixHost.getWorld().equals(c.getWorld()) ? pixHost : c;
    }
    private Location pix(Player c) {
        LivingEntity h = host(c);
        // Sur un ennemi, Pix se place de l'autre côté de la cible
        double side = h.equals(c) || !Kit.isEnemy(c, h) ? -0.8 : 1;
        return h.getLocation().add(Kit.facing(c).multiply(side)).add(0, 1.5, 0);
    }
    private void attachPix(LivingEntity t, int duration) {
        pixHost = t;
        pixUntil = System.currentTimeMillis() + duration * 50L;
        lastHp.clear();
    }
    /** Trois éclairs de Pix, l'un après l'autre. */
    private void pixBolts(Player c, LivingEntity t) {
        double dmg = Kit.byLevel(c, 5, 39) + 0.05 * getStats().getFinalAP();
        Kit.repeat(0, 2, 3, i -> {
            if (!Kit.alive(c) || !Kit.alive(t) || !Kit.isEnemy(c, t) || !t.getWorld().equals(c.getWorld())) return;
            Kit.homingFrom(c, pix(c), t, 20, Material.PINK_PETALS, () -> Kit.magic(c, t, dmg));
        });
    }

    @Override public void onTick(Player self) {
        LivingEntity h = host(self);
        if (h.equals(self)) return;
        if (++ticks % 4 == 0) Kit.ring(h.getLocation().add(0, 2, 0), 0.6, Material.PINK_STAINED_GLASS, 20);
        if (!(h instanceof Player ally) || Kit.isEnemy(self, ally)) return;
        // Pix accompagne les coups de l'allié : l'ennemi qu'il vient de blesser reçoit les éclairs
        long now = System.currentTimeMillis();
        for (Player e : Kit.enemyChampions(self, ally.getLocation(), 10)) {
            double hp = Kit.hp(e);
            Double before = lastHp.put(e.getUniqueId(), hp);
            if (before == null || hp >= before - 1 || now < nextAssist) continue;
            if (!ally.getUniqueId().equals(InstanceHelper.rewardManager(self).getLastAttacker(e.getUniqueId()))) continue;
            nextAssist = now + (long) (1000 / Math.max(0.3, Kit.stats(ally).getFinalAttackSpeed()));
            pixBolts(self, e);
        }
    }

    class AA extends BasicAttackAbility {
        AA() { super("lulu", Material.ALLIUM, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            // Pix parti aider un allié ne tire plus pour Lulu
            if (Kit.alive(t) && (host(c).equals(c) || Kit.isEnemy(c, host(c)))) pixBolts(c, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_lulu", "Duo éclatant", Material.AMETHYST_SHARD, AbilitySlot.Q, new double[]{7}, 9.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(9.5, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 95, 130, 165, 200) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location aim = Kit.ground(c, 9.5).add(0, 1, 0);
            Set<UUID> hit = new HashSet<>();
            // Un ennemi touché par les deux éclairs subit 50 % de dégâts en plus
            Consumer<LivingEntity> onHit = e -> {
                double d = hit.add(e.getUniqueId()) ? dmg : 0.50 * dmg;
                Kit.magic(c, e, Kit.isMinion(e) ? 0.70 * d : d);
                Kit.slowDecaying(e, 0.80, 40);
            };
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.shot(c, 9.5, 0.6, 14.5, true, Material.AMETHYST_SHARD, onHit, null);
                Location p = pix(c);
                Kit.shotFrom(c, p, aim.toVector().subtract(p.toVector()), 9.5, 0.6, 14.5, true, Material.PINK_PETALS, null, onHit, null);
                Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lulu et Pix tirent chacun un éclair : %.0f dégâts magiques (+50%% si les deux touchent) et ralentissement de 80%% décroissant sur 2 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_lulu", "Fantaisie", Material.CAKE, AbilitySlot.W, new double[]{18}, 7.15, 0, DamageType.MAGICAL);
            resourceCost = 65;
        }
        private double poly() { return Kit.at(getLevel(), 1.2, 1.4, 1.6, 1.8, 2); }
        private double haste() { return Kit.at(getLevel(), 0.20, 0.225, 0.25, 0.275, 0.30); }
        private double boost(ChampionStats s) { return 0.25 + 0.05 * s.getFinalAP() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player enemy = Kit.aimedChampion(c, 7.15);
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 1.5f);
            if (enemy != null) {
                int ticks = (int) (poly() * 20);
                Kit.homing(c, enemy, 22.5, Material.CAKE, () -> {
                    if (LolPlugin.getInstance().getCCManager().isCcImmune(enemy)) return;
                    Kit.silence(enemy, ticks);
                    Kit.disarm(enemy, ticks);
                    Kit.slow(enemy, 0.18, ticks); // -60 de vitesse
                    Kit.msg(enemy, "🐿 Métamorphosé !", NamedTextColor.LIGHT_PURPLE);
                    Kit.burst(enemy.getLocation(), Material.PINK_STAINED_GLASS, 1);
                });
                return;
            }
            Player a = Kit.aimedAllyOrSelf(c, 7.15);
            int ticks = (int) (20 * Kit.at(getLevel(), 3, 3.25, 3.5, 3.75, 4));
            Kit.attackSpeed(a, haste(), ticks);
            Kit.speed(a, boost(s), ticks);
            Kit.burst(a.getLocation(), Material.LIME_STAINED_GLASS, 1);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Champion ennemi : métamorphosé %.1f s, sans attaque ni sort. Allié ou soi : +%.1f%% de vitesse d'attaque et +%.0f%% de vitesse de déplacement.",
                    poly(), haste() * 100, boost(s) * 100);
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_lulu", "Pix à la rescousse !", Material.PINK_PETALS, AbilitySlot.E,
                    new double[]{10, 9.5, 9, 8.5, 8}, 7.15, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
        }
        private double power(ChampionStats s) { return Kit.at(getLevel(), 70, 110, 150, 190, 230) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.sound(c, Sound.ENTITY_ALLAY_ITEM_GIVEN, 1f, 1.4f);
            Player ally = Kit.aimedAlly(c, 7.15);
            LivingEntity e = Kit.aimed(c, 7.15);
            if (e != null && ally == null) {
                attachPix(e, 80);
                Kit.magic(c, e, power(s));
                Kit.reveal(c, e, 80);
                Kit.impact(e, Material.PINK_STAINED_GLASS);
                return;
            }
            Player a = ally != null ? ally : c;
            attachPix(a, 125);
            Kit.shield(c, a, power(s), 50);
            Kit.ring(a.getLocation(), 1, Material.PINK_STAINED_GLASS, 15);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Allié ou soi : bouclier de %.0f (2,5 s) et Pix l'accompagne 6,25 s. Ennemi : %.0f dégâts magiques, révélé 4 s.", power(s), power(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_lulu", "Croissance prodigieuse", Material.RED_MUSHROOM, AbilitySlot.R,
                    new double[]{120, 100, 80}, 9.65, 4, DamageType.MAGICAL);
            resourceCost = 100;
        }
        @Override public Location getAoeTargetFor(Player p) { return Kit.aimedAllyOrSelf(p, 9.65).getLocation(); }
        private double hp(ChampionStats s) { return Kit.at(getLevel(), 275, 425, 575) + 0.55 * s.getFinalAP(); }
        private double slow() { return Kit.at(getLevel(), 0.30, 0.45, 0.60); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player a = Kit.aimedAllyOrSelf(c, 9.65);
            double hp = hp(s), slow = slow();
            for (var e : Kit.enemies(c, a.getLocation(), 4)) {
                Kit.knockback(e, a.getLocation(), 2.75, 6);
                Kit.knockup(e, 20);
            }
            Kit.burst(a.getLocation(), Material.PINK_STAINED_GLASS, 4);
            Kit.sound(a, Sound.ENTITY_PUFFER_FISH_BLOW_UP, 1f, 0.5f);
            var system = Kit.champ(a).getHPSystem();
            NamespacedKey key = new NamespacedKey(LolPlugin.getInstance(), "lulu_growth");
            Kit.buff(140, () -> { system.addBonusHP(hp); scale(a, key, true); }, () -> { system.addBonusHP(-hp); scale(a, key, false); });
            Kit.repeat(0, 5, 28, i -> {
                if (!Kit.alive(a) || !Kit.hasChampion(c)) return;
                if (i % 2 == 0) Kit.ring(a.getLocation(), 4, Material.PINK_STAINED_GLASS, 12);
                for (var e : Kit.enemies(c, a.getLocation(), 4)) Kit.slow(e, slow, 10);
            });
        }
        /** Taille +40 % pendant l'effet. */
        private void scale(Player p, NamespacedKey key, boolean on) {
            var attr = p.getAttribute(Attribute.SCALE);
            if (attr == null) return;
            attr.removeModifier(key);
            if (on) attr.addTransientModifier(new AttributeModifier(key, 0.40, AttributeModifier.Operation.ADD_SCALAR));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Agrandit un allié (ou soi) 7 s : +%.0f PV, projette les ennemis proches 1 s et les ralentit de %.0f%% autour de lui.", hp(s), slow() * 100);
        }
    }
}
