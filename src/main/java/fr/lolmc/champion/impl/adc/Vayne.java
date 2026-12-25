package fr.lolmc.champion.impl.adc;

import java.util.List;
import java.util.ArrayList;
import org.bukkit.inventory.ItemStack;
import org.bukkit.entity.Display;
import fr.lolmc.util.TargetingUtil;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.SkinFx;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Vayne, valeurs du wiki LoL. */
public final class Vayne extends BaseChampion {

    // Passif Chasseresse nocturne : vitesse bonus face à un champion ennemi, et 2 s après
    private long huntUntil = 0;
    private double huntSpeed = 0;
    // Carreaux d'argent : cumuls sur une seule cible à la fois
    private final Stacks silver = new Stacks(3, 3500);
    private UUID silverTarget;
    // Combat ultime
    private long finalHourEnd = 0;
    private double finalHourAD = 0;
    private int finalHourMs = 0;
    private final Map<UUID, Long> lastHit = new HashMap<>();
    private final List<Display> silverMark = new ArrayList<>(), hourRing = new ArrayList<>(); // cumuls sur la cible, cercle du R

    public Vayne() {
        super("vayne", "Vayne", ChampionRole.ADC,
                new ChampionStats(580, 60, 0, 23, 33, 0.658, 0, 330, 5.5, 5.5));
        getStats().setGrowthStats(98, 2.35, 4.6, 1.1, 0.028, 0.4);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 232, 35, 7, 0.4);
    }

    private boolean finalHour() { return finalHourAD > 0; }

    private void endFinalHour() {
        if (finalHourAD == 0) return;
        getStats().addBonusAD(-finalHourAD);
        finalHourAD = 0;
        Fx.clear(hourRing);
    }
    /** Cercle rouge de Combat ultime ; il s'éteint quand elle est invisible et revient ensuite. */
    private void drawHour(Player c) {
        if (hourRing.stream().anyMatch(Display::isValid) || Stealth.is(c) || !Kit.alive(c)) return;
        hourRing.clear();
        int left = (int) ((finalHourEnd - System.currentTimeMillis()) / 50);
        if (left > 5) hourRing.addAll(Fx.ringOn(c, 0.9, Material.RED_STAINED_GLASS, left));
    }

    private void setHuntSpeed(double v) {
        if (v == huntSpeed) return;
        getStats().addBonusMoveSpeed(v - huntSpeed);
        huntSpeed = v;
    }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (finalHour() && now >= finalHourEnd) endFinalHour();
        if (finalHour()) drawHour(self);
        for (Player p : Kit.enemyChampions(self, self.getLocation(), 20)) {
            if (self.canSee(p) && Kit.alive(p) && Kit.toward(self.getLocation(), p.getLocation()).dot(Kit.facing(self)) > 0.5) {
                huntUntil = now + 2000;
                break;
            }
        }
        setHuntSpeed(now < huntUntil ? (finalHour() ? 90 : 30) : 0);
    }

    @Override public void onDeath(Player self, Player killer) {
        endFinalHour(); setHuntSpeed(0); huntUntil = 0; silver.clear(); lastHit.clear(); Fx.clear(silverMark);
    }

    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (Kit.isChampion(target)) lastHit.put(target.getUniqueId(), System.currentTimeMillis());
    }

    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        long now = System.currentTimeMillis();
        if (finalHour() && now - lastHit.getOrDefault(victim.getUniqueId(), 0L) <= 3000)
            finalHourEnd = Math.min(now + finalHourMs, finalHourEnd + 4000);
    }

    /** Pose un cumul de Carreaux d'argent ; le troisième inflige les dégâts bruts. */
    private void silverBolt(Player c, LivingEntity t) {
        int rank = Kit.rank(c, 2);
        if (rank <= 0 || !Kit.alive(t)) return;
        if (!t.getUniqueId().equals(silverTarget)) { silver.clear(); silverTarget = t.getUniqueId(); }
        int marks = silver.add(t);
        Fx.clear(silverMark);
        if (marks < 3) { // un puis deux anneaux d'argent autour de la cible
            for (int i = 0; i < marks; i++) silverMark.addAll(Fx.ringOn(t, 0.65 + 0.3 * i, Material.IRON_BLOCK, 70));
            return;
        }
        silver.consume(t);
        SkinFx.proc(c, 2, t);
        Kit.pure(c, t, Kit.isMonster(t) ? Kit.at(rank, 140, 155, 170, 185, 200)
                : Math.max(Kit.at(rank, 40, 55, 70, 85, 100), Kit.at(rank, 0.04, 0.055, 0.07, 0.085, 0.10) * Kit.maxHp(t)));
        Fx.explode(t.getLocation(), 1.3, Material.WHITE_STAINED_GLASS, Material.IRON_BLOCK); // les anneaux éclatent
        Fx.cut(t, Material.IRON_BLOCK, 2);
        Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_BREAK, 1f, 1.4f);
    }

    class AA extends BasicAttackAbility {
        AA() { super("vayne", Material.CROSSBOW, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { silverBolt(c, t); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_vayne", "Roulade", Material.FEATHER, AbilitySlot.Q,
                    new double[]{6, 5, 4, 3, 2}, 3, 0, DamageType.PHYSICAL);
            resourceCost = 30;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 0.85, 0.95, 1.05, 1.15, 1.25) * s.getFinalAD() + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            triggerCooldown(c, s);
            if (finalHour()) {
                reduceCooldown(c, getRemainingCooldown(c) * Kit.at(Kit.rank(c, 4), 0.30, 0.40, 0.50));
                Stealth.invisible(c, 20);
            }
            // Traînée de cape ; rien pendant l'invisibilité, juste l'endroit qu'elle quitte
            if (finalHour()) Kit.burst(c.getLocation(), Material.RED_STAINED_GLASS, 1);
            else Fx.trail(c, Material.PURPLE_STAINED_GLASS, 8);
            Kit.dashForward(c, 3, 5 + s.getFinalMovementSpeed() / 100, () -> {
                if (!Kit.alive(c)) return;
                if (!Stealth.is(c)) Fx.icon(c, Material.CROSSBOW, 20); // carreau chargé
                EmpoweredAttack.arm(c, 3000, (a, e, normal) -> {
                    Kit.phys(a, e, dmg(s));
                    Fx.thrust(e.getLocation().add(0, 1.1, 0), Kit.toward(a.getLocation(), e.getLocation()), 1.8, 0.3, Material.MAGENTA_STAINED_GLASS);
                    Kit.impact(e, Material.PURPLE_STAINED_GLASS);
                    return false;
                });
            });
            Kit.sound(c, Sound.ENTITY_BREEZE_JUMP, 0.8f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Roulade de 3 blocs ; la prochaine attaque (3 s) inflige %.0f dégâts physiques bonus.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_vayne", "Carreaux d'argent", Material.IRON_NUGGET, AbilitySlot.W,
                    new double[]{0, 0, 0, 0, 0}, 0, 0, DamageType.TRUE);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            cancelCast();
            Kit.msg(c, "Carreaux d'argent est un effet passif", NamedTextColor.GRAY);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : la 3e attaque ou Condamnation de suite contre la même cible inflige %.1f%% de ses PV max en dégâts bruts (minimum %.0f).",
                    100 * Kit.at(getLevel(), 0.04, 0.055, 0.07, 0.085, 0.10), Kit.at(getLevel(), 40, 55, 70, 85, 100));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_vayne", "Condamnation", Material.ARROW, AbilitySlot.E,
                    new double[]{20, 18, 16, 14, 12}, 5.5, 0, DamageType.PHYSICAL);
            resourceCost = 90;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 85, 120, 155, 190) + 0.50 * s.getBonusAD(); }
        private double wall(ChampionStats s) { return Kit.at(getLevel(), 75, 127.5, 180, 232.5, 285) + 0.75 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 6.15);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            deferCooldown();
            double dmg = dmg(s), wall = wall(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                if (!Kit.alive(e) || !Kit.isEnemy(c, e)) { Kit.resource(c, 90); return; } // cible perdue : rien n'est dépensé
                triggerCooldown(c, s);
                Kit.sound(c, Sound.ITEM_CROSSBOW_SHOOT, 1f, 0.6f);
                // Énorme carreau d'arbalète
                TargetingUtil.launchHoming(c, c.getEyeLocation(), e, 22, new ItemStack(Material.SPECTRAL_ARROW), 1.7f, null, true, () -> {
                    if (!Kit.isEnemy(c, e)) return;
                    var dir = Kit.toward(c.getLocation(), e.getLocation());
                    Kit.phys(c, e, dmg);
                    silverBolt(c, e);
                    Fx.thrust(e.getLocation().add(0, 1.1, 0), dir, 2.2, 0.5, Material.IRON_BLOCK);
                    Kit.impact(e, Material.RED_STAINED_GLASS);
                    Fx.trail(e, Material.LIGHT_GRAY_STAINED_GLASS, 6);
                    if (!Kit.alive(e)) return;
                    Kit.push(e, dir, 4.75, 20, blocked -> {
                        if (!blocked || !Kit.isEnemy(c, e)) return;
                        Kit.stun(e, 30);
                        Kit.phys(c, e, wall);
                        // Clouée au mur : éclats de pierre et carreau planté pendant l'étourdissement
                        Fx.explode(e.getLocation(), 1.8, Material.WHITE_STAINED_GLASS, Material.CRACKED_STONE_BRICKS);
                        double yaw = Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
                        Fx.model(e.getLocation().add(0, 1.2, 0), yaw, 1, 30, List.of(new Part(Material.IRON_BLOCK, 0, 0, -0.4, 0.14, 0.14, 1.5),
                                new Part(Material.GOLD_BLOCK, 0, 0, 0.35, 0.28, 0.28, 0.2), new Part(Material.RED_WOOL, 0, 0, -1.05, 0.4, 0.06, 0.35), new Part(Material.RED_WOOL, 0, 0, -1.05, 0.06, 0.4, 0.35)));
                        c.getWorld().playSound(e.getLocation(), Sound.ITEM_MACE_SMASH_GROUND, 1f, 1f);
                    });
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Repousse la cible et inflige %.0f dégâts physiques. Contre un mur : %.0f dégâts en plus et étourdissement de 1,5 s.", dmg(s), wall(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_vayne", "Combat ultime", Material.CLOCK, AbilitySlot.R,
                    new double[]{100, 85, 70}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 80;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endFinalHour();
            finalHourAD = Kit.at(getLevel(), 35, 50, 65);
            finalHourMs = (int) Kit.at(getLevel(), 8000, 10000, 12000);
            finalHourEnd = System.currentTimeMillis() + finalHourMs;
            s.addBonusAD(finalHourAD);
            Fx.explode(c.getLocation(), 2, Material.RED_STAINED_GLASS, Material.BLACK_CONCRETE);
            Fx.pillar(c.getLocation(), 1, 7, Material.RED_STAINED_GLASS, 16);
            drawHour(c);
            // Grande arbalète déployée dans son dos, bras ouverts
            var bow = Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.2, 32, List.of(new Part(Material.POLISHED_BLACKSTONE, 0, 1.9, -0.6, 0.25, 2.2, 0.2),
                    new Part(Material.IRON_BLOCK, 0.6, 2.75, -0.6, 1.1, 0.2, 0.16), new Part(Material.IRON_BLOCK, -0.6, 2.75, -0.6, 1.1, 0.2, 0.16),
                    new Part(Material.IRON_BLOCK, 1.25, 2.5, -0.6, 0.2, 0.6, 0.16), new Part(Material.IRON_BLOCK, -1.25, 2.5, -0.6, 0.2, 0.6, 0.16),
                    new Part(Material.RED_CONCRETE, 0, 2.9, -0.45, 0.3, 0.3, 0.1), new Part(Material.WHITE_CONCRETE, 0, 2.2, -0.6, 2.4, 0.04, 0.04),
                    new Part(Material.GOLD_BLOCK, 0, 3.4, -0.6, 0.16, 0.7, 0.12)));
            Kit.repeat(0, 1, 30, i -> { // repliée dès qu'elle devient invisible
                if (!Kit.alive(c) || Stealth.is(c)) { bow.remove(); return; }
                bow.move(c.getLocation());
                if (i % 2 == 0) bow.pose(c.getLocation().getYaw(), 0, i < 24 ? 1 : 0.1, i < 24 ? 2 : 6);
            });
            Kit.sound(c, Sound.ENTITY_WITHER_SHOOT, 0.7f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant %.0f s : +%.0f dégâts d'attaque, vitesse du passif triplée, Roulade recharge %.0f%% plus vite et rend invisible 1 s. Une élimination prolonge l'effet de 4 s.",
                    Kit.at(getLevel(), 8, 10, 12), Kit.at(getLevel(), 35, 50, 65), Kit.at(getLevel(), 30, 40, 50));
        }
    }
}
