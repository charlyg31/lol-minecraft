package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import java.util.ArrayList;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Seraphine, valeurs du wiki LoL. */
public final class Seraphine extends BaseChampion {

    // Passif Présence sur scène. Écho : le 3e sort de base est lancé deux fois. Harmonie : chaque sort
    // donne une note à Seraphine et aux alliés proches, tirées par sa prochaine attaque
    private int echo;
    private final Stacks notes = new Stacks(4, 6000);

    public Seraphine() {
        super("seraphine", "Seraphine", ChampionRole.SUPPORT,
                new ChampionStats(570, 50, 0, 26, 30, 0.669, 0, 330, 5.25, 6.5));
        getStats().setGrowthStats(95, 3, 4.2, 1.3, 0.02, 0.6);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 360, 40, 11.5, 0.95);
    }

    @Override public void onAbilityCast(Player c, int slot) {
        for (Player p : Kit.allies(c, c.getLocation(), 8, true)) notes.add(p);
    }
    @Override public void onTick(Player c) { setLolAttackRange(525 + 25 * notes.get(c)); }
    @Override public void onDeath(Player c, Player killer) { echo = 0; notes.clear(); }

    /** Lance un sort de base, et une seconde fois si l'Écho est prêt. */
    private void play(Player c, Runnable spell) {
        spell.run();
        if (echo < 2) {
            if (++echo == 2) Kit.msg(c, "🎵 Écho prêt : le prochain sort est doublé", NamedTextColor.LIGHT_PURPLE);
            if (echo == 2) Fx.orbit(c, Material.NOTE_BLOCK, 3, 1.1, 40);
            return;
        }
        echo = 0;
        Kit.later(6, () -> { if (Kit.alive(c) && Kit.hasChampion(c)) spell.run(); });
    }

    class AA extends BasicAttackAbility {
        AA() { super("seraphine", Material.PINK_DYE, 6.55, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            int own = notes.consume(c);
            if (own == 0) return;
            double each = Kit.byLevel(c, 4, 25) + 0.04 * s.getFinalAP(), total = own * each;
            for (Player p : Kit.allies(c, c.getLocation(), 8, false)) {
                int n = notes.consume(p);
                total += n * each * 0.25; // notes des alliés : 75 % de dégâts en moins
                if (n > 0) Kit.homingFrom(c, p.getEyeLocation(), t, 18, Material.PINK_DYE, null);
            }
            Kit.magic(c, t, total);
            Fx.scatter(t.getLocation().add(0, 0.8, 0), 1.2, Material.PINK_CONCRETE, 3 + own);
            Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1.5f);
        }
    }

    /** Note de musique, tête en bas et hampe vers le haut. */
    private static List<Part> note(Material m) {
        return List.of(new Part(m, 0, 0, 0, 0.55, 0.42, 0.42), new Part(Material.WHITE_CONCRETE, 0.24, 0.6, 0, 0.1, 1.2, 0.1),
                new Part(Material.WHITE_CONCRETE, 0.45, 1.1, 0, 0.4, 0.22, 0.1), new Part(Material.PINK_STAINED_GLASS, 0, 0, 0, 0.85, 0.7, 0.7, 0.78));
    }

    class Q extends BaseAbility {
        Q() {
            super("q_seraphine", "Note aiguë", Material.NOTE_BLOCK, AbilitySlot.Q, new double[]{8, 7.5, 7, 6.5, 6}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
            previewCircle(9, 3.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 85, 110, 135, 160) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, 9);
            // 0,25 s d'incantation, puis jusqu'à 0,75 s de trajet selon la distance
            int trip = (int) Math.round(15 * Math.min(1, Kit.flatDistance(at, c.getLocation()) / 9)), delay = 5 + trip;
            play(c, () -> {
                Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.6f);
                if (trip > 1) Kit.later(5, () -> {
                    if (!Kit.alive(c)) return;
                    Location eye = c.getEyeLocation();
                    Vector way = at.toVector().subtract(eye.toVector());
                    fly(eye, way, way.length() / trip * 20, way.length(), 1, note(Material.MAGENTA_CONCRETE));
                });
                Kit.blast(c, at, 3.5, delay, Material.MAGENTA_STAINED_GLASS, l -> {
                    // L'onde sonore s'ouvre en anneaux pendant 0,4 s
                    Fx.wave(at, 1.4, Material.PINK_STAINED_GLASS, 8);
                    Kit.later(3, () -> Fx.wave(at, 2.5, Material.LIGHT_BLUE_STAINED_GLASS, 8));
                    for (var e : l) // jusqu'à +75 % selon les PV manquants, sauf sbires
                        Kit.magic(c, e, Kit.isMinion(e) ? dmg : dmg * (1 + 0.75 * (1 - Kit.hpRatio(e))));
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Zone : %.0f dégâts magiques, jusqu'à %.0f selon les PV manquants.", dmg(s), dmg(s) * 1.75);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_seraphine", "Son ambiophonique", Material.JUKEBOX, AbilitySlot.W, new double[]{22}, 0, 8, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
        }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 60, 80, 100, 120, 140) + 0.20 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double shield = shield(s), speed = 0.20 + 0.0002 * s.getFinalAP(), heal = Kit.at(getLevel(), 0.08, 0.10, 0.12, 0.14, 0.16);
            play(c, () -> {
                boolean shielded = s.getShield() > 0;
                Fx.wave(c.getLocation(), 8, Material.PINK_STAINED_GLASS, 14);
                Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_HARP, 1.2f, 1.2f);
                for (Player p : Kit.allies(c, c.getLocation(), 8, true)) {
                    Kit.shield(c, p, shield, 50);
                    // La moitié du bonus s'estompe en 1,25 s, l'autre tient 2,5 s
                    double v = p.equals(c) ? speed : speed * 0.4;
                    Kit.speedDecaying(p, v / 2, 25);
                    Kit.speed(p, v / 2, 50);
                    Fx.shield(p, Material.PINK_STAINED_GLASS, 50);
                    Fx.rise(p, Material.MAGENTA_CONCRETE, 5);
                }
                if (shielded) Kit.later(50, () -> { // déjà protégée : soin à la fin
                    if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                    for (Player p : Kit.allies(c, c.getLocation(), 8, true)) {
                        Kit.heal(c, p, heal * Kit.missingHp(p));
                        Fx.rise(p, Material.LIME_STAINED_GLASS, 8);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Alliés proches et elle : bouclier de %.0f (2,5 s) et vitesse. Si elle a déjà un bouclier, soigne aussi %.0f%% des PV manquants.",
                    shield(s), Kit.at(getLevel(), 8, 10, 12, 14, 16));
        }
    }

    /** Onde de basse : trois barres d'égaliseur en travers de la trajectoire. */
    private static final List<Part> BEAT = List.of(
            new Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, 0, 1.4, 0.9, 0.2), new Part(Material.SEA_LANTERN, 0, 0, 0.1, 0.8, 0.25, 0.3),
            new Part(Material.MAGENTA_STAINED_GLASS, 0, 0, -0.5, 1.1, 0.65, 0.18), new Part(Material.PINK_STAINED_GLASS, 0, 0, -1, 0.75, 0.4, 0.16));

    class E extends BaseAbility {
        E() {
            super("e_seraphine", "Battement", Material.MUSIC_DISC_CAT, AbilitySlot.E, new double[]{11}, 13, 0, DamageType.MAGICAL);
            resourceCost = 60;
            previewLine(13, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 100, 130, 160, 190) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int ticks = (int) Kit.at(getLevel(), 22, 24, 26, 28, 30);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getEyeLocation();
                Vector dir = from.getDirection();
                play(c, () -> {
                    Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_BASS, 1.2f, 0.8f);
                    Fx.Model beat = fly(from, dir, 12, 13, 1, BEAT);
                    Kit.shotFrom(c, from, dir, 13, 0.7, 12, true, null, null, e -> {
                        boolean held = Kit.immobilized(e), slowed = Kit.impaired(e); // état avant ce coup
                        Kit.magic(c, e, Kit.isMinion(e) ? dmg * 0.70 : dmg);
                        if (!Kit.alive(e)) return;
                        Fx.itemOn(e, held || slowed ? Material.JUKEBOX : Material.NOTE_BLOCK, 2.75, 0.7, ticks); // jukebox : clouée sur place
                        Fx.wave(e.getLocation(), 1.1, Material.LIGHT_BLUE_STAINED_GLASS, 7);
                        if (held) Kit.stun(e, ticks); else if (slowed) Kit.root(e, ticks); else Kit.slow(e, 0.99, ticks);
                    }, (l, at) -> beat.remove());
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Onde perçante : %.0f dégâts magiques et ralentissement de 99%% (%.1f s). Cible déjà ralentie : immobilisée ; déjà immobilisée : étourdie.",
                    dmg(s), Kit.at(getLevel(), 1.1, 1.2, 1.3, 1.4, 1.5));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_seraphine", "Bis", Material.AMETHYST_CLUSTER, AbilitySlot.R, new double[]{160, 140, 120}, 13, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(13, 3.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 200, 250) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int ticks = (int) Kit.at(getLevel(), 25, 30, 35);
            Kit.slow(c, 0.95, 20); // 0,5 s d'incantation puis 0,5 s de récupération
            Vector dir = c.getEyeLocation().getDirection();
            lane(c.getLocation(), dir, 13, 3.2, Material.MAGENTA_STAINED_GLASS, 10);
            Fx.rise(c, Material.PINK_STAINED_GLASS, 10);
            Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_BELL, 1.5f, 0.8f);
            Kit.later(10, () -> { if (Kit.alive(c)) wave(c, dir, dmg, ticks); });
        }
        /** Mur de son large de 3,2 blocs : barres d'égaliseur et note géante. */
        private Fx.Model front(Location at) {
            List<Part> l = new ArrayList<>();
            Material[] m = {Material.MAGENTA_STAINED_GLASS, Material.PINK_STAINED_GLASS, Material.LIGHT_BLUE_STAINED_GLASS};
            double[] h = {0.9, 1.6, 2.4, 3, 2.4, 1.6, 0.9};
            for (int i = 0; i < 7; i++) l.add(new Part(m[i % 3], (i - 3) * 0.46, h[i] / 2, -0.12 * Math.abs(i - 3), 0.38, h[i], 0.3));
            l.add(new Part(Material.WHITE_CONCRETE, -0.45, 0.9, 0.35, 0.5, 0.4, 0.3));
            l.add(new Part(Material.WHITE_CONCRETE, 0.45, 0.9, 0.35, 0.5, 0.4, 0.3));
            l.add(new Part(Material.WHITE_CONCRETE, -0.25, 1.5, 0.35, 0.12, 1.2, 0.12));
            l.add(new Part(Material.WHITE_CONCRETE, 0.65, 1.5, 0.35, 0.12, 1.2, 0.12));
            l.add(new Part(Material.WHITE_CONCRETE, 0.2, 2.1, 0.35, 1.02, 0.25, 0.14));
            l.add(new Part(Material.PEARLESCENT_FROGLIGHT, 0, 0.08, -0.4, 3.2, 0.12, 0.6));
            return Fx.model(at.clone().subtract(0, 1.5, 0), at.getYaw(), 1, 202, l);
        }
        /** Vague dont la portée repart de zéro à chaque champion touché, allié ou ennemi. */
        private void wave(Player c, Vector dir, double dmg, int ticks) {
            Location pos = c.getEyeLocation();
            Fx.Model front = front(pos.clone().setDirection(dir));
            Set<UUID> hit = new HashSet<>();
            double[] left = {13};
            BukkitTask[] task = new BukkitTask[1];
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1.5f, 1.2f);
            task[0] = Kit.repeat(0, 1, 200, i -> {
                Location next = pos.clone().add(dir.clone().multiply(0.8));
                if (left[0] <= 0 || !c.isOnline() || !Kit.hasChampion(c) || next.getBlock().getType().isSolid()
                        || fr.lolmc.champion.impl.mid.Yasuo.blocksProjectile(c, pos, next)) { task[0].cancel(); front.remove(); return; }
                left[0] -= 0.8;
                pos.add(dir.clone().multiply(0.8));
                Location at = pos.clone().subtract(0, 1.5, 0);
                front.move(at);
                if (i % 5 == 0) {
                    front.pose(pos.clone().setDirection(dir).getYaw(), 0, i % 10 == 0 ? 1.12 : 0.95, 5); // bat la mesure
                    Fx.scatter(at, 1.6, Material.PINK_CONCRETE, 3);
                }
                List<LivingEntity> foes = Kit.enemies(c, pos, 1.8);
                for (var e : foes) {
                    if (!hit.add(e.getUniqueId())) continue;
                    if (Kit.isChampion(e)) left[0] = 13;
                    Kit.magic(c, e, dmg);
                    if (!Kit.alive(e)) continue;
                    Fx.itemOn(e, Material.PINK_TULIP, 2.75, 0.9, ticks); // charmée
                    Fx.rise(e, Material.PINK_STAINED_GLASS, 6);
                    Kit.reveal(c, e, ticks);
                    Kit.charm(e, c, ticks);
                }
                for (Player p : Kit.allies(c, pos, 2.2, false)) {
                    if (!hit.add(p.getUniqueId())) continue;
                    left[0] = 13;
                    notes.add(p.getUniqueId(), 4);
                    Fx.rise(p, Material.LIGHT_BLUE_STAINED_GLASS, 6);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vague : %.0f dégâts magiques et charme %.2f s. Sa portée se renouvelle à chaque champion touché, allié ou ennemi.",
                    dmg(s), Kit.at(getLevel(), 1.25, 1.5, 1.75));
        }
    }

    /** Modèle qui file droit avec un projectile ; à retirer quand le projectile s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double speed, double range, double scale, List<Part> parts) {
        Location p = from.clone().setDirection(dir);
        Vector step = dir.clone().normalize().multiply(speed / 20);
        int n = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(p, p.getYaw(), scale, n + 2, parts);
        m.pose(p.getYaw(), p.getPitch(), scale, 0);
        Kit.repeat(0, 1, n, i -> m.move(p.add(step)));
        return m;
    }

    /** Bande au sol : montre la ligne touchée jusqu'à l'impact. */
    private static void lane(Location from, Vector dir, double length, double width, Material m, int ticks) {
        Fx.model(from, from.clone().setDirection(dir).getYaw(), 1, ticks, List.of(new Part(m, 0, 0.06, length / 2, width, 0.04, length)));
    }
}
