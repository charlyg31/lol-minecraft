package fr.lolmc.champion.impl.adc;

import java.util.List;
import java.util.ArrayList;
import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Ezreal, valeurs du wiki LoL. */
public final class Ezreal extends BaseChampion {

    /** Trait d'énergie dorée. */
    private static final List<Fx.Part> BOLT = List.of(
            new Fx.Part(Material.GLOWSTONE, 0, 0, 0, 0.22, 0.22, 1.1), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, -0.1, 0.45, 0.45, 1.4),
            new Fx.Part(Material.LIGHT_BLUE_CONCRETE, 0, 0, 0.7, 0.14, 0.14, 0.4), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, -0.9, 0.9, 0.08, 0.5));
    /** Orbe de Flux essentiel : noyau clair et anneaux croisés. */
    private static final List<Fx.Part> ORB = List.of(
            new Fx.Part(Material.SEA_LANTERN, 0, 0, 0, 0.45, 0.45, 0.45), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, 0, 0.9, 0.9, 0.9),
            new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0, 1.3, 0.08, 0.08), new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0, 0.08, 1.3, 0.08),
            new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, 0, 0.8, 0.8, 0.8, 0.78));
    /** Croissant d'énergie large de 3,2 blocs, pointes vers l'arrière. */
    private static final List<Fx.Part> ARC = arcParts();
    private static List<Fx.Part> arcParts() {
        List<Fx.Part> l = new ArrayList<>();
        for (int k = -5; k <= 5; k++) {
            double u = k / 5.0, x = u * 1.6, z = -1.4 * u * u, h = 1.7 - 1.1 * Math.abs(u);
            l.add(new Fx.Part(Math.abs(k) % 2 == 0 ? Material.YELLOW_STAINED_GLASS : Material.ORANGE_STAINED_GLASS, x, 0, z, 0.34, h, 0.6));
            if (Math.abs(k) < 5) l.add(new Fx.Part(Material.GLOWSTONE, x, 0, z + 0.3, 0.34, h * 0.45, 0.16));
        }
        return l;
    }
    /** Fait avancer un modèle à {@code perTick} blocs par tick ; à retirer à l'arrêt du projectile. */
    private static Fx.Model fly(Location from, Vector dir, double perTick, double range, double scale, List<Fx.Part> parts) {
        int ticks = (int) Math.ceil(range / perTick);
        Location look = from.clone().setDirection(dir);
        Vector step = dir.clone().normalize().multiply(perTick);
        Fx.Model m = Fx.model(from, look.getYaw(), scale, ticks + 2, parts);
        m.pose(look.getYaw(), look.getPitch(), scale, 1);
        Kit.repeat(0, 1, ticks, i -> { if (m.alive()) m.move(from.clone().add(step.clone().multiply(i + 1))); });
        return m;
    }

    // Force grandissante
    private int force = 0;
    private long forceUntil = 0;
    private double asApplied = 0;
    // Flux essentiel
    private LivingEntity marked;
    private long markUntil = 0;
    private List<Display> markFx = new ArrayList<>();

    public Ezreal() {
        super("ezreal", "Ezreal", ChampionRole.ADC,
                new ChampionStats(600, 60, 0, 24, 33, 0.625, 0, 325, 5.5, 4));
        getStats().setGrowthStats(102, 3.75, 4.2, 1.1, 0.025, 0.65);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(4, ResourceSystem.ResourceType.MANA, 375, 70, 8.5, 1);
    }

    private void updateForce() {
        if (System.currentTimeMillis() >= forceUntil) force = 0;
        double want = 0.10 * force;
        getStats().addBonusAttackSpeed(want - asApplied);
        asApplied = want;
    }
    private void addForce() {
        updateForce();
        force = Math.min(5, force + 1);
        forceUntil = System.currentTimeMillis() + 6000;
        updateForce();
    }
    @Override public void onTick(Player self) { updateForce(); }
    @Override public void onDeath(Player self, Player killer) { force = 0; updateForce(); marked = null; Fx.clear(markFx); }

    private boolean isMarked(LivingEntity e) { return e.equals(marked) && System.currentTimeMillis() < markUntil; }
    /** Fait exploser Flux essentiel. {@code spellCost} : coût du sort déclencheur, ou -1 pour une attaque. */
    private void detonate(Player c, LivingEntity e, double spellCost) {
        if (!isMarked(e)) return;
        marked = null;
        Fx.clear(markFx);
        Kit.magic(c, e, ((W) getAbility(2)).dmg(getStats()));
        if (spellCost >= 0) Kit.resource(c, 60 + spellCost);
        Fx.explode(e.getLocation(), 1.6, Material.YELLOW_STAINED_GLASS, Material.GLOWSTONE);
        Kit.sound(c, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1f, 1.4f);
    }

    class AA extends BasicAttackAbility {
        AA() { super("ezreal", Material.BOW, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { detonate(c, t, -1); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_ezreal", "Tir mystique", Material.SPECTRAL_ARROW, AbilitySlot.Q,
                    new double[]{5.5, 5.25, 5, 4.75, 4.5}, 12, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{28, 31, 34, 37, 40};
            previewLine(12, 1.2);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 20, 45, 70, 95, 120) + 1.30 * s.getFinalAD() + 0.40 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), cost = getResourceCost();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1f, 1.6f);
                Location from = c.getEyeLocation();
                Fx.Model bolt = fly(from, from.getDirection(), 1, 12, 1.1, BOLT);
                Kit.shotFrom(c, from, from.getDirection(), 12, 0.6, 20, false, null, null, e -> {
                    addForce();
                    Fx.scatter(e.getLocation().add(0, 0.8, 0), 0.9, Material.YELLOW_STAINED_GLASS, 8);
                    detonate(c, e, cost);
                    Kit.phys(c, e, dmg);
                    Kit.onHitEffects(c, e);
                    for (int i = 1; i <= 4; i++) Ezreal.this.getAbility(i).reduceCooldown(c, 1.5);
                }, (hits, end) -> bolt.remove());
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projectile : %.0f dégâts physiques et effets à l'impact. S'il touche, toutes les recharges baissent de 1,5 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_ezreal", "Flux essentiel", Material.GLOWSTONE_DUST, AbilitySlot.W,
                    new double[]{8, 8, 8, 8, 8}, 12, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewLine(12, 1.6);
        }
        double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 135, 190, 245, 300) + 1.15 * s.getBonusAD() + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Vector dir = c.getEyeLocation().getDirection();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
                // Traverse les sbires : ne colle qu'à un champion ou à un monstre épique
                Location from = c.getEyeLocation();
                Fx.Model orb = fly(from, dir, 0.85, 12, 1, ORB);
                Kit.shotFrom(c, from, dir, 12, 0.8, 17, false, null,
                        e -> Kit.isChampion(e) || Kit.isEpic(e), e -> {
                            addForce();
                            marked = e; markUntil = System.currentTimeMillis() + 4000;
                            Fx.clear(markFx); // une seule cible marquée à la fois
                            markFx.addAll(Fx.ringOn(e, 0.9, Material.YELLOW_STAINED_GLASS, 80));
                            markFx.addAll(Fx.itemOn(e, Material.GLOWSTONE, 2.8, 0.45, 80));
                        }, (hits, end) -> orb.remove());
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Marque un champion ou un monstre épique 4 s. La prochaine attaque ou compétence le fait exploser : %.0f dégâts magiques. Une compétence rend 60 mana plus son coût.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ezreal", "Transfert arcanique", Material.ENDER_PEARL, AbilitySlot.E,
                    new double[]{26, 23, 20, 17, 14}, 4.75, 0, DamageType.MAGICAL);
            resourceCost = 70;
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 80, 130, 180, 230, 280) + 0.60 * s.getBonusAD() + 0.75 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), cost = getResourceCost();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location left = c.getLocation();
                Kit.blink(c, 4.75);
                Fx.pillar(left, 0.8, 2.4, Material.YELLOW_STAINED_GLASS, 10); // départ
                Fx.scatter(left, 1, Material.GLOWSTONE, 6);
                Fx.wave(c.getLocation(), 1.3, Material.LIGHT_BLUE_STAINED_GLASS, 8); // arrivée
                Fx.rise(c, Material.YELLOW_STAINED_GLASS, 6);
                Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.4f);
                LivingEntity best = null;
                double bestD = 1e9;
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 7.5)) {
                    double d = isMarked(e) ? -1 : e.getLocation().distance(c.getLocation());
                    if (d < bestD) { bestD = d; best = e; }
                }
                if (best == null) return;
                LivingEntity e = best;
                Kit.homing(c, e, 20, Material.SPECTRAL_ARROW, () -> {
                    addForce();
                    Fx.cut(e, Material.YELLOW_STAINED_GLASS, 2);
                    detonate(c, e, cost);
                    Kit.magic(c, e, dmg);
                    Kit.reveal(c, e, 20);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Téléportation courte, puis un trait frappe l'ennemi le plus proche (la cible marquée d'abord) : %.0f dégâts magiques.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_ezreal", "Arc térébrant", Material.BLAZE_POWDER, AbilitySlot.R,
                    new double[]{120, 105, 90}, 0, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(40, 3.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 350, 600, 850) + 1.10 * s.getBonusAD() + 1.20 * s.getFinalAP(); }
        private double small(ChampionStats s) { return Kit.at(getLevel(), 150, 225, 300) + s.getBonusAD() + 1.10 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), small = small(s), cost = getResourceCost();
            Vector dir = Kit.facing(c);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.4f);
            // Lancer d'une seconde, puis un arc qui traverse les murs et toute la carte
            float yaw = (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
            Fx.orbit(c, Material.GLOWSTONE_DUST, 4, 1.4, 20);
            // L'arc se forme devant lui ; deux lignes au sol montrent la largeur du tir
            Fx.Model bow = Fx.model(c.getLocation().add(0, 1.1, 0).add(dir.clone().multiply(1.6)), yaw, 0.1, 22, ARC);
            Fx.Model lane = Fx.model(c.getLocation(), yaw, 1, 22, List.of(
                    new Fx.Part(Material.YELLOW_STAINED_GLASS, 1.6, 0.06, 20, 0.1, 0.06, 40), new Fx.Part(Material.YELLOW_STAINED_GLASS, -1.6, 0.06, 20, 0.1, 0.06, 40)));
            Kit.channel(c, 20, 1, true, i -> bow.pose(yaw, 0, 0.1 + 0.045 * i, 1), done -> {
                bow.remove(); lane.remove();
                if (!done) return;
                Location pos = c.getLocation();
                Fx.Model arc = Fx.model(pos.clone().add(0, 1.1, 0), yaw, 1, 254, ARC);
                Fx.wave(pos, 1.8, Material.YELLOW_STAINED_GLASS, 8);
                Set<UUID> hit = new HashSet<>();
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1f, 0.7f);
                Kit.repeat(0, 1, 250, i -> {
                    if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld())) { arc.remove(); return; }
                    pos.add(dir);
                    if (!pos.isChunkLoaded() || i == 249) arc.remove(); // sorti de la carte
                    else if (arc.alive()) arc.move(pos.clone().add(0, 1.1, 0));
                    for (LivingEntity e : Kit.enemies(c, pos, 4)) {
                        if (Kit.flatDistance(e.getLocation(), pos) > 2.1 || !hit.add(e.getUniqueId())) continue;
                        addForce();
                        Fx.explode(e.getLocation(), 1.4, Material.ORANGE_STAINED_GLASS, Material.GLOWSTONE);
                        detonate(c, e, cost);
                        Kit.magic(c, e, Kit.isChampion(e) || Kit.isEpic(e) ? dmg : small);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 1 s, arc qui traverse toute la carte : %.0f dégâts magiques (%.0f aux sbires et monstres).", dmg(s), small(s));
        }
    }
}
