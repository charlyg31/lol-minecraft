package fr.lolmc.champion.impl.top;

import fr.lolmc.champion.kit.Stealth;
import java.util.List;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.game.MinionManager;
import fr.lolmc.instance.InstanceHelper;
import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Poppy, valeurs du wiki LoL. */
public final class Poppy extends BaseChampion {

    private long bucklerAt = 0;                 // passif : prochain bouclier lancé
    private double armorApplied = 0, mrApplied = 0;
    private final Recast charge = new Recast(); // Verdict de la gardienne en cours de charge

    private static final List<Part> BUCKLER = List.of(
            new Part(Material.GOLD_BLOCK, 0, 0.1, 0, 0.95, 0.1, 0.6), new Part(Material.GOLD_BLOCK, 0, 0.1, 0, 0.6, 0.1, 0.95),
            new Part(Material.IRON_BLOCK, 0, 0.15, 0, 0.5, 0.12, 0.5), new Part(Material.LAPIS_BLOCK, 0, 0.22, 0, 0.2, 0.1, 0.2));
    private static final List<Part> HAMMER = List.of( // manche vers l'avant, tête au bout
            new Part(Material.DARK_OAK_PLANKS, 0, 0, 1.2, 0.14, 0.14, 2.2), new Part(Material.GOLD_BLOCK, 0, 0, 0.1, 0.22, 0.22, 0.2),
            new Part(Material.IRON_BLOCK, 0, 0, 2.6, 0.75, 1.3, 0.75), new Part(Material.GOLD_BLOCK, 0, 0.72, 2.6, 0.9, 0.2, 0.9),
            new Part(Material.GOLD_BLOCK, 0, -0.72, 2.6, 0.9, 0.2, 0.9), new Part(Material.GOLD_BLOCK, 0, 0, 2.6, 0.8, 0.25, 0.8));
    private static final List<Part> SHOCKWAVE = List.of( // onde large de 1,8 bloc
            new Part(Material.GOLD_BLOCK, 0, 0, 0.3, 0.6, 1.5, 0.3), new Part(Material.GOLD_BLOCK, 0.55, -0.1, 0.05, 0.5, 1.1, 0.25),
            new Part(Material.GOLD_BLOCK, -0.55, -0.1, 0.05, 0.5, 1.1, 0.25), new Part(Material.YELLOW_STAINED_GLASS, 0, 0, -0.4, 1.3, 1.2, 0.9),
            new Part(Material.YELLOW_STAINED_GLASS, 0, -0.1, -1.2, 0.8, 0.8, 0.9));
    private Fx.Model hammer; // marteau géant levé pendant la charge de l'ultime

    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Modèle qui avance avec un projectile ; celui-ci le retire en s'arrêtant. */
    private static Fx.Model fly(Location start, Vector dir, double speed, double range, List<Part> parts) {
        Location from = start.clone();
        Vector d = dir.clone().normalize();
        double yaw = yaw(d), pitch = -Math.toDegrees(Math.asin(Math.clamp(d.getY(), -1, 1)));
        int life = (int) (range / speed * 20) + 3;
        Fx.Model m = Fx.model(from, yaw, 1, life, parts);
        m.pose(yaw, pitch, 1, 1);
        Kit.repeat(0, 1, life, i -> { if (m.alive()) m.move(from.clone().add(d.clone().multiply(speed / 20 * (i + 1)))); });
        return m;
    }
    /** Bords d'un couloir au sol. */
    private static void lane(Location from, Vector dir, double length, double half, Material m, int ticks) {
        Vector side = new Vector(-dir.getZ(), 0, dir.getX()).multiply(half);
        for (int k = -1; k <= 1; k += 2) Fx.beam(from.clone().add(side.clone().multiply(k)).add(0, 0.1, 0), dir, length, 0.24, m, null, ticks);
    }

    public Poppy() {
        super("poppy", "Poppy", ChampionRole.TOP,
                new ChampionStats(610, 56, 0, 35, 32, 0.658, 0, 345, 1.25, 9));
        getStats().setGrowthStats(110, 4, 5, 2.05, 0.025, 0.8);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 300, 45, 7, 0.7);
    }

    private boolean bucklerReady() { return System.currentTimeMillis() >= bucklerAt; }

    @Override public void onTick(Player self) {
        setLolAttackRange(bucklerReady() ? 475 : 125);
        // Présence immuable (passif) : résistances totales +16 %, doublées sous 40 % des PV
        double pct = Kit.rank(self, 2) == 0 ? 0 : Kit.hpRatio(self) < 0.40 ? 0.32 : 0.16;
        ChampionStats s = getStats();
        double a = (s.getFinalArmor() - armorApplied) * pct, m = (s.getFinalMagicResist() - mrApplied) * pct;
        s.addBonusArmor(a - armorApplied); s.addBonusMR(m - mrApplied);
        armorApplied = a; mrApplied = m;
        if (charge.active()) {
            if (LolPlugin.getInstance().getCCManager().canCastAbility(self.getUniqueId())) {
                Kit.disarm(self, 6);
                Kit.msg(self, "🔨 Relance pour frapper", NamedTextColor.GOLD);
            }
            else ((R) getAbility(4)).fail(self);
        }
    }
    @Override public void onDeath(Player self, Player killer) { if (charge.active()) ((R) getAbility(4)).fail(self); }

    /** Pendant la charge de l'ultime, les autres sorts sont indisponibles. */
    private boolean charging(Player c) {
        if (!charge.active()) return false;
        Kit.msg(c, "Relance l'ultime pour frapper", NamedTextColor.GRAY);
        return true;
    }

    private void throwBuckler(Player c, LivingEntity t) {
        bucklerAt = System.currentTimeMillis() + (long) (1000 * Kit.byStep(c, new int[]{7, 13}, 16, 12, 8));
        Kit.magic(c, t, Kit.byLevel(c, 20, 180));
        Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 1.3f);
        if (!Kit.alive(t)) { pickUp(c); return; } // cible tuée : il revient dans sa main
        Vector back = Kit.toward(t.getLocation(), c.getLocation());
        Location at = t.getLocation().add(back).add(new Vector(-back.getZ(), 0, back.getX()).multiply(Math.random() < 0.5 ? 1.5 : -1.5));
        Location from = t.getLocation().add(0, 1.4, 0);
        Fx.Model d = Fx.model(from, 0, 1, 101, BUCKLER);
        Vector path = at.toVector().subtract(from.toVector());
        Kit.repeat(0, 1, 20, i -> { // il rebondit et retombe en 1 s
            double u = (i + 1) / 20.0;
            d.move(from.clone().add(path.clone().multiply(u)).add(0, 6 * u * (1 - u), 0));
            if (i % 5 == 0) d.pose(90 * (i / 5 + 1), 0, 1, 5);
            if (i == 19) Kit.ring(at, 1.5, Material.YELLOW_STAINED_GLASS, 80);
        });
        boolean[] gone = {false};
        Kit.repeat(20, 2, 40, i -> { // tombe en 1 s, reste 4 s
            if (gone[0]) return;
            if (Kit.alive(c) && c.getWorld().equals(at.getWorld()) && c.getLocation().distance(at) <= 1.5) { gone[0] = true; pickUp(c); }
            else if (!Kit.enemyChampions(c, at, 1.1).isEmpty()) gone[0] = true; // piétiné
            if (gone[0]) d.remove();
        });
    }
    private void pickUp(Player c) {
        Kit.shield(c, c, Kit.byLevel(c, 0.11, 0.20) * getStats().getFinalMaxHP(), 60);
        Fx.shield(c, Material.YELLOW_STAINED_GLASS, 60);
        Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 1.2f);
    }

    class AA extends BasicAttackAbility {
        AA() { super("poppy", Material.MACE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (bucklerReady()) throwBuckler(c, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_poppy", "Commotion", Material.IRON_PICKAXE, AbilitySlot.Q,
                    new double[]{8, 7, 6, 5, 4}, 4.6, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{35, 40, 45, 50, 55};
            previewLine(4.6, 1.6);
        }
        private double pct() { return Kit.at(getLevel(), 0.07, 0.075, 0.08, 0.085, 0.09); }
        private double flat(ChampionStats s) { return Kit.at(getLevel(), 30, 55, 80, 105, 130) + 0.75 * s.getBonusAD(); }
        private void strike(Player c, Location from, Vector dir, double flat) {
            for (var e : Kit.inLine(c, from, dir, 4.6, 0.8)) {
                double hp = pct() * Kit.maxHp(e);
                if (!Kit.isChampion(e)) hp = Math.min(hp, Kit.at(getLevel(), 70, 105, 140, 175, 210));
                Kit.phys(c, e, flat + hp);
            }
            for (double d = 0.9; d < 4.6; d += 1.4) Fx.scatter(from.clone().add(dir.clone().multiply(d)), 0.9, Material.CRACKED_STONE_BRICKS, 6);
            c.getWorld().playSound(from, Sound.ITEM_MACE_SMASH_GROUND, 1f, 0.8f);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charging(c)) { cancelCast(); return; }
            double flat = flat(s), slow = Kit.at(getLevel(), 0.20, 0.23, 0.26, 0.29, 0.32) + 0.008 * s.getBonusHP() / 100;
            Fx.Model swing = Fx.model(c.getLocation().add(0, 1, 0), c.getLocation().getYaw(), 0.9, 14, HAMMER);
            swing.pose(c.getLocation().getYaw(), -85, 0.9, 1);
            Kit.later(4, () -> { swing.move(c.getLocation().add(0, 1, 0)); swing.pose(c.getLocation().getYaw(), 20, 0.9, 3); });
            Kit.later(7, () -> { // 0,3325 s de lancer
                if (!Kit.alive(c)) { swing.remove(); return; }
                Location from = c.getLocation(); Vector dir = Kit.facing(c);
                strike(c, from, dir, flat);
                Fx.crack(from, dir, 4.6, Material.CRACKED_STONE_BRICKS, 14);
                lane(from, dir, 4.6, 0.8, Material.YELLOW_STAINED_GLASS, 20); // la zone reste jusqu'à l'éclatement
                Kit.repeat(0, 5, 4, i -> { for (var e : Kit.inLine(c, from, dir, 4.6, 0.8)) Kit.slow(e, slow, 7); });
                Kit.later(20, () -> { if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    strike(c, from, dir, flat);
                    for (double d = 1; d < 4.6; d += 1.3) Fx.spikes(from.clone().add(dir.clone().multiply(d)), 0.7, 3, Material.GOLD_BLOCK, 4);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Frappe le sol : %.0f + %.1f%% des PV max en dégâts physiques et ralentissement, puis la zone éclate 1 s après pour les mêmes dégâts.",
                    flat(s), pct() * 100);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_poppy", "Présence immuable", Material.SHIELD, AbilitySlot.W,
                    new double[]{20, 18, 16, 14, 12}, 0, 4, DamageType.MAGICAL);
            resourceCost = 50;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 110, 150, 190, 230) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charging(c)) { cancelCast(); return; }
            double dmg = dmg(s);
            Kit.speed(c, 0.40, 40);
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
            Fx.ringOn(c, 4, Material.YELLOW_STAINED_GLASS, 40);
            Fx.rise(c, Material.GOLD_BLOCK, 8);
            Map<UUID, Location> last = new HashMap<>();
            Set<UUID> stopped = new HashSet<>();
            var cc = LolPlugin.getInstance().getCCManager();
            Kit.repeat(0, 1, 40, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                for (Player e : Kit.enemyChampions(c, c.getLocation(), 9)) {
                    Location now = e.getLocation(), before = last.put(e.getUniqueId(), now.clone());
                    if (before == null || !Kit.alive(e) || stopped.contains(e.getUniqueId())) continue;
                    // Une ruée se reconnaît à sa vitesse ; une cible déjà projetée par un contrôle ne compte pas
                    double moved = Kit.flatDistance(before, now); // au-delà de 2 blocs par tick : téléportation (Flash)
                    if (moved < 0.48 || moved > 2 || cc.isStunned(e.getUniqueId())
                            || now.distance(c.getLocation()) > 4.5) continue;
                    stopped.add(e.getUniqueId());
                    Fx.wave(now, 1.4, Material.GOLD_BLOCK, 8);
                    Fx.icon(e, Material.SHIELD, 15);
                    now.getWorld().playSound(now, Sound.ITEM_SHIELD_BLOCK, 1f, 0.8f);
                    Kit.magic(c, e, dmg);
                    if (cc.isCcImmune(e) || fr.lolmc.util.Untargetable.is(e) || !Kit.alive(e)) continue;
                    Kit.knockup(e, 10);
                    Kit.later(10, () -> { if (Kit.alive(e)) Kit.slow(e, 0.25, 40); });
                    Kit.repeat(0, 1, 10, k -> { // la ruée est retenue sur place
                        if (!Kit.alive(e) || Kit.flatDistance(e.getLocation(), now) < 0.1) return;
                        Location hold = now.clone(); hold.setY(e.getLocation().getY());
                        hold.setYaw(e.getLocation().getYaw()); hold.setPitch(e.getLocation().getPitch());
                        e.teleport(hold);
                    });
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : +16%% d'armure et de résistance magique (32%% sous 40%% des PV). Actif : +40%% de vitesse 2 s ; les ruées ennemies proches sont stoppées et subissent %.0f dégâts magiques.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_poppy", "Charge héroïque", Material.GOLDEN_HORSE_ARMOR, AbilitySlot.E,
                    new double[]{14, 13, 12, 11, 10}, 4.75, 0, DamageType.PHYSICAL);
            resourceCost = 70;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.60 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charging(c)) { cancelCast(); return; }
            LivingEntity target = Kit.aimed(c, 5.4);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            int stun = (int) Kit.at(getLevel(), 32, 34, 36, 38, 40);
            Vector dir = Kit.toward(c.getLocation(), target.getLocation());
            // Ruée vers la position de la cible au lancer : elle peut s'écarter à temps
            double run = Math.max(0, Kit.flatDistance(c.getLocation(), target.getLocation()) - 1.4);
            Fx.trail(c, Material.GOLD_BLOCK, 12);
            Kit.sound(c, Sound.ENTITY_HORSE_GALLOP, 1f, 1.2f);
            Kit.dash(c, c.getLocation().add(dir.clone().multiply(run)), 18, () -> {
                if (!Kit.alive(target) || Kit.flatDistance(c.getLocation(), target.getLocation()) > 2.6) return;
                Kit.phys(c, target, dmg);
                Kit.impact(target, Material.IRON_BLOCK);
                if (!Kit.alive(target)) return;
                Kit.dash(c, c.getLocation().add(dir.clone().multiply(4)), 18, null);
                Kit.push(target, dir, 4, 18, wall -> {
                    if (!wall || !Kit.alive(target)) return;
                    Kit.phys(c, target, dmg);
                    Kit.stun(target, stun);
                    Fx.explode(target.getLocation(), 1.5, Material.YELLOW_STAINED_GLASS, Material.COBBLESTONE);
                    Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 0.8f, 0.8f);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge une cible et la pousse : %.0f dégâts physiques. Contre un mur : mêmes dégâts en plus et étourdie %.1f s.",
                    dmg(s), Kit.at(getLevel(), 1.6, 1.7, 1.8, 1.9, 2));
        }
    }

    class R extends BaseAbility {
        private long start;
        R() {
            super("r_poppy", "Verdict de la gardienne", Material.NETHERITE_AXE, AbilitySlot.R,
                    new double[]{140, 120, 100}, 12, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(12, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 150, 200) + 0.45 * s.getBonusAD(); }

        /** Charge interrompue ou non relancée : recharge de 30 s. */
        void fail(Player c) {
            charge.close(); clearCostOverride();
            if (hammer != null) { hammer.remove(); hammer = null; }
            triggerCooldown(c, getStats());
            reduceCooldown(c, Math.max(0, getRemainingCooldown(c) - 30));
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!charge.active()) {
                start = System.currentTimeMillis();
                deferCooldown(); overrideCost(0);
                Kit.slow(c, 0.15, 80);
                charge.open(80, () -> fail(c));
                Fx.Model h = hammer = Fx.model(c.getLocation().add(0, 1.2, 0), c.getLocation().getYaw(), 0.5, 95, HAMMER);
                h.pose(c.getLocation().getYaw(), -75, 0.5, 1);
                Kit.repeat(1, 1, 80, i -> { // il grandit pendant 1 s : charge pleine
                    if (hammer != h || !charge.active()) return;
                    if (Stealth.is(c)) { h.remove(); return; }
                    h.move(c.getLocation().add(0, 1.2, 0));
                    if (i % 2 == 0) h.pose(c.getLocation().getYaw(), -75, 0.9 + 0.9 * Math.min(1, i / 20.0), 2);
                    if (i == 10 || i == 20) Fx.rise(c, Material.YELLOW_STAINED_GLASS, 6);
                });
                Kit.sound(c, Sound.ITEM_MACE_SMASH_AIR, 1f, 0.5f);
                Kit.msg(c, "🔨 Relance pour frapper", NamedTextColor.GOLD);
                return;
            }
            charge.close(); clearCostOverride();
            double held = (System.currentTimeMillis() - start) / 1000.0;
            Location from = c.getLocation(); Vector dir = Kit.facing(c);
            boolean quick = held < 0.5;
            int windup = quick ? 5 : 7; // 0,25 s ou 0,35 s : le marteau s'abat, puis frappe
            Fx.Model h = hammer; hammer = null;
            Kit.slow(c, 0.95, windup);
            if (h != null) { h.pose(from.getYaw(), 20, quick ? 1.1 : 1.8, windup - 1); Kit.later(windup + 6, h::remove); }
            Kit.later(windup, () -> {
                if (!Kit.alive(c)) { if (h != null) h.remove(); return; }
                Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 0.8f);
                if (quick) {
                    Fx.crack(from, dir, 5, Material.GOLD_BLOCK, 8);
                    lane(from, dir, 5, 0.9, Material.YELLOW_STAINED_GLASS, 10);
                    Fx.explode(from.clone().add(dir.clone().multiply(2.5)), 1.5, Material.YELLOW_STAINED_GLASS, Material.CRACKED_STONE_BRICKS);
                    for (var e : Kit.inLine(c, from, dir, 5, 0.9)) { Kit.phys(c, e, dmg(s)); if (Kit.alive(e)) Kit.knockup(e, 20); }
                    return;
                }
                double power = Math.min(1, held - 0.5), dmg = 2 * dmg(s), fly = 34 * (0.5 + 0.5 * power), reach = 8.5 + 3.5 * power;
                Location start = from.clone().add(0, 1, 0);
                Fx.wave(from, 2, Material.GOLD_BLOCK, 8);
                Fx.Model wave = fly(start, dir, 25, reach, SHOCKWAVE);
                // L'onde s'arrête sur le premier champion et frappe tout autour
                Kit.shotFrom(c, start, dir, reach, 0.9, 25, false, null, Kit::isChampion, null, (hit, at) -> {
                    wave.remove();
                    Fx.explode(at.clone().subtract(0, 0.9, 0), 2.25, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
                    for (var e : Kit.enemies(c, at, 2.25)) {
                        Kit.phys(c, e, dmg);
                        if (Kit.alive(e)) launch(c, e, dir, fly);
                    }
                });
            });
        }
        /** Vol plané au-dessus du décor vers la fontaine de la cible. */
        private void launch(Player c, LivingEntity e, Vector dir, double dist) {
            if (Kit.isEpic(e) || LolPlugin.getInstance().getCCManager().isCcImmune(e)) return;
            var team = e instanceof Player p ? LolPlugin.getInstance().getTeamManager().getTeam(p) : MinionManager.getMinionTeam(e);
            var map = InstanceHelper.mapManager(c);
            Location home = team == null || map == null ? null : map.getBaseSpawn(team), from = e.getLocation();
            if (home != null && !from.getWorld().equals(home.getWorld())) home = null;
            if (home != null) {
                double left = Kit.flatDistance(from, home);
                if (left <= 4) { Kit.knockup(e, 15); return; }
                dir = Kit.toward(from, home); dist = Math.min(dist, left);
            }
            Location dest = landing(from, dir, dist);
            if (dest == null) { Kit.knockup(e, 20); return; }
            int ticks = Math.max(8, (int) (Kit.flatDistance(from, dest) / 25 * 20));
            Kit.reveal(c, e, ticks + 20);
            Kit.stun(e, ticks);
            Kit.untargetable(e, ticks);
            Fx.trail(e, Material.GOLD_BLOCK, Math.min(ticks, 40));
            Vector path = dest.toVector().subtract(from.toVector());
            Kit.repeat(0, 1, ticks, i -> {
                if (!Kit.alive(e)) return;
                double u = (i + 1) / (double) ticks;
                Location l = from.clone().add(path.clone().multiply(u)).add(0, 24 * u * (1 - u), 0);
                l.setYaw(e.getLocation().getYaw()); l.setPitch(e.getLocation().getPitch());
                e.setFallDistance(0);
                e.teleport(u >= 1 || Kit.free(l) ? l : l.add(0, 6, 0));
            });
        }
        private Location landing(Location from, Vector dir, double dist) {
            for (double d = dist; d >= 2; d -= 1)
                for (int y = 0; y <= 5; y++)
                    for (int sign = 1; sign >= -1; sign -= 2) {
                        Location l = from.clone().add(dir.clone().multiply(d)).add(0, y * sign, 0);
                        if (Kit.free(l) && l.clone().add(0, -1, 0).getBlock().getType().isSolid()) return l;
                    }
            return null;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Relance rapide : %.0f dégâts physiques et projection 1 s. Chargé 0,5 s ou plus : onde de choc de %.0f dégâts qui renvoie les ennemis vers leur fontaine.",
                    dmg(s), 2 * dmg(s));
        }
    }
}
