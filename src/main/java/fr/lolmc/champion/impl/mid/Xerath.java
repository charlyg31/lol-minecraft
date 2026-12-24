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

/** Xerath, valeurs du wiki LoL. */
public final class Xerath extends BaseChampion {

    private long surgeReady = 0; // Afflux de mana disponible à partir de

    public Xerath() {
        super("xerath", "Xerath", ChampionRole.MID,
                new ChampionStats(575, 55, 0, 22, 30, 0.658, 0, 340, 5.25, 5.5));
        getStats().setGrowthStats(106, 3, 4.7, 1.3, 0.0136, 0.55);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 400, 22, 6.85, 0.8);
    }

    @Override public void onUnitKill(Player c, LivingEntity victim) { surgeReady -= 3500; }
    @Override public void onTakedown(Player c, Player victim, boolean kill) { if (kill) surgeReady -= 3500; }

    /** Une canalisation est en cours : les autres sorts sont bloqués. */
    private boolean busy(int slot) {
        return slot != 1 && getAbility(1) instanceof Q q && q.channel != null
                || slot != 4 && getAbility(4) instanceof R r && r.channel != null;
    }

    class AA extends BasicAttackAbility {
        AA() { super("xerath", Material.LAPIS_LAZULI, 6.55, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            double mana = Kit.byLevel(c, 30, 195) * (Kit.isChampion(t) ? 2 : 1);
            var res = getResourceSystem();
            if (now < surgeReady || res.getCurrent() + mana > res.getMax()) return; // Afflux de mana
            surgeReady = now + 16000;
            Kit.resource(c, mana);
            Kit.impact(t, Material.LIGHT_BLUE_STAINED_GLASS);
        }
    }

    class Q extends BaseAbility {
        private BukkitTask channel;
        private long since = 0;
        Q() {
            super("q_xerath", "Rayon arcanique", Material.LIGHTNING_ROD, AbilitySlot.Q,
                    new double[]{9, 8, 7, 6, 5}, 14.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{80, 90, 100, 110, 120};
            previewLine(14.5, 1.45);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 110, 150, 190, 230) + 0.90 * s.getFinalAP(); }
        private double reach() { return 7 + 7.5 * Math.min(1, (System.currentTimeMillis() - since) / 1500.0); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (busy(1)) { cancelCast(); return; }
            if (channel != null) { fire(c, s); return; }
            deferCooldown(); overrideCost(0);
            since = System.currentTimeMillis();
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.4f);
            channel = Kit.channel(c, 60, 5, false, i -> {
                Kit.slow(c, 0.40 * Math.min(1, i / 6.0), 6);
                Kit.disarm(c, 6);
                Kit.msg(c, String.format("⚡ Portée : %.1f blocs", reach()), NamedTextColor.AQUA);
                Kit.beam(c.getEyeLocation().subtract(0, 0.6, 0), Kit.facing(c), reach(), Material.LIGHT_BLUE_STAINED_GLASS, 5);
            }, done -> { // non tiré ou interrompu : la moitié du mana revient
                end(c, s);
                if (Kit.hasChampion(c)) Kit.resource(c, Kit.at(getLevel(), 40, 45, 50, 55, 60));
            });
        }
        private void end(Player c, ChampionStats s) {
            if (channel != null) channel.cancel();
            channel = null;
            clearCostOverride();
            triggerCooldown(c, s);
        }
        private void fire(Player c, ChampionStats s) {
            double range = reach(), dmg = dmg(s);
            Vector dir = Kit.facing(c);
            end(c, s);
            Kit.slow(c, 0.95, 11);
            Kit.disarm(c, 11);
            Kit.later(11, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Location from = c.getLocation();
                for (double y : new double[]{0.5, 1.2}) Kit.beam(from.clone().add(0, y, 0), dir, range, Material.BLUE_STAINED_GLASS, 7);
                Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.9f, 1.7f);
                for (LivingEntity e : Kit.inLine(c, from, dir, range, 0.725)) Kit.magic(c, e, dmg);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge un rayon (portée de 7 à 14,5 blocs en 1,5 s), relance pour tirer : %.0f dégâts magiques en ligne. Non tiré après 3 s : la moitié du mana est rendue.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_xerath", "Œil de la destruction", Material.ENDER_EYE, AbilitySlot.W,
                    new double[]{14, 13, 12, 11, 10}, 10, 2.75, DamageType.MAGICAL);
            resourceCosts = new double[]{80, 90, 100, 110, 120};
            previewCircle(10, 2.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 85, 120, 155, 190) + 0.65 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (busy(2)) { cancelCast(); return; }
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.60, 0.65, 0.70, 0.75, 0.80);
            Location at = Kit.ground(c, 10);
            Kit.ring(at, 1.25, Material.BLUE_STAINED_GLASS, 11);
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 0.8f);
            Kit.blast(c, at, 2.75, 11, Material.LIGHT_BLUE_STAINED_GLASS, l -> {
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.6f);
                for (LivingEntity e : l) {
                    boolean mid = Kit.flatDistance(at, e.getLocation()) <= 1.6;
                    Kit.magic(c, e, mid ? dmg * 1.667 : dmg);
                    Kit.slow(e, 0.25, 50);
                    if (mid) Kit.slowDecaying(e, slow, 50);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Explosion : %.0f dégâts magiques et ralentissement de 25%% (2,5 s). Au centre : %.0f dégâts et ralentissement de %.0f%% décroissant.",
                    dmg(s), dmg(s) * 1.667, Kit.at(getLevel(), 60, 65, 70, 75, 80));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_xerath", "Orbe d'électrocution", Material.HEART_OF_THE_SEA, AbilitySlot.E,
                    new double[]{13, 12.5, 12, 11.5, 11}, 11.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewLine(11.25, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 100, 130, 160, 190) + 0.45 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (busy(3)) { cancelCast(); return; }
            double dmg = dmg(s);
            Location from = c.getLocation();
            Kit.shot(c, 11.25, 0.6, 14, false, Material.HEART_OF_THE_SEA, e -> {
                double f = Math.min(1, Kit.flatDistance(from, e.getLocation()) / 11.25);
                Kit.magic(c, e, dmg);
                Kit.stun(e, (int) Math.round(15 + 30 * f));
            }, null);
            Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 1f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Orbe : %.0f dégâts magiques et étourdissement de 0,75 à 2,25 s selon la distance parcourue.", dmg(s));
        }
    }

    class R extends BaseAbility {
        private BukkitTask channel;
        private int shots = 0, fired = 0, power = 0;
        private long nextAt = 0;
        R() {
            super("r_xerath", "Rite arcanique", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{130, 115, 100}, 50, 2, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(50, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 170, 220, 270) + 0.45 * s.getFinalAP(); }
        private double bonus(ChampionStats s) { return Kit.at(getLevel(), 20, 25, 30) + 0.05 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (busy(4)) { cancelCast(); return; }
            if (channel != null) { deferCooldown(); shoot(c, s); return; }
            shots = (int) Kit.at(getLevel(), 4, 5, 6); fired = 0; power = 0;
            nextAt = System.currentTimeMillis() + 500;
            deferCooldown(); overrideCost(0);
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 0.6f);
            channel = Kit.channel(c, 200, 10, true, i -> {
                if (i >= 3 && c.isSneaking()) { end(c, s); return; } // s'accroupir met fin au rite
                Kit.disarm(c, 11);
                Kit.msg(c, "☄ Tirs restants : " + (shots - fired), NamedTextColor.AQUA);
                Kit.ring(c.getLocation(), 1.2, Material.BLUE_STAINED_GLASS, 12);
            }, done -> end(c, s));
        }
        private void end(Player c, ChampionStats s) {
            if (channel == null) return;
            channel.cancel(); channel = null;
            clearCostOverride();
            triggerCooldown(c, s);
            if (fired == 0) reduceCooldown(c, getRemainingCooldown(c) / 2);
        }
        private void shoot(Player c, ChampionStats s) {
            long now = System.currentTimeMillis();
            if (now < nextAt) { cancelCast(); return; }
            nextAt = now + 627;
            fired++;
            double base = dmg(s), bonus = bonus(s);
            int maxPower = shots - 1;
            Location at = Kit.ground(c, 50);
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.7f);
            Kit.blast(c, at, 2, 13, Material.BLUE_STAINED_GLASS, l -> {
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
                double dmg = base + bonus * power;
                for (LivingEntity e : l) {
                    Kit.magic(c, e, dmg);
                    if (Kit.isChampion(e)) power = Math.min(maxPower, power + 1);
                }
            });
            if (fired >= shots) end(c, s);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Canalise 10 s sans bouger (s'accroupir : arrêter) : relance jusqu'à %.0f fois pour tirer à très longue portée, %.0f dégâts magiques chacun, +%.0f par champion déjà touché.",
                    Kit.at(getLevel(), 4, 5, 6), dmg(s), bonus(s));
        }
    }
}
