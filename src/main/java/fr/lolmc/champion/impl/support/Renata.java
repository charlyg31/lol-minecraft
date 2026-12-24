package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import fr.lolmc.util.MobCombat;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.entity.Display;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Renata Glasc, valeurs du wiki LoL. */
public final class Renata extends BaseChampion {

    // Passif Pression : une seule cible marquée à la fois
    private LivingEntity marked;
    private long markUntil = 0;
    private double markHp = 0;
    private final List<Display> markIcon = new ArrayList<>();

    private Bailout self; // Patronage actif sur Renata elle-même

    public Renata() {
        super("renata", "Renata Glasc", ChampionRole.SUPPORT,
                new ChampionStats(545, 49, 0, 27, 30, 0.625, 0, 330, 5.5, 5.5));
        getStats().setGrowthStats(94, 3, 4.7, 1.3, 0.0211, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 350, 50, 11.5, 0.5);
    }

    // ── Passif ──

    private void leverage(Player c, LivingEntity t) {
        double d = (Kit.byLevel(c, 0.01, 0.02) + 0.02 * getStats().getFinalAP() / 100) * Kit.maxHp(t);
        Kit.magic(c, t, Kit.isEpic(t) ? Math.min(150, d) : d);
        Fx.scatter(t.getLocation().add(0, 0.8, 0), 1.1, Material.MAGENTA_STAINED_GLASS, 6);
        Fx.scatter(t.getLocation().add(0, 0.8, 0), 0.8, Material.GOLD_BLOCK, 3);
    }
    private boolean isMarked(LivingEntity t) { return t.equals(marked) && System.currentTimeMillis() < markUntil; }

    @Override public void onTick(Player c) {
        if (marked == null) return;
        if (!isMarked(marked) || !Kit.alive(marked)) { marked = null; Fx.clear(markIcon); return; }
        double hp = Kit.hp(marked);
        // La cible vient d'être blessée : si le dernier attaquant est un allié, il consomme la marque
        if (hp < markHp - 0.5 && marked instanceof Player v) {
            UUID last = InstanceHelper.rewardManager(c).getLastAttacker(v.getUniqueId());
            Player by = last == null || last.equals(c.getUniqueId()) ? null : c.getServer().getPlayer(last);
            if (by != null && Kit.allies(c, c.getLocation(), 1e6, false).contains(by)) {
                marked = null;
                Fx.clear(markIcon);
                leverage(c, v);
                return;
            }
        }
        markHp = hp;
    }

    class AA extends BasicAttackAbility {
        AA() { super("renata", Material.AMETHYST_SHARD, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            boolean fresh = !isMarked(t);
            marked = t;
            markUntil = System.currentTimeMillis() + 6000;
            if (fresh) leverage(c, t);
            Fx.clear(markIcon);
            markIcon.addAll(Fx.itemOn(t, Material.AMETHYST_SHARD, 2.6, 0.6, 120));
            markHp = Kit.hp(t);
        }
    }

    class Q extends BaseAbility {
        private final Recast recast = new Recast();
        private LivingEntity held;
        Q() {
            super("q_renata", "Poignée de main", Material.LEAD, AbilitySlot.Q,
                    new double[]{16, 16, 16, 16, 16}, 9, 0, DamageType.MAGICAL);
            resourceCost = 80;
            previewLine(9, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 125, 170, 215, 260) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                recast.close();
                clearCostOverride();
                if (Kit.alive(held)) fling(c, held, dmg(s));
                return;
            }
            double dmg = dmg(s);
            Kit.sound(c, Sound.ENTITY_FISHING_BOBBER_THROW, 1f, 0.7f);
            // Main mécanique ouverte, au bout de son câble
            Location eye = c.getEyeLocation();
            Material g = Material.GOLD_BLOCK, k = Material.PURPLE_CONCRETE;
            Fx.Model hand = Fx.model(eye, eye.getYaw(), 1, 16, List.of(
                    new Fx.Part(k, 0, 0, 0, 0.75, 0.3, 0.6), new Fx.Part(g, 0.3, 0, 0.55, 0.14, 0.18, 0.6), new Fx.Part(g, 0.1, 0, 0.62, 0.14, 0.18, 0.7),
                    new Fx.Part(g, -0.1, 0, 0.62, 0.14, 0.18, 0.7), new Fx.Part(g, -0.3, 0, 0.55, 0.14, 0.18, 0.6), new Fx.Part(g, 0.52, 0, 0.1, 0.35, 0.18, 0.18),
                    new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0, 0, 0.9, 0.45, 0.4), new Fx.Part(Material.IRON_BLOCK, 0, 0, -1.1, 0.12, 0.12, 1.6)));
            hand.pose(eye.getYaw(), eye.getPitch(), 1, 1);
            Vector way = eye.getDirection().multiply(14.5 / 20);
            Kit.repeat(0, 1, 15, i -> hand.move(eye.clone().add(way.clone().multiply(i + 1))));
            Kit.shotFrom(c, eye, eye.getDirection(), 9, 0.7, 14.5, false, null, null, e -> {
                Kit.magic(c, e, dmg);
                Kit.root(e, 20);
                Fx.ringOn(e, 0.8, Material.PURPLE_CONCRETE, 20);
                Kit.reveal(c, e, 20);
                if (!Kit.alive(c) || !Kit.alive(e) || Kit.isEpic(e)) return;
                held = e;
                Fx.link(c, e, Material.MAGENTA_CONCRETE, 0.16, 20);
                Kit.slow(c, 0.30, 20);
                Kit.disarm(c, 20);
                double left = getRemainingCooldown(c);
                resetCooldown(c); overrideCost(0);
                recast.open(20, () -> {
                    clearCostOverride();
                    triggerCooldown(c, s);
                    reduceCooldown(c, getRemainingCooldown(c) - Math.max(0, left - 1));
                });
                Kit.msg(c, "Relance : projeter la cible où tu regardes", NamedTextColor.LIGHT_PURPLE);
            }, (hits, at) -> hand.remove());
        }
        private void fling(Player c, LivingEntity e, double dmg) {
            boolean champ = Kit.isChampion(e);
            Set<UUID> hit = new HashSet<>();
            hit.add(e.getUniqueId());
            Kit.push(e, Kit.facing(c), 2.75, 11, null);
            Fx.trail(e, Material.MAGENTA_STAINED_GLASS, 6);
            Fx.slash(c, 1.6, 140, Material.PURPLE_STAINED_GLASS);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1f, 0.8f);
            Kit.repeat(1, 1, 7, i -> {
                if (!Kit.alive(e) || !Kit.hasChampion(c)) return;
                for (LivingEntity o : Kit.enemies(c, e.getLocation(), 1.3)) {
                    if (!hit.add(o.getUniqueId())) continue;
                    Kit.magic(c, o, dmg);
                    Fx.explode(o.getLocation(), 1.1, Material.MAGENTA_STAINED_GLASS, Material.GOLD_BLOCK);
                    if (champ) Kit.stun(o, 10);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Grappin : %.0f dégâts magiques et immobilisation de 1 s. Relance : projette la cible dans la direction visée, mêmes dégâts aux ennemis percutés, étourdis 0,5 s si c'est un champion.", dmg(s));
        }
    }

    /** Patronage sur un champion : accélération croissante, puis sursis au lieu de mourir. */
    private final class Bailout {
        final Player c, ally;
        final double speed, attack;
        final Set<Player> foes = new HashSet<>(); // ennemis proches et vivants au tick précédent
        int left = 100, age = 0, burns = 0;
        boolean burning = false, over = false;
        BukkitTask task;
        List<Display> icon = new ArrayList<>(); // contrat au-dessus de l'allié, tant que le Patronage dure

        Bailout(Player c, Player ally, double attack, double speed) {
            this.c = c; this.ally = ally; this.attack = attack; this.speed = speed;
        }
        void start() {
            if (!Stealth.is(ally)) icon = Fx.itemOn(ally, Material.TOTEM_OF_UNDYING, 2.7, 0.55, 2400);
            task = Kit.repeat(0, 1, 2400, i -> tick());
            if (!ally.equals(c)) guard();
        }
        private void guard() {
            Kit.guardDeath(ally, 2400, false, () -> {
                if (over || burning) return false;
                burn();
                return true;
            });
        }
        private void tick() {
            if (!Kit.alive(ally) || !Kit.hasChampion(ally) || !burning && left-- <= 0) { end(); return; }
            boolean takedown = foes.stream().anyMatch(p -> !Kit.alive(p) && p.isOnline());
            foes.clear();
            foes.addAll(Kit.enemyChampions(ally, ally.getLocation(), 13));
            foes.removeIf(p -> !Kit.alive(p));
            var hp = Kit.champ(ally).getHPSystem();
            if (burning) {
                if (takedown) { // élimination pendant le sursis : sauvé avec 20 % des PV
                    hp.setCurrentHP(hp.getMaxHP() * 0.20);
                    Kit.msg(ally, "💼 Sauvé !", NamedTextColor.GREEN);
                    Kit.sound(ally, Sound.ITEM_TOTEM_USE, 0.8f, 1.3f);
                    Fx.pillar(ally.getLocation(), 1.4, 5, Material.YELLOW_STAINED_GLASS, 14);
                    end();
                } else if (++age % 5 == 0) {
                    if (!Stealth.is(ally)) Fx.rise(ally, burns % 2 == 0 ? Material.MAGENTA_STAINED_GLASS : Material.PURPLE_CONCRETE, 5);
                    // Le dernier palier est toujours mortel, même avec un bouclier ou des soins
                    double burn = hp.getMaxHP() * 0.10;
                    if (++burns >= 40) { hp.setCurrentHP(1); Kit.stats(ally).clearShields(); }
                    DamageUtil.damage(null, ally, burn, true, DamageUtil.Type.TRUE);
                }
                return;
            }
            if (takedown) { left = 100; age = 0; }
            if (age++ % 5 == 0 && !foes.isEmpty()) {
                double f = 1 + Math.min(1, age / 100.0);
                Kit.attackSpeed(ally, attack * f, 5);
                Kit.speed(ally, speed * f, 5);
                if (age % 20 == 1 && !Stealth.is(ally)) Fx.rise(ally, Material.MAGENTA_STAINED_GLASS, 4);
            }
        }
        void burn() {
            burning = true; age = 0;
            Fx.explode(ally.getLocation(), 1.8, Material.MAGENTA_STAINED_GLASS, Material.PURPLE_CONCRETE);
            Fx.clear(icon);
            if (!Stealth.is(ally)) icon = Fx.itemOn(ally, Material.WITHER_ROSE, 2.7, 0.8, 220);
            var hp = Kit.champ(ally).getHPSystem();
            hp.setCurrentHP(hp.getMaxHP());
            Kit.msg(ally, "💼 Sursis : élimine un champion pour survivre !", NamedTextColor.LIGHT_PURPLE);
            Kit.sound(ally, Sound.ITEM_TOTEM_USE, 1f, 0.7f);
        }
        void end() {
            over = true;
            Fx.clear(icon);
            if (task != null) task.cancel();
            if (self == this) self = null;
        }
    }

    @Override public boolean preventDeath(Player c, Player killer) {
        if (self == null || self.over || self.burning) return false;
        self.burn();
        return true;
    }
    @Override public void onDeath(Player c, Player killer) { if (self != null) self.end(); }

    class W extends BaseAbility {
        W() {
            super("w_renata", "Patronage", Material.TOTEM_OF_UNDYING, AbilitySlot.W,
                    new double[]{28, 27, 26, 25, 24}, 8, 0, DamageType.MAGICAL);
            resourceCost = 80;
        }
        private double attack(ChampionStats s) { return Kit.at(getLevel(), 0.10, 0.15, 0.20, 0.25, 0.30) + s.getFinalAP() / 10000; }
        private double speed(ChampionStats s) { return Kit.at(getLevel(), 0.10, 0.125, 0.15, 0.175, 0.20) + s.getFinalAP() / 10000; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAllyOrSelf(c, 8.65);
            Bailout b = new Bailout(c, ally, attack(s), speed(s));
            if (ally.equals(c)) {
                if (self != null) {
                    if (self.burning) { cancelCast(); return; }
                    self.end();
                }
                self = b;
            }
            b.start();
            if (!Stealth.is(ally)) {
                if (!ally.equals(c)) Fx.link(c, ally, Material.MAGENTA_STAINED_GLASS, 0.14, 10);
                Fx.rise(ally, Material.MAGENTA_STAINED_GLASS, 9);
            }
            Kit.sound(c, Sound.ITEM_BOTTLE_FILL, 1f, 1.2f);
            if (!ally.equals(c)) Kit.msg(ally, "💼 Patronage de Renata", NamedTextColor.LIGHT_PURPLE);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Un allié (ou soi) gagne pendant 5 s jusqu'à %.0f%% de vitesse d'attaque et %.0f%% de vitesse près des ennemis. Au lieu de mourir, il récupère ses PV puis brûle : une élimination le sauve avec 20%% de ses PV.",
                    200 * attack(s), 200 * speed(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_renata", "Programme de fidélité", Material.FIREWORK_ROCKET, AbilitySlot.E,
                    new double[]{14, 13, 12, 11, 10}, 8, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 80, 90, 100, 110};
            previewLine(8, 2.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 95, 125, 155, 185) + 0.55 * s.getFinalAP(); }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 50, 65, 80, 95, 110) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), shield = shield(s);
            Location pos = c.getLocation().add(0, 1, 0);
            Vector dir = Kit.facing(c), step = dir.clone().multiply(14.5 / 20), side = new Vector(-dir.getZ(), 0, dir.getX());
            Set<UUID> hit = new HashSet<>();
            hit.add(c.getUniqueId());
            Kit.shield(c, c, shield, 60);
            Fx.shield(c, Material.MAGENTA_STAINED_GLASS, 60);
            Fx.wave(c.getLocation(), 2.25, Material.MAGENTA_STAINED_GLASS, 8);
            // Deux roquettes partent de ses flancs et se rejoignent devant elle, puis n'en font qu'une
            double yaw = c.getLocation().getYaw();
            Fx.Model[] twins = {rocket(pos, yaw, 0.7, 11), rocket(pos, yaw, 0.7, 11)};
            Kit.repeat(0, 1, 9, i -> {
                double u = (i + 1) / 9.0;
                for (int k = 0; k < 2; k++) twins[k].move(pos.clone().add(side.clone().multiply((k == 0 ? 1.6 : -1.6) * Math.sin(Math.PI * (0.35 + 0.65 * u)))));
                if (i == 8) for (var m : twins) m.remove();
            });
            Fx.Model[] big = {null};
            touch(c, pos, 2.25, hit, dmg, shield); // départ : autour de Renata
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.8f);
            BukkitTask[] task = new BukkitTask[1];
            task[0] = Kit.repeat(9, 1, 11, i -> {
                if (big[0] == null) big[0] = rocket(pos, yaw, 1.3, 13);
                Location next = pos.clone().add(step);
                if (!c.isOnline() || !Kit.hasChampion(c)
                        || fr.lolmc.champion.impl.mid.Yasuo.blocksProjectile(c, pos, next)) { task[0].cancel(); big[0].remove(); return; }
                boolean end = i == 10 || next.getBlock().getType().isSolid();
                if (!next.getBlock().getType().isSolid()) pos.add(step);
                big[0].move(pos);
                if (i % 2 == 0) Fx.sphere(pos.clone().subtract(dir.clone().multiply(1.2)), 0.35, Material.PURPLE_STAINED_GLASS, 9); // fumée
                touch(c, pos, end ? 3.25 : 1.4, hit, dmg, shield);
                if (!end) return;
                big[0].remove();
                Fx.explode(pos.clone().subtract(0, 1, 0), 3.25, Material.MAGENTA_STAINED_GLASS, Material.GOLD_BLOCK);
                pos.getWorld().playSound(pos, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.5f);
                task[0].cancel();
            });
        }
        private static Fx.Model rocket(Location at, double yaw, double scale, int ticks) {
            Material p = Material.PURPLE_CONCRETE, g = Material.GOLD_BLOCK;
            return Fx.model(at, yaw, scale, ticks, List.of(
                    new Fx.Part(p, 0, 0, 0, 0.36, 0.36, 1.1), new Fx.Part(g, 0, 0, 0.65, 0.24, 0.24, 0.3), new Fx.Part(g, 0, 0, -0.4, 0.8, 0.06, 0.3),
                    new Fx.Part(g, 0, 0, -0.4, 0.06, 0.8, 0.3), new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0, -0.95, 0.3, 0.3, 0.7)));
        }
        /** Ennemis blessés et ralentis, alliés protégés, une seule fois par lancer. */
        private void touch(Player c, Location at, double r, Set<UUID> hit, double dmg, double shield) {
            for (LivingEntity e : Kit.enemies(c, at, r)) {
                if (!hit.add(e.getUniqueId())) continue;
                Kit.magic(c, e, dmg);
                Kit.slow(e, 0.30, 40);
            }
            for (Player a : Kit.allies(c, at, r + 0.5, false)) if (hit.add(a.getUniqueId())) {
                Kit.shield(c, a, shield, 60);
                Fx.shield(a, Material.MAGENTA_STAINED_GLASS, 60);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Roquettes : %.0f dégâts magiques et ralentissement de 30%% (2 s) aux ennemis ; bouclier de %.0f (3 s) à Renata et aux alliés touchés.", dmg(s), shield(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_renata", "Prise de contrôle hostile", Material.DRAGON_BREATH, AbilitySlot.R,
                    new double[]{150, 130, 110}, 20, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(20, 5);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int ticks = (int) Math.round(Kit.at(getLevel(), 25, 35, 45));
            Location pos = c.getLocation().add(0, 1, 0);
            Vector dir = Kit.facing(c), side = new Vector(-dir.getZ(), 0, dir.getX());
            Set<UUID> hit = new HashSet<>();
            Kit.slow(c, 0.95, 15);
            Kit.sound(c, Sound.ENTITY_EVOKER_PREPARE_ATTACK, 1f, 0.8f);
            BukkitTask[] task = new BukkitTask[1];
            double[] done = {0};
            // Annonce : couloir du nuage au sol pendant l'incantation
            Location foot = c.getLocation().add(0, 0.1, 0);
            for (int k = -1; k <= 1; k += 2) Fx.beam(foot.clone().add(side.clone().multiply(2.5 * k)), dir, 20, 0.25, Material.MAGENTA_STAINED_GLASS, null, 18);
            Fx.orbit(c, Material.DRAGON_BREATH, 4, 1.1, 15);
            Fx.Model[] cloud = {null};
            task[0] = Kit.repeat(15, 1, 64, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c) || i == 0 && !Kit.alive(c) || done[0] >= 20) {
                    task[0].cancel();
                    if (cloud[0] != null) { cloud[0].remove(); Fx.wave(pos.clone().subtract(0, 1, 0), 2.5, Material.PURPLE_STAINED_GLASS, 10); }
                    return;
                }
                if (i == 0) cloud[0] = cloud(pos, dir);
                double st = 0.325 + 0.175 * Math.min(1, done[0] / 20); // le nuage accélère de 6,5 à 10 blocs/s
                done[0] += st;
                pos.add(dir.clone().multiply(st));
                cloud[0].move(pos.clone().add(0, 0.15 * Math.sin(i * 0.5), 0));
                if (i % 4 == 0) Fx.sphere(pos.clone().add(side.clone().multiply((i / 4 % 3 - 1) * 1.6)).subtract(dir.clone().multiply(1.2)), 0.9,
                        i % 8 == 0 ? Material.MAGENTA_STAINED_GLASS : Material.PURPLE_STAINED_GLASS, 14); // volutes laissées derrière
                for (LivingEntity e : Kit.enemies(c, pos, 2.5))
                    if ((Kit.isChampion(e) || Kit.isMinion(e)) && hit.add(e.getUniqueId())) berserk(c, e, ticks);
            });
        }
        /** Vague de gaz large de 5 blocs, crête plus haute au milieu. */
        private Fx.Model cloud(Location at, Vector dir) {
            Material a = Material.MAGENTA_STAINED_GLASS, b = Material.PURPLE_STAINED_GLASS, k = Material.PINK_STAINED_GLASS;
            return Fx.model(at, Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())), 1, 68, List.of(
                    new Fx.Part(a, 0, 0.3, 0.3, 1.5, 2.2, 1.5, 0.3), new Fx.Part(b, 1.1, 0.1, 0.1, 1.3, 1.8, 1.4, 0.5), new Fx.Part(b, -1.1, 0.1, 0.1, 1.3, 1.8, 1.4, -0.4),
                    new Fx.Part(a, 2, -0.2, -0.3, 1, 1.3, 1.2, 0.2), new Fx.Part(a, -2, -0.2, -0.3, 1, 1.3, 1.2, 0.6), new Fx.Part(k, 0.5, 1.2, 0, 0.8, 0.8, 0.8, 0.7),
                    new Fx.Part(k, -0.6, 1.1, 0.2, 0.7, 0.7, 0.7, 0.3), new Fx.Part(b, 0, -0.4, -0.9, 2.6, 0.9, 1, 0.2), new Fx.Part(k, 1.6, 0.8, -0.2, 0.6, 0.6, 0.6, 0.5),
                    new Fx.Part(k, -1.7, 0.7, 0, 0.55, 0.55, 0.55, 0.9), new Fx.Part(Material.GOLD_BLOCK, 0.4, 0.4, 0.4, 0.14, 0.14, 0.14), new Fx.Part(Material.GOLD_BLOCK, -0.9, 0, 0.3, 0.14, 0.14, 0.14)));
        }

        /** Cible la plus proche à frapper : d'abord ses propres alliés (champions, puis sbires), sinon ses ennemis. */
        private LivingEntity victim(Player c, LivingEntity t) {
            LivingEntity best = null; double score = Double.MAX_VALUE;
            for (LivingEntity e : Kit.enemies(c, t.getLocation(), 9)) {
                if (e.equals(t) || Kit.isMonster(e) || !Kit.alive(e)) continue;
                double d = e.getLocation().distance(t.getLocation()) + (Kit.isChampion(e) ? 0 : 20);
                if (d < score) { score = d; best = e; }
            }
            if (best != null) return best;
            for (Player a : Kit.allies(c, t.getLocation(), 9, true)) {
                double d = a.getLocation().distance(t.getLocation());
                if (d < score) { score = d; best = a; }
            }
            return best;
        }
        private void berserk(Player c, LivingEntity t, int ticks) {
            LivingEntity v = victim(c, t);
            if (v == null) { Kit.stun(t, ticks); return; }
            Kit.charm(t, v, ticks); // marche vers sa victime sans pouvoir agir autrement
            if (!Kit.immobilized(t)) return; // insensible aux contrôles
            Player p = t instanceof Player x ? x : null;
            if (p == null || !Stealth.is(p)) Fx.icon(t, Material.REDSTONE, ticks); // rage
            if (p != null) Kit.msg(p, "😵 Fou furieux !", NamedTextColor.LIGHT_PURPLE);
            double ad = p != null ? Kit.stats(p).getFinalAD() : MobCombat.getAD(t);
            double speed = p != null ? Kit.stats(p).getFinalAttackSpeed() : MobCombat.getAttackSpeed(t);
            double reach = p != null ? Kit.champ(p).getAutoAttackRange() : 2.5;
            int period = (int) Math.max(8, Math.round(20 / (speed * 2))); // +100 % de vitesse d'attaque
            Kit.repeat(4, period, Math.max(1, (ticks - 4) / period + 1), i -> {
                if (!Kit.alive(t) || !Kit.alive(v) || !Kit.immobilized(t) || !v.getWorld().equals(t.getWorld())
                        || v.getLocation().distance(t.getLocation()) > reach) return;
                Fx.cut(v, Material.MAGENTA_STAINED_GLASS, 1);
                // Un coup porté à un allié est crédité à Renata
                if (Kit.isEnemy(c, v)) DamageUtil.damageEntity(c, v, ad, false, DamageUtil.Type.PHYSICAL);
                else if (v instanceof Player a) DamageUtil.damage(p, a, ad, false, DamageUtil.Type.PHYSICAL);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Nuage chimique : les champions et sbires ennemis deviennent fous furieux %.2f s et attaquent leurs propres alliés avec +100%% de vitesse d'attaque.",
                    Kit.at(getLevel(), 1.25, 1.75, 2.25));
        }
    }
}
