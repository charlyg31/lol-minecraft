package fr.lolmc.champion.impl.top;

import java.util.List;
import java.util.ArrayList;
import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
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
    private final List<Display> aura = new ArrayList<>(); // cercle doré de Grand jeu

    /** Un ntofo géant couché vers l'avant : manche noir, tranchants d'or, 4,65 blocs de long. */
    private static List<Part> ntofo() {
        return List.of(new Part(Material.POLISHED_BLACKSTONE, 0, 0, 2.6, 0.5, 0.3, 3.8),
                new Part(Material.GOLD_BLOCK, 0.32, 0, 2.7, 0.14, 0.4, 3.5), new Part(Material.GOLD_BLOCK, -0.32, 0, 2.7, 0.14, 0.4, 3.5),
                new Part(Material.RAW_GOLD_BLOCK, 0, 0, 4.4, 0.9, 0.45, 0.5), new Part(Material.GOLD_BLOCK, 0, 0, 0.75, 0.7, 0.4, 0.25),
                new Part(Material.DARK_OAK_PLANKS, 0, 0.3, 1.2, 0.16, 0.6, 0.16));
    }
    private static double yaw(Vector dir) { return Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())); }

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
        // Les ntofos volent en éclats, l'or reste autour de lui
        Fx.pillar(c.getLocation(), 1.3, 7, Material.YELLOW_STAINED_GLASS, 16);
        Fx.explode(c.getLocation(), 2, Material.ORANGE_STAINED_GLASS, Material.RAW_GOLD_BLOCK);
        aura.addAll(Fx.ringOn(c, 0.9, Material.GOLD_BLOCK, 300));
        Kit.sound(c, Sound.ITEM_SHIELD_BREAK, 1f, 0.6f);
        Kit.msg(c, "⚔ Grand jeu !", NamedTextColor.GOLD);
    }

    private void endAllOut() {
        if (!allOut) return;
        allOut = false;
        Fx.clear(aura);
        ChampionStats s = getStats();
        s.addBonusArmor(lostArmor); s.addBonusMR(lostMR);
        s.addBonusAttackSpeed(-allOutAS);
        s.addBonusArmorPenPercent(-0.50); s.addBonusOmnivamp(-0.20);
        lostArmor = lostMR = allOutAS = 0;
    }

    @Override public void onTick(Player self) {
        if (allOut && System.currentTimeMillis() >= allOutUntil) endAllOut();
    }
    @Override public void onDeath(Player self, Player killer) { endAllOut(); charging = false; }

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
            Fx.cut(t, Material.GOLD_BLOCK, allOut ? 3 : 2);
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
            int cast = (int) Math.round(9 - 2 * Math.min(1, bonusResist() / 120)); // 0,45 à 0,35 s
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, cast);
            // Le ntofo se lève pendant le lancer et s'abat à l'instant des dégâts
            var club = Fx.model(c.getLocation().add(0, 0.3, 0), yaw(dir), 1, cast + 5, ntofo());
            club.pose(yaw(dir), -85, 1, 1);
            Kit.later(cast - 4, () -> club.pose(yaw(dir), 0, 1, 4));
            Kit.later(cast, () -> {
                if (!Kit.alive(c)) { club.remove(); return; }
                Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND, 1f, wave ? 0.7f : 1.2f);
                if (wave) {
                    Location from = c.getLocation();
                    // Onde de choc : trois lames d'or qui filent au ras du sol
                    var blades = Fx.model(from, yaw(dir), 1, 14, List.of(
                            new Part(Material.GOLD_BLOCK, 0, 0.7, 0.3, 0.25, 1.4, 0.7, 0.5), new Part(Material.RAW_GOLD_BLOCK, 0.45, 0.45, 0, 0.2, 0.9, 0.5, 0.5),
                            new Part(Material.RAW_GOLD_BLOCK, -0.45, 0.45, 0, 0.2, 0.9, 0.5, 0.5), new Part(Material.YELLOW_STAINED_GLASS, 0, 0.5, -0.7, 1, 0.9, 1.2)));
                    Kit.repeat(0, 1, 13, i -> blades.move(from.clone().add(dir.clone().multiply(0.9 * (i + 1)))));
                    Fx.crack(from, dir, 9.3, Material.ORANGE_STAINED_GLASS, 8);
                    Kit.shotFrom(c, c.getEyeLocation(), dir, 9.3, 0.5, 18, true, null, null, e -> {
                        hit(c, e, dmg);
                        Kit.pull(e, from, 3, 4.6); // attirés en 0,65 s
                        Kit.stun(e, 16);
                        Fx.cut(e, Material.GOLD_BLOCK, 2);
                    }, (hits, at) -> blades.remove());
                    return;
                }
                Fx.crack(c.getLocation(), dir, 4.65, Material.ORANGE_STAINED_GLASS, 6);
                Fx.scatter(c.getLocation().add(dir.clone().multiply(4)), 1, Material.RAW_GOLD_BLOCK, 6);
                var l = Kit.inLine(c, c.getLocation(), dir, 4.65, 0.5);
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
        private Fx.Model guard; // ntofos croisés devant lui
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
            guard = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 22, List.of(
                    new Part(Material.POLISHED_BLACKSTONE, 0.4, 1.1, 0.8, 0.35, 2, 0.14), new Part(Material.POLISHED_BLACKSTONE, -0.4, 1.1, 0.8, 0.35, 2, 0.14),
                    new Part(Material.GOLD_BLOCK, 0.65, 1.1, 0.8, 0.12, 2.1, 0.2), new Part(Material.GOLD_BLOCK, -0.65, 1.1, 0.8, 0.12, 2.1, 0.2),
                    new Part(Material.GOLD_BLOCK, 0, 1.5, 0.9, 1.5, 0.2, 0.14), new Part(Material.GOLD_BLOCK, 0, 0.7, 0.9, 1.5, 0.2, 0.14)));
            guard.ride(c, 1, 22);
            task = Kit.channel(c, 20, 1, true, i -> {
                age = i + 1;
                if (age == 8) Fx.rise(c, Material.GOLD_BLOCK, 8); // charge minimale atteinte
                if (age == 18) Fx.rise(c, Material.RAW_GOLD_BLOCK, 12); // charge pleine
            }, done -> {
                if (done) release(c); else { charging = false; guard.remove(); clearCostOverride(); }
                triggerCooldown(c, s);
            });
        }
        private void release(Player c) {
            charging = false;
            if (guard != null) guard.remove();
            clearCostOverride();
            double f = Math.max(0, Math.min(1, (age - 8) / 10.0));
            boolean out = allOut;
            double flat = flat(), pct = pct();
            double cap = Kit.at(getLevel(), 180, 260, 340, 420, 500);
            Vector dir = Kit.facing(c);
            double speed = out ? 18 : 15;
            Fx.trail(c, Material.YELLOW_STAINED_GLASS, (int) Math.ceil((2.5 + 2 * f) / speed * 20) + 1);
            Fx.thrust(c.getLocation().add(0, 1, 0), dir, 2.5 + 2 * f, 1.6, Material.GOLD_BLOCK);
            Kit.dashThrough(c, dir, 2.5 + 2 * f, speed, 0.8, e -> {
                double d = flat + pct * Kit.maxHp(e);
                if (Kit.isMonster(e)) d = Math.min(d, cap);
                hit(c, e, d);
                Fx.explode(e.getLocation(), 1.2, Material.YELLOW_STAINED_GLASS, Material.RAW_GOLD_BLOCK);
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
            double ms = s.getFinalMovementSpeed() / 100;
            Player ally = Kit.aimedAlly(c, 6.15);
            Kit.shield(c, c, v, 40);
            Fx.shield(c, Material.YELLOW_STAINED_GLASS, 40);
            Fx.trail(c, Material.GOLD_BLOCK, ally != null ? 8 : 6);
            if (ally != null) {
                Kit.shield(c, ally, v, 40);
                Fx.shield(ally, Material.YELLOW_STAINED_GLASS, 40);
                Kit.dashTo(c, ally, (allOut ? 14 : 11) + ms, null);
            } else Kit.dashForward(c, 2.5, (allOut ? 12.5 : 5) + ms, null);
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
            Kit.slow(c, 0.95, 8);
            // Deux ntofos géants se lèvent puis s'abattent sur la cible
            double face = yaw(Kit.toward(c.getLocation(), e.getLocation()));
            for (int side = -1; side <= 1; side += 2) {
                double a = face + side * 14;
                var club = Fx.model(c.getLocation().add(0, 0.6, 0), a, 0.85, 13, ntofo());
                club.pose(a, -95, 0.85, 1);
                Kit.later(4, () -> club.pose(a, 5, 0.85, 4));
            }
            Fx.ringOn(e, 1.1, Material.GOLD_BLOCK, 9);
            Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 0.6f);
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                if (Kit.alive(e) && e.getWorld().equals(c.getWorld()) && Kit.isEnemy(c, e)) {
                    Vector dir = Kit.toward(c.getLocation(), e.getLocation());
                    hit(c, e, dmg);
                    Fx.explode(e.getLocation(), 1.6, Material.ORANGE_STAINED_GLASS, Material.POLISHED_BLACKSTONE);
                    Fx.crack(c.getLocation(), dir, 5, Material.GOLD_BLOCK, 12);
                    boolean immune = LolPlugin.getInstance().getCCManager().isCcImmune(e);
                    Location over = immune || !Kit.wallAhead(e.getLocation(), dir, 3.5) ? null : beyondWall(e.getLocation(), dir);
                    if (over != null) { // projeté à travers le mur
                        Kit.blinkTo(e, over);
                        Kit.blinkTo(c, over.clone().subtract(dir.clone().multiply(0.4)));
                        Kit.stun(e, 15); // 0,26 s en l'air puis 0,5 s
                        Kit.later(3, () -> {
                            if (!Kit.alive(c) || !Kit.alive(e)) return;
                            hit(c, e, slam);
                            Fx.explode(over, 2.2, Material.YELLOW_STAINED_GLASS, Material.CRACKED_STONE_BRICKS);
                            Fx.spikes(over, 1.8, 8, Material.GOLD_BLOCK, 14);
                        });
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
