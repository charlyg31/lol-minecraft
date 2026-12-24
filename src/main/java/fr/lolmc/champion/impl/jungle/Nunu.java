package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Nunu et Willump, valeurs du wiki LoL. */
public final class Nunu extends BaseChampion {

    private long callUntil = 0;                                    // Appel de Freljord actif
    private final Map<UUID, Long> callCooldown = new HashMap<>();  // cible → prochain déclenchement

    public Nunu() {
        super("nunu", "Nunu & Willump", ChampionRole.JUNGLE,
                new ChampionStats(610, 61, 0, 29, 32, 0.625, 0, 345, 1.25, 5));
        getStats().setGrowthStats(90, 3, 4.2, 2.05, 0.0225, 0.8);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5, ResourceSystem.ResourceType.MANA, 280, 42, 7, 0.5);
    }

    /** Champion ou grand monstre (les petits des camps ont moins de 1000 PV). */
    private static boolean large(LivingEntity e) { return Kit.isChampion(e) || Kit.isMonster(e) && Kit.maxHp(e) >= 1000; }

    // ── Passif : Appel de Freljord ──

    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) {
        long now = System.currentTimeMillis();
        if (!large(t) || callCooldown.getOrDefault(t.getUniqueId(), 0L) > now) return;
        callCooldown.values().removeIf(v -> v <= now);
        callCooldown.put(t.getUniqueId(), now + 10000);
        callUntil = Math.min(now + 44000, Math.max(now, callUntil) + 4000);
        Fx.rise(c, Material.LIGHT_BLUE_STAINED_GLASS, 8);
    }
    @Override public void onTick(Player c) {
        if (System.currentTimeMillis() >= callUntil) return;
        Player ally = null;
        for (Player p : Kit.allies(c, c.getLocation(), 10, false))
            if (ally == null || Kit.stats(p).getFinalAttackSpeed() > Kit.stats(ally).getFinalAttackSpeed()) ally = p;
        for (Player p : ally == null ? new Player[]{c} : new Player[]{c, ally}) {
            Kit.attackSpeed(p, 0.20, 5);
            Kit.speed(p, 0.10, 5);
        }
    }
    @Override public void onAbilityCast(Player c, int slot) {
        if (slot != 2 && getAbility(2) instanceof W w && w.rolling) w.release(c); // un autre sort lâche la boule
        if (slot != 4 && getAbility(4) instanceof R r) r.finish(c, getStats()); // et interrompt Zéro absolu
    }

    class AA extends BasicAttackAbility {
        AA() { super("nunu", Material.SNOWBALL, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (System.currentTimeMillis() >= callUntil) return;
            for (LivingEntity e : Kit.cone(c, 3.2, 100)) if (!e.equals(t)) Kit.phys(c, e, 0.30 * s.getFinalAD());
            Fx.slash(c, 3.2, 100, Material.LIGHT_BLUE_STAINED_GLASS);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_nunu", "Voracité", Material.COOKED_BEEF, AbilitySlot.Q,
                    new double[]{13, 12, 11, 10, 9}, 1.25, 0, DamageType.MIXED);
            resourceCost = 60;
        }
        private double eat() { return Kit.at(getLevel(), 400, 600, 800, 1000, 1200); }
        private double bite(ChampionStats s) {
            return Kit.at(getLevel(), 60, 100, 140, 180, 220) + 0.65 * s.getFinalAP() + 0.05 * s.getBonusHP();
        }
        private double heal(ChampionStats s) {
            return Kit.at(getLevel(), 65, 95, 125, 155, 185) + 0.90 * s.getFinalAP() + 0.10 * s.getBonusHP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 2.6);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            Kit.sound(c, Sound.ENTITY_RAVAGER_ATTACK, 1f, 1.1f);
            maw(c, e);
            Kit.later(6, () -> {
                if (!Kit.alive(c)) return;
                if (!Kit.alive(e) || !Kit.isEnemy(c, e)) { resetCooldown(c); Kit.resource(c, 60); return; }
                boolean champ = Kit.isChampion(e);
                double heal = heal(s) * (champ ? 0.60 : 1) * (Kit.hpRatio(c) < 0.5 ? 1.5 : 1);
                if (champ) Kit.magic(c, e, bite(s)); else Kit.pure(c, e, eat());
                Kit.heal(c, c, heal);
                Fx.scatter(e.getLocation().add(0, 0.8, 0), 1.2, Material.REDSTONE_BLOCK, 8);
                Fx.rise(c, Material.LIME_STAINED_GLASS, 8);
                Kit.sound(c, Sound.ENTITY_PLAYER_BURP, 1f, 0.7f);
            });
        }
        /** Mâchoires du yéti qui se referment sur la proie au moment de la morsure (6 ticks). */
        private void maw(Player c, LivingEntity e) {
            Material fur = Material.LIGHT_BLUE_WOOL, tooth = Material.WHITE_CONCRETE;
            double yaw = c.getLocation().getYaw();
            Fx.Model[] jaw = new Fx.Model[2];
            for (int k = 0; k < 2; k++) {
                double y = k == 0 ? 0.3 : -0.3, t = k == 0 ? 0.02 : -0.02;
                jaw[k] = Fx.model(e.getLocation().add(0, 1, 0), yaw, 1, 12, List.of(
                        new Fx.Part(fur, 0, y, 0, 1.5, 0.35, 1.2), new Fx.Part(tooth, 0.55, t, 0.45, 0.16, 0.34, 0.16), new Fx.Part(tooth, -0.55, t, 0.45, 0.16, 0.34, 0.16),
                        new Fx.Part(tooth, 0.55, t, -0.45, 0.16, 0.34, 0.16), new Fx.Part(tooth, -0.55, t, -0.45, 0.16, 0.34, 0.16), new Fx.Part(tooth, 0, t, -0.5, 0.16, 0.26, 0.16)));
            }
            Kit.repeat(0, 1, 11, i -> {
                double gap = i < 3 ? 1.1 : Math.max(0, 1.1 - 0.37 * (i - 2));
                jaw[0].move(e.getLocation().add(0, 1 + gap, 0));
                jaw[1].move(e.getLocation().add(0, 1 - gap * 0.8, 0));
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Mord : %.0f dégâts bruts à un sbire ou monstre et soin de %.0f ; %.0f dégâts magiques à un champion et 60%% du soin. Soin +50%% sous la moitié des PV.", eat(), heal(s), bite(s));
        }
    }

    class W extends BaseAbility {
        private boolean rolling = false;
        private long since = 0;
        private double max = 0;
        private BukkitTask roll;
        private Set<UUID> crushed = new HashSet<>();
        private Fx.Model snow;      // la boule, du début du roulement à l'explosion
        private double spin = 0;
        W() {
            super("w_nunu", "Boule de neige géante !", Material.SNOW_BLOCK, AbilitySlot.W,
                    new double[]{14, 14, 14, 14, 14}, 17.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double max(ChampionStats s) { return Kit.at(getLevel(), 180, 225, 270, 315, 360) + 1.50 * s.getFinalAP(); }
        private double charge() { return Math.min(1, (System.currentTimeMillis() - since) / 5000.0); }

        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (rolling) {
                if (System.currentTimeMillis() - since < 500) { cancelCast(); return; }
                release(c);
                return;
            }
            rolling = true; since = System.currentTimeMillis(); max = max(s); crushed = new HashSet<>();
            deferCooldown(); overrideCost(0);
            Kit.sound(c, Sound.BLOCK_SNOW_BREAK, 1f, 0.6f);
            Material w = Material.SNOW_BLOCK, k = Material.PACKED_ICE;
            spin = 0;
            snow = Fx.model(c.getLocation().add(Kit.facing(c).multiply(1.2)).add(0, 0.6, 0), c.getLocation().getYaw(), 0.6, 260, List.of(
                    new Fx.Part(w, 0, 0, 0, 1.45, 1.45, 1.45), new Fx.Part(w, 0, 0, 0, 1.95, 1.0, 1.0), new Fx.Part(w, 0, 0, 0, 1.0, 1.95, 1.0), new Fx.Part(w, 0, 0, 0, 1.0, 1.0, 1.95),
                    new Fx.Part(k, 0.5, 0.75, 0.3, 0.4, 0.2, 0.4), new Fx.Part(k, -0.4, -0.75, 0.2, 0.45, 0.2, 0.3), new Fx.Part(Material.SPRUCE_PLANKS, 0.2, 0.1, 0.98, 0.12, 0.5, 0.12)));
            roll = Kit.channel(c, 200, 1, false, i -> {
                double f = charge();
                if (i % 5 == 0) {
                    Kit.speed(c, i < 20 ? -0.50 : 0.19 + 0.53 * f, 5);
                    Kit.disarm(c, 6);
                    Kit.msg(c, String.format("⛄ Boule de neige : %.0f%%", f * 100), NamedTextColor.AQUA);
                }
                Location ball = c.getLocation().add(Kit.facing(c).multiply(1.2 + f));
                visual(snow, ball, Kit.facing(c), f, 0.12 + 0.35 * f);
                if (i % 2 != 0 || i < 5) return;
                if (contact(c, ball, f) || Kit.wallAhead(c.getLocation(), Kit.facing(c), 1.0 + f)) explode(c, ball, f);
            }, done -> { if (Kit.alive(c) && Kit.hasChampion(c)) release(c); else { stop(c); if (snow != null) snow.remove(); } });
        }
        /** Fait rouler la boule : {@code moved} blocs parcourus depuis le tick précédent. */
        private void visual(Fx.Model m, Location ball, Vector dir, double f, double moved) {
            if (m == null) return;
            double r = 0.6 + 0.9 * f;
            spin += Math.toDegrees(moved / r);
            m.move(ball.clone().add(0, r, 0));
            m.pose(Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())), spin % 360, r, 1);
        }
        /** Écrase les petites unités ; vrai si un champion ou un grand monstre est touché. */
        private boolean contact(Player c, Location ball, double f) {
            boolean big = false;
            for (LivingEntity e : Kit.enemies(c, ball, 0.8 + 0.9 * f)) {
                if (large(e)) big = true;
                else if (crushed.add(e.getUniqueId())) Kit.magic(c, e, max * (0.2 + 0.8 * f) / 3);
            }
            return big;
        }
        private void stop(Player c) {
            if (!rolling) return;
            rolling = false;
            if (roll != null) roll.cancel();
            clearCostOverride();
            triggerCooldown(c, getStats());
        }
        /** La boule part seule devant : 7,5 à 17,5 blocs selon la charge. */
        void release(Player c) {
            if (!rolling) return;
            double f = charge(), speed = 9 + 3 * f, range = 7.5 + 10 * f;
            stop(c);
            Vector dir = Kit.facing(c);
            Location at = c.getLocation().add(dir.clone().multiply(1.2));
            int n = (int) Math.ceil(range / speed * 20);
            Fx.Model m = snow;
            BukkitTask[] task = new BukkitTask[1];
            task[0] = Kit.repeat(0, 1, n, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) { task[0].cancel(); if (m != null) m.remove(); return; }
                boolean wall = Kit.wallAhead(at, dir, 1);
                if (!wall) {
                    at.add(dir.clone().multiply(speed / 20));
                    if (!Kit.free(at)) at.add(0, 1, 0);
                    else if (Kit.free(at.clone().subtract(0, 1, 0))) at.subtract(0, 1, 0);
                }
                visual(m, at, dir, f, speed / 20);
                if (contact(c, at, f) || wall || i == n - 1) { task[0].cancel(); explode(c, at, f); }
            });
        }
        private void explode(Player c, Location at, double f) {
            stop(c);
            double dmg = max * (0.2 + 0.8 * f), r = 1.3 + 2.6 * f;
            if (snow != null) snow.remove();
            Fx.explode(at, r, Material.WHITE_STAINED_GLASS, Material.SNOW_BLOCK);
            Fx.scatter(at, r, Material.PACKED_ICE, 8);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.4f);
            int up = (int) Math.round(10 + 5 * f), stun = (int) Math.round(15 * f);
            for (LivingEntity e : Kit.enemies(c, at, r)) {
                if (!large(e) && crushed.contains(e.getUniqueId())) continue;
                Kit.magic(c, e, large(e) ? dmg : dmg / 3);
                Kit.knockup(e, up);
                if (stun > 0) Kit.stun(e, up + stun);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Roule une boule de neige qui grossit et accélère (10 s max). Au contact d'un champion, d'un grand monstre ou d'un mur : %.0f à %.0f dégâts magiques, projette et étourdit. Relance : la lâcher devant soi.", max(s) * 0.2, max(s));
        }
    }

    class E extends BaseAbility {
        private int left = 0;
        private long nextAt = 0;
        private Map<UUID, LivingEntity> snowbound = new HashMap<>();
        private List<Display> flakes = new ArrayList<>(); // flocon au-dessus des cibles enneigées
        E() {
            super("e_nunu", "Rafale de boules de neige", Material.SNOWBALL, AbilitySlot.E,
                    new double[]{14, 13, 12, 11, 10}, 7, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(7, 0.8);
        }
        private double ball(ChampionStats s) { return Kit.at(getLevel(), 15, 22.5, 30, 37.5, 45) + 0.12 * s.getFinalAP(); }
        private double end(ChampionStats s) { return Kit.at(getLevel(), 20, 30, 40, 50, 60) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            long now = System.currentTimeMillis();
            if (left == 0) {
                left = 2;
                Map<UUID, LivingEntity> marks = snowbound = new HashMap<>();
                double dmg = end(s);
                flakes = new ArrayList<>();
                deferCooldown(); overrideCost(0);
                Kit.later(60, () -> finish(c, s, marks, dmg));
            } else {
                if (now < nextAt) { cancelCast(); return; }
                if (--left > 0) deferCooldown(); else clearCostOverride(); // dernière salve : la recharge part
            }
            nextAt = now + 1000;
            double dmg = ball(s), slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            Map<UUID, Integer> hits = new HashMap<>();
            Map<UUID, LivingEntity> marks = snowbound;
            Kit.repeat(0, 4, 3, i -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_SNOWBALL_THROW, 1f, 1f);
                Kit.shot(c, 7, 0.4, 20, false, Material.SNOWBALL, e -> {
                    Kit.magic(c, e, dmg);
                    if (hits.merge(e.getUniqueId(), 1, Integer::sum) == 3) Kit.slow(e, slow, 20);
                    Fx.scatter(e.getLocation().add(0, 1, 0), 0.8, Material.SNOW_BLOCK, 5);
                    if (large(e) && marks.put(e.getUniqueId(), e) == null && Kit.alive(e)) flakes.addAll(Fx.itemOn(e, Material.BLUE_ICE, 2.6, 0.45, 60));
                }, null);
            });
        }
        private void finish(Player c, ChampionStats s, Map<UUID, LivingEntity> marks, double dmg) {
            Fx.clear(flakes);
            if (left > 0) { left = 0; clearCostOverride(); triggerCooldown(c, s); }
            if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
            int root = (int) Math.round(Kit.byLevel(c, 10, 30));
            for (LivingEntity e : marks.values()) {
                if (!Kit.alive(e) || !Kit.isEnemy(c, e) || !e.getWorld().equals(c.getWorld())
                        || Kit.flatDistance(c.getLocation(), e.getLocation()) > 7.5) continue;
                Kit.magic(c, e, dmg);
                Kit.root(e, root);
                Fx.spikes(e.getLocation(), 0.9, 8, Material.BLUE_ICE, root);
                Fx.wave(e.getLocation(), 1.3, Material.LIGHT_BLUE_STAINED_GLASS, 8);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("3 boules de neige de %.0f dégâts magiques, relançable 2 fois en 3 s. À la fin, les champions et grands monstres touchés et proches sont immobilisés et subissent %.0f dégâts.", ball(s), end(s));
        }
    }

    class R extends BaseAbility {
        private BukkitTask channel;
        private long since = 0;
        private double part = 0;                          // un douzième du bouclier
        private List<Display> border = new ArrayList<>(); // limite du blizzard
        R() {
            super("r_nunu", "Zéro absolu", Material.BLUE_ICE, AbilitySlot.R,
                    new double[]{110, 100, 90}, 0, 6.5, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double max(ChampionStats s) { return Kit.at(getLevel(), 750, 1100, 1450) + 3.0 * s.getFinalAP(); }
        private double shield(ChampionStats s) {
            return Kit.at(getLevel(), 65, 75, 85) + 1.50 * s.getFinalAP() + Kit.at(getLevel(), 0.30, 0.40, 0.50) * s.getBonusHP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (channel != null) {
                if (System.currentTimeMillis() - since < 500) { cancelCast(); return; }
                finish(c, s); // relance : explosion immédiate
                return;
            }
            deferCooldown(); overrideCost(0);
            since = System.currentTimeMillis();
            // Bouclier en 12 parts : entier pendant la canalisation, puis il fond en 3 s
            part = shield(s) * (1 + s.getHealShieldPower()) / 12;
            for (int k = 0; k < 12; k++) s.addShield(part);
            Fx.shield(c, Material.LIGHT_BLUE_STAINED_GLASS, 60);
            border = Fx.ringOn(c, 6.5, Material.BLUE_ICE, 62);
            Kit.sound(c, Sound.ENTITY_PLAYER_HURT_FREEZE, 1f, 0.6f);
            channel = Kit.channel(c, 60, 5, true, i -> {
                Kit.disarm(c, 6);
                // Blizzard de plus en plus dense
                Fx.rain(c.getLocation(), 6.3, 2 + i / 2, i % 2 == 0 ? Material.SNOW_BLOCK : Material.PACKED_ICE, 5);
                if (i % 4 == 0) Fx.tornado(c.getLocation(), 2 + 0.35 * i, 2.5, Material.WHITE_STAINED_GLASS, 20);
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 6.5)) Kit.slow(e, 0.95 * Math.min(1, (i + 1) / 12.0), 8);
            }, done -> finish(c, s));
        }
        private void finish(Player c, ChampionStats s) {
            if (channel == null) return;
            channel.cancel(); channel = null;
            Fx.clear(border);
            double p = part;
            Kit.repeat(5, 5, 12, i -> s.addShield(-p));
            clearCostOverride();
            triggerCooldown(c, s);
            if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
            double f = Math.min(1, (System.currentTimeMillis() - since) / 3000.0), dmg = max(s) * f;
            Fx.explode(c.getLocation(), 6.5, Material.LIGHT_BLUE_STAINED_GLASS, Material.PACKED_ICE);
            Fx.spikes(c.getLocation(), 6, 24, Material.BLUE_ICE, 12);
            Kit.sound(c, Sound.BLOCK_GLASS_BREAK, 1f, 0.5f);
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 6.5)) {
                Kit.magic(c, e, dmg);
                Kit.slowDecaying(e, 0.95 * f, (int) Math.max(1, 60 * f));
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Canalise jusqu'à 3 s : bouclier de %.0f et ralentissement croissant (95%%) autour de lui, puis explosion jusqu'à %.0f dégâts magiques selon la durée. Relance : exploser tout de suite.", shield(s), max(s));
        }
    }
}
