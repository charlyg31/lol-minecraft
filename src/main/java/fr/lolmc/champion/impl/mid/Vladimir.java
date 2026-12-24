package fr.lolmc.champion.impl.mid;

import fr.lolmc.champion.kit.Stealth;
import org.bukkit.util.Vector;
import fr.lolmc.champion.kit.Fx;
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
    private int surgeTicks = 0;                  // rythme de l'orbe de Ruée écarlate

    private static final List<Fx.Part> POOL = List.of( // mare de sang de 3,5 blocs de rayon
            new Fx.Part(Material.RED_CONCRETE, 0, 0.03, 0, 6.6, 0.04, 2.3), new Fx.Part(Material.RED_CONCRETE, 0, 0.035, 0, 5.4, 0.04, 4.4),
            new Fx.Part(Material.RED_CONCRETE, 0, 0.04, 0, 4.4, 0.04, 5.4), new Fx.Part(Material.RED_CONCRETE, 0, 0.045, 0, 2.3, 0.04, 6.6),
            new Fx.Part(Material.RED_STAINED_GLASS, 0, 0.1, 0, 5.0, 0.05, 5.0), new Fx.Part(Material.RED_NETHER_BRICKS, 0, 0.07, 0, 2.2, 0.06, 2.2));
    private static final List<Fx.Part> PLAGUE = List.of( // caillot hérissé qui grossit sur le champion infecté
            new Fx.Part(Material.NETHER_WART_BLOCK, 0, 0, 0, 0.7, 0.7, 0.7, 0.78), new Fx.Part(Material.REDSTONE_BLOCK, 0, 0, 0, 0.55, 0.8, 0.55),
            new Fx.Part(Material.RED_NETHER_BRICKS, 0, 0.65, 0, 0.14, 0.6, 0.14), new Fx.Part(Material.RED_NETHER_BRICKS, 0, -0.65, 0, 0.14, 0.6, 0.14),
            new Fx.Part(Material.RED_NETHER_BRICKS, 0.65, 0, 0, 0.6, 0.14, 0.14), new Fx.Part(Material.RED_NETHER_BRICKS, -0.65, 0, 0, 0.6, 0.14, 0.14),
            new Fx.Part(Material.RED_NETHER_BRICKS, 0, 0, 0.65, 0.14, 0.14, 0.6), new Fx.Part(Material.RED_NETHER_BRICKS, 0, 0, -0.65, 0.14, 0.14, 0.6));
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
            if (surgeTicks++ % 2 == 0 && !inPool()) Fx.orbit(c, Material.REDSTONE, 4, 0.95, 10);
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
        surgeTicks = 0;
        Fx.rise(c, Material.REDSTONE_BLOCK, 10);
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
            // Le sang est arraché à la cible et coule vers Vladimir
            Fx.link(target, c, strong ? Material.REDSTONE_BLOCK : Material.RED_STAINED_GLASS, strong ? 0.4 : 0.22, strong ? 12 : 8);
            Kit.homingFrom(c, target.getLocation().add(0, 1, 0), c, 14, strong ? Material.REDSTONE_BLOCK : Material.REDSTONE, () -> Fx.rise(c, Material.RED_STAINED_GLASS, strong ? 10 : 5));
            Fx.cut(target, Material.RED_STAINED_GLASS, strong ? 4 : 2);
            if (strong) Fx.explode(target.getLocation(), 1.5, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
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
            Fx.model(c.getLocation(), 0, 1, 41, POOL).ride(c, 1, 40);
            Fx.ringOn(c, 3.5, Material.REDSTONE_BLOCK, 40);
            Fx.scatter(c.getLocation(), 2.5, Material.REDSTONE_BLOCK, 12);
            Kit.aura(c, 3.5, 40, 10, null, hit -> {
                Fx.rise(c, Material.RED_STAINED_GLASS, 6); // bulles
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
                // Le sang s'amasse autour de lui : plus de gouttes et plus large à mesure de la charge
                Fx.orbit(c, Material.REDSTONE, 4 + 2 * Math.min(i, 4), 0.8 + Math.min(i, 4) * 0.2, 6);
                if (i == 4) Kit.ring(c.getLocation(), 6, Material.RED_STAINED_GLASS, 10); // pleine charge
            }, done -> { release(c, s); triggerCooldown(c, s); }); // interrompu ou fini : les vagues partent
            Kit.sound(c, Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_INSIDE, 1f, 0.6f);
        }
        private void release(Player c, ChampionStats s) {
            if (charge != null) { charge.cancel(); charge = null; }
            if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
            double k = Math.min(1, (System.currentTimeMillis() - startedAt) / 1000.0);
            double dmg = min(s) + (max(s) - min(s)) * k;
            double slow = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            // Quinze traits de sang jusqu'à 6 blocs, à 40 blocs/s
            for (int i = 0; i < 15; i++) {
                double a = 2 * Math.PI * i / 15;
                Fx.thrust(c.getLocation().add(0, 0.9, 0), new Vector(Math.cos(a), 0, Math.sin(a)), 6, 0.45, i % 2 == 0 ? Material.REDSTONE_BLOCK : Material.RED_STAINED_GLASS);
            }
            Kit.ring(c.getLocation(), 6, Material.RED_STAINED_GLASS, 8);
            Kit.sound(c, Sound.ENTITY_PLAYER_SPLASH, 1f, 0.7f);
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 6))
                Kit.later((int) Math.round(Kit.flatDistance(c.getLocation(), e.getLocation()) / 2), () -> {
                    if (!Kit.hasChampion(c) || !Kit.isEnemy(c, e)) return;
                    Kit.magic(c, e, dmg);
                    Fx.cut(e, Material.RED_STAINED_GLASS, 1);
                    if (k >= 1) Kit.slow(e, slow, 10);
                });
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
            Fx.explode(at, 3.75, Material.RED_STAINED_GLASS, Material.NETHER_WART_BLOCK);
            Fx.disc(at, 3.75, Material.RED_STAINED_GLASS, 14);
            Kit.sound(c, Sound.ENTITY_WITHER_AMBIENT, 0.7f, 1.4f);
            for (LivingEntity e : hit) {
                // Un champion subit 10 % de dégâts en plus de toutes les sources
                ChampionStats victim = e instanceof Player p && Kit.hasChampion(p) ? Kit.stats(p) : null;
                if (victim != null) victim.addPercentDamageReduction(-0.10); else infected.add(e.getUniqueId());
                if (e instanceof Player p) infect(p);
                else Fx.itemOn(e, Material.NETHER_WART, 2.2, 0.6, 80);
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
                    if (Kit.isChampion(e)) {
                        Fx.explode(e.getLocation(), 1.6, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
                        Kit.homingFrom(c, e.getLocation().add(0, 1, 0), c, 20, Material.REDSTONE_BLOCK, null); // le sang revient à Vladimir
                    } else Kit.impact(e, Material.REDSTONE_BLOCK);
                }
                if (champions == 0) return;
                double heal = dmg * (1 + 0.40 * (champions - 1));
                Kit.later(8, () -> { Kit.heal(c, c, heal); if (Kit.alive(c)) Fx.rise(c, Material.REDSTONE_BLOCK, 12); });
            });
        }
        /** Le caillot suit la victime et grossit pendant les 4 s d'incubation. */
        private void infect(Player p) {
            Fx.Model clot = Fx.model(p.getLocation().add(0, 2.9, 0), 0, 0.25, 82, PLAGUE);
            Kit.repeat(0, 1, 80, i -> {
                if (!clot.alive()) return;
                if (!Kit.alive(p) || Stealth.is(p) || i == 79) { clot.remove(); return; }
                clot.move(p.getLocation().add(0, 2.9, 0));
                if (i % 4 == 0) clot.pose(i * 6, 0, 0.25 + 0.6 * i / 80.0 + (i % 8 == 0 ? 0.08 : 0), 4); // il palpite
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Infecte une zone : les ennemis subissent 10%% de dégâts en plus pendant 4 s, puis %.0f dégâts magiques. Soigne %.0f PV pour le premier champion touché, 40%% de plus par champion suivant.", dmg(s), dmg(s));
        }
    }
}
