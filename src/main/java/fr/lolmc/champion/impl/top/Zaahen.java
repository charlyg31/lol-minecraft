package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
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
import fr.lolmc.util.MobCombat;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Zaahen, valeurs du wiki LoL. */
public final class Zaahen extends BaseChampion {

    // Guerrier immortel : Détermination (12 cumuls au plus)
    private int stacks = 0;
    private long stacksUntil = 0, nextDecay = 0, reviveReadyAt = 0;
    private double appliedAD = 0;
    private final Map<UUID, Integer> lastStackTick = new HashMap<>(); // un cumul par coup et par cible
    private double appliedPen = 0;
    private long guardUntil = 0; // réduction de dégâts de l'ultime

    public Zaahen() {
        super("zaahen", "Zaahen", ChampionRole.TOP,
                new ChampionStats(640, 63, 0, 36, 32, 0.625, 0, 345, 6.5, 7.5));
        getStats().setGrowthStats(114, 4, 5, 2.05, 0.025, 0.8);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.MANA, 350, 55, 8.15, 0.75);
    }

    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }

    // ── Passif ──

    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) {
        if (!Kit.isChampion(t)) return;
        Integer tick = lastStackTick.put(t.getUniqueId(), Bukkit.getCurrentTick());
        if (tick != null && tick == Bukkit.getCurrentTick()) return;
        stacks = Math.min(12, stacks + 1);
        stacksUntil = System.currentTimeMillis() + 5000;
        updateAD(c);
        if (stacks == 12) Kit.msg(c, "🔥 Détermination maximale !", NamedTextColor.GOLD);
    }

    private void updateAD(Player c) {
        ChampionStats s = getStats();
        double pct = stacks * Kit.byLevel(c, 0.015, 0.028) * (stacks >= 12 ? 2 : 1);
        double want = pct * (s.getFinalAD() - appliedAD);
        s.addBonusAD(want - appliedAD);
        appliedAD = want;
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        if (stacks > 0 && now >= stacksUntil && now >= nextDecay) {
            stacks = Math.max(0, stacks - (int) Math.min(5, 1 + (now - stacksUntil) / 1000));
            nextDecay = now + 500;
        }
        updateAD(c);
    }

    @Override public boolean preventDeath(Player c, Player killer) {
        long now = System.currentTimeMillis();
        if (stacks < 12 || now < reviveReadyAt) return false;
        int[] steps = {6, 11, 16};
        reviveReadyAt = now + (long) (1000 * Kit.byStep(c, steps, 300, 240, 180, 120));
        stacksUntil = now + 9000;
        double each = getStats().getFinalMaxHP() * Kit.byStep(c, steps, 0.30, 0.45, 0.60, 0.75) / 16;
        getHPSystem().setCurrentHP(1);
        Kit.cleanse(c);
        Kit.untargetable(c, 80);
        Kit.stun(c, (int) Math.round(80 / (1 - getStats().getFinalTenacity())));
        Fx.pillar(c.getLocation(), 1.6, 7, Material.YELLOW_STAINED_GLASS, 80);
        Kit.ring(c.getLocation(), 1.5, Material.GOLD_BLOCK, 80);
        Kit.later(80, () -> { if (Kit.alive(c)) Fx.explode(c.getLocation(), 2.5, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK); });
        Kit.repeat(5, 5, 16, i -> {
            if (!Kit.alive(c)) return;
            getHPSystem().setCurrentHP(getHPSystem().getCurrentHP() + each);
            if (i % 2 == 0) Fx.rise(c, Material.GOLD_BLOCK, 5);
        });
        Kit.msg(c, "☀ Zaahen refuse la mort !", NamedTextColor.GOLD);
        Kit.sound(c, Sound.ITEM_TOTEM_USE, 1f, 0.8f);
        return true;
    }

    @Override public void onDeath(Player c, Player killer) { stacks = 0; guardUntil = 0; updateAD(c); }

    @Override public void onAbilityRanksChanged() {
        int r = getLevelSystem().getAbilityRank(4);
        double pen = r <= 0 ? 0 : Kit.at(r, 0.10, 0.20, 0.30);
        getStats().addBonusArmorPenPercent(pen - appliedPen);
        appliedPen = pen;
    }

    @Override public double incomingMultiplier(Player c, Player attacker, DamageUtil.Type type, boolean ability) {
        return System.currentTimeMillis() < guardUntil ? 0.5 : 1;
    }

    private static void strike(Player c, LivingEntity t, double amount) {
        if (t instanceof Player p) DamageUtil.damage(c, p, amount, false, DamageUtil.Type.PHYSICAL);
        else MobCombat.damage(c, t, amount, DamageUtil.Type.PHYSICAL);
    }

    class AA extends BasicAttackAbility {
        AA() { super("zaahen", Material.TRIDENT, 3.05, DamageType.PHYSICAL); }
    }

    class Q extends BaseAbility {
        private int stage = 0, token = 0; // 1 : double frappe armée, 2 : relance ouverte
        private long readyAt = 0;
        private final Recast recast = new Recast();
        private final List<Display> ready = new ArrayList<>(); // glaive au-dessus de la tête : coup prêt
        private void show(Player c, double size, int ticks) { Fx.clear(ready); ready.addAll(Fx.itemOn(c, Material.TRIDENT, 2.6, size, ticks)); }
        Q() {
            super("q_zaahen", "Glaive des Darkin", Material.TRIDENT, AbilitySlot.Q,
                    new double[]{8, 7.5, 7, 6.5, 6}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 25;
        }
        private double pct() { return Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40); }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 15, 30, 45, 60, 75) + pct() * s.getBonusAD(); }
        private double second(ChampionStats s) { return Kit.at(getLevel(), 30, 60, 90, 120, 150) + pct() * s.getBonusAD(); }
        private void finish(Player c, ChampionStats s) { stage = 0; clearCostOverride(); triggerCooldown(c, s); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            long now = System.currentTimeMillis();
            if (stage == 1 || stage == 2 && now < readyAt - 60) { cancelCast(); return; }
            if (stage == 2) {
                recast.close(); stage = 0; token++; Fx.clear(ready); clearCostOverride();
                double bonus = second(s);
                setAutoAttackRange(3.30);
                show(c, 1.0, 80);
                int id = token;
                Kit.later(81, () -> { if (token == id) setAutoAttackRange(3.05); });
                EmpoweredAttack.arm(c, 4000, (a, e, normal) -> {
                    setAutoAttackRange(3.05);
                    Kit.phys(a, e, bonus * (Kit.isMonster(e) ? 2 : 1));
                    if (Kit.alive(e)) Kit.knockup(e, 15);
                    Fx.clear(ready);
                    Fx.thrust(e.getLocation(), new Vector(0, 1, 0), 3.2, 0.9, Material.YELLOW_STAINED_GLASS); // glaive relevé
                    Fx.slash(a, 3.3, 110, Material.GOLD_BLOCK);
                    Kit.sound(a, Sound.ITEM_TRIDENT_RIPTIDE_1, 1f, 1.2f);
                    return false;
                });
                return;
            }
            stage = 1;
            show(c, 0.7, 80);
            deferCooldown(); overrideCost(0);
            int id = ++token;
            double bonus = first(s), heal = Kit.at(getLevel(), 0.05, 0.06, 0.07, 0.08, 0.09);
            EmpoweredAttack.arm(c, 4000, (a, e, normal) -> {
                double half = (normal + bonus * (Kit.isMonster(e) ? 2 : 1)) / 2;
                Kit.heal(a, a, s.getFinalMaxHP() * heal * (Kit.isChampion(e) ? 1 : 0.5));
                Fx.clear(ready);
                Fx.slash(a, 3.05, 120, Material.YELLOW_STAINED_GLASS);
                strike(a, e, half);
                Kit.later(4, () -> {
                    if (!Kit.alive(a) || !Kit.alive(e) || !Kit.isEnemy(a, e)) return;
                    strike(a, e, half);
                    Kit.onHitEffects(a, e); // chaque frappe applique les effets à l'impact
                    Fx.cut(e, Material.GOLD_BLOCK, 2);
                });
                if (stage == 1 && token == id) {
                    stage = 2;
                    readyAt = System.currentTimeMillis() + 1500; // relance 1,5 s après la double frappe, pendant 4 s
                    recast.open(110, () -> finish(c, s));
                    Kit.later(30, () -> { if (stage == 2 && token == id && Kit.alive(c)) { show(c, 0.7, 80); Kit.msg(c, "Glaive prêt : relance pour projeter", NamedTextColor.GOLD); } });
                }
                return true;
            });
            Kit.later(81, () -> { if (stage == 1 && token == id) finish(c, s); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque : frappe deux fois (+%.0f dégâts au total) et soigne %.0f%% des PV max (moitié hors champion). Relance : +%.0f dégâts et projection en l'air 0,75 s.",
                    first(s), Kit.at(getLevel(), 5, 6, 7, 8, 9), second(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_zaahen", "Retour redoutable", Material.LEAD, AbilitySlot.W,
                    new double[]{14, 13.5, 13, 12.5, 12}, 8.5, 0, DamageType.PHYSICAL);
            resourceCost = 50;
            previewLine(8.5, 1.4);
        }
        private double out(ChampionStats s) { return Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.50 * s.getBonusAD(); }
        private double back(ChampionStats s) { return Kit.at(getLevel(), 30, 50, 70, 90, 110) + 0.30 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double out = out(s), back = back(s);
            Kit.slow(c, 0.95, 10);
            Vector dir = c.getEyeLocation().getDirection(); // fixée au lancer
            Fx.model(c.getLocation(), yaw(Kit.flat(dir)), 1, 11, List.of( // couloir du glaive
                    new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0.05, 4.25, 1.4, 0.03, 8.5), new Fx.Part(Material.GOLD_BLOCK, 0.7, 0.07, 4.25, 0.07, 0.07, 8.5),
                    new Fx.Part(Material.GOLD_BLOCK, -0.7, 0.07, 4.25, 0.07, 0.07, 8.5), new Fx.Part(Material.GOLD_BLOCK, 0, 0.07, 8.5, 1.4, 0.07, 0.07)));
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.7f);
                Kit.shotFrom(c, c.getEyeLocation(), dir, 8.5, 0.7, 29, true, Material.TRIDENT, null, e -> { Kit.phys(c, e, out); Fx.cut(e, Material.GOLD_BLOCK, 1); }, (hits, end) -> {
                    if (!Kit.alive(c)) return;
                    Set<LivingEntity> done = new HashSet<>();
                    for (var e : hits) {
                        if (!Kit.alive(e) || !Kit.isEnemy(c, e)) continue;
                        done.add(e);
                        // Décalé d'un tick : second coup distinct pour la Détermination
                        Kit.later(2, () -> {
                            if (!Kit.alive(c) || !Kit.alive(e)) return;
                            Kit.phys(c, e, back);
                            if (!Kit.alive(e)) return;
                            Kit.stun(e, 5);
                            Fx.link(c, e, Material.GOLD_BLOCK, 0.1, 8); // ramené par le glaive
                            Kit.pull(e, c.getLocation(), 2.25, 9);
                        });
                    }
                    var path = c.getEyeLocation().toVector().subtract(end.toVector());
                    if (path.length() > 0.5) Kit.shotFrom(c, end, path, path.length(), 0.7, 9, true, Material.TRIDENT,
                            e -> !done.contains(e), e -> Kit.phys(c, e, back), null);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance le glaive : %.0f dégâts physiques. Au bout, les ennemis touchés subissent %.0f dégâts, sont étourdis 0,25 s et attirés vers Zaahen.", out(s), back(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_zaahen", "Incursion dorée", Material.GOLDEN_BOOTS, AbilitySlot.E,
                    new double[]{10, 9.5, 9, 8.5, 8}, 3.5, 0, DamageType.MIXED);
            resourceCost = 40;
        }
        private double inner(ChampionStats s) { return Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.50 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double inner = inner(s), pct = Kit.at(getLevel(), 0.04, 0.045, 0.05, 0.055, 0.06);
            Fx.trail(c, Material.YELLOW_STAINED_GLASS, 8);
            Kit.dashForward(c, 3.5, 9, () -> {
                if (!Kit.alive(c) || Kit.immobilized(c)) return;
                Location at = c.getLocation();
                for (var e : Kit.enemies(c, at, 3.75)) {
                    boolean edge = Kit.flatDistance(at, e.getLocation()) > 2;
                    Kit.phys(c, e, (edge ? inner * 1.5 : inner) + (Kit.isMonster(e) ? 50 : 0));
                    if (!edge || !Kit.alive(e)) continue;
                    double m = Kit.maxHp(e) * pct;
                    Kit.magic(c, e, Kit.isMonster(e) ? Math.min(400, m) : m);
                    Fx.cut(e, Material.GOLD_BLOCK, 2);
                }
                // Lame tournoyante : elle couvre exactement le bord renforcé (2 à 3,75 blocs)
                Fx.slash(at.clone().add(0, 0.9, 0), Kit.facing(c), 3.75, 360, Material.GOLD_BLOCK);
                Kit.ring(at, 2, Material.YELLOW_STAINED_GLASS, 8);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée puis balayage : %.0f dégâts physiques au centre ; au bord, %.0f plus %.1f%% des PV max en dégâts magiques.",
                    inner(s), inner(s) * 1.5, Kit.at(getLevel(), 4, 4.5, 5, 5.5, 6));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_zaahen", "Libération inexorable", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{110, 95, 80}, 6, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewCircle(6, 5.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 250, 400, 550) + 2.00 * s.getBonusAD(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 82.5, 132, 181.5) + 0.66 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location dest = Kit.ground(c, 6), start = c.getLocation().clone();
            guardUntil = System.currentTimeMillis() + 1700;
            // Insensible aux contrôles pendant l'incantation et le bond
            Kit.ccImmune(c, 15);
            Kit.repeat(0, 1, 10, i -> {
                if (!Kit.alive(c)) return;
                Location l = start.clone(); l.setYaw(c.getLocation().getYaw()); l.setPitch(c.getLocation().getPitch());
                c.teleport(l);
            });
            Kit.sound(c, Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.4f);
            Fx.rise(c, Material.GOLD_BLOCK, 12);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Fx.trail(c, Material.YELLOW_STAINED_GLASS, 6);
                Kit.dash(c, dest, 28, () -> {
                    Location at = c.getLocation().clone();
                    double dmg = dmg(s), heal = heal(s);
                    glaive(c, at);
                    Kit.blast(c, at, 5.5, 12, Material.YELLOW_STAINED_GLASS, hits -> {
                        if (!Kit.alive(c)) return;
                        Fx.spikes(at, 3.5, 12, Material.GOLD_BLOCK, 8);
                        guardUntil = 0;
                        for (var e : hits) {
                            if (Kit.isChampion(e)) Kit.heal(c, c, heal);
                            Kit.phys(c, e, dmg);
                        }
                        Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.6f);
                    });
                });
            });
        }
        /** Glaive géant qui tombe du ciel et se plante au centre à l'instant de l'impact (0,6 s). */
        private void glaive(Player c, Location at) {
            Fx.Model m = Fx.model(at.clone().add(0, 10, 0), yaw(Kit.facing(c)), 1, 26, List.of(
                    new Fx.Part(Material.POLISHED_BLACKSTONE, 0, 4.2, 0, 0.28, 4.4, 0.28), new Fx.Part(Material.GOLD_BLOCK, 0, 1.3, 0, 1.0, 1.7, 0.18),
                    new Fx.Part(Material.GOLD_BLOCK, 0, 0.3, 0, 0.5, 0.7, 0.14), new Fx.Part(Material.GOLD_BLOCK, 0, 2.2, 0, 1.8, 0.25, 0.35),
                    new Fx.Part(Material.REDSTONE_BLOCK, 0, 1.6, 0, 0.35, 0.35, 0.3), new Fx.Part(Material.GOLD_BLOCK, 0, 6.5, 0, 0.5, 0.4, 0.5)));
            Kit.repeat(1, 1, 24, i -> {
                if (!Kit.alive(c) && i < 11) { m.remove(); return; }
                double k = (i + 1) / 11.0;
                if (i < 11) m.move(at.clone().add(0, 10 * (1 - k * k), 0));
                if (i == 19) m.pose(yaw(Kit.facing(c)), 0, 0.05, 4);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : %.0f%% de pénétration d'armure. Bondit et s'abat : %.0f dégâts physiques, soigne %.0f PV par champion touché. Subit 50%% de dégâts en moins pendant le sort.",
                    Kit.at(getLevel(), 10, 20, 30), dmg(s), heal(s));
        }
    }
}
