package fr.lolmc.champion.impl.support;

import org.bukkit.util.Vector;
import java.util.List;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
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
    private Fx.Model pixModel;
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
    /** Pix, petite fée aux ailes roses : elle flotte près de son porteur, cachée si celui-ci est invisible. */
    private void drawPix(Player c) {
        if (pixModel != null && pixModel.alive() || !Kit.alive(c) || Stealth.is(c)) return;
        var m = pixModel = Fx.model(pix(c), 0, 0.8, 202, List.of(new Part(Material.PINK_CONCRETE, 0, 0, 0, 0.18, 0.28, 0.16), new Part(Material.PURPLE_CONCRETE, 0, 0.23, 0, 0.24, 0.2, 0.22),
                new Part(Material.LIME_CONCRETE, 0, 0.38, -0.04, 0.12, 0.16, 0.12), new Part(Material.PINK_STAINED_GLASS, 0.28, 0.12, -0.1, 0.4, 0.45, 0.04), new Part(Material.PINK_STAINED_GLASS, -0.28, 0.12, -0.1, 0.4, 0.45, 0.04)));
        Kit.repeat(0, 1, 200, i -> {
            if (!m.alive()) return;
            LivingEntity h = Kit.alive(c) && Kit.hasChampion(c) && Kit.champ(c) == this ? host(c) : null;
            if (h == null || h instanceof Player p && Stealth.is(p)) { m.remove(); return; }
            m.move(pix(c).add(0, 0.12 * Math.sin(i * 0.25), 0));
            if (i % 3 == 0) m.pose(c.getLocation().getYaw(), 0, i % 6 == 0 ? 0.8 : 0.72, 3); // battement d'ailes
        });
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
        drawPix(self);
        if (h.equals(self)) return;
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

    /** Change la taille d'un joueur ({@code amount} : 0.4 = +40 %, 0 = taille normale). */
    private static void scale(Player p, NamespacedKey key, double amount) {
        var attr = p.getAttribute(Attribute.SCALE);
        if (attr == null) return;
        attr.removeModifier(key);
        if (amount != 0) attr.addTransientModifier(new AttributeModifier(key, amount, AttributeModifier.Operation.ADD_SCALAR));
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
                Location p = pix(c);
                lance(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), Material.PURPLE_STAINED_GLASS, onHit);
                lance(c, p, aim.toVector().subtract(p.toVector()), Material.PINK_STAINED_GLASS, onHit);
                Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
            });
        }
        /** Éclair pailleté : cristal effilé et étincelles, qui avance avec le projectile. */
        private void lance(Player c, Location from, Vector aim, Material glass, Consumer<LivingEntity> onHit) {
            Vector dir = aim.lengthSquared() < 1e-6 ? Kit.facing(c) : aim.clone().normalize();
            double yaw = Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())), pitch = -Math.toDegrees(Math.asin(dir.getY()));
            var m = Fx.model(from, yaw, 1, 16, List.of(new Part(Material.AMETHYST_BLOCK, 0, 0, 0, 0.22, 0.22, 1.3), new Part(glass, 0, 0, -0.2, 0.6, 0.6, 1.4),
                    new Part(Material.WHITE_CONCRETE, 0, 0, 0.75, 0.12, 0.12, 0.35), new Part(glass, 0.35, 0.2, -1.1, 0.2, 0.2, 0.2), new Part(glass, -0.3, -0.2, -1.5, 0.16, 0.16, 0.16)));
            m.pose(yaw, pitch, 1, 1);
            Kit.repeat(0, 1, 14, i -> m.move(from.clone().add(dir.clone().multiply(0.725 * (i + 1)))));
            Kit.shotFrom(c, from, dir, 9.5, 0.6, 14.5, true, null, null, e -> { Kit.impact(e, glass); onHit.accept(e); }, (hits, at) -> m.remove());
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lulu et Pix tirent chacun un éclair : %.0f dégâts magiques (+50%% si les deux touchent) et ralentissement de 80%% décroissant sur 2 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        private long critters = 0; // numéro de la dernière métamorphose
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
                    Fx.explode(enemy.getLocation(), 1.2, Material.MAGENTA_STAINED_GLASS, Material.PINK_WOOL);
                    Fx.ringOn(enemy, 0.7, Material.MAGENTA_STAINED_GLASS, ticks);
                    // Toute petite créature le temps de la métamorphose
                    NamespacedKey key = new NamespacedKey(LolPlugin.getInstance(), "lulu_critter");
                    long id = ++critters;
                    scale(enemy, key, -0.5);
                    Kit.later(ticks, () -> { if (id == critters) scale(enemy, key, 0); });
                });
                return;
            }
            Player a = Kit.aimedAllyOrSelf(c, 7.15);
            int ticks = (int) (20 * Kit.at(getLevel(), 3, 3.25, 3.5, 3.75, 4));
            Kit.attackSpeed(a, haste(), ticks);
            Kit.speed(a, boost(s), ticks);
            Fx.rise(a, Material.LIME_STAINED_GLASS, 10);
            Fx.ringOn(a, 0.8, Material.LIME_STAINED_GLASS, ticks);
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
                Fx.cut(e, Material.PINK_CONCRETE, 2);
                Kit.impact(e, Material.PINK_STAINED_GLASS);
                Fx.ringOn(e, 0.8, Material.PINK_STAINED_GLASS, 80); // Pix la surveille
                return;
            }
            Player a = ally != null ? ally : c;
            attachPix(a, 125);
            Kit.shield(c, a, power(s), 50);
            Fx.shield(a, Material.PINK_STAINED_GLASS, 50);
            Fx.rise(a, Material.PINK_CONCRETE, 8);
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
                Kit.knockback(e, a.getLocation(), 2.75, 2.75); // repoussés pendant la seconde en l'air
                Kit.knockup(e, 20);
            }
            Fx.explode(a.getLocation(), 4, Material.MAGENTA_STAINED_GLASS, Material.LIME_CONCRETE);
            Fx.ringOn(a, 4, Material.MAGENTA_STAINED_GLASS, 140); // zone de ralentissement, collée à la cible
            mushrooms(a.getLocation());
            Kit.sound(a, Sound.ENTITY_PUFFER_FISH_BLOW_UP, 1f, 0.5f);
            var system = Kit.champ(a).getHPSystem();
            NamespacedKey key = new NamespacedKey(LolPlugin.getInstance(), "lulu_growth");
            Kit.buff(140, () -> { system.addBonusHP(hp); scale(a, key, 0.40); }, () -> { system.addBonusHP(-hp); scale(a, key, 0); });
            Kit.repeat(0, 5, 28, i -> { // le ralentissement persiste 0,25 s après la fin
                if (!Kit.alive(a) || !Kit.hasChampion(c)) return;
                for (var e : Kit.enemies(c, a.getLocation(), 4)) Kit.slow(e, slow, 10);
            });
        }
        /** Couronne de champignons géants qui poussent d'un coup puis se rétractent. */
        private void mushrooms(Location at) {
            List<Part> l = new java.util.ArrayList<>();
            for (int k = 0; k < 6; k++) {
                double x = 2.6 * Math.cos(k * Math.PI / 3), z = 2.6 * Math.sin(k * Math.PI / 3), h = k % 2 == 0 ? 1.6 : 1.1;
                l.add(new Part(Material.MUSHROOM_STEM, x, h / 2, z, 0.3, h, 0.3));
                l.add(new Part(k % 2 == 0 ? Material.MAGENTA_WOOL : Material.LIME_WOOL, x, h, z, 1.1, 0.3, 1.1));
                l.add(new Part(k % 2 == 0 ? Material.PINK_WOOL : Material.YELLOW_WOOL, x, h + 0.25, z, 0.6, 0.22, 0.6));
            }
            var m = Fx.model(at, 0, 0.05, 36, l);
            Kit.later(1, () -> m.pose(40, 0, 1.15, 5));
            Kit.later(6, () -> m.pose(40, 0, 1, 3));
            Kit.later(28, () -> m.pose(40, 0, 0.02, 7));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Agrandit un allié (ou soi) 7 s : +%.0f PV, projette les ennemis proches 1 s et les ralentit de %.0f%% autour de lui.", hp(s), slow() * 100);
        }
    }
}
