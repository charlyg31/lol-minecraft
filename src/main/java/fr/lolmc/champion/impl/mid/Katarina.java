package fr.lolmc.champion.impl.mid;

import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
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
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Katarina, valeurs du wiki LoL. Aucune ressource. */
public final class Katarina extends BaseChampion {

    /** Dague : lame vers l'avant, garde dorée et poignée rouge. */
    private static final List<Fx.Part> DAGGER = List.of(
            new Fx.Part(Material.IRON_BLOCK, 0, 0, 0.45, 0.2, 0.06, 0.8), new Fx.Part(Material.QUARTZ_BLOCK, 0, 0, 0.92, 0.1, 0.05, 0.22),
            new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0, 0.5, 0.12, 0.1), new Fx.Part(Material.RED_CONCRETE, 0, 0, -0.25, 0.12, 0.12, 0.4));
    /** Couronne de lames du Lotus mortel. */
    private static final List<Fx.Part> LOTUS = lotusParts();
    private static List<Fx.Part> lotusParts() {
        List<Fx.Part> l = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i, x = Math.cos(a), z = Math.sin(a);
            boolean alongX = i % 4 == 0, alongZ = i % 4 == 2;
            l.add(new Fx.Part(Material.IRON_BLOCK, x * 1.6, 1.0 + 0.25 * (i % 2), z * 1.6, alongX ? 1.1 : alongZ ? 0.16 : 0.5, 0.07, alongZ ? 1.1 : alongX ? 0.16 : 0.5));
            l.add(new Fx.Part(Material.RED_STAINED_GLASS, x * 2.2, 1.0 + 0.25 * (i % 2), z * 2.2, 0.35, 0.1, 0.35));
        }
        return l;
    }

    /** Dague au sol (4 s) : la ramasser frappe tout autour. */
    private static final class Dagger {
        final Location at; final Fx.Model model; boolean gone;
        Dagger(Location at) {
            this.at = at.clone();
            model = Fx.model(at.clone().add(0, 0.75, 0), 30, 1.1, 90, DAGGER);
            model.pose(30, 80, 1.1, 1); // plantée, pointe en bas
        }
        void remove() { gone = true; model.remove(); }
    }
    /** Dague qui tournoie de {@code from} à {@code to} en {@code ticks}, en cloche de {@code height} blocs. */
    private static void toss(Location from, Location to, double height, int ticks) {
        Fx.Model d = Fx.model(from, 30, 1.1, ticks + 1, DAGGER);
        Vector path = to.clone().add(0, 0.75, 0).toVector().subtract(from.toVector());
        Kit.repeat(1, 1, ticks - 1, i -> {
            double k = (i + 1.0) / ticks;
            d.move(from.clone().add(path.clone().multiply(k)).add(0, 4 * height * k * (1 - k), 0));
            d.pose(30, ticks - i <= 5 ? 80 : i * 55, 1.1, 1);
        });
    }
    private final List<Dagger> daggers = new ArrayList<>();
    private BukkitTask lotus;
    private Fx.Model blades;

    public Katarina() {
        super("katarina", "Katarina", ChampionRole.MID,
                new ChampionStats(672, 58, 0, 32, 32, 0.658, 0, 335, 1.25, 7.5));
        getStats().setGrowthStats(108, 3.2, 4.7, 2.05, 0.0274, 0.7);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("katarina", Material.IRON_SWORD, 2.55, BaseAbility.DamageType.PHYSICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
    }

    // ── Passif Voracité ──

    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        for (int i = 1; i <= 4; i++) getAbility(i).reduceCooldown(c, 15);
        Kit.msg(c, "🗡 Voracité : recharges -15 s", NamedTextColor.RED);
    }

    private double slashDamage(Player c) {
        return Kit.byLevel(c, 68, 240) + 0.60 * getStats().getBonusAD()
                + Kit.byStep(c, new int[]{6, 11, 16}, 0.70, 0.80, 0.90, 1.00) * getStats().getFinalAP();
    }

    private void land(Player c, Location at) {
        if (!Kit.hasChampion(c) || !c.getWorld().equals(at.getWorld())) return;
        Dagger d = new Dagger(at);
        daggers.add(d);
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Kit.repeat(1, 2, 40, i -> {
            if (Kit.alive(c) && Kit.champ(c) == this && c.getWorld().equals(at.getWorld()) && c.getLocation().distance(at) <= 1.5) {
                d.remove();
                slash(c);
            } else if (i == 39 || !Kit.hasChampion(c)) d.remove();
            else if (i % 10 == 0) Kit.ring(at, 1.5, Material.RED_STAINED_GLASS, 21); // portée de ramassage
            if (d.gone) { daggers.remove(d); task[0].cancel(); }
        });
    }

    private void slash(Player c) {
        double dmg = slashDamage(c);
        for (var e : Kit.enemies(c, c.getLocation(), 3.4)) {
            Kit.magic(c, e, dmg);
            if (Kit.isChampion(e)) Kit.onHitEffects(c, e);
        }
        BaseAbility e = getAbility(3);
        e.reduceCooldown(c, e.getCurrentCooldown(getStats()) * Kit.byStep(c, new int[]{6, 11, 16}, 0.78, 0.84, 0.90, 0.96));
        Fx.slash(c.getLocation().add(0, 0.9, 0), Kit.facing(c), 3.4, 360, Material.RED_STAINED_GLASS);
        Fx.wave(c.getLocation(), 3.4, Material.LIGHT_GRAY_STAINED_GLASS, 7);
        Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.3f);
    }

    // Lancer un autre sort arrête le Lotus mortel
    @Override public void onAbilityCast(Player c, int slot) { if (slot != 4) stopLotus(); }
    private void stopLotus() {
        if (lotus != null) { lotus.cancel(); lotus = null; }
        if (blades != null) { blades.remove(); blades = null; }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_katarina", "Lame rebondissante", Material.IRON_SWORD, AbilitySlot.Q,
                    new double[]{11, 10, 9, 8, 7}, 6.9, 0, DamageType.MAGICAL);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 115, 150, 185, 220) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = t != null && c.getLocation().distance(t.getLocation()) <= 6.9 ? t : Kit.aimed(c, 6.9);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible à portée", NamedTextColor.GRAY); return; }
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 0.8f, 1.6f);
            bounce(c, c.getEyeLocation(), target, dmg(s), new HashSet<>());
        }
        private void bounce(Player c, Location from, LivingEntity e, double dmg, Set<UUID> hit) {
            // Premier trajet à 1600 unités/s, puis 0,15 s par rebond
            double speed = hit.isEmpty() ? 16 : Math.max(4, from.distance(e.getLocation().add(0, 1, 0)) / 0.15);
            hit.add(e.getUniqueId());
            Kit.homingFrom(c, from, e, speed, Material.IRON_SWORD, () -> {
                Location at = e.getLocation();
                Fx.cut(e, Material.RED_STAINED_GLASS, 1);
                Kit.magic(c, e, dmg);
                if (hit.size() == 1) { // la dague retombe derrière la première cible
                    Vector dir = Kit.toward(c.getLocation(), at);
                    Location fall = at.clone();
                    for (double x = 0.5; x <= 3.5; x += 0.5) {
                        Location l = at.clone().add(dir.clone().multiply(x));
                        if (!Kit.free(l)) break;
                        fall = l;
                    }
                    Location spot = fall;
                    Kit.ring(spot, 1.5, Material.GRAY_STAINED_GLASS, 20);
                    toss(at.clone().add(0, 1.2, 0), spot, 2.5, 20);
                    Kit.later(20, () -> land(c, spot));
                }
                if (hit.size() >= 3) return;
                Kit.enemies(c, at, 4.5).stream().filter(x -> !hit.contains(x.getUniqueId()) && c.canSee(x))
                        .min(Comparator.comparingDouble(x -> x.getLocation().distanceSquared(at)))
                        .ifPresent(n -> bounce(c, at.clone().add(0, 1, 0), n, dmg, hit));
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Dague qui rebondit sur 3 ennemis : %.0f dégâts magiques chacun. Elle retombe derrière la première cible.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_katarina", "Préparation", Material.FEATHER, AbilitySlot.W,
                    new double[]{15, 14, 13, 12, 11}, 0, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = c.getLocation().clone();
            Kit.speedDecaying(c, Kit.at(getLevel(), 0.50, 0.60, 0.70, 0.80, 0.90), 25);
            Kit.ring(at, 1.5, Material.GRAY_STAINED_GLASS, 25);
            toss(at.clone().add(0, 1.8, 0), at, 5, 25);
            Fx.rise(c, Material.RED_STAINED_GLASS, 8);
            Fx.trail(c, Material.RED_STAINED_GLASS, 15);
            Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 0.6f, 1.6f);
            Kit.later(25, () -> land(c, at));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance une dague en l'air, qui retombe sur place après 1,25 s, et gagne %.0f%% de vitesse qui s'estompe.",
                    Kit.at(getLevel(), 50, 60, 70, 80, 90));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_katarina", "Shunpo", Material.ENDER_PEARL, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 7.75, 0, DamageType.MAGICAL);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 20, 30, 40, 50, 60) + 0.40 * s.getFinalAD() + 0.25 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location dest = destination(c, t), left = c.getLocation();
            if (dest == null || !Kit.blinkTo(c, dest)) { cancelCast(); Kit.msg(c, "Vise une dague, un ennemi ou un allié", NamedTextColor.GRAY); return; }
            Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.6f);
            Location here = c.getLocation();
            Fx.scatter(left, 1, Material.RED_STAINED_GLASS, 8); // disparaît ici, réapparaît là-bas
            Vector path = here.toVector().subtract(left.toVector());
            if (path.lengthSquared() > 1) Fx.beam(left.clone().add(0, 1, 0), path, path.length(), 0.25, Material.RED_CONCRETE, Material.RED_STAINED_GLASS, 7);
            Fx.wave(here, 1.2, Material.RED_STAINED_GLASS, 7);
            LivingEntity e = Kit.enemies(c, here, 2.8).stream()
                    .min(Comparator.<LivingEntity>comparingInt(x -> Kit.isChampion(x) ? 0 : 1)
                            .thenComparingDouble(x -> x.getLocation().distanceSquared(here))).orElse(null);
            if (e != null) { Kit.magic(c, e, dmg(s)); Fx.cut(e, Material.IRON_BLOCK, 2); }
            if (e == null || Kit.alive(e)) LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
        }
        /** Dague visée d'abord, puis ennemi, puis allié. */
        private Location destination(Player c, Player t) {
            Vector look = c.getEyeLocation().getDirection();
            Dagger best = null; double bestDot = 0.94;
            for (Dagger d : daggers) {
                if (d.gone || !d.at.getWorld().equals(c.getWorld()) || d.at.distance(c.getLocation()) > 7.75) continue;
                Vector to = d.at.clone().add(0, 0.4, 0).toVector().subtract(c.getEyeLocation().toVector());
                double dot = to.lengthSquared() < 1e-6 ? 1 : to.normalize().dot(look);
                if (dot > bestDot) { bestDot = dot; best = d; }
            }
            if (best != null) return best.at.clone();
            LivingEntity e = t != null && c.getLocation().distance(t.getLocation()) <= 7.75 ? t : Kit.aimed(c, 7.75);
            if (e == null) e = Kit.aimedAlly(c, 7.75);
            if (e == null) return null;
            // Derrière la cible si la place est libre, sinon devant
            Vector dir = Kit.toward(c.getLocation(), e.getLocation());
            Location behind = e.getLocation().add(dir.clone().multiply(1.2));
            return Kit.free(behind) ? behind : e.getLocation().subtract(dir.multiply(1.2));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se téléporte sur une dague, un ennemi ou un allié et inflige %.0f dégâts magiques à l'ennemi le plus proche. "
                    + "Ramasser une dague rend presque toute la recharge.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_katarina", "Lotus mortel", Material.NETHERITE_SWORD, AbilitySlot.R,
                    new double[]{75, 60, 45}, 0, 5.5, DamageType.MIXED);
        }
        private double magic(ChampionStats s) { return Kit.at(getLevel(), 25, 37.5, 50) + 0.19 * s.getFinalAP(); }
        private double phys(ChampionStats s) { return (0.16 + 0.50 * s.getBonusAttackSpeedRatio()) * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (Kit.enemyChampions(c, c.getLocation(), 5.5).stream().noneMatch(Kit::alive)) {
                cancelCast(); Kit.msg(c, "Aucun champion ennemi à portée", NamedTextColor.GRAY); return;
            }
            stopLotus();
            double magic = magic(s), phys = phys(s);
            LolPlugin.getInstance().getAutoAttackManager().clearLock(c); // attaquer l'interromprait
            float yaw = c.getLocation().getYaw();
            Fx.Model wheel = blades = Fx.model(c.getLocation(), yaw, 0.3, 54, LOTUS);
            Fx.wave(c.getLocation(), 5.5, Material.RED_STAINED_GLASS, 10);
            // 15 salves en 2,5 s (une toutes les 0,166 s) sur les 3 champions les plus proches
            lotus = Kit.channel(c, 50, 1, true, tick -> {
                Location at = c.getLocation();
                wheel.move(at);
                wheel.pose(yaw + tick * 40, 0, Math.min(1, 0.4 + tick * 0.1), 1);
                if (tick % 12 == 0) Kit.ring(at, 5.5, Material.RED_STAINED_GLASS, Math.min(13, 50 - tick)); // portée
                if (tick * 3 % 10 >= 3) return;
                int i = tick * 3 / 10;
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.5f, 1.7f);
                Kit.enemyChampions(c, at, 5.5).stream().filter(e -> Kit.alive(e) && c.canSee(e))
                        .sorted(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(at))).limit(3)
                        .forEach(e -> Kit.homing(c, e, 24, Material.IRON_SWORD, () -> {
                            Kit.magic(c, e, magic);
                            if (phys > 0) Kit.phys(c, e, phys);
                            Kit.grievousWounds(e, 60);
                            if (i % 4 == 0) Kit.onHitEffects(c, e); // effets à l'impact à 25 % : une salve sur quatre
                        }));
            }, done -> { lotus = null; stopLotus(); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tourne 2,5 s et lance 15 salves de dagues sur 3 champions : %.0f dégâts magiques et %.0f physiques par dague, "
                    + "avec blessures graves.", magic(s), phys(s));
        }
    }
}
