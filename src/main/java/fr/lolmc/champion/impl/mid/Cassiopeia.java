package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Cassiopeia, valeurs du wiki LoL. */
public final class Cassiopeia extends BaseChampion {

    // Passif Grâce serpentine : bonus de vitesse plus efficaces selon le niveau
    private double appliedGrace = 0;
    private final Map<UUID, Long> poisoned = new HashMap<>();
    private final Map<UUID, BukkitTask> blastDots = new HashMap<>();

    public Cassiopeia() {
        super("cassiopeia", "Cassiopeia", ChampionRole.MID,
                new ChampionStats(610, 53, 0, 18, 32, 0.647, 0, 335, 5.5, 5.5));
        getStats().setGrowthStats(98, 3, 4.7, 1.3, 0.015, 0.5);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("cassiopeia", Material.SPIDER_EYE, 6.8, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W());
        setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 450, 40, 8, 0.8);
    }

    private double lvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }
    private void poison(LivingEntity e, int ticks) {
        poisoned.merge(e.getUniqueId(), System.currentTimeMillis() + ticks * 50L, Math::max);
    }
    private boolean isPoisoned(LivingEntity e) { return poisoned.getOrDefault(e.getUniqueId(), 0L) > System.currentTimeMillis(); }

    @Override public void onTick(Player self) {
        double want = lvl(0.05, 0.356);
        if (want != appliedGrace) { getStats().addMsBonusEfficiency(want - appliedGrace); appliedGrace = want; }
        poisoned.values().removeIf(t -> t < System.currentTimeMillis());
    }

    class Q extends BaseAbility {
        Q() {
            super("q_cassiopeia", "Bombe nocive", Material.POISONOUS_POTATO, AbilitySlot.Q,
                    new double[]{3.5, 3.5, 3.5, 3.5, 3.5}, 8.5, 2, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewCircle(8.5, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 100, 135, 170, 205) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), ms = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            Location at = Kit.ground(c, 8.5);
            Kit.sound(c, Sound.ENTITY_SPIDER_AMBIENT, 0.8f, 1.4f);
            Kit.blast(c, at, 2, 13, Material.GREEN_STAINED_GLASS, l -> { // incantation 0,25 s et délai 0,4 s
                boolean champion = false;
                for (var e : l) {
                    champion |= Kit.isChampion(e);
                    poison(e, 60);
                    // Un nouveau poison remplace le précédent
                    BukkitTask old = blastDots.put(e.getUniqueId(), Kit.dot(c, e, dmg, 7, 9, DmgType.MAGICAL));
                    if (old != null) old.cancel();
                }
                if (champion && Kit.alive(c)) Kit.speedDecaying(c, ms, 60);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Explosion toxique : empoisonne 3 s pour %.0f dégâts magiques. Toucher un champion accélère Cassiopeia de %.0f%%.",
                    dmg(s), Kit.at(getLevel(), 30, 35, 40, 45, 50));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_cassiopeia", "Miasmes", Material.LINGERING_POTION, AbilitySlot.W,
                    new double[]{24, 22, 20, 18, 16}, 7, 2, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
            previewCircle(7, 2);
        }
        private double dps(ChampionStats s) { return Kit.at(getLevel(), 20, 25, 30, 35, 40) + 0.10 * s.getFinalAP(); }
        private double slow() { return Kit.at(getLevel(), 0.40, 0.50, 0.60, 0.70, 0.80); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double tick = dps(s) / 4, slow = slow();
            Location aim = Kit.ground(c, 7);
            double dist = Math.max(5, Kit.flatDistance(c.getLocation(), aim));
            // 7 jets en arc de cercle devant elle
            List<Location> spots = new ArrayList<>();
            for (int i = -3; i <= 3; i++) {
                Location p = c.getLocation().add(Kit.facing(c).rotateAroundY(Math.toRadians(15 * i)).multiply(dist));
                p.setY(aim.getY());
                spots.add(p);
            }
            Kit.sound(c, Sound.ENTITY_LLAMA_SPIT, 1f, 0.6f);
            Kit.later(5 + (int) (dist / 30 * 20), () -> {
                List<BlockDisplay> clouds = new ArrayList<>();
                for (Location p : spots) clouds.add(Kit.display(p, Material.GREEN_STAINED_GLASS, 2.6f, 0.2f));
                Kit.repeat(0, 5, 20, i -> {
                    if (i == 19) { clouds.forEach(BlockDisplay::remove); return; }
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    Set<LivingEntity> in = new LinkedHashSet<>();
                    for (Location p : spots) in.addAll(Kit.enemies(c, p, 2));
                    for (var e : in) {
                        poison(e, 10);
                        Kit.slow(e, slow * (1 - i / 19.0), 7);
                        Kit.magic(c, e, tick);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Nuages toxiques en arc pendant 5 s : %.0f dégâts magiques par seconde, poison et ralentissement de %.0f%% (dégressif).", dps(s), 100 * slow());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_cassiopeia", "Morsure fatale", Material.GHAST_TEAR, AbilitySlot.E,
                    new double[]{0.75, 0.75, 0.75, 0.75, 0.75}, 7, 0, DamageType.MAGICAL);
            resourceCost = 45;
        }
        private double base(ChampionStats s) { return lvl(50, 120) + 0.20 * s.getFinalAP(); }
        private double bonus(ChampionStats s) { return Kit.at(getLevel(), 20, 45, 70, 95, 120) + 0.45 * s.getFinalAP(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 0.10, 0.115, 0.13, 0.145, 0.16) * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 7.65);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible", NamedTextColor.GRAY); return; }
            double base = base(s), bonus = bonus(s), heal = heal(s), cost = getResourceCost();
            Kit.sound(c, Sound.ENTITY_CAT_HISS, 0.5f, 1.6f);
            Kit.homing(c, e, 25, Material.GHAST_TEAR, () -> {
                if (!Kit.alive(e)) return;
                boolean venom = isPoisoned(e);
                Kit.magic(c, e, base + (venom ? bonus : 0));
                if (venom) {
                    Kit.impact(e, Material.LIME_STAINED_GLASS);
                    Kit.heal(c, c, Kit.isChampion(e) || Kit.isEpic(e) ? heal : heal / 4);
                }
                if (!Kit.alive(e)) Kit.resource(c, cost); // coup fatal : mana rendu
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts magiques. Cible empoisonnée : %.0f de plus et %.0f PV rendus. Le mana est rendu si la cible meurt.", base(s), bonus(s), heal(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_cassiopeia", "Regard de la Méduse", Material.ENDER_EYE, AbilitySlot.R,
                    new double[]{120, 100, 80}, 8.5, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(8.5, 7);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 125, 225, 325) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.slow(c, 0.95, 10); // immobile pendant l'incantation
            Kit.sound(c, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.7f, 1.3f);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                for (int a = -30; a <= 30; a += 15)
                    Kit.beam(c.getEyeLocation(), Kit.facing(c).rotateAroundY(Math.toRadians(a)), 8.5, Material.LIME_STAINED_GLASS, 6);
                for (var e : Kit.cone(c, 8.5, 80)) {
                    boolean facing = Kit.flat(e.getLocation().getDirection()).dot(Kit.toward(e.getLocation(), c.getLocation())) > 0;
                    Kit.magic(c, e, dmg);
                    if (facing) Kit.stun(e, 40); else Kit.slow(e, 0.40, 40);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cône de %.0f dégâts magiques : pétrifie 2 s les ennemis qui la regardent, ralentit les autres de 40%%.", dmg(s));
        }
    }
}
