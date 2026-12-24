package fr.lolmc.champion.impl.support;

import java.util.List;
import java.util.ArrayList;
import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.impl.mid.Yasuo;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Nami, valeurs du wiki LoL. */
public final class Nami extends BaseChampion {

    // E sur soi-même : coups renforcés restants (attaques et sorts)
    private int blessed = 0;
    private long blessedUntil;
    private double blessDmg, blessSlow;
    private final List<Display> blessMark = new ArrayList<>(); // trident au-dessus de Nami tant qu'il reste des coups

    /** Vague de 5 blocs de large : pied bleu, crête qui s'enroule vers l'avant, écume. */
    private static final List<Fx.Part> WAVE = wave();
    private static List<Fx.Part> wave() {
        List<Fx.Part> l = new ArrayList<>();
        for (int k = -2; k <= 2; k++) {
            double h = 2.6 - 0.35 * Math.abs(k);
            l.add(new Fx.Part(Material.BLUE_STAINED_GLASS, k, h / 2, -0.3, 1, h, 0.9, 0.12));
            l.add(new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, k, h * 0.45, -0.9, 1, h * 0.85, 0.7, 0.35));
            l.add(new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, k, h + 0.1, 0.2, 1, 0.5, 1.1, 0.5));
            l.add(new Fx.Part(Material.WHITE_WOOL, k, h - 0.05, 0.75, 0.95, 0.3, 0.35, 0.6));
        }
        return l;
    }
    private static final List<Fx.Part> BUBBLE = List.of(new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, 0, 1, 1, 1), new Fx.Part(Material.WHITE_STAINED_GLASS, 0, 0, 0, 0.8, 0.8, 0.8, 0.78));

    public Nami() {
        super("nami", "Nami", ChampionRole.SUPPORT,
                new ChampionStats(560, 54, 0, 29, 30, 0.644, 0, 335, 5.5, 5.5));
        getStats().setGrowthStats(88, 3.1, 5.2, 1.3, 0.0261, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 365, 43, 11.5, 0.4);
    }

    /** Passif Déferlantes : un sort qui touche un allié l'accélère (dégressif, 1,5 s). */
    private void surge(Player ally, double mult) {
        if (!Kit.hasChampion(ally)) return;
        double flat = (100 + 0.25 * getStats().getFinalAP()) * mult;
        Kit.speedDecaying(ally, flat / Math.max(1, Kit.stats(ally).getFinalMovementSpeed()), 30);
    }

    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (blessed <= 0 || System.currentTimeMillis() > blessedUntil || !Kit.alive(target)) return;
        if (--blessed <= 0) Fx.clear(blessMark);
        bless(self, target, blessDmg, blessSlow);
    }
    @Override public void onDeath(Player self, Player killer) { blessed = 0; Fx.clear(blessMark); }

    private void bless(Player source, LivingEntity t, double dmg, double slow) {
        Kit.magic(source, t, dmg);
        Kit.slow(t, slow, 20);
        Fx.cut(t, Material.LIGHT_BLUE_STAINED_GLASS, 1);
        Fx.scatter(t.getLocation(), 1, Material.BLUE_STAINED_GLASS, 6);
    }

    class AA extends BasicAttackAbility {
        AA() { super("nami", Material.HEART_OF_THE_SEA, 6.8, DamageType.MAGICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_nami", "Prison aqueuse", Material.WATER_BUCKET, AbilitySlot.Q,
                    new double[]{12, 11, 10, 9, 8}, 8.5, 2, DamageType.MAGICAL);
            resourceCost = 60;
            previewCircle(8.5, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 90, 145, 200, 255, 310) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, 8.5);
            Kit.blast(c, at, 2, 20, Material.LIGHT_BLUE_STAINED_GLASS, l -> {
                Fx.explode(at, 2, Material.LIGHT_BLUE_STAINED_GLASS, Material.BLUE_STAINED_GLASS);
                l.forEach(e -> {
                    Kit.magic(c, e, dmg);
                    if (!Kit.alive(e)) return;
                    Kit.knockup(e, 30);
                    Fx.shield(e, Material.LIGHT_BLUE_STAINED_GLASS, 30); // enfermé dans la bulle
                    Kit.reveal(c, e, 30);
                });
                Kit.allies(c, at, 2.25, true).forEach(a -> surge(a, 1));
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_SPLASH, 1f, 0.7f);
            });
            // La bulle vole en cloche et touche le sol au moment de l'impact
            Location from = c.getEyeLocation();
            Vector path = at.toVector().subtract(from.toVector());
            Fx.Model bubble = Fx.model(from, 0, 0.5, 22, BUBBLE);
            Kit.later(1, () -> bubble.pose(60, 30, 1.6, 18));
            Kit.repeat(0, 1, 20, i -> {
                double p = (i + 1) / 20.0;
                if (i >= 19) bubble.remove();
                else bubble.move(from.clone().add(path.clone().multiply(p)).add(0, Math.sin(Math.PI * p) * 3, 0));
            });
            Kit.sound(c, Sound.ENTITY_FISHING_BOBBER_THROW, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bulle : %.0f dégâts magiques et ennemis suspendus en l'air 1,5 s. Accélère les alliés touchés.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_nami", "Flux et reflux", Material.PRISMARINE_CRYSTALS, AbilitySlot.W,
                    new double[]{10, 10, 10, 10, 10}, 7.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 95, 130, 165, 200) + 0.50 * s.getFinalAP(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 55, 80, 105, 130, 155) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player first = Kit.aimedChampion(c, 7.9);
            if (first == null) first = Kit.aimedAllyOrSelf(c, 7.9);
            bounce(c, c.getEyeLocation(), first, 0, dmg(s), heal(s), -0.20 + 0.0015 * s.getFinalAP(), new HashSet<>());
            Kit.sound(c, Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 0.8f, 1.3f);
        }
        /** Trois touches au plus, en alternant alliés et ennemis ; chaque rebond change l'efficacité. */
        private void bounce(Player c, Location from, Player to, int n, double dmg, double heal, double step, Set<UUID> hit) {
            hit.add(to.getUniqueId());
            Kit.homingFrom(c, from, to, n == 0 ? 25 : 15, Material.LIGHT_BLUE_STAINED_GLASS, () -> {
                if (!Kit.hasChampion(c) || !Kit.hasChampion(to)) return;
                boolean enemy = !to.equals(c) && Kit.isEnemy(c, to);
                double mult = Math.max(0, 1 + n * step);
                if (enemy) { Kit.magic(c, to, dmg * mult); Fx.cut(to, Material.BLUE_STAINED_GLASS, 2); Fx.scatter(to.getLocation(), 1.3, Material.LIGHT_BLUE_STAINED_GLASS, 8); }
                else { Kit.heal(c, to, heal * mult); surge(to, 1); Fx.rise(to, Material.LIGHT_BLUE_STAINED_GLASS, 6); Fx.rise(to, Material.LIME_STAINED_GLASS, 6); }
                to.getWorld().playSound(to.getLocation(), Sound.ENTITY_GENERIC_SPLASH, 0.6f, 1.5f);
                if (n >= 2) return;
                Player next = null; double best = 8;
                for (Player p : enemy ? Kit.allies(c, to.getLocation(), 8, true) : Kit.enemyChampions(c, to.getLocation(), 8)) {
                    double d = p.getLocation().distance(to.getLocation());
                    if (!hit.contains(p.getUniqueId()) && Kit.alive(p) && d <= best && (!enemy ? c.canSee(p) : true)) { best = d; next = p; }
                }
                if (next != null) bounce(c, to.getEyeLocation(), next, n + 1, dmg, heal, step, hit);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Courant qui rebondit deux fois entre alliés et ennemis : soigne de %.0f ou inflige %.0f dégâts magiques, puis change d'efficacité (%+.0f%%) à chaque rebond.",
                    heal(s), dmg(s), -20 + 0.15 * s.getFinalAP());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_nami", "Bénédiction de l'Aquamancienne", Material.TRIDENT, AbilitySlot.E,
                    new double[]{11, 11, 11, 11, 11}, 8, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{55, 60, 65, 70, 75};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 20, 35, 50, 65, 80) + 0.20 * s.getFinalAP(); }
        private double slow(ChampionStats s) { return Kit.at(getLevel(), 0.15, 0.20, 0.25, 0.30, 0.35) + 0.0005 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAllyOrSelf(c, 8.65);
            double dmg = dmg(s), slow = slow(s);
            surge(ally, 1);
            Kit.ring(ally.getLocation(), 1.2, Material.BLUE_STAINED_GLASS, 12);
            Fx.rise(ally, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            List<Display> mark = ally.equals(c) ? blessMark : new ArrayList<>();
            Fx.clear(mark);
            mark.addAll(Fx.itemOn(ally, Material.TRIDENT, 2.8, 0.7, 120));
            Kit.sound(ally, Sound.ITEM_TRIDENT_RIPTIDE_1, 0.7f, 1.4f);
            if (ally.equals(c)) {
                blessed = 3; blessDmg = dmg; blessSlow = slow;
                blessedUntil = System.currentTimeMillis() + 6000;
                return;
            }
            Kit.msg(ally, "🌊 Tes 3 prochaines attaques sont renforcées", NamedTextColor.AQUA);
            // Allié : ses attaques de base sont renforcées une par une, sans prendre la place
            // d'une attaque déjà renforcée par ses propres sorts
            int[] left = {3};
            long until = System.currentTimeMillis() + 6000;
            long[] next = {0};
            Kit.repeat(0, 2, 60, i -> {
                long now = System.currentTimeMillis();
                if (left[0] <= 0 || now < next[0] || !Kit.alive(ally) || !Kit.hasChampion(ally) || EmpoweredAttack.isArmed(ally.getUniqueId())) return;
                next[0] = now + 200;
                EmpoweredAttack.arm(ally, Math.max(1, until - now), (a, e, normal) -> {
                    if (left[0]-- <= 0) return false;
                    if (left[0] == 0) Fx.clear(mark);
                    // Réarmer remet à zéro le délai d'attaque : attendre que l'allié puisse frapper de nouveau
                    next[0] = System.currentTimeMillis() + (long) (1000 / Math.max(0.1, Kit.stats(a).getFinalAttackSpeed()));
                    bless(Kit.hasChampion(c) ? c : a, e, dmg, slow);
                    return false;
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Renforce les 3 prochains coups d'un allié ou de Nami (6 s) : +%.0f dégâts magiques et ralentissement de %.0f%% (1 s).",
                    dmg(s), slow(s) * 100);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_nami", "Raz-de-marée", Material.NAUTILUS_SHELL, AbilitySlot.R,
                    new double[]{120, 110, 100}, 27.5, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(27.5, 5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c), side = dir.clone().rotateAroundY(Math.PI / 2);
            Kit.slow(c, 0.95, 10);
            Fx.wave(c.getLocation(), 2.5, Material.BLUE_STAINED_GLASS, 10); // l'eau se rassemble
            Fx.rise(c, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Location pos = c.getLocation();
                Set<UUID> hit = new HashSet<>();
                boolean[] stopped = {false};
                Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_3, 1.5f, 0.6f);
                float yaw = pos.clone().setDirection(dir).getYaw();
                Fx.Model water = Fx.model(pos, yaw, 0.3, 72, WAVE);
                Kit.later(1, () -> water.pose(yaw, 0, 1, 6));
                Kit.repeat(0, 1, 66, i -> { // 8,5 blocs/s ; la vague passe à travers les murs
                    if (stopped[0] || i >= 65 || !c.isOnline() || !Kit.hasChampion(c)) { water.remove(); return; }
                    Location from = pos.clone().add(0, 1, 0);
                    pos.add(dir.clone().multiply(0.425));
                    if (Yasuo.blocksProjectile(c, from, pos.clone().add(0, 1, 0))) { stopped[0] = true; return; }
                    water.move(pos);
                    if (i % 12 == 0) {
                        Fx.scatter(pos, 2.4, Material.WHITE_STAINED_GLASS, 6);
                        pos.getWorld().playSound(pos, Sound.ENTITY_GENERIC_SPLASH, 1f, 0.5f);
                    }
                    double travelled = (i + 1) * 0.425;
                    Location edge = pos.clone().subtract(side.clone().multiply(2.5));
                    for (var e : Kit.inLine(c, edge, side, 5, 0.6)) {
                        if (!hit.add(e.getUniqueId())) continue;
                        Kit.magic(c, e, dmg);
                        if (!Kit.alive(e)) continue;
                        Kit.knockup(e, 10);
                        Kit.slow(e, 0.70, (int) (40 + 40 * Math.min(1, travelled / 27.5)));
                    }
                    for (Player a : Kit.allies(c, pos, 2.7, true)) if (hit.add(a.getUniqueId())) surge(a, 2);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vague géante : %.0f dégâts magiques, ennemis projetés en l'air puis ralentis de 70%% (2 à 4 s selon la distance). Accélère fortement les alliés.", dmg(s));
        }
    }
}
