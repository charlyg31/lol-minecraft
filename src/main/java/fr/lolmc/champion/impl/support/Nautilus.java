package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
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

/** Nautilus, valeurs du wiki LoL. */
public final class Nautilus extends BaseChampion {

    private final Stacks staggered = new Stacks(1, 6000); // Coup écrasant : 6 s par cible
    private long wrathUntil = 0;                          // Colère du titan

    public Nautilus() {
        super("nautilus", "Nautilus", ChampionRole.SUPPORT,
                new ChampionStats(646, 58, 0, 39, 32, 0.706, 0, 325, 1.75, 8.5));
        getStats().setGrowthStats(100, 3.3, 4.95, 2.05, 0.01, 0.55);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 400, 47, 8.65, 0.5);
    }

    @Override public void onTick(Player self) {
        if (wrathUntil > 0 && (System.currentTimeMillis() > wrathUntil || getStats().getShield() <= 0)) wrathUntil = 0;
    }
    @Override public void onDeath(Player self, Player killer) { wrathUntil = 0; }

    class AA extends BasicAttackAbility {
        AA() { super("nautilus", Material.HEAVY_CORE, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (staggered.get(t) == 0) {
                staggered.add(t);
                Kit.phys(c, t, Kit.byLevel(c, 14, 116));
                Kit.root(t, (int) Math.round(Kit.byLevel(c, 15, 30)));
                Kit.impact(t, Material.PRISMARINE);
            }
            if (wrathUntil == 0 || System.currentTimeMillis() > wrathUntil) return;
            double half = ((W) getAbility(2)).dmg(s) / 2;
            for (LivingEntity e : Kit.enemies(c, t.getLocation(), 2.5)) {
                Kit.magic(c, e, half);
                Kit.dot(c, e, half, 1, 25, DmgType.MAGICAL);
            }
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_nautilus", "Abordage", Material.IRON_CHAIN, AbilitySlot.Q,
                    new double[]{14, 13, 12, 11, 10}, 11.2, 0, DamageType.MAGICAL);
            resourceCost = 60;
            previewLine(11.2, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 85, 125, 165, 205, 245) + 0.90 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = c.getEyeLocation().getDirection();
            Kit.sound(c, Sound.BLOCK_CHAIN_PLACE, 1f, 0.5f);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.shotFrom(c, c.getEyeLocation(), dir, 11.2, 0.9, 20, false, Material.IRON_CHAIN, null, e -> {
                    Kit.magic(c, e, dmg);
                    Kit.reveal(c, e, 23);
                    Kit.stun(e, 20);
                    // Les deux se rejoignent à mi-chemin
                    double half = Math.max(0, Kit.flatDistance(c.getLocation(), e.getLocation()) - 1.5) / 2;
                    if (half < 0.1) return;
                    boolean fixed = Kit.isEpic(e);
                    if (!fixed) Kit.push(e, Kit.toward(e.getLocation(), c.getLocation()), half, 13, null);
                    Kit.dash(c, c.getLocation().add(Kit.toward(c.getLocation(), e.getLocation()).multiply(fixed ? half * 2 : half)), 13, null);
                }, (hits, at) -> {
                    if (!hits.isEmpty() || !Kit.alive(c)) return;
                    // Mur accroché : Nautilus s'y tracte, moitié de la recharge et du mana rendus
                    if (!Kit.wallAhead(at.clone().subtract(0, 1.6, 0), dir, 1.5)) return;
                    Kit.dash(c, at, 13, null);
                    reduceCooldown(c, getRemainingCooldown(c) / 2);
                    Kit.resource(c, 30);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ancre : %.0f dégâts magiques, étourdit 1 s et tracte Nautilus et sa cible l'un vers l'autre. Sur un mur, Nautilus s'y tracte et récupère la moitié de la recharge.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_nautilus", "Colère du titan", Material.PRISMARINE_SHARD, AbilitySlot.W,
                    new double[]{12, 12, 12, 12, 12}, 0, 0, DamageType.MAGICAL);
            resourceCost = 60;
        }
        double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 40, 50, 60, 70) + 0.40 * s.getFinalAP(); }
        private double shield(ChampionStats s) {
            return Kit.at(getLevel(), 50, 60, 70, 80, 90) + Kit.at(getLevel(), 0.08, 0.09, 0.10, 0.11, 0.12) * s.getFinalMaxHP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.shield(c, c, shield(s), 120);
            wrathUntil = System.currentTimeMillis() + 6000;
            Kit.ring(c.getLocation(), 1.5, Material.PRISMARINE, 20);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_NETHERITE, 1f, 0.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f pendant 6 s. Tant qu'il tient, les attaques infligent %.0f dégâts magiques en zone.", shield(s), dmg(s));
        }
    }

    class E extends BaseAbility {
        private static final double[] RADIUS = {3.5, 4.65, 5.9};
        E() {
            super("e_nautilus", "Répliques", Material.HEART_OF_THE_SEA, AbilitySlot.E,
                    new double[]{7, 6.5, 6, 5.5, 5}, 0, 5.9, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 55, 90, 125, 160, 195) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            double monster = Kit.at(getLevel(), 125, 165, 205, 245, 285) + 0.50 * s.getFinalAP();
            Set<UUID> hit = new HashSet<>();
            Location at = c.getLocation();
            Kit.repeat(5, 6, 3, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Kit.ring(at, RADIUS[i], Material.PRISMARINE, 6);
                for (LivingEntity e : Kit.enemies(c, at, RADIUS[i])) {
                    boolean first = hit.add(e.getUniqueId());
                    Kit.magic(c, e, first ? dmg + (Kit.isMonster(e) ? monster : 0) : dmg / 2);
                    Kit.slowDecaying(e, slow, 30);
                }
                Kit.sound(c, Sound.ENTITY_GENERIC_SPLASH, 0.8f, 0.6f + i * 0.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Trois vagues autour de Nautilus : %.0f dégâts magiques, puis la moitié par vague suivante, et ralentissement de %.0f%%.",
                    dmg(s), Kit.at(getLevel(), 30, 35, 40, 45, 50));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_nautilus", "Grenade ASM", Material.TNT, AbilitySlot.R,
                    new double[]{120, 100, 80}, 8.9, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double path(ChampionStats s) { return Kit.at(getLevel(), 125, 175, 225) + 0.40 * s.getFinalAP(); }
        private double main(ChampionStats s) { return Kit.at(getLevel(), 150, 275, 400) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player target = Kit.aimedChampion(c, 8.9);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            double path = path(s), main = main(s);
            int stun = (int) Kit.at(getLevel(), 20, 30, 40);
            Kit.msg(target, "💣 Une grenade te poursuit !", NamedTextColor.RED);
            Kit.sound(c, Sound.ENTITY_GENERIC_SPLASH, 1f, 0.4f);
            Location pos = c.getLocation();
            Set<UUID> hit = new HashSet<>();
            boolean[] over = {false};
            Kit.repeat(9, 1, 300, i -> {
                if (over[0]) return;
                if (!c.isOnline() || !Kit.hasChampion(c) || !Kit.alive(target) || !target.getWorld().equals(pos.getWorld())
                        || Kit.flatDistance(pos, target.getLocation()) > 30) { over[0] = true; return; }
                double step = (2.75 + 4.67 * i / 20.0) / 20, left = Kit.flatDistance(pos, target.getLocation());
                pos.add(Kit.toward(pos, target.getLocation()).multiply(Math.min(step, left)));
                pos.setY(target.getLocation().getY());
                if (left <= step + 0.5) { // explosion finale
                    over[0] = true;
                    Kit.burst(target.getLocation(), Material.PRISMARINE, 3);
                    Kit.sound(target, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.7f);
                    if (Kit.isEnemy(c, target)) { Kit.magic(c, target, main); Kit.knockup(target, stun); }
                    erupt(c, target, target.getLocation(), 3, path, stun, hit);
                } else if (i % 5 == 0) {
                    Kit.burst(pos, Material.PRISMARINE, 1.5);
                    erupt(c, target, pos, 2.25, path, stun, hit);
                }
            });
        }
        /** Les ennemis sur le trajet sont touchés une fois chacun. */
        private void erupt(Player c, Player target, Location at, double radius, double dmg, int stun, Set<UUID> hit) {
            for (LivingEntity e : Kit.enemies(c, at, radius)) {
                if (e.equals(target) || !hit.add(e.getUniqueId())) continue;
                Kit.magic(c, e, dmg);
                Kit.knockup(e, 20);
                Kit.stun(e, stun);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Grenade qui poursuit un champion : %.0f dégâts magiques, projeté et étourdi %.1f s. Les ennemis sur son passage subissent %.0f dégâts et sont projetés aussi.",
                    main(s), Kit.at(getLevel(), 1, 1.5, 2), path(s));
        }
    }
}
