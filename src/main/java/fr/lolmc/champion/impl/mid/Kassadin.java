package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Kassadin, valeurs du wiki LoL. */
public final class Kassadin extends BaseChampion {

    private long bladeUntil = 0;       // Lame éthérée active
    private boolean bladeHit = false;  // l'attaque en cours est déjà renforcée
    private int rifts = 0;             // cumuls de Fissure
    private long riftsUntil = 0;
    private final Set<String> busy = new HashSet<>(); // sorts en recharge des champions proches

    private List<Display> bladeShown = new ArrayList<>();
    /** Déchirure du Néant : fente verticale. */
    private static final List<Part> RIFT = List.of(
            new Part(Material.BLACK_CONCRETE, 0, 1.2, 0, 0.35, 2.2, 0.1), new Part(Material.PURPLE_STAINED_GLASS, 0, 1.2, 0, 0.8, 2.6, 0.06),
            new Part(Material.CRYING_OBSIDIAN, 0.45, 1.8, 0, 0.18, 0.5, 0.18), new Part(Material.CRYING_OBSIDIAN, -0.45, 0.7, 0, 0.18, 0.5, 0.18),
            new Part(Material.AMETHYST_BLOCK, 0, 2.55, 0, 0.2, 0.3, 0.2), new Part(Material.AMETHYST_BLOCK, 0, -0.05, 0, 0.2, 0.3, 0.2));
    /** Ouvre une déchirure en {@code at}, qui se referme en {@code ticks}. */
    private static void rift(Location at, int ticks) {
        double yaw = at.getYaw();
        Fx.Model m = Fx.model(at, yaw, 0.15, ticks + 1, RIFT);
        Kit.later(1, () -> m.pose(yaw, 0, 1, 3));
        Kit.later(ticks - 5, () -> m.pose(yaw + 90, 0, 0.05, 5));
    }

    public Kassadin() {
        super("kassadin", "Kassadin", ChampionRole.MID,
                new ChampionStats(646, 59, 0, 21, 30, 0.64, 0, 335, 1.5, 6));
        getStats().setGrowthStats(113, 3.9, 4, 1.3, 0.037, 0.5);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 400, 87, 6, 0.8);
    }

    /** Pierre du Néant : 10 % de dégâts magiques en moins. */
    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        return type == DamageUtil.Type.MAGICAL ? 0.90 : 1;
    }

    @Override public void onTick(Player self) {
        setAutoAttackRange(System.currentTimeMillis() < bladeUntil ? 3.3 : 2.8);
        if (rifts > 0 && System.currentTimeMillis() > riftsUntil) rifts = 0;
        ((R) getAbility(4)).updateCost();
        watchCasts(self);
    }
    /** Passif de Pulsation : un sort lancé par un champion proche se voit à sa recharge qui démarre. */
    private void watchCasts(Player self) {
        Set<String> now = new HashSet<>();
        for (Player p : self.getWorld().getPlayers()) {
            if (p.equals(self) || !Kit.hasChampion(p) || !Kit.alive(p)
                    || p.getLocation().distance(self.getLocation()) > 9) continue;
            for (int i = 1; i <= 4; i++) {
                BaseAbility a = Kit.champ(p).getAbility(i);
                if (a == null || !a.isOnCooldown(p)) continue;
                String key = p.getUniqueId() + ":" + i;
                now.add(key);
                // début de recharge récent seulement : un champion qui arrive ne compte pas
                double total = a.getCurrentCooldown(Kit.stats(p));
                if (!busy.contains(key) && total - a.getRemainingCooldown(p) < 0.6) pulse(self);
            }
        }
        busy.clear(); busy.addAll(now);
    }
    private void pulse(Player self) { if (getLevelSystem().getAbilityRank(3) > 0) getAbility(3).reduceCooldown(self, 0.75); }
    @Override public void onAbilityCast(Player self, int slot) { if (slot != 3) pulse(self); }
    @Override public void onDeath(Player self, Player killer) { rifts = 0; bladeUntil = 0; Fx.clear(bladeShown); }

    class AA extends BasicAttackAbility {
        AA() { super("kassadin", Material.AMETHYST_SHARD, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (bladeHit) { bladeHit = false; return; }
            if (Kit.rank(c, 2) > 0) Kit.magic(c, t, 25 + 0.10 * s.getFinalAP());
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_kassadin", "Orbe du Néant", Material.ENDER_PEARL, AbilitySlot.Q,
                    new double[]{9, 8.5, 8, 7.5, 7}, 7.15, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 95, 125, 155, 185) + 0.80 * s.getFinalAP(); }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 80, 110, 140, 170, 200) + 0.30 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 7.15);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible", NamedTextColor.GRAY); return; }
            double dmg = dmg(s), shield = shield(s) * (1 + s.getHealShieldPower());
            Kit.buff(30, () -> s.addMagicShield(shield), () -> s.addMagicShield(-shield));
            Fx.shield(c, Material.PURPLE_STAINED_GLASS, 30);
            Kit.homing(c, e, 14, Material.ENDER_PEARL, () -> {
                Kit.magic(c, e, dmg);
                Kit.silence(e, 2); // coupe les canalisations
                Fx.sphere(e.getLocation().add(0, 1, 0), 1.1, Material.PURPLE_STAINED_GLASS, 10);
                Fx.scatter(e.getLocation().add(0, 0.6, 0), 1.3, Material.CRYING_OBSIDIAN, 8);
            });
            Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Orbe : %.0f dégâts magiques, interrompt les canalisations. Bouclier de %.0f contre les dégâts magiques (1,5 s).", dmg(s), shield(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_kassadin", "Lame éthérée", Material.AMETHYST_SHARD, AbilitySlot.W,
                    new double[]{7, 7, 7, 7, 7}, 0, 0, DamageType.MAGICAL);
            resourceCost = 1;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            bladeUntil = System.currentTimeMillis() + 5000;
            Fx.clear(bladeShown);
            bladeShown = Fx.itemOn(c, Material.AMETHYST_CLUSTER, 2.7, 0.8, 100);
            Fx.rise(c, Material.PURPLE_STAINED_GLASS, 6);
            EmpoweredAttack.arm(c, 5000, (a, e, normal) -> {
                Fx.clear(bladeShown);
                bladeUntil = 0; bladeHit = true;
                Kit.magic(a, e, dmg(s));
                double missing = getResourceSystem().getMax() - getResourceSystem().getCurrent();
                Kit.resource(a, missing * Kit.at(getLevel(), 0.04, 0.045, 0.05, 0.055, 0.06) * (Kit.isChampion(e) ? 5 : 1));
                Fx.slash(a.getLocation().add(0, 1, 0), Kit.toward(a.getLocation(), e.getLocation()), 3, 110, Material.AMETHYST_BLOCK);
                Fx.cut(e, Material.PURPLE_STAINED_GLASS, 2);
                Fx.rise(a, Material.BLUE_STAINED_GLASS, 5); // mana rendu
                return false;
            });
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : les attaques infligent %.0f dégâts magiques bonus. Actif : la prochaine en inflige %.0f et rend du mana manquant, 5 fois plus sur un champion.",
                    25 + 0.10 * s.getFinalAP(), dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_kassadin", "Pulsation", Material.ECHO_SHARD, AbilitySlot.E,
                    new double[]{21, 20, 19, 18, 17}, 6, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 100, 130, 160, 190) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.50, 0.55, 0.60, 0.65, 0.70);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                for (LivingEntity e : Kit.cone(c, 6.5, 78)) { Kit.magic(c, e, dmg); Kit.slow(e, slow, 20); }
                // Onde qui s'élargit jusqu'au bout du cône
                Location from = c.getLocation();
                Vector dir = Kit.facing(c);
                for (int i = 1; i <= 4; i++) {
                    double r = 1.5 * i;
                    Material m = i % 2 == 0 ? Material.PURPLE_STAINED_GLASS : Material.AMETHYST_BLOCK;
                    Kit.later(i, () -> Fx.slash(from.clone().add(0, 0.7, 0), dir, r, 78, m));
                }
                for (int a = -39; a <= 39; a += 26) Fx.crack(from, dir.clone().rotateAroundY(Math.toRadians(a)), 6, Material.CRYING_OBSIDIAN, 6);
                Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.6f, 1.3f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cône : %.0f dégâts magiques et ralentissement de %.0f%% (1 s). Chaque sort lancé à proximité réduit sa recharge de 0,75 s.",
                    dmg(s), Kit.at(getLevel(), 50, 55, 60, 65, 70));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_kassadin", "Fissure", Material.CHORUS_FRUIT, AbilitySlot.R,
                    new double[]{5, 3.5, 2}, 5, 2.7, DamageType.MAGICAL);
            resourceCost = 40;
            previewCircle(5, 2.7);
        }
        /** Le coût double à chaque cumul : 40, 80, 160, 320, 640. */
        void updateCost() { if (rifts > 0) overrideCost(40 * Math.pow(2, rifts)); else clearCostOverride(); }
        private double base(ChampionStats s) {
            return Kit.at(getLevel(), 80, 95, 110) + 0.50 * s.getFinalAP() + 0.02 * getResourceSystem().getMax();
        }
        private double perStack(ChampionStats s) {
            return Kit.at(getLevel(), 35, 45, 55) + 0.07 * s.getFinalAP() + 0.01 * getResourceSystem().getMax();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = base(s) + rifts * perStack(s);
            rifts = Math.min(4, rifts + 1);
            riftsUntil = System.currentTimeMillis() + 15000;
            Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.8f);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                rift(c.getLocation(), 14);
                Location at = Kit.blink(c, 5);
                Fx.explode(at, 2.7, Material.PURPLE_STAINED_GLASS, Material.CRYING_OBSIDIAN);
                Fx.spikes(at, 2.4, 4 + 2 * rifts, Material.AMETHYST_BLOCK, 8); // plus de cristaux à chaque cumul
                for (LivingEntity e : Kit.enemies(c, at, 2.7)) Kit.magic(c, e, dmg);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Téléportation : %.0f dégâts magiques à l'arrivée. Chaque lancer dans les 15 s ajoute %.0f dégâts et double le coût (4 cumuls).", base(s), perStack(s));
        }
    }
}
