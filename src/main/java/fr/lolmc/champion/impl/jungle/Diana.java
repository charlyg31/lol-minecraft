package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Diana, valeurs du wiki LoL. */
public final class Diana extends BaseChampion {

    private double passiveSpeed = 0;   // vitesse d'attaque du passif actuellement appliquée
    private long hastedUntil = 0;      // passif triplé après un sort
    private int hits = 0;
    private long hitsUntil = 0;
    private final Map<UUID, Long> moonlight = new HashMap<>(); // cible → fin du Clair de lune
    private final Map<UUID, List<Display>> moons = new HashMap<>(); // lune au-dessus des cibles marquées
    private final List<Display> glow = new ArrayList<>(); // la prochaine attaque balaie

    public Diana() {
        super("diana", "Diana", ChampionRole.JUNGLE,
                new ChampionStats(640, 57, 0, 31, 32, 0.625, 0, 345, 1.5, 6.5));
        getStats().setGrowthStats(109, 3, 4.3, 2.05, 0.0225, 0.85);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 375, 25, 8, 0.8);
    }

    // ── Passif : Lame sélène ──

    private void updateSpeed(Player c) {
        double v = Kit.byLevel(c, 0.15, 0.35) * (System.currentTimeMillis() < hastedUntil ? 3 : 1);
        if (Math.abs(v - passiveSpeed) < 1e-9) return;
        getStats().addBonusAttackSpeed(v - passiveSpeed);
        passiveSpeed = v;
    }
    @Override public void onTick(Player c) { updateSpeed(c); }
    @Override public void onAbilityCast(Player c, int slot) {
        hastedUntil = System.currentTimeMillis() + 5000;
        updateSpeed(c);
    }

    private boolean moonlit(LivingEntity e) { return moonlight.getOrDefault(e.getUniqueId(), 0L) > System.currentTimeMillis(); }

    private void moonlight(LivingEntity e) {
        moonlight.put(e.getUniqueId(), System.currentTimeMillis() + 3000);
        var old = moons.put(e.getUniqueId(), Fx.itemOn(e, Material.NETHER_STAR, 2.6, 0.7, 60));
        if (old != null) Fx.clear(old);
    }
    private void clearMoonlight() {
        moonlight.clear();
        moons.values().forEach(Fx::clear);
        moons.clear();
    }
    @Override public void onDeath(Player c, Player killer) { Fx.clear(glow); }

    /** Croissant de lune, pointes vers l'arrière. */
    private static Fx.Model crescent(Location at, double yaw, double scale, int ticks) {
        Material w = Material.SEA_LANTERN, b = Material.LIGHT_BLUE_STAINED_GLASS;
        return Fx.model(at, yaw, scale, ticks, List.of(
                new Fx.Part(w, 0, 0, 0.4, 0.6, 0.16, 0.36), new Fx.Part(w, 0.48, 0, 0.24, 0.45, 0.15, 0.32), new Fx.Part(w, -0.48, 0, 0.24, 0.45, 0.15, 0.32),
                new Fx.Part(w, 0.8, 0, -0.08, 0.3, 0.13, 0.4), new Fx.Part(w, -0.8, 0, -0.08, 0.3, 0.13, 0.4),
                new Fx.Part(b, 0.95, 0, -0.45, 0.16, 0.1, 0.45), new Fx.Part(b, -0.95, 0, -0.45, 0.16, 0.1, 0.45), new Fx.Part(b, 0, 0, 0.45, 1.5, 0.28, 0.5)));
    }

    class AA extends BasicAttackAbility {
        AA() { super("diana", Material.DIAMOND_HOE, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (now > hitsUntil) hits = 0;
            hitsUntil = now + 5000;
            if (++hits < 3) {
                Fx.clear(glow);
                if (hits == 2) glow.addAll(Fx.itemOn(c, Material.PRISMARINE_CRYSTALS, 2.6, 0.6, 100));
                return;
            }
            hits = 0;
            Fx.clear(glow);
            double d = Kit.byLevel(c, 20, 220) + 0.50 * s.getFinalAP();
            Set<LivingEntity> all = new HashSet<>(Kit.enemies(c, t.getLocation(), 2.4));
            all.add(t);
            for (LivingEntity e : all) Kit.magic(c, e, Kit.isMonster(e) ? d * 2.7 : d);
            Fx.slash(c.getLocation().add(0, 1, 0), Kit.toward(c.getLocation(), t.getLocation()), 2.8, 200, Material.LIGHT_BLUE_STAINED_GLASS);
            Fx.cut(t, Material.SEA_LANTERN, 1);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.5f);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_diana", "Croissant lunaire", Material.CLOCK, AbilitySlot.Q,
                    new double[]{8, 7.5, 7, 6.5, 6}, 9, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewCircle(9, 1.85);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 105, 140, 175, 210) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getLocation(), to = Kit.ground(c, 9);
            double dist = Math.max(1, from.distance(to));
            Vector f = Kit.toward(from, to), a = from.toVector(), b = to.toVector();
            // Arc de cercle : part sur la droite et revient sur le point visé
            Vector mid = a.clone().midpoint(b).add(new Vector(-f.getZ(), 0, f.getX()).multiply(dist * 0.5));
            int n = (int) Math.max(5, Math.round(dist * 1.2 / 19 * 20));
            Set<UUID> hit = new HashSet<>();
            Location[] prev = {from.clone().add(0, 1, 0)};
            BukkitTask[] task = new BukkitTask[1];
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.5f);
            Kit.ring(to, 1.85, Material.LIGHT_BLUE_STAINED_GLASS, n + 2);
            Fx.Model moon = crescent(prev[0], from.getYaw(), 1.1, n + 3);
            task[0] = Kit.repeat(1, 1, n, i -> {
                double u = (i + 1) / (double) n;
                Location p = a.clone().multiply((1 - u) * (1 - u)).add(mid.clone().multiply(2 * u * (1 - u)))
                        .add(b.clone().multiply(u * u)).toLocation(from.getWorld()).add(0, 1, 0);
                if (!c.isOnline() || fr.lolmc.champion.impl.mid.Yasuo.blocksProjectile(c, prev[0], p)) { task[0].cancel(); moon.remove(); return; }
                Vector way = p.toVector().subtract(prev[0].toVector());
                prev[0] = p;
                boolean end = i == n - 1;
                moon.move(p);
                moon.pose(Math.toDegrees(Math.atan2(-way.getX(), way.getZ())), 0, 1.1, 1);
                if (i % 2 == 0) Fx.sphere(p, 0.35, Material.LIGHT_BLUE_STAINED_GLASS, 10); // sillage de l'arc
                if (end) { moon.remove(); Fx.explode(to, 1.85, Material.LIGHT_BLUE_STAINED_GLASS, Material.SEA_LANTERN); }
                for (LivingEntity e : Kit.enemies(c, p, end ? 1.85 : 1.1)) {
                    if (!hit.add(e.getUniqueId())) continue;
                    moonlight(e);
                    Kit.reveal(c, e, 60);
                    Kit.magic(c, e, dmg);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rayon en arc de cercle : %.0f dégâts magiques, révèle et marque les ennemis du Clair de lune (3 s).", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_diana", "Corps célestes", Material.PRISMARINE_CRYSTALS, AbilitySlot.W,
                    new double[]{15, 13.5, 12, 10.5, 9}, 0, 2, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double shield(ChampionStats s) {
            return Kit.at(getLevel(), 45, 60, 75, 90, 105) + 0.30 * s.getFinalAP() + 0.14 * s.getBonusHP();
        }
        private double orb(ChampionStats s) { return Kit.at(getLevel(), 20, 32, 44, 56, 68) + 0.18 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double shield = shield(s), orb = orb(s);
            Kit.shield(c, c, shield, 100);
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
            Fx.shield(c, Material.LIGHT_BLUE_STAINED_GLASS, 100);
            int[] orbs = {3};
            Fx.Model[] balls = new Fx.Model[3];
            for (int k = 0; k < 3; k++) balls[k] = Fx.model(c.getLocation().add(0, 1, 0), 0, 1, 102, List.of(
                    new Fx.Part(Material.SEA_LANTERN, 0, 0, 0, 0.34, 0.34, 0.34), new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 0, 0, 0.52, 0.52, 0.52)));
            Kit.repeat(1, 1, 100, i -> {
                if (orbs[0] <= 0) return;
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { for (var m : balls) m.remove(); orbs[0] = 0; return; }
                for (int k = 0; k < orbs[0]; k++) { // orbes en rotation, sens inverse des aiguilles d'une montre
                    double ang = -i * 0.17 + k * 2 * Math.PI / 3;
                    balls[k].move(c.getLocation().add(Math.cos(ang) * 1.6, 1, Math.sin(ang) * 1.6));
                }
                if (i % 3 != 1) return;
                var l = Kit.enemies(c, c.getLocation(), 2.4);
                if (l.isEmpty()) return;
                balls[--orbs[0]].remove();
                Fx.wave(c.getLocation(), 2.4, Material.LIGHT_BLUE_STAINED_GLASS, 6);
                for (LivingEntity e : l) { Kit.magic(c, e, orb); Fx.scatter(e.getLocation().add(0, 0.8, 0), 0.9, Material.SEA_LANTERN, 5); }
                if (orbs[0] == 0) { // les 3 orbes ont explosé : 2e bouclier
                    Kit.shield(c, c, shield, 100);
                    Fx.shield(c, Material.WHITE_STAINED_GLASS, 100);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f (5 s) et 3 orbes qui explosent au contact : %.0f dégâts magiques chacun. Si les 3 explosent, le bouclier est accordé une 2e fois.", shield(s), orb(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_diana", "Rush lunaire", Material.ENDER_PEARL, AbilitySlot.E,
                    new double[]{22, 20, 18, 16, 14}, 8.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 70, 90, 110, 130) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 8.9);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            boolean lit = moonlit(e);
            if (lit) clearMoonlight(); // le Clair de lune disparaît de tous les ennemis
            Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.5f);
            Fx.trail(c, lit ? Material.SEA_LANTERN : Material.LIGHT_BLUE_STAINED_GLASS, (int) Math.ceil(Kit.flatDistance(c.getLocation(), e.getLocation())) + 1);
            Kit.dashTo(c, e, 20, () -> {
                Fx.slash(c.getLocation().add(0, 1, 0), Kit.toward(c.getLocation(), e.getLocation()), 2.2, 150, Material.WHITE_STAINED_GLASS);
                Fx.cut(e, Material.SEA_LANTERN, 2);
                Kit.magic(c, e, dmg);
            });
            if (lit) Kit.later(1, () -> reduceCooldown(c, getRemainingCooldown(c) - 0.25));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fonce sur un ennemi : %.0f dégâts magiques. S'il porte le Clair de lune, la recharge tombe à 0,25 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_diana", "Attraction lunaire", Material.END_CRYSTAL, AbilitySlot.R,
                    new double[]{100, 90, 80}, 0, 4.75, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 300, 400) + 0.60 * s.getFinalAP(); }
        private double extra(ChampionStats s) { return Kit.at(getLevel(), 35, 60, 85) + 0.15 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double base = dmg(s), extra = extra(s), slow = Kit.at(getLevel(), 0.40, 0.50, 0.60);
            Kit.ring(c.getLocation(), 4.75, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 0.7f);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                int champs = 0;
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 4.75)) {
                    if (Kit.isChampion(e)) champs++;
                    Kit.reveal(c, e, 40);
                    Fx.link(c, e, Material.WHITE_STAINED_GLASS, 0.14, 8);
                    Kit.pull(e, c.getLocation(), 2.25, 12);
                    Kit.slow(e, slow, 40);
                }
                if (champs == 0) return; // le faisceau ne tombe que si un champion est attiré
                double dmg = base + extra * Math.min(4, champs - 1);
                List<Display> area = Fx.ringOn(c, 4.75, Material.SEA_LANTERN, 20); // le faisceau suit Diana
                rise(c, champs);
                Kit.later(20, () -> {
                    Fx.clear(area);
                    if (!Kit.alive(c)) return;
                    Fx.pillar(c.getLocation(), 4.5, 8, Material.WHITE_STAINED_GLASS, 14);
                    Fx.pillar(c.getLocation(), 2.2, 8, Material.SEA_LANTERN, 12);
                    Fx.explode(c.getLocation(), 4.75, Material.LIGHT_BLUE_STAINED_GLASS, Material.QUARTZ_BLOCK);
                    Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1f, 1.4f);
                    for (LivingEntity e : Kit.enemies(c, c.getLocation(), 4.75)) Kit.magic(c, e, dmg);
                });
            });
        }
        /** La lune se lève au-dessus de Diana, plus pleine à chaque champion attiré, puis s'abat. */
        private void rise(Player c, int champs) {
            double size = 0.8 + 0.2 * Math.min(5, champs);
            Material q = Material.QUARTZ_BLOCK, g = Material.LIGHT_GRAY_CONCRETE;
            Fx.Model moon = Fx.model(c.getLocation().add(0, 3, 0), 0, 0.2, 26, List.of(
                    new Fx.Part(Material.SEA_LANTERN, 0, 0, 0, 1.7, 1.7, 1.7), new Fx.Part(q, 0, 0, 0, 2.2, 1.2, 1.2), new Fx.Part(q, 0, 0, 0, 1.2, 2.2, 1.2),
                    new Fx.Part(q, 0, 0, 0, 1.2, 1.2, 2.2), new Fx.Part(g, 0.3, -1.08, 0.2, 0.4, 0.1, 0.4), new Fx.Part(g, -0.25, 0.3, 1.08, 0.4, 0.4, 0.1),
                    new Fx.Part(g, 1.08, 0.2, -0.3, 0.1, 0.45, 0.45), new Fx.Part(g, -1.08, -0.2, 0.1, 0.1, 0.35, 0.35), new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 0, 0, 2.6, 2.6, 2.6)));
            Kit.repeat(1, 1, 24, i -> {
                if (!Kit.alive(c)) { moon.remove(); return; }
                if (i == 0) moon.pose(0, 0, size, 14);
                moon.move(c.getLocation().add(0, i <= 14 ? 3 + 3.5 * i / 14 : i <= 19 ? 6.5 : 6.5 - 1.3 * (i - 19), 0));
                if (i == 20) moon.pose(0, 0, 0.1, 4);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Attire les ennemis proches et les ralentit de %.0f%% (2 s). Si un champion est attiré, un faisceau inflige 1 s plus tard %.0f dégâts magiques, +%.0f par champion supplémentaire.",
                    Kit.at(getLevel(), 40, 50, 60), dmg(s), extra(s));
        }
    }
}
