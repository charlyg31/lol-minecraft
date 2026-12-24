package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stacks;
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

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Aurora, valeurs du wiki LoL. */
public final class Aurora extends BaseChampion {

    // Passif Abjuration spirituelle : 3 coups libèrent un esprit qui la soigne chaque seconde
    private final Stacks hits = new Stacks(3, 4000);
    private int spirits;
    private long spiritsUntil;
    private int ticks;
    private final Map<UUID, Long> hurt = new HashMap<>(); // champions blessés récemment (recharge du W)

    public Aurora() {
        super("aurora", "Aurora", ChampionRole.MID,
                new ChampionStats(607, 53, 0, 23, 32, 0.668, 0, 335, 5.5, 6));
        getStats().setGrowthStats(110, 3, 4.5, 1.3, 0.02, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 475, 30, 8, 0.8);
    }

    /** Dégâts d'un sort, suivis d'un cumul du passif. */
    private void hex(Player c, LivingEntity t, double dmg) { Kit.magic(c, t, dmg); abjure(c, t); }
    private void abjure(Player c, LivingEntity t) {
        if (!Kit.alive(t) || hits.add(t) < 3) return;
        hits.consume(t);
        double dmg = (0.01 + 0.00027 * getStats().getFinalAP()) * Kit.maxHp(t);
        if (Kit.isMonster(t)) dmg = Math.min(dmg, Kit.byLevel(c, 100, 270));
        if (Kit.isChampion(t)) {
            if (System.currentTimeMillis() >= spiritsUntil) spirits = 0;
            spirits = Math.min(4, spirits + 1);
            spiritsUntil = System.currentTimeMillis() + 4000;
            Kit.msg(c, "👻 Esprits : " + spirits, NamedTextColor.LIGHT_PURPLE);
        }
        Kit.magic(c, t, dmg);
        Kit.impact(t, Material.PINK_STAINED_GLASS);
    }
    @Override public void onTick(Player c) {
        if (++ticks % 4 != 0 || System.currentTimeMillis() >= spiritsUntil) return;
        Kit.heal(c, c, spirits * (Kit.byLevel(c, 3, 20) + 0.02 * getStats().getFinalAP()));
    }
    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) {
        if (Kit.isChampion(t)) hurt.put(t.getUniqueId(), System.currentTimeMillis());
    }
    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        if (System.currentTimeMillis() - hurt.getOrDefault(victim.getUniqueId(), 0L) <= 3000) getAbility(2).resetCooldown(c);
    }
    @Override public void onDeath(Player c, Player killer) { spirits = 0; spiritsUntil = 0; }

    private double realmSpeed() { return Kit.at(Math.max(1, getLevelSystem().getAbilityRank(2)), 0.20, 0.25, 0.30, 0.35, 0.40); }

    class AA extends BasicAttackAbility {
        AA() { super("aurora", Material.AMETHYST_SHARD, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { abjure(c, t); }
    }

    class Q extends BaseAbility {
        private final Recast recast = new Recast();
        private final Set<LivingEntity> marked = new LinkedHashSet<>();
        private boolean flying;
        private long castAt;
        Q() {
            super("q_aurora", "Maléfice", Material.ENDER_PEARL, AbilitySlot.Q, new double[]{9, 8.5, 8, 7.5, 7}, 9, 0, DamageType.MAGICAL);
            resourceCost = 60;
            previewLine(9, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 45, 70, 95, 120, 145) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) { deferCooldown(); recall(c, s); return; }
            if (flying) { cancelCast(); return; }
            deferCooldown();
            double dmg = dmg(s);
            flying = true;
            castAt = System.currentTimeMillis();
            marked.clear();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) { flying = false; triggerCooldown(c, s); return; }
                Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 1.4f);
                Kit.shot(c, 9, 0.9, 16, true, Material.ENDER_PEARL, e -> {
                    hex(c, e, dmg);
                    if (Kit.alive(e)) marked.add(e);
                }, (l, at) -> {
                    flying = false;
                    if (marked.isEmpty()) { finish(c, s); return; }
                    overrideCost(0);
                    recast.open(60, () -> recall(c, s)); // relance automatique à la fin de la marque
                    refreshSlot(c, 1);
                });
            });
        }
        /** Les fragments reviennent des cibles marquées vers Aurora. */
        private void recall(Player c, ChampionStats s) {
            recast.close();
            finish(c, s);
            if (!Kit.alive(c)) { marked.clear(); return; }
            double dmg = dmg(s);
            Set<UUID> struck = new HashSet<>();
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1f, 1.2f);
            for (var m : marked) {
                if (!Kit.alive(m) || !m.getWorld().equals(c.getWorld())) continue;
                Location from = m.getLocation().add(0, 1, 0);
                Vector back = c.getLocation().add(0, 1, 0).toVector().subtract(from.toVector());
                Kit.shotFrom(c, from, back, Math.clamp(back.length(), 0.5, 40), 0.9, 20, true, Material.ENDER_EYE, null, e -> {
                    double v = dmg * (1 + 0.5 * (1 - Kit.hpRatio(e))); // jusqu'à +50 % selon les PV manquants
                    if (!struck.add(e.getUniqueId())) v *= 0.20;
                    if (Kit.isMinion(e)) v *= 0.40; else if (Kit.isMonster(e)) v *= 0.50;
                    hex(c, e, v);
                }, null);
            }
            marked.clear();
        }
        /** La recharge compte depuis le premier lancer. */
        private void finish(Player c, ChampionStats s) {
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - castAt) / 1000.0);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projectile perçant : %.0f dégâts magiques et marque. Relance : les fragments reviennent, %.0f à %.0f dégâts selon les PV manquants.",
                    dmg(s), dmg(s), dmg(s) * 1.5);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_aurora", "Derrière le voile", Material.PHANTOM_MEMBRANE, AbilitySlot.W, new double[]{22, 21, 20, 19, 18}, 3, 0, DamageType.MAGICAL);
            resourceCost = 80;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int hidden = (int) Kit.at(getLevel(), 20, 23, 26, 29, 32);
            double speed = realmSpeed();
            Runnable land = () -> {
                if (!Kit.alive(c)) return;
                Stealth.invisible(c, hidden);
                Kit.speed(c, speed, 80);
            };
            Kit.sound(c, Sound.ENTITY_FOX_TELEPORT, 1f, 1.3f);
            Kit.burst(c.getLocation(), Material.PINK_STAINED_GLASS, 0.8);
            // Un mur fin se traverse (saut allongé à 4,5 blocs)
            Location over = c.getLocation().add(Kit.facing(c).multiply(4.5));
            if (Kit.wallAhead(c.getLocation(), Kit.facing(c), 3) && Kit.free(over) && Kit.blinkTo(c, over)) land.run();
            else Kit.dashForward(c, 3, 8, land);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bond, puis invisible %.2f s et vitesse +%.0f%% pendant 4 s. Une élimination remet la recharge à zéro.",
                    Kit.at(getLevel(), 1, 1.15, 1.3, 1.45, 1.6), Kit.at(getLevel(), 20, 25, 30, 35, 40));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_aurora", "Sortilège", Material.CHORUS_FRUIT, AbilitySlot.E, new double[]{15, 14, 13, 12, 11}, 8.25, 0, DamageType.MAGICAL);
            resourceCost = 80;
            previewLine(8.25, 1.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(7, () -> {
                if (!Kit.alive(c)) return;
                Vector dir = Kit.facing(c);
                for (int side = -1; side <= 1; side++)
                    Kit.beam(c.getLocation().add(0, 0.8, 0).add(dir.clone().rotateAroundY(Math.PI / 2).multiply(side * 0.7)),
                            dir, 8.25, Material.MAGENTA_STAINED_GLASS, 6);
                for (var e : Kit.inLine(c, c.getLocation(), dir, 8.25, 0.875)) { hex(c, e, dmg); Kit.slowDecaying(e, 0.80, 20); }
                Kit.sound(c, Sound.ENTITY_EVOKER_CAST_SPELL, 1f, 1.5f);
                if (!Kit.immobilized(c)) Kit.dash(c, c.getLocation().subtract(dir.clone().multiply(2.5)), 8.5, null);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Onde en ligne : %.0f dégâts magiques et ralentissement de 80%% décroissant (1 s). Aurora recule.", dmg(s));
        }
    }

    class R extends BaseAbility {
        private static final double RADIUS = 7;
        private BukkitTask rift;
        private long openedAt;
        private boolean open;
        R() {
            super("r_aurora", "Entre les mondes", Material.END_CRYSTAL, AbilitySlot.R, new double[]{140, 120, 100}, 0, RADIUS, DamageType.MAGICAL);
            resourceCost = 100;
        }
        /** La zone suit Aurora, pas le point visé. */
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation().add(Kit.facing(p).multiply(4.25)); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 175, 275, 375) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (open) { // relance après 1 s : ferme la faille
                if (System.currentTimeMillis() - openedAt < 1000) { cancelCast(); return; }
                deferCooldown();
                close(c, s);
                return;
            }
            deferCooldown();
            open = true;
            openedAt = System.currentTimeMillis();
            overrideCost(0);
            double dmg = dmg(s);
            int life = (int) Kit.at(getLevel(), 45, 55, 65), slowTicks = (int) Kit.at(getLevel(), 30, 35, 40);
            Location at = c.getLocation().add(Kit.facing(c).multiply(4.25));
            Kit.speed(c, realmSpeed(), 8 + (int) Kit.at(getLevel(), 80, 90, 100));
            Kit.sound(c, Sound.BLOCK_END_PORTAL_SPAWN, 0.6f, 1.6f);
            Kit.dashForward(c, 2.5, 6.25, null);
            // Onde de choc qui s'étend en 0,75 s
            Set<UUID> struck = new HashSet<>();
            Kit.repeat(8, 3, 5, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                double r = RADIUS * (i + 1) / 5;
                Kit.ring(at, r, Material.MAGENTA_STAINED_GLASS, 5);
                for (var e : Kit.enemies(c, at, r)) if (struck.add(e.getUniqueId())) { hex(c, e, dmg); Kit.slow(e, 0.30, 40); }
            });
            Map<UUID, Boolean> inside = new HashMap<>();
            long[] nextJump = {0};
            rift = Kit.repeat(10, 2, life / 2, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || i == life / 2 - 1) { close(c, s); return; }
                if (i % 5 == 0) Kit.ring(at, RADIUS, Material.PINK_STAINED_GLASS, 12);
                for (var e : near(c, at)) {
                    boolean in = Kit.flatDistance(e.getLocation(), at) <= RADIUS;
                    Boolean was = inside.put(e.getUniqueId(), in);
                    if (was != null && was != in) Kit.slow(e, 0.50, slowTicks);
                }
                double d = Kit.flatDistance(c.getLocation(), at);
                if (System.currentTimeMillis() < nextJump[0] || Math.abs(d - RADIUS) > 0.6) return;
                nextJump[0] = System.currentTimeMillis() + 900;
                Location dest = at.clone().add(Kit.toward(c.getLocation(), at).multiply(RADIUS - 1.5));
                Kit.untargetable(c, 8);
                Kit.beam(c.getLocation().add(0, 1, 0), dest.toVector().subtract(c.getLocation().toVector()), 12, Material.PINK_STAINED_GLASS, 8);
                Kit.later(8, () -> { if (Kit.alive(c)) Kit.blinkTo(c, dest); });
            });
        }
        private List<LivingEntity> near(Player c, Location at) { return Kit.enemies(c, at, RADIUS + 3); }
        private void close(Player c, ChampionStats s) {
            if (!open) return;
            open = false;
            if (rift != null) { rift.cancel(); rift = null; }
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - openedAt) / 1000.0);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Onde de choc : %.0f dégâts magiques et ralentissement 30%%. Faille de %.2f s : toucher le bord la projette de l'autre côté, les ennemis qui le passent sont ralentis de 50%%. Relance pour fermer.",
                    dmg(s), Kit.at(getLevel(), 2.25, 2.75, 3.25));
        }
    }
}
