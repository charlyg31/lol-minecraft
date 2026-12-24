package fr.lolmc.champion.impl.adc;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Tristana, valeurs du wiki LoL. */
public final class Tristana extends BaseChampion {

    private double rangeBonus = 0; // passif Tir de précision, déjà ajouté à la portée

    // Charge explosive posée (une seule à la fois)
    private LivingEntity bombed;
    private int bombStacks = 0;
    private double bombDamage = 0;
    private BukkitTask bombTimer;
    private int bombEnd = 0; // tick de l'explosion
    private final List<Display> bombMark = new ArrayList<>(); // bombe et cercle collés à la cible

    private static final Material FIRE = Material.ORANGE_STAINED_GLASS;

    public Tristana() {
        super("tristana", "Tristana", ChampionRole.ADC,
                new ChampionStats(640, 60, 0, 30, 33, 0.656, 0, 325, 6.8, 4));
        getStats().setGrowthStats(102, 3.4, 4, 1.1, 0.015, 0.5);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(4, ResourceSystem.ResourceType.MANA, 300, 32, 7.2, 0.45);
    }

    // Passif : 0 à 1,5 bloc de portée en plus selon le niveau (attaques, E et R)
    @Override public void onLevelChanged(int level) {
        super.onLevelChanged(level);
        double bonus = 1.5 * (Math.clamp(level, 1, 18) - 1) / 17.0;
        setAutoAttackRange(getAutoAttackRange() + bonus - rangeBonus);
        rangeBonus = bonus;
    }

    @Override public void onTakedown(Player c, Player victim, boolean kill) { getAbility(2).resetCooldown(c); }

    /** Une attaque ou un sort touche la cible piégée : +25 % ; au 4e cumul, elle explose. */
    private void addCharge(Player c, LivingEntity t) {
        if (bombed == null || !bombed.equals(t)) return;
        if (++bombStacks >= 4) detonate(c);
        else { showBomb(); Fx.wave(t.getLocation(), 0.8 + 0.3 * bombStacks, FIRE, 6); }
    }
    /** Bombe accrochée à la cible : elle grossit à chaque charge, entourée d'une mèche par charge. */
    private void showBomb() {
        Fx.clear(bombMark);
        int left = bombEnd - Bukkit.getCurrentTick();
        if (left <= 0 || !Kit.alive(bombed)) return;
        bombMark.addAll(Fx.itemOn(bombed, Material.TNT, 2.7, 0.7 + 0.25 * bombStacks, left));
        for (int i = 0; i < bombStacks; i++) bombMark.addAll(Fx.itemOn(bombed, Material.FIRE_CHARGE, 3.35 + 0.3 * i, 0.35, left));
        if (left <= 20) bombMark.addAll(Fx.ringOn(bombed, 3, Material.RED_STAINED_GLASS, left));
    }

    private void detonate(Player c) {
        LivingEntity t = bombed;
        if (t == null) return;
        bombed = null;
        Fx.clear(bombMark);
        if (bombTimer != null) { bombTimer.cancel(); bombTimer = null; }
        if (!c.isOnline() || !Kit.hasChampion(c)) return;
        double dmg = bombDamage * (1 + 0.25 * bombStacks) * (1 + 0.40 * Math.min(1, getStats().getFinalCritChance()));
        boolean reset = bombStacks >= 4 && Kit.isChampion(t);
        Location at = t.getLocation();
        Fx.explode(at, 3, FIRE, Material.TNT);
        at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
        Set<LivingEntity> hit = new HashSet<>(Kit.enemies(c, at, 3));
        if (Kit.isEnemy(c, t)) hit.add(t);
        for (var e : hit) Kit.phys(c, e, dmg);
        if (reset) getAbility(2).resetCooldown(c);
    }

    class AA extends BasicAttackAbility {
        AA() { super("tristana", Material.FIREWORK_STAR, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            addCharge(c, t);
            // Passif de Charge explosive : un ennemi tué par une attaque explose
            if (Kit.rank(c, 3) > 0 && !Kit.alive(t) && getAbility(3) instanceof E e) {
                Location at = t.getLocation();
                Fx.wave(at, 3, FIRE, 8);
                Fx.scatter(at, 3, Material.MAGMA_BLOCK, 8);
                for (var x : Kit.enemies(c, at, 3)) Kit.magic(c, x, e.passive(s));
            }
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_tristana", "Tir rapide", Material.BLAZE_POWDER, AbilitySlot.Q,
                    new double[]{20, 19, 18, 17, 16}, 0, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{15, 20, 25, 30, 35};
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.attackSpeed(c, Kit.at(getLevel(), 0.40, 0.60, 0.80, 1.00, 1.20), 140);
            Fx.rise(c, FIRE, 10);
            Fx.orbit(c, Material.FIRE_CHARGE, 3, 0.9, 140); // toute la durée du bonus
            Kit.sound(c, Sound.ITEM_CROSSBOW_QUICK_CHARGE_3, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("+%.0f%% de vitesse d'attaque pendant 7 s.", Kit.at(getLevel(), 40, 60, 80, 100, 120));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_tristana", "Saut roquette", Material.FIREWORK_ROCKET, AbilitySlot.W,
                    new double[]{22, 20, 18, 16, 14}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{30, 35, 40, 45, 50};
            previewCircle(9, 3.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 105, 140, 175, 210) + s.getBonusAD() + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location dest = Kit.ground(c, 9);
            double dmg = dmg(s);
            int flight = Math.max(4, (int) Math.round(c.getLocation().distance(dest) / 11 * 20));
            Kit.ring(dest, 3.5, FIRE, 5 + flight); // annonce jusqu'à l'atterrissage
            Fx.disc(dest, 3.5, FIRE, 5 + flight);
            fr.lolmc.LolPlugin.getInstance().getRuneManager().onDash(c);
            Kit.later(5, () -> { if (Kit.alive(c)) jump(c, dest, dmg, flight); });
        }
        /** Vol en cloche, par-dessus les murs. */
        private void jump(Player c, Location dest, double dmg, int n) {
            Location from = c.getLocation();
            if (!from.getWorld().equals(dest.getWorld())) return;
            double dist = from.distance(dest);
            Fx.wave(from, 1.4, Material.LIGHT_GRAY_STAINED_GLASS, 7); // souffle du décollage
            Fx.trail(c, FIRE, n);
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.8f);
            Kit.repeat(0, 1, n, i -> {
                if (!Kit.alive(c)) return;
                c.setFallDistance(0);
                double x = (i + 1) / (double) n;
                if (i < n - 1) {
                    Location l = from.clone().add(dest.toVector().subtract(from.toVector()).multiply(x))
                            .add(0, 4 * x * (1 - x) * (1 + dist * 0.25), 0);
                    l.setYaw(c.getLocation().getYaw()); l.setPitch(c.getLocation().getPitch());
                    if (Kit.free(l)) c.teleport(l);
                    return;
                }
                if (!Kit.blinkTo(c, dest)) Kit.blinkTo(c, from); // arrivée bouchée : retour au départ
                Fx.explode(c.getLocation(), 3.5, FIRE, Material.MAGMA_BLOCK);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.3f);
                for (var e : Kit.enemies(c, c.getLocation(), 3.5)) {
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.40, 40);
                    addCharge(c, e);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Saut par-dessus les obstacles : %.0f dégâts magiques à l'arrivée et ralentissement de 40%% (2 s). Rechargé par une élimination ou une Charge explosive complète sur un champion.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_tristana", "Charge explosive", Material.TNT, AbilitySlot.E,
                    new double[]{16, 15.5, 15, 14.5, 14}, 6.8, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 85, 110, 135, 160) + 0.80 * s.getBonusAD() + 0.50 * s.getFinalAP(); }
        double passive(ChampionStats s) { return Kit.at(getLevel(), 45, 60, 75, 90, 105) + 0.25 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, getAutoAttackRange());
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c) || !Kit.alive(e)) return;
                Kit.homing(c, e, 24, Material.TNT, () -> {
                    detonate(c); // une charge précédente explose avant d'être remplacée
                    bombed = e; bombStacks = 0; bombDamage = dmg;
                    bombTimer = Kit.later(80, () -> { bombTimer = null; detonate(c); });
                    int end = bombEnd = Bukkit.getCurrentTick() + 80;
                    showBomb();
                    // Dernière seconde : le rayon de l'explosion apparaît autour de la cible
                    Kit.later(60, () -> { if (bombed == e && bombEnd == end) showBomb(); });
                });
                Kit.sound(c, Sound.ENTITY_TNT_PRIMED, 1f, 1.3f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pose une bombe qui explose après 4 s : %.0f dégâts physiques, +25%% par attaque ou sort sur la cible (explose aussitôt à 4 : %.0f). "
                    + "Passif : les ennemis tués par une attaque explosent (%.0f dégâts magiques).", dmg(s), dmg(s) * 2, passive(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_tristana", "Tir à impact", Material.FIRE_CHARGE, AbilitySlot.R,
                    new double[]{100, 100, 100}, 6.8, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 225, 275, 325) + 0.70 * s.getBonusAD() + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, getAutoAttackRange());
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s), push = Kit.at(getLevel(), 6, 8, 10);
            int stun = (int) Kit.at(getLevel(), 8, 11, 14);
            Kit.later(5, () -> {
                if (!Kit.alive(c) || !Kit.alive(e)) return;
                Location from = c.getLocation(), eye = c.getEyeLocation();
                Vector dir = e.getLocation().add(0, 1, 0).toVector().subtract(eye.toVector());
                Fx.thrust(eye, dir, 2.2, 1.4, FIRE); // flamme de bouche
                Fx.scatter(eye.clone().add(Kit.flat(dir)).subtract(0, 1, 0), 1.3, Material.LIGHT_GRAY_STAINED_GLASS, 8);
                TargetingUtil.launchHoming(c, eye, e, 20, new ItemStack(Material.MAGMA_BLOCK), 1.7f, null, true, () -> { // boulet énorme
                    Set<LivingEntity> hit = new HashSet<>(Kit.enemies(c, e.getLocation(), 2));
                    hit.add(e);
                    Kit.magic(c, e, dmg);
                    addCharge(c, e);
                    for (var x : hit) {
                        if (!Kit.alive(x)) continue;
                        Kit.stun(x, stun);
                        if (x.equals(e) || Kit.isChampion(x)) Fx.trail(x, FIRE, (int) (push / 15 * 20) + 1);
                        Kit.knockback(x, from, push, 15);
                        Kit.reveal(c, x, stun);
                    }
                    Fx.explode(e.getLocation(), 2, FIRE, Material.BLACK_CONCRETE);
                });
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.9f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boulet de canon : %.0f dégâts magiques, repousse la cible et ses voisins de %.0f blocs et les étourdit.",
                    dmg(s), Kit.at(getLevel(), 6, 8, 10));
        }
    }
}
