package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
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
        if (Kit.rank(self, 4) > 0 && !getAbility(4).isOnCooldown(self) && self.getTicksLived() % 20 < 5)
            Kit.ring(trail.peek(), 0.6, Material.CYAN_STAINED_GLASS, 20);
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        hurts.add(new Hurt(System.currentTimeMillis(), taken));
        while (hurts.size() > 200) hurts.poll();
    }
    @Override public void onDeath(Player self, Player killer) { trail.clear(); hurts.clear(); }

    private void resonate(Player c, LivingEntity t) {
        if (!Kit.alive(t) || recent.get(t) > 0 || resonance.add(t) < 3) return;
        resonance.consume(t);
        recent.add(t);
        double dmg = Kit.byLevel(c, 30, 140) + 0.80 * getStats().getFinalAP();
        Kit.magic(c, t, Kit.isMonster(t) ? dmg * 2.70 : dmg);
        Kit.impact(t, Material.CYAN_STAINED_GLASS);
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
            BlockDisplay d = Kit.display(pos, Material.CYAN_STAINED_GLASS, 0.5f, 0.5f);
            Set<UUID> first = new HashSet<>(), second = new HashSet<>();
            BukkitTask[] task = new BukkitTask[1];
            double[] done = {0}; int[] phase = {0}; // 0 aller, 1 champ étendu, 2 retour
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.8f);
            task[0] = Kit.repeat(0, 1, 160, i -> {
                boolean lost = !Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld());
                if (lost || i >= 159) { d.remove(); task[0].cancel(); return; }
                Vector to = c.getLocation().add(0, 1, 0).toVector().subtract(pos.toVector());
                double step = phase[0] == 0 ? 16.5 / 20 : phase[0] == 1 ? 1.9 / 35 : 23.0 / 20;
                if (phase[0] == 2 && to.length() <= step + 0.5) { d.remove(); task[0].cancel(); return; }
                Location prev = pos.clone();
                pos.add((phase[0] == 2 ? to.normalize() : dir.clone()).multiply(step));
                if (fr.lolmc.champion.impl.mid.Yasuo.blocksProjectile(c, prev, pos)) { d.remove(); task[0].cancel(); return; }
                done[0] += step;
                d.teleport(pos);
                double r = phase[0] == 1 ? 2.1 : phase[0] == 2 ? 1.0 : 0.6;
                if (phase[0] == 1 && i % 5 == 0) Kit.ring(pos.clone().add(0, -1, 0), 2.1, Material.CYAN_STAINED_GLASS, 6);
                for (var e : Kit.enemies(c, pos.clone().add(0, -1, 0), r + 0.5)) {
                    if (phase[0] == 1) Kit.slow(e, slow, 5);
                    if ((phase[0] == 2 ? second : first).add(e.getUniqueId())) {
                        Kit.magic(c, e, phase[0] == 2 ? back : out);
                        resonate(c, e);
                    }
                    if (phase[0] == 0 && Kit.isChampion(e)) { phase[0] = 1; done[0] = 0; }
                }
                if (phase[0] == 0 && done[0] >= 7) { phase[0] = 1; done[0] = 0; }
                else if (phase[0] == 1 && done[0] >= 1.9) phase[0] = 2;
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
            Kit.later(40, () -> Kit.ring(at, 3.75, Material.LIGHT_BLUE_STAINED_GLASS, 25)); // annonce tardive
            double shield = shield(s);
            BukkitTask[] task = new BukkitTask[1];
            task[0] = Kit.repeat(65, 2, 15, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { task[0].cancel(); return; }
                if (i == 0) Kit.ring(at, 3.75, Material.CYAN_STAINED_GLASS, 30);
                var in = Kit.enemies(c, at, 3.75);
                for (var e : in) if (i % 5 == 0) Kit.slow(e, 0.40, 30);
                if (!c.getWorld().equals(at.getWorld()) || Kit.flatDistance(c.getLocation(), at) > 3.75
                        || Math.abs(c.getLocation().getY() - at.getY()) > 4) return;
                task[0].cancel();
                Kit.shield(c, c, shield, 40);
                for (var e : in) Kit.stun(e, 45);
                Kit.burst(at, Material.CYAN_STAINED_GLASS, 3.75);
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
            if (!crossed) Kit.dashForward(c, 3.25, 11, null);
            setReach(true);
            EmpoweredAttack.Effect hit = (a, e, normal) -> {
                setReach(false);
                Location from = a.getLocation();
                if (Kit.flatDistance(from, e.getLocation()) > 1.5)
                    Kit.blinkTo(a, e.getLocation().add(Kit.toward(e.getLocation(), from).multiply(1.25)));
                Kit.magic(a, e, dmg);
                Kit.sound(a, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.6f);
                return false;
            };
            EmpoweredAttack.arm(c, 3000, hit);
            long mine = armedAt = System.currentTimeMillis();
            Kit.later(60, () -> { if (armedAt == mine) setReach(false); });
        }
        private long armedAt = 0;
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
            Kit.ring(past, 3.75, Material.CYAN_STAINED_GLASS, 20);
            Kit.sound(c, Sound.BLOCK_BEACON_DEACTIVATE, 1f, 1.6f);
            Kit.later(20, () -> { // 0,5 s de stase puis 0,5 s de retour
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Kit.blinkTo(c, past);
                Kit.heal(c, c, heal);
                for (var e : Kit.enemies(c, past, 3.75)) { Kit.magic(c, e, dmg); resonate(c, e); }
                Kit.burst(past, Material.CYAN_STAINED_GLASS, 3.75);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Intouchable, Ekko revient où il était il y a 4 s, rend %.0f à %.0f PV selon les dégâts subis et explose : %.0f dégâts magiques.",
                    heal(s), 4 * heal(s), dmg(s));
        }
    }
}
