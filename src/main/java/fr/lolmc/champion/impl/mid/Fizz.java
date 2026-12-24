package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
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

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Fizz, valeurs du wiki LoL. */
public final class Fizz extends BaseChampion {

    private static final double ATTACK_RANGE = 3.05;

    private double reduction = 0;                                    // passif : réduction fixe appliquée
    private final Map<UUID, BukkitTask> bleeds = new HashMap<>();    // saignement du W par cible
    private long tridentUntil = 0, splashUntil = 0;                  // attaque renforcée prête / bonus à l'impact
    private boolean longRange = false;

    public Fizz() {
        super("fizz", "Fizz", ChampionRole.MID,
                new ChampionStats(640, 58, 0, 26, 32, 0.658, 0, 335, 1.75, 8));
        getStats().setGrowthStats(106, 3, 4.6, 2.05, 0.031, 0.7);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 317, 52, 6, 0.8);
    }

    private void setLongRange(boolean on) {
        if (on == longRange) return;
        longRange = on;
        setAutoAttackRange(on ? ATTACK_RANGE + 0.5 : ATTACK_RANGE);
    }

    @Override public void onTick(Player self) {
        double r = 4 + 0.01 * getStats().getFinalAP();
        if (Math.abs(r - reduction) > 1e-6) { getStats().addFlatDamageReduction(r - reduction); reduction = r; }
        if (System.currentTimeMillis() >= tridentUntil) setLongRange(false);
    }

    @Override public void onDeath(Player self, Player killer) {
        tridentUntil = splashUntil = 0;
        setLongRange(false);
    }

    class AA extends BasicAttackAbility {
        AA() { super("fizz", Material.TRIDENT, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            int rank = Kit.rank(c, 2);
            if (rank <= 0) return;
            long now = System.currentTimeMillis();
            double ap = s.getFinalAP();
            BukkitTask old = bleeds.remove(t.getUniqueId());
            if (old != null) old.cancel();
            if (Kit.alive(t)) bleeds.put(t.getUniqueId(), Kit.dot(c, t, Kit.at(rank, 30, 45, 60, 75, 90) + 0.25 * ap, 6, 10, DmgType.MAGICAL));
            if (now < tridentUntil) {
                tridentUntil = 0;
                setLongRange(false);
                Kit.magic(c, t, Kit.at(rank, 50, 75, 100, 125, 150) + 0.45 * ap + (Kit.isMonster(t) ? 90 : 0));
                Kit.impact(t, Material.PRISMARINE);
                if (Kit.alive(t) && Kit.hp(t) > 0) { splashUntil = now + 5000; return; }
                // Cible tuée : recharge ramenée à 1 s et mana rendu
                BaseAbility w = Fizz.this.getAbility(2);
                w.reduceCooldown(c, w.getRemainingCooldown(c) - 1);
                Kit.resource(c, Kit.at(rank, 30, 40, 50, 60, 70));
            } else if (now < splashUntil) {
                Kit.magic(c, t, Kit.at(rank, 20, 25, 30, 35, 40) + 0.30 * ap);
            }
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_fizz", "Frappe de l'oursin", Material.PRISMARINE_SHARD, AbilitySlot.Q,
                    new double[]{8, 7.5, 7, 6.5, 6}, 5.5, 0, DamageType.MIXED);
            resourceCost = 50;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 10, 25, 40, 55, 70) + 0.55 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 6.15);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Kit.dashThrough(c, Kit.toward(c.getLocation(), e.getLocation()), 5.5, 14, 1.5, x -> {
                if (!x.equals(e)) return false;
                Kit.phys(c, e, s.getFinalAD());
                Kit.magic(c, e, dmg);
                Kit.onHitEffects(c, e);
                Kit.impact(e, Material.PRISMARINE);
                return false;
            }, null);
            Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 0.8f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée à travers la cible : %.0f dégâts physiques et %.0f dégâts magiques, effets à l'impact compris.", s.getFinalAD(), dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_fizz", "Trident marin", Material.TRIDENT, AbilitySlot.W,
                    new double[]{7, 6, 5, 4, 3}, 0, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{30, 40, 50, 60, 70};
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            tridentUntil = System.currentTimeMillis() + 4000;
            setLongRange(true);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.msg(c, "Trident prêt", NamedTextColor.AQUA);
            Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : les attaques font saigner (%.0f dégâts magiques en 3 s). Actif : la prochaine attaque inflige %.0f dégâts magiques bonus, puis les suivantes %.0f pendant 5 s. Tuer la cible rend le mana et presque toute la recharge.",
                    Kit.at(getLevel(), 30, 45, 60, 75, 90) + 0.25 * s.getFinalAP(), Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.45 * s.getFinalAP(),
                    Kit.at(getLevel(), 20, 25, 30, 35, 40) + 0.30 * s.getFinalAP());
        }
    }

    class E extends BaseAbility {
        private final Recast recast = new Recast();
        private long since;
        E() {
            super("e_fizz", "Joueur/Filou", Material.FISHING_ROD, AbilitySlot.E,
                    new double[]{16, 14, 12, 10, 8}, 4, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{75, 80, 85, 90, 95};
            previewCircle(4, 3.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 130, 180, 230, 280) + 0.95 * s.getFinalAP(); }
        private void splash(Player c, double radius, double dmg, double slow) {
            if (!Kit.alive(c)) return;
            Kit.burst(c.getLocation(), Material.LIGHT_BLUE_STAINED_GLASS, radius);
            Kit.ring(c.getLocation(), radius, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            Kit.sound(c, Sound.ENTITY_GENERIC_SPLASH, 1f, 0.9f);
            for (var e : Kit.enemies(c, c.getLocation(), radius)) {
                Kit.magic(c, e, dmg);
                if (slow > 0) Kit.slow(e, slow, 40);
            }
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            if (recast.active()) {
                if (System.currentTimeMillis() - since < 150) { cancelCast(); return; }
                recast.close(); // Filou : la recharge part ici
                clearCostOverride();
                Kit.untargetable(c, 6);
                Kit.dash(c, Kit.ground(c, 3), 12, () -> splash(c, 2.25, dmg, 0));
                return;
            }
            deferCooldown(); overrideCost(0);
            since = System.currentTimeMillis();
            Kit.untargetable(c, 20);
            Kit.dash(c, Kit.ground(c, 4), 16, null);
            Kit.sound(c, Sound.ENTITY_DOLPHIN_JUMP, 1f, 1.2f);
            recast.open(20, () -> {
                clearCostOverride();
                triggerCooldown(c, s);
                if (!Kit.alive(c)) return;
                Kit.speed(c, 0.50, 10);
                Kit.later(10, () -> splash(c, 3.75, dmg, slow));
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur son trident, intouchable, puis retombe : %.0f dégâts magiques et ralentissement de %.0f%% (2 s). Relancer pour bondir ailleurs et éclabousser une zone plus petite, sans ralentir.",
                    dmg(s), Kit.at(getLevel(), 40, 45, 50, 55, 60));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_fizz", "Pêche au gros", Material.TROPICAL_FISH, AbilitySlot.R,
                    new double[]{120, 100, 80}, 13, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(13, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 180, 300, 420) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getLocation();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 13, 0.8, 13, false, Material.TROPICAL_FISH, Kit::isChampion, null, (hits, at) -> {
                    double travelled = Kit.flatDistance(from, at);
                    attract(c, dmg, travelled < 4.55 ? 0 : travelled <= 9.1 ? 1 : 2, hits.isEmpty() ? null : hits.get(0), at.clone().subtract(0, 1.5, 0));
                });
                Kit.sound(c, Sound.ENTITY_FISHING_BOBBER_THROW, 1f, 0.8f);
            });
        }
        /** L'appât attend 2 s (il s'accroche au premier champion qui le touche), puis le requin surgit. */
        private void attract(Player c, double dmg, int size, LivingEntity first, Location at) {
            double radius = new double[]{2, 3.25, 4.5}[size], slow = new double[]{0.40, 0.60, 0.80}[size];
            LivingEntity[] prey = {null};
            Location[] spot = {at};
            if (first != null) { prey[0] = first; Kit.slow(first, slow, 40); }
            Kit.repeat(0, 2, 21, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                if (prey[0] == null) for (Player p : Kit.enemyChampions(c, spot[0], 1.6)) {
                    if (!Kit.isEnemy(c, p)) continue;
                    prey[0] = p; Kit.slow(p, slow, 40); break;
                }
                if (Kit.alive(prey[0]) && prey[0].getWorld().equals(spot[0].getWorld())) spot[0] = prey[0].getLocation();
                if (i % 5 == 0) Kit.ring(spot[0], radius, Material.BLUE_STAINED_GLASS, 12);
                if (i < 20) return;
                Kit.burst(spot[0], Material.LIGHT_BLUE_STAINED_GLASS, radius);
                spot[0].getWorld().playSound(spot[0], Sound.ENTITY_ELDER_GUARDIAN_FLOP, 1.5f, 0.6f);
                double total = dmg * (1 + 0.25 * size);
                for (var e : Kit.enemies(c, spot[0], radius)) {
                    Kit.magic(c, e, total);
                    if (!Kit.alive(e)) continue;
                    if (e.equals(prey[0])) Kit.knockup(e, 20);
                    else Kit.knockback(e, spot[0], 1.5 + size, 12);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance un appât qui s'accroche à un champion et le ralentit ; 2 s plus tard un requin surgit : %.0f à %.0f dégâts magiques selon la distance parcourue, et projection.", dmg(s), 1.5 * dmg(s));
        }
    }
}
