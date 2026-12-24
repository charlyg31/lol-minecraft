package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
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
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Galio, valeurs du wiki LoL. */
public final class Galio extends BaseChampion {

    private long passiveAt = 0;           // Frappe colossale disponible à cet instant

    // W : bouclier magique passif, puis réduction des dégâts
    private double shieldGranted = 0, lastMagicShield = 0;
    private long lastHurt = 0, guardUntil = 0;
    private boolean charging = false;

    public Galio() {
        super("galio", "Galio", ChampionRole.MID,
                new ChampionStats(600, 59, 0, 24, 32, 0.625, 0, 340, 1.5, 8));
        getStats().setGrowthStats(126, 3.5, 4.7, 2.05, 0.015, 0.8);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 410, 40, 9.5, 0.7);
    }

    private double bonusHp() { return Math.max(0, hpSystem.getMaxHP() - (stats.getFinalMaxHP() - stats.getBonusHP())); }

    /** Un sort touche un champion ou un monstre épique : Frappe colossale 3 s plus tôt, une fois par lancer. */
    private void spellHit(LivingEntity t, boolean[] used) {
        if (used[0] || !Kit.isChampion(t) && !Kit.isEpic(t)) return;
        used[0] = true;
        passiveAt -= 3000;
    }

    /** Frappe colossale : remplace l'attaque par des dégâts magiques de zone. */
    private boolean colossal(Player c, LivingEntity t, double normal) {
        ChampionStats s = Kit.stats(c);
        passiveAt = System.currentTimeMillis() + 5000;
        double crit = s.getFinalAD() > 0 ? Math.max(1, normal / s.getFinalAD()) : 1;
        double dmg = (Kit.byLevel(c, 15, 115) + s.getFinalAD() + 0.40 * s.getFinalAP() + 0.60 * Math.max(0, s.getBonusMagicResistValue())) * crit;
        Kit.magic(c, t, dmg);
        for (var e : Kit.enemies(c, t.getLocation(), 2.5)) if (!e.equals(t)) Kit.magic(c, e, dmg);
        Kit.burst(t.getLocation(), Material.CHISELED_STONE_BRICKS, 2.5);
        Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND, 1f, 0.7f);
        return true;
    }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (now >= passiveAt && !EmpoweredAttack.isArmed(self.getUniqueId())) EmpoweredAttack.arm(self, 10_000, this::colossal);

        double magic = getStats().getMagicShield();
        if (magic < lastMagicShield - 0.01) lastHurt = now; // dégâts absorbés par le bouclier
        int rank = Kit.rank(self, 2);
        if (rank > 0 && now - lastHurt >= Kit.byStep(self, new int[]{7, 13}, 12, 10, 8) * 1000) {
            double full = passiveShield(rank);
            if (shieldGranted <= 0 || magic < shieldGranted - 0.5 || full > shieldGranted + 1) refreshShield(full);
        }
        lastMagicShield = getStats().getMagicShield();
    }
    private double passiveShield(int rank) { return Kit.at(rank, 0.08, 0.11, 0.14, 0.17, 0.20) * hpSystem.getMaxHP(); }
    private void refreshShield(double full) {
        if (shieldGranted > 0) getStats().addMagicShield(-shieldGranted);
        shieldGranted = full;
        getStats().addMagicShield(full);
        lastMagicShield = getStats().getMagicShield();
    }

    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) { lastHurt = System.currentTimeMillis(); }
    @Override public void onDeath(Player self, Player killer) {
        if (shieldGranted > 0) getStats().addMagicShield(-shieldGranted);
        shieldGranted = 0; charging = false; guardUntil = 0;
    }

    private double magicReduction() {
        ChampionStats s = getStats();
        return Math.min(0.90, Kit.at(Math.max(1, getLevelSystem().getAbilityRank(2)), 0.25, 0.30, 0.35, 0.40, 0.45)
                + 0.04 * s.getFinalAP() / 100 + 0.08 * Math.max(0, s.getBonusMagicResistValue()) / 100 + 0.01 * bonusHp() / 100);
    }
    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        if (!charging && System.currentTimeMillis() >= guardUntil) return 1;
        return 1 - (type == DamageUtil.Type.MAGICAL ? magicReduction() : magicReduction() / 2);
    }

    class AA extends BasicAttackAbility {
        AA() { super("galio", Material.STONE_BRICKS, 2.8, DamageType.PHYSICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_galio", "Vents de guerre", Material.WIND_CHARGE, AbilitySlot.Q,
                    new double[]{11, 10, 9, 8, 7}, 8.25, 1.5, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewCircle(8.25, 1.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 105, 140, 175, 210) + 0.70 * s.getFinalAP(); }
        private double pct(ChampionStats s) { return 0.02 + 0.01 * s.getFinalAP() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), pct = pct(s);
            Location from = c.getLocation(), to = Kit.ground(c, 8.25);
            double dist = Math.max(0.5, Kit.flatDistance(from, to));
            Vector path = to.toVector().subtract(from.toVector());
            Vector side = Kit.toward(from, to).rotateAroundY(Math.PI / 2);
            int steps = Math.max(3, (int) Math.round(dist / 14 * 20));
            Set<UUID> hit = new HashSet<>();
            boolean[] used = {false};
            // Deux bourrasques en arc, de chaque côté, qui se rejoignent au point visé
            Kit.repeat(5, 1, steps, i -> {
                double x = (i + 1) / (double) steps, bend = Math.sin(Math.PI * x) * Math.min(2.5, dist / 2);
                for (int sign = -1; sign <= 1; sign += 2) {
                    Location at = from.clone().add(path.clone().multiply(x)).add(side.clone().multiply(sign * bend));
                    if (i % 2 == 0) Kit.beam(at.clone().add(0, 0.8, 0), new Vector(0, 1, 0), 0.6, Material.WHITE_STAINED_GLASS, 4);
                    for (var e : Kit.enemies(c, at, 1.1)) if (hit.add(e.getUniqueId())) { Kit.magic(c, e, dmg); spellHit(e, used); }
                }
                if (i < steps - 1) return;
                Kit.zone(c, to, 1.5, 40, 10, Material.WHITE_STAINED_GLASS, l -> {
                    for (var e : l) {
                        double d = pct * Kit.maxHp(e);
                        Kit.magic(c, e, Kit.isMonster(e) ? Math.min(150, d) : d);
                        spellHit(e, used);
                    }
                });
            });
            Kit.sound(c, Sound.ENTITY_BREEZE_SHOOT, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Deux bourrasques : %.0f dégâts magiques, puis une tornade de 2 s qui inflige %.1f%% des PV max toutes les 0,5 s.", dmg(s), pct(s) * 100);
        }
    }

    class W extends BaseAbility {
        private int age = 0;
        private BukkitTask task;
        W() {
            super("w_galio", "Bouclier de Durand", Material.SHIELD, AbilitySlot.W,
                    new double[]{18, 17, 16, 15, 14}, 0, 3.5, DamageType.MAGICAL);
            resourceCost = 50;
        }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        private double min(ChampionStats s) { return Kit.at(getLevel(), 20, 30, 40, 50, 60) + 0.30 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charging) { // relance : provocation
                if (task != null) task.cancel();
                release(c, s);
                return;
            }
            charging = true; age = 0;
            deferCooldown(); overrideCost(0);
            Kit.slow(c, 0.15, 40);
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 0.6f);
            task = Kit.channel(c, 40, 1, false, i -> {
                age = i + 1;
                if (i % 5 == 0) Kit.ring(c.getLocation(), radius(), Material.GOLD_BLOCK, 6);
            }, done -> {
                if (done) release(c, s); else { charging = false; clearCostOverride(); }
                triggerCooldown(c, s);
            });
        }
        /** Charge complète après 1,25 s. */
        private double charge() { return Math.min(1, age / 25.0); }
        private double radius() { return 1.75 + 1.75 * charge(); }
        private void release(Player c, ChampionStats s) {
            charging = false;
            clearCostOverride();
            guardUntil = System.currentTimeMillis() + 2000;
            double f = charge(), dmg = min(s) * (1 + 2 * f);
            int taunt = (int) (10 + 20 * f);
            boolean[] used = {false};
            Kit.burst(c.getLocation(), Material.GOLD_BLOCK, radius());
            Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 0.8f, 0.7f);
            for (var e : Kit.enemyChampions(c, c.getLocation(), radius() + 0.65)) {
                Kit.magic(c, e, dmg);
                spellHit(e, used);
                Kit.taunt(e, c, taunt);
                Kit.slow(e, 0.80, taunt + 10); // vitesse réduite à presque rien pendant la provocation
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : bouclier magique de %.0f hors combat. Actif : dégâts magiques réduits de %.0f%% (physiques : moitié) ; relancer pour provoquer les champions proches 0,5 à 1,5 s et infliger %.0f à %.0f dégâts.",
                    passiveShield(getLevel()), magicReduction() * 100, min(s), 3 * min(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_galio", "Horion de la justice", Material.IRON_BLOCK, AbilitySlot.E,
                    new double[]{11, 10, 9, 8, 7}, 6.5, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewLine(6.5, 4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 135, 170, 205, 240) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            boolean[] used = {false};
            Kit.dash(c, c.getLocation().subtract(dir.clone().multiply(2.5)), 6.25, null); // recul d'élan
            Kit.later(9, () -> {
                if (!Kit.alive(c) || Kit.immobilized(c)) return;
                Kit.dashThrough(c, dir, 9, 23, 2, e -> {
                    boolean champion = Kit.isChampion(e);
                    Kit.magic(c, e, champion ? dmg : 0.80 * dmg);
                    Kit.knockup(e, 15);
                    Kit.reveal(c, e, 15);
                    spellHit(e, used);
                    return champion; // s'arrête sur le premier champion
                }, () -> Kit.burst(c.getLocation(), Material.STONE, 2));
                Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prend de l'élan puis se rue : %.0f dégâts magiques (80%% aux autres unités) et projette 0,75 s. S'arrête sur le premier champion.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_galio", "Entrée héroïque", Material.ELYTRA, AbilitySlot.R,
                    new double[]{180, 160, 140}, 55, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 150, 250, 350) + 0.70 * s.getFinalAP() + Math.max(0, s.getBonusMagicResistValue());
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAlly(c, Kit.at(getLevel(), 40, 47.5, 55));
            if (ally == null) { cancelCast(); Kit.msg(c, "Aucun allié visé à portée", NamedTextColor.GRAY); return; }
            Location land = ally.getLocation();
            double dmg = dmg(s), shield = passiveShield(Math.max(1, Kit.rank(c, 2)));
            Kit.repeat(0, 10, 5, i -> Kit.ring(land, 6.5, Material.GOLD_BLOCK, 12));
            for (Player a : Kit.allies(c, land, 6.5, false)) {
                ChampionStats as = Kit.stats(a);
                Kit.buff(100, () -> as.addMagicShield(shield), () -> as.addMagicShield(-shield));
            }
            refreshShield(shield);
            Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_3, 1f, 0.5f);
            // 1,25 s interruptible, puis intouchable jusqu'à l'atterrissage
            Kit.channel(c, 25, 25, true, null, done -> {
                if (!done) return;
                Kit.untargetable(c, 31);
                Kit.disarm(c, 31);
                Location air = c.getLocation();
                Kit.repeat(0, 1, 29, i -> {
                    if (!Kit.alive(c) || Kit.flatDistance(air, c.getLocation()) <= 0.2) return;
                    Location back = air.clone(); back.setYaw(c.getLocation().getYaw()); back.setPitch(c.getLocation().getPitch());
                    c.teleport(back);
                });
                Kit.later(30, () -> {
                    if (!Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(land.getWorld())) return;
                    Kit.blinkTo(c, land);
                    Kit.burst(land, Material.CHISELED_STONE_BRICKS, 6.5);
                    Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.6f);
                    boolean[] used = {false};
                    for (var e : Kit.enemies(c, land, 6.5)) {
                        Kit.magic(c, e, dmg);
                        spellHit(e, used);
                        Kit.knockback(e, land, 1, 4);
                        Kit.knockup(e, 15);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rejoint un allié visé (jusqu'à %.0f blocs) en 2,75 s : bouclier magique aux alliés autour de lui, puis %.0f dégâts magiques et projection de 0,75 s à l'atterrissage.",
                    Kit.at(getLevel(), 40, 47.5, 55), dmg(s));
        }
    }
}
