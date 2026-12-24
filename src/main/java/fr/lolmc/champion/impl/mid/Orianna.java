package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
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
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Orianna, valeurs du wiki LoL. */
public final class Orianna extends BaseChampion {

    private static final double LEASH = 12.5;

    // Passif Remontoir : attaques répétées sur la même cible de plus en plus fortes
    private final Stacks winding = new Stacks(2, 4000);
    private UUID lastTarget;

    // La Balle : posée au sol (ballAt), portée par un allié (carrier), sinon sur Orianna
    private Location ballAt;
    private Player carrier;
    private int flight = 0; // numéro du vol en cours, 0 = immobile
    private int flights = 0, age = 0;

    public Orianna() {
        super("orianna", "Orianna", ChampionRole.MID,
                new ChampionStats(565, 44, 0, 20, 26, 0.658, 0, 325, 6.55, 7));
        getStats().setGrowthStats(110, 2.6, 4.2, 1.3, 0.035, 0.55);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.MANA, 418, 25, 8, 0.8);
    }

    // ── La Balle ──

    private Location ballLoc(Player c) {
        if (ballAt != null && ballAt.getWorld().equals(c.getWorld())) return ballAt.clone();
        if (carrier != null && Kit.alive(carrier) && carrier.getWorld().equals(c.getWorld())) return carrier.getLocation();
        return c.getLocation();
    }
    private void recall() { ballAt = null; carrier = null; flight = 0; }

    @Override public void onTick(Player c) {
        if (carrier != null && !Kit.alive(carrier)) { // porteur mort : la Balle reste sur place
            ballAt = carrier.getLocation(); carrier = null;
        }
        if (flight == 0 && (ballAt != null || carrier != null)
                && (ballAt != null && !ballAt.getWorld().equals(c.getWorld()) || ballLoc(c).distance(c.getLocation()) > LEASH)) recall();
        int r = Kit.rank(c, 3);
        if (r > 0 && ballAt == null) {
            // Bonus renouvelé à chaque passage, donc retiré tout seul quand la Balle s'en va
            double v = Kit.at(r, 6, 12, 18, 24, 30);
            Kit.resist(carrier != null ? carrier : c, v, v, 5);
        }
        if (flight == 0 && age++ % 2 == 0) {
            Location at = ballLoc(c);
            if (ballAt != null) Kit.ring(at, 0.5, Material.IRON_BLOCK, 12);
            else Kit.beam(at.add(0, 1.7, 0), new Vector(0, 1, 0), 1, Material.IRON_BLOCK, 11);
        }
    }
    @Override public void onDeath(Player c, Player killer) { recall(); }

    /** Fait voler la Balle vers {@code dest} (qui peut bouger) ; {@code onHit} une fois par ennemi traversé. */
    private void fly(Player c, Supplier<Location> dest, double speed, double width, Set<UUID> seen,
                     Consumer<LivingEntity> onHit, Runnable onEnd) {
        ballAt = ballLoc(c); carrier = null;
        int id = flight = ++flights;
        Kit.repeat(0, 1, 60, i -> {
            if (flight != id) return;
            Location to = dest.get();
            Vector v = to.toVector().subtract(ballAt.toVector());
            double left = v.length(), st = Math.min(speed / 20, left);
            if (left > 1e-3) ballAt.add(v.multiply(st / left));
            Kit.beam(ballAt.clone().add(0, 0.6, 0), new Vector(0, 1, 0), 1, Material.IRON_BLOCK, 3);
            for (var e : Kit.enemies(c, ballAt, width + 0.5)) if (seen.add(e.getUniqueId())) onHit.accept(e);
            if (flight == id && (left <= speed / 20 || i == 59)) { flight = 0; ballAt = to.clone(); onEnd.run(); }
        });
    }

    class AA extends BasicAttackAbility {
        AA() { super("orianna", Material.IRON_NUGGET, 6.55, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!t.getUniqueId().equals(lastTarget)) winding.clear();
            lastTarget = t.getUniqueId();
            double base = Kit.byLevel(c, 10, 50) + 0.15 * s.getFinalAP();
            double bonus = base * (1 + 0.15 * winding.get(t));
            winding.add(t);
            Kit.magic(c, t, bonus);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_orianna", "Ordre : Attaque", Material.IRON_BLOCK, AbilitySlot.Q,
                    new double[]{7, 6, 5, 4, 3}, 8.25, 0, DamageType.MAGICAL);
            resourceCost = 35;
            previewCircle(8.25, 1.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (flight != 0) { cancelCast(); Kit.msg(c, "La Balle est en mouvement", NamedTextColor.GRAY); return; }
            Location dest = Kit.ground(c, 8.25);
            // Balle sur Orianna : au moins 1,5 bloc de trajet
            if (ballAt == null && carrier == null && Kit.flatDistance(dest, c.getLocation()) < 1.5)
                dest = c.getLocation().add(Kit.facing(c).multiply(1.5));
            Location to = dest;
            double dmg = dmg(s);
            boolean[] first = {true};
            Consumer<LivingEntity> hit = e -> { Kit.magic(c, e, first[0] ? dmg : dmg * 0.70); first[0] = false; };
            Set<UUID> seen = new HashSet<>();
            fly(c, () -> to, 14, 0.8, seen, hit, () -> {
                Kit.ring(to, 1.75, Material.LIGHT_BLUE_STAINED_GLASS, 8);
                for (var e : Kit.enemies(c, to, 1.75)) if (seen.add(e.getUniqueId())) hit.accept(e);
            });
            Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("La Balle fonce vers le point visé : %.0f dégâts magiques, 70%% après la première cible. Elle reste sur place.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_orianna", "Ordre : Dissonance", Material.REDSTONE, AbilitySlot.W,
                    new double[]{7, 7, 7, 7, 7}, 0, 2.25, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 110, 150, 190, 230) + 0.85 * s.getFinalAP(); }
        @Override public Location getAoeTargetFor(Player p) { return ballLoc(p); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = ballLoc(c);
            double dmg = dmg(s), pct = Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40);
            Kit.burst(at, Material.LIGHT_BLUE_STAINED_GLASS, 2.25);
            for (var e : Kit.enemies(c, at, 2.25)) Kit.magic(c, e, dmg);
            Set<Player> inside = new HashSet<>();
            Kit.zone(c, at, 2.25, 60, 5, Material.LIGHT_BLUE_STAINED_GLASS, l -> {
                for (var e : l) Kit.slowDecaying(e, pct, 40);
                Set<Player> now = new HashSet<>(Kit.allies(c, at, 2.25, true));
                for (Player a : now) Kit.speed(a, pct, 5);
                for (Player a : inside) if (!now.contains(a)) Kit.speedDecaying(a, pct, 40); // en sortant
                inside.clear(); inside.addAll(now);
            });
            Kit.later(61, () -> { for (Player a : inside) if (Kit.alive(a)) Kit.speedDecaying(a, pct, 40); });
            at.getWorld().playSound(at, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Onde autour de la Balle : %.0f dégâts magiques, puis un champ de 3 s qui ralentit les ennemis et accélère les alliés de %.0f%%.",
                    dmg(s), Kit.at(getLevel(), 20, 25, 30, 35, 40));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_orianna", "Ordre : Protection", Material.IRON_CHESTPLATE, AbilitySlot.E,
                    new double[]{9, 9, 9, 9, 9}, 11.2, 0, DamageType.MAGICAL);
            resourceCost = 60;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.30 * s.getFinalAP(); }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 55, 90, 125, 160, 195) + 0.45 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (flight != 0) { cancelCast(); Kit.msg(c, "La Balle est en mouvement", NamedTextColor.GRAY); return; }
            Player ally = Kit.aimedAllyOrSelf(c, 11.2);
            double dmg = dmg(s), shield = shield(s);
            fly(c, () -> Kit.alive(ally) && ally.getWorld().equals(c.getWorld()) ? ally.getLocation() : ballLoc(c),
                    18.5, 0.8, new HashSet<>(), e -> Kit.magic(c, e, dmg), () -> {
                if (!Kit.alive(ally)) return; // la Balle reste où elle est
                ballAt = null; carrier = ally.equals(c) ? null : ally;
                Kit.shield(c, ally, shield, 50);
                Kit.ring(ally.getLocation(), 1, Material.IRON_BLOCK, 10);
            });
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("La Balle rejoint l'allié visé (ou Orianna) : bouclier de %.0f (2,5 s) et %.0f dégâts magiques aux ennemis traversés. Passif : le porteur gagne %.0f d'armure et de RM.",
                    shield(s), dmg(s), Kit.at(getLevel(), 6, 12, 18, 24, 30));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_orianna", "Ordre : Onde de choc", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{110, 95, 80}, 0, 4.15, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 225, 350, 475) + 1.10 * s.getFinalAP(); }
        @Override public Location getAoeTargetFor(Player p) { return ballLoc(p); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.ring(ballLoc(c), 4.15, Material.IRON_BLOCK, 10);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Location at = ballLoc(c);
                Kit.burst(at, Material.IRON_BLOCK, 4.15);
                for (var e : Kit.enemies(c, at, 4.15)) {
                    Kit.magic(c, e, dmg);
                    if (!Kit.alive(e)) continue;
                    Kit.stun(e, 15);
                    Kit.pull(e, at, 3.25, 10);
                }
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 0,5 s, onde de choc autour de la Balle : %.0f dégâts magiques, attire les ennemis et les étourdit 0,75 s.", dmg(s));
        }
    }
}
