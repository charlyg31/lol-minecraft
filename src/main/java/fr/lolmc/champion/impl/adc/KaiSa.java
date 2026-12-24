package fr.lolmc.champion.impl.adc;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Kai'Sa, valeurs du wiki LoL. */
public final class KaiSa extends BaseChampion {

    // Seconde peau : plasma (5 cumuls, 4 s) et évolutions
    private final Stacks plasma = new Stacks(5, 4000);
    private final Map<UUID, Long> plasmaAt = new HashMap<>();
    private final Set<UUID> held = new HashSet<>(); // ennemis déjà immobilisés au dernier passage
    private boolean evolvedQ, evolvedW, evolvedE;
    private double superchargeAS = 0;

    public KaiSa() {
        super("kaisa", "Kai'Sa", ChampionRole.ADC,
                new ChampionStats(640, 59, 0, 25, 33, 0.644, 0, 335, 6.5, 4));
        getStats().setGrowthStats(102, 2.6, 4.2, 1.1, 0.018, 0.55);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(4, ResourceSystem.ResourceType.MANA, 345, 40, 8.2, 0.7);
    }

    private void applyPlasma(Player c, LivingEntity t, int n) {
        double ap = getStats().getFinalAP();
        for (int i = 0; i < n && Kit.alive(t); i++) {
            int before = plasma.get(t);
            Kit.magic(c, t, Kit.byLevel(c, 4, 30) + before * Kit.byLevel(c, 1, 8) + (0.12 + 0.03 * before) * ap);
            plasmaAt.put(t.getUniqueId(), System.currentTimeMillis());
            if (before < 4) { plasma.add(t); continue; }
            plasma.consume(t);
            if (!Kit.alive(t)) return;
            double burst = Kit.missingHp(t) * (0.15 + 0.0006 * ap);
            Kit.magic(c, t, Kit.isMonster(t) ? Math.min(400, burst) : burst);
            Kit.burst(t.getLocation(), Material.PURPLE_STAINED_GLASS, 0.8);
            Kit.sound(c, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 0.8f, 0.6f);
        }
    }

    @Override public void onTick(Player c) {
        ChampionStats s = getStats();
        // Évolutions, perdues si la condition n'est plus remplie
        boolean q = s.getBonusAD() >= Kit.byLevel(c, 100, 56), w = s.getFinalAP() >= 100,
                e = s.getBonusAttackSpeedRatio() - s.growthAt(0.018) - superchargeAS >= Kit.byLevel(c, 1.0, 0.7);
        if (q && !evolvedQ || w && !evolvedW || e && !evolvedE) {
            Kit.msg(c, "🧬 Un sort de Kai'Sa a évolué !", NamedTextColor.LIGHT_PURPLE);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 0.7f);
        }
        evolvedQ = q; evolvedW = w; evolvedE = e;
        // Un allié immobilise un champion : un cumul de plasma
        for (Player p : Kit.enemyChampions(c, c.getLocation(), 30)) {
            if (!Kit.alive(p) || !Kit.immobilized(p)) { held.remove(p.getUniqueId()); continue; }
            if (held.add(p.getUniqueId())) applyPlasma(c, p, 1);
        }
    }

    class AA extends BasicAttackAbility {
        AA() { super("kaisa", Material.AMETHYST_SHARD, 6.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            applyPlasma(c, t, 1);
            BaseAbility e = getAbility(3);
            if (e != null && e.isOnCooldown(c)) e.reduceCooldown(c, 0.5);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_kaisa", "Pluie d'Icathia", Material.FIREWORK_ROCKET, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 6, 0, DamageType.PHYSICAL);
            resourceCost = 55;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 35, 50, 65, 80, 95) + 0.55 * s.getBonusAD() + 0.15 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int missiles = evolvedQ ? 12 : 6;
            List<LivingEntity> targets = Kit.enemies(c, c.getLocation(), 6.65);
            targets.removeIf(e -> e instanceof Player p && !c.canSee(p));
            if (targets.isEmpty()) { cancelCast(); Kit.msg(c, "Aucun ennemi à portée", NamedTextColor.GRAY); return; }
            Map<UUID, Integer> hits = new HashMap<>();
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.8f);
            Kit.repeat(4, 1, missiles, i -> {
                if (!Kit.alive(c)) return;
                LivingEntity e = targets.get(i % targets.size()); // réparties à tour de rôle
                if (!Kit.alive(e)) return;
                Kit.homing(c, e, 20, Material.PURPLE_STAINED_GLASS, () -> {
                    if (!Kit.isEnemy(c, e)) return;
                    boolean first = hits.merge(e.getUniqueId(), 1, Integer::sum) == 1;
                    double k = Kit.isMinion(e) ? (Kit.hpRatio(e) < 0.35 ? 2 : 1) : first ? 1 : 0.25;
                    Kit.phys(c, e, dmg * k);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Missiles répartis sur les ennemis proches (6, ou 12 une fois évolué) : %.0f dégâts physiques chacun, 25%% pour les suivants sur la même cible. Évolue avec assez de dégâts d'attaque bonus (100 à 56 selon le niveau).", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_kaisa", "Rayon du Néant", Material.END_ROD, AbilitySlot.W,
                    new double[]{20, 18.5, 17, 15.5, 14}, 30, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{55, 60, 65, 70, 75};
            previewLine(30, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 55, 80, 105, 130) + 1.30 * s.getFinalAD() + 0.45 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            boolean evolved = evolvedW;
            Kit.slow(c, 0.95, 8);
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.7f, 1.8f);
                Kit.shot(c, 30, 1, 17.5, false, Material.END_ROD, e -> {
                    Kit.reveal(c, e, 40);
                    applyPlasma(c, e, evolved ? 3 : 2);
                    Kit.magic(c, e, dmg);
                    if (evolved && Kit.isChampion(e)) reduceCooldown(c, getCurrentCooldown(s) * 0.75);
                }, null);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tir à très longue portée : %.0f dégâts magiques au premier ennemi, 2 cumuls de plasma et révélé. Évolué (100 de puissance) : 3 cumuls et 75%% de recharge rendue contre un champion.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_kaisa", "Surpresseur", Material.SUGAR, AbilitySlot.E,
                    new double[]{16, 14.5, 13, 11.5, 10}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 30;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double bonus = Math.clamp(s.getBonusAttackSpeedRatio(), 0, 1);
            int charge = (int) Math.round(24 - 12 * bonus); // 1,2 s à 0,6 s selon la vitesse d'attaque
            double as = Kit.at(getLevel(), 0.40, 0.50, 0.60, 0.70, 0.80);
            Kit.speed(c, Kit.at(getLevel(), 0.55, 0.60, 0.65, 0.70, 0.75) * (1 + bonus), charge);
            Kit.disarm(c, charge);
            if (evolvedE) Stealth.invisible(c, 10);
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.8f);
            Kit.later(charge, () -> {
                if (!Kit.alive(c)) return;
                Kit.buff(80, () -> { s.addBonusAttackSpeed(as); superchargeAS += as; },
                        () -> { s.addBonusAttackSpeed(-as); superchargeAS -= as; });
                Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 0.8f, 1.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se charge en courant (+%.0f%% de vitesse au moins, sans pouvoir attaquer), puis +%.0f%% de vitesse d'attaque pendant 4 s. Chaque attaque réduit la recharge de 0,5 s. Évolué : invisible 0,5 s.",
                    Kit.at(getLevel(), 55, 60, 65, 70, 75), Kit.at(getLevel(), 40, 50, 60, 70, 80));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_kaisa", "Instinct meurtrier", Material.DRAGON_BREATH, AbilitySlot.R,
                    new double[]{130, 100, 70}, 20, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double shield(ChampionStats s) {
            return Kit.at(getLevel(), 100, 150, 200) + Kit.at(getLevel(), 0.90, 1.35, 1.80) * s.getFinalAD() + 1.20 * s.getFinalAP();
        }
        private boolean hasPlasma(Player p) { return System.currentTimeMillis() - plasmaAt.getOrDefault(p.getUniqueId(), 0L) <= 4000; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double range = Kit.at(getLevel(), 20, 25, 30);
            Player target = Kit.aimedChampion(c, range);
            if (target == null || !hasPlasma(target)) {
                target = null;
                for (Player p : Kit.enemyChampions(c, c.getLocation(), range))
                    if (Kit.alive(p) && c.canSee(p) && hasPlasma(p) && (target == null
                            || p.getLocation().distanceSquared(c.getLocation()) < target.getLocation().distanceSquared(c.getLocation()))) target = p;
            }
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion marqué de plasma à portée", NamedTextColor.GRAY); return; }
            // Point visé s'il est à moins de 5,25 blocs de la cible, sinon juste devant elle
            Location aim = Kit.ground(c, range), at = target.getLocation();
            Location dest = Kit.flatDistance(aim, at) <= 5.25 ? aim : at.clone().subtract(Kit.toward(c.getLocation(), at).multiply(4.5));
            dest.setY(at.getY());
            double v = shield(s) * (1 + s.getHealShieldPower());
            boolean[] on = {true};
            s.addShield(v);
            Runnable drop = () -> { if (on[0]) { on[0] = false; s.addShield(-v); } };
            Kit.later(40, drop);
            Runnable land = () -> {
                drop.run(); // le bouclier est renouvelé à l'arrivée
                Kit.shield(c, c, shield(s), 40);
                LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            };
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 1.5f);
            // Elle vole au-dessus du relief : téléportation si un mur barre la route
            if (Kit.wallAhead(c.getLocation(), Kit.toward(c.getLocation(), dest), Kit.flatDistance(c.getLocation(), dest))
                    && Kit.blinkTo(c, dest)) land.run();
            else Kit.dash(c, dest, 38, land);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fonce près d'un champion marqué de plasma (%.0f blocs) et gagne un bouclier de %.0f PV pendant 2 s, renouvelé à l'arrivée.", Kit.at(getLevel(), 20, 25, 30), shield(s));
        }
    }
}
