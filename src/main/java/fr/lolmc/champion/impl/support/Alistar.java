package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Alistar, valeurs du wiki LoL. */
public final class Alistar extends BaseChampion {

    // Passif Cri triomphant : 7 cumuls (contrôles, morts proches) → soin d'Alistar et de ses alliés
    private int triumph = 0;
    private long nextRoar = 0;
    private Set<LivingEntity> nearby = new HashSet<>();

    private long lastQ = 0;
    private BukkitTask trample;
    private int trampleStacks = 0;
    private long stompUntil = 0; // attaque étourdissante de Piétinement prête jusque-là
    private final List<Display> stompMark = new ArrayList<>();

    /** Cornes portées en avant pendant la charge. */
    private static final List<Fx.Part> HORNS = List.of(
            new Fx.Part(Material.BONE_BLOCK, 0.5, 1.5, 0.5, 0.25, 0.25, 0.7), new Fx.Part(Material.BONE_BLOCK, -0.5, 1.5, 0.5, 0.25, 0.25, 0.7),
            new Fx.Part(Material.QUARTZ_BLOCK, 0.45, 1.62, 1.05, 0.16, 0.16, 0.6, -0.35), new Fx.Part(Material.QUARTZ_BLOCK, -0.45, 1.62, 1.05, 0.16, 0.16, 0.6, -0.35),
            new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 1.1, 0.8, 1.5, 1.5, 0.12, 0.2));
    /** Tête de taureau spectrale de Volonté de fer. */
    private static final List<Fx.Part> BULL = List.of(
            new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0, 0, 1.1, 1.2, 1.0), new Fx.Part(Material.PURPLE_CONCRETE, 0, -0.45, 0.65, 0.75, 0.6, 0.5),
            new Fx.Part(Material.GOLD_BLOCK, 0, -0.75, 0.93, 0.4, 0.3, 0.08), new Fx.Part(Material.BONE_BLOCK, 0.9, 0.45, 0, 0.9, 0.28, 0.28),
            new Fx.Part(Material.BONE_BLOCK, -0.9, 0.45, 0, 0.9, 0.28, 0.28), new Fx.Part(Material.QUARTZ_BLOCK, 1.3, 0.85, 0.1, 0.22, 0.75, 0.22, 0.25),
            new Fx.Part(Material.QUARTZ_BLOCK, -1.3, 0.85, 0.1, 0.22, 0.75, 0.22, 0.25), new Fx.Part(Material.SHROOMLIGHT, 0.32, 0.15, 0.52, 0.22, 0.14, 0.06),
            new Fx.Part(Material.SHROOMLIGHT, -0.32, 0.15, 0.52, 0.22, 0.14, 0.06));
    /** Éclats de fer qui tournent autour de lui tant que Volonté de fer dure. */
    private static final List<Fx.Part> IRON_WILL = List.of(
            new Fx.Part(Material.PURPLE_STAINED_GLASS, 1.1, 1, 0, 0.12, 0.9, 0.5), new Fx.Part(Material.PURPLE_STAINED_GLASS, -1.1, 1, 0, 0.12, 0.9, 0.5),
            new Fx.Part(Material.IRON_BLOCK, 0, 1, 1.1, 0.5, 0.9, 0.12), new Fx.Part(Material.IRON_BLOCK, 0, 1, -1.1, 0.5, 0.9, 0.12));

    /** Modèle collé à une unité ({@code spin} : degrés par tick, 0 = tourné comme elle) ; retiré si elle meurt, devient invisible ou si {@code keep} est faux. */
    private static void wear(Fx.Model m, LivingEntity e, int ticks, double scale, double spin, java.util.function.BooleanSupplier keep) {
        Kit.repeat(0, 1, ticks + 1, i -> {
            if (!m.alive()) return;
            if (i >= ticks || !Kit.alive(e) || e instanceof Player p && fr.lolmc.champion.kit.Stealth.is(p) || !keep.getAsBoolean()) { m.remove(); return; }
            m.move(e.getLocation());
            if (i % 2 == 0) m.pose(spin == 0 ? e.getLocation().getYaw() : i * spin, 0, scale, 2);
        });
    }

    public Alistar() {
        super("alistar", "Alistar", ChampionRole.SUPPORT,
                new ChampionStats(685, 62, 0, 40, 32, 0.625, 0, 335, 2.5, 8.5));
        getStats().setGrowthStats(120, 3.75, 4.7, 2.05, 0.02125, 0.85);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 350, 40, 8.5, 0.8);
    }

    @Override public void onTick(Player c) {
        // Morts survenues à proximité depuis le dernier passage
        for (var e : nearby) if (!Kit.alive(e)) addTriumph(c, Kit.isChampion(e) || Kit.isEpic(e) ? 7 : 1);
        nearby = new HashSet<>();
        for (var e : c.getWorld().getNearbyLivingEntities(c.getLocation(), 10)) if (Kit.isEnemy(c, e)) nearby.add(e);
        if (triumph >= 7) addTriumph(c, 0);
    }

    @Override public void onDeath(Player c, Player killer) {
        triumph = 0; stompUntil = 0; nearby.clear();
        Fx.clear(stompMark);
        stopTrample();
    }

    private void addTriumph(Player c, int n) {
        triumph = Math.min(7, triumph + n);
        long now = System.currentTimeMillis();
        if (triumph < 7 || now < nextRoar) return;
        triumph = 0; nextRoar = now + 3000;
        double max = getStats().getFinalMaxHP();
        for (Player a : Kit.allies(c, c.getLocation(), 10, true)) {
            Kit.heal(c, a, max * (a.equals(c) ? 0.05 : 0.07));
            if (!fr.lolmc.champion.kit.Stealth.is(a)) Fx.rise(a, Material.LIME_STAINED_GLASS, 8);
        }
        Fx.wave(c.getLocation(), 3, Material.LIME_STAINED_GLASS, 12);
        Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 0.7f, 1.3f);
    }

    private void stopTrample() {
        if (trample != null) trample.cancel();
        trample = null; trampleStacks = 0;
    }

    /** Volonté de fer se lance même étourdi : les contrôles sont retirés juste avant. */
    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (slot == 4 && getLevelSystem().isAbilityUnlocked(4) && !getAbility(4).isOnCooldown(c) && Kit.alive(c)
                && getResourceSystem().getCurrent() >= getAbility(4).getResourceCost()) Kit.cleanse(c);
        super.tryUseAbility(c, slot, target);
    }

    class AA extends BasicAttackAbility {
        AA() { super("alistar", Material.GOAT_HORN, 2.5, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!Kit.isChampion(t) || System.currentTimeMillis() > stompUntil) return;
            stompUntil = 0;
            Fx.clear(stompMark);
            stopTrample();
            Kit.magic(c, t, Kit.byLevel(c, 20, 275));
            Kit.stun(t, 20);
            addTriumph(c, 1);
            Fx.explode(t.getLocation(), 1.5, Material.PURPLE_STAINED_GLASS, Material.BROWN_TERRACOTTA);
            Kit.sound(c, Sound.ENTITY_GOAT_RAM_IMPACT, 1f, 0.6f);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_alistar", "Atomisation", Material.CRACKED_STONE_BRICKS, AbilitySlot.Q,
                    new double[]{14, 13, 12, 11, 10}, 0, 3.75, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 100, 140, 180, 220) + 0.80 * s.getFinalAP(); }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            lastQ = System.currentTimeMillis();
            Kit.ring(c.getLocation(), 3.75, Material.PURPLE_STAINED_GLASS, 6);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                // Le sol se fend tout autour de ses poings
                for (int k = 0; k < 6; k++) Fx.crack(c.getLocation(), new Vector(Math.cos(k * Math.PI / 3), 0, Math.sin(k * Math.PI / 3)), 3.75, Material.CRACKED_STONE_BRICKS, 12);
                Fx.wave(c.getLocation(), 3.75, Material.PURPLE_STAINED_GLASS, 9);
                Fx.scatter(c.getLocation(), 3.75, Material.COARSE_DIRT, 12);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 0.6f);
                for (var e : Kit.enemies(c, c.getLocation(), 3.75)) {
                    Kit.magic(c, e, dmg);
                    if (!Kit.isEpic(e)) Kit.knockup(e, 20);
                    if (Kit.isChampion(e)) addTriumph(c, 1);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Frappe le sol : %.0f dégâts magiques et projette les ennemis proches pendant 1 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_alistar", "Coup de tête", Material.IRON_HELMET, AbilitySlot.W,
                    new double[]{14, 13, 12, 11, 10}, 6.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 55, 110, 165, 220, 275) + 1.00 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 7.15);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s), speed = 12 + 3.4 * Math.min(1, Kit.flatDistance(c.getLocation(), e.getLocation()) / 6.5);
            long start = System.currentTimeMillis();
            boolean[] over = {false};
            wear(Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 14, HORNS), c, 12, 1, 0, () -> !over[0]);
            Fx.trail(c, Material.PURPLE_STAINED_GLASS, 10);
            Kit.dashTo(c, e, speed, () -> {
                over[0] = true;
                Kit.magic(c, e, dmg);
                Kit.stun(e, 15);
                // Atomisation lancée pendant la ruée : la cible recule beaucoup moins
                Kit.knockback(e, c.getLocation(), lastQ >= start ? 2 : 7, 14);
                if (Kit.isChampion(e)) addTriumph(c, 1);
                Fx.explode(e.getLocation().add(0, 0.6, 0), 1.6, Material.PURPLE_STAINED_GLASS, Material.BONE_BLOCK);
                Kit.sound(c, Sound.ENTITY_GOAT_RAM_IMPACT, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge la cible : %.0f dégâts magiques, repousse de 7 blocs et étourdit 0,75 s. Atomisation pendant la charge réduit la poussée.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_alistar", "Piétinement", Material.IRON_BOOTS, AbilitySlot.E,
                    new double[]{12, 11.5, 11, 10.5, 10}, 0, 3.5, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 8, 11, 14, 17, 20) + 0.07 * s.getFinalAP(); }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            stopTrample();
            trample = Kit.aura(c, 3.5, 100, 10, Material.BROWN_TERRACOTTA, hit -> {
                boolean champion = false;
                for (var e : hit) { Kit.magic(c, e, dmg); champion |= Kit.isChampion(e); }
                Fx.wave(c.getLocation(), 3.5, Material.COARSE_DIRT, 8);
                Fx.scatter(c.getLocation(), 3, Material.BROWN_TERRACOTTA, 6);
                if (champion && ++trampleStacks == 5) {
                    Fx.clear(stompMark);
                    stompMark.addAll(Fx.itemOn(c, Material.GOAT_HORN, 2.7, 0.8, 120));
                    stompUntil = System.currentTimeMillis() + 6000;
                    Kit.msg(c, "🐂 Prochaine attaque étourdissante !", NamedTextColor.GOLD);
                }
                Kit.sound(c, Sound.ENTITY_RAVAGER_STEP, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Piétine 5 s : %.0f dégâts magiques au total. Après 5 coups sur un champion, la prochaine attaque contre un champion inflige des dégâts bonus et étourdit 1 s.", dmg(s) * 10);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_alistar", "Volonté de fer", Material.NETHERITE_CHESTPLATE, AbilitySlot.R,
                    new double[]{120, 100, 80}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double pct = Kit.at(getLevel(), 0.55, 0.65, 0.75);
            Kit.cleanse(c);
            Kit.buff(140, () -> s.addPercentDamageReduction(pct), () -> s.addPercentDamageReduction(-pct));
            Fx.shield(c, Material.PURPLE_STAINED_GLASS, 140);
            wear(Fx.model(c.getLocation(), 0, 1, 142, IRON_WILL), c, 140, 1, 6, () -> true);
            Fx.wave(c.getLocation(), 3, Material.PURPLE_STAINED_GLASS, 12);
            // La tête du taureau surgit au-dessus de lui et grandit en rugissant
            Fx.Model bull = Fx.model(c.getLocation().add(0, 3.6, 0), c.getLocation().getYaw(), 0.1, 40, BULL);
            Kit.repeat(1, 1, 36, i -> {
                if (!Kit.alive(c)) { bull.remove(); return; }
                bull.move(c.getLocation().add(0, 3.6 + Math.min(0.6, i * 0.06), 0));
                if (i % 4 == 0) bull.pose(c.getLocation().getYaw(), i == 8 ? -25 : 0, i < 28 ? 1.5 : 0.03, i == 0 ? 6 : 4);
            });
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Retire tous les contrôles et réduit les dégâts physiques et magiques subis de %.0f%% pendant 7 s. Utilisable étourdi.",
                    Kit.at(getLevel(), 55, 65, 75));
        }
    }
}
