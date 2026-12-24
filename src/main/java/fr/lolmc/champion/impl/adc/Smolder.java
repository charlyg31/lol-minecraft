package fr.lolmc.champion.impl.adc;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Smolder, valeurs du wiki LoL. */
public final class Smolder extends BaseChampion {

    // Dragon en herbe : cumuls permanents, dégâts magiques bonus et paliers 25 / 125 / 225 du premier sort
    private int practice = 0;
    // Vol de Flap, flap, flap !
    private boolean flying = false, couldFly = false;
    private float flySpeed = 0.1f;

    public Smolder() {
        super("smolder", "Smolder", ChampionRole.ADC,
                new ChampionStats(575, 58, 0, 24, 33, 0.638, 0, 330, 5.5, 3.75));
        getStats().setGrowthStats(100, 2.3, 4, 1.1, 0.04, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("smolder", Material.FIRE_CHARGE, 6.8, BaseAbility.DamageType.PHYSICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.75, ResourceSystem.ResourceType.MANA, 300, 40, 8.5, 0.7);
    }

    private void learn(Player c, int n) {
        int before = practice;
        practice += n;
        for (int tier : new int[]{25, 125, 225})
            if (before < tier && practice >= tier) {
                Kit.msg(c, "🐉 Dragon en herbe : palier " + tier + " atteint !", NamedTextColor.GOLD);
                Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 1.8f);
            }
    }
    private double crit() { return Math.min(1, getStats().getFinalCritChance()); }

    @Override public void onAbilityCast(Player self, int slot) { if (slot != 3) land(self); }
    @Override public void onDeath(Player self, Player killer) { land(self); }

    /** Fin du vol : remet les réglages de vol d'avant, une seule fois. */
    private void land(Player c) {
        if (!flying) return;
        flying = false;
        c.setFlySpeed(flySpeed);
        if (c.getGameMode() == GameMode.SPECTATOR || c.getGameMode() == GameMode.CREATIVE) return;
        c.setFlying(false);
        c.setAllowFlight(couldFly);
        c.setFallDistance(0);
    }

    class Q extends BaseAbility {
        Q() {
            super("q_smolder", "Boule de feu draconique", Material.FIRE_CHARGE, AbilitySlot.Q,
                    new double[]{5.5, 5, 4.5, 4, 3.5}, 6.15, 0, DamageType.MIXED);
            resourceCost = 25;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 70, 80, 90, 100) + 1.30 * s.getBonusAD(); }
        private double bonus() { return practice * (0.25 + 0.35 * crit()); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, getAutoAttackRange() - 0.65);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible à portée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s), bonus = bonus();
            int stacks = practice;
            Kit.later(5, () -> {
                if (!Kit.alive(c) || !Kit.alive(target)) return;
                Vector dir = Kit.toward(c.getLocation(), target.getLocation());
                Kit.homing(c, target, 18, Material.FIRE_CHARGE, () -> land(c, s, target, dir, dmg, bonus, stacks));
                Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 0.8f, 1.4f);
            });
        }
        private void land(Player c, ChampionStats s, LivingEntity target, Vector dir, double dmg, double bonus, int stacks) {
            Location at = target.getLocation().clone();
            hit(c, s, target, dmg, bonus, stacks);
            if (Kit.isChampion(target)) learn(c, 1);
            if (stacks < 25) return;
            // 25 cumuls : l'impact explose
            for (var e : Kit.enemies(c, at, 2.85)) if (!e.equals(target)) hit(c, s, e, dmg, bonus, stacks);
            Kit.burst(at, Material.ORANGE_STAINED_GLASS, 2.5);
            if (stacks < 125) return;
            // 125 cumuls : éclats en éventail derrière la cible, 50 % des dégâts
            int bolts = (int) Math.ceil(2 + 0.8 * stacks / 100);
            Set<UUID> once = new HashSet<>();
            once.add(target.getUniqueId());
            for (int i = 0; i < bolts; i++) {
                Vector d = dir.clone().rotateAroundY(Math.toRadians(15 * (i - (bolts - 1) / 2.0)));
                Kit.shotFrom(c, at.clone().add(0, 1, 0), d, 5, 0.4, 9, true, Material.FIRE_CHARGE, e -> !once.contains(e.getUniqueId()),
                        e -> { if (once.add(e.getUniqueId())) hit(c, s, e, dmg * 0.5, bonus * 0.5, stacks); }, null);
            }
        }
        private void hit(Player c, ChampionStats s, LivingEntity e, double dmg, double bonus, int stacks) {
            double before = Kit.hp(e);
            Kit.phys(c, e, dmg);
            if (bonus > 0 && Kit.alive(e)) Kit.magic(c, e, bonus);
            getHPSystem().heal(0.5 * s.getFinalLifeSteal() * Math.max(0, before - Kit.hp(e))); // vol de vie à 50 %
            boolean unit = !Kit.isChampion(e);
            if (unit && (!Kit.alive(e) || Kit.hp(e) <= 0)) { learn(c, 1); Kit.resource(c, 15); return; }
            if (stacks >= 225) burn(c, s, e, stacks, unit);
        }
        /** 225 cumuls : brûlure de 3 s en dégâts bruts, exécute les champions sous 6,5 % de PV. */
        private void burn(Player c, ChampionStats s, LivingEntity e, int stacks, boolean unit) {
            double total = Kit.maxHp(e) * (0.025 * s.getBonusAD() + 0.005 * stacks) / 100;
            double tick = (Kit.isMonster(e) ? Math.min(300, total) : total) / 6;
            boolean[] over = {false};
            Kit.repeat(1, 10, 7, i -> {
                if (over[0] || !Kit.isEnemy(c, e) || !Kit.alive(e)) return;
                if (i > 0) Kit.pure(c, e, tick);
                if (!unit && Kit.hp(e) > 0 && Kit.hpRatio(e) < 0.065) { over[0] = true; Kit.pure(c, e, Kit.hp(e) + Kit.maxHp(e)); }
                else if (unit && Kit.hp(e) <= 0) { over[0] = true; learn(c, 1); Kit.resource(c, 15); }
                Kit.impact(e, Material.ORANGE_STAINED_GLASS);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boule de feu : %.0f dégâts physiques + %.0f magiques (%d cumuls). 25 : explosion ; 125 : éclats derrière la cible ; 225 : brûlure et exécution sous 6,5%% de PV. Tuer donne un cumul et 15 mana.",
                    dmg(s), bonus(), practice);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_smolder", "Atchoum !", Material.MAGMA_CREAM, AbilitySlot.W,
                    new double[]{14, 13, 12, 11, 10}, 15, 0, DamageType.MIXED);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(15, 1.15);
        }
        private double glob(ChampionStats s) { return Kit.at(getLevel(), 60, 70, 80, 90, 100) + 0.60 * s.getBonusAD(); }
        private double blast(ChampionStats s) { return Kit.at(getLevel(), 25, 50, 75, 100, 125) + 0.50 * s.getBonusAD() + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double glob = glob(s), blast = blast(s), bonus = 0.55 * practice;
            Kit.later(7, () -> {
                if (!Kit.alive(c)) return;
                Map<UUID, Integer> blasted = new HashMap<>();
                Kit.shot(c, 15, 0.58, 20, true, Material.MAGMA_BLOCK, e -> {
                    Kit.phys(c, e, glob);
                    if (bonus > 0) Kit.magic(c, e, bonus);
                    Kit.slow(e, 0.35, 30);
                    if (!Kit.isChampion(e)) return;
                    learn(c, 1);
                    Location at = e.getLocation();
                    for (var o : Kit.enemies(c, at, 3.85)) // chaque explosion suivante sur la même cible : 75 % de la précédente
                        Kit.phys(c, o, blast * Math.pow(0.75, blasted.merge(o.getUniqueId(), 1, Integer::sum) - 1));
                    Kit.burst(at, Material.ORANGE_STAINED_GLASS, 3.5);
                    at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.5f);
                }, null);
                Kit.sound(c, Sound.ENTITY_PANDA_SNEEZE, 1.5f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boule de flammes : %.0f dégâts physiques + %.0f magiques et ralentissement de 35%%. Explose sur les champions : +%.0f dégâts physiques autour.",
                    glob(s), 0.55 * practice, blast(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_smolder", "Flap, flap, flap !", Material.ELYTRA, AbilitySlot.E,
                    new double[]{24, 22, 20, 18, 16}, 7, 0, DamageType.MIXED);
            resourceCost = 65;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 10, 15, 20, 25, 30) + 0.30 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), bonus = practice * (0.08 + 0.06 * crit());
            int bolts = 5 + practice / 100;
            if (!flying) { flying = true; couldFly = c.getAllowFlight(); flySpeed = c.getFlySpeed(); }
            c.setVelocity(new Vector(0, 0.55, 0));
            c.setAllowFlight(true);
            c.setFlying(true);
            c.setFlySpeed((float) Math.min(0.12, 0.07 * s.getFinalMovementSpeed() / 345));
            Kit.speed(c, 0.75, 25);
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 1.6f);
            boolean[] learned = {false};
            int[] shot = {0};
            Kit.repeat(1, 1, 25, i -> {
                if (!flying) return;
                if (!Kit.alive(c) || Kit.immobilized(c) || i == 24) { Smolder.this.land(c); return; }
                while (shot[0] < bolts && shot[0] * 24 <= i * bolts) { // tirs répartis sur le vol
                    shot[0]++;
                    LivingEntity e = prey(c);
                    if (e == null) continue;
                    Kit.homing(c, e, 18, Material.BLAZE_POWDER, () -> {
                        Kit.phys(c, e, dmg);
                        if (bonus > 0) Kit.magic(c, e, bonus);
                        if (!learned[0] && Kit.isChampion(e)) { learned[0] = true; learn(c, 1); }
                    });
                }
            });
        }
        /** Ennemi visible le plus blessé, champions d'abord. */
        private LivingEntity prey(Player c) {
            LivingEntity best = null;
            double bestScore = Double.MAX_VALUE;
            for (var e : Kit.enemies(c, c.getLocation(), 7.65)) {
                if (!c.canSee(e)) continue;
                double score = Kit.hp(e) + (Kit.isChampion(e) ? 0 : 1e6);
                if (score < bestScore) { bestScore = score; best = e; }
            }
            return best;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vole pendant 1,25 s et tire %d flammes : %.0f dégâts physiques + %.0f magiques chacune, champions d'abord. Lancer un autre sort interrompt le vol.",
                    5 + practice / 100, dmg(s), practice * (0.08 + 0.06 * crit()));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_smolder", "MAMAAAN !", Material.DRAGON_HEAD, AbilitySlot.R,
                    new double[]{120, 110, 100}, 42.5, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(20, 6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + s.getBonusAD() + s.getFinalAP(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 100, 175, 250) + 0.75 * (s.getBonusAD() + s.getFinalAP()); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), heal = heal(s);
            Vector dir = Kit.facing(c), side = new Vector(-dir.getZ(), 0, dir.getX());
            Location from = c.getLocation().subtract(dir.clone().multiply(6)); // elle arrive de derrière lui
            Kit.slow(c, 0.95, 8);
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_GROWL, 1.5f, 1.2f);
            Set<UUID> hit = new HashSet<>();
            boolean[] healed = {false};
            Kit.repeat(15, 1, 50, i -> { // 17 blocs/s sur 42,5 blocs
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Location front = from.clone().add(dir.clone().multiply((i + 1) * 0.85));
                for (var e : Kit.enemies(c, front, 5)) {
                    Vector to = e.getLocation().toVector().subtract(front.toVector()).setY(0);
                    double lateral = Math.abs(to.dot(side));
                    if (Math.abs(to.dot(dir)) > 1.2 || lateral > 3 || !hit.add(e.getUniqueId())) continue;
                    boolean center = lateral <= 1.1;
                    Kit.phys(c, e, dmg * (center ? 1.5 : 1) * (Kit.isChampion(e) ? 1 : 0.5));
                    if (center) Kit.slow(e, 0.40, 40);
                }
                if (!healed[0] && Kit.alive(c) && Kit.flatDistance(front, c.getLocation()) <= 3) { healed[0] = true; Kit.heal(c, c, heal); }
                if (i % 2 == 0) {
                    Kit.beam(front.clone().add(side.clone().multiply(-3)).add(0, 0.5, 0), side, 6, Material.ORANGE_STAINED_GLASS, 6);
                    Kit.beam(front.clone().add(side.clone().multiply(-1.1)).add(0, 1, 0), side, 2.2, Material.RED_STAINED_GLASS, 6);
                }
                if (i % 12 == 0) front.getWorld().playSound(front, Sound.ENTITY_ENDER_DRAGON_FLAP, 1.5f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Maman souffle ses flammes sur une longue ligne : %.0f dégâts physiques, %.0f au centre avec un ralentissement de 40%%. Rend %.0f PV à Smolder s'il est dedans.",
                    dmg(s), 1.5 * dmg(s), heal(s));
        }
    }
}
