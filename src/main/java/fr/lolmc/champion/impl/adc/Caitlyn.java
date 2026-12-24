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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Caitlyn, valeurs du wiki LoL. */
public final class Caitlyn extends BaseChampion {

    // Passif Tir en pleine tête : la 6e attaque inflige des dégâts bonus ; une cible piégée ou prise
    // dans le filet donne un tir en pleine tête immédiat
    private int count = 0;
    private final Map<UUID, Double> exposed = new HashMap<>(); // cible → dégâts bonus du piège
    private final Deque<Kit.Trap> traps = new ArrayDeque<>();

    public Caitlyn() {
        super("caitlyn", "Caitlyn", ChampionRole.ADC,
                new ChampionStats(580, 62, 0, 27, 33, 0.681, 0, 325, 6.5, 3.5));
        getStats().setGrowthStats(107, 3.8, 4.7, 1.1, 0.04, 0.55);
        setLolAttackRange(650);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.5, ResourceSystem.ResourceType.MANA, 315, 40, 7.4, 0.7);
    }

    private double headshot(Player c, LivingEntity t) {
        double pct = Kit.isChampion(t) ? Kit.byStep(c, new int[]{7, 13}, 0.60, 0.70, 0.80) : 1.10;
        return (pct + 0.80 * Math.min(1, getStats().getFinalCritChance())) * getStats().getFinalAD();
    }

    class AA extends BasicAttackAbility {
        AA() { super("caitlyn", Material.CROSSBOW, 7.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            Double bonus = exposed.remove(t.getUniqueId());
            if (bonus == null && ++count < 6) return;
            if (bonus == null) { count = 0; bonus = 0.0; }
            Kit.phys(c, t, headshot(c, t) + bonus);
            Kit.impact(t, Material.ORANGE_STAINED_GLASS);
            Kit.msg(c, "🎯 Tir en pleine tête !", NamedTextColor.GOLD);
        }
    }

    class Q extends BaseAbility {
        private static final double[] BASE = {50, 95, 140, 185, 230}, AD = {1.25, 1.45, 1.65, 1.85, 2.05};
        Q() {
            super("q_caitlyn", "Pacificateur de Piltover", Material.SPYGLASS, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 13, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{55, 60, 65, 70, 75};
            previewLine(13, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), BASE) + Kit.at(getLevel(), AD) * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.slow(c, 0.95, 12); // immobile pendant le tir
            Kit.later(12, () -> {
                if (!Kit.alive(c)) return;
                boolean[] first = {true};
                Kit.shot(c, 13, 0.6, 22, true, Material.SPECTRAL_ARROW, e -> {
                    Kit.phys(c, e, first[0] || exposed.containsKey(e.getUniqueId()) ? dmg : dmg * 0.6);
                    first[0] = false;
                }, null);
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Balle perforante : %.0f dégâts physiques au premier ennemi, 60%% aux suivants.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_caitlyn", "Piège à yordles", Material.IRON_TRAPDOOR, AbilitySlot.W,
                    new double[]{26, 22, 18, 14, 10}, 8, 0, DamageType.PHYSICAL);
            resourceCost = 20; maxCharges = 3; chargeLockout = 0.5;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int max = (int) Kit.at(getLevel(), 3, 3, 4, 4, 5);
            maxCharges = max;
            double bonus = Kit.at(getLevel(), 35, 80, 125, 170, 215) + 0.30 * s.getBonusAD();
            traps.removeIf(x -> !x.active());
            while (traps.size() >= max) traps.poll().remove();
            traps.add(Kit.trap(c, Kit.ground(c, 8), 0.8, 20, (int) Kit.at(getLevel(), 600, 700, 800, 900, 1000),
                    Material.IRON_TRAPDOOR, true, e -> {
                Kit.root(e, 30);
                Kit.reveal(c, e, 60);
                exposed.put(e.getUniqueId(), bonus);
                Kit.later(60, () -> exposed.remove(e.getUniqueId(), bonus));
            }));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Piège : le premier champion ennemi est immobilisé 1,5 s et révélé ; la prochaine attaque contre lui est un tir en pleine tête renforcé.";
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_caitlyn", "Filet calibre 90", Material.COBWEB, AbilitySlot.E,
                    new double[]{16, 14, 12, 10, 8}, 8, 0, DamageType.MAGICAL);
            resourceCost = 75;
            previewLine(8, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 130, 180, 230, 280) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.shot(c, 8, 0.7, 16, false, Material.COBWEB, e -> {
                Kit.magic(c, e, dmg);
                Kit.slow(e, 0.50, 20);
                exposed.putIfAbsent(e.getUniqueId(), 0.0);
                Kit.later(36, () -> exposed.remove(e.getUniqueId(), 0.0));
            }, null);
            Kit.dash(c, c.getLocation().subtract(Kit.facing(c).multiply(3.9)), 10, null);
            Kit.sound(c, Sound.ITEM_CROSSBOW_SHOOT, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Filet : %.0f dégâts magiques et ralentissement de 50%% (1 s). Caitlyn recule.", dmg(s));
        }
    }

    class R extends BaseAbility {
        private boolean aiming = false;
        R() {
            super("r_caitlyn", "Tir chirurgical", Material.TARGET, AbilitySlot.R,
                    new double[]{90, 90, 90}, 35, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) {
            return (Kit.at(getLevel(), 300, 475, 650) + s.getBonusAD()) * (1 + 0.30 * Math.min(1, s.getFinalCritChance()));
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (aiming) { cancelCast(); return; }
            Player target = Kit.aimedChampion(c, 35);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            deferCooldown();
            aiming = true;
            Kit.reveal(c, target, 40);
            Kit.msg(target, "🎯 Caitlyn te vise !", NamedTextColor.RED);
            Kit.channel(c, 27, 5, true, i -> Kit.beam(c.getEyeLocation(), target.getLocation().add(0, 1, 0).toVector()
                    .subtract(c.getEyeLocation().toVector()), 3, Material.RED_STAINED_GLASS, 5), done -> {
                aiming = false;
                triggerCooldown(c, s);
                if (!done || !Kit.alive(target)) { reduceCooldown(c, getRemainingCooldown(c) - 5); return; } // annulé : 5 s
                // Un autre champion ennemi sur la trajectoire intercepte la balle
                Kit.shotFrom(c, c.getEyeLocation(), target.getLocation().add(0, 1, 0).toVector().subtract(c.getEyeLocation().toVector()),
                        36, 0.5, 32, false, Material.SPECTRAL_ARROW, Kit::isChampion, e -> Kit.phys(c, e, dmg(s)), null);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vise un champion pendant 1 s puis tire : %.0f dégâts physiques. Un autre champion peut intercepter la balle.", dmg(s));
        }
    }
}
