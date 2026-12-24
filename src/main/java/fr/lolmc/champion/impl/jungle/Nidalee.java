package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.util.TargetingUtil.DmgType;
import org.bukkit.Location;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Nidalee, valeurs du wiki LoL : sorts d'humaine et sorts de couguar. */
public final class Nidalee extends BaseChampion {

    private final Map<UUID, Long> hunted = new HashMap<>(); // cibles traquées → fin de la marque
    private final Deque<Kit.Trap> traps = new ArrayDeque<>();
    private long bushUntil = 0, huntUntil = 0;
    private boolean cougar = false;
    private BaseAbility[] human, feline; // sorts Q, W, E de chaque forme (chacun garde sa recharge)

    public Nidalee() {
        super("nidalee", "Nidalee", ChampionRole.JUNGLE,
                new ChampionStats(610, 58, 0, 32, 30, 0.638, 0, 335, 5.25, 6));
        getStats().setGrowthStats(109, 3.5, 5, 1.45, 0.0322, 0.6);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("nidalee", Material.TRIDENT, 6.55, BaseAbility.DamageType.PHYSICAL));
        setAbility(1, new Q()); setAbility(2, new W());
        setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 295, 45, 6, 0.8);
    }

    /** Valeur des sorts de couguar : 4 rangs, aux niveaux 1, 6, 11 et 16. */
    private double feral(double... v) {
        int l = getLevelSystem().getLevel();
        return Kit.at(l >= 16 ? 4 : l >= 11 ? 3 : l >= 6 ? 2 : 1, v);
    }

    // ── Passif Prédateur ──

    private boolean isHunted(LivingEntity e) { return hunted.getOrDefault(e.getUniqueId(), 0L) > System.currentTimeMillis(); }

    private void hunt(Player c, LivingEntity e) {
        if (!Kit.isChampion(e) && !Kit.isMonster(e)) return;
        huntUntil = System.currentTimeMillis() + 4000;
        hunted.put(e.getUniqueId(), huntUntil);
        Kit.reveal(c, e, 80);
        Kit.msg(c, "🐾 Cible traquée", NamedTextColor.GOLD);
        if (!cougar) getAbility(4).resetCooldown(c);
    }
    @Override public void onTick(Player self) {
        // L'Aspect du Couguar est disponible dès le niveau 1
        if (getLevelSystem().getAbilityRank(4) == 0) { getLevelSystem().getAbilityRanks()[4] = 1; refreshSlot(self, 4); }
        long now = System.currentTimeMillis();
        hunted.values().removeIf(end -> end < now);
        if (LolPlugin.getInstance().getBushManager().isInBush(self)) bushUntil = now + 2000;
        boolean hunting = now < huntUntil, prowling = now < bushUntil;
        if (hunting || prowling) {
            boolean facing = false;
            for (Player e : Kit.enemyChampions(self, self.getLocation(), 14)) {
                if (!(prowling && self.canSee(e)) && !isHunted(e)) continue;
                if (Kit.toward(self.getLocation(), e.getLocation()).dot(Kit.facing(self)) > 0.5) { facing = true; break; }
            }
            Kit.speed(self, facing ? 0.30 : 0.10, 5);
        }
        if (cougar) setLolAttackRange(EmpoweredAttack.isArmed(self.getUniqueId()) ? 200 : 125);
    }
    private void feralKill(Player c) {
        if (!cougar || feline == null) return;
        Kit.later(1, () -> ((W2) feline[1]).shorten(c));
    }
    @Override public void onUnitKill(Player self, LivingEntity victim) { feralKill(self); }
    @Override public void onTakedown(Player self, Player victim, boolean kill) { if (kill) feralKill(self); }

    // ── Forme humaine ──

    class Q extends BaseAbility {
        Q() {
            super("q_nidalee", "Javelot", Material.TRIDENT, AbilitySlot.Q, new double[]{6}, 15, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(15, 0.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 90, 110, 130, 150) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getEyeLocation();
            Kit.shot(c, 15, 0.4, 13, false, Material.TRIDENT, e -> {
                double far = Math.min(1, from.distance(e.getLocation().add(0, 1, 0)) / 15);
                Kit.magic(c, e, dmg * (1 + 2.25 * far));
                if (Kit.alive(e)) hunt(c, e);
                Kit.impact(e, Material.LIME_STAINED_GLASS);
            }, null);
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Javelot : %.0f à %.0f dégâts magiques selon la distance. La cible est traquée 4 s.", dmg(s), dmg(s) * 3.25);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_nidalee", "Guérilla", Material.OAK_TRAPDOOR, AbilitySlot.W,
                    new double[]{13, 12, 11, 10, 9}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{30, 35, 40, 45, 50};
            previewCircle(9, 1.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 80, 120, 160, 200) + 0.20 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            traps.removeIf(x -> !x.active());
            while (traps.size() >= (int) feral(4, 6, 8, 10)) traps.poll().remove();
            traps.add(Kit.trap(c, Kit.ground(c, 9), 1.5, 30, 2400, Material.OAK_TRAPDOOR, false, e -> {
                hunt(c, e);
                Kit.dot(c, e, dmg, 4, 20, DmgType.MAGICAL);
                Kit.impact(e, Material.OAK_LEAVES);
            }));
            Kit.sound(c, Sound.BLOCK_GRASS_PLACE, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Piège (2 min, %.0f au plus) : %.0f dégâts magiques en 4 s ; la cible est traquée et révélée.", feral(4, 6, 8, 10), dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_nidalee", "Charge primale", Material.GLISTERING_MELON_SLICE, AbilitySlot.E,
                    new double[]{12}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.35 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAllyOrSelf(c, 9.65);
            Kit.heal(c, ally, heal(s) * (2 - Kit.hpRatio(ally)));
            Kit.attackSpeed(ally, Kit.at(getLevel(), 0.20, 0.30, 0.40, 0.50, 0.60), 140);
            Kit.impact(ally, Material.LIME_STAINED_GLASS);
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Soigne un allié (ou soi-même) de %.0f à %.0f PV selon ses PV manquants et donne +%.0f%% de vitesse d'attaque pendant 7 s.",
                    heal(s), 2 * heal(s), Kit.at(getLevel(), 20, 30, 40, 50, 60));
        }
    }

    // ── Forme de couguar ──

    class Q2 extends BaseAbility {
        Q2() { super("q2_nidalee", "Mise à terre", Material.RABBIT_FOOT, AbilitySlot.Q, new double[]{6}, 0, 0, DamageType.MAGICAL); }
        private double dmg(ChampionStats s) { return feral(5, 30, 55, 80) + 0.75 * s.getFinalAD() + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            EmpoweredAttack.arm(c, 10000, (a, e, normal) -> {
                double d = dmg(s) * (1 + feral(1, 1.25, 1.5, 1.75) * (1 - Kit.hpRatio(e)));
                if (isHunted(e)) { d *= 1.30; hunted.remove(e.getUniqueId()); }
                Kit.magic(a, e, d);
                Kit.impact(e, Material.REDSTONE_BLOCK);
                return true;
            });
            setLolAttackRange(200);
            Kit.sound(c, Sound.ENTITY_OCELOT_AMBIENT, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque : %.0f dégâts magiques, jusqu'à +%.0f%% selon les PV manquants, et +30%% sur une cible traquée.",
                    dmg(s), 100 * feral(1, 1.25, 1.5, 1.75));
        }
    }

    class W2 extends BaseAbility {
        W2() { super("w2_nidalee", "Bond", Material.FEATHER, AbilitySlot.W, new double[]{6}, 3.75, 2.5, DamageType.MAGICAL); }
        private double dmg(ChampionStats s) { return feral(50, 90, 130, 170) + 0.50 * s.getBonusAD() + 0.30 * s.getFinalAP(); }
        /** Victime ou cible traquée : la recharge tombe à 3 / 2,5 / 2 / 1,5 s. */
        void shorten(Player c) {
            double left = getRemainingCooldown(c), want = feral(3, 2.5, 2, 1.5);
            if (left > want) reduceCooldown(c, left - want);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity prey = Kit.aimed(c, 8.1);
            boolean hunt = prey != null && isHunted(prey);
            double dmg = dmg(s);
            Runnable land = () -> {
                for (var e : Kit.enemies(c, c.getLocation(), 2.5)) Kit.magic(c, e, dmg);
                Kit.burst(c.getLocation(), Material.BROWN_WOOL, 2);
                Kit.sound(c, Sound.ENTITY_CAT_HISS, 1f, 0.7f);
            };
            if (hunt) {
                long now = System.currentTimeMillis();
                hunted.computeIfPresent(prey.getUniqueId(), (k, end) -> Math.min(now + 4000, end + 1500));
                Kit.dashTo(c, prey, 14, land);
                Kit.later(1, () -> shorten(c));
            } else Kit.dashForward(c, 3.75, 10, land);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit : %.0f dégâts magiques à l'arrivée. Portée doublée et recharge réduite vers une cible traquée ; tuer réduit aussi la recharge.", dmg(s));
        }
    }

    class E2 extends BaseAbility {
        E2() { super("e2_nidalee", "Taillade", Material.IRON_SWORD, AbilitySlot.E, new double[]{6}, 3.1, 0, DamageType.MAGICAL); }
        private double dmg(ChampionStats s) { return feral(70, 130, 190, 250) + 0.70 * s.getBonusAD() + 0.55 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                for (var e : Kit.cone(c, 3.6, 180)) { Kit.magic(c, e, dmg); Kit.impact(e, Material.RED_STAINED_GLASS); }
                c.swingMainHand();
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coup de griffes devant soi : %.0f dégâts magiques.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() { super("r_nidalee", "Aspect du Couguar", Material.OCELOT_SPAWN_EGG, AbilitySlot.R, new double[]{3}, 0, 0, DamageType.MAGICAL); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (human == null) {
                human = new BaseAbility[]{getAbility(1), getAbility(2), getAbility(3)};
                feline = new BaseAbility[]{new Q2(), new W2(), new E2()};
            }
            cougar = !cougar;
            if (!cougar) EmpoweredAttack.clear(c.getUniqueId()); // Mise à terre est perdue
            setLolAttackRange(cougar ? 125 : 525);
            for (int i = 0; i < 3; i++) {
                BaseAbility a = (cougar ? feline : human)[i];
                a.setLevel(getLevelSystem().getAbilityRank(i + 1));
                setAbility(i + 1, a);
                refreshSlot(c, i + 1);
            }
            Kit.burst(c.getLocation(), cougar ? Material.YELLOW_WOOL : Material.OAK_LEAVES, 1);
            Kit.msg(c, cougar ? "🐆 Forme de couguar" : "🏹 Forme humaine", NamedTextColor.GOLD);
            Kit.sound(c, Sound.ENTITY_OCELOT_DEATH, 0.8f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Change de forme : humaine (à distance : Javelot, Guérilla, Charge primale) ou couguar (mêlée : Mise à terre, Bond, Taillade). Les sorts de couguar progressent aux niveaux 6, 11 et 16.";
        }
    }
}
