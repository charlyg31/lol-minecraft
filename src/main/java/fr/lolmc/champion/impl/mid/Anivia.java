package fr.lolmc.champion.impl.mid;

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
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import fr.lolmc.LolPlugin;
import fr.lolmc.util.VisualEffectUtil;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Anivia, valeurs du wiki LoL. */
public final class Anivia extends BaseChampion {

    private long rebirthReady = 0;     // Renaissance disponible à partir de
    private boolean egg = false;
    private double eggResist = 0;
    private final Map<UUID, Long> iced = new HashMap<>(); // cible → fin du gel

    public Anivia() {
        super("anivia", "Anivia", ChampionRole.MID,
                new ChampionStats(550, 51, 0, 19, 30, 0.658, 0, 325, 6, 5.5));
        getStats().setGrowthStats(92, 3.2, 4.1, 1.3, 0.0168, 0.55);
        setLolAttackRange(600);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("anivia", Material.ICE, 7.3, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 495, 45, 8, 0.8);
    }

    private void ice(LivingEntity e) { iced.put(e.getUniqueId(), System.currentTimeMillis() + 3000); }

    // ── Passif : Renaissance ──

    @Override public boolean preventDeath(Player c, Player killer) {
        long now = System.currentTimeMillis();
        if (egg || now < rebirthReady) return false; // l'œuf peut être détruit
        rebirthReady = now + 240_000;
        egg = true;
        if (getAbility(4) instanceof R r) r.stop(c);
        eggResist = Kit.byLevel(c, -40, -20);
        getStats().addBonusArmor(eggResist); getStats().addBonusMR(eggResist);
        getHPSystem().setCurrentHP(getHPSystem().getMaxHP());
        Kit.sound(c, Sound.BLOCK_GLASS_BREAK, 1f, 0.6f);
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Kit.repeat(0, 5, 24, i -> {
            if (!egg || !Kit.alive(c) || !Kit.hasChampion(c)) { endEgg(); task[0].cancel(); return; }
            Kit.stun(c, 14); // la ténacité raccourcit l'effet : renouvelé tous les 5 ticks
            VisualEffectUtil.impact(c.getWorld(), c.getLocation().add(0, 0.8, 0), Material.BLUE_ICE, 1.2f, 6L);
            Kit.msg(c, String.format("🥚 Renaissance dans %.0f s", Math.ceil((24 - i) / 4.0)), NamedTextColor.AQUA);
        });
        Kit.later(120, () -> {
            if (!egg) return;
            endEgg();
            if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
            Kit.cleanse(c);
            Kit.burst(c.getLocation(), Material.LIGHT_BLUE_STAINED_GLASS, 2);
            Kit.sound(c, Sound.ITEM_TOTEM_USE, 0.8f, 1.4f);
        });
        return true;
    }
    private void endEgg() {
        if (!egg) return;
        egg = false;
        getStats().addBonusArmor(-eggResist); getStats().addBonusMR(-eggResist);
        eggResist = 0;
    }
    @Override public void onDeath(Player c, Player killer) {
        endEgg();
        if (getAbility(4) instanceof R r) r.stop(c);
    }

    class Q extends BaseAbility {
        private Runnable detonate; // boule en vol
        Q() {
            super("q_anivia", "Lance de glace", Material.PACKED_ICE, AbilitySlot.Q,
                    new double[]{11, 10, 9, 8, 7}, 11, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{80, 85, 90, 95, 100};
            previewLine(11, 2.2);
        }
        private double pass(ChampionStats s) { return Kit.at(getLevel(), 50, 70, 90, 110, 130) + 0.25 * s.getFinalAP(); }
        private double boom(ChampionStats s) { return Kit.at(getLevel(), 60, 95, 130, 165, 200) + 0.45 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (detonate != null) { detonate.run(); return; }
            double pass = pass(s), boom = boom(s), slow = Kit.at(Kit.rank(c, 4), 0.20, 0.30, 0.40);
            int stun = (int) Math.round(Kit.at(getLevel(), 22, 24, 26, 28, 30));
            Location pos = c.getEyeLocation();
            Vector step = pos.getDirection().multiply(9.5 / 20);
            Set<UUID> hit = new HashSet<>();
            BukkitTask[] task = new BukkitTask[1];
            deferCooldown(); overrideCost(0);
            Runnable end = () -> {
                task[0].cancel();
                detonate = null;
                clearCostOverride();
                triggerCooldown(c, s);
            };
            detonate = () -> {
                end.run();
                Kit.burst(pos.clone().subtract(0, 0.8, 0), Material.LIGHT_BLUE_STAINED_GLASS, 2.25);
                pos.getWorld().playSound(pos, Sound.BLOCK_GLASS_BREAK, 1f, 0.9f);
                for (LivingEntity e : Kit.enemies(c, pos, 2.25)) {
                    ice(e);
                    Kit.magic(c, e, boom);
                    Kit.stun(e, stun);
                }
            };
            Kit.sound(c, Sound.ENTITY_PLAYER_HURT_FREEZE, 1f, 1.2f);
            task[0] = Kit.repeat(0, 1, 24, i -> {
                Location next = pos.clone().add(step);
                if (!c.isOnline() || fr.lolmc.champion.impl.mid.Yasuo.blocksProjectile(c, pos, next)) { end.run(); return; }
                if (next.getBlock().getType().isSolid() || i >= 23) { detonate.run(); return; }
                pos.add(step);
                if (i % 2 == 0) VisualEffectUtil.impact(pos.getWorld(), pos, Material.BLUE_ICE, 0.9f, 5L);
                for (LivingEntity e : Kit.enemies(c, pos, 1.3)) {
                    if (!hit.add(e.getUniqueId())) continue;
                    ice(e);
                    Kit.magic(c, e, pass);
                    Kit.slow(e, slow, 60);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boule de glace : %.0f dégâts magiques au passage et ralentissement (3 s). Elle explose à la relance ou en bout de course : %.0f dégâts et étourdissement de %.1f s.",
                    pass(s), boom(s), Kit.at(getLevel(), 1.1, 1.2, 1.3, 1.4, 1.5));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_anivia", "Cristallisation", Material.BLUE_ICE, AbilitySlot.W,
                    new double[]{17, 17, 17, 17, 17}, 10, 0, DamageType.MAGICAL);
            resourceCost = 70;
            previewCircle(10, 3);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 10);
            Vector f = Kit.facing(c), side = new Vector(-f.getZ(), 0, f.getX());
            double w = Kit.at(getLevel(), 4, 5, 6, 7, 8);
            Location a = at.clone().add(side.clone().multiply(-w / 2)), b = at.clone().add(side.clone().multiply(w / 2));
            // Les ennemis sur la ligne sont écartés de leur côté du mur
            for (LivingEntity e : Kit.inLine(c, a, side, w, 0.5)) {
                double d = e.getLocation().toVector().subtract(at.toVector()).dot(f);
                Kit.push(e, f.clone().multiply(d >= 0 ? 1 : -1), Kit.isChampion(e) ? 1.2 : 2.5, 15, null);
            }
            Kit.sound(c, Sound.BLOCK_GLASS_PLACE, 1f, 0.6f);
            Kit.later(4, () -> Kit.wall(a, b, 3, Material.PACKED_ICE, 100));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Mur de glace infranchissable de %.0f blocs pendant 5 s ; écarte les ennemis présents.", Kit.at(getLevel(), 4, 5, 6, 7, 8));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_anivia", "Gelure", Material.SNOWBALL, AbilitySlot.E,
                    new double[]{4, 4, 4, 4, 4}, 6, 0, DamageType.MAGICAL);
            resourceCost = 50;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 55, 80, 105, 130, 155) + 0.55 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 6.65);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Kit.sound(c, Sound.ENTITY_SNOWBALL_THROW, 1f, 0.7f);
            Kit.homing(c, e, 16, Material.PACKED_ICE, () -> {
                boolean cold = iced.getOrDefault(e.getUniqueId(), 0L) > System.currentTimeMillis();
                Kit.magic(c, e, cold ? dmg * 2 : dmg);
                Kit.impact(e, cold ? Material.BLUE_ICE : Material.LIGHT_BLUE_STAINED_GLASS);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Éclat de glace : %.0f dégâts magiques, doublés (%.0f) sur une cible gelée par la Lance de glace ou une Tempête complète.", dmg(s), 2 * dmg(s));
        }
    }

    class R extends BaseAbility {
        private BukkitTask storm;
        private Location center;
        private long since = 0;
        R() {
            super("r_anivia", "Tempête glaciale", Material.POWDER_SNOW_BUCKET, AbilitySlot.R,
                    new double[]{4, 3, 2}, 7.5, 4, DamageType.MAGICAL);
            resourceCost = 60;
            previewCircle(7.5, 4);
        }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 15, 22.5, 30) + 0.0625 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (storm != null) {
                if (System.currentTimeMillis() - since < 1000) { cancelCast(); return; }
                hit(c, s); // dernier coup en l'arrêtant
                stop(c);
                return;
            }
            deferCooldown(); overrideCost(0);
            center = Kit.ground(c, 7.5);
            since = System.currentTimeMillis();
            Kit.sound(c, Sound.WEATHER_RAIN_ABOVE, 1f, 0.6f);
            storm = Kit.repeat(0, 10, 1200, i -> { // 10 min au plus : le mana s'épuise bien avant
                if (!Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(center.getWorld())
                        || Kit.flatDistance(c.getLocation(), center) > 10 || i >= 1199
                        || !LolPlugin.getInstance().getCCManager().canCastAbility(c.getUniqueId())
                        || i > 0 && !getResourceSystem().consume(Kit.at(getLevel(), 35, 45, 55) / 2)) { stop(c); return; }
                hit(c, s);
            });
        }
        private void hit(Player c, ChampionStats s) {
            double f = Math.min(1, (System.currentTimeMillis() - since + 25) / 1500.0), r = 2 + 2 * f;
            boolean full = f >= 1;
            Kit.ring(center, r, full ? Material.BLUE_ICE : Material.LIGHT_BLUE_STAINED_GLASS, 12);
            double dmg = tick(s) * (full ? 3 : 1);
            double slow = full ? Kit.at(getLevel(), 0.30, 0.45, 0.60) : Kit.at(getLevel(), 0.20, 0.30, 0.40);
            for (LivingEntity e : Kit.enemies(c, center, r)) {
                if (full) ice(e);
                Kit.magic(c, e, dmg);
                Kit.slow(e, slow, full ? 30 : 20);
            }
        }
        void stop(Player c) {
            if (storm == null) return;
            storm.cancel(); storm = null;
            clearCostOverride();
            triggerCooldown(c, getStats());
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tempête à maintenir (%.0f mana/s) : %.0f dégâts magiques toutes les 0,5 s et ralentissement. Complète après 1,5 s : dégâts triplés et cibles gelées. Relance ou éloignement : fin.",
                    Kit.at(getLevel(), 35, 45, 55), tick(s));
        }
    }
}
