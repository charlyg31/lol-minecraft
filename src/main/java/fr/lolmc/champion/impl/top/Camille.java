package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import fr.lolmc.util.MobCombat;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Camille, valeurs du wiki LoL. */
public final class Camille extends BaseChampion {

    private static final double REACH = 2.55; // 125 unités, bord à bord

    private long shieldReadyAt = 0;     // Protection modulable
    private Player prisoner;            // cible de l'Ultimatum Hextech
    private double prisonerPct;

    public Camille() {
        super("camille", "Camille", ChampionRole.TOP,
                new ChampionStats(650, 68, 0, 35, 32, 0.644, 0, 340, 6.5, 8.5));
        getStats().setGrowthStats(99, 3.8, 4.5, 2.05, 0.025, 0.8);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 375, 52, 8.15, 0.75);
    }

    /** Dégâts d'attaque de base (vol de vie compris), pas de sort. */
    private static void strike(Player c, LivingEntity t, double amount, DamageUtil.Type type) {
        if (t instanceof Player p) DamageUtil.damage(c, p, amount, false, type);
        else MobCombat.damage(c, t, amount, type);
    }

    class AA extends BasicAttackAbility {
        AA() { super("camille", Material.IRON_SWORD, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (t.equals(prisoner)) Kit.magic(c, t, Kit.hp(t) * prisonerPct);
            if (!(t instanceof Player p) || !Kit.isChampion(p) || System.currentTimeMillis() < shieldReadyAt) return;
            // La recharge ne commence qu'à la fin du bouclier (2 s)
            shieldReadyAt = System.currentTimeMillis() + 2000
                    + (long) (1000 * Kit.byStep(c, new int[]{7, 13}, 14, 11, 8));
            double v = s.getFinalMaxHP() * Kit.byStep(c, new int[]{7, 13}, 0.10, 0.15, 0.20);
            ChampionStats es = Kit.stats(p);
            if (es.getFinalAP() > es.getBonusAD()) Kit.buff(40, () -> s.addMagicShield(v), () -> s.addMagicShield(-v));
            else Kit.shield(c, c, v, 40);
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.6f, 1.8f);
        }
    }

    class Q extends BaseAbility {
        private int stage = 0;      // 0 : prêt, 1 : premier coup armé, 2 : relance possible
        private int token = 0;
        private long chargedAt = 0;
        private final Recast recast = new Recast();
        Q() {
            super("q_camille", "Protocole de précision", Material.GOLDEN_SWORD, AbilitySlot.Q,
                    new double[]{9, 8, 7, 6, 5}, 0, 0, DamageType.MIXED);
            resourceCost = 25;
        }
        private double bonus(ChampionStats s) { return Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40) * s.getFinalAD(); }
        private void arm(Player c, ChampionStats s, boolean second, boolean charged) {
            int id = ++token;
            double ms = Kit.at(getLevel(), 0.25, 0.30, 0.35, 0.40, 0.45);
            setAutoAttackRange(REACH + 0.5);
            EmpoweredAttack.arm(c, 3500, (a, t, normal) -> {
                setAutoAttackRange(REACH);
                double total = s.getFinalAD() + bonus(s) * (charged ? 2 : 1); // jamais critique
                double pure = charged ? total * Kit.byLevel(c, 0.40, 1.0) : 0;
                if (pure > 0) strike(a, t, pure, DamageUtil.Type.TRUE);
                if (total - pure > 0.5 && Kit.alive(t)) strike(a, t, total - pure, DamageUtil.Type.PHYSICAL);
                Kit.speed(c, ms, 20);
                Kit.impact(t, charged ? Material.YELLOW_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, charged ? 0.6f : 1.3f);
                if (!second && stage == 1) {
                    stage = 2;
                    chargedAt = System.currentTimeMillis() + 1500;
                    recast.open(75, () -> finish(c, s));
                    Kit.later(30, () -> { if (stage == 2 && Kit.alive(c)) Kit.msg(c, "⚡ Protocole de précision chargé !", NamedTextColor.GOLD); });
                }
                return true;
            });
            Kit.later(71, () -> {
                if (token != id) return;
                setAutoAttackRange(REACH);
                if (stage == 1) finish(c, s); // premier coup jamais porté
            });
        }
        private void finish(Player c, ChampionStats s) { stage = 0; clearCostOverride(); triggerCooldown(c, s); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            long now = System.currentTimeMillis();
            if (stage == 1 || stage == 2 && now < chargedAt - 1250) { cancelCast(); return; }
            if (stage == 2) {
                recast.close();
                stage = 0;
                clearCostOverride();
                arm(c, s, true, now >= chargedAt);
                return;
            }
            stage = 1;
            deferCooldown(); overrideCost(0);
            arm(c, s, false, false);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque : +%.0f dégâts et vitesse de déplacement. Relance ensuite ; après 1,5 s, le bonus est doublé (+%.0f) et une partie des dégâts devient brute.",
                    bonus(s), bonus(s) * 2);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_camille", "Balayage tactique", Material.IRON_HOE, AbilitySlot.W,
                    new double[]{12, 11.5, 11, 10.5, 10}, 6.5, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 85, 110, 135, 160) + 0.60 * s.getBonusAD(); }
        private double pct(ChampionStats s) { return Kit.at(getLevel(), 0.07, 0.075, 0.08, 0.085, 0.09) + 0.00025 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), pct = pct(s);
            Kit.disarm(c, 22);
            Kit.later(16, () -> {
                if (!Kit.alive(c)) return;
                for (var e : Kit.cone(c, 6.5, 70)) {
                    double k = Kit.isMonster(e) && !Kit.isEpic(e) ? 0.5 : 1;
                    boolean outer = Kit.flatDistance(c.getLocation(), e.getLocation()) > 3.25;
                    Kit.phys(c, e, dmg * k);
                    if (!outer || !Kit.alive(e)) continue;
                    double extra = Kit.maxHp(e) * pct * k, before = Kit.hp(e);
                    if (Kit.isMonster(e)) extra = Math.min(300, extra);
                    Kit.phys(c, e, extra);
                    Kit.slowDecaying(e, 0.80, 40);
                    if (Kit.isChampion(e)) Kit.heal(c, c, Math.max(0, before - Kit.hp(e)));
                }
                Vector f = Kit.facing(c);
                for (int a = -30; a <= 30; a += 15)
                    Kit.beam(c.getLocation().add(0, 0.8, 0).add(f.clone().rotateAroundY(Math.toRadians(a)).multiply(3.25)),
                            f.clone().rotateAroundY(Math.toRadians(a)), 3.25, Material.LIGHT_BLUE_STAINED_GLASS, 6);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Balayage en cône : %.0f dégâts physiques. Moitié extérieure : +%.1f%% des PV max, ralentit de 80%% et soigne Camille d'autant contre les champions.",
                    dmg(s), pct(s) * 100);
        }
    }

    class E extends BaseAbility {
        private int stage = 0; // 1 : grappin en vol, 2 : accrochée au mur
        private final Recast recast = new Recast();
        E() {
            super("e_camille", "Grappin", Material.TRIPWIRE_HOOK, AbilitySlot.E,
                    new double[]{16, 15, 14, 13, 12}, 8, 0, DamageType.PHYSICAL);
            resourceCost = 70;
            previewLine(8, 1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.75 * s.getBonusAD(); }
        private void finish(Player c, ChampionStats s) {
            if (stage == 0) return;
            stage = 0; recast.close(); clearCostOverride(); triggerCooldown(c, s);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (stage == 1) { cancelCast(); return; }
            if (stage == 2) { dive(c, s); return; }
            Vector dir = Kit.facing(c);
            double d = 0;
            while (d <= 8 && !Kit.wallAhead(c.getLocation(), dir, d)) d += 0.5;
            if (d > 8) { cancelCast(); Kit.msg(c, "Aucun mur à portée", NamedTextColor.GRAY); return; }
            stage = 1;
            deferCooldown(); overrideCost(0);
            Kit.beam(c.getEyeLocation(), dir, d, Material.IRON_BARS, 8);
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.4f);
            Kit.dash(c, c.getLocation().add(dir.multiply(d)), 14, () -> {
                if (stage != 1) return;
                if (Kit.immobilized(c)) { finish(c, s); return; } // grappin interrompu
                stage = 2;
                recast.open(20, () -> finish(c, s));
                Location at = c.getLocation().clone();
                Kit.repeat(0, 1, 20, i -> {
                    if (stage != 2 || !Kit.alive(c)) return;
                    Location l = at.clone(); l.setYaw(c.getLocation().getYaw()); l.setPitch(c.getLocation().getPitch());
                    c.teleport(l);
                });
            });
            Kit.later(35, () -> { if (stage == 1) finish(c, s); });
        }
        private void dive(Player c, ChampionStats s) {
            double dmg = dmg(s), as = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            Player target = Kit.aimedChampion(c, 8.65); // portée doublée vers un champion
            recast.close(); stage = 0; clearCostOverride(); // la recharge part ici
            Vector dir = target != null ? Kit.toward(c.getLocation(), target.getLocation()) : Kit.facing(c);
            Kit.dashThrough(c, dir, target != null ? 8 : 4, 10.5 + s.getFinalMovementSpeed() / 100, 1.0, Kit::isChampion, () -> {
                boolean champ = false;
                for (var e : Kit.enemies(c, c.getLocation(), 1.95)) {
                    Kit.phys(c, e, dmg);
                    if (Kit.isChampion(e)) { champ = true; Kit.stun(e, 15); }
                }
                Kit.burst(c.getLocation(), Material.LIGHT_BLUE_STAINED_GLASS, 1.3);
                if (champ) Kit.attackSpeed(c, as, 100);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se tire vers un mur visé et s'y accroche 1 s. Relance : plongeon, %.0f dégâts physiques, étourdit les champions 0,75 s et donne de la vitesse d'attaque (5 s). Portée doublée vers un champion.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_camille", "Ultimatum Hextech", Material.IRON_BARS, AbilitySlot.R,
                    new double[]{140, 115, 90}, 5.4, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player target = Kit.aimedChampion(c, 5.4);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            int ticks = (int) Kit.at(getLevel(), 50, 65, 80);
            double pct = Kit.at(getLevel(), 0.04, 0.06, 0.08);
            Kit.untargetable(c, 12);
            Kit.reveal(c, target, ticks + 10);
            Kit.silence(target, 1); // interrompt les canalisations
            Kit.dashTo(c, target, 16, () -> {
                Location center = target.getLocation().clone();
                prisoner = target; prisonerPct = pct;
                for (var e : Kit.enemies(c, center, 4.25)) if (!e.equals(target)) Kit.knockback(e, center, 3, 10);
                Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 1f, 0.7f);
                int[] outside = {0};
                Kit.repeat(0, 1, ticks, i -> {
                    if (prisoner != target) return;
                    if (!Kit.alive(target) || !Kit.alive(c) || !target.getWorld().equals(center.getWorld())
                            || (outside[0] = Kit.flatDistance(c.getLocation(), center) > 4.6 ? outside[0] + 1 : 0) > 20) {
                        prisoner = null; return;
                    }
                    if (i % 10 == 0) Kit.ring(center, 4.25, Material.LIGHT_BLUE_STAINED_GLASS, 12);
                    double d = Kit.flatDistance(target.getLocation(), center);
                    if (d <= 4.25 || d > 20) return;
                    Location in = center.clone().add(Kit.toward(center, target.getLocation()).multiply(3.9));
                    in.setY(target.getLocation().getY());
                    in.setYaw(target.getLocation().getYaw()); in.setPitch(target.getLocation().getPitch());
                    target.teleport(Kit.free(in) ? in : center.clone());
                });
                Kit.later(ticks + 1, () -> { if (prisoner == target) prisoner = null; });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur un champion et l'enferme dans une zone pendant %.2f s ; les autres ennemis sont repoussés. Les attaques contre lui infligent en plus %.0f%% de ses PV actuels (magiques).",
                    Kit.at(getLevel(), 2.5, 3.25, 4), Kit.at(getLevel(), 4, 6, 8));
        }
    }

    @Override public void onDeath(Player self, Player killer) { prisoner = null; }
}
