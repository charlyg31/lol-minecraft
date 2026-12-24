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
import fr.lolmc.util.VisualEffectUtil;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Lux, valeurs du wiki LoL. */
public final class Lux extends BaseChampion {

    private final Map<UUID, Long> marks = new HashMap<>(); // cible → fin de l'Illumination

    public Lux() {
        super("lux", "Lux", ChampionRole.MID,
                new ChampionStats(580, 54, 0, 21, 30, 0.669, 0, 330, 5.5, 5.5));
        getStats().setGrowthStats(99, 3.3, 5.2, 1.3, 0.03, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 440, 23.5, 9, 0.8);
    }

    // ── Passif : Illumination ──

    private void mark(LivingEntity e) { marks.put(e.getUniqueId(), System.currentTimeMillis() + 6000); }
    private void illuminate(Player c, LivingEntity e) {
        Long until = marks.remove(e.getUniqueId());
        if (until == null || until < System.currentTimeMillis()) return;
        Kit.magic(c, e, Kit.byLevel(c, 30, 200) + 0.35 * getStats().getFinalAP());
        Kit.impact(e, Material.YELLOW_STAINED_GLASS);
    }

    class AA extends BasicAttackAbility {
        AA() { super("lux", Material.GLOWSTONE_DUST, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { illuminate(c, t); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_lux", "Entrave de lumière", Material.END_ROD, AbilitySlot.Q,
                    new double[]{10, 10, 10, 10, 10}, 13, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewLine(13, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int[] n = {0};
            Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 13, 0.7, 12, true, Material.END_ROD,
                    e -> n[0] < 2, e -> {
                        n[0]++;
                        mark(e);
                        Kit.magic(c, e, dmg);
                        Kit.root(e, 40);
                    }, null);
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Sphère de lumière : %.0f dégâts magiques et immobilisation de 2 s des deux premiers ennemis touchés.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_lux", "Barrière prismatique", Material.PRISMARINE_SHARD, AbilitySlot.W,
                    new double[]{12, 11.5, 11, 10.5, 10}, 11.75, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewLine(11.75, 2.2);
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 40, 55, 70, 85, 100) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double shield = shield(s);
            Vector dir = Kit.facing(c);
            Location pos = c.getLocation().add(0, 1, 0);
            Set<UUID> out = new HashSet<>(), back = new HashSet<>();
            Kit.shield(c, c, shield, 50);
            out.add(c.getUniqueId());
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.6f);
            BukkitTask[] task = new BukkitTask[1];
            task[0] = Kit.repeat(0, 1, 60, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld())) { task[0].cancel(); return; }
                boolean returning = i >= 10;
                Location home = c.getLocation().add(0, 1, 0);
                Location next = pos.clone().add(returning ? home.toVector().subtract(pos.toVector()).normalize().multiply(1.2)
                        : dir.clone().multiply(1.175));
                boolean arrived = returning && pos.distance(home) <= 1.3;
                if (!arrived) {
                    if (fr.lolmc.champion.impl.mid.Yasuo.blocksProjectile(c, pos, next)) { task[0].cancel(); return; }
                    pos.setX(next.getX()); pos.setY(next.getY()); pos.setZ(next.getZ());
                }
                VisualEffectUtil.impact(pos.getWorld(), pos, Material.YELLOW_STAINED_GLASS, 0.5f, 5L);
                Set<UUID> done = returning ? back : out;
                for (Player a : Kit.allies(c, pos, 1.6, false)) if (done.add(a.getUniqueId())) Kit.shield(c, a, shield, 50);
                if (arrived) { Kit.shield(c, c, shield, 50); task[0].cancel(); }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance son bâton, qui revient : Lux et les alliés touchés gagnent un bouclier de %.0f (2,5 s) à l'aller et au retour.", shield(s));
        }
    }

    class E extends BaseAbility {
        private Runnable detonate;
        E() {
            super("e_lux", "Anomalie radieuse", Material.GLOWSTONE, AbilitySlot.E,
                    new double[]{10, 9.5, 9, 8.5, 8}, 11, 3.1, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 80, 90, 100, 110};
            previewCircle(11, 3.1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 115, 165, 215, 265) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (detonate != null) { detonate.run(); return; }
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.25, 0.30, 0.35, 0.40, 0.45);
            Location at = Kit.ground(c, 11), from = c.getEyeLocation();
            int travel = (int) Math.max(1, Math.round(from.distance(at) / 12 * 20));
            Vector path = at.toVector().subtract(from.toVector());
            BukkitTask[] tasks = new BukkitTask[2];
            boolean[] state = {false, false, false}; // posée, explosion demandée pendant le vol, terminée
            deferCooldown(); overrideCost(0);
            Runnable boom = () -> {
                if (state[2]) return;
                state[2] = true;
                detonate = null;
                if (tasks[1] != null) tasks[1].cancel();
                clearCostOverride();
                triggerCooldown(c, s);
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Kit.burst(at, Material.YELLOW_STAINED_GLASS, 3.1);
                at.getWorld().playSound(at, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1f, 1.2f);
                for (LivingEntity e : Kit.enemies(c, at, 3.1)) {
                    mark(e);
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, slow, 20);
                }
            };
            detonate = () -> { if (state[0]) boom.run(); else state[1] = true; };
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 1.5f);
            tasks[0] = Kit.repeat(0, 1, travel, i -> {
                VisualEffectUtil.impact(from.getWorld(), from.clone().add(path.clone().multiply((i + 1) / (double) travel)),
                        Material.GLOWSTONE, 0.4f, 4L);
                if (i < travel - 1) return;
                state[0] = true;
                if (state[1]) { boom.run(); return; }
                Kit.reveal(c, at, 6.5, 100);
                tasks[1] = Kit.zone(c, at, 3.1, 100, 5, Material.YELLOW_STAINED_GLASS, l -> {
                    for (LivingEntity e : l) Kit.slow(e, slow, 20);
                });
                Kit.later(100, boom);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Zone de lumière (5 s) qui ralentit de %.0f%%. Explose à la relance ou à la fin : %.0f dégâts magiques.",
                    Kit.at(getLevel(), 25, 30, 35, 40, 45), dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_lux", "Éclat final", Material.BEACON, AbilitySlot.R,
                    new double[]{60, 50, 40}, 34, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(34, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 300, 400, 500) + 1.20 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getEyeLocation();
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, 20);
            Kit.disarm(c, 20);
            Kit.beam(from, dir, 34, Material.WHITE_STAINED_GLASS, 20);
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.8f);
            Kit.later(20, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                for (double o : new double[]{-0.6, 0, 0.6})
                    Kit.beam(from.clone().add(new Vector(-dir.getZ(), 0, dir.getX()).multiply(o)), dir, 34, Material.YELLOW_STAINED_GLASS, 8);
                Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1f, 1.5f);
                for (LivingEntity e : Kit.inLine(c, from, dir, 34, 1)) {
                    illuminate(c, e);
                    Kit.reveal(c, e, 30);
                    mark(e);
                    Kit.magic(c, e, dmg);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 1 s, rayon immense : %.0f dégâts magiques à tous les ennemis sur la ligne ; consomme puis renouvelle l'Illumination.", dmg(s));
        }
    }
}
