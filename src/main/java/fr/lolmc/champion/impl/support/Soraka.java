package fr.lolmc.champion.impl.support;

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
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Soraka, valeurs du wiki LoL. */
public final class Soraka extends BaseChampion {

    private long rejuvenatedUntil = 0; // Récupération : soin sur la durée, réduit le coût en PV du W
    private final Map<UUID, BukkitTask> rejuvenation = new HashMap<>();

    public Soraka() {
        super("soraka", "Soraka", ChampionRole.SUPPORT,
                new ChampionStats(605, 50, 0, 32, 30, 0.625, 0, 325, 6.8, 2.5));
        getStats().setGrowthStats(88, 3, 5, 1.3, 0.0214, 0.5);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(2.5, ResourceSystem.ResourceType.MANA, 425, 40, 11.5, 0.4);
    }

    // Passif Salut : +90 % de vitesse en se tournant vers un allié sous 40 % de ses PV
    @Override public void onTick(Player c) {
        for (Player a : Kit.allies(c, c.getLocation(), 25, false)) {
            if (Kit.hpRatio(a) >= 0.40 || Kit.toward(c.getLocation(), a.getLocation()).dot(Kit.facing(c)) < 0.5) continue;
            Kit.speed(c, 0.90, 5);
            return;
        }
    }

    /** Récupération : 12 soins en 2,5 s et vitesse décroissante ; une nouvelle remplace l'ancienne. */
    private void rejuvenate(Player c, Player target, double total, double speed) {
        BukkitTask old = rejuvenation.remove(target.getUniqueId());
        if (old != null) old.cancel();
        rejuvenation.put(target.getUniqueId(), Kit.repeat(4, 4, 12, i -> Kit.heal(c, target, total / 12)));
        Kit.speedDecaying(target, speed, 50);
        if (target.equals(c)) rejuvenatedUntil = System.currentTimeMillis() + 2500;
    }

    class AA extends BasicAttackAbility {
        AA() { super("soraka", Material.GLOWSTONE_DUST, 6.8, DamageType.MAGICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_soraka", "Appel de l'étoile", Material.NETHER_STAR, AbilitySlot.Q,
                    new double[]{8, 7, 6, 5, 4}, 8, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{45, 50, 55, 60, 65};
            previewCircle(8, 2.65);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 85, 120, 155, 190, 225) + 0.35 * s.getFinalAP(); }
        double heal(ChampionStats s) { return Kit.at(getLevel(), 60, 75, 90, 105, 120) + 0.30 * s.getFinalAP(); }
        double speed() { return Kit.at(getLevel(), 0.20, 0.225, 0.25, 0.275, 0.30); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 8);
            double dmg = dmg(s), heal = heal(s), speed = speed();
            // L'étoile tombe en 0,25 à 1 s selon la distance
            int delay = 5 + (int) (5 + 15 * Math.min(1, Kit.flatDistance(c.getLocation(), at) / 8));
            Kit.blast(c, at, 2.65, delay, Material.YELLOW_STAINED_GLASS, hit -> {
                boolean champion = false;
                for (var e : hit) {
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.30, 30);
                    champion |= Kit.isChampion(e);
                }
                if (champion && Kit.alive(c)) rejuvenate(c, c, heal, speed);
                at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fait tomber une étoile : %.0f dégâts magiques et ralentissement de 30%% (1,5 s). Toucher un champion rend %.0f PV en 2,5 s et accélère Soraka de %.0f%%.",
                    dmg(s), heal(s), speed() * 100);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_soraka", "Infusion astrale", Material.GLISTERING_MELON_SLICE, AbilitySlot.W,
                    new double[]{6, 5, 4, 3, 2}, 5.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 90, 110, 130, 150, 170) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAlly(c, 6.15);
            if (ally == null) { cancelCast(); Kit.msg(c, "Aucun allié visé", NamedTextColor.GRAY); return; }
            if (Kit.hpRatio(c) < 0.05) { cancelCast(); Kit.msg(c, "Pas assez de PV", NamedTextColor.RED); return; }
            boolean rejuvenated = System.currentTimeMillis() < rejuvenatedUntil;
            double cost = 0.10 * s.getFinalMaxHP() * (rejuvenated ? 1 - Kit.at(getLevel(), 0.80, 0.85, 0.90, 0.95, 1.0) : 1);
            getHPSystem().setCurrentHP(Math.max(1, getHPSystem().getCurrentHP() - cost));
            double heal = heal(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c) || !Kit.alive(ally)) return;
                Kit.heal(c, ally, heal);
                if (rejuvenated && getAbility(1) instanceof Q q) rejuvenate(c, ally, q.heal(s), q.speed()); // partagée avec l'allié
                Kit.ring(ally.getLocation(), 1, Material.LIME_STAINED_GLASS, 10);
                Kit.beam(c.getLocation().add(0, 1, 0), ally.getLocation().toVector().subtract(c.getLocation().toVector()),
                        ally.getLocation().distance(c.getLocation()), Material.LIME_STAINED_GLASS, 5);
                Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rend %.0f PV à un autre champion allié contre 10%% des PV max de Soraka. Sous Récupération : coût en PV réduit de %.0f%% et l'allié en profite aussi.",
                    heal(s), Kit.at(getLevel(), 80, 85, 90, 95, 100));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_soraka", "Équinoxe", Material.AMETHYST_CLUSTER, AbilitySlot.E,
                    new double[]{20, 19, 18, 17, 16}, 9.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
            previewCircle(9.25, 2.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 95, 120, 145, 170) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 9.25);
            double dmg = dmg(s);
            int root = (int) Kit.at(getLevel(), 20, 25, 30, 35, 40);
            Kit.blast(c, at, 2.6, 5, Material.PURPLE_STAINED_GLASS, first -> {
                for (var e : first) Kit.magic(c, e, dmg);
                Kit.zone(c, at, 2.6, 30, 5, Material.PURPLE_STAINED_GLASS, in -> { for (var e : in) Kit.silence(e, 6); });
                Kit.later(30, () -> {
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    Kit.burst(at, Material.AMETHYST_BLOCK, 2.6);
                    for (var e : Kit.enemies(c, at, 2.6)) { Kit.magic(c, e, dmg); Kit.root(e, root); }
                    at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_BREAK, 1f, 0.6f);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Zone de 1,5 s qui réduit au silence : %.0f dégâts magiques, puis encore %.0f à la fin et immobilise %.2f s.",
                    dmg(s), dmg(s), Kit.at(getLevel(), 1, 1.25, 1.5, 1.75, 2));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_soraka", "Souhait", Material.BEACON, AbilitySlot.R,
                    new double[]{150, 135, 120}, 0, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double heal = heal(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                for (Player a : Kit.allies(c, c.getLocation(), 1e6, true)) {
                    Kit.heal(c, a, Kit.hpRatio(a) < 0.40 ? heal * 1.5 : heal);
                    Kit.ring(a.getLocation(), 1.2, Material.LIME_STAINED_GLASS, 15);
                    a.playSound(a.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.6f);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Soigne Soraka et tous ses alliés, où qu'ils soient : %.0f PV, ou %.0f sous 40%% de PV.", heal(s), heal(s) * 1.5);
        }
    }
}
