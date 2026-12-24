package fr.lolmc.champion.impl.adc;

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
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Twitch, valeurs du wiki LoL. */
public final class Twitch extends BaseChampion {

    // Passif Venin mortel : 6 cumuls de poison en dégâts bruts, 6 s
    private final Stacks venom = new Stacks(6, 6000);
    private final Set<LivingEntity> infected = new HashSet<>();
    private int tick = 0;
    // Embuscade
    private boolean ambush = false;
    private double ambushAs = 0;
    private double appliedMs = 1;
    // Panique : les tirs traversent
    private long sprayUntil = 0;
    private boolean piercing = false;

    public Twitch() {
        super("twitch", "Twitch", ChampionRole.ADC,
                new ChampionStats(630, 59, 0, 27, 33, 0.679, 0, 330, 5.5, 3.75));
        getStats().setGrowthStats(98, 3, 4, 1.1, 0.03, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.75, ResourceSystem.ResourceType.MANA, 300, 40, 7.25, 0.7);
    }

    private void infect(LivingEntity e) { venom.add(e); infected.add(e); }

    @Override public void onTick(Player self) {
        if (ambush && !Stealth.is(self)) { // sortie d'Embuscade : vitesse d'attaque
            ambush = false;
            Kit.attackSpeed(self, ambushAs, 120);
            Kit.msg(self, "🐀 Embuscade !", NamedTextColor.GREEN);
        }
        double ms = !ambush ? 1 : Kit.enemyChampions(self, self.getLocation(), 10).stream().anyMatch(p -> !p.canSee(self)) ? 1.30 : 1.10;
        if (ms != appliedMs) { getStats().multiplyMS(ms / appliedMs); appliedMs = ms; }

        if (++tick % 4 != 0) return;
        infected.removeIf(e -> !Kit.alive(e) || venom.get(e) == 0);
        double dmg = Kit.byStep(self, new int[]{5, 9, 13, 17}, 1, 2, 3, 4, 5) + 0.03 * getStats().getFinalAP();
        for (LivingEntity e : List.copyOf(infected))
            if (Kit.isEnemy(self, e)) Kit.pure(self, e, dmg * venom.get(e));
    }

    @Override public void onDeath(Player self, Player killer) { ambush = false; Stealth.end(self); }

    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (venom.get(victim) == 0) return;
        getAbility(1).resetCooldown(self); // champion empoisonné éliminé
        refreshSlot(self, 1);
    }

    class AA extends BasicAttackAbility {
        AA() { super("twitch", Material.CROSSBOW, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            infect(t);
            if (piercing || sprayUntil < System.currentTimeMillis()) return;
            // Le carreau continue derrière la cible : 10 % de moins par ennemi touché, 60 % au minimum
            piercing = true;
            try {
                Vector dir = Kit.toward(c.getLocation(), t.getLocation());
                double from = Kit.flatDistance(c.getLocation(), t.getLocation());
                Kit.beam(c.getEyeLocation(), dir, 11, Material.LIME_STAINED_GLASS, 3);
                var l = Kit.inLine(c, c.getLocation(), dir, 11, 0.6);
                l.removeIf(e -> e.equals(t) || Kit.flatDistance(c.getLocation(), e.getLocation()) < from);
                l.sort(java.util.Comparator.comparingDouble(e -> e.getLocation().distanceSquared(c.getLocation())));
                double mult = 1;
                for (var e : l) {
                    mult = Math.max(0.60, mult - 0.10);
                    Kit.phys(c, e, dmg * mult);
                    Kit.onHitEffects(c, e);
                }
            } finally { piercing = false; }
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_twitch", "Embuscade", Material.GRAY_DYE, AbilitySlot.Q,
                    new double[]{16, 16, 16, 16, 16}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 40;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int ticks = (int) (20 * Kit.at(getLevel(), 10, 11, 12, 13, 14));
            double as = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            Kit.burst(c.getLocation(), Material.GRAY_STAINED_GLASS, 1);
            Kit.sound(c, Sound.ENTITY_BAT_TAKEOFF, 0.6f, 0.8f);
            Kit.later(20, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Stealth.camouflage(c, ticks, 5);
                ambush = true; ambushAs = as;
                Kit.msg(c, "🐀 Camouflé", NamedTextColor.GRAY);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 1 s, camouflé pendant %.0f s et plus rapide. En sortant : +%.0f%% de vitesse d'attaque pendant 6 s. Relancé si un champion empoisonné est éliminé.",
                    Kit.at(getLevel(), 10, 11, 12, 13, 14), Kit.at(getLevel(), 40, 45, 50, 55, 60));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_twitch", "Dose de venin", Material.SPLASH_POTION, AbilitySlot.W,
                    new double[]{13, 12, 11, 10, 9}, 9.5, 3, DamageType.MAGICAL);
            resourceCost = 70;
            previewCircle(9.5, 3);
        }
        private double slow(ChampionStats s) {
            return Math.min(0.9, Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50) + 0.06 * s.getFinalAP() / 100);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 9.5);
            double slow = slow(s);
            int delay = 5 + (int) (Kit.flatDistance(c.getLocation(), at) / 14 * 20);
            Kit.ring(at, 3, Material.LIME_STAINED_GLASS, delay);
            Kit.sound(c, Sound.ENTITY_SPLASH_POTION_THROW, 1f, 0.7f);
            Kit.later(delay, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Kit.burst(at, Material.LIME_STAINED_GLASS, 3);
                int[] n = {0};
                Kit.zone(c, at, 3, 65, 5, Material.LIME_STAINED_GLASS, l -> { // un cumul à l'impact puis chaque seconde
                    boolean stack = n[0]++ % 4 == 0;
                    for (var e : l) {
                        if (stack) infect(e);
                        if (n[0] <= 12) Kit.slow(e, slow, 7);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Zone toxique pendant 3 s : ralentit de %.0f%% et ajoute un cumul de venin à l'impact puis chaque seconde.", 100 * slow(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_twitch", "Contamination", Material.FERMENTED_SPIDER_EYE, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 0, 12, DamageType.MIXED);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
        }
        private double base() { return Kit.at(getLevel(), 20, 30, 40, 50, 60); }
        private double perStack(ChampionStats s) { return Kit.at(getLevel(), 15, 20, 25, 30, 35) + 0.35 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            var l = Kit.enemies(c, c.getLocation(), 12);
            l.removeIf(e -> venom.get(e) == 0);
            if (l.isEmpty()) { cancelCast(); Kit.msg(c, "Aucun ennemi empoisonné", NamedTextColor.GRAY); return; }
            for (var e : l) {
                int n = venom.get(e);
                double phys = base() + n * perStack(s), magic = n * 0.35 * s.getFinalAP();
                Kit.homing(c, e, 24, Material.SLIME_BALL, () -> {
                    Kit.phys(c, e, phys);
                    if (magic > 0 && Kit.alive(e)) Kit.magic(c, e, magic);
                    Kit.impact(e, Material.LIME_STAINED_GLASS);
                });
            }
            Kit.sound(c, Sound.ENTITY_SLIME_ATTACK, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tous les ennemis empoisonnés à 12 blocs : %.0f dégâts physiques, plus %.0f physiques et %.0f magiques par cumul de venin.",
                    base(), perStack(s), 0.35 * s.getFinalAP());
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_twitch", "Panique", Material.FIREWORK_ROCKET, AbilitySlot.R,
                    new double[]{90, 90, 90}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double ad() { return Kit.at(getLevel(), 30, 45, 60); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            sprayUntil = System.currentTimeMillis() + 6000;
            Kit.bonusAD(c, ad(), 120);
            Kit.buff(120, () -> setAutoAttackRange(getAutoAttackRange() + 3), () -> setAutoAttackRange(getAutoAttackRange() - 3));
            Kit.ring(c.getLocation(), 1.2, Material.LIME_STAINED_GLASS, 20);
            Kit.sound(c, Sound.ENTITY_WITCH_CELEBRATE, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 6 s : +%.0f dégâts d'attaque, +3 blocs de portée, et les attaques traversent tous les ennemis en ligne (60%% des dégâts au minimum).", ad());
        }
    }
}
