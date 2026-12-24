package fr.lolmc.champion.impl.adc;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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

    private final Map<UUID, List<Display>> marks = new HashMap<>(); // goutte de venin au-dessus des cibles
    private Fx.Model gun; // grosse arbalète de Panique

    private static final Material TOXIC = Material.LIME_STAINED_GLASS;
    private static final List<Fx.Part> CASK = List.of(
            new Fx.Part(Material.SPRUCE_PLANKS, 0, 0, 0, 0.6, 0.6, 0.8), new Fx.Part(Material.IRON_BLOCK, 0, 0, 0.25, 0.66, 0.66, 0.1),
            new Fx.Part(Material.IRON_BLOCK, 0, 0, -0.25, 0.66, 0.66, 0.1), new Fx.Part(Material.SLIME_BLOCK, 0, 0, 0.45, 0.4, 0.4, 0.15));
    /** Arbalète géante portée sur l'épaule droite. */
    private static final List<Fx.Part> GUN = List.of(
            new Fx.Part(Material.SPRUCE_PLANKS, 0.65, 1.35, 0.2, 0.22, 0.22, 1.8), new Fx.Part(Material.IRON_BLOCK, 0.65, 1.4, 0.95, 1.5, 0.12, 0.16),
            new Fx.Part(Material.IRON_BLOCK, 1.35, 1.4, 0.7, 0.14, 0.12, 0.5), new Fx.Part(Material.IRON_BLOCK, -0.05, 1.4, 0.7, 0.14, 0.12, 0.5),
            new Fx.Part(TOXIC, 0.65, 1.52, 0.6, 0.12, 0.12, 1.6), new Fx.Part(Material.SLIME_BLOCK, 0.65, 1.2, -0.6, 0.4, 0.45, 0.4));

    /** Fait voler un modèle en cloche jusqu'à {@code to}, où il arrive après {@code ticks}. */
    private static void lob(Location from, Location to, int ticks, double height, List<Fx.Part> parts) {
        Fx.Model m = Fx.model(from, 0, 1, ticks + 3, parts);
        Vector v = to.toVector().subtract(from.toVector());
        Kit.repeat(1, 1, ticks, i -> {
            double k = (i + 1.0) / ticks;
            m.move(from.clone().add(v.clone().multiply(k)).add(0, 4 * height * k * (1 - k), 0));
            if (i % 2 == 0) m.pose(i * 25, i * 40, 1, 2);
            if (i + 1 >= ticks) m.remove();
        });
    }

    private void hideGun() { if (gun != null) { gun.remove(); gun = null; } }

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

    private void infect(LivingEntity e) {
        int n = venom.add(e);
        infected.add(e);
        var old = marks.remove(e.getUniqueId());
        if (old != null) Fx.clear(old);
        if (Kit.alive(e)) marks.put(e.getUniqueId(), Fx.itemOn(e, n >= 6 ? Material.SLIME_BLOCK : Material.SLIME_BALL, 2.6, n >= 6 ? 0.7 : 0.35 + 0.07 * n, 120));
    }

    @Override public void onTick(Player self) {
        if (ambush && !Stealth.is(self)) { // sortie d'Embuscade : vitesse d'attaque
            ambush = false;
            Kit.attackSpeed(self, ambushAs, 120);
            Kit.msg(self, "🐀 Embuscade !", NamedTextColor.GREEN);
            Fx.rise(self, TOXIC, 8);
        }
        if (gun != null && Stealth.is(self)) hideGun(); // ne pas trahir sa position
        double ms = !ambush ? 1 : Kit.enemyChampions(self, self.getLocation(), 10).stream().anyMatch(p -> !p.canSee(self)) ? 1.30 : 1.10;
        if (ms != appliedMs) { getStats().multiplyMS(ms / appliedMs); appliedMs = ms; }

        if (++tick % 4 != 0) return;
        infected.removeIf(e -> {
            if (Kit.alive(e) && venom.get(e) > 0) return false;
            marks.remove(e.getUniqueId());
            return true;
        });
        double dmg = Kit.byStep(self, new int[]{5, 9, 13, 17}, 1, 2, 3, 4, 5) + 0.03 * getStats().getFinalAP();
        for (LivingEntity e : List.copyOf(infected))
            if (Kit.isEnemy(self, e)) Kit.pure(self, e, dmg * venom.get(e));
    }

    @Override public void onDeath(Player self, Player killer) { ambush = false; Stealth.end(self); hideGun(); }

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
                Fx.beam(c.getEyeLocation().subtract(0, 0.3, 0), dir, 11, 0.4, Material.SLIME_BLOCK, TOXIC, 7);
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
            Fx.scatter(c.getLocation(), 1.4, Material.GRAY_STAINED_GLASS, 12); // fumée laissée sur place
            Fx.sphere(c.getLocation().add(0, 0.9, 0), 1, Material.GREEN_STAINED_GLASS, 18);
            Kit.sound(c, Sound.ENTITY_BAT_TAKEOFF, 0.6f, 0.8f);
            Kit.later(20, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Stealth.camouflage(c, ticks, 5);
                ambush = true; ambushAs = as;
                hideGun();
                Fx.scatter(c.getLocation(), 1.2, Material.GRAY_STAINED_GLASS, 8);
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
            Kit.ring(at, 3, TOXIC, delay);
            Fx.disc(at, 3, Material.GREEN_STAINED_GLASS, delay);
            lob(c.getEyeLocation(), at, delay, 2, CASK);
            Kit.sound(c, Sound.ENTITY_SPLASH_POTION_THROW, 1f, 0.7f);
            Kit.later(delay, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Fx.explode(at, 3, TOXIC, Material.SLIME_BLOCK);
                at.getWorld().playSound(at, Sound.ENTITY_SPLASH_POTION_BREAK, 1f, 0.7f);
                int[] n = {0};
                Kit.zone(c, at, 3, 65, 5, Material.LIME_STAINED_GLASS, l -> { // un cumul à l'impact puis chaque seconde
                    if (n[0] % 4 == 0 && n[0] < 12) Fx.rain(at.clone().subtract(0, 0.2, 0), 2.6, 4, Material.SLIME_BLOCK, 16); // gouttes de venin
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
                Kit.homing(c, e, 24, n >= 6 ? Material.SLIME_BLOCK : Material.SLIME_BALL, () -> {
                    Kit.phys(c, e, phys);
                    if (magic > 0 && Kit.alive(e)) Kit.magic(c, e, magic);
                    // Le venin éclate, d'autant plus fort qu'il y a de cumuls
                    Fx.sphere(e.getLocation().add(0, 1, 0), 0.5 + 0.1 * n, TOXIC, 9);
                    Fx.scatter(e.getLocation().add(0, 0.6, 0), 0.8 + 0.15 * n, Material.SLIME_BLOCK, 4 + 2 * n);
                    Fx.cut(e, TOXIC, n >= 6 ? 3 : 1);
                });
            }
            Fx.wave(c.getLocation(), 2.5, TOXIC, 8);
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
            hideGun();
            gun = Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.2, 122, GUN);
            gun.ride(c, 1, 120);
            Fx.rise(c, Material.SLIME_BLOCK, 10);
            Fx.wave(c.getLocation(), 1.8, TOXIC, 8);
            Kit.sound(c, Sound.ENTITY_WITCH_CELEBRATE, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 6 s : +%.0f dégâts d'attaque, +3 blocs de portée, et les attaques traversent tous les ennemis en ligne (60%% des dégâts au minimum).", ad());
        }
    }
}
