package fr.lolmc.champion.impl.adc;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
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
    }

    private void setHuntSpeed(double v) {
        if (v == huntSpeed) return;
        getStats().addBonusMoveSpeed(v - huntSpeed);
        huntSpeed = v;
    }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (finalHour() && now >= finalHourEnd) endFinalHour();
        for (Player p : Kit.enemyChampions(self, self.getLocation(), 20)) {
            if (self.canSee(p) && Kit.alive(p) && Kit.toward(self.getLocation(), p.getLocation()).dot(Kit.facing(self)) > 0.5) {
                huntUntil = now + 2000;
                break;
            }
        }
        setHuntSpeed(now < huntUntil ? (finalHour() ? 90 : 30) : 0);
    }

    @Override public void onDeath(Player self, Player killer) {
        endFinalHour(); setHuntSpeed(0); huntUntil = 0; silver.clear(); lastHit.clear();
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
        if (silver.add(t) < 3) return;
        silver.consume(t);
        Kit.pure(c, t, Kit.isMonster(t) ? Kit.at(rank, 140, 155, 170, 185, 200)
                : Math.max(Kit.at(rank, 40, 55, 70, 85, 100), Kit.at(rank, 0.04, 0.055, 0.07, 0.085, 0.10) * Kit.maxHp(t)));
        Kit.impact(t, Material.IRON_BLOCK);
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
            Kit.dashForward(c, 3, 5 + s.getFinalMovementSpeed() / 100, () -> {
                if (Kit.alive(c)) EmpoweredAttack.arm(c, 3000, (a, e, normal) -> { Kit.phys(a, e, dmg(s)); return false; });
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
                Kit.homing(c, e, 22, Material.SPECTRAL_ARROW, () -> {
                    if (!Kit.isEnemy(c, e)) return;
                    var dir = Kit.toward(c.getLocation(), e.getLocation());
                    Kit.phys(c, e, dmg);
                    silverBolt(c, e);
                    if (!Kit.alive(e)) return;
                    Kit.push(e, dir, 4.75, 20, blocked -> {
                        if (!blocked || !Kit.isEnemy(c, e)) return;
                        Kit.stun(e, 30);
                        Kit.phys(c, e, wall);
                        Kit.impact(e, Material.CRACKED_STONE_BRICKS);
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
            Kit.burst(c.getLocation(), Material.RED_STAINED_GLASS, 1.5);
            Kit.sound(c, Sound.ENTITY_WITHER_SHOOT, 0.7f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant %.0f s : +%.0f dégâts d'attaque, vitesse du passif triplée, Roulade recharge %.0f%% plus vite et rend invisible 1 s. Une élimination prolonge l'effet de 4 s.",
                    Kit.at(getLevel(), 8, 10, 12), Kit.at(getLevel(), 35, 50, 65), Kit.at(getLevel(), 30, 40, 50));
        }
    }
}
