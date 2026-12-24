package fr.lolmc.champion.impl.adc;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.impl.mid.Yasuo;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Draven, valeurs du wiki LoL. */
public final class Draven extends BaseChampion {

    private int adoration = 0;          // passif League of Draven
    private int axes = 0;               // haches prêtes (2 max)
    private long axesUntil;
    private Location lastPos;           // pour savoir où il court
    private Vector run = new Vector();

    private double wSpeed = 0;          // vitesse d'attaque donnée par W
    private BukkitTask wEnd;

    private Fx.Model held;              // haches qui tournoient à ses côtés

    /** Hache vue de profil, à {@code x} blocs sur le côté. */
    private static List<Part> axe(double x) {
        return List.of(new Part(Material.DARK_OAK_PLANKS, x, 0, 0, 0.1, 0.1, 1.3), new Part(Material.IRON_BLOCK, x, 0.32, 0.4, 0.08, 0.5, 0.5),
                new Part(Material.REDSTONE_BLOCK, x, 0.6, 0.4, 0.06, 0.1, 0.7), new Part(Material.IRON_BLOCK, x, -0.25, 0.4, 0.08, 0.35, 0.35));
    }
    /** Volée mortelle : deux haches doubles croisées, à plat, de 3,2 blocs. */
    private static final List<Part> GIANT = List.of(
            new Part(Material.DARK_OAK_PLANKS, 0, 0, 0, 0.2, 0.2, 2.8), new Part(Material.NETHERITE_BLOCK, 0, 0, 1.1, 1.3, 0.16, 0.8),
            new Part(Material.REDSTONE_BLOCK, 0, 0, 1.5, 1.6, 0.12, 0.2), new Part(Material.NETHERITE_BLOCK, 0, 0, -1.1, 1.3, 0.16, 0.8),
            new Part(Material.REDSTONE_BLOCK, 0, 0, -1.5, 1.6, 0.12, 0.2),
            new Part(Material.DARK_OAK_PLANKS, 0, 0.35, 0, 2.8, 0.2, 0.2), new Part(Material.NETHERITE_BLOCK, 1.1, 0.35, 0, 0.8, 0.16, 1.3),
            new Part(Material.REDSTONE_BLOCK, 1.5, 0.35, 0, 0.2, 0.12, 1.6), new Part(Material.NETHERITE_BLOCK, -1.1, 0.35, 0, 0.8, 0.16, 1.3),
            new Part(Material.REDSTONE_BLOCK, -1.5, 0.35, 0, 0.2, 0.12, 1.6));
    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Une hache par charge tournoie à côté de Draven, jusqu'à ce qu'elle parte ou expire. */
    private void showAxes(Player c) {
        if (held != null) { held.remove(); held = null; }
        if (axes <= 0) return;
        List<Part> parts = new ArrayList<>(axe(0.85));
        if (axes > 1) parts.addAll(axe(-0.85));
        Fx.Model m = held = Fx.model(c.getLocation().add(0, 1, 0), c.getLocation().getYaw(), 1, 118, parts);
        Kit.repeat(0, 1, 118, i -> {
            if (!m.alive()) return;
            if (m != held || !Kit.alive(c) || Stealth.is(c)) { m.remove(); return; }
            m.move(c.getLocation().add(0, 1, 0));
            if (i % 2 == 0) m.pose(c.getLocation().getYaw(), i * 40, 1, 2);
        });
    }

    public Draven() {
        super("draven", "Draven", ChampionRole.ADC,
                new ChampionStats(675, 64, 0, 29, 33, 0.679, 0, 330, 5.5, 3.75));
        getStats().setGrowthStats(104, 3.4, 4.5, 1.1, 0.027, 0.7);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.75, ResourceSystem.ResourceType.MANA, 361, 39, 8.05, 0.65);
    }

    @Override public void onTick(Player self) {
        Location now = self.getLocation();
        run = lastPos != null && lastPos.getWorld().equals(now.getWorld()) ? now.toVector().subtract(lastPos.toVector()).setY(0) : new Vector();
        lastPos = now;
        if (axes > 0 && System.currentTimeMillis() > axesUntil) { axes = 0; showAxes(self); }
    }

    @Override public void onUnitKill(Player self, LivingEntity victim) { adoration++; }
    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (!kill || adoration == 0) return;
        int gold = 25 + 2 * adoration;
        adoration = 0;
        LolPlugin.getInstance().getGoldManager().addGold(self.getUniqueId(), gold);
        Kit.msg(self, "🏆 League of Draven : +" + gold + " or !", NamedTextColor.GOLD);
    }
    @Override public void onDeath(Player self, Player killer) { adoration /= 2; axes = 0; lastPos = null; endW(); showAxes(self); }

    private void readyAxe(Player c) {
        axes = Math.min(2, axes + 1);
        axesUntil = System.currentTimeMillis() + 5800;
        showAxes(c);
        Kit.msg(c, "🪓 Haches prêtes : " + axes, NamedTextColor.RED);
    }

    /** La hache ricoche et retombe là où Draven se dirige : l'y attendre la rattrape. */
    private void ricochet(Player c, LivingEntity t) {
        Location land = c.getLocation();
        double speed = run.length() * 4; // déplacement sur 5 ticks → blocs/s
        if (speed > 0.8) {
            Location ahead = land.clone().add(run.clone().normalize().multiply(Math.min(4, speed)));
            if (Kit.free(ahead)) land = ahead;
        }
        Location at = land;
        Kit.ring(at, 1.5, Material.RED_STAINED_GLASS, 28);
        Fx.disc(at, 1.5, Material.RED_STAINED_GLASS, 28);
        Location from = t.getLocation().add(0, 1, 0);
        boolean flies = from.getWorld().equals(at.getWorld());
        Fx.Model axe = Fx.model(flies ? from : at, 0, 1.2, 30, axe(0));
        Kit.repeat(1, 1, 27, i -> { // monte haut puis retombe au centre du cercle
            double k = (i + 1) / 27.0;
            if (flies) axe.move(from.clone().add(at.toVector().subtract(from.toVector()).multiply(k)).add(0, 16 * k * (1 - k) + 0.4 * k, 0));
            if (i % 2 == 0) axe.pose(0, i * 40, 1.2, 2);
        });
        Kit.later(28, () -> {
            axe.remove();
            if (!Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(at.getWorld())
                    || Kit.flatDistance(at, c.getLocation()) > 1.5 || Math.abs(at.getY() - c.getLocation().getY()) > 3) return;
            adoration++;
            readyAxe(c);
            Fx.rise(c, Material.GOLD_BLOCK, 6);
            getAbility(2).resetCooldown(c);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 1.4f);
        });
    }

    private void endW() {
        if (wEnd == null) return;
        wEnd.cancel(); wEnd = null;
        getStats().addBonusAttackSpeed(-wSpeed);
        wSpeed = 0;
    }

    class AA extends BasicAttackAbility {
        AA() { super("draven", Material.IRON_AXE, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (axes <= 0 || System.currentTimeMillis() > axesUntil) return;
            axes--;
            Kit.phys(c, t, ((Q) getAbility(1)).bonus(s));
            showAxes(c);
            Fx.cut(t, Material.REDSTONE_BLOCK, 2);
            ricochet(c, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_draven", "Hache tournoyante", Material.DIAMOND_AXE, AbilitySlot.Q,
                    new double[]{12, 11, 10, 9, 8}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 45;
        }
        double bonus(ChampionStats s) {
            return Kit.at(getLevel(), 40, 45, 50, 55, 60) + Kit.at(getLevel(), 0.75, 0.85, 0.95, 1.05, 1.15) * s.getBonusAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            readyAxe(c);
            Kit.sound(c, Sound.ITEM_AXE_SCRAPE, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque : +%.0f dégâts physiques. La hache retombe dans le cercle rouge ; la rattraper en prépare une autre. 2 haches au plus. Adoration : %d.",
                    bonus(s), adoration);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_draven", "Pulsion sanguinaire", Material.REDSTONE, AbilitySlot.W,
                    new double[]{12, 12, 12, 12, 12}, 0, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{40, 35, 30, 25, 20};
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endW(); // relancé avant la fin : durée renouvelée
            wSpeed = Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40);
            s.addBonusAttackSpeed(wSpeed);
            wEnd = Kit.later(60, Draven.this::endW);
            Fx.trail(c, Material.RED_STAINED_GLASS, 30);
            Fx.rise(c, Material.REDSTONE_BLOCK, 10);
            Kit.speedDecaying(c, Kit.at(getLevel(), 0.50, 0.55, 0.60, 0.65, 0.70), 30);
            Kit.sound(c, Sound.ENTITY_RAVAGER_CELEBRATE, 0.8f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("+%.0f%% de vitesse d'attaque (3 s) et +%.0f%% de vitesse dégressive (1,5 s). Rattraper une hache rend ce sort disponible.",
                    Kit.at(getLevel(), 20, 25, 30, 35, 40), Kit.at(getLevel(), 50, 55, 60, 65, 70));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_draven", "Division", Material.GOLDEN_AXE, AbilitySlot.E,
                    new double[]{16, 15, 14, 13, 12}, 11, 0, DamageType.PHYSICAL);
            resourceCost = 70;
            previewLine(11, 2.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 110, 145, 180, 215) + 0.50 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40);
            Vector dir = Kit.facing(c);
            Location from = c.getLocation();
            // Trois haches de front, à la largeur et à la vitesse du projectile
            Location pos = c.getEyeLocation();
            Vector step = pos.getDirection().multiply(0.7);
            double yaw = yaw(dir);
            List<Part> parts = new ArrayList<>(axe(0));
            parts.addAll(axe(1.1)); parts.addAll(axe(-1.1));
            parts.add(new Part(Material.RED_STAINED_GLASS, 0, -0.3, -0.5, 2.6, 0.06, 0.9));
            Fx.Model row = Fx.model(pos, yaw, 1, 20, parts);
            Kit.repeat(1, 1, 17, i -> {
                if (!row.alive()) return;
                pos.add(step);
                row.move(pos);
                if (i % 2 == 0) row.pose(yaw, i * 40, 1, 2);
            });
            Kit.shot(c, 11, 1.3, 14, true, null, e -> {
                Kit.phys(c, e, dmg);
                Fx.cut(e, Material.IRON_BLOCK, 2);
                if (!Kit.alive(e)) return;
                Vector side = dir.clone().rotateAroundY(Math.PI / 2);
                if (side.dot(e.getLocation().toVector().subtract(from.toVector())) < 0) side.multiply(-1);
                Kit.push(e, side, 1.5, 6, null);
                Kit.slow(e, slow, 40);
            }, (hits, at) -> row.remove());
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Haches en ligne : %.0f dégâts physiques, ennemis écartés et ralentis de %.0f%% (2 s).",
                    dmg(s), Kit.at(getLevel(), 20, 25, 30, 35, 40));
        }
    }

    class R extends BaseAbility {
        // Vol en cours : 0 aucun, 1 aller, 2 demi-tour, 3 retour
        private int flight = 0;
        private long castAt;
        private int turnTicks;
        R() {
            super("r_draven", "Volée mortelle", Material.NETHERITE_AXE, AbilitySlot.R,
                    new double[]{100, 90, 80}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(30, 3.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 300, 400) + Kit.at(getLevel(), 1.10, 1.30, 1.50) * s.getBonusAD(); }
        private void turnBack(int ticks) { flight = 2; turnTicks = ticks; clearCostOverride(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (flight != 0) {
                if (flight != 1 || System.currentTimeMillis() - castAt < 1000) { cancelCast(); return; }
                turnBack(4); // la recharge part ici
                return;
            }
            deferCooldown(); overrideCost(0);
            flight = 1;
            castAt = System.currentTimeMillis();
            Vector dir = Kit.facing(c);
            double dmg = dmg(s);
            Kit.slow(c, 0.95, 10);
            Fx.Model lift = Fx.model(c.getLocation().add(0, 2.8, 0), 0, 0.3, 11, GIANT); // haches levées, qui grossissent
            Kit.repeat(1, 1, 10, i -> {
                if (!Kit.alive(c)) { lift.remove(); return; }
                lift.move(c.getLocation().add(0, 2.8, 0));
                lift.pose(i * 40, 0, 0.3 + 0.07 * i, 1);
            });
            Kit.later(10, () -> {
                if (!Kit.alive(c)) { flight = 0; clearCostOverride(); triggerCooldown(c, s); return; }
                fly(c, s, dir, dmg);
            });
        }
        /** Traverse les murs jusqu'à un champion, 120 blocs ou la relance, puis revient vers Draven. */
        private void fly(Player c, ChampionStats s, Vector dir, double dmg) {
            Location pos = c.getLocation().add(0, 1, 0);
            Fx.Model axe = Fx.model(pos, 0, 1, 402, GIANT);
            Set<UUID> hit = new HashSet<>();
            BukkitTask[] task = new BukkitTask[1];
            Kit.sound(c, Sound.ITEM_TRIDENT_THUNDER, 1f, 1.4f);
            task[0] = Kit.repeat(0, 1, 400, i -> {
                boolean lost = !c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld());
                Vector home = lost ? dir : c.getLocation().add(0, 1, 0).toVector().subtract(pos.toVector());
                Location from = pos.clone();
                if (flight == 2 && --turnTicks <= 0) { flight = 3; hit.clear(); }
                if (flight == 3) { if (home.length() > 1) pos.add(home.clone().normalize()); }
                else pos.add(dir.clone().multiply(flight == 2 ? 0.3 : 1));
                if (lost || i == 399 || flight == 3 && home.length() <= 1.2 || Yasuo.blocksProjectile(c, from, pos)) {
                    boolean early = flight == 1; // arrêtée à l'aller : la recharge n'est pas encore partie
                    flight = 0;
                    axe.remove(); task[0].cancel(); clearCostOverride();
                    if (early && c.isOnline()) triggerCooldown(c, s);
                    return;
                }
                axe.move(pos);
                axe.pose(i * 50, 0, 1, 1);
                if (flight == 2) return;
                for (var e : Kit.enemies(c, pos, 2.1)) {
                    if (!hit.add(e.getUniqueId())) continue;
                    Kit.phys(c, e, dmg * Math.max(0.5, 1 - 0.08 * (hit.size() - 1)));
                    Fx.cut(e, Material.REDSTONE_BLOCK, 3);
                    if (!Kit.isChampion(e)) continue;
                    if (Kit.alive(e) && Kit.hp(e) <= adoration) Kit.pure(c, e, (Kit.hp(e) + Kit.stats((Player) e).getShield() + 1) * 3); // exécution
                    if (flight == 1) { turnBack(8); triggerCooldown(c, s); return; }
                }
                if (flight == 1 && i >= 120) { turnBack(4); triggerCooldown(c, s); }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Deux haches géantes traversent la carte : %.0f dégâts physiques à l'aller et au retour (réduits par ennemi touché, 50%% au moins). "
                    + "Demi-tour sur un champion ou à la relance. Exécute un champion dont les PV sont sous l'Adoration (%d).", dmg(s), adoration);
        }
    }
}
