package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.List;

/** Graves, valeurs du wiki LoL. */
public final class Graves extends BaseChampion {

    // Passif Nouvelle destinée : deux cartouches puis rechargement ; le délai entre deux tirs est
    // réglé en ajustant la vitesse d'attaque
    private int shells = 2;
    private long lastShot = 0;
    private double asMult = 1;
    private int pellets = 4;
    private double extraPellet = 0;
    // Ruée vers l'or : cumuls de résistances
    private int grit = 0;
    private long gritUntil = 0;
    private double gritArmor = 0;

    public Graves() {
        super("graves", "Graves", ChampionRole.JUNGLE,
                new ChampionStats(625, 66, 0, 33, 33, 0.475, 0, 340, 4.25, 8));
        getStats().setGrowthStats(106, 4, 4.6, 1.1, 0.026, 0.7);
        setLolAttackRange(425);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 325, 40, 8, 0.7);
    }

    /** Cartouche explosive : corps rouge, culot de laiton. */
    private static List<Fx.Part> shellModel(double k, Material body) {
        return List.of(new Fx.Part(body, 0, 0, 0, 0.5 * k, 0.5 * k, 0.9 * k),
                new Fx.Part(Material.GOLD_BLOCK, 0, 0, -0.5 * k, 0.56 * k, 0.56 * k, 0.25 * k),
                new Fx.Part(Material.BLACK_CONCRETE, 0, 0, 0.5 * k, 0.36 * k, 0.36 * k, 0.25 * k),
                new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0, -1.0 * k, 0.36 * k, 0.36 * k, 0.9 * k));
    }
    /** Nuage de fumée : blocs opaques qui bouchent vraiment la vue. */
    private static final List<Fx.Part> SMOKE = List.of(
            new Fx.Part(Material.GRAY_WOOL, 0, 0.9, 0, 1.5, 1.3, 1.5, 0.3), new Fx.Part(Material.LIGHT_GRAY_WOOL, 1.1, 0.6, 0.3, 1.1, 1.0, 1.1, 0.5),
            new Fx.Part(Material.GRAY_WOOL, -1.0, 0.7, 0.5, 1.2, 1.1, 1.0, -0.4), new Fx.Part(Material.LIGHT_GRAY_WOOL, 0.2, 0.6, -1.2, 1.2, 1.0, 1.0, 0.2),
            new Fx.Part(Material.GRAY_STAINED_GLASS, 0.6, 1.6, 0.7, 1.0, 0.8, 1.0, 0.7), new Fx.Part(Material.GRAY_STAINED_GLASS, -0.7, 1.7, -0.5, 1.1, 0.8, 1.1, -0.6),
            new Fx.Part(Material.GRAY_STAINED_GLASS, 0, 0.7, 1.3, 1.1, 0.9, 0.9), new Fx.Part(Material.LIGHT_GRAY_STAINED_GLASS, 0.1, 2.2, 0.1, 0.9, 0.6, 0.9, 0.4));

    /** Modèle qui avance avec le projectile ; à retirer quand celui-ci s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double speed, double range, List<Fx.Part> parts) {
        Location l = from.clone().setDirection(dir);
        int ticks = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(from, l.getYaw(), 1, ticks + 3, parts);
        m.pose(l.getYaw(), l.getPitch(), 1, 1);
        Vector step = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, ticks, i -> m.move(from.clone().add(step.clone().multiply(i + 1))));
        return m;
    }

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

    private double reload(Player c) { return Kit.byLevel(c, 2.08, 1.4) / (1 + 0.5 * Math.min(1.5, bonusAS())); }
    /** Vitesse d'attaque des objets et effets, sans la croissance. */
    private double bonusAS() { return Math.max(0, getStats().getBonusAttackSpeedRatio() - getStats().growthAt(0.026)); }

    /** Délai avant la prochaine attaque : court s'il reste une cartouche, sinon le rechargement. */
    private void syncAS(Player c) {
        double fast = 0.8 / (1 + bonusAS()), load = reload(c);
        double delay = shells == 1 ? fast : shells == 0 ? load : (fast + load) / 2;
        double natural = 0.475 * (1 + getStats().getBonusAttackSpeedRatio());
        double want = 1 / delay / natural;
        if (Math.abs(want - asMult) < 1e-3) return;
        getStats().multiplyAS(want / asMult);
        asMult = want;
    }

    private void syncGrit(Player c) {
        double want = grit * Kit.at(Math.max(1, Kit.rank(c, 3)), 7, 10, 13, 16, 19);
        getStats().addBonusArmor(want - gritArmor);
        getStats().addBonusMR((want - gritArmor) * 0.5);
        gritArmor = want;
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        if (shells < 2 && now - lastShot >= reload(c) * 1000) {
            shells = 2;
            Kit.sound(c, Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 0.6f, 1.6f);
        }
        syncAS(c);
        if (grit > 0 && now > gritUntil) { grit = 0; syncGrit(c); }
    }

    @Override public void onDeath(Player c, Player killer) { shells = 2; grit = 0; syncGrit(c); syncAS(c); }

    /** Appelé au tir : consomme une cartouche et compte les plombs qui touchent selon la distance. */
    @Override public double basicAttackDamage(Player c, LivingEntity t, double ad, boolean crit) {
        shells = shells <= 0 ? 1 : shells - 1;
        lastShot = System.currentTimeMillis();
        syncAS(c);
        double d = Kit.flatDistance(c.getLocation(), t.getLocation());
        int total = crit ? 6 : 4;
        pellets = d <= 2.8 ? total : d <= 4.2 ? total - 1 : total / 2;
        double critMult = crit ? 1.5 + 0.5 * getStats().getBonusCritDamage() : 1;
        extraPellet = Kit.byLevel(c, 0.2331, 0.333) * ad * critMult;
        return Kit.byLevel(c, 0.70, 1.0) * ad * critMult + (pellets - 1) * extraPellet;
    }

    class AA extends BasicAttackAbility {
        AA() { super("graves", Material.CROSSBOW, 5.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            int hits = Math.max(1, pellets), spare = Math.max(0, 6 - hits) / 2;
            // Les plombs écartés touchent les ennemis voisins dans le cône
            double side = Kit.byLevel(c, 0.70, 1.0) * s.getFinalAD();
            Vector aim = Kit.toward(c.getLocation(), t.getLocation());
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 5.55)) {
                if (spare <= 0) break;
                if (e.equals(t) || Kit.toward(c.getLocation(), e.getLocation()).dot(aim) < 0.93) continue;
                Kit.phys(c, e, side);
                spare--; hits++;
            }
            if (getAbility(3).isOnCooldown(c)) getAbility(3).reduceCooldown(c, 0.5 * hits);
            if (pellets > 1 && !Kit.isChampion(t) && Kit.alive(t)) Kit.knockback(t, c.getLocation(), 0.6, 8);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fusil à deux cartouches : 4 plombs (6 en critique), plus forts de près. AD : %.0f.", s.getFinalAD());
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_graves", "Terminus", Material.GUNPOWDER, AbilitySlot.Q,
                    new double[]{13, 11.25, 9.5, 7.75, 6}, 8, 0, DamageType.PHYSICAL);
            resourceCost = 80;
            previewLine(8, 0.8);
        }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.55 * s.getBonusAD(); }
        private double second(ChampionStats s) {
            return Kit.at(getLevel(), 80, 125, 170, 215, 260) + Kit.at(getLevel(), 0.45, 0.60, 0.75, 0.90, 1.05) * s.getBonusAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double d1 = first(s), d2 = second(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Vector dir = Kit.facing(c);
                Location from = c.getLocation().add(0, 1.2, 0);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.6f);
                Fx.Model round = fly(from, dir, 30, 8, shellModel(0.8, Material.RED_CONCRETE));
                Kit.shotFrom(c, from, dir, 8, 0.4, 30, true, null, null, e -> Kit.phys(c, e, d1), (hit, end) -> {
                    double length = Kit.flatDistance(from, end);
                    // 2 s après le tir, ou aussitôt contre un mur
                    int fuse = length < 7.4 ? 5 : 40 - (int) Math.round(length / 1.5);
                    Location ground = end.clone().subtract(0, 1.15, 0);
                    round.remove();
                    Fx.Model bomb = Fx.model(end, c.getLocation().getYaw(), 1, fuse, shellModel(1.1, Material.RED_CONCRETE));
                    bomb.move(end.clone().subtract(0, 0.8, 0));
                    Fx.beam(ground, dir.clone().multiply(-1), Math.max(1, length), 0.5, Material.GRAY_CONCRETE_POWDER, null, fuse + 4); // traînée de poudre
                    Kit.ring(ground, 2.5, Material.ORANGE_STAINED_GLASS, Math.max(6, fuse));
                    Fx.disc(ground, 2.5, Material.ORANGE_STAINED_GLASS, fuse);
                    Kit.later(fuse, () -> {
                        if (!c.isOnline() || !Kit.hasChampion(c)) return;
                        List<LivingEntity> l = Kit.inLine(c, from, dir, length, 0.5);
                        for (LivingEntity e : Kit.enemies(c, end, 2.5)) if (!l.contains(e)) l.add(e);
                        for (LivingEntity e : l) Kit.phys(c, e, d2);
                        Fx.explode(ground, 2.5, Material.ORANGE_STAINED_GLASS, Material.GRAY_CONCRETE);
                        Fx.crack(ground, dir.clone().multiply(-1), Math.max(1, length), Material.MAGMA_BLOCK, 3); // la poudre s'embrase
                        end.getWorld().playSound(end, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.1f);
                    });
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Balle : %.0f dégâts physiques, puis explosion après 2 s (presque aussitôt contre un mur) : %.0f.", first(s), second(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_graves", "Écran de fumée", Material.GRAY_DYE, AbilitySlot.W,
                    new double[]{26, 24, 22, 20, 18}, 9.5, 2, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
            previewCircle(9.5, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 110, 160, 210, 260) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 9.5);
            double dmg = dmg(s);
            Kit.sound(c, Sound.ENTITY_SPLASH_POTION_THROW, 1f, 0.7f);
            int delay = 5 + (int) (Kit.flatDistance(c.getLocation(), at) / 15 * 20);
            lob(c.getEyeLocation(), at, delay, 1.5, List.of(new Fx.Part(Material.GRAY_CONCRETE, 0, 0, 0, 0.4, 0.4, 0.7), new Fx.Part(Material.RED_CONCRETE, 0, 0, 0, 0.44, 0.44, 0.2)));
            Kit.blast(c, at, 2, delay, Material.GRAY_STAINED_GLASS, l -> {
                for (LivingEntity e : l) { Kit.magic(c, e, dmg); Kit.slow(e, 0.50, 10); }
                Fx.Model cloud = Fx.model(at, 0, 0.2, 80, SMOKE);
                Kit.repeat(1, 16, 5, i -> cloud.pose(35 * (i + 1), 0, i == 4 ? 0.7 : i % 2 == 0 ? 1.05 : 0.9, i == 0 ? 5 : 16));
                Kit.zone(c, at, 2, 80, 5, Material.GRAY_CONCRETE_POWDER, in -> {
                    for (LivingEntity e : in) if (e instanceof Player p)
                        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 25, 0, false, false));
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fumigène : %.0f dégâts magiques et ralentissement de 50%% ; la fumée bouche la vue 4 s.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_graves", "Ruée vers l'or", Material.LEATHER_BOOTS, AbilitySlot.E,
                    new double[]{16, 15, 14, 13, 12}, 3.75, 0, DamageType.PHYSICAL);
            resourceCost = 40;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Vector dir = Kit.facing(c);
            boolean toward = false;
            for (Player p : Kit.enemyChampions(c, c.getLocation(), 13))
                if (c.canSee(p) && Kit.toward(c.getLocation(), p.getLocation()).dot(dir) > 0.5) toward = true;
            grit = Math.min(8, grit + (toward ? 2 : 1));
            gritUntil = System.currentTimeMillis() + 4000;
            syncGrit(c);
            shells = Math.min(2, shells + 1);
            syncAS(c);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.sound(c, Sound.ITEM_CROSSBOW_LOADING_END, 1f, 1f);
            Fx.trail(c, Material.LIGHT_GRAY_STAINED_GLASS, 8);
            Fx.rise(c, Material.GOLD_BLOCK, 2 + grit);
            Kit.dash(c, c.getLocation().add(dir.multiply(3.75)), 11, null);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            double a = Kit.at(getLevel(), 7, 10, 13, 16, 19);
            return String.format("Ruée qui recharge une cartouche et donne +%.0f armure et +%.1f RM par cumul (4 s, 8 max ; "
                    + "2 cumuls vers un champion). Chaque plomb qui touche : -0,5 s de recharge.", a, a / 2);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_graves", "Dégâts collatéraux", Material.TNT, AbilitySlot.R,
                    new double[]{100, 80, 60}, 11, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(11, 2);
        }
        private double shell(ChampionStats s) { return Kit.at(getLevel(), 275, 425, 575) + 1.50 * s.getBonusAD(); }
        private double blast(ChampionStats s) { return Kit.at(getLevel(), 200, 320, 440) + 1.20 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double d1 = shell(s), d2 = blast(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Vector dir = Kit.facing(c);
                Location from = c.getLocation().add(0, 1.2, 0);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.8f);
                Fx.explode(from.clone().add(dir.clone().multiply(1.2)).subtract(0, 1, 0), 1, Material.ORANGE_STAINED_GLASS, Material.GRAY_CONCRETE);
                Fx.Model round = fly(from, dir, 21, 11, shellModel(2.4, Material.RED_CONCRETE)); // obus géant
                Kit.shotFrom(c, from, dir, 11, 1, 21, false, null, Kit::isChampion, e -> Kit.phys(c, e, d1), (hit, end) -> {
                    round.remove();
                    List<LivingEntity> struck = new java.util.ArrayList<>(hit);
                    for (LivingEntity e : Kit.inLine(c, from, dir, Kit.flatDistance(from, end), 1))
                        if (!Kit.isChampion(e)) { struck.add(e); Kit.phys(c, e, d1); } // traversés avant l'impact
                    Location apex = end.clone().subtract(dir.clone().multiply(1.5));
                    for (LivingEntity e : Kit.enemies(c, apex, 7.4))
                        if (!struck.contains(e) && Kit.toward(apex, e.getLocation()).dot(dir) >= 0.866) Kit.phys(c, e, d2);
                    // Souffle en cône de 60°, à sa vraie taille
                    Fx.sphere(end, 1.5, Material.YELLOW_STAINED_GLASS, 9);
                    for (double r : new double[]{3, 5.2, 7.4}) Fx.slash(apex, dir, r, 60, r < 4 ? Material.YELLOW_STAINED_GLASS : r < 6 ? Material.ORANGE_STAINED_GLASS : Material.RED_STAINED_GLASS);
                    for (int i = -1; i <= 1; i++) Fx.crack(apex.clone().subtract(0, 1.15, 0), dir.clone().rotateAroundY(Math.toRadians(22 * i)), 7.4, Material.MAGMA_BLOCK, 6);
                    Fx.scatter(end.clone().add(dir.clone().multiply(2.5)).subtract(0, 1.15, 0), 2.5, Material.GRAY_CONCRETE, 12);
                    end.getWorld().playSound(end, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.7f);
                });
                if (Kit.immobilized(c)) return;
                Fx.trail(c, Material.LIGHT_GRAY_STAINED_GLASS, 8);
                Kit.dash(c, c.getLocation().subtract(dir.clone().multiply(4)), 10, null);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Obus : %.0f dégâts physiques jusqu'au premier champion, puis explosion en cône : %.0f. Graves recule.",
                    shell(s), blast(s));
        }
    }
}
