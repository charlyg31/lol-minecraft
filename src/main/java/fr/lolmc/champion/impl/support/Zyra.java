package fr.lolmc.champion.impl.support;

import org.bukkit.scheduler.BukkitRunnable;
import fr.lolmc.util.TargetingUtil;
import fr.lolmc.LolPlugin;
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
import org.bukkit.entity.Creeper;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.util.TargetingUtil.DmgType;
import fr.lolmc.util.VirtualHP;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Zyra, valeurs du wiki LoL. */
public final class Zyra extends BaseChampion {

    private final List<Seed> seeds = new ArrayList<>();   // de la plus ancienne à la plus récente
    private final List<Plant> plants = new ArrayList<>();
    private final Map<UUID, Claim> claims = new HashMap<>(); // première plante à attaquer chaque cible
    private final Stacks lashes = new Stacks(2, 2000);
    private long nextSeedAt = 0;

    private static final List<Fx.Part> BUD = List.of(
            new Fx.Part(Material.MOSS_BLOCK, 0, 0.12, 0, 0.42, 0.24, 0.42), new Fx.Part(Material.RED_CONCRETE, 0, 0.38, 0, 0.22, 0.34, 0.22, 0.3),
            new Fx.Part(Material.AZALEA_LEAVES, 0, 0.05, 0, 0.9, 0.06, 0.26), new Fx.Part(Material.AZALEA_LEAVES, 0, 0.05, 0, 0.26, 0.06, 0.9));
    /** Crache-épines : fleur rouge gueule ouverte sur une tige. */
    private static final List<Fx.Part> SPITTER = List.of(
            new Fx.Part(Material.GREEN_CONCRETE, 0, 0.5, 0, 0.16, 1.0, 0.16), new Fx.Part(Material.RED_CONCRETE, 0, 1.3, 0.1, 0.55, 0.22, 0.75, -0.35),
            new Fx.Part(Material.RED_CONCRETE, 0, 0.98, 0.12, 0.5, 0.18, 0.65, 0.35), new Fx.Part(Material.YELLOW_CONCRETE, 0, 1.13, 0.1, 0.24, 0.16, 0.4),
            new Fx.Part(Material.AZALEA_LEAVES, 0, 0.12, 0, 1.1, 0.08, 0.3), new Fx.Part(Material.AZALEA_LEAVES, 0, 0.12, 0, 0.3, 0.08, 1.1));
    /** Fouet-liane : longue liane épineuse recourbée. */
    private static final List<Fx.Part> LASHER = List.of(
            new Fx.Part(Material.GREEN_CONCRETE, 0, 0.6, 0, 0.26, 1.25, 0.26, -0.15), new Fx.Part(Material.GREEN_CONCRETE, 0, 1.5, 0.1, 0.2, 0.9, 0.2, 0.6),
            new Fx.Part(Material.LIME_CONCRETE, 0, 1.8, 0.7, 0.15, 0.15, 0.9, 0.2), new Fx.Part(Material.RED_CONCRETE, 0, 1.65, 1.2, 0.22, 0.22, 0.3, 0.4),
            new Fx.Part(Material.AZALEA_LEAVES, 0, 0.12, 0, 1.2, 0.1, 0.4), new Fx.Part(Material.AZALEA_LEAVES, 0, 0.12, 0, 0.4, 0.1, 1.2));
    /** Tentacule de ronces de l'ultime, recourbé vers l'avant. */
    private static final List<Fx.Part> TENDRIL = List.of(
            new Fx.Part(Material.DARK_OAK_WOOD, 0, 0.6, 0.05, 0.42, 1.35, 0.42, 0.1), new Fx.Part(Material.DARK_OAK_WOOD, 0, 1.7, 0.3, 0.34, 1.2, 0.34, 0.35),
            new Fx.Part(Material.GREEN_CONCRETE, 0, 2.55, 0.85, 0.26, 1.05, 0.26, 0.85), new Fx.Part(Material.GREEN_CONCRETE, 0, 2.85, 1.5, 0.18, 0.7, 0.18, 1.5),
            new Fx.Part(Material.RED_CONCRETE, 0, 2.75, 1.95, 0.24, 0.24, 0.4, 0.4));

    /** Habille la plante d'un modèle qui se tourne vers sa cible et disparaît avec elle. */
    private static void dress(Summon pet, List<Fx.Part> parts, double scale) {
        pet.mob().setInvisible(true);
        Location at = pet.location();
        Fx.Model m = Fx.model(at, at.getYaw(), 0.15, 400, parts);
        Fx.scatter(at, 1, Material.AZALEA_LEAVES, 6);
        new BukkitRunnable() { @Override public void run() {
            if (!pet.alive()) { m.remove(); cancel(); return; }
            m.pose(pet.location().getYaw(), 0, scale, 4);
        }}.runTaskTimer(LolPlugin.getInstance(), 1L, 4L);
    }

    private record Claim(Plant plant, long until) {}

    /** Graine au sol : un sort la change en plante, un champion ennemi qui marche dessus la détruit. */
    private final class Seed {
        final Location at;
        final boolean fromW;
        final long steppableAt;
        private final Fx.Model model;
        private final BukkitTask expiry;
        Seed(Location at, boolean fromW) {
            this.at = at.clone(); this.fromW = fromW;
            steppableAt = System.currentTimeMillis() + (fromW ? 1500 : 1000);
            model = Fx.model(at, 0, 0.2, 1210, BUD);
            Kit.later(1, () -> model.pose(45, 0, 1, 6));
            expiry = Kit.later(fromW ? 1200 : 600, this::remove);
            seeds.add(this);
            while (seeds.size() > 8) // 8 au plus ; celles de Croissance incontrôlée passent en priorité
                seeds.stream().filter(x -> !x.fromW).findFirst().orElse(seeds.getFirst()).remove();
        }
        void remove() { seeds.remove(this); expiry.cancel(); model.remove(); }
    }

    /** Plante vivante 8 s, immobile, qui attaque seule. */
    private final class Plant {
        final Summon pet;
        double mult = 1;
        Plant(Player c, Location at, boolean lasher) {
            double dmg = plantDamage(c);
            Summon s = Summon.of(c, at, Creeper.class, lasher ? "Fouet-liane" : "Crache-épines")
                    .hp(Kit.byLevel(c, 120, 400)).attack(0, 0.8, lasher ? 4 : 5.75, DmgType.MAGICAL)
                    .fixed().scale(lasher ? 0.8 : 0.6).life(160)
                    .onHit((p, t) -> strike(c, t, dmg, lasher));
            if (!lasher) s.ranged(Material.SWEET_BERRIES);
            pet = s.spawn();
            dress(pet, lasher ? LASHER : SPITTER, 1.1);
            plants.removeIf(x -> !x.pet.alive());
            plants.add(this);
        }
        private void strike(Player c, LivingEntity t, double dmg, boolean lasher) {
            long now = System.currentTimeMillis();
            Claim first = claims.get(t.getUniqueId());
            boolean second = first != null && first.plant() != this && first.until() > now && first.plant().pet.alive();
            if (!second) { claims.values().removeIf(x -> x.until() <= now); claims.put(t.getUniqueId(), new Claim(this, now + 2500)); }
            Kit.magic(c, t, dmg * mult * (second ? 0.5 : 1));
            if (!lasher) return;
            Kit.slow(t, 0.30 * lashes.add(t), 40);
            Vector v = t.getLocation().add(0, 1, 0).toVector().subtract(pet.location().add(0, 1.6, 0).toVector());
            if (v.lengthSquared() > 0.1) Fx.thrust(pet.location().add(0, 1.6, 0), v, v.length(), 0.3, Material.LIME_CONCRETE);
        }
    }

    public Zyra() {
        super("zyra", "Zyra", ChampionRole.SUPPORT,
                new ChampionStats(574, 53, 0, 29, 30, 0.681, 0, 340, 5.5, 5.5));
        getStats().setGrowthStats(93, 3.2, 4.2, 1.3, 0.0211, 0.5);
        setLolAttackRange(575);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("zyra", Material.ROSE_BUSH, 7.05, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 418, 25, 7, 0.8);
    }

    private double plantDamage(Player c) { return Kit.byLevel(c, 15, 75) + 0.20 * getStats().getFinalAP(); }

    // ── Passif Jardin de ronces ──

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (nextSeedAt == 0) nextSeedAt = now + 5000;
        if (now >= nextSeedAt) {
            nextSeedAt = now + (long) (1000 * Kit.byLevel(self, 13.6, 9.05));
            for (int i = 0, n = Math.random() < 0.5 ? 1 : 2; i < n; i++) {
                Location at = randomSpot(self);
                if (at != null) new Seed(at, false);
            }
        }
        for (Seed s : new ArrayList<>(seeds)) {
            if (now < s.steppableAt || !s.at.getWorld().equals(self.getWorld())) continue;
            for (Player p : Kit.enemyChampions(self, s.at, 0.9)) {
                if (!Kit.alive(p)) continue;
                if (s.fromW) Kit.reveal(self, p, 40);
                s.remove();
                break;
            }
        }
    }

    /** Emplacement libre au sol, à moins de 9 blocs. */
    private static Location randomSpot(Player c) {
        for (int k = 0; k < 8; k++) {
            double a = Math.random() * 2 * Math.PI, r = 2 + Math.random() * 6;
            Location l = c.getLocation().add(Math.cos(a) * r, 2, Math.sin(a) * r);
            for (int y = 0; y < 5; y++, l.subtract(0, 1, 0))
                if (Kit.free(l) && l.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) {
                    l.setY(l.getBlockY());
                    return l;
                }
        }
        return null;
    }

    @Override public void onTakedown(Player self, Player victim, boolean kill) { growSeed(self, 1); }

    @Override public void onUnitKill(Player self, LivingEntity victim) {
        growSeed(self, Kit.isMonster(victim) && Kit.maxHp(victim) >= 1000 ? 1 : 0.35);
    }

    private void growSeed(Player c, double share) {
        BaseAbility w = getAbility(2);
        w.reduceCooldown(c, share * w.getCurrentCooldown(getStats()));
    }

    class Q extends BaseAbility {
        Q() {
            super("q_zyra", "Épines funestes", Material.CACTUS, AbilitySlot.Q,
                    new double[]{7, 6.5, 6, 5.5, 5}, 8, 0, DamageType.MAGICAL);
            resourceCost = 55;
            previewCircle(8, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 100, 140, 180, 220) + 0.65 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, 8);
            Vector dir = Kit.toward(c.getLocation(), at), side = new Vector(-dir.getZ(), 0, dir.getX());
            Location left = at.clone().subtract(side.clone().multiply(4)); // bande en travers du tir
            float yaw = left.clone().setDirection(side).getYaw();
            Fx.model(left, yaw, 1, 12, List.of( // bande annoncée : dimensions exactes des épines
                    new Fx.Part(Material.GREEN_STAINED_GLASS, 0, 0.06, 4, 2, 0.03, 8),
                    new Fx.Part(Material.LIME_CONCRETE, 1, 0.08, 4, 0.1, 0.06, 8), new Fx.Part(Material.LIME_CONCRETE, -1, 0.08, 4, 0.1, 0.06, 8)));
            Kit.later(12, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (int k = 0; k < 5; k++) {
                    Location spot = left.clone().add(side.clone().multiply(0.8 + 1.6 * k));
                    Fx.spikes(spot, 0.95, 5, k % 2 == 0 ? Material.GREEN_CONCRETE : Material.LIME_CONCRETE, 8);
                }
                at.getWorld().playSound(at, Sound.BLOCK_SWEET_BERRY_BUSH_BREAK, 1f, 0.6f);
                for (var e : Kit.inLine(c, left, side, 8, 1.0)) Kit.magic(c, e, dmg);
                for (Seed seed : new ArrayList<>(seeds)) if (inBand(seed.at, left, side, 8, 1.5)) {
                    seed.remove();
                    new Plant(c, seed.at, false);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rangée d'épines : %.0f dégâts magiques. Les graines touchées deviennent des Crache-épines (8 s).", dmg(s));
        }
    }

    /** Le point est-il dans la bande partant de {@code from} ? */
    private static boolean inBand(Location p, Location from, Vector dir, double length, double half) {
        if (!p.getWorld().equals(from.getWorld())) return false;
        Vector to = p.toVector().subtract(from.toVector()).setY(0);
        double along = to.dot(dir);
        return along >= -0.5 && along <= length + 0.5 && to.subtract(dir.clone().multiply(along)).length() <= half;
    }

    class W extends BaseAbility {
        W() {
            super("w_zyra", "Croissance incontrôlée", Material.FLOWERING_AZALEA, AbilitySlot.W,
                    new double[]{16, 14.5, 13, 11.5, 10}, 8.5, 0, DamageType.MAGICAL);
            maxCharges = 2; chargeLockout = 0.3;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 8.5);
            new Seed(at, true);
            Fx.wave(at, 1, Material.LIME_STAINED_GLASS, 7);
            Kit.sound(c, Sound.ITEM_CROP_PLANT, 1f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Plante une graine (60 s, 2 charges). Un ennemi qui marche dessus la détruit et est révélé 2 s. Éliminer des ennemis rend des charges.";
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_zyra", "Racines fixatrices", Material.VINE, AbilitySlot.E,
                    new double[]{11, 11, 11, 11, 11}, 11, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
            previewLine(11, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 95, 130, 165, 200) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int root = (int) (20 * Kit.at(getLevel(), 1, 1.25, 1.5, 1.75, 2));
            Vector dir = Kit.facing(c);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation();
                double[] grown = {0.8}; // les racines sortent de terre au rythme du projectile
                TargetingUtil.launchSkillshot(c, from.clone().add(0, 1, 0), dir, 11, 0.7, true, done -> {
                    for (; grown[0] <= done + 0.6; grown[0] += 1.1)
                        Fx.spikes(from.clone().add(dir.clone().multiply(grown[0])), 0.75, 4, Material.MANGROVE_ROOTS, 14);
                    return 11.5;
                }, null, 1f, null, null, e -> {
                    Kit.magic(c, e, dmg);
                    Kit.root(e, root);
                    Fx.spikes(e.getLocation(), 0.9, 7, Material.GREEN_CONCRETE, root - 5);
                }, null);
                for (Seed seed : new ArrayList<>(seeds)) if (inBand(seed.at, from, dir, 11, 1.2)) // au passage des racines
                    Kit.later((int) (Kit.flatDistance(from, seed.at) / 11.5 * 20) + 1, () -> {
                        if (!seeds.contains(seed) || !c.isOnline() || !Kit.hasChampion(c)) return;
                        seed.remove();
                        new Plant(c, seed.at, true);
                    });
                Kit.sound(c, Sound.BLOCK_ROOTS_PLACE, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Racines : %.0f dégâts magiques et immobilisation de %.2f s. Les graines touchées deviennent des Fouets-lianes qui ralentissent.",
                    dmg(s), Kit.at(getLevel(), 1, 1.25, 1.5, 1.75, 2));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_zyra", "Ronces étrangleuses", Material.WITHER_ROSE, AbilitySlot.R,
                    new double[]{110, 100, 90}, 7, 5.6, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(7, 5.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 300, 400) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, 7);
            Kit.blast(c, at, 5.6, 5, Material.GREEN_STAINED_GLASS, l -> {
                for (var e : l) Kit.magic(c, e, dmg);
                for (Plant p : plants) { // plantes enragées
                    if (!p.pet.alive() || p.mult > 1 || !p.pet.location().getWorld().equals(at.getWorld())
                            || Kit.flatDistance(p.pet.location(), at) > 5.6) continue;
                    p.mult = 1.5;
                    VirtualHP.heal(p.pet.mob(), 0.5 * VirtualHP.getCurrent(p.pet.mob()));
                    Fx.rise(p.pet.mob(), Material.RED_STAINED_GLASS, 7);
                }
            });
            Kit.later(6, () -> Fx.spikes(at, 5.2, 24, Material.DARK_OAK_WOOD, 32)); // le fourré pousse
            Kit.blast(c, at, 5.6, 45, Material.RED_STAINED_GLASS, l -> { // puis se dresse d'un coup
                for (int k = 0; k < 7; k++) {
                    double a = 2 * Math.PI * k / 7;
                    Vector in = new Vector(-Math.cos(a), 0, -Math.sin(a));
                    float yaw = at.clone().setDirection(in).getYaw();
                    Fx.Model m = Fx.model(at.clone().subtract(in.clone().multiply(4)), yaw, 0.15, 28, TENDRIL);
                    Kit.later(1, () -> m.pose(yaw, -12, 1.35, 4));
                    Kit.later(12, () -> m.pose(yaw, 14, 1.3, 6));
                    Kit.later(20, () -> m.pose(yaw, 30, 0.1, 6));
                }
                for (var e : l) Kit.knockup(e, 20);
            });
            Kit.sound(c, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fourré de ronces : %.0f dégâts magiques, puis projette les ennemis en l'air 1 s après 2 s. Les plantes de la zone enragent (+50%% de dégâts).", dmg(s));
        }
    }
}
