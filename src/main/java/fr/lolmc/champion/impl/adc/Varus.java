package fr.lolmc.champion.impl.adc;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.champion.kit.Stacks;
import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Varus, valeurs du wiki LoL. */
public final class Varus extends BaseChampion {

    // Passif Vengeance incarnée : bonus en cours
    private double passiveAS = 0, passiveAD = 0;
    private long passiveUntil = 0;
    private boolean fromChampion = false;
    // Carquois meurtri
    private final Stacks blight = new Stacks(3, 6000);
    private long quiverUntil = 0;
    private final List<Display> quiver = new ArrayList<>();             // flèche corrompue prête
    private final Map<UUID, List<Display>> marks = new HashMap<>();      // Fléau visible sur les cibles

    public Varus() {
        super("varus", "Varus", ChampionRole.ADC,
                new ChampionStats(600, 59, 0, 24, 33, 0.658, 0, 330, 5.75, 3.5));
        getStats().setGrowthStats(105, 3.4, 4, 1.1, 0.035, 0.55);
        setLolAttackRange(575);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.5, ResourceSystem.ResourceType.MANA, 320, 40, 8, 0.8);
    }

    // ── Passif ──

    private void setPassive(double as, double share) {
        ChampionStats s = getStats();
        s.addBonusAttackSpeed(as - passiveAS);
        passiveAS = as;
        double ad = share * s.getBonusAttackSpeedRatio() * 100; // part de la vitesse d'attaque bonus totale
        s.addBonusAD(ad - passiveAD);
        s.addBonusAP(ad - passiveAD);
        passiveAD = ad;
    }
    private void vengeance(Player c, boolean champion) {
        if (fromChampion && !champion) return; // le bonus d'élimination de champion prime
        fromChampion = champion;
        passiveUntil = System.currentTimeMillis() + (long) Kit.byStep(c, new int[]{6, 11, 16}, 5000, 7000, 9000, 11000);
        if (champion) setPassive(0.30, 0.42);
        else setPassive(Kit.byStep(c, new int[]{7, 13}, 0.10, 0.15, 0.20), 0.14);
    }
    private void endPassive() { passiveUntil = 0; fromChampion = false; setPassive(0, 0); }

    @Override public void onTick(Player c) { if (passiveUntil > 0 && System.currentTimeMillis() > passiveUntil) endPassive(); }
    @Override public void onDeath(Player c, Player killer) { if (passiveUntil > 0) endPassive(); quiverUntil = 0; Fx.clear(quiver); marks.values().forEach(Fx::clear); marks.clear(); }
    @Override public void onUnitKill(Player c, LivingEntity v) { vengeance(c, false); }
    @Override public void onTakedown(Player c, Player victim, boolean kill) { vengeance(c, true); }

    // ── Fléau ──

    /** Ajoute un cumul et le montre : la marque grossit de 1 à 3. */
    private void addBlight(LivingEntity t) {
        int n = blight.add(t);
        unmark(t);
        if (Kit.alive(t)) marks.put(t.getUniqueId(), Fx.itemOn(t, Material.FERMENTED_SPIDER_EYE, 2.7, 0.3 + 0.2 * n, 120));
    }
    private void unmark(LivingEntity t) { var old = marks.remove(t.getUniqueId()); if (old != null) Fx.clear(old); }

    /** Fait avancer un modèle au même pas que le projectile (à retirer à l'impact). */
    private static void fly(Fx.Model m, Location from, Vector dir, double scale, double range, double speed) {
        Vector d = dir.clone().normalize();
        Location look = from.clone().setDirection(d);
        m.pose(look.getYaw(), look.getPitch(), scale, 1);
        Kit.repeat(0, 1, (int) Math.ceil(range / speed * 20) + 1, i -> {
            if (m.alive()) m.move(from.clone().add(d.clone().multiply(Math.min(range, (i + 1) * speed / 20))));
        });
    }

    /** Fait exploser les cumuls de Fléau ; {@code charge} de 1 à 1,7 selon la Flèche perforante. */
    private void detonate(Player c, LivingEntity t, double charge) {
        int n = blight.consume(t);
        unmark(t);
        if (n == 0) return;
        ChampionStats s = getStats();
        int rank = Kit.rank(c, 2);
        double pct = (rank == 0 ? 2.5 : Kit.at(rank, 2.5, 3, 3.5, 4, 4.5)) + 1.4 * s.getFinalAP() / 100;
        double dmg = n * pct / 100 * Kit.maxHp(t) * charge;
        boolean major = Kit.isChampion(t) || Kit.isEpic(t);
        Kit.magic(c, t, Kit.isChampion(t) ? dmg : Math.min(120 * n, dmg));
        Fx.scatter(t.getLocation().add(0, 0.6, 0), 0.8 + 0.4 * n, Material.CRIMSON_HYPHAE, 4 * n);
        Fx.sphere(t.getLocation().add(0, 1, 0), 0.4 + 0.3 * n, Material.PURPLE_STAINED_GLASS, 9);
        if (major) for (int i = 1; i <= 3; i++)
            if (Kit.rank(c, i) > 0) getAbility(i).reduceCooldown(c, getAbility(i).getCurrentCooldown(s) * 0.11 * n * charge);
    }

    class AA extends BasicAttackAbility {
        AA() { super("varus", Material.BOW, 7.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            int rank = Kit.rank(c, 2);
            if (rank == 0) return;
            addBlight(t);
            Kit.magic(c, t, Kit.at(rank, 4, 10, 16, 22, 28) + 0.20 * s.getBonusAD() + 0.30 * s.getFinalAP());
        }
    }

    class Q extends BaseAbility {
        private BukkitTask charge;
        private long start;
        Q() {
            super("q_varus", "Flèche perforante", Material.SPECTRAL_ARROW, AbilitySlot.Q,
                    new double[]{16, 15, 14, 13, 12}, 15.25, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(15.25, 1.4);
        }
        private double min(ChampionStats s) { return Kit.at(getLevel(), 50, 100, 150, 200, 250) + 0.80 * s.getBonusAD(); }
        /** Dégâts au maximum après 1,25 s, portée après 1,5 s. */
        private double charged() { return Math.min(1, (System.currentTimeMillis() - start) / 1250.0); }
        private double reach() { return 8.25 + 7 * Math.min(1, (System.currentTimeMillis() - start) / 1500.0); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (charge != null) { charge.cancel(); end(c, s); fire(c, s); return; }
            start = System.currentTimeMillis();
            double cost = getResourceCost();
            overrideCost(0);
            charge = Kit.channel(c, 80, 5, false, i -> {
                Kit.disarm(c, 6);
                Kit.slow(c, 0.20, 6);
                // ligne de tir au sol, qui s'allonge avec la charge
                Fx.beam(c.getLocation().add(0, 0.15, 0), Kit.facing(c), reach(), 0.12 + 0.2 * charged(), Material.PURPLE_STAINED_GLASS, null, 7);
                if (i == 0 || i == 5) Fx.rise(c, i == 0 ? Material.PURPLE_STAINED_GLASS : Material.MAGENTA_STAINED_GLASS, 8);
                Kit.msg(c, String.format("🏹 Charge : %.0f%% (relance pour tirer)", charged() * 100), NamedTextColor.LIGHT_PURPLE);
            }, done -> {
                end(c, s);
                if (done) Kit.resource(c, cost * 0.5); // jamais tirée : moitié du mana rendue
            });
        }
        private void end(Player c, ChampionStats s) { charge = null; clearCostOverride(); triggerCooldown(c, s); }
        private void fire(Player c, ChampionStats s) {
            double f = charged(), mult = 1 + 0.70 * f, dmg = min(s) * mult;
            boolean empowered = System.currentTimeMillis() < quiverUntil;
            double missing = empowered ? Kit.at(Math.max(1, Kit.rank(c, 2)), 0.06, 0.07, 0.08, 0.09, 0.10) * mult : 0;
            if (empowered) { quiverUntil = 0; Fx.clear(quiver); }
            Material wood = empowered ? Material.CRIMSON_HYPHAE : Material.PURPUR_BLOCK, glow = empowered ? Material.RED_STAINED_GLASS : Material.MAGENTA_STAINED_GLASS;
            double size = 0.8 + 0.5 * f, reach = reach();
            Fx.Model arrow = Fx.model(c.getEyeLocation(), 0, size, 24, List.of(new Fx.Part(wood, 0, 0, 0, 0.14, 0.14, 2.4),
                    new Fx.Part(Material.AMETHYST_BLOCK, 0, 0, 1.35, 0.4, 0.4, 0.5, 0.78), new Fx.Part(Material.AMETHYST_BLOCK, 0, 0, 1.75, 0.2, 0.2, 0.5),
                    new Fx.Part(wood, 0, 0, -1.1, 0.6, 0.06, 0.5), new Fx.Part(wood, 0, 0, -1.1, 0.06, 0.6, 0.5), new Fx.Part(glow, 0, 0, 0, 0.45, 0.45, 2.2)));
            fly(arrow, c.getEyeLocation(), c.getEyeLocation().getDirection(), size, reach, 19);
            int[] n = {0};
            Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1.2f, 0.6f);
            Kit.shot(c, reach, 0.7, 19, true, null, e -> {
                Kit.phys(c, e, dmg * Math.max(0.33, 1 - 0.15 * n[0]++));
                if (missing > 0 && Kit.alive(e)) {
                    double extra = missing * Kit.missingHp(e);
                    Kit.magic(c, e, Kit.isChampion(e) ? extra : Math.min(360, extra));
                }
                Fx.cut(e, Material.MAGENTA_STAINED_GLASS, 1);
                if (Kit.alive(e)) detonate(c, e, mult);
            }, (all, at) -> arrow.remove());
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bande son arc (relance pour tirer) : %.0f à %.0f dégâts physiques selon la charge, réduits par ennemi "
                    + "traversé. Fait exploser le Fléau.", min(s), min(s) * 1.7);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_varus", "Carquois meurtri", Material.TIPPED_ARROW, AbilitySlot.W,
                    new double[]{40, 40, 40, 40, 40}, 0, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            quiverUntil = System.currentTimeMillis() + 5500;
            Fx.clear(quiver);
            quiver.addAll(Fx.itemOn(c, Material.TIPPED_ARROW, 2.75, 0.9, 110));
            Fx.rise(c, Material.RED_STAINED_GLASS, 10);
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_PREPARE_MIRROR, 1f, 0.8f);
            Kit.msg(c, "🏹 Prochaine Flèche perforante renforcée", NamedTextColor.LIGHT_PURPLE);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : attaques +%.0f dégâts magiques et un cumul de Fléau (3 max) ; un sort les fait exploser : "
                            + "%.1f%% des PV max par cumul. Actif : la prochaine Flèche perforante inflige en plus %.0f%% des PV manquants ou plus.",
                    Kit.at(getLevel(), 4, 10, 16, 22, 28) + 0.20 * s.getBonusAD() + 0.30 * s.getFinalAP(),
                    Kit.at(getLevel(), 2.5, 3, 3.5, 4, 4.5) + 1.4 * s.getFinalAP() / 100, Kit.at(getLevel(), 6, 7, 8, 9, 10));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_varus", "Pluie de flèches", Material.ARROW, AbilitySlot.E,
                    new double[]{18, 16, 14, 12, 10}, 9.25, 3, DamageType.PHYSICAL);
            resourceCost = 90;
            previewCircle(9.25, 3);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.90 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 9.25);
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1f, 1.4f);
            Kit.later(7, () -> Fx.rain(at, 2.8, 16, Material.PURPUR_BLOCK, 4)); // les flèches tombent à l'impact
            Kit.blast(c, at, 3, 15, Material.PURPLE_STAINED_GLASS, l -> {
                for (LivingEntity e : l) {
                    Kit.phys(c, e, dmg);
                    Kit.later(6, () -> { if (Kit.alive(e) && Kit.isEnemy(c, e) && Kit.hasChampion(c)) detonate(c, e, 1); });
                }
                Kit.zone(c, at, 3, 80, 5, Material.RED_STAINED_GLASS, in -> {
                    for (LivingEntity e : in) { Kit.slow(e, slow, 8); Kit.grievousWounds(e, 8); } // reste 0,25 s après la sortie
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Volée : %.0f dégâts physiques et explosion du Fléau, puis sol souillé 4 s qui ralentit de %.0f%% et "
                    + "réduit les soins.", dmg(s), Kit.at(getLevel(), 30, 35, 40, 45, 50));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_varus", "Chaîne corruptrice", Material.CRIMSON_ROOTS, AbilitySlot.R,
                    new double[]{100, 80, 60}, 13.7, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(13.7, 2.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_EVOKER_CAST_SPELL, 1f, 0.7f);
                Runnable tendril = tendril(c);
                Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 13.7, 1.2, 15, false, null,
                        Kit::isChampion, e -> infect(c, e, dmg, new HashSet<>()), (hits, at) -> tendril.run());
            });
        }
        /** Tentacule de corruption tendu depuis Varus ; renvoie de quoi le retirer. */
        private Runnable tendril(Player c) {
            Location from = c.getEyeLocation();
            Vector dir = from.getDirection();
            Material flesh = Material.CRIMSON_HYPHAE, thorn = Material.RED_CONCRETE;
            Fx.Model head = Fx.model(from, 0, 1, 26, List.of(new Fx.Part(flesh, 0, 0, 0, 0.8, 0.8, 1.2), new Fx.Part(thorn, 0, 0, 0.9, 0.35, 0.35, 0.9),
                    new Fx.Part(thorn, 0.6, 0, 0.4, 0.2, 0.2, 1.1), new Fx.Part(thorn, -0.6, 0, 0.4, 0.2, 0.2, 1.1),
                    new Fx.Part(thorn, 0, 0.6, 0.3, 0.2, 0.2, 1), new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0, 0, 2.2, 0.5, 0.9)));
            fly(head, from, dir, 1, 13.7, 15);
            BlockDisplay end = Kit.display(from.clone().subtract(0, 1, 0), flesh, 0.02f, 0.02f);
            Fx.link(c, end, flesh, 0.4, 24);
            Fx.link(c, end, Material.RED_STAINED_GLASS, 0.65, 24);
            BukkitTask flight = Kit.repeat(0, 1, 19, i -> { if (end.isValid()) end.teleport(from.clone().subtract(0, 1, 0).add(dir.clone().multiply(Math.min(13.7, 0.75 * (i + 1))))); });
            Kit.later(24, end::remove);
            return () -> { flight.cancel(); head.remove(); Kit.later(4, end::remove); };
        }
        /** Immobilise 2 s, pose le Fléau, puis gagne les champions restés tout ce temps à proximité. */
        private void infect(Player c, LivingEntity e, double dmg, Set<UUID> infected) {
            if (!infected.add(e.getUniqueId())) return;
            Kit.magic(c, e, dmg);
            Kit.root(e, 40);
            Kit.reveal(c, e, 40);
            Fx.spikes(e.getLocation(), 1, 7, Material.CRIMSON_HYPHAE, 34);
            Fx.ringOn(e, 6.5, Material.RED_STAINED_GLASS, 40);
            for (int t : new int[]{13, 24, 35}) // un cumul de Fléau à 0,65, 1,2 et 1,75 s
                Kit.later(t, () -> { if (Kit.alive(e) && c.isOnline() && Kit.hasChampion(c)) addBlight(e); });
            Location at = e.getLocation().clone();
            List<Player> exposed = Kit.enemyChampions(c, at, 6.5);
            exposed.removeIf(p -> infected.contains(p.getUniqueId()));
            Kit.repeat(5, 5, 8, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                if (Kit.alive(e) && e.getWorld().equals(at.getWorld())) { // la zone reste centrée sur la cible
                    Location now = e.getLocation();
                    at.setX(now.getX()); at.setY(now.getY()); at.setZ(now.getZ());
                }
                exposed.removeIf(p -> !Kit.alive(p) || !p.getWorld().equals(at.getWorld()) || Kit.flatDistance(p.getLocation(), at) > 6.5);
                if (i < 7) for (Player p : exposed) Fx.link(e, p, Material.CRIMSON_HYPHAE, 0.15, 6); // les vrilles rampent vers eux
                for (Player p : exposed) if (i % 2 == 0) Kit.msg(p, "🩸 Éloigne-toi de la corruption !", NamedTextColor.RED);
                if (i == 7) for (Player p : exposed) if (Kit.isEnemy(c, p)) infect(c, p, dmg, infected);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Immobilise 2 s le premier champion touché : %.0f dégâts magiques et 3 cumuls de Fléau. "
                    + "Se propage aux champions restés près de lui.", dmg(s));
        }
    }
}
