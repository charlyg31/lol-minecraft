package fr.lolmc.champion.impl.support;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Nautilus, valeurs du wiki LoL. */
public final class Nautilus extends BaseChampion {

    private final Stacks staggered = new Stacks(1, 6000); // Coup écrasant : 6 s par cible
    private long wrathUntil = 0;                          // Colère du titan

    private Fx.Model hull; // coque du bouclier, visible tant qu'il tient

    /** Ancre lancée la pointe en avant. */
    private static final List<Part> ANCHOR = List.of(
            new Part(Material.IRON_BLOCK, 0, 0, -0.3, 0.28, 0.28, 2.2), new Part(Material.DARK_PRISMARINE, 0, 0, -1.1, 1.1, 0.24, 0.24),
            new Part(Material.IRON_BLOCK, 0, 0, 0.8, 1.7, 0.3, 0.35), new Part(Material.IRON_BLOCK, 0.8, 0, 0.45, 0.28, 0.3, 0.8),
            new Part(Material.IRON_BLOCK, -0.8, 0, 0.45, 0.28, 0.3, 0.8), new Part(Material.DARK_PRISMARINE, 0, 0, 1.1, 0.45, 0.34, 0.45),
            new Part(Material.GOLD_BLOCK, 0, 0, -1.5, 0.45, 0.45, 0.2));
    private static final List<Part> HULL = List.of(
            new Part(Material.CYAN_STAINED_GLASS, 0, 1.05, 0.85, 1.5, 1.8, 0.08), new Part(Material.CYAN_STAINED_GLASS, 0, 1.05, -0.85, 1.5, 1.8, 0.08),
            new Part(Material.CYAN_STAINED_GLASS, 0.85, 1.05, 0, 0.08, 1.8, 1.5), new Part(Material.CYAN_STAINED_GLASS, -0.85, 1.05, 0, 0.08, 1.8, 1.5),
            new Part(Material.DARK_PRISMARINE, 0, 0.2, 0.85, 1.8, 0.2, 0.14), new Part(Material.DARK_PRISMARINE, 0, 0.2, -0.85, 1.8, 0.2, 0.14),
            new Part(Material.DARK_PRISMARINE, 0.85, 0.2, 0, 0.14, 0.2, 1.8), new Part(Material.DARK_PRISMARINE, -0.85, 0.2, 0, 0.14, 0.2, 1.8));
    /** Mine marine hérissée. */
    private static final List<Part> MINE = List.of(
            new Part(Material.DARK_PRISMARINE, 0, 0, 0, 1.1, 1.1, 1.1), new Part(Material.GOLD_BLOCK, 0, 0, 0, 1.18, 0.25, 1.18),
            new Part(Material.SEA_LANTERN, 0, 0, 0.5, 0.45, 0.45, 0.35), new Part(Material.IRON_BLOCK, 0, 0.75, 0, 0.2, 0.5, 0.2),
            new Part(Material.IRON_BLOCK, 0, -0.75, 0, 0.2, 0.5, 0.2), new Part(Material.IRON_BLOCK, 0.75, 0, 0, 0.5, 0.2, 0.2),
            new Part(Material.IRON_BLOCK, -0.75, 0, 0, 0.5, 0.2, 0.2), new Part(Material.IRON_BLOCK, 0, 0, -0.75, 0.2, 0.2, 0.5));
    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    private void endWrath() { wrathUntil = 0; if (hull != null) { hull.remove(); hull = null; } }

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
        if (wrathUntil > 0 && (System.currentTimeMillis() > wrathUntil || getStats().getShield() <= 0)) endWrath();
    }
    @Override public void onDeath(Player self, Player killer) { endWrath(); }

    class AA extends BasicAttackAbility {
        AA() { super("nautilus", Material.HEAVY_CORE, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (staggered.get(t) == 0) {
                staggered.add(t);
                Kit.phys(c, t, Kit.byLevel(c, 14, 116));
                int root = (int) Math.round(Kit.byLevel(c, 15, 30));
                Kit.root(t, root);
                Fx.scatter(t.getLocation(), 1.5, Material.PRISMARINE, 8);
                if (Kit.alive(t)) Fx.ringOn(t, 0.9, Material.IRON_BLOCK, root);
            }
            if (wrathUntil == 0 || System.currentTimeMillis() > wrathUntil) return;
            double half = ((W) getAbility(2)).dmg(s) / 2;
            Fx.wave(t.getLocation(), 2.5, Material.CYAN_STAINED_GLASS, 8);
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
                // Ancre et chaîne, à la vitesse du projectile
                Location pos = c.getEyeLocation();
                double pitch = pos.getPitch();
                Vector step = dir.clone().normalize();
                boolean[] over = {false};
                Fx.Model anchor = Fx.model(pos, yaw(dir), 1, 14, ANCHOR);
                anchor.pose(yaw(dir), pitch, 1, 1);
                BlockDisplay hook = Kit.display(pos.clone().subtract(0, 1, 0), Material.IRON_BLOCK, 0.01f, 0.01f);
                Fx.link(c, hook, Material.IRON_BLOCK, 0.16, 14);
                Kit.later(14, hook::remove);
                Kit.repeat(1, 1, 12, i -> {
                    if (over[0]) return;
                    pos.add(step);
                    anchor.move(pos); hook.teleport(pos.clone().subtract(0, 1, 0).setRotation(0, 0));
                });
                Kit.shotFrom(c, c.getEyeLocation(), dir, 11.2, 0.9, 20, false, null, null, e -> {
                    Fx.link(c, e, Material.IRON_BLOCK, 0.16, 18);
                    Fx.scatter(e.getLocation().add(0, 0.6, 0), 1.3, Material.PRISMARINE, 8);
                    Kit.magic(c, e, dmg);
                    Kit.reveal(c, e, 23);
                    Kit.stun(e, 20);
                    // Les deux se rejoignent à mi-chemin en 0,9 s
                    double half = Math.max(0, Kit.flatDistance(c.getLocation(), e.getLocation()) - 1.5) / 2;
                    if (half < 0.1) return;
                    boolean fixed = Kit.isEpic(e);
                    if (!fixed) Kit.push(e, Kit.toward(e.getLocation(), c.getLocation()), half, half / 0.9, null);
                    Kit.dash(c, c.getLocation().add(Kit.toward(c.getLocation(), e.getLocation()).multiply(fixed ? half * 2 : half)), (fixed ? half * 2 : half) / 0.9, null);
                }, (hits, at) -> {
                    over[0] = true;
                    anchor.remove(); hook.remove();
                    if (!hits.isEmpty() || !Kit.alive(c)) return;
                    // Mur accroché : Nautilus s'y tracte, moitié de la recharge et du mana rendus
                    if (!Kit.wallAhead(at.clone().subtract(0, 1.6, 0), dir, 1.5)) return;
                    Fx.scatter(at, 1.3, Material.PRISMARINE, 8);
                    Fx.trail(c, Material.CYAN_STAINED_GLASS, 16);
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
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            if (hull != null) hull.remove();
            hull = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 122, HULL);
            hull.ride(c, 1, 120);
            Fx.rise(c, Material.CYAN_STAINED_GLASS, 8);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_NETHERITE, 1f, 0.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f pendant 6 s. Tant qu'il tient, les attaques infligent %.0f dégâts magiques en zone.", shield(s), dmg(s));
        }
    }

    class E extends BaseAbility {
        private static final double[] RADIUS = {3.5, 4.65, 5.9}, INNER = {0, 2.15, 3.5};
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
            // Trois couronnes de geysers, 0 s, 0,3 s et 0,56 s après le lancer
            for (int k = 0; k < 3; k++) wave(c, at, k, 5 + new int[]{0, 6, 11}[k], dmg, monster, slow, hit);
        }
        private void wave(Player c, Location at, int i, int delay, double dmg, double monster, double slow, Set<UUID> hit) {
            Kit.later(delay, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                int n = 8 + i;
                double mid = i == 0 ? 2 : (INNER[i] + RADIUS[i]) / 2;
                for (int k = 0; k < n; k++) {
                    double a = 2 * Math.PI * (k + 0.5 * i) / n;
                    Fx.pillar(at.clone().add(Math.cos(a) * mid, 0, Math.sin(a) * mid), 0.8, 1.8, k % 2 == 0 ? Material.CYAN_STAINED_GLASS : Material.PRISMARINE, 9);
                }
                if (i == 1) Fx.disc(at, RADIUS[i], Material.CYAN_STAINED_GLASS, 9);
                else Kit.ring(at, RADIUS[i], Material.CYAN_STAINED_GLASS, 7);
                for (LivingEntity e : Kit.enemies(c, at, RADIUS[i])) {
                    if (Kit.flatDistance(e.getLocation(), at) < INNER[i] - 0.5) continue; // la vague est déjà passée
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
            Kit.slow(c, 0.95, 9); // immobile pendant le lancer
            Fx.wave(c.getLocation(), 1.8, Material.CYAN_STAINED_GLASS, 9);
            List<Display> mark = Fx.itemOn(target, Material.HEART_OF_THE_SEA, 2.8, 0.9, 310);
            Fx.Model mine = Fx.model(c.getLocation().add(0, 0.9, 0), yaw(Kit.facing(c)), 1, 310, MINE);
            Kit.msg(target, "💣 Une grenade te poursuit !", NamedTextColor.RED);
            Kit.sound(c, Sound.ENTITY_GENERIC_SPLASH, 1f, 0.4f);
            Location pos = c.getLocation();
            Set<UUID> hit = new HashSet<>();
            boolean[] over = {false};
            Kit.repeat(9, 1, 300, i -> {
                if (over[0]) return;
                if (!c.isOnline() || !Kit.hasChampion(c) || !Kit.alive(target) || !target.getWorld().equals(pos.getWorld())
                        || Kit.flatDistance(pos, target.getLocation()) > 30) { over[0] = true; mine.remove(); Fx.clear(mark); return; }
                Vector heading = Kit.toward(pos, target.getLocation());
                double step = (2.75 + 4.67 * i / 20.0) / 20, left = Kit.flatDistance(pos, target.getLocation());
                pos.add(Kit.toward(pos, target.getLocation()).multiply(Math.min(step, left)));
                pos.setY(target.getLocation().getY());
                mine.move(pos.clone().add(0, 0.9, 0));
                if (i % 2 == 0) mine.pose(yaw(heading), i * 25, 1, 2); // roule vers sa proie
                if (left <= step + 0.5) { // explosion finale
                    over[0] = true;
                    mine.remove(); Fx.clear(mark);
                    Fx.explode(target.getLocation(), 3, Material.CYAN_STAINED_GLASS, Material.PRISMARINE);
                    Fx.pillar(target.getLocation(), 2, 6, Material.CYAN_STAINED_GLASS, 18);
                    Fx.spikes(target.getLocation(), 2.6, 10, Material.DARK_PRISMARINE, 14);
                    Kit.sound(target, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.7f);
                    if (Kit.isEnemy(c, target)) { Kit.magic(c, target, main); Kit.knockup(target, stun); }
                    erupt(c, target, target.getLocation(), 3, path, stun, hit);
                } else if (i % 5 == 0) {
                    Fx.pillar(pos, 1.4, 2.6, Material.CYAN_STAINED_GLASS, 12);
                    Fx.spikes(pos, 2, 7, Material.PRISMARINE, 6);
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
