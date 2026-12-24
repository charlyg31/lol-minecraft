package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.item.ItemEffects;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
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

/** Kennen, valeurs du wiki LoL. */
public final class Kennen extends BaseChampion {

    // Passif Marque de tempête : 3 marques étourdissent et rendent 25 d'énergie
    private final Stacks marks = new Stacks(3, 6000);
    private final Map<UUID, Long> stunnedUntil = new HashMap<>();  // étourdi il y a moins de 6 s : 0,5 s seulement
    private final Map<UUID, Long> stormImmune = new HashMap<>();   // plus de marque du Maelström pendant 6 s
    private int surge = 4;                                         // attaques accumulées pour le passif de Surtension
    private long stormUntil = 0;
    // Vitesse d'attaque après Rush foudroyant
    private double rushAS = 0;
    private long rushASUntil = 0;

    public Kennen() {
        super("kennen", "Kennen", ChampionRole.TOP,
                new ChampionStats(580, 48, 0, 29, 30, 0.625, 0, 335, 5.5, 5.5));
        getStats().setGrowthStats(98, 3.75, 4.95, 1.3, 0.034, 0.65);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.ENERGY, 200, 0, 50, 0);
    }

    private void mark(Player c, LivingEntity t, boolean storm) {
        long now = System.currentTimeMillis();
        UUID id = t.getUniqueId();
        if (storm && stormImmune.getOrDefault(id, 0L) > now) return;
        if (marks.add(t) < 3) return;
        marks.consume(t);
        if (storm) stormImmune.put(id, now + 6000);
        Kit.stun(t, stunnedUntil.getOrDefault(id, 0L) > now ? 10 : 25);
        stunnedUntil.put(id, now + 6000);
        Kit.resource(c, 25);
        Kit.impact(t, Material.YELLOW_STAINED_GLASS);
        Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.6f, 1.6f);
    }

    private void dropRushAS() {
        if (rushAS != 0) { getStats().addBonusAttackSpeed(-rushAS); rushAS = 0; }
    }

    @Override public void onTick(Player self) {
        if (rushAS != 0 && System.currentTimeMillis() >= rushASUntil) dropRushAS();
    }
    @Override public void onDeath(Player self, Player killer) { surge = 4; stormUntil = 0; dropRushAS(); }

    class AA extends BasicAttackAbility {
        AA() { super("kennen", Material.NETHER_STAR, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (rushAS != 0 && ItemEffects.lastAttackCrit) // un critique prolonge le bonus d'une seconde
                rushASUntil = Math.min(System.currentTimeMillis() + 5000, rushASUntil + 1000);
            int r = getLevelSystem().getAbilityRank(2);
            if (r <= 0) return;
            if (surge < 4) { surge++; return; }
            surge = 0;
            Kit.magic(c, t, Kit.at(r, 35, 45, 55, 65, 75) + Kit.at(r, 0.8, 0.9, 1.0, 1.1, 1.2) * s.getBonusAD() + 0.35 * s.getFinalAP());
            mark(c, t, false);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_kennen", "Shuriken foudroyant", Material.PRISMARINE_SHARD, AbilitySlot.Q,
                    new double[]{7, 6.25, 5.5, 4.75, 4}, 10.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 55, 50, 45, 40};
            previewLine(10.5, 1.0);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 125, 175, 225, 275) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(3, () -> {
                if (!Kit.alive(c)) return;
                Kit.shot(c, 10.5, 0.5, 17, false, Material.NETHER_STAR, e -> { Kit.magic(c, e, dmg); mark(c, e, false); }, null);
                Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 0.8f, 1.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Shuriken : %.0f dégâts magiques au premier ennemi et une marque. 3 marques étourdissent 1,25 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_kennen", "Surtension", Material.LIGHTNING_ROD, AbilitySlot.W,
                    new double[]{13, 11.25, 9.5, 7.75, 6}, 7.75, 0, DamageType.MAGICAL);
            resourceCost = 40;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 95, 120, 145, 170) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean storm = System.currentTimeMillis() < stormUntil;
            List<LivingEntity> hit = Kit.enemies(c, c.getLocation(), 7.75);
            hit.removeIf(e -> marks.get(e) == 0 && !(storm && e.getLocation().distance(c.getLocation()) <= 5.5));
            if (hit.isEmpty()) { cancelCast(); Kit.msg(c, "Aucun ennemi marqué à portée", NamedTextColor.GRAY); return; }
            for (var e : hit) {
                Kit.magic(c, e, dmg(s));
                Kit.impact(e, Material.LIGHT_BLUE_STAINED_GLASS);
                mark(c, e, false);
            }
            Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.7f, 1.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : après 4 attaques, la suivante inflige des dégâts magiques bonus et marque. Actif : %.0f dégâts magiques aux ennemis marqués proches.", dmg(s));
        }
    }

    class E extends BaseAbility {
        private final Recast recast = new Recast();
        private long startedAt;
        E() {
            super("e_kennen", "Rush foudroyant", Material.FIREWORK_STAR, AbilitySlot.E,
                    new double[]{10, 9, 8, 7, 6}, 0, 0, DamageType.MAGICAL);
            resourceCost = 80;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (System.currentTimeMillis() - startedAt < 500) { cancelCast(); return; }
                recast.close();
                finish(c);
                return;
            }
            double dmg = dmg(s);
            startedAt = System.currentTimeMillis();
            long run = startedAt;
            s.multiplyMS(2.0);
            deferCooldown(); overrideCost(0);
            recast.open(40, () -> { finish(c); triggerCooldown(c, s); refreshSlot(c, 3); });
            Set<UUID> hit = new HashSet<>();
            Kit.repeat(0, 2, 20, i -> {
                if (!recast.active() || run != startedAt || !Kit.alive(c)) return;
                if (i % 2 == 0) Kit.disarm(c, 5);
                for (var e : Kit.enemies(c, c.getLocation(), 2.0)) {
                    if (!hit.add(e.getUniqueId())) continue;
                    if (hit.size() == 1) Kit.resource(c, 40);
                    Kit.magic(c, e, Kit.isChampion(e) ? dmg : dmg * 0.65);
                    mark(c, e, false);
                }
                if (i % 3 == 0) Kit.ring(c.getLocation(), 1.0, Material.YELLOW_STAINED_GLASS, 6);
            });
            Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.4f, 2f);
        }
        private void finish(Player c) {
            clearCostOverride();
            getStats().multiplyMS(0.5);
            if (!Kit.alive(c)) return;
            dropRushAS();
            rushAS = Kit.at(getLevel(), 0.50, 0.65, 0.80, 0.95, 1.10);
            rushASUntil = System.currentTimeMillis() + 5000;
            getStats().addBonusAttackSpeed(rushAS);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Devient un éclair 2 s : vitesse doublée, %.0f dégâts magiques et une marque aux ennemis traversés, attaques impossibles. À la fin (ou relance) : vitesse d'attaque bonus.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_kennen", "Maelström", Material.CONDUIT, AbilitySlot.R,
                    new double[]{120, 120, 120}, 0, 5.5, DamageType.MAGICAL);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 85, 120) + 0.25 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), res = Kit.at(getLevel(), 25, 50, 75);
            stormUntil = System.currentTimeMillis() + 3250;
            Map<UUID, Integer> bolts = new HashMap<>();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.resist(c, res, res, 60);
                Kit.aura(c, 5.5, 60, 10, Material.LIGHT_BLUE_STAINED_GLASS, list -> {
                    for (var e : list) {
                        int n = bolts.merge(e.getUniqueId(), 1, Integer::sum) - 1;
                        Kit.magic(c, e, dmg * Math.min(1.5, 1 + 0.1 * n));
                        Kit.impact(e, Material.YELLOW_STAINED_GLASS);
                        mark(c, e, true);
                    }
                    if (!list.isEmpty()) Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.5f, 1.4f);
                });
            });
            Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tempête de 3 s autour de Kennen : %.0f dégâts magiques toutes les 0,5 s (+10%% par éclair sur la même cible), jusqu'à 3 marques. Armure et résistance magique bonus.", dmg(s));
        }
    }
}
