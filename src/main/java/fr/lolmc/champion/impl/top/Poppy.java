package fr.lolmc.champion.impl.top;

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
import org.bukkit.entity.BlockDisplay;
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
        BlockDisplay d = Kit.display(at, Material.GOLD_BLOCK, 0.8f, 0.15f);
        Kit.later(101, d::remove);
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
            Kit.beam(from.clone().add(0, 0.2, 0), dir, 4.6, Material.CRACKED_STONE_BRICKS, 8);
            c.getWorld().playSound(from, Sound.ITEM_MACE_SMASH_GROUND, 1f, 0.8f);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charging(c)) { cancelCast(); return; }
            double flat = flat(s), slow = Kit.at(getLevel(), 0.20, 0.23, 0.26, 0.29, 0.32) + 0.008 * s.getBonusHP() / 100;
            Kit.later(7, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation(); Vector dir = Kit.facing(c);
                strike(c, from, dir, flat);
                Kit.repeat(0, 5, 4, i -> { for (var e : Kit.inLine(c, from, dir, 4.6, 0.8)) Kit.slow(e, slow, 7); });
                Kit.later(20, () -> { if (c.isOnline() && Kit.hasChampion(c)) strike(c, from, dir, flat); });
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
            Map<UUID, Location> last = new HashMap<>();
            Set<UUID> stopped = new HashSet<>();
            var cc = LolPlugin.getInstance().getCCManager();
            Kit.repeat(0, 1, 40, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                if (i % 10 == 0) Kit.ring(c.getLocation(), 4, Material.YELLOW_STAINED_GLASS, 12);
                for (Player e : Kit.enemyChampions(c, c.getLocation(), 9)) {
                    Location now = e.getLocation(), before = last.put(e.getUniqueId(), now.clone());
                    if (before == null || !Kit.alive(e) || stopped.contains(e.getUniqueId())) continue;
                    // Une ruée se reconnaît à sa vitesse ; une cible déjà projetée par un contrôle ne compte pas
                    double moved = Kit.flatDistance(before, now); // au-delà de 2 blocs par tick : téléportation (Flash)
                    if (moved < 0.48 || moved > 2 || cc.isStunned(e.getUniqueId())
                            || now.distance(c.getLocation()) > 4.5) continue;
                    stopped.add(e.getUniqueId());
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
            Kit.dashTo(c, target, 18, () -> {
                Kit.phys(c, target, dmg);
                if (!Kit.alive(target)) return;
                Kit.dash(c, c.getLocation().add(dir.clone().multiply(4)), 18, null);
                Kit.push(target, dir, 4, 18, wall -> {
                    if (!wall || !Kit.alive(target)) return;
                    Kit.phys(c, target, dmg);
                    Kit.stun(target, stun);
                    Kit.impact(target, Material.GOLD_BLOCK);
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
            triggerCooldown(c, getStats());
            reduceCooldown(c, Math.max(0, getRemainingCooldown(c) - 30));
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!charge.active()) {
                start = System.currentTimeMillis();
                deferCooldown(); overrideCost(0);
                Kit.slow(c, 0.15, 80);
                charge.open(80, () -> fail(c));
                Kit.sound(c, Sound.ITEM_MACE_SMASH_AIR, 1f, 0.5f);
                Kit.msg(c, "🔨 Relance pour frapper", NamedTextColor.GOLD);
                return;
            }
            charge.close(); clearCostOverride();
            double held = (System.currentTimeMillis() - start) / 1000.0;
            Location from = c.getLocation(); Vector dir = Kit.facing(c);
            if (held < 0.5) {
                for (var e : Kit.inLine(c, from, dir, 5, 0.9)) { Kit.phys(c, e, dmg(s)); Kit.knockup(e, 20); }
                Kit.beam(from.clone().add(0, 0.3, 0), dir, 5, Material.GOLD_BLOCK, 8);
            } else {
                double power = Math.min(1, held - 0.5), dmg = 2 * dmg(s), fly = 34 * (0.5 + 0.5 * power);
                // L'onde s'arrête sur le premier champion et frappe tout autour
                Kit.shotFrom(c, from.clone().add(0, 1, 0), dir, 8.5 + 3.5 * power, 0.9, 25, false, Material.GOLD_BLOCK, Kit::isChampion, null,
                        (hit, at) -> {
                            Kit.burst(at, Material.GOLD_BLOCK, 2);
                            for (var e : Kit.enemies(c, at, 2.25)) {
                                Kit.phys(c, e, dmg);
                                if (Kit.alive(e)) launch(c, e, dir, fly);
                            }
                        });
            }
            Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 0.8f);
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
