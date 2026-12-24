package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Vex, valeurs du wiki LoL. */
public final class Vex extends BaseChampion {

    private static final int[] STEPS = {6, 11, 16};

    // Malheur : le prochain sort de base effraie. Désespoir : marque des ennemis qui se ruent près d'elle.
    private long doomReadyAt = 0;
    private boolean announced = false;
    private final Map<UUID, Long> gloom = new HashMap<>();
    private final Map<UUID, Location> lastPos = new HashMap<>();

    public Vex() {
        super("vex", "Vex", ChampionRole.MID,
                new ChampionStats(590, 54, 0, 23, 28, 0.669, 0, 335, 6.5, 6.5));
        getStats().setGrowthStats(104, 2.75, 4.45, 1.3, 0.01, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 490, 32, 6, 0.8);
    }

    // ── Passif ──

    private double doomCooldown(Player c) { return Kit.byStep(c, STEPS, 25, 22, 19, 16); }
    /** Consomme Malheur : durée de peur en ticks, 0 s'il n'est pas prêt. */
    private int takeDoom(Player c) {
        long now = System.currentTimeMillis();
        if (now < doomReadyAt) return 0;
        doomReadyAt = now + (long) (doomCooldown(c) * 1000);
        announced = false;
        return (int) Kit.byStep(c, STEPS, 15, 20, 25, 30);
    }
    private void refundDoom(Player c, double pct) { doomReadyAt -= (long) (doomCooldown(c) * 1000 * pct); }
    private void fear(LivingEntity e, Location from, int ticks) {
        if (ticks > 0 && Kit.alive(e)) Kit.fear(e, from, ticks);
    }
    private void mark(LivingEntity e) { gloom.put(e.getUniqueId(), System.currentTimeMillis() + 6000); Kit.impact(e, Material.BLACK_STAINED_GLASS); }
    /** Attaque ou sort de base : fait éclater la marque de Désespoir. */
    private void detonate(Player c, LivingEntity e) {
        Long until = gloom.remove(e.getUniqueId());
        if (until == null || until < System.currentTimeMillis() || !Kit.alive(e)) return;
        double dmg = Kit.byLevel(c, 40, 150) + 0.25 * getStats().getFinalAP();
        boolean champ = Kit.isChampion(e);
        Kit.magic(c, e, champ ? dmg : dmg * Kit.byLevel(c, 0.40, 0.60));
        refundDoom(c, champ ? 0.25 : 0.10);
        Kit.burst(e.getLocation(), Material.BLACK_STAINED_GLASS, 0.8);
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        if (now >= doomReadyAt && !announced) { announced = true; Kit.msg(c, "🖤 Malheur est prêt : ton prochain sort effraie", NamedTextColor.DARK_PURPLE); }
        // Ruée ou téléportation courte : bien plus loin qu'une course en un quart de seconde
        for (Player p : Kit.allEnemies(c)) {
            Location at = p.getLocation(), old = lastPos.put(p.getUniqueId(), at.clone());
            if (old == null || !old.getWorld().equals(at.getWorld()) || !Kit.alive(p) || Kit.immobilized(p)) continue;
            double d = Kit.flatDistance(old, at);
            if (d >= 2.6 && d <= 14 && Kit.flatDistance(c.getLocation(), at) <= 16) mark(p);
        }
        gloom.values().removeIf(t -> t < now);
    }
    @Override public void onDeath(Player c, Player killer) { doomReadyAt = 0; }
    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        if (getAbility(4) instanceof R r) r.takedown(c, victim);
    }

    class AA extends BasicAttackAbility {
        AA() { super("vex", Material.COAL, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { detonate(c, t); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_vex", "Mistral perdant", Material.WIND_CHARGE, AbilitySlot.Q,
                    new double[]{8, 7, 6, 5, 4}, 12, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{45, 50, 55, 60, 65};
            previewLine(12, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 115, 160, 205, 250) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int doom = takeDoom(c);
            Kit.later(3, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getEyeLocation(), src = c.getLocation().clone();
                Vector dir = from.getDirection();
                Set<UUID> hit = new HashSet<>();
                Consumer<LivingEntity> onHit = e -> {
                    if (!hit.add(e.getUniqueId())) return;
                    Kit.magic(c, e, dmg);
                    detonate(c, e);
                    fear(e, src, doom);
                };
                Kit.sound(c, Sound.ENTITY_BREEZE_SHOOT, 1f, 0.7f);
                // Large et lent sur 5 blocs, puis étroit et rapide
                Kit.shotFrom(c, from, dir, 5, 1.8, 6, true, Material.BLACK_STAINED_GLASS, null, onHit, (h, end) -> {
                    if (end.distance(from) > 4.9 && c.isOnline())
                        Kit.shotFrom(c, end, dir, 7, 0.8, 32, true, Material.BLACK_STAINED_GLASS, null, onHit, null);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vague de brume, large et lente puis fine et rapide : %.0f dégâts magiques. Fait éclater Désespoir.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_vex", "Lâchez-moi !", Material.SCULK_SHRIEKER, AbilitySlot.W,
                    new double[]{16, 15, 14, 13, 12}, 0, 4.75, DamageType.MAGICAL);
            resourceCost = 75;
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.75 * s.getFinalAP(); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.30 * s.getFinalAP(); }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), radius = Kit.at(getLevel(), 4.75, 4.75, 4.75, 4.75, 5.5);
            int doom = takeDoom(c);
            Kit.shield(c, c, shield(s), 50);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.ring(c.getLocation(), radius, Material.BLACK_STAINED_GLASS, 8);
                Kit.burst(c.getLocation(), Material.BLACK_STAINED_GLASS, radius);
                Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.6f, 1.6f);
                for (var e : Kit.enemies(c, c.getLocation(), radius)) {
                    Kit.magic(c, e, dmg);
                    detonate(c, e);
                    fear(e, c.getLocation(), doom);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f PV (2,5 s) et onde de choc : %.0f dégâts magiques autour de Vex. Fait éclater Désespoir.", shield(s), dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_vex", "Ténèbres imminentes", Material.INK_SAC, AbilitySlot.E,
                    new double[]{12, 12, 12, 12, 12}, 8, 3, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 80, 90, 100, 110};
            previewCircle(8, 3);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 50, 70, 90, 110, 130) + Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60) * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            int doom = takeDoom(c);
            Location at = Kit.ground(c, 8);
            double dist = Math.min(8, Kit.flatDistance(c.getLocation(), at));
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 0.6f);
            // L'ombre grandit avec la distance parcourue : 2 à 3 blocs de rayon
            Kit.blast(c, at, 2 + dist / 8, 5 + (int) Math.round(dist / 13 * 20), Material.BLACK_STAINED_GLASS, hits -> {
                for (var e : hits) {
                    boolean champ = Kit.isChampion(e);
                    Kit.magic(c, e, dmg);
                    if (!Kit.alive(e) || Kit.hp(e) <= 0) { refundDoom(c, champ ? 0.25 : 0.10); continue; }
                    Kit.slow(e, slow, 40);
                    mark(e);
                    fear(e, at, doom);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ombre s'abat sur la zone : %.0f dégâts magiques, ralentit de %.0f%% (2 s) et marque de Désespoir.", dmg(s), Kit.at(getLevel(), 30, 35, 40, 45, 50));
        }
    }

    class R extends BaseAbility {
        private Player marked;                 // champion touché, relance possible
        private boolean flying = false, free = false;
        private long readyAt = 0, takedownUntil = 0;
        private UUID prey;                     // cible dont l'élimination rend le sort
        private BukkitTask window;
        R() {
            super("r_vex", "Déferlement d'Ombre", Material.ECHO_SHARD, AbilitySlot.R,
                    new double[]{140, 120, 100}, 30, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(20, 2.6);
        }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 75, 125, 175) + 0.20 * s.getFinalAP(); }
        private double second(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.50 * s.getFinalAP(); }

        /** Fin du sort : la recharge compte depuis {@link #readyAt} (premier lancer). */
        private void finish(Player c, ChampionStats s) {
            marked = null; flying = false;
            if (window != null) { window.cancel(); window = null; }
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, getRemainingCooldown(c) - Math.max(0, readyAt - System.currentTimeMillis()) / 1000.0);
        }
        void takedown(Player c, Player victim) {
            long now = System.currentTimeMillis();
            if (!victim.getUniqueId().equals(prey) || now > takedownUntil) return;
            prey = null;
            if (marked != null) finish(c, getStats());
            free = true;
            resetCooldown(c); overrideCost(0);
            Kit.msg(c, "🌑 Déferlement d'Ombre à nouveau disponible !", NamedTextColor.GOLD);
            window = Kit.later(240, () -> { window = null; if (free) { free = false; finish(c, getStats()); } });
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (flying) { cancelCast(); return; }
            if (marked != null) { surge(c, s); return; }
            if (free) { free = false; if (window != null) { window.cancel(); window = null; } }
            else readyAt = System.currentTimeMillis() + (long) (getCurrentCooldown(s) * 1000);
            double dmg = first(s);
            flying = true;
            deferCooldown(); overrideCost(0);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) { finish(c, s); return; }
                Kit.sound(c, Sound.ENTITY_WARDEN_ROAR, 1f, 1.5f);
                Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), Kit.at(getLevel(), 20, 25, 30), 1.3, 20, false,
                        Material.ECHO_SHARD, Kit::isChampion, e -> {
                    prey = e.getUniqueId(); takedownUntil = System.currentTimeMillis() + 8000;
                    marked = (Player) e;
                    Kit.magic(c, e, dmg);
                    if (Kit.alive(e)) Kit.reveal(c, e, 80); else marked = null;
                }, (hits, end) -> {
                    if (!flying) return; // déjà terminé par une élimination
                    flying = false;
                    if (marked == null) { finish(c, s); return; }
                    window = Kit.later(80, () -> { window = null; if (marked != null) finish(c, s); });
                });
            });
        }
        private void surge(Player c, ChampionStats s) {
            Player target = marked;
            if (!Kit.alive(target) || !Kit.isEnemy(c, target) || !c.getWorld().equals(target.getWorld()) || Kit.immobilized(c)) { cancelCast(); return; }
            double dmg = second(s);
            deferCooldown();
            finish(c, s);
            takedownUntil = System.currentTimeMillis() + 8000;
            Runnable strike = () -> {
                if (!Kit.alive(target)) return;
                Kit.magic(c, target, dmg);
                Kit.burst(target.getLocation(), Material.BLACK_STAINED_GLASS, 1.5);
                Kit.sound(c, Sound.ENTITY_WITHER_BREAK_BLOCK, 0.8f, 1.2f);
            };
            Vector to = Kit.toward(c.getLocation(), target.getLocation());
            // L'ombre traverse les murs : téléportation si un mur barre la route
            if (Kit.wallAhead(c.getLocation(), to, Kit.flatDistance(c.getLocation(), target.getLocation()))) {
                if (Kit.blinkTo(c, target.getLocation())) strike.run();
            } else Kit.dashTo(c, target, 28, strike);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ombre lancée très loin : %.0f dégâts magiques au premier champion, marqué 4 s. Relance : Vex le rejoint, %.0f dégâts. S'il meurt dans les 8 s, le sort peut être relancé gratuitement.", first(s), second(s));
        }
    }
}
