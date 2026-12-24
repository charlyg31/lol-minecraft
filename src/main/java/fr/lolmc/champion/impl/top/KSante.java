package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/** K'Sante, valeurs du wiki LoL. */
public final class KSante extends BaseChampion {

    // Passif Instinct intrépide : les sorts marquent, la prochaine attaque consomme la marque
    private final Stacks marks = new Stacks(1, 4000);

    // Grand jeu : bonus appliqués, à retirer une seule fois
    private boolean allOut = false;
    private long allOutUntil = 0;
    private double lostArmor = 0, lostMR = 0, allOutAS = 0;

    private boolean charging = false; // W en cours de charge

    public KSante() {
        super("ksante", "K'Sante", ChampionRole.TOP,
                new ChampionStats(625, 64, 0, 36, 30, 0.688, 0, 330, 1.5, 9.5));
        getStats().setGrowthStats(120, 3.5, 5.2, 2.1, 0.025, 1);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9.5, ResourceSystem.ResourceType.MANA, 320, 60, 7, 1);
    }

    /** Armure et RM bonus, sans la perte due à Grand jeu. */
    private double bonusResist() {
        return Math.max(0, getStats().getBonusArmor() + getStats().getBonusMagicResistValue() + lostArmor + lostMR);
    }
    private double bonusHp() { return Math.max(0, hpSystem.getMaxHP() - (stats.getFinalMaxHP() - stats.getBonusHP())); }
    private void hit(Player c, LivingEntity t, double dmg) { Kit.phys(c, t, dmg); marks.add(t); }

    private void startAllOut(Player c, int rank) {
        endAllOut();
        ChampionStats s = getStats();
        allOut = true;
        allOutUntil = System.currentTimeMillis() + 15_000;
        lostArmor = 0.85 * Math.max(0, s.getBonusArmor());
        lostMR = 0.85 * Math.max(0, s.getBonusMagicResistValue());
        allOutAS = Kit.at(rank, 0.40, 0.60, 0.80);
        s.addBonusArmor(-lostArmor); s.addBonusMR(-lostMR);
        s.addBonusAttackSpeed(allOutAS);
        s.addBonusArmorPenPercent(0.50); s.addBonusOmnivamp(0.20);
        hpSystem.setCurrentHP(Math.min(hpSystem.getCurrentHP(), 0.65 * hpSystem.getMaxHP()));
        getAbility(1).resetCooldown(c); getAbility(2).resetCooldown(c);
        Kit.ring(c.getLocation(), 1.5, Material.GOLD_BLOCK, 20);
        Kit.msg(c, "⚔ Grand jeu !", NamedTextColor.GOLD);
    }

    private void endAllOut() {
        if (!allOut) return;
        allOut = false;
        ChampionStats s = getStats();
        s.addBonusArmor(lostArmor); s.addBonusMR(lostMR);
        s.addBonusAttackSpeed(-allOutAS);
        s.addBonusArmorPenPercent(-0.50); s.addBonusOmnivamp(-0.20);
        lostArmor = lostMR = allOutAS = 0;
    }

    @Override public void onTick(Player self) {
        if (allOut && System.currentTimeMillis() >= allOutUntil) endAllOut();
    }
    @Override public void onDeath(Player self, Player killer) { endAllOut(); }

    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        return charging ? (allOut ? 0.30 : 0.75) : 1; // W : 25 % de réduction, 70 % pendant Grand jeu
    }

    /** Pas de coût en mana pendant Grand jeu. */
    abstract class Basic extends BaseAbility {
        Basic(String id, String name, Material icon, AbilitySlot slot, double[] cd, double range) {
            super(id, name, icon, slot, cd, range, 0, DamageType.PHYSICAL);
        }
        @Override public double getResourceCost() { return allOut ? 0 : super.getResourceCost(); }
    }

    class AA extends BasicAttackAbility {
        AA() { super("ksante", Material.NETHERITE_AXE, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (marks.consume(t) == 0) return;
            double pct = Kit.byLevel(c, 0.01, 0.02);
            if (allOut) pct += 0.01 + 0.01 * bonusResist() / 100;
            double d = pct * Kit.maxHp(t);
            if (Kit.isMinion(t)) d = Math.max(d, Kit.byLevel(c, 15, 100));
            else if (Kit.isMonster(t)) d = Math.min(d, Kit.byLevel(c, 20, 105));
            Kit.phys(c, t, 12 + d);
            Kit.impact(t, Material.GOLD_BLOCK);
        }
    }

    class Q extends Basic {
        private int hits = 0;
        private long hitsUntil = 0;
        Q() {
            super("q_ksante", "Coups de ntofo", Material.BLAZE_ROD, AbilitySlot.Q, new double[]{3.5}, 4.65);
            resourceCost = 20;
            previewLine(4.65, 1);
        }
        private double dmg() { return Kit.at(getLevel(), 70, 100, 130, 160, 190) + 0.40 * bonusResist(); }
        /** 3,5 s, réduit par les résistances bonus (120 au plus), pas par l'accélération. */
        @Override public double getCurrentCooldown(ChampionStats s) {
            return (3.5 - 0.0125 * Math.min(120, bonusResist())) * (allOut ? 0.67 : 1);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg();
            if (System.currentTimeMillis() > hitsUntil) hits = 0;
            boolean wave = hits >= 2;
            if (wave) hits = 0;
            Kit.later((int) Math.round(9 - 2 * Math.min(1, bonusResist() / 120)), () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND, 1f, wave ? 0.7f : 1.2f);
                if (wave) {
                    Location from = c.getLocation();
                    Kit.shotFrom(c, c.getEyeLocation(), Kit.facing(c), 9.3, 0.5, 18, true, Material.GOLD_BLOCK, null, e -> {
                        hit(c, e, dmg);
                        Kit.pull(e, from, 3, 8);
                        Kit.stun(e, 16);
                    }, null);
                    return;
                }
                Kit.beam(c.getEyeLocation().subtract(0, 0.8, 0), Kit.facing(c), 4.65, Material.GOLD_BLOCK, 6);
                var l = Kit.inLine(c, c.getLocation(), Kit.facing(c), 4.65, 0.5);
                for (var e : l) { hit(c, e, dmg); Kit.slow(e, 0.80, 10); }
                if (l.isEmpty()) return;
                hits = Math.min(2, hits + 1);
                hitsUntil = System.currentTimeMillis() + 6000;
                if (hits == 2) Kit.msg(c, "🌀 Onde de choc prête", NamedTextColor.GOLD);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Frappe en ligne : %.0f dégâts physiques et ralentissement de 80%% (0,5 s). Après 2 coups au but, le suivant lance une onde qui attire et étourdit.", dmg());
        }
    }

    class W extends Basic {
        private int age = 0;
        private BukkitTask task;
        W() {
            super("w_ksante", "Pour Nazumah !", Material.SHIELD, AbilitySlot.W, new double[]{14, 13, 12, 11, 10}, 4.5);
            resourceCost = 45;
            previewLine(4.5, 1.6);
        }
        private double flat() { return Kit.at(getLevel(), 45, 85, 125, 165, 205); }
        private double pct() { return 0.08 + 0.02 * bonusResist() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charging) {
                if (age < 8) { cancelCast(); return; } // charge minimale : 0,4 s
                if (task != null) task.cancel();
                release(c);
                return; // la recharge part ici
            }
            charging = true; age = 0;
            deferCooldown(); overrideCost(0);
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 0.7f);
            task = Kit.channel(c, 20, 1, true, i -> {
                age = i + 1;
                if (i % 5 == 0) Kit.ring(c.getLocation(), 1, Material.GOLD_BLOCK, 6);
            }, done -> {
                if (done) release(c); else { charging = false; clearCostOverride(); }
                triggerCooldown(c, s);
            });
        }
        private void release(Player c) {
            charging = false;
            clearCostOverride();
            double f = Math.max(0, Math.min(1, (age - 8) / 10.0));
            boolean out = allOut;
            double flat = flat(), pct = pct();
            double cap = Kit.at(getLevel(), 180, 260, 340, 420, 500);
            Vector dir = Kit.facing(c);
            double speed = Kit.at(getLevel(), 13, 15, 18, 18, 18) * (out ? 1.2 : 1);
            Kit.dashThrough(c, dir, 2.5 + 2 * f, speed, 0.8, e -> {
                double d = flat + pct * Kit.maxHp(e);
                if (Kit.isMonster(e)) d = Math.min(d, cap);
                hit(c, e, d);
                if (out) Kit.pure(c, e, d * (0.10 + 0.65 * f));
                else { Kit.push(e, dir, 2, speed, null); Kit.stun(e, (int) (10 + 25 * f)); }
                return false;
            }, null);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ATTACK, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se protège (jusqu'à 1 s, relancer pour partir) puis charge : %.0f + %.1f%% des PV max en dégâts physiques, repousse et étourdit 0,5 à 1,75 s. Grand jeu : dégâts bruts bonus au lieu du contrôle.",
                    flat(), pct() * 100);
        }
    }

    class E extends Basic {
        E() {
            super("e_ksante", "Jeu de jambes", Material.LEATHER_BOOTS, AbilitySlot.E, new double[]{10, 9.5, 9, 8.5, 8}, 5.5);
            resourceCosts = new double[]{45, 50, 55, 60, 65};
        }
        private double shield() { return Kit.at(getLevel(), 70, 112.5, 155, 197.5, 240) + 0.135 * bonusHp(); }
        @Override public double getCurrentCooldown(ChampionStats s) { return super.getCurrentCooldown(s) * (allOut ? 0.5 : 1); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double v = shield();
            double speed = (allOut ? 14 : 5) + s.getFinalMovementSpeed() / 100;
            Player ally = Kit.aimedAlly(c, 6.15);
            Kit.shield(c, c, v, 40);
            if (ally != null) {
                Kit.shield(c, ally, v, 40);
                Kit.dashTo(c, ally, speed + 6, null);
            } else Kit.dashForward(c, 2.5, speed, null);
            Kit.sound(c, Sound.ENTITY_BREEZE_JUMP, 0.8f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée et bouclier de %.0f (2 s). Vers un allié : portée plus longue et l'allié reçoit aussi le bouclier.", shield());
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_ksante", "Grand jeu", Material.NETHERITE_CHESTPLATE, AbilitySlot.R,
                    new double[]{120, 100, 80}, 3.65, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg() { return Kit.at(getLevel(), 80, 115, 150); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player e = Kit.aimedChampion(c, 3.65);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            double dmg = dmg(), slam = dmg + 0.05 * bonusHp();
            int rank = getLevel();
            Kit.root(e, 10);
            Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 0.6f);
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                if (Kit.alive(e) && e.getWorld().equals(c.getWorld()) && Kit.isEnemy(c, e)) {
                    Vector dir = Kit.toward(c.getLocation(), e.getLocation());
                    hit(c, e, dmg);
                    boolean immune = LolPlugin.getInstance().getCCManager().isCcImmune(e);
                    Location over = immune || !Kit.wallAhead(e.getLocation(), dir, 3.5) ? null : beyondWall(e.getLocation(), dir);
                    if (over != null) { // projeté à travers le mur
                        Kit.blinkTo(e, over);
                        Kit.blinkTo(c, over.clone().subtract(dir.clone().multiply(0.4)));
                        hit(c, e, slam);
                        Kit.stun(e, 15);
                        Kit.burst(over, Material.GOLD_BLOCK, 2);
                    } else {
                        Kit.push(e, dir, 3, 20, blocked -> { if (Kit.alive(e)) Kit.stun(e, 6); });
                        Kit.dash(c, e.getLocation().add(dir.clone().multiply(1.75)), 24, null);
                    }
                }
                startAllOut(c, rank);
            });
        }
        /** Premier emplacement libre derrière le mur, au plus à 7 blocs (null si le mur est trop épais). */
        private Location beyondWall(Location from, Vector dir) {
            boolean wall = false;
            for (double x = 0.5; x <= 7; x += 0.5) {
                Location l = from.clone().add(dir.clone().multiply(x));
                if (!Kit.free(l)) wall = true;
                else if (wall && l.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) return l.add(dir.clone().multiply(0.4));
            }
            return null;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projette un champion : %.0f dégâts physiques, doublés (+ PV bonus) s'il traverse un mur. Puis 15 s de Grand jeu : 65%% des PV max au plus, résistances réduites, +%.0f%% de vitesse d'attaque, 50%% de pénétration, 20%% d'omnivampirisme.",
                    dmg(), Kit.at(getLevel(), 40, 60, 80));
        }
    }
}
