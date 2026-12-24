package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.base.StatefulChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.Balance;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Blitzcrank, valeurs du wiki LoL. */
public final class Blitzcrank extends BaseChampion implements StatefulChampion {

    private final Map<UUID, Integer> charges = new HashMap<>(); // passif du R : charges posées par cible
    private Fx.Model fist;                                      // poing chargé du E

    public Blitzcrank() {
        super("blitzcrank", "Blitzcrank", ChampionRole.SUPPORT,
                new ChampionStats(600, 62, 0, 37, 32, 0.625, 0, 325, 1.25, 7.5));
        getStats().setGrowthStats(109, 3.5, 4.7, 2.05, 0.0113, 0.75);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.MANA, 267, 40, 8.5, 0.8);
    }

    /** Main mécanique dorée : paume, quatre doigts, pouce et poignet, doigts vers l'avant. */
    private static List<Part> hand(double x, double y, double z) {
        List<Part> l = new ArrayList<>(List.of(new Part(Material.GOLD_BLOCK, x, y, z, 0.8, 0.8, 0.5), new Part(Material.COPPER_BLOCK, x, y, z - 0.4, 0.55, 0.55, 0.4),
                new Part(Material.YELLOW_CONCRETE, x - 0.5, y, z + 0.2, 0.2, 0.25, 0.55), new Part(Material.LIGHT_BLUE_STAINED_GLASS, x, y, z - 0.15, 0.95, 0.95, 0.12)));
        for (int i = 0; i < 4; i++) l.add(new Part(Material.YELLOW_CONCRETE, x + (i % 2 == 0 ? 0.24 : -0.24), y + (i < 2 ? 0.27 : -0.27), z + 0.5, 0.2, 0.2, 0.6));
        return l;
    }

    // ── Passif Barrière de mana : sous 30 % des PV, bouclier de 35 % du mana max pendant 10 s (recharge 90 s) ──

    private static final Map<UUID, Long> SHIELD_AT = new ConcurrentHashMap<>();
    @Override public void resetState(UUID id) { SHIELD_AT.remove(id); }
    @Override public void resetAllState()     { SHIELD_AT.clear(); }
    public static void tickStaticShield(Player p, BaseChampion champ) {
        if (!Kit.alive(p) || champ.getHPSystem().getHPRatio() >= 0.30 || champ.getStats().getShield() > 0) return;
        long now = System.currentTimeMillis();
        if (now - SHIELD_AT.getOrDefault(p.getUniqueId(), 0L) <= 90_000L) return;
        double shield = champ.getResourceSystem().getMax() * 0.35;
        if (shield <= 0) return;
        SHIELD_AT.put(p.getUniqueId(), now);
        ChampionStats st = champ.getStats();
        st.addShield(shield);
        Kit.later(200, () -> st.addShield(-shield));
        Fx.shield(p, Material.LIGHT_BLUE_STAINED_GLASS, 40);
        Fx.wave(p.getLocation(), 1.6, Material.YELLOW_STAINED_GLASS, 8);
        Kit.sound(p, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.8f);
        Kit.msg(p, "⚡ Barrière de mana ! +" + (int) shield, NamedTextColor.YELLOW);
    }

    @Override public void onDeath(Player self, Player killer) { if (fist != null) fist.remove(); }

    class AA extends BasicAttackAbility {
        AA() { super("blitzcrank", Material.IRON_INGOT, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { mark(c, s, t); }
    }

    /** Passif du Champ statique, tant que le R est prêt : chaque attaque pose une charge, et une charge par seconde foudroie la cible. */
    private void mark(Player c, ChampionStats s, LivingEntity t) {
        int rank = Kit.rank(c, 4);
        if (rank <= 0 || getAbility(4).isOnCooldown(c)) return;
        Kit.impact(t, Material.YELLOW_STAINED_GLASS);
        if (charges.merge(t.getUniqueId(), 1, Integer::sum) == 1) discharge(c, s, t, rank); // une seule série par cible
    }
    private void discharge(Player c, ChampionStats s, LivingEntity t, int rank) {
        UUID id = t.getUniqueId();
        Fx.itemOn(t, Material.LIGHTNING_ROD, 2.7, 0.6, 20); // éclair imminent
        Kit.later(20, () -> {
            int left = charges.getOrDefault(id, 0);
            if (left <= 0 || !Kit.alive(t) || !c.isOnline() || !Kit.hasChampion(c) || !Kit.isEnemy(c, t)) { charges.remove(id); return; }
            Fx.bolt(t.getLocation(), Material.YELLOW_STAINED_GLASS);
            Kit.magic(c, t, Kit.at(rank, 50, 100, 150) + Kit.at(rank, 0.30, 0.40, 0.50) * s.getFinalAP() + 0.02 * resourceSystem.getMax());
            if (left == 1) { charges.remove(id); return; }
            charges.put(id, left - 1);
            discharge(c, s, t, rank);
        });
    }

    class Q extends BaseAbility {
        Q() {
            super("q_blitzcrank", "Grappin Fusée", Material.FISHING_ROD, AbilitySlot.Q,
                    new double[]{20, 19, 18, 17, 16}, 11.15, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(11.15, 1.4);
        }
        private double dmg(ChampionStats s) {
            return Balance.base("q_blitzcrank", new double[]{110, 160, 210, 260, 310})[getLevel() - 1] + s.getFinalAP() * Balance.ratio("q_blitzcrank", "ap", 1.2);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getEyeLocation().subtract(0, 0.3, 0);
            Vector dir = from.getDirection();
            float yaw = from.getYaw(), pitch = from.getPitch();
            var hand = Fx.model(from, yaw, 1, 34, hand(0, 0, 0));
            hand.pose(yaw, pitch, 1, 1);
            List<Fx.Model> cable = new ArrayList<>(); // tronçons déroulés derrière la main
            boolean[] flying = {true};
            Kit.repeat(0, 1, 14, i -> {
                if (!flying[0]) return;
                Kit.slow(c, 0.95, 3); // sur place tant que la main vole
                hand.move(from.clone().add(dir.clone().multiply(0.9 * (i + 1))));
                if (i % 2 == 1) return;
                var piece = Fx.model(from.clone().add(dir.clone().multiply(0.9 * i)), yaw, 1, 30, List.of(new Part(Material.COPPER_BLOCK, 0, 0, 0, 0.16, 0.16, 1.8), new Part(Material.YELLOW_CONCRETE, 0, 0, 0, 0.28, 0.28, 0.25)));
                piece.pose(yaw, pitch, 1, 1);
                cable.add(piece);
            });
            Kit.shotFrom(c, from, dir, 11.15, 0.7, 18, false, null, null, e -> {
                Kit.slow(c, 0.95, 5); // 0,25 s de plus après la prise
                Kit.magic(c, e, dmg);
                Fx.explode(e.getLocation(), 1, Material.YELLOW_STAINED_GLASS, Material.COPPER_BLOCK);
                e.getWorld().playSound(e.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.7f, 1.5f);
                if (!Kit.alive(e)) return;
                Kit.reveal(c, e, 13);
                Kit.pullTo(e, c, 25);
                Kit.stun(e, 13);
                if (e instanceof Player p) Kit.msg(p, "🪝 Attrapé !", NamedTextColor.YELLOW);
                Fx.link(c, e, Material.COPPER_BLOCK, 0.16, 13);
                var grip = Fx.model(e.getLocation(), yaw, 1, 14, hand(0, 1.1, -0.5)); // la main serrée sur sa prise
                Kit.repeat(0, 1, 13, i -> { if (Kit.alive(e)) grip.move(e.getLocation()); else grip.remove(); });
            }, (hits, at) -> {
                flying[0] = false;
                hand.remove();
                for (var m : cable) m.remove();
                if (!hits.isEmpty()) return;
                Kit.burst(at, Material.COPPER_BLOCK, 0.8);
                Kit.msg(c, "🪝 Grappin manqué", NamedTextColor.GRAY);
            });
            Kit.sound(c, Sound.BLOCK_PISTON_EXTEND, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance sa main droite : %.0f dégâts magiques au premier ennemi, ramené devant Blitzcrank et étourdi 0,65 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_blitzcrank", "Surrégime", Material.REDSTONE, AbilitySlot.W, new double[]{15}, 0, 0, DamageType.TRUE);
            resourceCost = 75;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.attackSpeed(c, Kit.at(getLevel(), 0.30, 0.40, 0.50, 0.60, 0.70), 100);
            // De 60-80 % à 10 % en 2,9 s, puis 10 % jusqu'à la fin des 5 s
            Kit.speedDecaying(c, Kit.at(getLevel(), 0.60, 0.65, 0.70, 0.75, 0.80) - 0.10, 58);
            Kit.speed(c, 0.10, 100);
            Kit.later(100, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Kit.slow(c, 0.30, 30); // surchauffe
                Fx.rise(c, Material.GRAY_STAINED_GLASS, 10);
                Kit.sound(c, Sound.BLOCK_FIRE_EXTINGUISH, 0.7f, 0.8f);
            });
            Fx.rise(c, Material.YELLOW_STAINED_GLASS, 12);
            Fx.wave(c.getLocation(), 1.6, Material.LIGHT_BLUE_STAINED_GLASS, 8);
            Fx.trail(c, Material.YELLOW_STAINED_GLASS, 58);                                          // étincelles, vitesse forte
            Kit.later(58, () -> { if (Kit.alive(c)) Fx.trail(c, Material.LIGHT_GRAY_STAINED_GLASS, 42); }); // puis vapeur
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("5 s : +%.0f%% de vitesse d'attaque et +%.0f%% de vitesse, qui tombe à 10%% en 2,9 s. Ensuite, ralenti de 30%% pendant 1,5 s.",
                    Kit.at(getLevel(), 30, 40, 50, 60, 70), Kit.at(getLevel(), 60, 65, 70, 75, 80));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_blitzcrank", "Poing de Force", Material.LIGHTNING_ROD, AbilitySlot.E,
                    new double[]{7, 6.5, 6, 5.5, 5}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 25;
        }
        private double dmg(ChampionStats s) { return s.getFinalAD() + 0.25 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (fist != null) fist.remove();
            fist = Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.3, 101, hand(0.75, 1, 0.5)); // poing géant chargé à son côté
            fist.ride(c, 1, 100);
            EmpoweredAttack.arm(c, 5000L, (a, e, normal) -> {
                if (fist != null) fist.remove();
                Kit.phys(a, e, dmg(s));
                Kit.knockup(e, 20);
                uppercut(a, e);
                return false; // s'ajoute aux dégâts de l'attaque
            });
            Kit.sound(c, Sound.BLOCK_PISTON_EXTEND, 1f, 0.6f);
            Kit.msg(c, "👊 Poing de Force prêt", NamedTextColor.GOLD);
        }
        /** Le poing jaillit du sol sous la cible et l'emporte vers le haut. */
        private void uppercut(Player c, LivingEntity e) {
            Location at = e.getLocation();
            float yaw = c.getLocation().getYaw();
            var m = Fx.model(at, yaw, 1.4, 12, hand(0, 0, 0));
            m.pose(yaw, -90, 1.4, 1);
            Kit.repeat(0, 1, 11, i -> m.move(at.clone().add(0, i < 6 ? 0.5 * i : 3, 0)));
            Fx.explode(at, 1.6, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
            Fx.bolt(at, Material.LIGHT_BLUE_STAINED_GLASS);
            Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND, 1f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque (5 s) : +%.0f dégâts physiques et projette la cible 1 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_blitzcrank", "Champ Statique", Material.COPPER_INGOT, AbilitySlot.R,
                    new double[]{60, 40, 20}, 0, 6, DamageType.MAGICAL);
            resourceCost = 100;
        }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        private double dmg(ChampionStats s) {
            return Balance.base("r_blitzcrank", new double[]{275, 400, 525})[Math.min(getLevel() - 1, 2)] + s.getFinalAP() * Balance.ratio("r_blitzcrank", "ap", 1);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = c.getLocation();
            double dmg = dmg(s);
            // Bobine électrique au centre, décharge jusqu'au bord exact de la zone
            Fx.explode(at, 6, Material.YELLOW_STAINED_GLASS, Material.LIGHT_BLUE_CONCRETE);
            Fx.disc(at, 6, Material.LIGHT_BLUE_STAINED_GLASS, 12);
            Fx.bolt(at, Material.YELLOW_STAINED_GLASS);
            for (int i = 0; i < 6; i++) Fx.beam(at.clone().add(0, 1, 0), new Vector(1, i % 2 == 0 ? 0.08 : -0.08, 0).rotateAroundY(i * Math.PI / 3), 6, 0.35, Material.YELLOW_CONCRETE, null, 9);
            Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 1.2f);
            int bolts = 0;
            for (var e : Kit.enemies(c, at, 6)) {
                if (e instanceof Player p && Kit.hasChampion(p)) Kit.stats(p).clearShields(); // boucliers détruits avant les dégâts
                Kit.magic(c, e, dmg);
                Kit.silence(e, 10);
                if (bolts++ < 3) Fx.link(c, e, Material.LIGHT_BLUE_CONCRETE, 0.14, 8);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif, si le sort est prêt : les attaques attirent la foudre sur la cible. Actif : %.0f dégâts magiques autour de lui, silence de 0,5 s et boucliers détruits.", dmg(s));
        }
    }
}
