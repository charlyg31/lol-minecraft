package fr.lolmc.champion.impl.mid;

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
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.game.MinionManager;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Viktor, valeurs du wiki LoL. */
public final class Viktor extends BaseChampion {

    // Passif Glorieuse évolution : 100 fragments = 1 amélioration de sort (accroupi + sort)
    private int fragments = 0, spent = 0;
    private final boolean[] augmented = new boolean[5];

    public Viktor() {
        super("viktor", "Viktor", ChampionRole.MID,
                new ChampionStats(600, 53, 0, 23, 30, 0.658, 0, 330, 5.25, 8));
        getStats().setGrowthStats(105, 3, 4.4, 1.3, 0.0211, 0.65);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("viktor", Material.AMETHYST_SHARD, 6.55, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W());
        setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 405, 45, 8, 0.8);
    }

    private int points() { return Math.min(4, fragments / 100) - spent; }

    private void collect(Player c, int n) {
        int before = points();
        fragments += n;
        if (points() > before) {
            Kit.msg(c, "⚙ Amélioration prête : accroupis-toi et lance le sort à améliorer", NamedTextColor.LIGHT_PURPLE);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.3f);
        }
    }
    @Override public void onUnitKill(Player self, LivingEntity victim) {
        String kind = MinionManager.getMinionTypeTag(victim);
        collect(self, Kit.isEpic(victim) || "cannon".equals(kind) || "super".equals(kind) ? 10 : 1);
    }
    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        collect(self, 20);
        ((R) getAbility(4)).feed(victim);
    }

    /** Accroupi avec un point disponible : améliore ce sort au lieu de le lancer. */
    private boolean augment(Player c, int slot) {
        if (!c.isSneaking() || points() <= 0 || augmented[slot]) return false;
        if (slot == 4 && !(augmented[1] && augmented[2] && augmented[3])) {
            Kit.msg(c, "Améliore d'abord les trois autres sorts", NamedTextColor.GRAY);
            return true;
        }
        spent++;
        augmented[slot] = true;
        Kit.msg(c, "⚙ " + getAbility(slot).getName() + " amélioré !", NamedTextColor.LIGHT_PURPLE);
        Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.5f);
        Kit.later(1, () -> refreshSlot(c, slot));
        return true;
    }
    /** Champ gravitationnel amélioré : les autres sorts ralentissent. */
    private void magnetize(LivingEntity e) { if (augmented[2] && Kit.alive(e)) Kit.slow(e, 0.20, 20); }

    private String state(int slot, String effect) {
        return augmented[slot] ? " Amélioré : " + effect : " Fragments : " + fragments + ".";
    }

    class Q extends BaseAbility {
        Q() {
            super("q_viktor", "Siphonnage", Material.LIGHTNING_ROD, AbilitySlot.Q,
                    new double[]{9, 8, 7, 6, 5}, 6, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{45, 50, 55, 60, 65};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 75, 90, 105, 120) + 0.40 * s.getFinalAP(); }
        private double shock(ChampionStats s) { return Kit.at(getLevel(), 20, 45, 70, 95, 120) + s.getFinalAD() + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (augment(c, 1)) { cancelCast(); return; }
            LivingEntity target = Kit.aimed(c, 6.65);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Kit.homing(c, target, 20, Material.AMETHYST_CLUSTER, () -> { Kit.magic(c, target, dmg); magnetize(target); });
            Kit.shield(c, c, (Kit.byLevel(c, 30, 130) + 0.20 * s.getFinalAP()) * (augmented[1] ? 1.6 : 1), 40);
            if (augmented[1]) Kit.speed(c, 0.30, 50);
            EmpoweredAttack.arm(c, 4000, (a, e, normal) -> {
                Kit.magic(a, e, shock(s));
                magnetize(e);
                Kit.impact(e, Material.PURPLE_STAINED_GLASS);
                return true;
            });
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cible : %.0f dégâts magiques, bouclier 2 s, et la prochaine attaque (4 s) inflige %.0f dégâts magiques.", dmg(s), shock(s))
                    + state(1, "bouclier +60 % et +30 % de vitesse 2,5 s.");
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_viktor", "Champ gravitationnel", Material.LODESTONE, AbilitySlot.W,
                    new double[]{17, 16, 15, 14, 13}, 8, 3.4, DamageType.MAGICAL);
            resourceCost = 65;
            previewCircle(8, 3.4);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (augment(c, 2)) { cancelCast(); return; }
            double slow = Kit.at(getLevel(), 0.33, 0.36, 0.39, 0.42, 0.45);
            Location at = Kit.ground(c, 8);
            Stacks gravity = new Stacks(5, 1000);
            Set<UUID> stunned = new HashSet<>();
            Kit.ring(at, 3.4, Material.PURPLE_STAINED_GLASS, 15);
            Kit.later(15, () -> Kit.zone(c, at, 3.4, 90, 5, Material.PURPLE_CONCRETE, in -> {
                for (var e : in) {
                    Kit.slow(e, slow, 20);
                    if (gravity.add(e) < 5 || !stunned.add(e.getUniqueId())) continue;
                    Kit.stun(e, 30);
                    Kit.impact(e, Material.PURPLE_CONCRETE);
                }
            }));
            Kit.sound(c, Sound.BLOCK_BEACON_AMBIENT, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Champ de 4,5 s : ralentit de %.0f%% ; rester dedans 1,25 s étourdit 1,5 s.", Kit.at(getLevel(), 33, 36, 39, 42, 45))
                    + state(2, "les autres sorts ralentissent de 20 % (1 s).");
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_viktor", "Rayon Hextech", Material.END_ROD, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 10.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
            previewLine(10.5, 0.9);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 110, 150, 190, 230) + 0.50 * s.getFinalAP(); }
        private double boom(ChampionStats s) { return Kit.at(getLevel(), 20, 50, 80, 110, 140) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (augment(c, 3)) { cancelCast(); return; }
            double dmg = dmg(s), boom = boom(s);
            Vector dir = Kit.facing(c);
            // Le rayon part juste devant le point visé (5,5 blocs au plus) et continue sur 5 blocs
            Location start = Kit.ground(c, 5.5).subtract(dir.clone().multiply(1));
            Kit.shotFrom(c, start.clone().add(0, 1, 0), dir, 5, 0.45, 10.5, true, Material.END_ROD, null, e -> {
                Kit.magic(c, e, dmg);
                magnetize(e);
                Kit.impact(e, Material.PINK_STAINED_GLASS);
            }, null);
            Kit.beam(start.clone().add(0, 0.2, 0), dir, 5, Material.MAGENTA_STAINED_GLASS, 14);
            Kit.sound(c, Sound.BLOCK_BEACON_DEACTIVATE, 1f, 1.8f);
            if (!augmented[3]) return;
            Kit.later(20, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (var e : Kit.inLine(c, start, dir, 5, 0.9)) { Kit.magic(c, e, boom); magnetize(e); }
                Kit.beam(start.clone().add(0, 0.4, 0), dir, 5, Material.ORANGE_STAINED_GLASS, 8);
                start.getWorld().playSound(start, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rayon qui part du point visé : %.0f dégâts magiques aux ennemis sur la ligne.", dmg(s))
                    + state(3, String.format("explosion 1 s après, %.0f dégâts magiques.", boom(s)));
        }
    }

    class R extends BaseAbility {
        private Location storm;           // centre de la tempête (null : aucune)
        private Player chased;            // champion suivi
        private Location goal;            // sinon, point demandé
        private int left, growth, age;    // ticks restants, agrandissements, âge
        private long start;
        private BukkitTask task;
        private Set<UUID> touched;
        R() {
            super("r_viktor", "Tempête arcanique", Material.CONDUIT, AbilitySlot.R,
                    new double[]{120, 100, 80}, 7, 3.25, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(7, 3.25);
        }
        private double hit(ChampionStats s) { return Kit.at(getLevel(), 100, 175, 250) + 0.60 * s.getFinalAP(); }
        private double bolt(ChampionStats s) { return Kit.at(getLevel(), 65, 105, 145) + 0.35 * s.getFinalAP(); }
        private double radius() { return 3.25 * (1 + 0.40 * growth); }

        /** Tempête améliorée : un champion blessé puis éliminé la fait grandir et durer. */
        void feed(Player victim) {
            if (storm == null || !augmented[4] || growth >= 6 || !touched.contains(victim.getUniqueId())) return;
            growth++;
            left = Math.min(130, left + 60);
        }
        private void finish(Player c, ChampionStats s) {
            task.cancel();
            storm = null; chased = null; goal = null;
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - start) / 1000.0); // compte depuis le lancer
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (storm != null) { // redirection, gratuite
                chased = Kit.aimedChampion(c, 20);
                goal = chased == null ? Kit.ground(c, 20) : null;
                cancelCast();
                return;
            }
            if (augment(c, 4)) { cancelCast(); return; }
            deferCooldown(); overrideCost(0);
            start = System.currentTimeMillis();
            storm = Kit.ground(c, 7);
            left = 130; growth = 0; age = 0;
            touched = new HashSet<>();
            double first = hit(s), bolt = bolt(s);
            for (var e : Kit.enemies(c, storm, radius())) {
                Kit.magic(c, e, first);
                magnetize(e);
                touched.add(e.getUniqueId());
                if (Kit.alive(e) && e instanceof Player p && Kit.isChampion(p)) {
                    Kit.silence(p, 1); // interrompt les canalisations
                    if (chased == null) chased = p;
                }
            }
            Kit.burst(storm, Material.PURPLE_CONCRETE, 3);
            Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.8f, 1.4f);
            task = Kit.repeat(2, 2, 600, i -> {
                left -= 2; age += 2;
                if (left <= 0 || !c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(storm.getWorld())) { finish(c, s); return; }
                move(c);
                if (age % 10 == 0) Kit.ring(storm, radius(), Material.PURPLE_STAINED_GLASS, 11);
                if (age % 20 != 0) return;
                for (var e : Kit.enemies(c, storm, radius())) {
                    touched.add(e.getUniqueId());
                    Kit.magic(c, e, bolt);
                    Kit.impact(e, Material.PURPLE_STAINED_GLASS);
                }
            });
        }
        private void move(Player c) {
            if (chased != null && !Kit.alive(chased)) chased = null;
            if (chased == null && goal == null) { // passe au champion le plus proche
                double best = 10;
                for (Player e : Kit.enemyChampions(c, storm, 10)) {
                    double d = Kit.flatDistance(e.getLocation(), storm);
                    if (Kit.alive(e) && c.canSee(e) && d < best) { best = d; chased = e; }
                }
            }
            Location to = chased != null ? chased.getLocation() : goal;
            if (to == null || !to.getWorld().equals(storm.getWorld())) return;
            if (chased != null) Kit.reveal(c, chased, 10);
            double d = Kit.flatDistance(storm, to), near = 1 - Math.min(1, Kit.flatDistance(storm, c.getLocation()) / 15);
            if (d < 0.1) return;
            double speed = (2 + near) * (augmented[4] ? 1.25 : 1); // plus rapide près de Viktor
            Vector step = Kit.toward(storm, to).multiply(Math.min(d, speed / 10));
            storm.add(step);
            storm.setY(storm.getY() + Math.max(-0.5, Math.min(0.5, to.getY() - storm.getY())));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tempête de 6,5 s : %.0f dégâts magiques puis %.0f par seconde ; elle suit un champion. Relance : la redirige.", hit(s), bolt(s))
                    + state(4, "plus rapide, et chaque champion éliminé l'agrandit et la prolonge.");
        }
    }
}
