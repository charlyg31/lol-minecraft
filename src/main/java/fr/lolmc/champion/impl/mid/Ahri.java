package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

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

    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) {
        if (Kit.isChampion(t)) lastDamage.put(t.getUniqueId(), System.currentTimeMillis());
    }
    @Override public void onUnitKill(Player c, LivingEntity v) {
        if (++fragments < 9) return;
        fragments = 0;
        Kit.heal(c, c, Kit.byLevel(c, 35, 95) + 0.20 * getStats().getFinalAP());
        Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
    }
    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        Long at = lastDamage.remove(victim.getUniqueId());
        if (!kill && (at == null || at + 3000 < System.currentTimeMillis())) return;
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
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 1.4f);
                Kit.shot(c, 9, 1, 15.5, true, Material.HEART_OF_THE_SEA, e -> Kit.magic(c, e, dmg), (hits, end) -> comeBack(c, end, dmg));
            });
        }
        /** Retour vers Ahri, même si elle se déplace, de plus en plus vite : dégâts bruts. */
        private void comeBack(Player c, Location from, double dmg) {
            BlockDisplay orb = Kit.display(from, Material.LIGHT_BLUE_STAINED_GLASS, 0.6f, 0.6f);
            Set<UUID> hit = new HashSet<>();
            Location pos = from.clone();
            double[] speed = {3};
            Kit.repeat(1, 1, 100, i -> {
                if (!orb.isValid()) return;
                if (i == 99 || !c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld())) { orb.remove(); return; }
                Vector to = c.getLocation().add(0, 1, 0).toVector().subtract(pos.toVector());
                speed[0] = Math.min(26, speed[0] + 1.2);
                double st = speed[0] / 20;
                boolean arrived = to.length() <= st + 0.5;
                if (!arrived) pos.add(to.normalize().multiply(st));
                orb.teleport(new Location(pos.getWorld(), pos.getX(), pos.getY(), pos.getZ()));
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
            Kit.repeat(5, 3, 15, i -> {
                if (flames[0] <= 0 || !Kit.alive(c)) return;
                Kit.ring(c.getLocation().add(0, 0.8, 0), 1, Material.LIGHT_BLUE_STAINED_GLASS, 4);
                LivingEntity e = pick(c, dmg, i >= 1);
                if (e == null) return;
                flames[0]--;
                boolean first = hits.merge(e.getUniqueId(), 1, Integer::sum) == 1;
                Kit.homing(c, e, 14, Material.SOUL_LANTERN, () -> {
                    if (!Kit.isEnemy(c, e)) return;
                    Kit.magic(c, e, (first ? dmg : dmg * 0.40) * (Kit.isMinion(e) && Kit.hpRatio(e) < 0.20 ? 2 : 1));
                });
            });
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
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_ALLAY_ITEM_THROWN, 1f, 1.3f);
                Kit.shot(c, 10, 0.6, 15.5, false, Material.PINK_TULIP, e -> {
                    Kit.magic(c, e, dmg);
                    if (!Kit.alive(e)) return;
                    charmed.put(e.getUniqueId(), System.currentTimeMillis() + ticks * 50L);
                    Kit.charm(e, c, ticks);
                    Kit.impact(e, Material.PINK_STAINED_GLASS);
                }, null);
            });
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
            Kit.dashForward(c, 5, 12 + s.getFinalMovementSpeed() / 100, () -> {
                if (!Kit.alive(c)) return;
                List<LivingEntity> l = Kit.enemies(c, c.getLocation(), 6);
                l.removeIf(e -> e instanceof Player p && !c.canSee(p));
                l.sort(Comparator.comparing((LivingEntity e) -> !Kit.isChampion(e))
                        .thenComparingDouble(e -> e.getLocation().distanceSquared(c.getLocation())));
                for (var e : l.subList(0, Math.min(3, l.size())))
                    Kit.homing(c, e, 14, Material.AMETHYST_SHARD, () -> { if (Kit.isEnemy(c, e)) Kit.magic(c, e, dmg); });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée puis traits sur 3 ennemis proches : %.0f dégâts magiques chacun. Deux relances gratuites en 15 s, une de plus par élimination.", dmg(s));
        }
    }
}
