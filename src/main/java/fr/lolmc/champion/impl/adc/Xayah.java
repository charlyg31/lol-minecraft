package fr.lolmc.champion.impl.adc;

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
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Xayah, valeurs du wiki LoL. */
public final class Xayah extends BaseChampion {

    /** Plume plantée au sol pendant 6 s. */
    private record Feather(Location at, BlockDisplay display) {}
    private final List<Feather> feathers = new ArrayList<>();

    // Passif Plumes perçantes : attaques qui lancent une plume
    private int cuts = 0;
    private long cutsUntil = 0;
    private long plumageUntil = 0; // W

    public Xayah() {
        super("xayah", "Xayah", ChampionRole.ADC,
                new ChampionStats(630, 60, 0, 25, 33, 0.658, 0, 330, 5.25, 3.25));
        getStats().setGrowthStats(107, 3, 4.2, 1.1, 0.039, 0.75);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.25, ResourceSystem.ResourceType.MANA, 340, 40, 8.25, 0.8);
    }

    private void plant(Location end) {
        Location at = end.clone();
        for (int i = 0; i < 4 && !at.clone().subtract(0, 0.6, 0).getBlock().getType().isSolid(); i++) at.subtract(0, 0.5, 0);
        Feather f = new Feather(at, Kit.display(at, Material.PURPLE_CONCRETE, 0.15f, 0.7f));
        feathers.add(f);
        Kit.later(120, () -> { if (feathers.remove(f)) f.display().remove(); });
    }
    private void clearFeathers() {
        for (Feather f : feathers) f.display().remove();
        feathers.clear();
    }

    @Override public void onAbilityCast(Player self, int slot) {
        long now = System.currentTimeMillis();
        cuts = Math.min(5, (now < cutsUntil ? cuts : 0) + 3);
        cutsUntil = now + 8000;
    }
    @Override public void onDeath(Player self, Player killer) { clearFeathers(); cuts = 0; plumageUntil = 0; }

    class AA extends BasicAttackAbility {
        AA() { super("xayah", Material.FEATHER, 6.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (now < plumageUntil) { // Plumage mortel : seconde lame
                Kit.phys(c, t, 0.25 * dmg);
                if (Kit.isChampion(t)) Kit.speed(c, 0.30, 30);
            }
            if (cuts <= 0 || now >= cutsUntil) return;
            cuts--;
            double side = Kit.byStep(c, new int[]{7, 13}, 0.35, 0.45, 0.55) * Math.max(s.getFinalAD(), dmg); // critique compris
            Vector dir = Kit.toward(c.getLocation(), t.getLocation());
            Kit.shotFrom(c, c.getLocation().add(0, 1.1, 0), dir, 10, 0.6, 40, true, Material.FEATHER,
                    e -> !e.equals(t), e -> Kit.phys(c, e, side), (hits, at) -> plant(at));
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_xayah", "Dagues jumelles", Material.IRON_SWORD, AbilitySlot.Q,
                    new double[]{10, 9.5, 9, 8.5, 8}, 11, 0, DamageType.PHYSICAL);
            resourceCost = 35;
            previewLine(11, 1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 45, 60, 75, 90, 105) + 0.50 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            // Incantation raccourcie par la vitesse d'attaque bonus (0,25 à 0,1 s)
            int delay = (int) Math.round(Math.max(2, 5 - 3 * Math.min(1, s.getBonusAttackSpeedRatio())));
            Kit.repeat(delay, 3, 2, i -> {
                if (!Kit.alive(c)) return;
                boolean[] first = {true};
                Kit.shotFrom(c, c.getLocation().add(0, 1.1, 0), dir, 11, 0.5, 25, true, Material.FEATHER, null, e -> {
                    Kit.phys(c, e, first[0] ? dmg : 0.50 * dmg);
                    first[0] = false;
                }, (hits, at) -> plant(at));
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance deux dagues : %.0f dégâts physiques chacune (moitié après le premier ennemi). Elles laissent deux plumes au sol.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_xayah", "Plumage mortel", Material.PURPLE_DYE, AbilitySlot.W,
                    new double[]{18, 17, 16, 15, 14}, 0, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{60, 55, 50, 45, 40};
        }
        private double haste() { return Kit.at(getLevel(), 0.35, 0.40, 0.45, 0.50, 0.55); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            plumageUntil = System.currentTimeMillis() + 4000;
            Kit.attackSpeed(c, haste(), 80);
            for (Player a : Kit.allies(c, c.getLocation(), 10, false))
                if (Kit.champ(a).getId().equals("rakan")) Kit.attackSpeed(a, haste(), 80);
            Kit.ring(c.getLocation(), 1.2, Material.PURPLE_STAINED_GLASS, 15);
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 4 s : +%.0f%% de vitesse d'attaque et une seconde lame à 25%% des dégâts ; toucher un champion donne +30%% de vitesse.", haste() * 100);
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_xayah", "Appel des lames", Material.PRISMARINE_SHARD, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 20;
        }
        private double dmg(ChampionStats s) {
            return (Kit.at(getLevel(), 50, 65, 80, 95, 110) + 0.40 * s.getBonusAD()) * (1 + 0.50 * Math.min(1, s.getFinalCritChance()));
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            feathers.removeIf(f -> { if (f.at().getWorld().equals(c.getWorld())) return false; f.display().remove(); return true; });
            if (feathers.isEmpty()) { cancelCast(); Kit.msg(c, "Aucune plume au sol", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Location to = c.getLocation().add(0, 1, 0);
            Map<UUID, Integer> hits = new HashMap<>();
            for (Feather f : new ArrayList<>(feathers)) {
                Location from = f.at().clone().add(0, 0.8, 0);
                Vector dir = to.toVector().subtract(from.toVector());
                double dist = Math.max(0.5, dir.length());
                Kit.shotFrom(c, from, dir, dist, 0.8, 40, true, Material.FEATHER, null, e -> {
                    int n = hits.merge(e.getUniqueId(), 1, Integer::sum);
                    // Chaque plume suivante inflige 5 % de moins, jusqu'à 10 %
                    double d = dmg * Math.max(0.10, 1 - 0.05 * (n - 1));
                    Kit.phys(c, e, Kit.isMinion(e) ? 0.50 * d : d);
                    if (n == 3) { Kit.root(e, 25); Kit.impact(e, Material.PURPLE_STAINED_GLASS); }
                }, null);
            }
            clearFeathers();
            Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rappelle toutes les plumes : %.0f dégâts physiques par plume (dégressif, moitié aux sbires). Trois plumes ou plus immobilisent 1,25 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_xayah", "Rafale de plumes", Material.PHANTOM_MEMBRANE, AbilitySlot.R,
                    new double[]{140, 120, 100}, 10.6, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 300, 400) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            // Intouchable 1,5 s : elle bouge, mais n'attaque pas et ne lance aucun sort
            Kit.untargetable(c, 30);
            Kit.disarm(c, 30);
            Kit.silence(c, 30);
            Kit.msg(c, "🪶 Intouchable", NamedTextColor.LIGHT_PURPLE);
            Kit.ring(c.getLocation(), 1.5, Material.PURPLE_STAINED_GLASS, 30);
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 0.7f);
            Kit.later(20, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Set<UUID> hit = new HashSet<>(); // la rafale ne blesse chaque ennemi qu'une fois
                for (int i = -2; i <= 2; i++) {
                    Vector dir = Kit.facing(c).rotateAroundY(Math.toRadians(7.5 * i));
                    Kit.shotFrom(c, c.getLocation().add(0, 1.1, 0), dir, 10.6, 0.7, 30, true, Material.FEATHER, null,
                            e -> { if (hit.add(e.getUniqueId())) Kit.phys(c, e, dmg); }, (hits, at) -> plant(at));
                }
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit, intouchable 1,5 s, et lance 5 plumes en cône : %.0f dégâts physiques. Les plumes restent au sol.", dmg(s));
        }
    }
}
