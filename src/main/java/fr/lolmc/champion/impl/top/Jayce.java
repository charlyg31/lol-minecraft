package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.impl.mid.Yasuo;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.item.HotbarManager;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Jayce, valeurs du wiki LoL. Deux formes : marteau (mêlée) et canon (distance). */
public final class Jayce extends BaseChampion {

    private record Gate(Location center, Vector along, long until) {}

    private boolean cannon = false;
    private BaseAbility[] otherForm;           // attaque, Q, W et E de l'autre forme, avec leur recharge
    private boolean transformHit = false;      // prochaine attaque renforcée par la transformation
    private double hammerResist = 0;           // armure et RM données par la forme marteau
    private int hyperShots = 0;                // Hypercharge : tirs restants
    private double hyperDamage = 1;
    private long hyperUntil = 0;
    private Gate gate;
    private final List<Display> hyperMarks = new ArrayList<>(); // un éclat par tir d'Hypercharge restant

    public Jayce() {
        super("jayce", "Jayce", ChampionRole.TOP,
                new ChampionStats(590, 59, 0, 22, 30, 0.658, 0, 335, 1.25, 6));
        getStats().setGrowthStats(109, 4.25, 5, 1.3, 0.03, 0.6);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new HammerAA()); setAbility(1, new HammerQ());
        setAbility(2, new HammerW()); setAbility(3, new HammerE()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 375, 45, 6, 0.8);
    }

    /** Palier de la transformation : connue dès le niveau 1, améliorée aux niveaux 6, 11 et 16. */
    private int tier() {
        int l = getStats().getChampionLevel();
        return l >= 16 ? 4 : l >= 11 ? 3 : l >= 6 ? 2 : 1;
    }

    private void setHammerResist(double v) {
        getStats().addBonusArmor(v - hammerResist);
        getStats().addBonusMR(v - hammerResist);
        hammerResist = v;
    }

    private void endHyper() {
        if (hyperShots == 0) return;
        hyperShots = 0;
        Fx.clear(hyperMarks);
        getStats().addBonusAttackSpeed(-3.60);
    }

    @Override public void onTick(Player self) {
        // La transformation ne coûte aucun point : rang plein d'office
        if (getLevelSystem().getAbilityRank(4) < 3) {
            getLevelSystem().getAbilityRanks()[4] = 3;
            getAbility(4).setLevel(3);
            refreshSlot(self, 4);
        }
        setHammerResist(cannon ? 0 : Kit.at(tier(), 5, 12, 19, 26) + 0.075 * getStats().getBonusAD());
        if (System.currentTimeMillis() >= hyperUntil) endHyper();
    }

    @Override public void onDeath(Player self, Player killer) { endHyper(); transformHit = false; }

    @Override public double basicAttackDamage(Player attacker, LivingEntity target, double ad, boolean crit) {
        double dmg = super.basicAttackDamage(attacker, target, ad, crit);
        if (hyperShots == 0) return dmg;
        dmg *= hyperDamage;
        if (hyperShots == 1) endHyper();
        else {
            hyperShots--;
            if (hyperMarks.size() > hyperShots) hyperMarks.removeLast().remove();
        }
        return dmg;
    }

    private void transform(Player c) {
        if (otherForm == null) otherForm = new BaseAbility[]{new CannonAA(), new CannonQ(), new CannonW(), new CannonE()};
        cannon = !cannon;
        transformHit = true;
        setLolAttackRange(cannon ? 500 : 125);
        setHammerResist(cannon ? 0 : Kit.at(tier(), 5, 12, 19, 26) + 0.075 * getStats().getBonusAD());
        for (int slot = 0; slot < 4; slot++) {
            BaseAbility next = otherForm[slot];
            otherForm[slot] = getAbility(slot);
            if (slot > 0) next.setLevel(getLevelSystem().getAbilityRank(slot));
            setAbility(slot, next);
            var item = c.getInventory().getItem(slot);
            if (HotbarManager.isLolItem(item)) c.getInventory().setItem(slot, item.withType(next.getIcon()));
            refreshSlot(c, slot);
        }
    }

    /** Effets à l'impact communs aux deux formes. */
    private void transformStrike(Player c, LivingEntity t) {
        if (!transformHit) return;
        transformHit = false;
        if (cannon) {
            double pct = Kit.at(tier(), 0.20, 0.25, 0.30, 0.35);
            Kit.shredArmor(t, pct, 100);
            Kit.shredMR(t, pct, 100);
        } else Kit.magic(c, t, Kit.at(tier(), 25, 60, 95, 130) + 0.30 * getStats().getBonusAD());
        Fx.cut(t, cannon ? Material.LIGHT_BLUE_STAINED_GLASS : Material.YELLOW_STAINED_GLASS, 2);
    }

    /** Marteau Mercury levé, puis abattu après {@code raise} ticks ; il suit Jayce. */
    private static void hammer(Player c, int raise, double size) {
        Material gold = Material.GOLD_BLOCK, iron = Material.IRON_BLOCK;
        Fx.Model m = Fx.model(c.getLocation().add(0, 1.1, 0), c.getLocation().getYaw(), size, raise + 9, List.of(
                new Fx.Part(Material.POLISHED_BLACKSTONE, 0, 0, 0.9, 0.12, 0.12, 1.8), new Fx.Part(iron, 0, 0, 1.9, 0.6, 1.2, 0.6),
                new Fx.Part(gold, 0, 0.65, 1.9, 0.75, 0.2, 0.75), new Fx.Part(gold, 0, -0.65, 1.9, 0.75, 0.2, 0.75),
                new Fx.Part(Material.SEA_LANTERN, 0, 0, 1.9, 0.68, 0.35, 0.68), new Fx.Part(gold, 0, 0, 0.05, 0.2, 0.2, 0.2)));
        m.pose(c.getLocation().getYaw(), -80, size, 1);
        Kit.repeat(1, 1, raise + 7, i -> {
            if (!m.alive()) return;
            if (!Kit.alive(c)) { m.remove(); return; }
            m.move(c.getLocation().add(0, 1.1, 0));
            if (i == Math.max(1, raise - 3)) m.pose(c.getLocation().getYaw(), 35, size, 3);
        });
    }

    // ══ Forme marteau ══

    class HammerAA extends BasicAttackAbility {
        HammerAA() { super("jayce", Material.MACE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            transformStrike(c, t);
            int rank = Kit.rank(c, 2);
            if (rank > 0) Kit.resource(c, Kit.at(rank, 15, 17, 19, 21, 23));
        }
    }

    class HammerQ extends BaseAbility {
        HammerQ() {
            super("q_jayce", "Direction le ciel !", Material.MACE, AbilitySlot.Q,
                    new double[]{16, 14, 12, 10, 8}, 6, 0, DamageType.PHYSICAL);
            resourceCost = 40;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 110, 160, 210, 260) + 1.35 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 6.65);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.35, 0.40, 0.45, 0.50, 0.55);
            Fx.trail(c, Material.YELLOW_STAINED_GLASS, 10);
            hammer(c, 10, 1.1);
            Kit.sound(c, Sound.ITEM_MACE_SMASH_AIR, 1f, 0.8f);
            leap(c, e, () -> {
                Location at = e.getLocation();
                Fx.explode(at, 3, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
                Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND, 1f, 0.9f);
                for (var x : Kit.enemies(c, at, 3)) {
                    Kit.phys(c, x, dmg + (Kit.isMonster(x) ? 10 : 0));
                    Kit.slow(x, slow, 40);
                }
            });
        }
        /** Bond de 0,5 s exactement, quelle que soit la distance ; il suit la cible. */
        private void leap(Player c, LivingEntity e, Runnable onLand) {
            LolPlugin.getInstance().getRuneManager().onDash(c);
            BukkitTask[] jump = new BukkitTask[1];
            jump[0] = Kit.repeat(1, 1, 10, i -> {
                if (!Kit.alive(c) || !Kit.alive(e) || !c.getWorld().equals(e.getWorld())) { jump[0].cancel(); return; }
                double left = Kit.flatDistance(c.getLocation(), e.getLocation()) - 1.4;
                if (left > 0.05) {
                    Location next = c.getLocation().add(Kit.toward(c.getLocation(), e.getLocation()).multiply(Math.min(2, left / (10 - i))));
                    if (!Kit.free(next)) next.add(0, 1, 0);
                    if (Kit.free(next)) c.teleport(next);
                }
                if (i == 9 && Kit.flatDistance(c.getLocation(), e.getLocation()) <= 3) onLand.run();
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur la cible : %.0f dégâts physiques en zone et ralentissement de %.0f%% (2 s).", dmg(s), Kit.at(getLevel(), 35, 40, 45, 50, 55));
        }
    }

    class HammerW extends BaseAbility {
        HammerW() {
            super("w_jayce", "Champ électrique", Material.LIGHTNING_ROD, AbilitySlot.W,
                    new double[]{10, 10, 10, 10, 10}, 0, 3.5, DamageType.MAGICAL);
            resourceCost = 40;
        }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 35, 50, 65, 80, 95) + 0.25 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double tick = tick(s);
            Fx.ringOn(c, 3.5, Material.LIGHT_BLUE_STAINED_GLASS, 80);
            Fx.orbit(c, Material.LIGHTNING_ROD, 4, 1.3, 80);
            Kit.aura(c, 3.5, 80, 20, null, in -> {
                Fx.wave(c.getLocation(), 3.5, Material.LIGHT_BLUE_STAINED_GLASS, 8);
                for (var e : in) { Fx.link(c, e, Material.SEA_LANTERN, 0.12, 6); Kit.magic(c, e, tick); }
            });
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : les attaques au marteau rendent %.0f points de mana. Actif : champ de 4 s, %.0f dégâts magiques par seconde autour de lui.", Kit.at(getLevel(), 15, 17, 19, 21, 23), tick(s));
        }
    }

    class HammerE extends BaseAbility {
        HammerE() {
            super("e_jayce", "Coup foudroyant", Material.ANVIL, AbilitySlot.E,
                    new double[]{20, 18, 16, 14, 12}, 2.4, 0, DamageType.MAGICAL);
            resourceCost = 55;
        }
        private double pct() { return Kit.at(getLevel(), 0.08, 0.108, 0.136, 0.164, 0.192); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 3.05);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            deferCooldown();
            double dmg = pct() * Kit.maxHp(e) + s.getBonusAD();
            double hit = Kit.isMonster(e) ? Math.min(dmg, Kit.at(getLevel(), 200, 300, 400, 500, 600)) : dmg;
            Kit.root(e, 5);
            hammer(c, 5, 0.9);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                if (!Kit.isEnemy(c, e)) { Kit.resource(c, 55); return; } // cible perdue : rien n'est dépensé
                triggerCooldown(c, s);
                Kit.magic(c, e, hit);
                if (Kit.alive(e)) Kit.knockback(e, c.getLocation(), 6, 20);
                Fx.slash(c, 2.4, 110, Material.YELLOW_STAINED_GLASS);
                Fx.scatter(e.getLocation(), 1.5, Material.GOLD_BLOCK, 8);
                Fx.trail(e, Material.YELLOW_STAINED_GLASS, 7);
                Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.8f, 1.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Frappe la cible et la repousse de 6 blocs : %.1f%% de ses PV max + %.0f dégâts magiques.", 100 * pct(), s.getBonusAD());
        }
    }

    // ══ Forme canon ══

    class CannonAA extends BasicAttackAbility {
        CannonAA() { super("jayce", Material.CROSSBOW, 6.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { transformStrike(c, t); }
    }

    class CannonQ extends BaseAbility {
        CannonQ() {
            super("q2_jayce", "Orbe électrique", Material.FIRE_CHARGE, AbilitySlot.Q,
                    new double[]{8, 8, 8, 8, 8}, 10.5, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{55, 60, 65, 70, 75};
            previewLine(10.5, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 121, 162, 203, 244) + 1.30 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 0.8f);
            Kit.later(4, () -> { if (Kit.alive(c)) fly(c, dmg); });
        }
        /** Vol pas à pas : le portail peut être franchi à tout moment, même posé après le tir. */
        private void fly(Player c, double dmg) {
            Location pos = c.getEyeLocation();
            Vector dir = pos.getDirection();
            Fx.Model orb = Fx.model(pos, 0, 0.8, 45, List.of(
                    new Fx.Part(Material.SEA_LANTERN, 0, 0, 0, 0.5, 0.5, 0.5), new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, 0, 0.85, 0.85, 0.85, 0.78),
                    new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, 0, 1.4, 0.1, 0.1), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, 0, 0.1, 0.1, 1.4)));
            boolean[] boosted = {false};
            double[] travelled = {0};
            BukkitTask[] flight = new BukkitTask[1];
            flight[0] = Kit.repeat(0, 1, 40, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld())) { orb.remove(); flight[0].cancel(); return; }
                double left = (boosted[0] ? 23.5 : 14.5) / 20;
                boolean stop = false, explode = false;
                while (left > 1e-6 && !stop) {
                    double st = Math.min(0.45, left);
                    left -= st;
                    Location next = pos.clone().add(dir.clone().multiply(st));
                    if (Yasuo.blocksProjectile(c, pos, next)) { stop = true; break; }
                    if (next.getBlock().getType().isSolid()) { stop = explode = true; break; }
                    if (!boosted[0] && crosses(pos, next)) { boosted[0] = true; Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 2f); }
                    pos.add(dir.clone().multiply(st));
                    travelled[0] += st;
                    if (travelled[0] >= (boosted[0] ? 16 : 10.5) || !Kit.enemies(c, pos.clone().subtract(0, 1, 0), 1.2).isEmpty()) stop = explode = true;
                }
                orb.move(pos);
                if (i % 2 == 0) orb.pose(i * 40, 20, boosted[0] ? 1.5 : 0.9, 2);
                if (!stop && i < 39) return;
                orb.remove(); flight[0].cancel();
                if (!explode) return;
                double radius = boosted[0] ? 2.5 : 1.7, total = boosted[0] ? 1.4 * dmg : dmg;
                Location ground = pos.clone().subtract(0, 1, 0);
                Fx.explode(ground, radius, Material.LIGHT_BLUE_STAINED_GLASS, Material.SEA_LANTERN);
                pos.getWorld().playSound(pos, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.5f);
                for (var e : Kit.enemies(c, ground, radius)) Kit.phys(c, e, total + (Kit.isMonster(e) ? 10 : 0));
            });
        }
        private boolean crosses(Location a, Location b) {
            Gate g = gate;
            if (g == null || System.currentTimeMillis() >= g.until() || !g.center().getWorld().equals(a.getWorld())) return false;
            Vector normal = g.along().clone().rotateAroundY(Math.PI / 2);
            Vector va = a.toVector().subtract(g.center().toVector()).setY(0), vb = b.toVector().subtract(g.center().toVector()).setY(0);
            return (va.dot(normal) * vb.dot(normal) <= 0 || Math.abs(vb.dot(normal)) < 0.3) && Math.abs(vb.dot(g.along())) <= 3.9;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Orbe explosif : %.0f dégâts physiques en zone. À travers le Portail d'accélération : plus rapide, plus loin, zone plus grande et %.0f dégâts.", dmg(s), 1.4 * dmg(s));
        }
    }

    class CannonW extends BaseAbility {
        CannonW() {
            super("w2_jayce", "Hypercharge", Material.REDSTONE, AbilitySlot.W,
                    new double[]{13, 11.4, 9.8, 8.2, 6.6}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 40;
        }
        private double pct() { return Kit.at(getLevel(), 0.70, 0.78, 0.86, 0.94, 1.02); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endHyper();
            hyperShots = 3;
            hyperDamage = pct();
            hyperUntil = System.currentTimeMillis() + 4000;
            s.addBonusAttackSpeed(3.60);
            for (int i = 0; i < 3; i++) hyperMarks.addAll(Fx.itemOn(c, Material.GLOWSTONE_DUST, 2.6 + 0.4 * i, 0.5, 80));
            Fx.rise(c, Material.YELLOW_STAINED_GLASS, 8);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.msg(c, "Hypercharge : 3 tirs", NamedTextColor.YELLOW);
            Kit.sound(c, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Les 3 prochaines attaques (4 s) sont tirées à vitesse maximale et infligent %.0f%% des dégâts d'attaque.", 100 * pct());
        }
    }

    class CannonE extends BaseAbility {
        CannonE() {
            super("e2_jayce", "Portail d'accélération", Material.LIGHT_BLUE_STAINED_GLASS_PANE, AbilitySlot.E,
                    new double[]{16, 16, 16, 16, 16}, 6.5, 0, DamageType.PHYSICAL);
            resourceCost = 50;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 6.5);
            Vector along = Kit.facing(c).rotateAroundY(Math.PI / 2);
            double pct = Kit.at(getLevel(), 0.35, 0.40, 0.45, 0.50, 0.55);
            gate = new Gate(at, along, System.currentTimeMillis() + 4000);
            Material gold = Material.GOLD_BLOCK, glass = Material.LIGHT_BLUE_STAINED_GLASS;
            float yaw = c.getLocation().getYaw();
            Fx.Model frame = Fx.model(at, yaw, 0.05, 80, List.of(
                    new Fx.Part(gold, 3.75, 1.2, 0, 0.35, 2.4, 0.35), new Fx.Part(gold, -3.75, 1.2, 0, 0.35, 2.4, 0.35),
                    new Fx.Part(Material.SEA_LANTERN, 3.75, 2.6, 0, 0.5, 0.4, 0.5), new Fx.Part(Material.SEA_LANTERN, -3.75, 2.6, 0, 0.5, 0.4, 0.5),
                    new Fx.Part(gold, 0, 0.06, 0, 7.5, 0.12, 0.3), new Fx.Part(glass, 0, 1.2, 0, 7.2, 2.2, 0.06)));
            frame.pose(yaw, 0, 1, 4);
            Map<UUID, Integer> boosted = new HashMap<>(); // les accélérations s'additionnent : une seule à la fois
            Kit.repeat(0, 4, 20, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                List<Player> near = Kit.allies(c, at, 5, true);
                for (Player p : near) {
                    Vector to = p.getLocation().toVector().subtract(at.toVector()).setY(0);
                    double side = to.dot(along);
                    if (Math.abs(side) > 4 || to.subtract(along.clone().multiply(side)).length() > 1) continue;
                    Integer last = boosted.get(p.getUniqueId());
                    if (last != null && i - last < 15) continue;
                    boosted.put(p.getUniqueId(), i);
                    Kit.speedDecaying(p, pct, 60);
                    Fx.trail(p, Material.LIGHT_BLUE_STAINED_GLASS, 12);
                }
            });
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Portail de 4 s : les alliés qui le traversent gagnent %.0f%% de vitesse, décroissante sur 3 s, et l'Orbe électrique y est amplifié.", Kit.at(getLevel(), 35, 40, 45, 50, 55));
        }
    }

    // ══ Transformation ══

    class R extends BaseAbility {
        R() {
            super("r_jayce", "Canon Mercury/Marteau Mercury", Material.HEAVY_CORE, AbilitySlot.R,
                    new double[]{6, 6, 6}, 0, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            transform(c);
            Fx.icon(c, cannon ? Material.CROSSBOW : Material.MACE, 20);
            Fx.rise(c, cannon ? Material.LIGHT_BLUE_STAINED_GLASS : Material.YELLOW_STAINED_GLASS, 10);
            Kit.buff(15, () -> s.addBonusMoveSpeed(30), () -> s.addBonusMoveSpeed(-30));
            Kit.msg(c, cannon ? "Forme canon" : "Forme marteau", NamedTextColor.YELLOW);
            Kit.sound(c, cannon ? Sound.ITEM_CROSSBOW_LOADING_END : Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Alterne marteau et canon (et leurs sorts). Marteau : résistances augmentées, prochaine attaque +%.0f dégâts magiques. Canon : attaque à distance, la prochaine réduit armure et résistance magique de %.0f%% (5 s). Connue dès le niveau 1.",
                    Kit.at(tier(), 25, 60, 95, 130) + 0.30 * s.getBonusAD(), Kit.at(tier(), 20, 25, 30, 35));
        }
    }
}
