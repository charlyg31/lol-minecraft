package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.game.GameStructure;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Ziggs, valeurs du wiki LoL. */
public final class Ziggs extends BaseChampion {

    // Passif Mèche courte : attaque explosive toutes les 12 s, avancée par chaque sort
    private long fuseAt;

    public Ziggs() {
        super("ziggs", "Ziggs", ChampionRole.MID,
                new ChampionStats(606, 55, 0, 21, 30, 0.656, 0, 325, 5.5, 6.5));
        getStats().setGrowthStats(106, 3.1, 4.7, 1.3, 0.02, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 420, 40, 8, 0.8);
    }

    @Override public void onAbilityCast(Player c, int slot) {
        fuseAt -= (long) Kit.byStep(c, new int[]{7, 13}, 4000, 5000, 6000);
    }

    class AA extends BasicAttackAbility {
        AA() { super("ziggs", Material.FIRE_CHARGE, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (now < fuseAt) return;
            fuseAt = now + 12000;
            Kit.magic(c, t, Kit.byLevel(c, 20, 160) + 0.50 * s.getFinalAP());
            Fx.explode(t.getLocation(), 1.2, Material.ORANGE_STAINED_GLASS, Material.GRAY_CONCRETE);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.7f);
        }
    }

    /** Bombe ronde d'environ un bloc, avec sa mèche allumée. */
    private static final List<Part> BOMB = List.of(
            new Part(Material.GRAY_CONCRETE, 0, 0, 0, 0.8, 0.8, 0.8), new Part(Material.BLACK_CONCRETE, 0, 0, 0, 1, 0.6, 0.6),
            new Part(Material.BLACK_CONCRETE, 0, 0, 0, 0.6, 1, 0.6), new Part(Material.BLACK_CONCRETE, 0, 0, 0, 0.6, 0.6, 1),
            new Part(Material.RED_CONCRETE, 0, 0, 0, 0.88, 0.2, 0.88), new Part(Material.WHITE_WOOL, 0, 0.65, 0, 0.1, 0.4, 0.1), new Part(Material.SHROOMLIGHT, 0, 0.9, 0, 0.22, 0.22, 0.22));
    /** Bombe lancée en cloche, à la vitesse du projectile. */
    private static Fx.Model lob(Location from, Vector way, double speed, double height, double scale) {
        int n = Math.max(1, (int) Math.ceil(way.length() / speed * 20));
        Fx.Model m = Fx.model(from, 0, scale, n + 3, BOMB);
        Kit.repeat(0, 1, n, i -> {
            double k = (i + 1) / (double) n;
            m.move(from.clone().add(way.clone().multiply(k)).add(0, height * Math.sin(Math.PI * k), 0));
            m.pose(0, 35 * (i + 1), scale, 1);
        });
        return m;
    }

    class Q extends BaseAbility {
        Q() {
            super("q_ziggs", "Bombe rebondissante", Material.TNT, AbilitySlot.Q, new double[]{6, 5.5, 5, 4.5, 4}, 8.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewCircle(8.5, 2.4);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 80, 130, 180, 230, 280) + Kit.at(getLevel(), 0.60, 0.65, 0.70, 0.75, 0.80) * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location to = Kit.ground(c, 8.5).add(0, 0.6, 0);
                double dist = Kit.flatDistance(c.getLocation(), to);
                Kit.sound(c, Sound.ENTITY_TNT_PRIMED, 1f, 1.4f);
                Kit.ring(to.clone().subtract(0, 0.6, 0), 2.4, Material.ORANGE_STAINED_GLASS, Math.max(7, (int) (to.distance(c.getEyeLocation()) / 17 * 20)));
                fly(c, c.getEyeLocation(), to, 17, 0, dist * 5.5 / 8.5 / 2, dmg);
            });
        }
        /** Un vol, puis explosion sur un ennemi, un mur ou au dernier rebond ; sinon rebond suivant. */
        private void fly(Player c, Location from, Location to, double speed, int bounce, double hop, double dmg) {
            Vector way = to.toVector().subtract(from.toVector());
            Fx.Model bomb = lob(from, way, speed, bounce == 0 ? 1.2 : 1, 0.8);
            Kit.shotFrom(c, from, way, Math.max(0.3, way.length()), 0.4, speed, true, null, e -> false, null, (l, at) -> {
                bomb.remove();
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                boolean blocked = at.distance(to) > 1;
                if (!blocked && bounce < 2 && hop > 0.4 && Kit.enemies(c, at, 1.8).isEmpty()) {
                    at.getWorld().playSound(at, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1f, 1.2f);
                    Fx.wave(at.clone().subtract(0, 0.6, 0), 0.8, Material.ORANGE_STAINED_GLASS, 6);
                    fly(c, at, at.clone().add(Kit.flat(way).multiply(hop)), hop / 0.495, bounce + 1, hop, dmg);
                    return;
                }
                Fx.explode(at.clone().subtract(0, 0.6, 0), 2.4, Material.ORANGE_STAINED_GLASS, Material.GRAY_CONCRETE);
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
                for (var e : Kit.enemies(c, at, 2.4)) Kit.magic(c, e, dmg);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bombe qui rebondit jusqu'à 2 fois et explose : %.0f dégâts magiques en zone.", dmg(s));
        }
    }

    class W extends BaseAbility {
        private Location charge;
        private Fx.Model bag;
        private final List<Fx.Model> area = new ArrayList<>();
        private BukkitTask fuse;
        private boolean thrown, early; // relancée en vol : saute en touchant le sol
        private long castAt;
        W() {
            super("w_ziggs", "Charge explosive", Material.GUNPOWDER, AbilitySlot.W, new double[]{20, 18, 16, 14, 12}, 10, 0, DamageType.MAGICAL);
            resourceCost = 80;
            previewCircle(10, 3.25);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 115, 160, 205, 250) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (thrown) {
                if (charge == null) { early = true; return; }
                explode(c, s);
                return;
            }
            thrown = true; early = false;
            Kit.later(1, () -> { if (thrown) overrideCost(0); }); // la relance est gratuite, même en vol
            castAt = System.currentTimeMillis();
            Location at = Kit.ground(c, 10);
            Kit.sound(c, Sound.ENTITY_SNOWBALL_THROW, 1f, 0.7f);
            Vector way = at.toVector().subtract(c.getEyeLocation().toVector());
            Fx.Model flying = lob(c.getEyeLocation(), way, 17.5, 1.5, 0.7);
            Kit.shotFrom(c, c.getEyeLocation(), way, way.length(), 0.4, 17.5, true, null, e -> false, null, (l, end) -> {
                flying.remove();
                charge = at;
                bag = Fx.model(at, c.getLocation().getYaw(), 1, 84, List.of(
                        new Part(Material.BROWN_WOOL, 0, 0.35, 0, 0.9, 0.7, 0.6), new Part(Material.RED_CONCRETE, -0.22, 0.75, 0, 0.18, 0.5, 0.18),
                        new Part(Material.RED_CONCRETE, 0, 0.8, 0, 0.18, 0.55, 0.18), new Part(Material.RED_CONCRETE, 0.22, 0.75, 0, 0.18, 0.5, 0.18),
                        new Part(Material.IRON_BLOCK, 0, 0.4, 0.31, 0.3, 0.2, 0.05), new Part(Material.SHROOMLIGHT, 0, 1.15, 0, 0.16, 0.16, 0.16)));
                area.addAll(hoop(at, 3.25, 16, Material.ORANGE_STAINED_GLASS, 84));
                Kit.reveal(c, at, 4, 80);
                fuse = Kit.later(early ? 1 : 80, () -> explode(c, s));
                refreshSlot(c, 2);
            });
        }
        private void explode(Player c, ChampionStats s) {
            if (charge == null) return;
            Location at = charge;
            charge = null; thrown = false;
            fuse.cancel();
            bag.remove();
            for (var m : area) m.remove();
            area.clear();
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - castAt) / 1000.0); // la recharge compte depuis le lancer
            if (!c.isOnline() || !Kit.hasChampion(c) || !at.getWorld().equals(c.getWorld())) return;
            double dmg = dmg(s);
            Fx.explode(at, 3.25, Material.ORANGE_STAINED_GLASS, Material.BROWN_WOOL);
            at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1f);
            for (var e : Kit.enemies(c, at, 3.25)) {
                Kit.magic(c, e, dmg);
                if (Kit.alive(e)) Kit.knockback(e, at, 5, 10);
            }
            demolish(c, at);
            if (Kit.alive(c) && c.getLocation().distance(at) <= 3.25 && !Kit.immobilized(c)) { // Ziggs est propulsé
                Vector away = Kit.flatDistance(at, c.getLocation()) < 0.3 ? Kit.facing(c) : Kit.toward(at, c.getLocation());
                Fx.trail(c, Material.ORANGE_STAINED_GLASS, 14);
                Kit.dash(c, c.getLocation().add(away.multiply(8.25)), 12, null);
            }
        }
        /** Détruit une tourelle ennemie affaiblie touchée par l'explosion. */
        private void demolish(Player c, Location at) {
            var mm = InstanceHelper.mapManager(c);
            var sdl = LolPlugin.getInstance().getStructureDamageListener();
            if (mm == null || sdl == null) return;
            double limit = Kit.at(getLevel(), 25, 27.5, 30, 32.5, 35);
            var team = LolPlugin.getInstance().getTeamManager().getTeam(c);
            if (team == null) return;
            for (var st : new ArrayList<>(mm.getStructures())) {
                if (st.getType() != GameStructure.Type.TURRET || st.isDestroyed() || st.getTeam() == team || mm.isInvulnerable(st)
                        || !at.getWorld().equals(st.getCenter().getWorld()) || st.getHealthPercent() > limit
                        || fr.lolmc.game.StructureTargeting.edgeDistance(mm, st, at) > 3.25) continue;
                st.takeDamage(st.getCurrentHP());
                sdl.onStructureDestroyedBy(st, c);
                return;
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge (4 s, relance pour la faire sauter) : %.0f dégâts magiques, repousse les ennemis et propulse Ziggs. Détruit une tourelle sous %.1f%% de ses PV.",
                    dmg(s), Kit.at(getLevel(), 25, 27.5, 30, 32.5, 35));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ziggs", "Mines Hexplosives", Material.STONE_PRESSURE_PLATE, AbilitySlot.E, new double[]{16}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 80, 90, 100, 110};
            previewCircle(9, 3.35);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 30, 70, 110, 150, 190) + Kit.at(getLevel(), 0.25, 0.30, 0.35, 0.40, 0.45) * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.10, 0.20, 0.30, 0.40, 0.50);
            Location at = Kit.ground(c, 9);
            Set<UUID> struck = new HashSet<>();
            Kit.sound(c, Sound.ENTITY_SNOWBALL_THROW, 1f, 1f);
            Vector way = at.toVector().subtract(c.getEyeLocation().toVector());
            Location eye = c.getEyeLocation();
            int land = 5 + (int) (way.length() / 15.5 * 20);
            Kit.ring(at, 3.35, Material.RED_STAINED_GLASS, land + 10); // jusqu'à l'armement
            Kit.later(5, () -> { for (int i = -1; i <= 1; i++) lob(eye, way.clone().rotateAroundY(0.12 * i), 15.5, 2, 0.45); });
            Kit.later(land, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Kit.reveal(c, at, 4, 40);
                for (int i = 0; i < 11; i++) { // 3 mines au centre, 8 autour
                    double a = i < 3 ? 2 * Math.PI * i / 3 : 2 * Math.PI * (i - 3) / 8, r = i < 3 ? 1 : 2.7;
                    Location mine = at.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r);
                    if (!Kit.free(mine)) continue;
                    Fx.Model light = Fx.model(mine, 0, 1, 202, List.of(new Part(Material.REDSTONE_BLOCK, 0, 0.18, 0, 0.25, 0.14, 0.25)));
                    Kit.trap(c, mine, 1.35, 10, 200, Material.GRAY_CONCRETE, false, e -> {
                        light.remove();
                        Kit.magic(c, e, struck.add(e.getUniqueId()) ? dmg : dmg * 0.40);
                        Kit.slow(e, slow, 30);
                        Fx.explode(mine, 1.3, Material.ORANGE_STAINED_GLASS, Material.GRAY_CONCRETE);
                        mine.getWorld().playSound(mine, Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 1.8f);
                    });
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("11 mines (10 s) : %.0f dégâts magiques chacune, 40%% après la première, et ralentissement de %.0f%% (1,5 s).",
                    dmg(s), Kit.at(getLevel(), 10, 20, 30, 40, 50));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_ziggs", "Méga bombe infernale", Material.TNT_MINECART, AbilitySlot.R, new double[]{120, 95, 70}, 50, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(50, 5.25);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 300, 500, 700) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, 50);
            double far = Math.clamp((at.distance(c.getLocation()) - 27) / 23, 0.0, 1.0);
            int delay = (int) Math.round((0.375 + 1.617 + (2.64 - 1.617) * far) * 20); // temps de vol
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1.5f, 0.5f);
            Kit.slow(c, 0.95, 8);
            Kit.later(8, () -> { // 0,375 s d'incantation
                if (!Kit.alive(c)) return;
                int left = delay - 8;
                at.getWorld().playSound(at, Sound.ENTITY_TNT_PRIMED, 2f, 0.6f);
                Kit.reveal(c, at, 6, 80);
                Kit.ring(at, 2.5, Material.RED_CONCRETE, left);
                mega(c.getLocation().add(0, 2, 0), at, left);
                Kit.blast(c, at, 5.25, left, Material.RED_STAINED_GLASS, l -> {
                    for (var e : l) Kit.magic(c, e, Kit.flatDistance(e.getLocation(), at) <= 2.5 ? dmg : dmg * 0.65);
                    Fx.sphere(at.clone().add(0, 1, 0), 3.2, Material.ORANGE_STAINED_GLASS, 12);
                    Fx.pillar(at, 2.2, 9, Material.YELLOW_STAINED_GLASS, 16);
                    Fx.wave(at, 2.5, Material.SHROOMLIGHT, 10);
                    at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 3f, 0.6f);
                });
            });
        }
        /** La bombe géante part vers le ciel, puis tombe sur la cible à l'instant de l'explosion. */
        private void mega(Location from, Location at, int ticks) {
            int rise = 10, fall = Math.min(20, ticks - rise);
            Fx.Model up = Fx.model(from, 0, 1.4, rise + 1, BOMB);
            Kit.repeat(0, 1, rise, i -> { up.move(from.clone().add(0, 2.5 * (i + 1), 0)); up.pose(0, 25 * i, 1.4, 1); });
            Kit.later(ticks - fall, () -> {
                Fx.Model down = Fx.model(at.clone().add(0, 26, 0), 0, 3, fall + 1, BOMB);
                Kit.repeat(0, 1, fall, i -> { down.move(at.clone().add(0, 1 + 25.0 * (fall - 1 - i) / fall, 0)); down.pose(9 * i, 6 * i, 3, 1); });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bombe géante à longue portée : %.0f dégâts magiques au centre, %.0f autour.", dmg(s), dmg(s) * 0.65);
        }
    }

    /** Bordure de cercle que l'on peut retirer ou déplacer avant la fin. */
    private static List<Fx.Model> hoop(Location at, double radius, int n, Material m, int ticks) {
        List<Fx.Model> l = new ArrayList<>();
        double len = 2 * Math.PI * radius / n * 1.1;
        for (int i = 0; i < n; i++) l.add(Fx.model(at, 360.0 * i / n, 1, ticks, List.of(new Part(m, 0, 0.1, radius, len, 0.12, 0.12))));
        return l;
    }
}
