package fr.lolmc.champion.impl.support;

import java.util.List;
import fr.lolmc.champion.kit.Fx;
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
import org.bukkit.util.Vector;

import fr.lolmc.LolPlugin;
import fr.lolmc.util.TargetingUtil;
import fr.lolmc.util.TargetingUtil.DmgType;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Maokai, valeurs du wiki LoL. */
public final class Maokai extends BaseChampion {

    // Passif Sève magique : attaque soignante, dont la recharge baisse à chaque sort lancé ou subi
    private long sapReadyAt = 0, lastAbilityHit = 0;

    public Maokai() {
        super("maokai", "Maokai", ChampionRole.SUPPORT,
                new ChampionStats(665, 64, 0, 35, 32, 0.8, 0, 335, 5, 5));
        getStats().setGrowthStats(109, 3.3, 5.2, 2.05, 0.02125, 0.75);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5, ResourceSystem.ResourceType.MANA, 375, 43, 6, 0.6);
    }

    private static final List<Fx.Part> SAPLING = List.of(
            new Fx.Part(Material.OAK_LOG, 0, 0.35, 0, 0.36, 0.6, 0.36), new Fx.Part(Material.OAK_LEAVES, 0, 0.88, 0, 0.8, 0.5, 0.8),
            new Fx.Part(Material.LIME_CONCRETE, 0.09, 0.45, 0.19, 0.08, 0.1, 0.04), new Fx.Part(Material.LIME_CONCRETE, -0.09, 0.45, 0.19, 0.08, 0.1, 0.04),
            new Fx.Part(Material.STRIPPED_OAK_LOG, 0.28, 0.4, 0.12, 0.1, 0.1, 0.4), new Fx.Part(Material.STRIPPED_OAK_LOG, -0.28, 0.4, 0.12, 0.1, 0.1, 0.4));
    /** Pan de ronces de 2,4 blocs de large ; cinq côte à côte forment le mur de l'ultime. */
    private static final List<Fx.Part> BRAMBLE = List.of(
            new Fx.Part(Material.MANGROVE_ROOTS, -0.55, 0.45, 0, 1.2, 0.9, 1.0, 0.3), new Fx.Part(Material.MANGROVE_ROOTS, 0.6, 0.6, 0.1, 1.2, 1.2, 0.9, 0.5),
            new Fx.Part(Material.STRIPPED_PALE_OAK_WOOD, -0.7, 1.2, 0.2, 0.24, 1.6, 0.24, 0.5), new Fx.Part(Material.STRIPPED_PALE_OAK_WOOD, 0.15, 1.5, 0.3, 0.3, 2.0, 0.3, 0.6),
            new Fx.Part(Material.STRIPPED_PALE_OAK_WOOD, 0.95, 1.2, 0.2, 0.24, 1.5, 0.24, 0.45), new Fx.Part(Material.LIME_STAINED_GLASS, 0, 0.3, 0.35, 2.3, 0.4, 0.5));

    @Override public void onAbilityCast(Player self, int slot) { sapReadyAt -= 4000; }

    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        long now = System.currentTimeMillis();
        if (attacker == null || !ability || now - lastAbilityHit < 500) return; // un sort, pas chaque tic
        lastAbilityHit = now;
        sapReadyAt -= 4000;
    }

    class AA extends BasicAttackAbility {
        AA() { super("maokai", Material.OAK_LOG, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (now < sapReadyAt || Kit.hpRatio(c) > 0.95) return;
            sapReadyAt = now + (long) (1000 * Kit.byLevel(c, 30, 20));
            Kit.later(5, () -> { Kit.heal(c, c, Kit.byLevel(c, 0.04, 0.128) * s.getFinalMaxHP()); Fx.rise(c, Material.LIME_STAINED_GLASS, 8); });
            Fx.link(t, c, Material.LIME_STAINED_GLASS, 0.2, 6); // sève aspirée
            Fx.cut(t, Material.LIME_STAINED_GLASS, 2);
            Kit.sound(c, Sound.ENTITY_GENERIC_DRINK, 0.8f, 0.7f);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_maokai", "Coup de ronces", Material.MANGROVE_ROOTS, AbilitySlot.Q,
                    new double[]{7, 6.5, 6, 5.5, 5}, 6, 0, DamageType.MAGICAL);
            resourceCost = 40;
            previewLine(6, 2.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 120, 165, 210, 255) + 0.50 * s.getFinalAP(); }
        private double pct() { return Kit.at(getLevel(), 0.025, 0.03, 0.035, 0.04, 0.045); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), pct = pct(), monster = Kit.at(getLevel(), 150, 160, 170, 180, 190);
            Vector dir = Kit.facing(c);
            Kit.later(6, () -> {
                if (!Kit.alive(c)) return;
                Set<UUID> hit = new HashSet<>();
                java.util.function.Consumer<LivingEntity> strike = e -> {
                    if (!hit.add(e.getUniqueId())) return;
                    Kit.magic(c, e, dmg + pct * Kit.maxHp(e) + (Kit.isMonster(e) ? monster : 0));
                    Kit.slow(e, 0.99, 5);
                };
                Location at = c.getLocation();
                Fx.slash(at.clone().add(0, 0.5, 0), dir, 3.25, 180, Material.OAK_LEAVES); // zone proche, qui repousse
                Kit.repeat(0, 2, 4, i -> Fx.spikes(at.clone().add(dir.clone().multiply(0.8 + 1.6 * i)), 1.1, 5, Material.STRIPPED_PALE_OAK_WOOD, 9));
                for (int k = -1; k <= 1; k++) Fx.crack(at.clone().add(new Vector(-dir.getZ(), 0, dir.getX()).multiply(0.8 * k)), dir, 6, Material.MANGROVE_ROOTS, 8);
                for (var e : Kit.enemies(c, at, 3.25)) { // proches : repoussés et étourdis
                    if (Kit.toward(at, e.getLocation()).dot(dir) < 0 && Kit.flatDistance(at, e.getLocation()) > 1.5) continue;
                    strike.accept(e);
                    Kit.knockback(e, at, Math.max(0.5, 3.2 - Kit.flatDistance(at, e.getLocation())), 14);
                    Kit.stun(e, 10);
                }
                Kit.shotFrom(c, at.clone().add(0, 1, 0), dir, 6, 1.1, 16, true, null, null, strike, null);
                Kit.sound(c, Sound.BLOCK_ROOTS_BREAK, 1.2f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Onde de choc : %.0f dégâts magiques + %.1f%% des PV max. Les ennemis proches sont repoussés et étourdis 0,5 s.", dmg(s), pct() * 100);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_maokai", "Croissance torturée", Material.TWISTING_VINES, AbilitySlot.W,
                    new double[]{14, 13, 12, 11, 10}, 5.25, 0, DamageType.MAGICAL);
            resourceCost = 60;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 85, 110, 135, 160) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 5.9);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            int root = (int) Math.round(20 * Kit.at(getLevel(), 1, 1.1, 1.2, 1.3, 1.4));
            Kit.untargetable(c, (int) Math.ceil(Kit.flatDistance(c.getLocation(), target.getLocation()) / 13 * 20) + 1);
            Fx.trail(c, Material.MANGROVE_ROOTS, 12);
            Kit.dashTo(c, target, 13, () -> {
                if (!Kit.isEnemy(c, target)) return; // devenue intouchable
                Kit.magic(c, target, dmg);
                Kit.root(target, root);
                Fx.spikes(target.getLocation(), 1.0, 9, Material.MANGROVE_ROOTS, root - 5); // racines pendant toute l'immobilisation
                Fx.scatter(target.getLocation(), 1.4, Material.OAK_LEAVES, 6);
            });
            Kit.sound(c, Sound.BLOCK_VINE_PLACE, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se rue, intouchable, sur une cible : %.0f dégâts magiques et immobilisation de %.1f s.",
                    dmg(s), Kit.at(getLevel(), 1, 1.1, 1.2, 1.3, 1.4));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_maokai", "Jet d'arbrisseau", Material.OAK_SAPLING, AbilitySlot.E,
                    new double[]{18, 17, 16, 15, 14}, 11, 1.75, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewCircle(11, 1.75);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.05 * s.getBonusHP() + 0.25 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 11), eye = c.getEyeLocation();
            double dmg = dmg(s), hp = s.getBonusHP(), ap = s.getFinalAP();
            boolean bush = LolPlugin.getInstance().getBushManager().bushIdAt(at) != null;
            Vector path = at.toVector().subtract(eye.toVector());
            Kit.shotFrom(c, eye, path, path.length(), 0.1, Math.max(8, path.length() / 0.75), true, Material.OAK_SAPLING,
                    e -> false, null, (h, end) -> new Sapling(c, at, dmg, bush, hp, ap));
            Kit.sound(c, Sound.ENTITY_SNOWBALL_THROW, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Jette un arbrisseau (30 s) qui poursuit le premier ennemi proche et explose : %.0f dégâts magiques et ralentissement de 45%% (2 s). Dans un buisson : dégâts doublés en 1,5 s et durée accrue.", dmg(s));
        }
    }

    /** Arbrisseau : attend, poursuit le premier ennemi proche pendant 2,5 s au plus, puis explose. */
    private static final class Sapling {
        private final Player c;
        private final double dmg, slow, speed;
        private final boolean empowered;
        private final Fx.Model model;
        private final org.bukkit.scheduler.BukkitTask task;
        private Location at;
        private LivingEntity prey;
        private int chase = 0;

        Sapling(Player c, Location at, double dmg, boolean empowered, double bonusHP, double ap) {
            this.c = c; this.at = at.clone(); this.dmg = dmg; this.empowered = empowered;
            slow = empowered ? Math.min(0.99, 0.45 + (bonusHP + ap) / 10000) : 0.45;
            speed = Kit.byLevel(c, 4, 4.6);
            int life = 600 + (empowered ? (int) (20 * 0.015 * bonusHP) : 0);
            model = Fx.model(at, (float) (Math.random() * 360), 0.2, life + 60, SAPLING);
            Kit.later(1, () -> model.pose(at.getYaw(), 0, size(), 5));
            task = Kit.repeat(0, 2, life / 2 + 1, i -> { if (i >= life / 2) end(); else tick(); });
        }

        private double size() { return empowered ? 1.35 : 1; }
        private void end() { task.cancel(); model.remove(); }

        private void tick() {
            if (!c.isOnline() || !Kit.hasChampion(c)) { end(); return; }
            if (prey == null) {
                for (var e : at.getWorld().getNearbyLivingEntities(at, 4.75))
                    if (Kit.isEnemy(c, e) && (prey == null || e.getLocation().distance(at) < prey.getLocation().distance(at))) prey = e;
                return;
            }
            chase += 2;
            boolean lost = !Kit.isEnemy(c, prey) || !prey.getWorld().equals(at.getWorld());
            if (lost || chase >= 50 || Kit.flatDistance(at, prey.getLocation()) <= 1) { explode(); return; }
            Location next = at.clone().add(Kit.toward(at, prey.getLocation()).multiply(speed / 10));
            if (!Kit.free(next)) next.add(0, 1, 0);
            else if (Kit.free(next.clone().subtract(0, 1, 0)) && next.getY() > prey.getLocation().getY()) next.subtract(0, 1, 0);
            if (!Kit.free(next)) { explode(); return; }
            at = next;
            model.move(next); // il trottine vers sa proie
            if (chase % 4 == 2) model.pose(next.clone().setDirection(Kit.toward(at, prey.getLocation())).getYaw(), chase % 8 == 2 ? 16 : -4, size(), 4);
        }

        private void explode() {
            end();
            Fx.explode(at, 1.75, Material.LIME_STAINED_GLASS, Material.OAK_LEAVES);
            at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.4f);
            for (var e : Kit.enemies(c, at, 1.75)) {
                if (empowered && !Kit.isMinion(e)) {
                    Kit.dot(c, e, 2 * dmg, 2, 15, DmgType.MAGICAL); // total doublé sur 1,5 s
                    Kit.reveal(c, e, 60);
                } else Kit.magic(c, e, dmg);
                Kit.slow(e, slow, 40);
            }
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_maokai", "Emprise de la nature", Material.PALE_OAK_WOOD, AbilitySlot.R,
                    new double[]{130, 110, 90}, 30, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(30, 12);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 225, 300) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), ms = Kit.at(getLevel(), 0.40, 0.50, 0.60);
            Vector dir = Kit.facing(c), side = new Vector(-dir.getZ(), 0, dir.getX());
            Kit.slow(c, 0.95, 10); // immobile pendant l'incantation (0,5 s)
            float yaw = c.getLocation().setDirection(dir).getYaw();
            for (int k = -2; k <= 2; k++) // les ronces percent le sol sur toute la largeur du futur mur
                Fx.spikes(c.getLocation().add(side.clone().multiply(2.4 * k)), 1.1, 4, Material.STRIPPED_PALE_OAK_WOOD, 5);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Location base = c.getLocation().add(0, 1, 0);
                Set<UUID> caught = new HashSet<>();
                boolean[] hasted = {false};
                for (int k = -2; k <= 2; k++) {
                    Location from = base.clone().add(side.clone().multiply(2.4 * k));
                    if (from.getBlock().getType().isSolid()) continue;
                    // Les ronces accélèrent : 1, 4, 7 puis 7,5 blocs/s
                    Fx.Model wall = Fx.model(from.clone().subtract(0, 1, 0), yaw, 1, 140, BRAMBLE);
                    int[] age = {3 * (k + 2)};
                    TargetingUtil.launchSkillshot(c, from, dir, 30, 1.2, false, d -> {
                                double v = d < 0.5 ? 1 : d < 2.5 ? 4 : d < 9.5 ? 7 : 7.5;
                                wall.move(from.clone().subtract(0, 1, 0).add(dir.clone().multiply(d + v / 20)));
                                if (age[0]++ % 8 == 0) wall.pose(yaw, age[0] % 16 < 8 ? 18 : -4, 1, 8); // il ondule en rampant
                                return v;
                            }, null, 1f, null,
                            e -> Kit.isChampion(e) && !caught.contains(e.getUniqueId()), e -> {
                                caught.add(e.getUniqueId());
                                double far = Math.min(1, Kit.flatDistance(from, e.getLocation()) / 10);
                                Kit.magic(c, e, dmg);
                                Kit.root(e, (int) (20 * (0.75 + 1.5 * far)));
                                Fx.spikes(e.getLocation(), 1.1, 9, Material.MANGROVE_ROOTS, (int) (20 * (0.75 + 1.5 * far)) - 5);
                                if (!hasted[0]) { hasted[0] = true; Kit.speedDecaying(c, ms, 40); Fx.rise(c, Material.LIME_STAINED_GLASS, 8); }
                            }, (hits, end) -> { wall.remove(); Fx.scatter(end.clone().subtract(0, 1, 0), 1.6, Material.MANGROVE_ROOTS, 6); });
                }
                Kit.sound(c, Sound.ENTITY_WARDEN_EMERGE, 1f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Mur de ronces qui avance sur 30 blocs : %.0f dégâts magiques et immobilisation de 0,75 à 2,25 s selon la distance. Toucher un champion accélère Maokai.", dmg(s));
        }
    }
}
