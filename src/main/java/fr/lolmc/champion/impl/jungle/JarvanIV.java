package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.util.Vector;

import fr.lolmc.champion.kit.Recast;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Jarvan IV, valeurs du wiki LoL. */
public final class JarvanIV extends BaseChampion {

    // Passif Cadence martiale : prochain déclenchement possible par cible
    private final Map<UUID, Long> cadence = new HashMap<>();
    private double standardAS = 0; // bonus passif de l'étendard déjà appliqué
    private Flag flag;

    private record Flag(Location at, long until, BlockDisplay pole, BlockDisplay cloth) {
        boolean active() { return System.currentTimeMillis() < until; }
        void remove() { pole.remove(); cloth.remove(); }
    }

    public JarvanIV() {
        super("jarvaniv", "Jarvan IV", ChampionRole.JUNGLE,
                new ChampionStats(640, 64, 0, 36, 32, 0.658, 0, 340, 8, 8));
        getStats().setGrowthStats(104, 3, 4.6, 2.05, 0.025, 0.7);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 300, 55, 6.5, 0.45);
    }

    private static double standardBonus(int rank) { return rank <= 0 ? 0 : Kit.at(rank, 0.20, 0.225, 0.25, 0.275, 0.30); }

    @Override public void onAbilityRanksChanged() {
        double v = standardBonus(getLevelSystem().getAbilityRank(3));
        if (v != standardAS) { getStats().addBonusAttackSpeed(v - standardAS); standardAS = v; }
    }

    class AA extends BasicAttackAbility {
        AA() { super("jarvaniv", Material.TRIDENT, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (cadence.getOrDefault(t.getUniqueId(), 0L) > now) return;
            cadence.values().removeIf(v -> v <= now);
            cadence.put(t.getUniqueId(), now + (long) (1000 * Kit.byStep(c, new int[]{6, 11, 16}, 6, 5, 4, 3)));
            double bonus = Math.max(20, 0.08 * Kit.hp(t));
            Kit.phys(c, t, Kit.isChampion(t) ? bonus : Math.min(400, bonus));
            Kit.impact(t, Material.YELLOW_STAINED_GLASS);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_jarvaniv", "Frappe du dragon", Material.TRIDENT, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 7.85, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{45, 50, 55, 60, 65};
            previewLine(7.85, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 90, 130, 170, 210, 250) + 1.45 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), shred = Kit.at(getLevel(), 0.10, 0.14, 0.18, 0.22, 0.26);
            Vector dir = Kit.facing(c);
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation();
                Kit.beam(from.clone().add(0, 1, 0), dir, 7.85, Material.YELLOW_STAINED_GLASS, 6);
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.8f);
                for (var e : Kit.inLine(c, from, dir, 7.85, 0.8)) {
                    Kit.phys(c, e, dmg);
                    Kit.shredArmor(e, shred, 60);
                }
                if (flag != null && flag.active() && touches(from, dir, flag.at())) dashToFlag(c, flag.at().clone());
            });
        }
        private boolean touches(Location from, Vector dir, Location at) {
            if (!from.getWorld().equals(at.getWorld())) return false;
            Vector to = at.toVector().subtract(from.toVector()).setY(0);
            double along = to.dot(dir);
            return along > 0 && along <= 8.5 && to.subtract(dir.clone().multiply(along)).length() <= 1.5;
        }
        private void dashToFlag(Player c, Location at) {
            double dist = Kit.flatDistance(c.getLocation(), at);
            Kit.dashThrough(c, Kit.toward(c.getLocation(), at), dist, 20, 1.3, e -> { Kit.knockup(e, 15); return false; }, null);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coup de lance : %.0f dégâts physiques et armure réduite de %.0f%% (3 s). S'il touche l'Étendard, Jarvan s'y rue et projette les ennemis traversés (0,75 s).",
                    dmg(s), Kit.at(getLevel(), 10, 14, 18, 22, 26));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_jarvaniv", "Égide dorée", Material.SHIELD, AbilitySlot.W,
                    new double[]{9, 9, 9, 9, 9}, 0, 6, DamageType.PHYSICAL);
            resourceCost = 30;
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 60, 80, 100, 120, 140) + 0.70 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double slow = Kit.at(getLevel(), 0.15, 0.20, 0.25, 0.30, 0.35), amount = shield(s);
            for (var e : Kit.enemies(c, c.getLocation(), 6)) {
                Kit.slow(e, slow, 40);
                if (Kit.isChampion(e)) amount += 0.013 * s.getFinalMaxHP();
            }
            Kit.shield(c, c, amount, 80);
            Kit.ring(c.getLocation(), 6, Material.GOLD_BLOCK, 10);
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f (4 s), +%.0f par champion ennemi proche. Ralentit les ennemis proches pendant 2 s.",
                    shield(s), 0.013 * s.getFinalMaxHP());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_jarvaniv", "Étendard de Demacia", Material.BLUE_BANNER, AbilitySlot.E,
                    new double[]{12, 11.5, 11, 10.5, 10}, 8.6, 2, DamageType.MAGICAL);
            resourceCost = 55;
            previewCircle(8.6, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), as = standardBonus(getLevel());
            Location at = Kit.ground(c, 8.6);
            if (flag != null) flag.remove();
            Flag f = flag = new Flag(at, System.currentTimeMillis() + 8000, Kit.display(at, Material.OAK_FENCE, 0.6f, 3f),
                    Kit.display(at.clone().add(0, 1.8, 0), Material.BLUE_WOOL, 0.8f, 1.1f));
            Kit.later(160, f::remove);
            Kit.blast(c, at, 2, 5, Material.BLUE_STAINED_GLASS, l -> { for (var e : l) Kit.magic(c, e, dmg); });
            Kit.reveal(c, at, 7, 20);
            Kit.repeat(0, 10, 16, i -> { // aura : un seul étendard actif à la fois, donc jamais cumulée
                if (flag != f || !c.isOnline() || !Kit.hasChampion(c)) return;
                if (i % 2 == 0) Kit.ring(at, 7, Material.BLUE_STAINED_GLASS, 22);
                for (Player a : Kit.allies(c, at, 7, true)) Kit.attackSpeed(a, as, 10);
            });
            Kit.sound(c, Sound.ITEM_TRIDENT_HIT_GROUND, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : +%.1f%% de vitesse d'attaque. Plante un étendard (8 s) : %.0f dégâts magiques, et les alliés proches gagnent la même vitesse d'attaque.",
                    standardBonus(getLevel()) * 100, dmg(s));
        }
    }

    class R extends BaseAbility {
        private final Recast recast = new Recast();
        private Location arena;
        private long landedAt;
        R() {
            super("r_jarvaniv", "Cataclysme", Material.GRINDSTONE, AbilitySlot.R,
                    new double[]{120, 105, 90}, 6.5, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 325, 450) + 1.80 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                deferCooldown();
                if (arena == null || System.currentTimeMillis() - landedAt < 750) { cancelCast(); return; }
                recast.close();
                collapse();
                end(c, s, (System.currentTimeMillis() - landedAt) / 1000.0);
                return;
            }
            Player target = Kit.aimedChampion(c, 7.15);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            deferCooldown();
            overrideCost(0);
            arena = null;
            recast.open(77, () -> { arena = null; end(c, s, 3.85); });
            double speed = Math.max(8, Kit.flatDistance(c.getLocation(), target.getLocation()) / 0.35);
            Kit.dashTo(c, target, speed, () -> {
                Location at = target.getLocation();
                at.setY(c.getLocation().getY());
                Kit.burst(at, Material.STONE, 3.5);
                Set<UUID> hit = new HashSet<>();
                for (var e : Kit.enemies(c, at, 3.5)) if (hit.add(e.getUniqueId())) Kit.phys(c, e, dmg);
                // Écarte ceux qui sont sur le futur mur avant de le dresser
                for (var e : Kit.enemies(c, at, 4.4)) {
                    double d = Kit.flatDistance(at, e.getLocation());
                    if (d > 3.5) Kit.knockback(e, at, 1.3, 12);
                    else if (d > 2.4) Kit.pull(e, at, 1.1, 12);
                }
                Kit.later(3, () -> {
                    arena = at;
                    landedAt = System.currentTimeMillis();
                    Kit.circleWall(at, 3.5, 3, Material.COBBLED_DEEPSLATE, 70);
                });
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.6f);
            });
        }
        /** 44 points, comme Kit.circleWall pour ce rayon. Détruit l'arène avant la fin (les blocs d'origine, vides, sont rendus à l'heure prévue). */
        private void collapse() {
            for (int i = 0; i < 44; i++) for (int y = 0; y < 3; y++) {
                double a = 2 * Math.PI * i / 44;
                var b = arena.clone().add(Math.cos(a) * 3.5, y, Math.sin(a) * 3.5).getBlock();
                if (Kit.isSpellWall(b) && b.getType() == Material.COBBLED_DEEPSLATE) b.setType(Material.AIR, false);
            }
            arena = null;
        }
        /** La recharge court depuis le lancer : on retire le temps déjà écoulé. */
        private void end(Player c, ChampionStats s, double elapsed) {
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, elapsed);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur un champion : %.0f dégâts physiques autour de lui, puis une arène de pierre enferme la zone 3,5 s. Relancer (après 0,75 s) la détruit.", dmg(s));
        }
    }
}
