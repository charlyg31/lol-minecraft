package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Ahri, valeurs du wiki LoL. */
public final class Ahri extends BaseChampion {

    private int fragments = 0;                                   // Vol essentiel
    private final Map<UUID, Long> lastDamage = new HashMap<>();  // champions blessés récemment
    private final Map<UUID, Long> charmed = new HashMap<>();
    private LivingEntity lastAttacked;
    private long lastAttackAt = 0;

    public Ahri() {
        super("ahri", "Ahri", ChampionRole.MID,
                new ChampionStats(590, 53, 0, 21, 30, 0.668, 0, 330, 6.5, 2.5));
        getStats().setGrowthStats(104, 3, 4.2, 1.3, 0.022, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(2.5, ResourceSystem.ResourceType.MANA, 418, 25, 8, 0.8);
    }

    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Fait avancer un modèle comme un projectile droit ({@code speed} blocs/s) jusqu'à ce que {@code over[0]} soit vrai. */
    private static void fly(Fx.Model m, Location from, Vector dir, double range, double speed, boolean[] over) {
        Vector step = dir.clone().normalize().multiply(speed / 20);
        int n = (int) Math.ceil(range / speed * 20) + 1;
        Kit.repeat(0, 1, n, i -> {
            if (over[0] || i == n - 1) { m.remove(); return; }
            m.move(from.clone().add(step.clone().multiply(i + 1)));
        });
    }

    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) {
        if (Kit.isChampion(t)) lastDamage.put(t.getUniqueId(), System.currentTimeMillis());
    }
    @Override public void onUnitKill(Player c, LivingEntity v) {
        if (++fragments < 9) return;
        fragments = 0;
        Fx.rise(c, Material.LIGHT_BLUE_STAINED_GLASS, 8);
        Kit.heal(c, c, Kit.byLevel(c, 35, 95) + 0.20 * getStats().getFinalAP());
        Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
    }
    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        Long at = lastDamage.remove(victim.getUniqueId());
        if (!kill && (at == null || at + 3000 < System.currentTimeMillis())) return;
        Fx.rise(c, Material.PINK_STAINED_GLASS, 12);
        Kit.heal(c, c, Kit.byLevel(c, 75, 165) + 0.30 * getStats().getFinalAP());
        if (getAbility(4) instanceof R r) r.essence(c);
    }

    class AA extends BasicAttackAbility {
        AA() { super("ahri", Material.HEART_OF_THE_SEA, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            lastAttacked = t; lastAttackAt = System.currentTimeMillis();
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_ahri", "Orbe d'illusion", Material.HEART_OF_THE_SEA, AbilitySlot.Q,
                    new double[]{7, 7, 7, 7, 7}, 9, 0, DamageType.MIXED);
            resourceCosts = new double[]{55, 65, 75, 85, 95};
            previewLine(9, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 35, 60, 85, 110, 135) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getEyeLocation();
            boolean[] over = {false};
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 1.4f);
            fly(orb(from, Material.LIGHT_BLUE_STAINED_GLASS), from, from.getDirection(), 9, 15.5, over);
            Kit.shotFrom(c, from, from.getDirection(), 9, 1, 15.5, true, null, null, e -> Kit.magic(c, e, dmg), (hits, end) -> {
                over[0] = true;
                comeBack(c, end, dmg);
            });
        }
        /** Orbe lumineux dans ses coques de verre, large comme le sort (2 blocs). */
        private static Fx.Model orb(Location at, Material shell) {
            return Fx.model(at, 0, 1, 110, List.of(new Fx.Part(Material.SEA_LANTERN, 0, 0, 0, 0.75, 0.75, 0.75),
                    new Fx.Part(shell, 0, 0, 0, 1.25, 1.25, 1.25, 0.78), new Fx.Part(shell, 0, 0, 0, 1.45, 0.9, 0.9, 0.3), new Fx.Part(shell, 0, 0, 0, 0.9, 1.45, 1.45)));
        }
        /** Retour vers Ahri, même si elle se déplace, de plus en plus vite : dégâts bruts. */
        private void comeBack(Player c, Location from, double dmg) {
            Fx.Model orb = orb(from, Material.WHITE_STAINED_GLASS); // blanc : dégâts bruts
            Set<UUID> hit = new HashSet<>();
            Location pos = from.clone();
            double[] speed = {0.6}; // de 60 à 2600 unités/s
            Kit.repeat(1, 1, 100, i -> {
                if (!orb.alive()) return;
                if (i == 99 || !c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld())) { orb.remove(); return; }
                Vector to = c.getLocation().add(0, 1, 0).toVector().subtract(pos.toVector());
                speed[0] = Math.min(26, speed[0] + 0.95);
                double st = speed[0] / 20;
                boolean arrived = to.length() <= st + 0.5;
                if (!arrived) pos.add(to.normalize().multiply(st));
                orb.move(pos);
                if (i % 3 == 0) orb.pose(12 * i, 0, 1, 3);
                for (var e : Kit.enemies(c, pos, 2.5))
                    if (e.getLocation().add(0, 1, 0).distance(pos) <= 1.5 && hit.add(e.getUniqueId())) Kit.pure(c, e, dmg);
                if (arrived) orb.remove();
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Orbe aller-retour : %.0f dégâts magiques à l'aller et %.0f dégâts bruts au retour.", dmg(s), dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_ahri", "Lucioles", Material.SOUL_LANTERN, AbilitySlot.W,
                    new double[]{9, 8, 7, 6, 5}, 7.25, 0, DamageType.MAGICAL);
            resourceCost = 30;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int[] flames = {3};
            Map<UUID, Integer> hits = new HashMap<>();
            Kit.speedDecaying(c, 0.40, 40);
            Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 0.7f, 1.6f);
            // Trois flammes tournent autour d'Ahri (2,5 s) ; elles visent dès 0,25 s, puis toute cible dès 0,4 s
            List<Fx.Model> lights = new ArrayList<>();
            if (!Stealth.is(c)) for (int k = 0; k < 3; k++) lights.add(Fx.model(orbit(c, k, 0), 0, 1, 54, List.of(
                    new Fx.Part(Material.SEA_LANTERN, 0, 0, 0, 0.28, 0.28, 0.28), new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0.15, 0, 0.42, 0.7, 0.42),
                    new Fx.Part(Material.BLUE_STAINED_GLASS, 0, 0.5, 0, 0.2, 0.5, 0.2, 0.3))));
            Kit.repeat(1, 1, 50, i -> {
                if (i == 49 || !Kit.alive(c) || Stealth.is(c)) lights.forEach(Fx.Model::remove);
                if (flames[0] <= 0 || !Kit.alive(c)) return;
                for (int k = 0; k < lights.size(); k++) lights.get(k).move(orbit(c, k, i));
                if (i < 4 || (i - 4) % 3 != 0) return;
                LivingEntity e = pick(c, dmg, i >= 7);
                if (e == null) return;
                int k = --flames[0];
                if (k < lights.size()) lights.get(k).remove();
                boolean first = hits.merge(e.getUniqueId(), 1, Integer::sum) == 1;
                Kit.homingFrom(c, orbit(c, k, i), e, 14, Material.SOUL_LANTERN, () -> {
                    if (!Kit.isEnemy(c, e)) return;
                    Kit.magic(c, e, (first ? dmg : dmg * 0.40) * (Kit.isMinion(e) && Kit.hpRatio(e) < 0.20 ? 2 : 1));
                    Fx.scatter(e.getLocation().add(0, 0.8, 0), 0.8, Material.LIGHT_BLUE_STAINED_GLASS, 5);
                });
            });
        }
        /** Place de la flamme {@code k} : 1 bloc autour d'Ahri, environ 76° par seconde. */
        private static Location orbit(Player c, int k, int tick) {
            double a = 2 * Math.PI * k / 3 + tick * 0.0663;
            return c.getLocation().add(Math.cos(a), 0.9, Math.sin(a));
        }
        /** Priorité : champion charmé, champion, sbire achevable, dernière cible attaquée, puis le plus proche. */
        private LivingEntity pick(Player c, double dmg, boolean any) {
            long now = System.currentTimeMillis();
            List<LivingEntity> l = Kit.enemies(c, c.getLocation(), 7.25);
            l.removeIf(e -> e instanceof Player p && !c.canSee(p));
            l.sort(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(c.getLocation())));
            LivingEntity best = null; int rank = any ? 5 : 4;
            for (var e : l) {
                int r = Kit.isChampion(e) ? (charmed.getOrDefault(e.getUniqueId(), 0L) > now ? 0 : 1)
                        : Kit.isMinion(e) && Kit.hp(e) <= dmg ? 2
                        : e.equals(lastAttacked) && now < lastAttackAt + 3000 ? 3 : 4;
                if (r < rank) { rank = r; best = e; }
            }
            return best;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Trois flammes cherchent les ennemis proches : %.0f dégâts magiques, puis %.0f pour les suivantes sur la même cible. +40%% de vitesse de déplacement (2 s).", dmg(s), dmg(s) * 0.40);
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ahri", "Charme", Material.PINK_TULIP, AbilitySlot.E,
                    new double[]{12, 12, 12, 12, 12}, 10, 0, DamageType.MAGICAL);
            resourceCost = 60;
            previewLine(10, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.85 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int ticks = (int) Kit.at(getLevel(), 24, 27, 30, 33, 36);
            Location from = c.getEyeLocation();
            boolean[] over = {false};
            Kit.sound(c, Sound.ENTITY_ALLAY_ITEM_THROWN, 1f, 1.3f);
            fly(heart(from, yaw(Kit.flat(from.getDirection()))), from, from.getDirection(), 10, 15.5, over);
            Kit.shotFrom(c, from, from.getDirection(), 10, 0.6, 15.5, false, null, null, e -> {
                Kit.magic(c, e, dmg);
                if (!Kit.alive(e)) return;
                charmed.put(e.getUniqueId(), System.currentTimeMillis() + ticks * 50L);
                Kit.charm(e, c, ticks);
                Fx.itemOn(e, Material.PINK_DYE, 2.6, 0.7, ticks);
                Fx.rise(e, Material.PINK_STAINED_GLASS, 10);
                Fx.explode(e.getLocation(), 1, Material.PINK_STAINED_GLASS, Material.PINK_CONCRETE);
            }, (hits, end) -> over[0] = true);
        }
        /** Cœur rose de 1,2 bloc de large, face à la cible. */
        private static Fx.Model heart(Location at, double yaw) {
            Material p = Material.PINK_CONCRETE;
            return Fx.model(at, yaw, 1, 18, List.of(new Fx.Part(p, 0.3, 0.32, 0, 0.45, 0.3, 0.3), new Fx.Part(p, -0.3, 0.32, 0, 0.45, 0.3, 0.3),
                    new Fx.Part(p, 0, 0.08, 0, 1.2, 0.3, 0.3), new Fx.Part(p, 0, -0.16, 0, 0.85, 0.2, 0.3), new Fx.Part(p, 0, -0.35, 0, 0.5, 0.2, 0.3),
                    new Fx.Part(p, 0, -0.52, 0, 0.2, 0.18, 0.3), new Fx.Part(Material.WHITE_CONCRETE, -0.32, 0.34, 0.16, 0.16, 0.12, 0.04),
                    new Fx.Part(Material.PINK_STAINED_GLASS, 0, 0, -0.5, 0.7, 0.6, 0.6)));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Baiser : %.0f dégâts magiques au premier ennemi, qui marche vers Ahri pendant %.2f s.", dmg(s), Kit.at(getLevel(), 1.2, 1.35, 1.5, 1.65, 1.8));
        }
    }

    class R extends BaseAbility {
        private final Recast recast = new Recast();
        private int left = 0;
        private long startedAt = 0, endsAt = 0, nextAt = 0;
        R() {
            super("r_ahri", "Assaut spirituel", Material.FOX_SPAWN_EGG, AbilitySlot.R,
                    new double[]{140, 120, 100}, 5, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 125, 175) + 0.35 * s.getFinalAP(); }

        /** Essence d'un champion absorbée pendant l'ultime : une ruée de plus (3 au maximum) et 10 s pour l'utiliser. */
        void essence(Player c) {
            if (!recast.active()) return;
            left = Math.min(3, left + 1);
            endsAt = Math.max(endsAt, System.currentTimeMillis() + 10_000);
            open(c);
            Kit.msg(c, "🦊 Assaut spirituel : " + left + " ruée(s) restante(s)", NamedTextColor.LIGHT_PURPLE);
        }
        private void open(Player c) {
            recast.open((int) Math.max(1, (endsAt - System.currentTimeMillis()) / 50), () -> {
                left = 0;
                clearCostOverride();
                triggerCooldown(c, getStats());
                reduceCooldown(c, (System.currentTimeMillis() - startedAt) / 1000.0); // recharge depuis l'activation
            });
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            long now = System.currentTimeMillis();
            if (recast.active()) {
                if (left <= 0 || now < nextAt) { cancelCast(); return; }
                left--;
            } else {
                left = 2; startedAt = now; endsAt = now + 15_000;
                overrideCost(0);
                open(c);
            }
            deferCooldown();
            nextAt = now + 1000;
            double dmg = dmg(s);
            Kit.sound(c, Sound.ENTITY_FOX_AGGRO, 1f, 1.3f);
            double speed = 12 + s.getFinalMovementSpeed() / 100;
            Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, (int) Math.ceil(100 / speed));
            if (!Stealth.is(c)) fox(c).ride(c, 1, (int) Math.ceil(100 / speed) + 3);
            Kit.dashForward(c, 5, speed, () -> {
                if (!Kit.alive(c)) return;
                Fx.wave(c.getLocation(), 1.5, Material.LIGHT_BLUE_STAINED_GLASS, 8);
                List<LivingEntity> l = Kit.enemies(c, c.getLocation(), 6);
                l.removeIf(e -> e instanceof Player p && !c.canSee(p));
                l.sort(Comparator.comparing((LivingEntity e) -> !Kit.isChampion(e))
                        .thenComparingDouble(e -> e.getLocation().distanceSquared(c.getLocation())));
                for (var e : l.subList(0, Math.min(3, l.size())))
                    Kit.homing(c, e, 14, Material.SOUL_LANTERN, () -> {
                        if (!Kit.isEnemy(c, e)) return;
                        Kit.magic(c, e, dmg);
                        Fx.explode(e.getLocation(), 0.9, Material.LIGHT_BLUE_STAINED_GLASS, Material.SEA_LANTERN);
                    });
            });
        }
        /** Esprit renard à neuf queues qui court avec Ahri. */
        private static Fx.Model fox(Player c) {
            Material g = Material.LIGHT_BLUE_STAINED_GLASS, w = Material.WHITE_STAINED_GLASS;
            List<Fx.Part> l = new ArrayList<>(List.of(new Fx.Part(g, 0, 0.9, -0.2, 0.8, 0.8, 1.7), new Fx.Part(g, 0, 1.3, 1.0, 0.7, 0.6, 0.6),
                    new Fx.Part(w, 0, 1.18, 1.5, 0.3, 0.25, 0.5), new Fx.Part(w, 0.24, 1.75, 0.95, 0.2, 0.4, 0.12), new Fx.Part(w, -0.24, 1.75, 0.95, 0.2, 0.4, 0.12)));
            for (int k = -4; k <= 4; k++) // queues en éventail
                l.add(new Fx.Part(k % 2 == 0 ? w : g, 0.28 * k, 1.75 - 0.09 * Math.abs(k), -1.7, 0.2, 0.22, 1.7, 0.6));
            return Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 30, l);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée puis traits sur 3 ennemis proches : %.0f dégâts magiques chacun. Deux relances gratuites en 15 s, une de plus par élimination.", dmg(s));
        }
    }
}
