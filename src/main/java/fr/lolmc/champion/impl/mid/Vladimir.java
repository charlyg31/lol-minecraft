package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Vladimir, valeurs du wiki LoL. Ses sorts coûtent des PV ; la jauge compte les Ruées écarlates (2 max). */
public final class Vladimir extends BaseChampion {

    private double pactAP = 0, pactHP = 0;       // Pacte de sang déjà appliqué
    private double rushPending = 0, rushRate = 0; // Ruée gagnée peu à peu pendant la recharge du Q
    private boolean surge = false;
    private long poolUntil = 0;
    private final Set<UUID> infected = new HashSet<>(); // sbires et monstres atteints par la Peste

    public Vladimir() {
        super("vladimir", "Vladimir", ChampionRole.MID,
                new ChampionStats(600, 55, 0, 24, 30, 0.658, 0, 330, 4.5, 7));
        getStats().setGrowthStats(110, 3, 4.5, 1.3, 0.02, 0.6);
        setLolAttackRange(450);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.FURY, 2, 0, 0, 0);
    }

    private double bonusHP() {
        return Math.max(0, getHPSystem().getMaxHP() - getStats().getFinalMaxHP() + getStats().getBonusHP());
    }
    private void payHP(double cost) {
        double hp = getHPSystem().getCurrentHP();
        getHPSystem().setCurrentHP(Math.max(Math.min(1, hp), hp - cost));
    }
    private boolean inPool() { return System.currentTimeMillis() < poolUntil; }

    @Override public void onTick(Player c) {
        ChampionStats s = getStats();
        // Pacte de sang : PV bonus → AP, AP → PV bonus (les deux gains ne se nourrissent pas)
        double itemHP = Math.max(0, bonusHP() - pactHP), itemAP = Math.max(0, s.getBonusAP() - pactAP);
        double ap = itemHP * 0.03333, hp = itemAP * 1.60;
        if (Math.abs(ap - pactAP) > 0.01) { s.addBonusAP(ap - pactAP); pactAP = ap; }
        if (Math.abs(hp - pactHP) > 0.01) { s.addBonusHP(hp - pactHP); pactHP = hp; getHPSystem().getMaxHP(); }

        var rush = getResourceSystem();
        if (surge) { // la Ruée se vide en 2,5 s (75 % plus lentement pendant W et E)
            boolean held = inPool() || ((E) getAbility(3)).charging();
            rush.addCurrent(-2 * 0.25 / 2.5 * (held ? 0.25 : 1));
            if (rush.getCurrent() <= 0.001) { rush.setCurrent(0); surge = false; }
            return;
        }
        if (rushPending <= 0) {
            if (rush.getCurrent() >= rush.getMax()) rush.setCurrent(0); // jauge remplie par la réapparition
            return;
        }
        double gain = Math.min(rushPending, rushRate * 0.25);
        rushPending -= gain;
        rush.addCurrent(gain);
        if (rush.getCurrent() < rush.getMax() - 0.001) return;
        rushPending = 0;
        surge = true;
        Kit.speedDecaying(c, Kit.byStep(c, new int[]{6, 11, 16}, 0.10, 0.20, 0.30, 0.40), 10);
        Kit.msg(c, "🩸 Ruée écarlate : Transfusion renforcée !", NamedTextColor.RED);
        Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 0.6f, 0.6f);
    }

    @Override public void onDeath(Player c, Player killer) {
        surge = false; rushPending = 0; poolUntil = 0;
        getResourceSystem().setCurrent(0);
    }

    /** Peste sanguine sur les sbires et monstres (sur un champion : voir R). */
    @Override public double outgoingMultiplier(Player c, LivingEntity t, DamageUtil.Type type, boolean ability) {
        return type != DamageUtil.Type.TRUE && infected.contains(t.getUniqueId()) ? 1.10 : 1;
    }

    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (inPool()) { Kit.msg(c, "🩸 Impossible dans le Bain de sang", NamedTextColor.RED); return; }
        super.tryUseAbility(c, slot, target);
    }

    class AA extends BasicAttackAbility {
        AA() { super("vladimir", Material.REDSTONE, 5.8, DamageType.MAGICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_vladimir", "Transfusion", Material.REDSTONE, AbilitySlot.Q,
                    new double[]{9, 7.9, 6.8, 5.7, 4.6}, 6.65, 0, DamageType.MAGICAL);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 100, 120, 140, 160) + 0.60 * s.getFinalAP(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 20, 25, 30, 35, 40) + 0.35 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 6.65);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun ennemi visé", NamedTextColor.GRAY); return; }
            boolean strong = surge;
            Kit.magic(c, target, dmg(s) * (strong ? 1.85 : 1));
            double heal = heal(s);
            if (strong) {
                double extra = Kit.byLevel(c, 30, 200) + (0.05 + 0.04 * s.getFinalAP() / 100) * Kit.missingHp(c);
                heal += Kit.isMinion(target) ? extra * 0.35 : extra;
                surge = false; rushPending = 0;
                getResourceSystem().setCurrent(0);
            } else {
                rushPending = 1;
                rushRate = 1 / Math.max(0.5, getCurrentCooldown(s));
            }
            Kit.heal(c, c, heal);
            var link = c.getEyeLocation().toVector().subtract(target.getLocation().add(0, 1, 0).toVector());
            if (link.lengthSquared() > 0.1)
                Kit.beam(target.getLocation().add(0, 1, 0), link, link.length(), strong ? Material.REDSTONE_BLOCK : Material.RED_STAINED_GLASS, 6);
            Kit.sound(c, Sound.ENTITY_GENERIC_DRINK, 1f, strong ? 0.6f : 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Draine l'ennemi visé : %.0f dégâts magiques et %.0f PV soignés. Après deux lancers, Ruée écarlate : la Transfusion suivante (dans les 2,5 s) inflige %.0f dégâts et soigne bien plus.",
                    dmg(s), heal(s), dmg(s) * 1.85);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_vladimir", "Bain de sang", Material.RED_DYE, AbilitySlot.W,
                    new double[]{28, 25, 22, 19, 16}, 0, 3.5, DamageType.MAGICAL);
        }
        private double dmg() { return Kit.at(getLevel(), 80, 135, 190, 245, 300) + 0.15 * bonusHP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double tick = dmg() / 4;
            payHP(getHPSystem().getCurrentHP() * 0.15);
            poolUntil = System.currentTimeMillis() + 2000;
            Kit.untargetable(c, 40);
            Kit.disarm(c, 40);
            Kit.speedDecaying(c, 0.375, 20);
            Kit.aura(c, 3.5, 40, 10, Material.REDSTONE_BLOCK, hit -> {
                double heal = 0;
                for (LivingEntity e : hit) {
                    Kit.magic(c, e, tick);
                    Kit.slow(e, 0.40, 12);
                    heal += tick * (Kit.isMinion(e) ? 0.18 : 0.30);
                }
                Kit.heal(c, c, heal);
            });
            Kit.sound(c, Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coûte 15%% des PV actuels. Devient une mare de sang intouchable pendant 2 s : %.0f dégâts magiques, ralentit de 40%% et soigne de 30%% des dégâts. Ni attaque ni sort.", dmg());
        }
    }

    class E extends BaseAbility {
        private BukkitTask charge;
        private long startedAt;
        E() {
            super("e_vladimir", "Vagues de sang", Material.RED_STAINED_GLASS, AbilitySlot.E,
                    new double[]{13, 11, 9, 7, 5}, 0, 6, DamageType.MAGICAL);
        }
        boolean charging() { return charge != null; }
        private double min(ChampionStats s) {
            return Kit.at(getLevel(), 30, 45, 60, 75, 90) + 0.015 * getHPSystem().getMaxHP() + 0.35 * s.getFinalAP();
        }
        private double max(ChampionStats s) {
            return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.06 * getHPSystem().getMaxHP() + 0.80 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charge != null) { release(c, s); return; } // relance : la recharge part ici
            deferCooldown();
            startedAt = System.currentTimeMillis();
            // Coût : 2 % des PV max par quart de seconde, 8 % à pleine charge ; gratuit sous 12 % des PV
            charge = Kit.channel(c, 30, 5, false, i -> {
                if (i < 4 && Kit.hpRatio(c) > 0.12) payHP(0.02 * getHPSystem().getMaxHP());
                if (i == 4) Kit.slow(c, 0.20, 10);
                Kit.ring(c.getLocation(), 1 + Math.min(i, 4) * 0.4, Material.RED_STAINED_GLASS, 7);
            }, done -> { release(c, s); triggerCooldown(c, s); }); // interrompu ou fini : les vagues partent
            Kit.sound(c, Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_INSIDE, 1f, 0.6f);
        }
        private void release(Player c, ChampionStats s) {
            if (charge != null) { charge.cancel(); charge = null; }
            if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
            double k = Math.min(1, (System.currentTimeMillis() - startedAt) / 1000.0);
            double dmg = min(s) + (max(s) - min(s)) * k;
            double slow = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            Kit.burst(c.getLocation(), Material.REDSTONE_BLOCK, 6);
            Kit.ring(c.getLocation(), 6, Material.RED_STAINED_GLASS, 8);
            Kit.sound(c, Sound.ENTITY_PLAYER_SPLASH, 1f, 0.7f);
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 6)) {
                Kit.magic(c, e, dmg);
                if (k >= 1) Kit.slow(e, slow, 10);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge jusqu'à 1,5 s (2 à 8%% des PV max) puis libère des vagues de sang autour de lui : %.0f à %.0f dégâts magiques. Après 1 s de charge, ralentit de %.0f%%.",
                    min(s), max(s), Kit.at(getLevel(), 40, 45, 50, 55, 60));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_vladimir", "Peste sanguine", Material.NETHER_WART_BLOCK, AbilitySlot.R,
                    new double[]{120, 120, 120}, 6.25, 3.75, DamageType.MAGICAL);
            previewCircle(6.25, 3.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 6.25);
            double dmg = dmg(s);
            List<LivingEntity> hit = Kit.enemies(c, at, 3.75);
            Kit.burst(at, Material.REDSTONE_BLOCK, 3.75);
            Kit.ring(at, 3.75, Material.RED_STAINED_GLASS, 20);
            Kit.sound(c, Sound.ENTITY_WITHER_AMBIENT, 0.7f, 1.4f);
            for (LivingEntity e : hit) {
                // Un champion subit 10 % de dégâts en plus de toutes les sources
                ChampionStats victim = e instanceof Player p && Kit.hasChampion(p) ? Kit.stats(p) : null;
                if (victim != null) victim.addPercentDamageReduction(-0.10); else infected.add(e.getUniqueId());
                Kit.repeat(0, 20, 4, i -> { if (Kit.alive(e)) Kit.impact(e, Material.REDSTONE_BLOCK); });
                Kit.later(81, () -> { // après la détonation, qu'il amplifie aussi
                    if (victim != null) victim.addPercentDamageReduction(0.10); else infected.remove(e.getUniqueId());
                });
            }
            Kit.later(80, () -> {
                if (!Kit.hasChampion(c)) return;
                int champions = 0;
                for (LivingEntity e : hit) {
                    if (!Kit.isEnemy(c, e)) continue;
                    if (Kit.isChampion(e)) champions++;
                    Kit.magic(c, e, dmg);
                }
                if (champions == 0) return;
                double heal = dmg * (1 + 0.40 * (champions - 1));
                Kit.later(8, () -> Kit.heal(c, c, heal));
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Infecte une zone : les ennemis subissent 10%% de dégâts en plus pendant 4 s, puis %.0f dégâts magiques. Soigne %.0f PV pour le premier champion touché, 40%% de plus par champion suivant.", dmg(s), dmg(s));
        }
    }
}
