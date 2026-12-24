package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Milio, valeurs du wiki LoL. */
public final class Milio extends BaseChampion {

    private long firedUpUntil = 0; // passif sur Milio lui-même
    private long busyUntil = 0;    // aucun autre sort juste après Q ou R

    public Milio() {
        super("milio", "Milio", ChampionRole.SUPPORT,
                new ChampionStats(560, 48, 0, 26, 30, 0.625, 0, 330, 5.25, 5));
        getStats().setGrowthStats(88, 3.2, 4.6, 1.3, 0.03, 0.5);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("milio", Material.BLAZE_POWDER, 6.55, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5, ResourceSystem.ResourceType.MANA, 365, 43, 11.5, 0.4);
    }

    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (slot >= 1 && System.currentTimeMillis() < busyUntil) return;
        super.tryUseAbility(c, slot, target);
    }

    // ── Passif Tout feu tout flamme : la prochaine attaque de l'allié touché brûle sa cible ──

    private void fireUp(Player c, Player ally) {
        if (ally.equals(c)) firedUpUntil = System.currentTimeMillis() + 4000;
        else if (!EmpoweredAttack.isArmed(ally.getUniqueId())) // ne remplace pas une attaque renforcée de l'allié
            EmpoweredAttack.arm(ally, 4000, (a, t, normal) -> { burn(c, a, t); return false; });
        Kit.ring(ally.getLocation(), 0.8, Material.ORANGE_STAINED_GLASS, 12);
    }
    private void burn(Player c, Player ally, LivingEntity t) {
        if (!Kit.hasChampion(c) || !Kit.hasChampion(ally)) return;
        Kit.magic(c, t, Kit.byStep(c, new int[]{7, 13}, 0.07, 0.11, 0.15) * Kit.stats(ally).getFinalAD());
        Kit.dot(c, t, Kit.byLevel(c, 10, 50) + 0.20 * getStats().getFinalAP(), 6, 5, DmgType.MAGICAL);
        Kit.impact(t, Material.ORANGE_STAINED_GLASS);
    }
    @Override public void onDamageDealt(Player self, LivingEntity t, double dealt, boolean ability) {
        if (System.currentTimeMillis() >= firedUpUntil) return;
        firedUpUntil = 0;
        burn(self, self, t);
    }
    @Override public void onDeath(Player self, Player killer) { firedUpUntil = 0; }

    class Q extends BaseAbility {
        Q() {
            super("q_milio", "Ultra méga boule de feu", Material.FIRE_CHARGE, AbilitySlot.Q,
                    new double[]{10, 10, 10, 10, 10}, 12, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(12, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 140, 200, 260, 320) + 1.20 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), cost = getResourceCost();
            double slow = Math.min(0.99, Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60) + 0.05 * s.getFinalAP() / 100);
            busyUntil = System.currentTimeMillis() + 250;
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation();
                Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 1f, 1.2f);
                Kit.shot(c, 12, 0.6, 12, false, Material.FIRE_CHARGE, null, (hits, at) -> {
                    LivingEntity first = hits.isEmpty() ? null : hits.get(0);
                    boolean small = first == null || Kit.isChampion(first);
                    if (first != null) {
                        Kit.push(first, Kit.toward(from, first.getLocation()), small ? 1.5 : 2.5, 10, null);
                        Kit.stun(first, 20);
                    }
                    // Le ballon rebondit puis explose là où la cible a été repoussée
                    Kit.later(12, () -> {
                        if (!c.isOnline() || !Kit.hasChampion(c)) return;
                        Location end = Kit.alive(first) ? first.getLocation() : at;
                        double radius = small ? 2.5 : 2.75;
                        boolean champ = false;
                        for (var e : Kit.enemies(c, end, radius)) {
                            champ |= Kit.isChampion(e);
                            Kit.magic(c, e, dmg);
                            Kit.slow(e, slow, 30);
                        }
                        if (champ) Kit.resource(c, cost * 0.5);
                        Kit.burst(end, Material.ORANGE_STAINED_GLASS, radius);
                        c.getWorld().playSound(end, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.5f);
                    });
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ballon de feu : repousse et étourdit le premier ennemi 1 s, puis explose : %.0f dégâts magiques et ralentissement de %.0f%% (1,5 s). Rend la moitié du mana sur un champion.",
                    dmg(s), Kit.at(getLevel(), 40, 45, 50, 55, 60) + 0.05 * s.getFinalAP());
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private Player followed;
        private long lastMove;
        private Location at;
        // Portée ajoutée : {portée d'origine, portée posée}
        private final Map<Player, double[]> ranged = new HashMap<>();
        W() {
            super("w_milio", "Feu de camp", Material.CAMPFIRE, AbilitySlot.W,
                    new double[]{29, 27, 25, 23, 21}, 6.5, 4.15, DamageType.MAGICAL);
            resourceCosts = new double[]{90, 100, 110, 120, 130};
            previewCircle(6.5, 4.15);
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 70, 90, 110, 130, 150) + 0.15 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (System.currentTimeMillis() - lastMove < 500) { cancelCast(); return; }
                Player ally = Kit.aimedAllyOrSelf(c, 30);
                deferCooldown();
                followed = ally; lastMove = System.currentTimeMillis();
                Kit.msg(c, "🔥 Le feu suit " + ally.getName(), NamedTextColor.GOLD);
                return;
            }
            Player aimed = Kit.aimedAlly(c, 7.15);
            at = aimed != null ? aimed.getLocation() : Kit.ground(c, 6.5);
            followed = aimed;
            for (Player a : Kit.allies(c, at, 4.15, true))
                if (followed == null || aimed == null && a.getLocation().distance(at) < followed.getLocation().distance(at)) followed = a;
            lastMove = System.currentTimeMillis();
            deferCooldown(); overrideCost(0);
            recast.open(124, () -> end(c, s));
            double tick = heal(s) / 24, bonus = Kit.at(getLevel(), 0.10, 0.125, 0.15, 0.175, 0.20);
            BlockDisplay fire = Kit.display(at, Material.CAMPFIRE, 0.9f, 0.9f);
            Kit.repeat(0, 5, 25, i -> {
                if (i >= 24 || !c.isOnline() || !Kit.hasChampion(c)) {
                    fire.remove();
                    for (Player p : new ArrayList<>(ranged.keySet())) dropRange(p);
                    return;
                }
                if (Kit.alive(followed) && followed.getWorld().equals(at.getWorld())) {
                    double d = Kit.flatDistance(at, followed.getLocation());
                    if (d > 1.5) at = d > 6 ? followed.getLocation() // déplacé par une relance : arrive vite
                            : at.clone().add(Kit.toward(at, followed.getLocation()).multiply(Math.min(1.6, d - 1.2)));
                    at.setY(followed.getLocation().getY());
                }
                Location shown = at.clone(); shown.setYaw(0); shown.setPitch(0);
                fire.teleport(shown);
                if (i % 2 == 0) Kit.ring(at, 4.15, Material.ORANGE_STAINED_GLASS, 12);
                List<Player> in = Kit.allies(c, at, 4.15, true);
                for (Player p : new ArrayList<>(ranged.keySet())) if (!in.contains(p)) dropRange(p);
                for (Player p : in) {
                    Kit.heal(c, p, tick);
                    if (i % 12 == 0) fireUp(c, p);
                    if (ranged.containsKey(p)) continue;
                    BaseChampion ch = Kit.champ(p);
                    double r = ch.getAutoAttackRange(), v = r + (r - 1.3) * bonus;
                    ranged.put(p, new double[]{r, v});
                    ch.setAutoAttackRange(v);
                }
            });
            Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 1f);
        }
        private void dropRange(Player p) {
            double[] r = ranged.remove(p);
            if (r == null || !Kit.hasChampion(p)) return;
            BaseChampion ch = Kit.champ(p);
            double left = ch.getAutoAttackRange() - (r[1] - r[0]);
            if (left >= r[0] - 1e-6) ch.setAutoAttackRange(left); // sinon le champion a déjà réglé sa portée lui-même
        }
        private void end(Player c, ChampionStats s) {
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, 6); // la recharge compte depuis le lancer
            refreshSlot(c, 2);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Feu de 6 s qui suit un allié : rend %.0f PV au total et donne +%.0f%% de portée d'attaque autour de lui. Relance : il rejoint l'allié visé.",
                    heal(s), 100 * Kit.at(getLevel(), 0.10, 0.125, 0.15, 0.175, 0.20));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_milio", "Chaud devant !", Material.ORANGE_WOOL, AbilitySlot.E,
                    new double[]{17, 16, 15, 14, 13}, 6.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
            maxCharges = 2; chargeLockout = 0.5;
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 45, 75, 105, 135, 165) + 0.45 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAllyOrSelf(c, 7.15);
            Kit.shield(c, ally, shield(s), 50);
            Kit.speed(ally, Kit.at(getLevel(), 0.12, 0.14, 0.16, 0.18, 0.20), 50);
            fireUp(c, ally);
            Kit.sound(c, Sound.BLOCK_FIRE_AMBIENT, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Allié visé ou soi-même : bouclier de %.0f et +%.0f%% de vitesse (2,5 s). 2 charges, cumulables.",
                    shield(s), 100 * Kit.at(getLevel(), 0.12, 0.14, 0.16, 0.18, 0.20));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_milio", "Flammes vitales", Material.SOUL_CAMPFIRE, AbilitySlot.R,
                    new double[]{160, 145, 130}, 0, 7, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double heal = heal(s);
            busyUntil = System.currentTimeMillis() + 750;
            for (Player a : Kit.allies(c, c.getLocation(), 7, true)) {
                Kit.cleanse(a);
                Kit.heal(c, a, heal);
                ChampionStats as = Kit.stats(a);
                Kit.buff(60, () -> as.addTenacity(0.65), () -> as.addTenacity(-0.65));
                fireUp(c, a);
            }
            Kit.ring(c.getLocation(), 7, Material.ORANGE_STAINED_GLASS, 20);
            Kit.sound(c, Sound.ITEM_TOTEM_USE, 0.7f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rend %.0f PV à Milio et aux alliés proches, retire leurs contrôles et donne 65%% de ténacité (3 s).", heal(s));
        }
    }
}
