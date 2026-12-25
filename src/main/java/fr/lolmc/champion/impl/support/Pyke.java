package fr.lolmc.champion.impl.support;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Pyke, valeurs du wiki LoL. */
public final class Pyke extends BaseChampion {

    // Don des noyés
    private double convertedHp = 0, convertedAd = 0; // PV bonus changés en dégâts d'attaque
    private double grey = 0;                         // PV gris récupérables hors de vue

    public Pyke() {
        super("pyke", "Pyke", ChampionRole.SUPPORT,
                new ChampionStats(670, 62, 0, 37, 32, 0.667, 0, 330, 6.5, 7));
        getStats().setGrowthStats(110, 2, 4.7, 2.05, 0.025, 0.5);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.MANA, 415, 50, 8, 1);
    }

    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    private static boolean seenBy(Player enemy, Player c) {
        return Kit.alive(enemy) && enemy.getWorld().equals(c.getWorld())
                && enemy.getLocation().distance(c.getLocation()) <= 13.5
                && !LolPlugin.getInstance().getBushManager().hidesFrom(enemy, c) && enemy.hasLineOfSight(c);
    }

    @Override public void onTick(Player c) {
        ChampionStats s = getStats();
        double hp = s.getBonusHP() + convertedHp; // PV bonus réels
        if (Math.abs(hp - convertedHp) > 1e-6) { s.addBonusHP(convertedHp - hp); convertedHp = hp; }
        double ad = Math.max(0, hp) / 14;
        if (Math.abs(ad - convertedAd) > 1e-6) { s.addBonusAD(ad - convertedAd); convertedAd = ad; }
        if (grey <= 0) return;
        for (Player p : Kit.enemyChampions(c, c.getLocation(), 13.5)) if (seenBy(p, c)) return;
        double v = Math.min(grey, s.getFinalMaxHP() * 0.025); // environ 10 % des PV max par seconde
        if (Kit.missingHp(c) <= 0) { grey = 0; return; }
        grey -= v;
        getHPSystem().heal(v);
    }
    @Override public void onDamageTaken(Player c, Player attacker, double taken, boolean ability) {
        if (attacker == null) return;
        ChampionStats s = getStats();
        int near = 0;
        for (Player p : Kit.enemyChampions(c, c.getLocation(), 15)) if (Kit.alive(p) && c.canSee(p)) near++;
        double leth = s.getFinalLethality();
        double pct = near >= 2 ? 0.40 + 0.004 * leth : 0.09 + 0.002 * leth;
        grey = Math.min(grey + taken * pct, Math.min(80 + 8 * s.getBonusAD(), 0.55 * s.getFinalMaxHP()));
    }
    @Override public void onDeath(Player c, Player killer) { grey = 0; if (getAbility(1) instanceof Q q) q.stop(c); }

    class AA extends BasicAttackAbility {
        AA() { super("pyke", Material.PRISMARINE_SHARD, 2.8, DamageType.PHYSICAL); }
    }

    class Q extends BaseAbility {
        private boolean charging = false;
        private long since = 0;
        private double paid = 0;
        private BukkitTask channel;
        private final List<Display> held = new ArrayList<>(); // harpon brandi pendant la charge
        Q() {
            super("q_pyke", "Harponnage", Material.TRIDENT, AbilitySlot.Q,
                    new double[]{10, 9.5, 9, 8.5, 8}, 11, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
            previewLine(11, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 150, 200, 250, 300) + 0.75 * s.getBonusAD(); }
        /** Harpon gardé trop longtemps ou interrompu : recharge complète, 75 % du mana rendu. */
        void stop(Player c) {
            if (!charging) return;
            charging = false;
            Fx.clear(held);
            if (channel != null) channel.cancel();
            clearCostOverride();
            triggerCooldown(c, getStats());
            Kit.resource(c, paid * 0.75);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!charging) {
                paid = getResourceCost();
                charging = true; since = System.currentTimeMillis();
                deferCooldown(); overrideCost(0);
                Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 0.6f);
                Fx.clear(held);
                held.addAll(Fx.itemOn(c, Material.TRIDENT, 2.4, 1.0, 60));
                channel = Kit.channel(c, 60, 5, false, i -> {
                    if (i == 4) Fx.rise(c, Material.PRISMARINE, 8); // portée maximale atteinte (1 s)
                    Kit.slow(c, 0.20, 6);
                    Kit.msg(c, String.format("🔱 Harpon : %.0f blocs", reach()), NamedTextColor.AQUA);
                }, done -> stop(c));
                return;
            }
            double reach = reach(), dmg = dmg(s), refund = paid;
            boolean thrust = System.currentTimeMillis() - since <= 400;
            charging = false;
            Fx.clear(held);
            channel.cancel();
            clearCostOverride();
            if (thrust) {
                LivingEntity best = null;
                for (var e : Kit.inLine(c, c.getLocation(), Kit.facing(c), 4, 0.7))
                    if (best == null || Kit.isChampion(e) && !Kit.isChampion(best) || Kit.isChampion(e) == Kit.isChampion(best)
                            && e.getLocation().distanceSquared(c.getLocation()) < best.getLocation().distanceSquared(c.getLocation())) best = e;
                Fx.thrust(c.getLocation().add(0, 1, 0), Kit.facing(c), 4, 0.9, Material.PRISMARINE);
                Kit.sound(c, Sound.ITEM_TRIDENT_HIT, 1f, 1f);
                if (best != null) hit(c, best, dmg, refund);
                return;
            }
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.8f);
            Kit.shot(c, reach, 0.7, 20, false, Material.TRIDENT, e -> {
                hit(c, e, dmg, refund);
                Fx.link(c, e, Material.STRIPPED_SPRUCE_WOOD, 0.09, 9); // corde du harpon
                if (Kit.alive(e)) Kit.pull(e, c.getLocation(), 5.5, 16);
            }, null);
        }
        private double reach() { return 4 + 7 * Math.clamp((System.currentTimeMillis() - since - 400) / 600.0, 0, 1); }
        private void hit(Player c, LivingEntity e, double dmg, double refund) {
            Kit.phys(c, e, dmg);
            Fx.cut(e, Material.PRISMARINE_BRICKS, 2);
            if (Kit.isChampion(e)) Kit.resource(c, refund);
            if (Kit.alive(e)) Kit.slow(e, 0.90, 20);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Arme le harpon (3 s au plus). Relance aussitôt : coup d'estoc. Relance plus tard : lance le harpon, qui attire le premier ennemi. %.0f dégâts physiques et ralentissement de 90%% (1 s). Mana rendu contre un champion.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_pyke", "Plongée spectrale", Material.NAUTILUS_SHELL, AbilitySlot.W,
                    new double[]{14, 13, 12, 11, 10}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 65;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            // Éclaboussure au point de plongée seulement : rien ne suit Pyke camouflé
            Fx.wave(c.getLocation(), 1.5, Material.CYAN_STAINED_GLASS, 9);
            Fx.scatter(c.getLocation(), 1.2, Material.BLUE_STAINED_GLASS, 10);
            fr.lolmc.champion.kit.SkinFx.leave(c, 2);
            Stealth.camouflage(c, 100, 6);
            Kit.speedDecaying(c, 0.45 + 0.02 * s.getFinalLethality(), 100);
            Kit.sound(c, Sound.ENTITY_PLAYER_SPLASH, 0.6f, 0.6f);
            double limit = getAbility(4) instanceof R r && Kit.rank(c, 4) > 0 ? r.threshold(s) : 0;
            Kit.repeat(1, 20, 5, i -> {
                if (!Stealth.is(c)) return;
                for (Player p : Kit.enemyChampions(c, c.getLocation(), 15)) {
                    fins(p);
                    Kit.msg(p, Kit.hp(p) <= limit ? "☠ Pyke rôde… et peut t'exécuter !" : "🌊 Pyke rôde près d'ici…", NamedTextColor.DARK_AQUA);
                }
            });
        }
        /** Deux ailerons tournent une seconde aux pieds d'un ennemi averti. */
        private static void fins(Player p) {
            if (Stealth.is(p)) return;
            Fx.Model[] fin = new Fx.Model[2];
            for (int k = 0; k < 2; k++) fin[k] = Fx.model(p.getLocation(), 0, 1, 22, List.of(new Fx.Part(Material.DARK_PRISMARINE, 0, 0.25, 0, 0.1, 0.6, 0.45, -0.5)));
            Kit.repeat(0, 1, 20, i -> {
                for (int k = 0; k < 2; k++) {
                    if (i == 19 || !Kit.alive(p) || Stealth.is(p)) { fin[k].remove(); continue; }
                    double a = Math.PI * k + i * 0.16;
                    fin[k].move(p.getLocation().add(Math.cos(a) * 1.1, 0, Math.sin(a) * 1.1));
                    if (i % 3 == 1) fin[k].pose(Math.toDegrees(a), 0, 1, 3);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Camouflé 5 s (visible à moins de 6 blocs) et +%.0f%% de vitesse de déplacement, qui diminue peu à peu. Attaquer ou lancer un sort y met fin.", 45 + 2 * s.getFinalLethality());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_pyke", "Ressac fantôme", Material.PRISMARINE_CRYSTALS, AbilitySlot.E,
                    new double[]{15, 14, 13, 12, 11}, 5.5, 0, DamageType.PHYSICAL);
            resourceCost = 40;
            previewLine(5.5, 2.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 150, 200, 250, 300) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int stun = (int) Math.round(25 + 0.2 * s.getFinalLethality());
            Location pos = c.getLocation().clone();
            Fx.Model ghost = phantom(pos, yaw(Kit.facing(c)));
            Set<UUID> hit = new HashSet<>();
            Kit.sound(c, Sound.ENTITY_DROWNED_SWIM, 1f, 0.8f);
            Fx.trail(c, Material.CYAN_STAINED_GLASS, 6);
            Kit.dashForward(c, 5.5, 20, null);
            // Juste avant son retour, le fantôme se gonfle : il va traverser
            Kit.later(12, () -> { Kit.ring(pos, 1.1, Material.CYAN_STAINED_GLASS, 8); ghost.pose(yaw(Kit.toward(pos, c.getLocation())), 25, 1.25, 6); });
            // Au bout d'une seconde, le fantôme rejoint Pyke où qu'il soit
            Kit.repeat(20, 1, 60, i -> {
                if (!ghost.alive()) return;
                if (i == 59 || !Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld())) { ghost.remove(); return; }
                Vector to = c.getLocation().toVector().subtract(pos.toVector());
                double left = to.length();
                boolean arrived = left <= 1.5;
                // Pas d'un bloc au plus pour ne sauter personne (30 blocs/s)
                for (int k = 0; k < 2; k++) {
                    for (var e : Kit.enemies(c, pos, 1.6)) {
                        if (!hit.add(e.getUniqueId())) continue;
                        if (Kit.isChampion(e)) Kit.phys(c, e, dmg);
                        if (Kit.alive(e)) Kit.stun(e, stun);
                        Fx.explode(e.getLocation(), 1.1, Material.CYAN_STAINED_GLASS, Material.PRISMARINE);
                    }
                    if (!arrived) pos.add(to.clone().normalize().multiply(0.75));
                }
                ghost.move(pos);
                if (i % 2 == 0) Fx.scatter(pos, 1.1, Material.CYAN_STAINED_GLASS, 4);
                if (arrived) ghost.remove();
            });
        }
        /** Noyé spectral, bras tendus. */
        private static Fx.Model phantom(Location at, double yaw) {
            Material g = Material.CYAN_STAINED_GLASS;
            return Fx.model(at, yaw, 1, 90, List.of(new Fx.Part(g, 0, 1.05, 0, 0.6, 0.8, 0.35), new Fx.Part(g, 0, 1.7, 0, 0.5, 0.5, 0.5), new Fx.Part(g, 0, 0.35, -0.1, 0.45, 0.7, 0.3, 0.3),
                    new Fx.Part(Material.PRISMARINE, 0.42, 1.25, 0.35, 0.18, 0.18, 0.8), new Fx.Part(Material.PRISMARINE, -0.42, 1.25, 0.35, 0.18, 0.18, 0.8),
                    new Fx.Part(Material.RED_CONCRETE, 0.13, 1.75, 0.26, 0.1, 0.08, 0.04), new Fx.Part(Material.RED_CONCRETE, -0.13, 1.75, 0.26, 0.1, 0.08, 0.04)));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée qui laisse un fantôme. Après 1 s, il revient vers Pyke : étourdit %.2f s les ennemis traversés et inflige %.0f dégâts physiques aux champions.",
                    1.25 + 0.01 * s.getFinalLethality(), dmg(s));
        }
    }

    class R extends BaseAbility {
        private boolean free = false, busy = false;
        private long readyAt = 0;
        private BukkitTask window;
        R() {
            super("r_pyke", "Exécution abyssale", Material.HEART_OF_THE_SEA, AbilitySlot.R,
                    new double[]{100, 85, 70}, 7.5, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewCircle(7.5, 2.8);
        }
        double threshold(ChampionStats s) {
            return 250 + 300 * (getLevelSystem().getLevel() - 1) / 17.0 + 0.80 * s.getBonusAD() + 1.5 * s.getFinalLethality();
        }
        /** Recharge normale, comptée depuis le premier lancer. */
        private void restore(Player c) {
            clearCostOverride();
            triggerCooldown(c, getStats());
            reduceCooldown(c, getRemainingCooldown(c) - Math.max(0, readyAt - System.currentTimeMillis()) / 1000.0);
        }
        private static boolean inCross(Location center, Location p) {
            double dx = p.getX() - center.getX(), dz = p.getZ() - center.getZ();
            double u = Math.abs(dx + dz) / Math.sqrt(2), v = Math.abs(dx - dz) / Math.sqrt(2);
            return Math.hypot(dx, dz) <= 1.6 || u <= 3.2 && v <= 0.9 || v <= 3.2 && u <= 0.9;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (busy) { cancelCast(); return; }
            Location at = Kit.ground(c, 7.5);
            if (free) { free = false; if (window != null) window.cancel(); }
            else readyAt = System.currentTimeMillis() + (long) (getCurrentCooldown(s) * 1000);
            busy = true;
            deferCooldown();
            restore(c);
            Kit.slow(c, 0.95, 10);
            cross(c, at);
            Kit.sound(c, Sound.ITEM_TRIDENT_THUNDER, 0.7f, 1.4f);
            Kit.later(10, () -> {
                busy = false;
                if (!Kit.alive(c)) return;
                double limit = threshold(s);
                boolean champ = false, executed = false;
                List<LivingEntity> hits = Kit.enemies(c, at, 4);
                for (var e : hits) {
                    if (!inCross(at, e.getLocation())) continue;
                    if (e instanceof Player p && Kit.isChampion(p)) {
                        champ = true;
                        if (Kit.hp(p) <= limit) {
                            Kit.pure(c, p, (Kit.hp(p) + Kit.stats(p).getShield()) * 4 + 100);
                            if (!Kit.alive(p) || Kit.hp(p) <= 0) { executed = true; share(c); }
                            continue;
                        }
                    }
                    Kit.phys(c, e, limit * 0.5);
                    if (e instanceof Player p && !Kit.alive(p)) executed = true;
                }
                if (champ) { Kit.blinkTo(c, at); Fx.explode(at, 1.6, Material.LIME_STAINED_GLASS, Material.PRISMARINE); }
                if (executed) Fx.pillar(at, 1.4, 7, Material.RED_STAINED_GLASS, 18);
                if (!executed) return;
                free = true;
                resetCooldown(c); overrideCost(0);
                refreshSlot(c, 4);
                Kit.msg(c, "☠ Exécution ! Relance gratuite pendant 20 s", NamedTextColor.GREEN);
                window = Kit.later(400, () -> { if (free) { free = false; restore(c); } });
            });
        }
        /** X au sol aux dimensions du sort (5,65 x 1 bloc par branche), puis lames qui percent le sol au bout de 0,5 s. */
        private static void cross(Player c, Location at) {
            for (int a = 45; a <= 135; a += 90) {
                int yaw = a;
                List<Fx.Part> mark = new ArrayList<>(List.of(new Fx.Part(Material.LIME_STAINED_GLASS, 0, 0.05 + a * 0.0002, 0, 1.0, 0.03, 5.65)));
                for (double x : new double[]{0.5, -0.5}) mark.add(new Fx.Part(Material.LIME_CONCRETE, x, 0.08, 0, 0.08, 0.08, 5.65));
                Fx.model(at, yaw, 1, 11, mark);
                Kit.later(7, () -> { // sorties de terre au tick 10, avec les dégâts
                    if (!Kit.alive(c)) return;
                    List<Fx.Part> blades = new ArrayList<>();
                    for (int k = -3; k <= 3; k++) blades.add(new Fx.Part(k % 2 == 0 ? Material.PRISMARINE_BRICKS : Material.LIME_STAINED_GLASS,
                            0, 1.1 - 0.15 * Math.abs(k), 0.85 * k, 0.25, 2.2 - 0.3 * Math.abs(k), 0.5, 0.25));
                    Fx.Model m = Fx.model(at.clone().subtract(0, 2.4, 0), yaw, 1, 18, blades);
                    Kit.repeat(1, 1, 16, i -> {
                        if (i <= 2) m.move(at.clone().subtract(0, 2.4 * (1 - (i + 1) / 3.0), 0));
                        else if (i >= 10) m.move(at.clone().subtract(0, 0.45 * (i - 9), 0));
                    });
                });
            }
        }
        /** « Ta part » : l'or de l'exécution profite aussi à l'allié le plus proche. */
        private void share(Player c) {
            Player ally = null;
            for (Player a : Kit.allies(c, c.getLocation(), 20, false))
                if (ally == null || a.getLocation().distanceSquared(c.getLocation()) < ally.getLocation().distanceSquared(c.getLocation())) ally = a;
            if (ally == null) return;
            LolPlugin.getInstance().getGoldManager().addGold(ally.getUniqueId(), 300);
            Kit.msg(ally, "💰 Ta part : +300 or grâce à Pyke", NamedTextColor.GOLD);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Frappe en croix : exécute les champions sous %.0f PV et rejoint le centre ; les autres ennemis subissent %.0f dégâts physiques. Une exécution permet de relancer gratuitement pendant 20 s et partage l'or avec un allié.",
                    threshold(s), threshold(s) * 0.5);
        }
    }
}
