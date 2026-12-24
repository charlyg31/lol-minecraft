package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;

/** Jax, valeurs du wiki LoL. */
public final class Jax extends BaseChampion {

    // Passif Acharnement : vitesse d'attaque par cumul
    private int stacks = 0;
    private long stacksUntil = 0;
    private double appliedAS = 0;
    // Maître d'armes : attaques comptées par le passif, fin de l'actif
    private int rCount = 0;
    private long rUntil = 0;
    // Élargissement armé jusqu'à cette date, et portée bonus en cours
    private long wUntil = 0;
    private double wRange = 0;
    // Contre-attaque
    private boolean dodging = false;
    private int dodged = 0;
    private final List<Display> glow = new ArrayList<>(); // lanterne au-dessus de lui : Élargissement prêt

    /** Lampadaire de Jax : manche et lanterne au bout. */
    private static final List<Fx.Part> LAMP = List.of(
            new Fx.Part(Material.GRAY_CONCRETE, 0, 0.9, 1.6, 0.16, 0.16, 2.6),
            new Fx.Part(Material.SHROOMLIGHT, 0, 0.9, 3.2, 0.45, 0.55, 0.45),
            new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0.9, 3.2, 0.75, 0.75, 0.75),
            new Fx.Part(Material.GOLD_BLOCK, 0, 1.33, 3.2, 0.85, 0.12, 0.85),
            new Fx.Part(Material.GOLD_BLOCK, 0, 0.47, 3.2, 0.85, 0.12, 0.85));
    /** Le même, tournoyant au-dessus de sa tête pendant l'esquive. */
    private static final List<Fx.Part> WHIRL = List.of(
            new Fx.Part(Material.GRAY_CONCRETE, 0, 2.4, 0, 0.14, 0.14, 3),
            new Fx.Part(Material.SHROOMLIGHT, 0, 2.4, 1.6, 0.4, 0.4, 0.4),
            new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 2.4, 1.6, 0.6, 0.6, 0.6),
            new Fx.Part(Material.GOLD_BLOCK, 0, 2.4, -1.5, 0.25, 0.25, 0.25));

    /** Fait tourner un modèle autour de Jax. */
    private static Fx.Model spin(Player c, List<Fx.Part> parts, int ticks, double degPerTick) {
        double yaw = c.getLocation().getYaw();
        Fx.Model m = Fx.model(c.getLocation(), yaw, 1, ticks + 2, parts);
        Kit.repeat(0, 1, ticks, i -> {
            if (!Kit.alive(c)) { m.remove(); return; }
            m.move(c.getLocation());
            m.pose(yaw + degPerTick * (i + 1), 0, 1, 1);
        });
        return m;
    }

    public Jax() {
        super("jax", "Jax", ChampionRole.TOP,
                new ChampionStats(650, 68, 0, 36, 32, 0.638, 0, 350, 1.25, 8.5));
        getStats().setGrowthStats(103, 4.25, 4.2, 2.05, 0.034, 0.55);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 339, 52, 8.2, 0.7);
    }

    private void syncAS(Player c) {
        double want = stacks * Kit.byLevel(c, 0.05, 0.125);
        getStats().addBonusAttackSpeed(want - appliedAS);
        appliedAS = want;
    }

    private void widen(double blocks) {
        setAutoAttackRange(getAutoAttackRange() + blocks - wRange);
        wRange = blocks;
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        if (now > stacksUntil) {
            rCount = 0;
            if (stacks > 0) stacks--; // un cumul perdu toutes les 0,25 s
        }
        if (stacks > 0 || appliedAS != 0) syncAS(c);
        if (wRange > 0 && now > wUntil) widen(0);
    }

    @Override public void onDeath(Player c, Player killer) {
        stacks = 0; rCount = 0; wUntil = 0; dodging = false;
        syncAS(c); widen(0);
        EmpoweredAttack.clear(c.getUniqueId());
        Fx.clear(glow);
    }

    @Override public double incomingMultiplier(Player c, Player attacker, DamageUtil.Type type, boolean ability) {
        if (!dodging || attacker == null) return 1;
        return ability ? 0.75 : 0;
    }

    @Override public void onBasicAttacked(Player c, Player attacker) {
        if (!dodging) return;
        dodged++;
        Kit.msg(c, "🌀 Attaque esquivée (" + Math.min(5, dodged) + "/5)", NamedTextColor.AQUA);
    }

    private double empower(ChampionStats s) {
        return Kit.at(getAbility(2).getLevel(), 50, 85, 120, 155, 190) + 0.60 * s.getFinalAP();
    }

    class AA extends BasicAttackAbility {
        AA() { super("jax", Material.LANTERN, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            stacks = Math.min(8, stacks + 1);
            stacksUntil = System.currentTimeMillis() + 2500;
            syncAS(c);
            int rank = Kit.rank(c, 4);
            if (rank == 0) return;
            if (rCount < (System.currentTimeMillis() < rUntil ? 1 : 2)) { rCount++; return; }
            rCount = 0;
            Kit.magic(c, t, Kit.at(rank, 75, 130, 185) + 0.60 * s.getFinalAP());
            Fx.cut(t, Material.ORANGE_STAINED_GLASS, 2);
            Fx.wave(t.getLocation(), 1, Material.ORANGE_STAINED_GLASS, 6);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_jax", "Frappe bondissante", Material.RABBIT_FOOT, AbilitySlot.Q,
                    new double[]{8, 7.5, 7, 6.5, 6}, 7, 0, DamageType.PHYSICAL);
            resourceCost = 50;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 105, 145, 185, 225) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity enemy = Kit.aimed(c, 7.65);
            LivingEntity target = enemy != null ? enemy : Kit.aimedAlly(c, 7.65);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Kit.sound(c, Sound.ENTITY_GOAT_LONG_JUMP, 1f, 1f);
            Fx.trail(c, Material.PURPLE_STAINED_GLASS, 10);
            Kit.dashTo(c, target, 15, () -> {
                if (enemy == null || !Kit.isEnemy(c, target)) return;
                Kit.phys(c, target, dmg);
                if (System.currentTimeMillis() < wUntil && EmpoweredAttack.isArmed(c.getUniqueId())) {
                    EmpoweredAttack.clear(c.getUniqueId());
                    wUntil = 0; widen(0);
                    Fx.clear(glow);
                    Fx.scatter(target.getLocation(), 1.3, Material.GLOWSTONE, 8);
                    if (Kit.alive(target)) Kit.magic(c, target, empower(s));
                }
                Fx.cut(target, Material.PURPLE_STAINED_GLASS, 2);
                Fx.wave(target.getLocation(), 1.2, Material.PURPLE_STAINED_GLASS, 7);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_STRONG, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur un ennemi (%.0f dégâts physiques) ou sur un allié.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_jax", "Élargissement", Material.GLOWSTONE_DUST, AbilitySlot.W,
                    new double[]{7, 6, 5, 4, 3}, 0, 0, DamageType.MAGICAL);
            resourceCost = 30;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            wUntil = System.currentTimeMillis() + 10_000;
            widen(0.5);
            EmpoweredAttack.arm(c, 10_000, (att, target, normal) -> {
                wUntil = 0; widen(0);
                Kit.magic(att, target, empower(s));
                Fx.clear(glow);
                Fx.cut(target, Material.YELLOW_STAINED_GLASS, 2);
                Fx.scatter(target.getLocation(), 1.3, Material.GLOWSTONE, 8);
                return false;
            });
            Fx.clear(glow);
            glow.addAll(Fx.itemOn(c, Material.LANTERN, 2.7, 0.8, 200));
            Fx.rise(c, Material.GLOWSTONE, 6);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_CHAIN, 1f, 1.3f);
            Kit.msg(c, "⚡ Prochaine attaque ou Frappe bondissante renforcée", NamedTextColor.GOLD);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque ou Frappe bondissante (10 s) : +%.0f dégâts magiques.",
                    Kit.at(getLevel(), 50, 85, 120, 155, 190) + 0.60 * s.getFinalAP());
        }
    }

    class E extends BaseAbility {
        private final Recast recast = new Recast();
        private long start;
        private Fx.Model staff;
        private BukkitTask area;
        E() {
            super("e_jax", "Contre-attaque", Material.SHIELD, AbilitySlot.E,
                    new double[]{17, 15, 13, 11, 9}, 0, 3.75, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
        }
        private double base(ChampionStats s) { return Kit.at(getLevel(), 40, 70, 100, 130, 160) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (System.currentTimeMillis() - start < 1000) { cancelCast(); return; }
                recast.close();
                deferCooldown();
                strike(c, s);
                return;
            }
            start = System.currentTimeMillis();
            dodging = true; dodged = 0;
            deferCooldown(); overrideCost(0);
            staff = spin(c, WHIRL, 40, 55);
            area = Kit.aura(c, 3.75, 40, 10, Material.PURPLE_STAINED_GLASS, l -> { });
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 1.2f);
            recast.open(40, () -> strike(c, s));
        }
        private void strike(Player c, ChampionStats s) {
            clearCostOverride();
            triggerCooldown(c, s);
            boolean active = dodging; // faux s'il est mort entre-temps
            dodging = false;
            staff.remove(); area.cancel();
            if (!active || !Kit.alive(c)) return;
            double mult = 1 + 0.20 * Math.min(5, dodged), flat = base(s);
            Fx.slash(c, 3.75, 360, Material.PURPLE_STAINED_GLASS);
            Fx.wave(c.getLocation(), 3.75, Material.PURPLE_STAINED_GLASS, 8);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.6f);
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 3.75)) {
                Kit.magic(c, e, (flat + 0.04 * Kit.maxHp(e)) * mult);
                Kit.stun(e, 20);
                Fx.itemOn(e, Material.NETHER_STAR, 2.5, 0.6, 20);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Esquive les attaques 2 s (-25%% de dégâts des sorts), puis %.0f à %.0f dégâts magiques "
                    + "+ 4 à 8%% des PV max et étourdit 1 s. Relance possible après 1 s.", base(s), base(s) * 2);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_jax", "Maître d'armes", Material.SOUL_LANTERN, AbilitySlot.R,
                    new double[]{110, 100, 90}, 0, 3.75, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 175, 250) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int rank = getLevel();
            spin(c, LAMP, 10, 45); // grand moulinet de lampadaire
            Kit.ring(c.getLocation(), 3.75, Material.ORANGE_STAINED_GLASS, 6);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                rUntil = System.currentTimeMillis() + 8000;
                int champions = 0;
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 3.75)) {
                    if (Kit.isChampion(e)) champions++;
                    Kit.magic(c, e, dmg);
                }
                Fx.explode(c.getLocation(), 3.75, Material.ORANGE_STAINED_GLASS, Material.SHROOMLIGHT);
                Kit.sound(c, Sound.ITEM_TRIDENT_THUNDER, 0.8f, 1.4f);
                if (champions == 0) return;
                double armor = Kit.at(rank, 45, 60, 75) + 0.40 * s.getBonusAD()
                        + (champions - 1) * (Kit.at(rank, 20, 25, 30) + 0.10 * s.getBonusAD());
                Kit.resist(c, armor, armor * 0.60, 160);
                int glints = Math.min(8, 2 + 2 * champions); // aura d'autant plus vive qu'il a touché de champions
                Kit.repeat(0, 20, 8, i -> { if (Kit.alive(c)) Fx.rise(c, Material.GOLD_BLOCK, glints); });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : une attaque sur trois inflige %.0f dégâts magiques. Actif : %.0f dégâts magiques autour "
                            + "de Jax ; s'il touche un champion, armure et RM bonus 8 s. Pendant 8 s, une attaque sur deux est renforcée.",
                    Kit.at(getLevel(), 75, 130, 185) + 0.60 * s.getFinalAP(), dmg(s));
        }
    }
}
