package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import fr.lolmc.champion.kit.Stealth;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Ekko, valeurs du wiki LoL. */
public final class Ekko extends BaseChampion {

    // Passif RéZonance : 3e coup ; une cible déjà touchée est protégée 4 s
    private final Stacks resonance = new Stacks(3, 4000);
    private final Stacks recent = new Stacks(1, 4000);
    // Ultime : positions et dégâts subis des 4 dernières secondes
    private final Deque<Location> trail = new ArrayDeque<>();
    private record Hurt(long at, double amount) {}
    private final Deque<Hurt> hurts = new ArrayDeque<>();
    private Fx.Model ghost; // image rémanente : là où l'ultime ramène
    private boolean reach = false; // portée bonus du Rush déphasé

    public Ekko() {
        super("ekko", "Ekko", ChampionRole.JUNGLE,
                new ChampionStats(655, 58, 0, 32, 32, 0.688, 0, 340, 1.25, 8));
        getStats().setGrowthStats(99, 3, 4.2, 2.05, 0.033, 0.9);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 280, 60, 7, 0.8);
    }

    @Override public void onTick(Player self) {
        trail.add(self.getLocation().clone());
        while (trail.size() > 17) trail.poll(); // 16 intervalles de 0,25 s
        if (Kit.rank(self, 4) <= 0 || getAbility(4).isOnCooldown(self) || !Kit.alive(self) || Stealth.is(self)) { dropGhost(); return; }
        Location past = trail.peek();
        // Recréée toutes les 2 s : elle ne survit pas à un changement de champion
        if (ghost == null || !ghost.alive()) ghost = Fx.model(past, past.getYaw(), 1, 41, silhouette());
        else { ghost.move(past); ghost.pose(past.getYaw(), 0, 1, 4); }
    }
    private void dropGhost() { if (ghost != null) { ghost.remove(); ghost = null; } }
    private static List<Fx.Part> silhouette() {
        Material g = Material.CYAN_STAINED_GLASS;
        return List.of(new Fx.Part(g, 0, 1.6, 0, 0.45, 0.45, 0.45), new Fx.Part(g, 0, 1.05, 0, 0.5, 0.65, 0.25),
                new Fx.Part(g, 0.13, 0.36, 0, 0.2, 0.72, 0.22), new Fx.Part(g, -0.13, 0.36, 0, 0.2, 0.72, 0.22));
    }
    /** Appareil de Zaun : cœur lumineux cerclé de laiton. */
    private static List<Fx.Part> device() {
        Material b = Material.GOLD_BLOCK;
        return List.of(new Fx.Part(Material.SEA_LANTERN, 0, 0, 0, 0.35, 0.35, 0.35), new Fx.Part(Material.CYAN_STAINED_GLASS, 0, 0, 0, 0.55, 0.55, 0.55, 0.6),
                new Fx.Part(b, 0.42, 0, 0, 0.12, 0.16, 0.8), new Fx.Part(b, -0.42, 0, 0, 0.12, 0.16, 0.8),
                new Fx.Part(b, 0, 0, 0.42, 0.8, 0.16, 0.12), new Fx.Part(b, 0, 0, -0.42, 0.8, 0.16, 0.12));
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        hurts.add(new Hurt(System.currentTimeMillis(), taken));
        while (hurts.size() > 200) hurts.poll();
    }
    @Override public void onDeath(Player self, Player killer) { trail.clear(); hurts.clear(); dropGhost(); }

    private void resonate(Player c, LivingEntity t) {
        if (!Kit.alive(t) || recent.get(t) > 0 || resonance.add(t) < 3) return;
        resonance.consume(t);
        recent.add(t);
        double dmg = Kit.byLevel(c, 30, 140) + 0.80 * getStats().getFinalAP();
        Kit.magic(c, t, Kit.isMonster(t) ? dmg * 2.70 : dmg);
        Fx.cut(t, Material.CYAN_STAINED_GLASS, 3);
        Fx.wave(t.getLocation(), 1.2, Material.CYAN_STAINED_GLASS, 8);
        if (Kit.isChampion(t)) Fx.rise(c, Material.LIGHT_BLUE_STAINED_GLASS, 8);
        if (Kit.isChampion(t)) Kit.speed(c, Kit.byStep(c, new int[]{6, 11, 16}, 0.50, 0.60, 0.70, 0.80),
                (int) Kit.byStep(c, new int[]{6, 11}, 40, 50, 60));
    }

    class AA extends BasicAttackAbility {
        AA() { super("ekko", Material.CLOCK, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            // Passif de Convergence parallèle : exécution sous 30 % des PV
            if (Kit.rank(c, 2) > 0 && Kit.hpRatio(t) < 0.30) {
                double d = Math.max(15, (0.03 + 0.0003 * s.getFinalAP()) * Kit.missingHp(t));
                Kit.magic(c, t, Kit.isChampion(t) ? d : Math.min(150, d));
            }
            resonate(c, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_ekko", "Rétrobang", Material.RECOVERY_COMPASS, AbilitySlot.Q,
                    new double[]{9, 8.5, 8, 7.5, 7}, 11, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 50, 60, 70, 80};
            previewLine(9, 1.2);
        }
        private double out(ChampionStats s) { return Kit.at(getLevel(), 80, 95, 110, 125, 140) + 0.30 * s.getFinalAP(); }
        private double back(ChampionStats s) { return Kit.at(getLevel(), 40, 65, 90, 115, 140) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double out = out(s), back = back(s), slow = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            Vector dir = Kit.facing(c);
            Location pos = c.getLocation().add(0, 1, 0);
            BlockDisplay d = Kit.display(pos.clone().add(0, -1, 0), Material.CYAN_STAINED_GLASS, 0.5f, 0.06f); // repère au sol
            d.setTeleportDuration(1);
            Fx.Model grenade = Fx.model(pos, c.getLocation().getYaw(), 1, 165, device());
            List<Display> field = new ArrayList<>();
            Set<UUID> first = new HashSet<>(), second = new HashSet<>();
            BukkitTask[] task = new BukkitTask[1];
            double[] done = {0}; int[] phase = {0}; // 0 aller, 1 champ étendu, 2 retour
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.8f);
            Runnable end = () -> { d.remove(); grenade.remove(); Fx.clear(field); task[0].cancel(); };
            task[0] = Kit.repeat(0, 1, 160, i -> {
                boolean lost = !Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld());
                if (lost || i >= 159) { end.run(); return; }
                Vector to = c.getLocation().add(0, 1, 0).toVector().subtract(pos.toVector());
                double step = phase[0] == 0 ? 16.5 / 20 : phase[0] == 1 ? 1.9 / 35 : 23.0 / 20;
                if (phase[0] == 2 && to.length() <= step + 0.5) { end.run(); return; }
                Location prev = pos.clone();
                pos.add((phase[0] == 2 ? to.normalize() : dir.clone()).multiply(step));
                if (fr.lolmc.champion.impl.mid.Yasuo.blocksProjectile(c, prev, pos)) { end.run(); return; }
                done[0] += step;
                d.teleport(pos.clone().add(0, -1, 0));
                grenade.move(pos);
                if (i % 3 == 0) grenade.pose(i * 25 % 360, 0, phase[0] == 1 ? 2.2 : 1.1, 3);
                double r = phase[0] == 1 ? 2.1 : phase[0] == 2 ? 1.0 : 0.6;
                if (phase[0] == 1 && field.isEmpty()) { // champ de 2,1 blocs qui dérive pendant 1,75 s
                    field.addAll(Fx.ringOn(d, 2.1, Material.CYAN_STAINED_GLASS, 36));
                    Fx.disc(pos.clone().add(dir.clone().multiply(0.95)).add(0, -1, 0), 2.1, Material.LIGHT_BLUE_STAINED_GLASS, 34);
                }
                for (var e : Kit.enemies(c, pos.clone().add(0, -1, 0), r + 0.5)) {
                    if (phase[0] == 1) Kit.slow(e, slow, 5);
                    if ((phase[0] == 2 ? second : first).add(e.getUniqueId())) {
                        Kit.magic(c, e, phase[0] == 2 ? back : out);
                        resonate(c, e);
                    }
                    if (phase[0] == 0 && Kit.isChampion(e)) { phase[0] = 1; done[0] = 0; }
                }
                if (phase[0] == 0 && done[0] >= 7) { phase[0] = 1; done[0] = 0; }
                else if (phase[0] == 1 && done[0] >= 1.9) { phase[0] = 2; Fx.clear(field); Fx.trail(d, Material.CYAN_STAINED_GLASS, 60); }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Grenade : %.0f dégâts magiques, puis champ qui ralentit de %.0f%%, puis retour vers Ekko : %.0f dégâts magiques.",
                    out(s), Kit.at(getLevel(), 40, 45, 50, 55, 60), back(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_ekko", "Convergence parallèle", Material.ENDER_EYE, AbilitySlot.W,
                    new double[]{22, 20, 18, 16, 14}, 16, 3.75, DamageType.MAGICAL);
            resourceCosts = new double[]{30, 35, 40, 45, 50};
            previewCircle(16, 3.75);
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 100, 120, 140, 160, 180) + 1.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 16);
            Kit.msg(c, "⏳ Sphère dans 3 s : sois dedans !", NamedTextColor.AQUA);
            Location thrown = c.getLocation().add(0, 1.2, 0);
            Fx.sphere(thrown, 0.9, Material.LIGHT_BLUE_STAINED_GLASS, 40); // l'image d'Ekko prépare l'appareil
            Kit.later(40, () -> { // annonce tardive : l'appareil vole 1,25 s jusqu'à la zone
                Kit.ring(at, 3.75, Material.LIGHT_BLUE_STAINED_GLASS, 25);
                Fx.disc(at, 3.75, Material.LIGHT_BLUE_STAINED_GLASS, 25);
                Fx.Model dev = Fx.model(thrown, 0, 1.3, 26, device());
                Vector way = at.toVector().subtract(thrown.toVector());
                Kit.repeat(0, 1, 25, i -> {
                    double k = (i + 1) / 25.0;
                    dev.move(thrown.clone().add(way.clone().multiply(k)).add(0, Math.sin(Math.PI * k) * 4, 0));
                    if (i % 5 == 0) dev.pose(i * 18 % 360, 0, 1.3, 5);
                });
            });
            double shield = shield(s);
            BukkitTask[] task = new BukkitTask[1];
            BlockDisplay[] heart = new BlockDisplay[1]; // la sphère disparaît avec lui
            Fx.Model[] dome = new Fx.Model[1];
            Kit.later(97, () -> { if (heart[0] != null) { heart[0].remove(); dome[0].remove(); } });
            task[0] = Kit.repeat(65, 2, 15, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { task[0].cancel(); return; }
                if (i == 0) {
                    Material g = Material.CYAN_STAINED_GLASS;
                    heart[0] = Kit.display(at, Material.SEA_LANTERN, 0.6f, 0.3f);
                    Fx.ringOn(heart[0], 3.75, g, 30);
                    dome[0] = Fx.model(at, 0, 0.2, 31, List.of(new Fx.Part(g, 0, 1, 0, 5, 5, 5), new Fx.Part(g, 0, 1, 0, 5, 5, 5, 0.785), new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 1, 0, 4, 5.6, 4, 0.4)));
                }
                if (i == 1) dome[0].pose(90, 0, 1, 4);
                var in = Kit.enemies(c, at, 3.75);
                for (var e : in) Kit.slow(e, 0.40, 4); // seulement tant qu'il est dedans
                if (!c.getWorld().equals(at.getWorld()) || Kit.flatDistance(c.getLocation(), at) > 3.75
                        || Math.abs(c.getLocation().getY() - at.getY()) > 4) return;
                task[0].cancel();
                Kit.shield(c, c, shield, 40);
                for (var e : in) Kit.stun(e, 45);
                heart[0].remove(); dome[0].remove();
                Fx.explode(at, 3.75, Material.CYAN_STAINED_GLASS, Material.LIGHT_BLUE_STAINED_GLASS);
                Fx.shield(c, Material.CYAN_STAINED_GLASS, 40);
                Kit.sound(c, Sound.BLOCK_END_PORTAL_FRAME_FILL, 1f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Une sphère apparaît après 3 s et ralentit de 40%%. Si Ekko y entre : ennemis étourdis 2,25 s et bouclier de %.0f (2 s). Passif : ses attaques achèvent les cibles sous 30%% des PV.", shield(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ekko", "Rush déphasé", Material.ENDER_PEARL, AbilitySlot.E,
                    new double[]{9, 8.5, 8, 7.5, 7}, 3.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.40 * s.getFinalAP(); }
        private void setReach(boolean on) {
            if (reach == on) return;
            reach = on;
            autoAttackRange += on ? 3 : -3;
            if (!on) Fx.clear(armed);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            boolean crossed = false;
            if (Kit.wallAhead(c.getLocation(), dir, 3.25)) // un mur fin se traverse, jusqu'à 5,5 blocs
                for (double x = 5.5; x >= 3.25 && !crossed; x -= 0.5) {
                    Location to = c.getLocation().add(dir.clone().multiply(x));
                    crossed = Kit.free(to) && Kit.blinkTo(c, to);
                }
            Fx.trail(c, Material.CYAN_STAINED_GLASS, 7);
            if (!crossed) Kit.dashForward(c, 3.25, 11, null);
            setReach(true);
            Fx.clear(armed);
            armed.addAll(Fx.itemOn(c, Material.CLOCK, 2.7, 0.7, 60)); // attaque prête
            EmpoweredAttack.Effect hit = (a, e, normal) -> {
                setReach(false);
                Location from = a.getLocation();
                if (Kit.flatDistance(from, e.getLocation()) > 1.5)
                    Kit.blinkTo(a, e.getLocation().add(Kit.toward(e.getLocation(), from).multiply(1.25)));
                Vector jump = e.getLocation().toVector().subtract(from.toVector());
                if (jump.length() > 1.5) Fx.beam(from.clone().add(0, 1, 0), jump, jump.length(), 0.5, Material.CYAN_STAINED_GLASS, null, 8);
                Fx.cut(e, Material.LIGHT_BLUE_STAINED_GLASS, 2);
                Kit.magic(a, e, dmg);
                Kit.sound(a, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.6f);
                return false;
            };
            EmpoweredAttack.arm(c, 3000, hit);
            long mine = armedAt = System.currentTimeMillis();
            Kit.later(60, () -> { if (armedAt == mine) setReach(false); });
        }
        private long armedAt = 0;
        private final List<Display> armed = new ArrayList<>();
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée ; la prochaine attaque (3 s) a 3 blocs de portée en plus, téléporte Ekko sur sa cible et inflige %.0f dégâts magiques bonus.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_ekko", "Chronofracture", Material.TOTEM_OF_UNDYING, AbilitySlot.R,
                    new double[]{110, 80, 50}, 0, 3.75, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 350, 500) + 1.75 * s.getFinalAP(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 100, 150, 200) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location past = trail.peek() != null && trail.peek().getWorld().equals(c.getWorld())
                    ? trail.peek().clone() : c.getLocation().clone();
            long since = System.currentTimeMillis() - 4000;
            hurts.removeIf(h -> h.at() < since);
            double lost = hurts.stream().mapToDouble(Hurt::amount).sum();
            double heal = heal(s) * (1 + 3 * Math.min(1, lost / Kit.maxHp(c))), dmg = dmg(s);
            Kit.untargetable(c, 20);
            Kit.slow(c, 0.99, 10);
            dropGhost();
            Kit.ring(past, 3.75, Material.CYAN_STAINED_GLASS, 20);
            Fx.disc(past, 3.75, Material.LIGHT_BLUE_STAINED_GLASS, 20);
            Fx.sphere(c.getLocation().add(0, 1, 0), 1.2, Material.YELLOW_STAINED_GLASS, 10); // stase
            // Horloge au sol dont les aiguilles remontent le temps
            List<Fx.Part> clock = new ArrayList<>(List.of(new Fx.Part(Material.GOLD_BLOCK, 0, 0.15, 0, 0.5, 0.15, 0.5),
                    new Fx.Part(Material.GOLD_BLOCK, 0, 0.18, 1.4, 0.2, 0.1, 2.8), new Fx.Part(Material.GOLD_BLOCK, 0.9, 0.18, 0, 1.8, 0.1, 0.25)));
            for (int h = 0; h < 12; h++)
                clock.add(new Fx.Part(Material.SEA_LANTERN, Math.sin(h * Math.PI / 6) * 3.3, 0.15, Math.cos(h * Math.PI / 6) * 3.3, 0.35, 0.12, 0.35));
            Fx.Model dial = Fx.model(past, 0, 1, 26, clock);
            Kit.repeat(1, 4, 6, i -> dial.pose(-75 * (i + 1), 0, 1, 4));
            Kit.later(10, () -> { // fin de la stase : soin, puis retour en 0,5 s à travers les murs
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Kit.heal(c, c, heal);
                Fx.rise(c, Material.LIME_STAINED_GLASS, 6);
                if (!c.getWorld().equals(past.getWorld())) return;
                Location from = c.getLocation().clone();
                Vector way = past.toVector().subtract(from.toVector());
                Fx.trail(c, Material.CYAN_STAINED_GLASS, 10);
                Kit.repeat(0, 1, 9, i -> {
                    if (!Kit.alive(c)) return;
                    Location l = from.clone().add(way.clone().multiply((i + 1) / 10.0));
                    l.setYaw(c.getLocation().getYaw()); l.setPitch(c.getLocation().getPitch());
                    c.setFallDistance(0);
                    if (Kit.free(l)) c.teleport(l);
                });
            });
            Kit.sound(c, Sound.BLOCK_BEACON_DEACTIVATE, 1f, 1.6f);
            Kit.later(20, () -> { // arrivée : explosion
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Kit.blinkTo(c, past);
                for (var e : Kit.enemies(c, past, 3.75)) { Kit.magic(c, e, dmg); resonate(c, e); }
                Fx.explode(past, 3.75, Material.CYAN_STAINED_GLASS, Material.LIGHT_BLUE_STAINED_GLASS);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Intouchable, Ekko revient où il était il y a 4 s, rend %.0f à %.0f PV selon les dégâts subis et explose : %.0f dégâts magiques.",
                    heal(s), 4 * heal(s), dmg(s));
        }
    }
}
