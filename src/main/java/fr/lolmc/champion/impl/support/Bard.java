package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.LolPlugin;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Bard, valeurs du wiki LoL. */
public final class Bard extends BaseChampion {

    // Passif Instinct du voyageur : carillons à ramasser, et Meeps qui renforcent les attaques
    private int chimes = 0, liveChimes = 0;
    private long nextChimes = System.currentTimeMillis() + 15000;
    private int rush = 0;
    private long rushUntil = 0;
    private double appliedMs = 1;
    private int meeps = 1;
    private long nextMeep = 0;
    private final Deque<Shrine> shrines = new ArrayDeque<>();

    private static final Material GLOW = Material.YELLOW_STAINED_GLASS;
    /** Trait d'énergie cosmique : une perle dorée et sa traîne. */
    private static final List<Fx.Part> COSMIC = List.of(
            new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0, 0.4, 0.4, 0.4), new Fx.Part(GLOW, 0, 0, 0, 0.75, 0.75, 0.6),
            new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 0, -0.6, 0.5, 0.5, 0.7), new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0, -1.2, 0.3, 0.3, 0.7),
            new Fx.Part(Material.GOLD_BLOCK, 0.42, 0, -0.35, 0.1, 0.1, 0.8), new Fx.Part(Material.GOLD_BLOCK, -0.42, 0, -0.35, 0.1, 0.1, 0.8));
    /** Autel : socle, vasque et cœur de lumière. */
    private static final List<Fx.Part> SHRINE = List.of(
            new Fx.Part(Material.SMOOTH_SANDSTONE, 0, 0.08, 0, 0.9, 0.16, 0.9), new Fx.Part(Material.GOLD_BLOCK, 0, 0.28, 0, 0.35, 0.3, 0.35),
            new Fx.Part(Material.SMOOTH_SANDSTONE, 0, 0.48, 0, 0.7, 0.12, 0.7), new Fx.Part(Material.SEA_LANTERN, 0, 0.75, 0, 0.32, 0.32, 0.32),
            new Fx.Part(Material.LIME_STAINED_GLASS, 0, 0.75, 0, 0.55, 0.55, 0.55));
    /** Arche dressée dans l'axe du passage. */
    private static List<Fx.Part> gate(Material veil) {
        return List.of(new Fx.Part(Material.GOLD_BLOCK, 0.85, 1.1, 0, 0.2, 2.2, 0.25), new Fx.Part(Material.GOLD_BLOCK, -0.85, 1.1, 0, 0.2, 2.2, 0.25),
                new Fx.Part(Material.GOLD_BLOCK, 0, 2.3, 0, 1.9, 0.2, 0.25), new Fx.Part(Material.SEA_LANTERN, 0, 2.6, 0, 0.35, 0.35, 0.25),
                new Fx.Part(veil, 0, 1.1, 0, 1.5, 2.2, 0.06), new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 1.1, 0.06, 0.8, 1.5, 0.05));
    }

    public Bard() {
        super("bard", "Bard", ChampionRole.SUPPORT,
                new ChampionStats(630, 52, 0, 32, 30, 0.658, 0, 335, 5.0, 5.5));
        getStats().setGrowthStats(103, 3, 4.7, 1.3, 0.02, 0.55);
        setLolAttackRange(500);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 350, 50, 6, 0.45);
    }

    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Fait avancer un modèle en ligne droite, à la vitesse du projectile qu'il représente. */
    private static void fly(Fx.Model m, Location from, Vector dir, double speed, double range) {
        Vector step = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, (int) Math.ceil(range / speed * 20), i -> { if (m.alive()) m.move(from.clone().add(step.clone().multiply(i + 1))); });
    }
    /** Lance un modèle en cloche : il arrive en {@code to} après exactement {@code ticks}, en tournant sur lui-même. */
    private static void lob(Fx.Model m, Location from, Location to, double height, double scale, int ticks) {
        Vector v = to.toVector().subtract(from.toVector());
        double yaw = Math.toDegrees(Math.atan2(-v.getX(), v.getZ()));
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            double x = (i + 1) / (double) ticks;
            m.move(from.clone().add(v.clone().multiply(x)).add(0, 4 * height * x * (1 - x), 0));
            if (i % 2 == 0) m.pose(yaw, i >= ticks - 2 ? 0 : 30 * i, scale, 2);
        });
    }
    /** Valeur selon le nombre de carillons : values[0], puis values[i] dès steps[i-1]. */
    private double byChimes(int[] steps, double... values) {
        int i = 0;
        while (i < steps.length && chimes >= steps[i]) i++;
        return values[i];
    }
    private int maxMeeps() { return (int) byChimes(new int[]{10, 30, 50, 65, 80, 90, 95, 100}, 1, 2, 3, 4, 5, 6, 7, 8, 9); }
    private long meepDelay() { return (long) (1000 * byChimes(new int[]{20, 40, 55, 70}, 8, 7, 6, 5, 4)); }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (now >= nextChimes) {
            nextChimes = now + 50000;
            for (int i = 0; i < 2; i++) spawnChime(self);
        }
        if (rushUntil < now) rush = 0;
        double want = rush > 0 && !getHPSystem().isInCombat() ? 1 + Math.min(1.50, 0.24 + 0.14 * (rush - 1)) : 1;
        if (want != appliedMs) { getStats().multiplyMS(want / appliedMs); appliedMs = want; }
        if (meeps >= maxMeeps()) nextMeep = 0;
        else if (nextMeep == 0) nextMeep = now + meepDelay();
        else if (now >= nextMeep) { meeps++; nextMeep = 0; }
    }

    /** Carillon posé au hasard entre 12 et 35 blocs, visible de Bard seul, pendant 10 min au plus. */
    private void spawnChime(Player c) {
        if (liveChimes >= 10) return;
        var rnd = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 15; attempt++) {
            double a = rnd.nextDouble(2 * Math.PI), r = rnd.nextDouble(12, 35);
            Location at = c.getLocation().add(Math.cos(a) * r, 0, Math.sin(a) * r);
            if (!at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) continue;
            at = floor(at, 3);
            if (at == null) continue;
            placeChime(c, at);
            return;
        }
    }
    private void placeChime(Player c, Location at) {
        BlockDisplay d = Kit.display(at, Material.GOLD_BLOCK, 0.5f, 0.5f);
        d.setVisibleByDefault(false);
        d.setGlowing(true);
        c.showEntity(LolPlugin.getInstance(), d);
        liveChimes++;
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Kit.repeat(5, 5, 2400, i -> {
            boolean gone = !c.isOnline() || Kit.champ(c) != this || i == 2399;
            boolean taken = !gone && Kit.alive(c) && c.getWorld().equals(at.getWorld()) && c.getLocation().distance(at) <= 1.6;
            if (!gone && !taken) return;
            task[0].cancel();
            d.remove();
            liveChimes--;
            if (taken) collect(c);
        });
    }
    private void collect(Player c) {
        chimes++;
        rush = Math.min(10, rush + 1);
        rushUntil = System.currentTimeMillis() + 20000;
        Kit.resource(c, 0.12 * getResourceSystem().getMax());
        double minutes = InstanceHelper.gameManager(c).getElapsedSeconds() / 60.0;
        InstanceHelper.rewardManager(c).grantProximityXP(c, 20 + Math.max(0, minutes - 5));
        Kit.msg(c, "🔔 Carillon " + chimes, NamedTextColor.GOLD);
        Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
    }
    /** Sol libre à moins de {@code dy} blocs de hauteur, ou null. */
    private static Location floor(Location l, int dy) {
        for (int i = 0; i <= 2 * dy; i++) {
            Location p = l.clone().add(0, i % 2 == 0 ? i / 2 : -(i + 1) / 2, 0);
            if (Kit.free(p) && p.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) { p.setY(p.getBlockY()); return p; }
        }
        return null;
    }

    class AA extends BasicAttackAbility {
        AA() { super("bard", Material.GOLD_NUGGET, 6.3, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (meeps <= 0) return;
            meeps--;
            double bonus = 30 + 6 * (chimes / 5) + 0.40 * s.getFinalAP();
            double slow = byChimes(new int[]{5, 25, 40, 60, 75, 85}, 0, 0.25, 0.35, 0.45, 0.55, 0.65, 0.75);
            Set<LivingEntity> hits = new LinkedHashSet<>();
            hits.add(t);
            if (chimes >= 15) hits.addAll(Kit.enemies(c, t.getLocation(), chimes >= 35 ? 2.5 : 1.5));
            for (var e : hits) {
                Kit.magic(c, e, bonus);
                if (slow > 0) Kit.slow(e, slow, 20);
            }
            // Le Meep s'écrase sur la cible, en éventail à partir de 15 carillons
            Kit.impact(t, GLOW);
            if (chimes >= 15) Fx.wave(t.getLocation(), chimes >= 35 ? 2.5 : 1.5, GLOW, 7);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Attaque de base : %.0f dégâts. Un Meep disponible ajoute %.0f dégâts magiques (carillons : %d).",
                    s.getFinalAD(), 30 + 6 * (chimes / 5) + 0.40 * s.getFinalAP(), chimes);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_bard", "Lien cosmique", Material.CHAIN_COMMAND_BLOCK, AbilitySlot.Q,
                    new double[]{11, 10, 9, 8, 7}, 8.5, 0, DamageType.MAGICAL);
            resourceCost = 60;
            previewLine(8.5, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 125, 170, 215, 260) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int stun = (int) Kit.at(getLevel(), 20, 24, 28, 32, 36);
            Vector dir = Kit.facing(c);
            Kit.sound(c, Sound.BLOCK_BELL_USE, 1f, 1.4f);
            Location eye = c.getEyeLocation();
            Vector aim = eye.getDirection();
            Fx.Model bolt = Fx.model(eye, eye.getYaw(), 1, 16, COSMIC);
            bolt.pose(eye.getYaw(), eye.getPitch(), 1, 1);
            fly(bolt, eye, aim, 15, 8.5);
            Kit.shotFrom(c, eye, aim, 8.5, 0.6, 15, false, null, null, first -> {
                Fx.cut(first, GLOW, 2);
                Kit.magic(c, first, dmg);
                Kit.slow(first, 0.60, stun);
                // Le lien continue 3 blocs : un second ennemi ou un mur étourdit
                Location from = first.getLocation().add(0, 1.2, 0);
                Fx.Model rest = Fx.model(from, yaw(dir), 0.8, 8, COSMIC);
                fly(rest, from, dir, 15, 3);
                Kit.shotFrom(c, from, dir, 3, 0.6, 15, false, null, e -> !e.equals(first), second -> {
                    Kit.magic(c, second, dmg);
                    Kit.stun(second, stun);
                    if (Kit.alive(first)) { Kit.stun(first, stun); Fx.link(first, second, Material.GOLD_BLOCK, 0.12, stun); }
                }, (hits, at) -> {
                    rest.remove();
                    if (hits.isEmpty() && Kit.flatDistance(from, at) < 2.9 && Kit.alive(first)
                            && at.clone().add(dir.clone().multiply(0.6)).getBlock().getType().isSolid()) {
                        Kit.stun(first, stun);
                        Vector tie = at.toVector().subtract(from.toVector()); // épinglé au mur
                        if (tie.length() > 0.3) Fx.beam(from, tie, tie.length(), 0.24, Material.GOLD_BLOCK, null, stun);
                        Fx.scatter(at, 1, GLOW, 8);
                    }
                });
            }, (_, _) -> bolt.remove());
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts magiques et ralentissement de 60%%. Si le trait touche un second ennemi ou un mur derrière, les cibles sont étourdies %.1f s.",
                    dmg(s), Kit.at(getLevel(), 1, 1.2, 1.4, 1.6, 1.8));
        }
    }

    /** Autel de soin : grandit pendant 5 s, consommé par le premier allié, détruit par un champion ennemi. */
    private final class Shrine {
        final Location at;
        final long since = System.currentTimeMillis();
        final Fx.Model display;
        BukkitTask task;
        Shrine(Location at) {
            this.at = at;
            display = Fx.model(at, 0, 0.45, 12010, SHRINE);
            Kit.later(2, () -> display.pose(0, 0, 1.15, 98)); // grandit pendant les 5 s où il se renforce
        }
        void remove() { if (task != null) task.cancel(); display.remove(); shrines.remove(this); }
    }

    class W extends BaseAbility {
        W() {
            super("w_bard", "Don du gardien", Material.GLISTERING_MELON_SLICE, AbilitySlot.W,
                    new double[]{18, 18, 18, 18, 18}, 8, 1, DamageType.MAGICAL);
            resourceCost = 70; maxCharges = 2; chargeLockout = 0.5;
            previewCircle(8, 1);
        }
        private double min(ChampionStats s) { return Kit.at(getLevel(), 25, 50, 75, 100, 125) + 0.40 * s.getFinalAP(); }
        private double max(ChampionStats s) { return Kit.at(getLevel(), 50, 87.5, 125, 162.5, 200) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double min = min(s), max = max(s);
            double ms = Kit.at(getLevel(), 0.20, 0.225, 0.25, 0.275, 0.30) + 0.06 * s.getFinalAP() / 100;
            while (shrines.size() >= 3) shrines.peekFirst().remove();
            Shrine sh = new Shrine(Kit.ground(c, 8));
            shrines.addLast(sh);
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.6f, 1.6f);
            sh.task = Kit.repeat(5, 5, 12000, i -> {
                if (!c.isOnline() || Kit.champ(c) != Bard.this || i == 11999) { sh.remove(); return; }
                boolean ready = System.currentTimeMillis() - sh.since >= 5000;
                if (i % 4 == 0) Kit.ring(sh.at, 1, ready ? Material.LIME_STAINED_GLASS : GLOW, 21); // vert : à pleine puissance
                if (!Kit.enemyChampions(c, sh.at, 1).isEmpty()) { sh.remove(); Kit.burst(sh.at, Material.GRAY_STAINED_GLASS, 0.8); return; }
                var l = Kit.allies(c, sh.at, 1, true);
                if (l.isEmpty()) return;
                Player p = l.getFirst();
                sh.remove();
                double power = Math.min(1, (System.currentTimeMillis() - sh.since) / 5000.0);
                Kit.heal(c, p, min + (max - min) * power);
                Kit.speedDecaying(p, ms, 30);
                Fx.wave(sh.at, 1.2, Material.LIME_STAINED_GLASS, 8);
                Fx.rise(p, Material.LIME_STAINED_GLASS, 10);
                Kit.sound(p, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pose un autel (3 au plus) qui se renforce en 5 s : le premier allié dessus récupère %.0f à %.0f PV et accélère. Un champion ennemi le détruit.", min(s), max(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_bard", "Route magique", Material.END_PORTAL_FRAME, AbilitySlot.E,
                    new double[]{22, 20.5, 19, 17.5, 16}, 9, 0, DamageType.MAGICAL);
            resourceCost = 30;
            previewLine(9, 1);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Vector dir = Kit.facing(c);
            Location entry = null, exit = null;
            double start = 0;
            for (double x = 0.5; x <= 9 && entry == null; x += 0.5)
                if (Kit.wallAhead(c.getLocation().add(dir.clone().multiply(x - 0.5)), dir, 0.5)) {
                    start = x;
                    entry = c.getLocation().add(dir.clone().multiply(Math.max(0, x - 1)));
                }
            for (double x = start + 1; entry != null && exit == null && x <= start + 26; x += 0.5)
                exit = floor(c.getLocation().add(dir.clone().multiply(x)), 2);
            if (exit == null) { cancelCast(); Kit.msg(c, "Vise un mur à traverser", NamedTextColor.GRAY); return; }
            open(c, entry, exit);
        }
        private void open(Player c, Location entry, Location exit) {
            double dist = entry.distance(exit);
            Set<UUID> inside = new HashSet<>();
            double yaw = yaw(Kit.toward(entry, exit));
            Fx.model(entry, yaw, 1, 200, gate(GLOW));
            Fx.model(exit, yaw, 1, 200, gate(Material.ORANGE_STAINED_GLASS));
            Kit.sound(c, Sound.BLOCK_END_PORTAL_SPAWN, 0.4f, 1.8f);
            Kit.msg(c, "Portail ouvert : accroupis-toi dedans pour voyager", NamedTextColor.GOLD);
            Kit.repeat(0, 4, 50, i -> {
                if (i % 5 == 0) {
                    Kit.ring(entry, 1.4, GLOW, 21);
                    Kit.ring(exit, 1, Material.ORANGE_STAINED_GLASS, 21);
                }
                for (Player p : entry.getWorld().getPlayers()) {
                    if (!p.isSneaking() || !Kit.hasChampion(p) || !Kit.alive(p) || p.getLocation().distance(entry) > 1.4
                            || Kit.immobilized(p) || !inside.add(p.getUniqueId())) continue;
                    // 9 blocs/s, 33 % plus vite pour les alliés
                    int ticks = (int) Math.max(4, Math.ceil(dist / (Kit.isEnemy(c, p) ? 9 : 11.97) * 20));
                    Kit.untargetable(p, ticks);
                    if (!fr.lolmc.champion.kit.Stealth.is(p)) { // une lueur montre où en est le voyageur
                        Fx.Model glow = Fx.model(entry, yaw, 1, ticks + 1, COSMIC);
                        lob(glow, entry.clone().add(0, 1, 0), exit.clone().add(0, 1, 0), 1, 1, ticks);
                    }
                    Kit.repeat(0, 1, ticks, _ -> hold(p, entry));
                    Kit.later(ticks + 1, () -> {
                        inside.remove(p.getUniqueId());
                        if (!Kit.alive(p) || !p.getWorld().equals(exit.getWorld())) return;
                        Kit.blinkTo(p, exit);
                        Kit.sound(p, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.4f);
                    });
                }
            });
        }
        private void hold(Player p, Location at) {
            if (!Kit.alive(p) || !p.getWorld().equals(at.getWorld())) return;
            Location l = at.clone();
            l.setYaw(p.getLocation().getYaw()); l.setPitch(p.getLocation().getPitch());
            p.teleport(l);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Ouvre pendant 10 s un passage à sens unique à travers le mur visé (26 blocs au plus). S'accroupir à l'entrée pour voyager ; les alliés vont 33 % plus vite.";
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_bard", "Destin tempéré", Material.CLOCK, AbilitySlot.R,
                    new double[]{110, 95, 80}, 34, 3.5, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(34, 3.5);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 34);
            // Incantation 0,5 s, sur place, puis vol de 0,65 à 1,8 s selon la distance
            int flight = (int) (13 + 23 * Math.min(1, Kit.flatDistance(c.getLocation(), at) / 34));
            Kit.sound(c, Sound.BLOCK_BELL_RESONATE, 1.5f, 1f);
            Kit.slow(c, 0.95, 10);
            Fx.orbit(c, Material.CLOCK, 4, 1.1, 10);
            Kit.later(10, () -> { if (Kit.alive(c) && c.getWorld().equals(at.getWorld())) launch(c, at, flight); });
        }
        private void launch(Player c, Location at, int flight) {
            Location eye = c.getEyeLocation();
            Fx.Model orb = Fx.model(eye, 0, 2, flight + 2, COSMIC);
            lob(orb, eye, at, 3 + 0.12 * Kit.flatDistance(eye, at), 2, flight);
            Kit.blast(c, at, 3.5, flight, GLOW, l -> {
                orb.remove();
                Fx.sphere(at.clone().add(0, 0.5, 0), 2.4, GLOW, 12);
                int[] shown = {0};
                Set<LivingEntity> all = new LinkedHashSet<>(l);
                all.addAll(Kit.allies(c, at, 3.5, true));
                Kit.reveal(c, at, 3.5, 50);
                for (var e : all) { // stase : ni action ni dégât, amis comme ennemis
                    Kit.stun(e, 50);
                    Kit.untargetable(e, 50);
                    if (e instanceof Player p && fr.lolmc.champion.kit.Stealth.is(p) || shown[0]++ >= 8) continue;
                    // Figé dans un cercueil d'or translucide, le temps exact de la stase
                    Fx.model(e.getLocation(), e.getLocation().getYaw(), 1, 50, List.of(
                            new Fx.Part(GLOW, 0, 1.05, 0, 1.15, 2.1, 1.15), new Fx.Part(Material.GOLD_BLOCK, 0, 0.05, 0, 1.3, 0.1, 1.3),
                            new Fx.Part(Material.GOLD_BLOCK, 0, 2.15, 0, 1.3, 0.1, 1.3), new Fx.Part(Material.SEA_LANTERN, 0, 2.4, 0, 0.3, 0.3, 0.3)));
                }
                at.getWorld().playSound(at, Sound.BLOCK_BELL_USE, 1.5f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Met en stase pendant 2,5 s tous les champions, sbires et monstres de la zone, alliés compris : ils ne peuvent ni agir ni être blessés.";
        }
    }
}
