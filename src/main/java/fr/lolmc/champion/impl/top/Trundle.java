package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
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

import fr.lolmc.champion.kit.Summon;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Trundle, valeurs du wiki LoL. */
public final class Trundle extends BaseChampion {

    /** Bonus temporaire qu'on peut relancer : l'ancien est toujours retiré avant le nouveau. */
    private static final class Timed {
        private BukkitTask task;
        private Runnable revert;
        void set(int ticks, Runnable apply, Runnable undo) {
            clear();
            apply.run();
            revert = undo;
            task = Kit.later(ticks, this::clear);
        }
        void clear() {
            if (task != null) task.cancel();
            Runnable r = revert;
            task = null; revert = null;
            if (r != null) r.run();
        }
    }

    // Passif Tribut du roi : ennemis proches surveillés, avec leurs PV max
    private final Map<LivingEntity, Double> watched = new HashMap<>();
    private final Timed chompAD = new Timed();
    private final Map<UUID, Timed> weakened = new HashMap<>();
    private BukkitTask domain;
    private double domainAS = 0, domainMS = 0, domainHeal = 0;

    public Trundle() {
        super("trundle", "Trundle", ChampionRole.TOP,
                new ChampionStats(650, 68, 0, 37, 32, 0.67, 0, 350, 6, 6));
        getStats().setGrowthStats(110, 4.5, 4.5, 2.05, 0.022, 0.75);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 340, 45, 7.5, 0.6);
    }

    @Override public void onTick(Player self) {
        double heal = 0;
        for (var it = watched.entrySet().iterator(); it.hasNext(); ) {
            var w = it.next();
            if (Kit.alive(w.getKey())) continue;
            boolean left = w.getKey() instanceof Player p && !p.isOnline();
            if (!left) heal += w.getValue() * Kit.byLevel(self, 0.018, 0.055);
            it.remove();
        }
        if (heal > 0) Kit.heal(self, self, heal);
        watched.keySet().removeIf(e -> !e.getWorld().equals(self.getWorld())
                || e.getLocation().distance(self.getLocation()) > 14);
        for (var e : self.getWorld().getNearbyLivingEntities(self.getLocation(), 14))
            if (Kit.isEnemy(self, e) && Summon.get(e) == null) watched.put(e, Kit.maxHp(e));
    }

    @Override public void onDeath(Player self, Player killer) { watched.clear(); }

    class AA extends BasicAttackAbility {
        AA() { super("trundle", Material.PACKED_ICE, 3.05, DamageType.PHYSICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_trundle", "Morsure", Material.BONE, AbilitySlot.Q,
                    new double[]{3.5, 3.5, 3.5, 3.5, 3.5}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 20;
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 10, 30, 50, 70, 90) + Kit.at(getLevel(), 0.15, 0.25, 0.35, 0.45, 0.55) * s.getBonusAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double ad = Kit.at(getLevel(), 20, 25, 30, 35, 40);
            EmpoweredAttack.arm(c, 7000, (a, target, normal) -> {
                Kit.phys(a, target, dmg(s));
                Kit.slow(target, 0.75, 2);
                Kit.impact(target, Material.LIGHT_BLUE_STAINED_GLASS);
                chompAD.set(100, () -> s.addBonusAD(ad), () -> s.addBonusAD(-ad));
                if (target instanceof Player p && Kit.hasChampion(p)) {
                    ChampionStats ts = Kit.stats(p);
                    weakened.computeIfAbsent(p.getUniqueId(), _ -> new Timed())
                            .set(100, () -> ts.addBonusAD(-ad / 2), () -> ts.addBonusAD(ad / 2));
                }
                Kit.sound(a, Sound.ENTITY_WOLF_GROWL, 1f, 0.8f);
                return false;
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque : +%.0f dégâts physiques et bref ralentissement. Trundle gagne %.0f AD pendant 5 s, la cible en perd la moitié.",
                    dmg(s), Kit.at(getLevel(), 20, 25, 30, 35, 40));
        }
    }

    private void domainOff() {
        ChampionStats s = getStats();
        if (domainAS != 0) { s.addBonusAttackSpeed(-domainAS); domainAS = 0; }
        if (domainMS != 0) { s.addBonusMoveSpeed(-domainMS); domainMS = 0; }
        if (domainHeal != 0) { s.addRuneHealAmp(-domainHeal); domainHeal = 0; }
    }

    class W extends BaseAbility {
        W() {
            super("w_trundle", "Royaume gelé", Material.BLUE_ICE, AbilitySlot.W,
                    new double[]{18, 17, 16, 15, 14}, 7.5, 7.75, DamageType.PHYSICAL);
            resourceCost = 40;
            previewCircle(7.5, 7.75);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 7.5);
            double as = Kit.at(getLevel(), 0.30, 0.50, 0.70, 0.90, 1.10), ms = Kit.at(getLevel(), 0.20, 0.28, 0.36, 0.44, 0.52);
            if (domain != null) domain.cancel();
            domainOff();
            domain = Kit.repeat(0, 5, 33, i -> {
                if (i % 2 == 0 && i < 32) Kit.ring(at, 7.75, Material.LIGHT_BLUE_STAINED_GLASS, 12);
                boolean in = i < 32 && Kit.alive(c) && c.getWorld().equals(at.getWorld())
                        && Kit.flatDistance(c.getLocation(), at) <= 7.75;
                if (!in) { domainOff(); return; }
                if (domainAS != 0) return;
                domainAS = as; s.addBonusAttackSpeed(as);
                domainMS = 350 * ms; s.addBonusMoveSpeed(domainMS);
                domainHeal = 0.25; s.addRuneHealAmp(0.25);
            });
            Kit.sound(c, Sound.BLOCK_GLASS_BREAK, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Gèle le sol 8 s : sur la zone, Trundle gagne %.0f%% de vitesse d'attaque, %.0f%% de vitesse et 25%% de soins reçus.",
                    Kit.at(getLevel(), 30, 50, 70, 90, 110), Kit.at(getLevel(), 20, 28, 36, 44, 52));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_trundle", "Montagne de glace", Material.PACKED_ICE, AbilitySlot.E,
                    new double[]{21, 19.5, 18, 16.5, 15}, 10, 1.5, DamageType.MAGICAL);
            resourceCost = 75;
            previewCircle(10, 1.5);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 10);
            double slow = Kit.at(getLevel(), 0.34, 0.38, 0.42, 0.46, 0.50);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                for (var e : Kit.enemies(c, at, 1.5 + 0.5))
                    Kit.knockback(e, at, Math.max(0.5, 2.6 - Kit.flatDistance(at, e.getLocation())), 14);
                // Le pilier sort une fois la place dégagée : aucun bloc n'est posé sur un joueur
                Kit.later(4, () -> {
                    Kit.circleWall(at, 1.0, 4, Material.PACKED_ICE, 120);
                    Kit.wall(at, at, 5, Material.BLUE_ICE, 120);
                });
                Kit.zone(c, at, 3.6, 120, 5, Material.LIGHT_BLUE_STAINED_GLASS, l -> { for (var e : l) Kit.slow(e, slow, 8); });
                at.getWorld().playSound(at, Sound.BLOCK_GLASS_PLACE, 1f, 0.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pilier de glace infranchissable (6 s) qui repousse les ennemis puis ralentit de %.0f%% ceux qui sont proches.",
                    Kit.at(getLevel(), 34, 38, 42, 46, 50));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_trundle", "Soumission", Material.ICE, AbilitySlot.R,
                    new double[]{120, 100, 80}, 6.5, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        /** Part totale des PV max drainée : moitié tout de suite, moitié en 4 s. */
        private double pct(ChampionStats s) { return Kit.at(getLevel(), 0.20, 0.25, 0.30) + 0.02 * s.getFinalAP() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player target = Kit.aimedChampion(c, 7.15);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            double total = pct(s) * Kit.maxHp(target);
            ChampionStats ts = Kit.stats(target);
            double armor = ts.getFinalArmor(), mr = ts.getFinalMagicResist();
            steal(ts, s, armor * 0.20, mr * 0.20, 160);
            Kit.magic(c, target, total / 2);
            Kit.heal(c, c, total / 2);
            Kit.repeat(20, 20, 4, i -> {
                steal(ts, s, armor * 0.05, mr * 0.05, 140 - 20 * i);
                if (!Kit.alive(target) || !Kit.alive(c)) return;
                Kit.magic(c, target, total / 8);
                Kit.heal(c, c, total / 8);
                Kit.impact(target, Material.LIGHT_BLUE_STAINED_GLASS);
            });
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 0.7f);
        }
        private void steal(ChampionStats from, ChampionStats to, double armor, double mr, int ticks) {
            Kit.buff(ticks, () -> { from.addBonusArmor(-armor); from.addBonusMR(-mr); to.addBonusArmor(armor); to.addBonusMR(mr); },
                    () -> { from.addBonusArmor(armor); from.addBonusMR(mr); to.addBonusArmor(-armor); to.addBonusMR(-mr); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Draine %.0f%% des PV max d'un champion (moitié tout de suite, moitié en 4 s) en dégâts magiques et en soins, et vole jusqu'à 40%% de son armure et de sa RM.", pct(s) * 100);
        }
    }
}
