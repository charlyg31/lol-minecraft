package fr.lolmc.champion.impl.top;

import java.util.List;
import org.bukkit.entity.Display;
import org.bukkit.entity.BlockDisplay;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.SkinFx;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Teemo, valeurs du wiki LoL. */
public final class Teemo extends BaseChampion {

    // Passif Guérilla : invisible après 1,5 s sans bouger ni être blessé
    private Location lastLoc;
    private long stillSince = 0;
    private boolean hidden = false;
    private double surpriseAS = 0;      // vitesse d'attaque appliquée à la sortie d'invisibilité
    private long surpriseUntil = 0;

    // Z Vélocité
    private long lastChampionHit = 0, quickUntil = 0;
    private double appliedMs = 0;

    private final Map<UUID, BukkitTask> poisons = new HashMap<>();
    private final Map<UUID, List<Display>> toxins = new HashMap<>(); // marque du poison au-dessus des cibles
    private final Deque<Kit.Trap> traps = new ArrayDeque<>();

    public Teemo() {
        super("teemo", "Teemo", ChampionRole.TOP,
                new ChampionStats(615, 54, 0, 24, 30, 0.69, 0, 330, 5, 5.5));
        getStats().setGrowthStats(104, 3, 4.5, 1.3, 0.0338, 0.65);
        setLolAttackRange(500);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 334, 25, 9.6, 0.45);
    }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        tickStealth(self, now);
        if (surpriseAS > 0 && now >= surpriseUntil) { getStats().addBonusAttackSpeed(-surpriseAS); surpriseAS = 0; }
        int w = Kit.rank(self, 2);
        double pct = w == 0 ? 0 : Kit.at(w, 0.12, 0.16, 0.20, 0.24, 0.28);
        setMs(now < quickUntil ? 2 * pct : now - lastChampionHit >= 5000 ? pct : 0);
        traps.removeIf(t -> !t.active());
    }

    private void tickStealth(Player self, long now) {
        Location l = self.getLocation();
        boolean moved = lastLoc == null || !lastLoc.getWorld().equals(l.getWorld()) || lastLoc.distanceSquared(l) > 0.0025;
        lastLoc = l.clone();
        var bush = LolPlugin.getInstance().getBushManager();
        boolean inBush = bush != null && bush.isInBush(self);
        if (hidden) {
            if (moved && !inBush) Stealth.end(self);
            if (!Stealth.is(self)) { hidden = false; stillSince = now; surprise(self, now); return; }
            Stealth.set(self, 12, 0, true);
            return;
        }
        if (moved && !inBush || stillSince == 0) stillSince = now;
        if (now - stillSince < 1500) return;
        hidden = true;
        Stealth.set(self, 12, 0, true);
        Kit.burst(self.getLocation(), Material.MOSS_BLOCK, 0.8);
        Kit.msg(self, "🍄 Invisible", NamedTextColor.GREEN);
    }

    /** Effet de surprise : vitesse d'attaque pendant 5 s. */
    private void surprise(Player self, long now) {
        double as = Kit.byStep(self, new int[]{5, 10, 15}, 0.20, 0.40, 0.60, 0.80);
        getStats().addBonusAttackSpeed(as - surpriseAS);
        surpriseAS = as;
        surpriseUntil = now + 5000;
        Fx.rise(self, Material.YELLOW_STAINED_GLASS, 8);
    }

    private void setMs(double pct) {
        if (pct == appliedMs) return;
        getStats().multiplyMS((1 + pct) / (1 + appliedMs));
        appliedMs = pct;
    }

    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        long now = System.currentTimeMillis();
        if (!hidden) stillSince = now;
        if (attacker != null) lastChampionHit = now;
    }
    /** Pose un effet au-dessus de la cible, en remplaçant le précédent. */
    private static void mark(Map<UUID, List<Display>> marks, LivingEntity t, Material m, int ticks) {
        List<Display> old = marks.remove(t.getUniqueId());
        if (old != null) Fx.clear(old);
        marks.values().removeIf(l -> l.stream().noneMatch(Display::isValid));
        marks.put(t.getUniqueId(), Fx.itemOn(t, m, 2.6, 0.5, ticks));
    }
    @Override public void onDeath(Player self, Player killer) { hidden = false; stillSince = 0; Stealth.end(self); }

    class AA extends BasicAttackAbility {
        AA() { super("teemo", Material.BAMBOO, 6.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            int rank = Kit.rank(c, 3);
            if (rank == 0 || !Kit.alive(t)) return;
            // E Tir toxique : dégâts à l'impact puis poison de 4 s (renouvelé, jamais cumulé)
            double mult = Kit.isMonster(t) ? 1.6 : 1;
            double hit = mult * toxicHit(rank), tick = mult * toxicTick(rank);
            Kit.magic(c, t, hit);
            SkinFx.proc(c, 3, t);
            Kit.impact(t, Material.LIME_CONCRETE);
            mark(toxins, t, Material.SLIME_BALL, 80);
            BukkitTask old = poisons.remove(t.getUniqueId());
            if (old != null) old.cancel();
            poisons.put(t.getUniqueId(), Kit.dot(c, t, tick * 4, 4, 20, DmgType.MAGICAL));
        }
    }
    private double toxicHit(int rank) {
        return Kit.at(rank, 9, 23, 37, 51, 65) + 0.05 * stats.getBonusAD() + 0.30 * stats.getFinalAP();
    }
    private double toxicTick(int rank) {
        return Kit.at(rank, 6, 12, 18, 24, 30) + 0.025 * stats.getBonusAD() + 0.10 * stats.getFinalAP();
    }

    class Q extends BaseAbility {
        Q() {
            super("q_teemo", "Fléchette aveuglante", Material.TIPPED_ARROW, AbilitySlot.Q,
                    new double[]{7}, 7.45, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 125, 170, 215, 260) + 0.70 * s.getFinalAP(); }
        private double blind() { return Kit.at(getLevel(), 2, 2.25, 2.5, 2.75, 3); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 7.45);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            int ticks = (int) (blind() * 20) * (Kit.isChampion(e) ? 1 : 2); // deux fois plus long sur sbires et monstres
            Kit.homing(c, e, 25, Material.TIPPED_ARROW, () -> {
                Kit.magic(c, e, dmg);
                Kit.disarm(e, ticks);
                Fx.sphere(e.getLocation().add(0, 1.6, 0), 0.6, Material.GREEN_STAINED_GLASS, 14); // nuage devant les yeux
                Kit.impact(e, Material.LIME_STAINED_GLASS);
                Fx.itemOn(e, Material.ENDER_EYE, 2.9, 0.7, ticks);
            });
            Kit.sound(c, Sound.ENTITY_LLAMA_SPIT, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts magiques et aveugle la cible %.2f s (le double sur sbires et monstres) : ses attaques de base échouent.", dmg(s), blind());
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_teemo", "Vélocité", Material.RABBIT_FOOT, AbilitySlot.W, new double[]{14}, 0, 0, DamageType.MAGICAL);
            resourceCost = 40;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            quickUntil = System.currentTimeMillis() + 3000;
            setMs(2 * Kit.at(getLevel(), 0.12, 0.16, 0.20, 0.24, 0.28));
            if (hidden) Stealth.set(c, 12, 0, true); // ce sort n'interrompt pas la Guérilla
            else Fx.rise(c, Material.LIME_STAINED_GLASS, 10);
            // Feuilles soulevées pendant les 3 s de course, jamais s'il est invisible
            Kit.repeat(0, 5, 12, i -> { if (Kit.alive(c) && Kit.champ(c) == Teemo.this && !Stealth.is(c)) Fx.trail(c, i % 2 == 0 ? Material.LIME_STAINED_GLASS : Material.MOSS_BLOCK, 5); });
            Kit.sound(c, Sound.ENTITY_RABBIT_JUMP, 1f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            double p = Kit.at(getLevel(), 12, 16, 20, 24, 28);
            return String.format("Passif : +%.0f%% de vitesse après 5 s sans dégâts de champion. Actif : +%.0f%% pendant 3 s, même en combat.", p, 2 * p);
        }
    }

    class E extends BaseAbility {
        E() { super("e_teemo", "Tir toxique", Material.POISONOUS_POTATO, AbilitySlot.E, new double[]{0}, 0, 0, DamageType.MAGICAL); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            cancelCast();
            Kit.msg(c, "Tir toxique est passif : attaque pour empoisonner", NamedTextColor.GRAY);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : les attaques infligent %.0f dégâts magiques puis %.0f sur 4 s. +60%% contre les monstres.",
                    toxicHit(getLevel()), 4 * toxicTick(getLevel()));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_teemo", "Piège nocif", Material.RED_MUSHROOM, AbilitySlot.R,
                    new double[]{35, 30, 25}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{75, 55, 35};
            maxCharges = 3; chargeLockout = 0.25;
            previewCircle(6, 4.5);
        }
        @Override public void setLevel(int l) { super.setLevel(l); maxCharges = (int) Kit.at(getLevel(), 3, 4, 5); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 325, 450) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.30, 0.40, 0.50);
            Location at = Kit.ground(c, Kit.at(getLevel(), 6, 7.5, 9));
            traps.removeIf(x -> !x.active());
            // Lancé sur un champignon : il rebondit plus loin
            for (var x : traps) if (x.location().getWorld().equals(at.getWorld()) && x.location().distance(at) < 1.5) {
                Location far = at.clone().add(Kit.facing(c).multiply(Kit.at(getLevel(), 3.5, 4.5, 5.5)));
                if (Kit.free(far)) at = far;
                break;
            }
            Location where = at;
            throwMushroom(c, where);
            var trap = Kit.trap(c, where, 1.6, 20, 6000, Material.RED_MUSHROOM_BLOCK, false, first -> {
                Fx.explode(where, 4.5, Material.LIME_STAINED_GLASS, Material.RED_MUSHROOM_BLOCK);
                Fx.disc(where, 4.5, Material.GREEN_STAINED_GLASS, 30);
                for (int k = 0; k < 4; k++) // nuages de spores
                    Fx.sphere(where.clone().add(2.4 * Math.cos(k * Math.PI / 2), 0.8, 2.4 * Math.sin(k * Math.PI / 2)), 0.9, Material.LIME_STAINED_GLASS, 26);
                where.getWorld().playSound(where, Sound.ENTITY_PUFFER_FISH_BLOW_UP, 1f, 0.7f);
                for (var e : Kit.enemies(c, where, 4.5)) {
                    Kit.slow(e, slow, 80);
                    Kit.reveal(c, e, 80);
                    Kit.dot(c, e, dmg, 4, 20, DmgType.MAGICAL);
                    mark(toxins, e, Material.RED_MUSHROOM, 80);
                }
            }).hidden(c);
            traps.add(trap);
            showToAllies(c, trap, where);
            Kit.sound(c, Sound.ENTITY_SLIME_SQUISH, 1f, 0.8f);
        }
        /** Champignon lancé en cloche, visible de tous pendant la seconde où il s'arme. */
        private void throwMushroom(Player c, Location to) {
            Location from = c.getLocation().add(0, 1, 0);
            var m = Fx.model(from, 0, 0.4, 20, List.of(new Part(Material.MUSHROOM_STEM, 0, 0.25, 0, 0.4, 0.5, 0.4),
                    new Part(Material.RED_MUSHROOM_BLOCK, 0, 0.65, 0, 1.1, 0.35, 1.1), new Part(Material.RED_MUSHROOM_BLOCK, 0, 0.9, 0, 0.7, 0.2, 0.7),
                    new Part(Material.WHITE_CONCRETE, 0.3, 0.84, 0.3, 0.2, 0.06, 0.2), new Part(Material.WHITE_CONCRETE, -0.35, 0.84, 0.1, 0.18, 0.06, 0.18),
                    new Part(Material.WHITE_CONCRETE, 0.05, 1.02, -0.1, 0.22, 0.06, 0.22), new Part(Material.BLACK_CONCRETE, 0.1, 0.3, 0.21, 0.07, 0.12, 0.03),
                    new Part(Material.BLACK_CONCRETE, -0.1, 0.3, 0.21, 0.07, 0.12, 0.03)));
            Kit.repeat(0, 1, 6, i -> {
                double k = (i + 1) / 6.0;
                m.move(from.clone().add(to.toVector().subtract(from.toVector()).multiply(k)).add(0, 1.6 * Math.sin(Math.PI * k), 0));
                if (i == 5) m.pose(0, 0, 1, 4);
            });
            Kit.later(15, () -> m.pose(0, 0, 0.15, 4)); // il s'enterre
        }
        /** Une fois armé, seuls Teemo et ses alliés voient le champignon. */
        private void showToAllies(Player c, Kit.Trap trap, Location where) {
            Kit.later(18, () -> {
                if (!trap.active() || !Kit.hasChampion(c)) return;
                BlockDisplay stem = Kit.display(where, Material.MUSHROOM_STEM, 0.3f, 0.4f), cap = Kit.display(where.clone().add(0, 0.35, 0), Material.RED_MUSHROOM_BLOCK, 0.8f, 0.3f);
                for (BlockDisplay d : List.of(stem, cap)) {
                    d.setVisibleByDefault(false);
                    for (Player p : Kit.allies(c, c.getLocation(), 1e6, true)) p.showEntity(LolPlugin.getInstance(), d);
                }
                BukkitTask[] watch = {null};
                watch[0] = Kit.repeat(2, 2, 3000, i -> {
                    if (trap.active() && i < 2999) return;
                    stem.remove(); cap.remove(); watch[0].cancel();
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Champignon (5 min) : explose au contact d'un ennemi, %.0f dégâts magiques sur 4 s et ralentissement de %.0f%%.",
                    dmg(s), Kit.at(getLevel(), 30, 40, 50));
        }
    }
}
