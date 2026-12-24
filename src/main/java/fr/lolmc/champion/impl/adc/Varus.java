package fr.lolmc.champion.impl.adc;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.champion.kit.Stacks;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.List;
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
    @Override public void onDeath(Player c, Player killer) { if (passiveUntil > 0) endPassive(); quiverUntil = 0; }
    @Override public void onUnitKill(Player c, LivingEntity v) { vengeance(c, false); }
    @Override public void onTakedown(Player c, Player victim, boolean kill) { vengeance(c, true); }

    // ── Fléau ──

    /** Fait exploser les cumuls de Fléau ; {@code charge} de 1 à 1,7 selon la Flèche perforante. */
    private void detonate(Player c, LivingEntity t, double charge) {
        int n = blight.consume(t);
        if (n == 0) return;
        ChampionStats s = getStats();
        int rank = Kit.rank(c, 2);
        double pct = (rank == 0 ? 2.5 : Kit.at(rank, 2.5, 3, 3.5, 4, 4.5)) + 1.4 * s.getFinalAP() / 100;
        double dmg = n * pct / 100 * Kit.maxHp(t) * charge;
        boolean major = Kit.isChampion(t) || Kit.isEpic(t);
        Kit.magic(c, t, Kit.isChampion(t) ? dmg : Math.min(120 * n, dmg));
        Kit.impact(t, Material.PURPLE_STAINED_GLASS);
        if (major) for (int i = 1; i <= 3; i++)
            if (Kit.rank(c, i) > 0) getAbility(i).reduceCooldown(c, getAbility(i).getCurrentCooldown(s) * 0.11 * n * charge);
    }

    class AA extends BasicAttackAbility {
        AA() { super("varus", Material.BOW, 7.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            int rank = Kit.rank(c, 2);
            if (rank == 0) return;
            blight.add(t);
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
        private double charged() { return Math.min(1, (System.currentTimeMillis() - start) / 1500.0); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (charge != null) { charge.cancel(); end(c, s); fire(c, s); return; }
            start = System.currentTimeMillis();
            double cost = getResourceCost();
            overrideCost(0);
            charge = Kit.channel(c, 80, 5, false, i -> {
                Kit.disarm(c, 6);
                Kit.slow(c, 0.20, 6);
                Kit.msg(c, String.format("🏹 Charge : %.0f%% (relance pour tirer)", charged() * 100), NamedTextColor.LIGHT_PURPLE);
            }, done -> {
                end(c, s);
                if (done) Kit.resource(c, cost * 0.5); // jamais tirée : moitié du mana rendue
            });
        }
        private void end(Player c, ChampionStats s) { charge = null; clearCostOverride(); triggerCooldown(c, s); }
        private void fire(Player c, ChampionStats s) {
            double f = charged(), mult = 1 + 0.70 * f, dmg = min(s) * mult;
            boolean quiver = System.currentTimeMillis() < quiverUntil;
            double missing = quiver ? Kit.at(Math.max(1, Kit.rank(c, 2)), 0.06, 0.07, 0.08, 0.09, 0.10) * mult : 0;
            if (quiver) quiverUntil = 0;
            int[] n = {0};
            Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1.2f, 0.6f);
            Kit.shot(c, 8.25 + 7 * f, 0.7, 19, true, Material.SPECTRAL_ARROW, e -> {
                Kit.phys(c, e, dmg * Math.max(0.33, 1 - 0.15 * n[0]++));
                if (missing > 0 && Kit.alive(e)) {
                    double extra = missing * Kit.missingHp(e);
                    Kit.magic(c, e, Kit.isChampion(e) ? extra : Math.min(360, extra));
                }
                if (Kit.alive(e)) detonate(c, e, mult);
            }, null);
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
            Kit.blast(c, at, 3, 15, Material.PURPLE_STAINED_GLASS, l -> {
                for (LivingEntity e : l) {
                    Kit.phys(c, e, dmg);
                    Kit.later(6, () -> { if (Kit.alive(e) && Kit.isEnemy(c, e) && Kit.hasChampion(c)) detonate(c, e, 1); });
                }
                Kit.zone(c, at, 3, 80, 5, Material.CRIMSON_NYLIUM, in -> {
                    for (LivingEntity e : in) { Kit.slow(e, slow, 10); Kit.grievousWounds(e, 10); }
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
                Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 13.7, 1.2, 15, false, Material.CRIMSON_ROOTS,
                        Kit::isChampion, e -> infect(c, e, dmg, new HashSet<>()), null);
            });
        }
        /** Immobilise 2 s, pose le Fléau, puis gagne les champions restés tout ce temps à proximité. */
        private void infect(Player c, LivingEntity e, double dmg, Set<UUID> infected) {
            if (!infected.add(e.getUniqueId())) return;
            Kit.magic(c, e, dmg);
            Kit.root(e, 40);
            Kit.reveal(c, e, 40);
            Location at = e.getLocation().clone();
            List<Player> exposed = Kit.enemyChampions(c, at, 6.5);
            exposed.removeIf(p -> infected.contains(p.getUniqueId()));
            Kit.repeat(5, 5, 8, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                if (i % 2 == 0) Kit.ring(at, 6.5, Material.CRIMSON_NYLIUM, 11);
                if (i % 3 == 0 && Kit.alive(e)) blight.add(e);
                exposed.removeIf(p -> !Kit.alive(p) || !p.getWorld().equals(at.getWorld()) || Kit.flatDistance(p.getLocation(), at) > 6.5);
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
