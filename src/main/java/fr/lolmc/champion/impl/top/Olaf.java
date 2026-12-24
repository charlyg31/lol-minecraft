package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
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
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Olaf, valeurs du wiki LoL. */
public final class Olaf extends BaseChampion {

    // Passif Rage du berzerker : vitesse d'attaque et vol de vie selon les PV manquants
    private double rageAS = 0, rageLS = 0;
    // Ragnarok
    private long ragnarokUntil = 0;
    private double ragnarokAD = 0, passiveResist = 0;
    private BukkitTask ragnarok;
    private final Map<UUID, Long> sundered = new HashMap<>(); // armure déjà réduite par la hache

    public Olaf() {
        super("olaf", "Olaf", ChampionRole.TOP,
                new ChampionStats(645, 68, 0, 35, 32, 0.72, 0, 350, 1.25, 6.5));
        getStats().setGrowthStats(119, 4.7, 4.2, 2.05, 0.027, 0.6);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 316, 50, 7.5, 0.6);
    }

    @Override public void onTick(Player c) {
        double k = Math.min(1, (1 - Kit.hpRatio(c)) / 0.70); // maximum sous 30 % des PV
        double as = k * Kit.byLevel(c, 0.50, 1.00), ls = k * Kit.byLevel(c, 0.08, 0.25);
        getStats().addBonusAttackSpeed(as - rageAS); rageAS = as;
        getStats().addBonusLifeSteal(ls - rageLS); rageLS = ls;
    }

    @Override public void onAbilityRanksChanged() {
        int r = getLevelSystem().getAbilityRank(4);
        double v = r <= 0 ? 0 : Kit.at(r, 10, 15, 20);
        getStats().addBonusArmor(v - passiveResist);
        getStats().addBonusMR(v - passiveResist);
        passiveResist = v;
    }

    private boolean raging() { return ragnarok != null; }
    /** Frapper un champion ramène la durée restante de Ragnarok à 2,5 s au moins. */
    private void extendRagnarok(LivingEntity t) {
        if (raging() && Kit.isChampion(t)) ragnarokUntil = Math.max(ragnarokUntil, System.currentTimeMillis() + 2500);
    }

    private void endRagnarok(Player c) {
        if (ragnarok == null) return;
        ragnarok.cancel(); ragnarok = null;
        getStats().addBonusAD(-ragnarokAD); ragnarokAD = 0;
        if (c.isOnline()) Kit.msg(c, "Ragnarok prend fin", NamedTextColor.GRAY);
    }

    @Override public void onDeath(Player c, Player killer) { endRagnarok(c); }

    class AA extends BasicAttackAbility {
        AA() { super("olaf", Material.IRON_AXE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            getAbility(3).reduceCooldown(c, Kit.isMonster(t) ? 2 : 1);
            extendRagnarok(t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_olaf", "Déchireuse", Material.DIAMOND_AXE, AbilitySlot.Q,
                    new double[]{9, 9, 9, 9, 9}, 10, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(10, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 120, 170, 220, 270) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), monster = Kit.at(getLevel(), 20, 45, 70, 95, 120);
            long castAt = System.currentTimeMillis();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location land = Kit.ground(c, 10), from = c.getEyeLocation();
                if (Kit.flatDistance(from, land) < 4.25) land = c.getLocation().add(Kit.facing(c).multiply(4.25));
                Location at = land;
                Vector dir = at.clone().add(0, 0.6, 0).toVector().subtract(from.toVector());
                double k = Math.min(1, Kit.flatDistance(from, at) / 10); // lancer long : ralentit plus fort et plus longtemps
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.7f);
                Kit.shotFrom(c, from, dir, dir.length(), 0.9, 16, true, Material.DIAMOND_AXE, null, e -> {
                    Kit.phys(c, e, dmg + (Kit.isMonster(e) ? monster : 0));
                    Kit.slow(e, 0.30 + 0.20 * k, (int) (20 + 40 * k));
                    long now = System.currentTimeMillis();
                    if (Kit.isChampion(e) && sundered.getOrDefault(e.getUniqueId(), 0L) <= now) {
                        sundered.put(e.getUniqueId(), now + 4000);
                        Kit.shredArmor(e, 0.20, 80);
                    }
                }, (hits, end) -> dropAxe(c, s, Kit.flatDistance(end, at) < 1.5 ? at : end, castAt));
            });
        }
        /** La hache reste au sol pendant la recharge ; la ramasser la réduit fortement. */
        private void dropAxe(Player c, ChampionStats s, Location at, long castAt) {
            double cd = getCurrentCooldown(s);
            BlockDisplay axe = Kit.display(at, Material.IRON_BLOCK, 0.6f, 0.5f);
            BukkitTask[] task = new BukkitTask[1];
            int times = (int) Math.max(1, (cd * 1000 - (System.currentTimeMillis() - castAt)) / 100);
            task[0] = Kit.repeat(2, 2, times, i -> {
                boolean pick = Kit.alive(c) && Kit.hasChampion(c) && c.getWorld().equals(at.getWorld())
                        && c.getLocation().distance(at) <= 1.6;
                if (pick) {
                    double elapsed = (System.currentTimeMillis() - castAt) / 1000.0;
                    double left = 2.5 * Math.max(0, 1 - elapsed / cd);
                    double now = getRemainingCooldown(c);
                    if (now > left) reduceCooldown(c, now - left);
                    Kit.sound(c, Sound.ENTITY_ITEM_PICKUP, 1f, 0.7f);
                    Kit.msg(c, "🪓 Hache récupérée !", NamedTextColor.GREEN);
                }
                if (i == times - 1 || pick || !Kit.hasChampion(c)) { axe.remove(); task[0].cancel(); }
                else if (i % 10 == 0) Kit.ring(at, 1, Material.LIGHT_BLUE_STAINED_GLASS, 20);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance sa hache : %.0f dégâts physiques, ralentissement de 30 à 50%% et -20%% d'armure aux champions (4 s). "
                    + "Ramasser la hache réduit la recharge.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_olaf", "Force décuplée", Material.BLAZE_POWDER, AbilitySlot.W,
                    new double[]{16, 15, 14, 13, 12}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 50;
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 10, 40, 70, 100, 130); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.attackSpeed(c, Kit.at(getLevel(), 0.40, 0.50, 0.60, 0.70, 0.80), 100);
            Kit.shield(c, c, shield(s) + 0.175 * Math.min(Kit.missingHp(c), 0.70 * Kit.maxHp(c)), 50);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.burst(c.getLocation(), Material.ORANGE_STAINED_GLASS, 1.2);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 0.8f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("+%.0f%% de vitesse d'attaque (5 s) et bouclier de %.0f + 17,5%% des PV manquants (2,5 s).",
                    Kit.at(getLevel(), 40, 50, 60, 70, 80), shield(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_olaf", "Frappe sauvage", Material.NETHERITE_AXE, AbilitySlot.E,
                    new double[]{11, 10, 9, 8, 7}, 3.9, 0, DamageType.TRUE);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 115, 160, 205, 250) + 0.50 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = t != null && c.getLocation().distance(t.getLocation()) <= 3.9 ? t : Kit.aimed(c, 3.9);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible à portée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s), cost = dmg * 0.40;
            var hp = getHPSystem();
            hp.setCurrentHP(Math.max(1, hp.getCurrentHP() - cost)); // coûte des PV sans pouvoir le tuer
            Kit.pure(c, target, dmg);
            if (!Kit.alive(target) || Kit.hp(target) <= 0) Kit.heal(c, c, cost);
            extendRagnarok(target);
            Kit.impact(target, Material.REDSTONE_BLOCK);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts bruts. Coûte %.0f PV, rendus si la cible meurt. Les attaques réduisent la recharge.", dmg(s), dmg(s) * 0.4);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_olaf", "Ragnarok", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{100, 90, 80}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double ad(ChampionStats s) { return Kit.at(getLevel(), 10, 20, 30) + 0.25 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endRagnarok(c);
            Kit.cleanse(c);
            ragnarokAD = ad(s);
            s.addBonusAD(ragnarokAD);
            ragnarokUntil = System.currentTimeMillis() + 3000;
            double ms = Kit.at(getLevel(), 0.20, 0.45, 0.70);
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8f, 1.2f);
            ragnarok = Kit.repeat(0, 1, 2400, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || System.currentTimeMillis() >= ragnarokUntil || i == 2399) { endRagnarok(c); return; }
                Kit.ccImmune(c, 2);
                if (i < 20 && i % 5 == 0 && facingChampion(c)) Kit.speed(c, ms, 5);
                if (i % 10 == 0) Kit.ring(c.getLocation(), 0.9, Material.RED_STAINED_GLASS, 11);
            });
        }
        private boolean facingChampion(Player c) {
            Vector f = Kit.facing(c);
            for (Player e : Kit.enemyChampions(c, c.getLocation(), 20))
                if (Kit.toward(c.getLocation(), e.getLocation()).dot(f) > 0.5) return true;
            return false;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : +%.0f armure et RM. Actif (3 s) : retire les contrôles et y devient insensible, +%.0f AD, plus rapide vers "
                    + "les champions. Attaques et Frappe sauvage sur un champion prolongent l'effet.", Kit.at(getLevel(), 10, 15, 20), ad(s));
        }
    }
}
