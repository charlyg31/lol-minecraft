package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Gragas, valeurs du wiki LoL. */
public final class Gragas extends BaseChampion {

    // Passif Tournée : lancer un sort rend 5,5 % des PV max
    private long happyAt = 0;
    // Rage d'ivrogne : réduction des dégâts, et portée bonus de l'attaque armée
    private long guardUntil = 0;
    private double guard = 0;
    private boolean longArm = false;
    private final List<Display> keg = new ArrayList<>(); // tonnelet affiché tant que l'attaque est armée

    private static final Material BEER = Material.ORANGE_STAINED_GLASS;
    /** Tonneau couché, cerclé de fer. */
    private static final List<Fx.Part> CASK = List.of(
            new Fx.Part(Material.BARREL, 0, 0.45, 0, 0.8, 0.8, 1.1), new Fx.Part(Material.STRIPPED_SPRUCE_WOOD, 0, 0.45, 0, 0.95, 0.95, 0.7),
            new Fx.Part(Material.IRON_BLOCK, 0, 0.45, 0.38, 1.0, 1.0, 0.1), new Fx.Part(Material.IRON_BLOCK, 0, 0.45, -0.38, 1.0, 1.0, 0.1),
            new Fx.Part(Material.GOLD_BLOCK, 0, 0.5, 0.62, 0.16, 0.16, 0.2), new Fx.Part(Material.HONEY_BLOCK, 0, 0.95, 0, 0.4, 0.12, 0.4));

    public Gragas() {
        super("gragas", "Gragas", ChampionRole.JUNGLE,
                new ChampionStats(640, 64, 0, 38, 32, 0.675, 0, 330, 1.25, 5.5));
        getStats().setGrowthStats(115, 3.5, 5, 2.05, 0.0205, 0.5);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("gragas", Material.BARREL, 2.55, BaseAbility.DamageType.PHYSICAL));
        setAbility(1, new Q()); setAbility(2, new W());
        setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 400, 47, 6, 0.8);
    }

    @Override public void onAbilityCast(Player self, int slot) {
        long now = System.currentTimeMillis();
        if (now < happyAt) return;
        happyAt = now + (long) (1000 * Kit.byStep(self, new int[]{6, 11, 16}, 12, 10, 8, 6));
        Kit.heal(self, self, 0.055 * getStats().getFinalMaxHP());
        Fx.rise(self, Material.LIME_STAINED_GLASS, 7);
    }

    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        return System.currentTimeMillis() < guardUntil ? 1 - guard : 1;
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
    private void setLongArm(boolean on) {
        if (!on) Fx.clear(keg);
        if (longArm == on) return;
        longArm = on;
        setAutoAttackRange(getAutoAttackRange() + (on ? 0.5 : -0.5));
    }

    class Q extends BaseAbility {
        private Location at;
        private Fx.Model cask;
        private boolean active, flying, early;
        private long thrownAt, landedAt;
        private int castId;
        Q() {
            super("q_gragas", "Fût roulant", Material.BARREL, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 8.5, 2.5, DamageType.MAGICAL);
            resourceCost = 80;
            previewCircle(8.5, 2.5);
        }
        private double min(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.80 * s.getFinalAP(); }
        private double slow() { return Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (active) { if (flying) early = true; else explode(c, s); return; } // relance : explosion
            active = true; flying = true; early = false;
            thrownAt = System.currentTimeMillis();
            overrideCost(0);
            int id = ++castId;
            at = Kit.ground(c, 8.5);
            int travel = 5 + (int) Math.round(Kit.flatDistance(c.getLocation(), at) / 10 * 20);
            Kit.ring(at, 2.5, BEER, travel);
            Location spot = at;
            Fx.Model b = cask = Fx.model(c.getEyeLocation(), 0, 0.9, travel + 85, CASK);
            lob(b, c.getEyeLocation(), spot, 1.8, 0.9, travel);
            Kit.sound(c, Sound.BLOCK_BARREL_OPEN, 1f, 0.7f);
            Kit.later(travel, () -> {
                flying = false;
                landedAt = System.currentTimeMillis();
                if (early || !c.isOnline()) { explode(c, s); return; }
                // Il gonfle pendant les 2 s de fermentation ; le cercle passe au rouge quand il est à point
                Kit.repeat(0, 10, 8, i -> {
                    if (!active || id != castId) return;
                    Kit.ring(spot, 2.5, i < 4 ? BEER : Material.RED_STAINED_GLASS, 11);
                    b.pose(0, i % 2 == 0 ? 7 : -7, 0.9 + 0.12 * Math.min(4, i + 1), 9);
                });
                Kit.later(80, () -> { if (active && id == castId) explode(c, s); });
            });
        }
        private void explode(Player c, ChampionStats s) {
            active = false;
            if (cask != null) { cask.remove(); cask = null; }
            clearCostOverride();
            if (!c.isOnline() || !Kit.hasChampion(c)) return;
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - thrownAt) / 1000.0); // la recharge court depuis le lancer
            // Fermentation : jusqu'à 150 % après 2 s au sol
            double ferment = 1 + 0.5 * Math.min(1, (System.currentTimeMillis() - landedAt) / 2000.0);
            for (var e : Kit.enemies(c, at, 2.5)) {
                Kit.magic(c, e, min(s) * ferment * (Kit.isMinion(e) ? 0.70 : 1));
                Kit.slow(e, slow() * ferment, 40);
            }
            Fx.explode(at, 2.5, ferment >= 1.5 ? Material.RED_STAINED_GLASS : BEER, Material.BARREL);
            at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance un tonneau qui fermente 2 s et explose après 4 s ou à la relance : %.0f à %.0f dégâts magiques, ralentissement de %.0f à %.0f%% (2 s).",
                    min(s), 1.5 * min(s), 100 * slow(), 150 * slow());
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_gragas", "Rage d'ivrogne", Material.HONEY_BOTTLE, AbilitySlot.W,
                    new double[]{5, 5, 5, 5, 5}, 0, 2.5, DamageType.MAGICAL);
            resourceCost = 30;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 20, 50, 80, 110, 140) + 0.70 * s.getFinalAP(); }
        private double reduction(ChampionStats s) {
            return Math.min(0.9, Kit.at(getLevel(), 0.10, 0.14, 0.18, 0.22, 0.26) + 0.04 * s.getFinalAP() / 100);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), red = reduction(s);
            Kit.sound(c, Sound.ENTITY_GENERIC_DRINK, 1f, 0.7f);
            Kit.disarm(c, 15);
            List<Display> flask = Fx.itemOn(c, Material.HONEY_BOTTLE, 2.6, 0.9, 16);
            Kit.channel(c, 15, 5, false, null, done -> {
                Fx.clear(flask);
                if (!done) return;
                guard = red; guardUntil = System.currentTimeMillis() + 2500;
                Fx.rise(c, BEER, 8);
                Fx.ringOn(c, 0.9, BEER, 50); // durée de la réduction de dégâts
                setLongArm(true);
                Fx.clear(keg);
                keg.addAll(Fx.itemOn(c, Material.BARREL, 2.7, 0.7, 100));
                EmpoweredAttack.arm(c, 5000, (a, target, _) -> {
                    setLongArm(false);
                    var near = new java.util.LinkedHashSet<LivingEntity>(Kit.enemies(a, target.getLocation(), 2.5));
                    near.add(target);
                    for (var e : near) {
                        double part = 0.07 * Kit.maxHp(e);
                        if (Kit.isMonster(e)) part = Math.min(300, part);
                        Kit.magic(a, e, dmg + part);
                    }
                    Fx.explode(target.getLocation(), 2.5, BEER, Material.BARREL);
                    Kit.sound(a, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.7f);
                    return false;
                });
                Kit.later(104, () -> { if (!EmpoweredAttack.isArmed(c.getUniqueId())) setLongArm(false); });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boit 0,75 s : dégâts subis -%.0f%% pendant 2,5 s, puis la prochaine attaque inflige %.0f dégâts magiques + 7%% des PV max autour de la cible.",
                    100 * reduction(s), dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_gragas", "Coup de bidon", Material.LEATHER_CHESTPLATE, AbilitySlot.E,
                    new double[]{14, 13.5, 13, 12.5, 12}, 6, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewLine(6, 3.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 125, 170, 215, 260) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            var dir = Kit.facing(c);
            Kit.sound(c, Sound.ENTITY_HOGLIN_ANGRY, 1f, 0.7f);
            Fx.trail(c, BEER, 14);
            Kit.dashThrough(c, dir, 6, 9.1, 1.0, first -> {
                var hits = new java.util.LinkedHashSet<LivingEntity>(Kit.enemies(c, first.getLocation(), 1.8));
                hits.add(first);
                for (var e : hits) {
                    Kit.magic(c, e, dmg);
                    if (!Kit.alive(e)) continue;
                    Kit.push(e, dir, 0.8, 10, null);
                    Kit.stun(e, 20);
                }
                reduceCooldown(c, 0.40 * getRemainingCooldown(c));
                Fx.explode(first.getLocation(), 1.8, BEER, Material.HONEY_BLOCK);
                return true; // s'arrête sur le premier ennemi
            }, null);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fonce ventre en avant : le premier ennemi heurté et ses voisins subissent %.0f dégâts magiques et sont étourdis 1 s. Toucher réduit la recharge restante de 40%%.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_gragas", "Fût explosif", Material.TNT, AbilitySlot.R,
                    new double[]{100, 85, 70}, 10, 4, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(10, 4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 300, 400) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, 10);
            Kit.sound(c, Sound.ENTITY_TNT_PRIMED, 1f, 0.8f);
            Fx.Model b = Fx.model(c.getEyeLocation(), 0, 1.9, 16, CASK); // tonneau géant
            lob(b, c.getEyeLocation(), at, 3, 1.9, 15);
            Kit.blast(c, at, 4, 15, Material.RED_STAINED_GLASS, l -> {
                b.remove();
                Fx.sphere(at.clone().add(0, 0.8, 0), 2.6, BEER, 10);
                Fx.scatter(at, 5, Material.BARREL, 14);
                Fx.crack(at, new Vector(1, 0, 0), 4, Material.MAGMA_BLOCK, 14);
                Fx.crack(at, new Vector(-1, 0, 0.8), 4, Material.MAGMA_BLOCK, 14);
                Fx.crack(at, new Vector(-0.3, 0, -1), 4, Material.MAGMA_BLOCK, 14);
                Kit.reveal(c, at, 4, 20);
                for (var e : l) {
                    Kit.magic(c, e, dmg);
                    if (Kit.alive(e)) Kit.knockback(e, at, 9, 18);
                }
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance un fût qui explose : %.0f dégâts magiques et projette les ennemis à 9 blocs du centre.", dmg(s));
        }
    }
}
