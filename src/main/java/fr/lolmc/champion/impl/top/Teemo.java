package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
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
        Kit.msg(self, "🍄 Invisible", NamedTextColor.GREEN);
    }

    /** Effet de surprise : vitesse d'attaque pendant 5 s. */
    private void surprise(Player self, long now) {
        double as = Kit.byStep(self, new int[]{5, 10, 15}, 0.20, 0.40, 0.60, 0.80);
        getStats().addBonusAttackSpeed(as - surpriseAS);
        surpriseAS = as;
        surpriseUntil = now + 5000;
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
            int ticks = (int) (blind() * 20);
            Kit.homing(c, e, 25, Material.TIPPED_ARROW, () -> {
                Kit.magic(c, e, dmg);
                Kit.disarm(e, ticks);
                Kit.impact(e, Material.PURPLE_STAINED_GLASS);
            });
            Kit.sound(c, Sound.ENTITY_LLAMA_SPIT, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts magiques et aveugle la cible %.2f s : ses attaques de base échouent.", dmg(s), blind());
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
            traps.add(Kit.trap(c, where, 1.6, 20, 6000, Material.RED_MUSHROOM_BLOCK, false, first -> {
                Kit.burst(where, Material.LIME_STAINED_GLASS, 4.5);
                where.getWorld().playSound(where, Sound.ENTITY_PUFFER_FISH_BLOW_UP, 1f, 0.7f);
                for (var e : Kit.enemies(c, where, 4.5)) {
                    Kit.slow(e, slow, 80);
                    Kit.reveal(c, e, 80);
                    Kit.dot(c, e, dmg, 4, 20, DmgType.MAGICAL);
                }
            }).hidden(c));
            Kit.sound(c, Sound.ENTITY_SLIME_SQUISH, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Champignon (5 min) : explose au contact d'un ennemi, %.0f dégâts magiques sur 4 s et ralentissement de %.0f%%.",
                    dmg(s), Kit.at(getLevel(), 30, 40, 50));
        }
    }
}
