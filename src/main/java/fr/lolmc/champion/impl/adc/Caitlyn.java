package fr.lolmc.champion.impl.adc;

import org.bukkit.util.Vector;
import org.bukkit.entity.Display;
import org.bukkit.Location;
import java.util.ArrayList;
import java.util.List;
import fr.lolmc.champion.impl.mid.Yasuo;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Fx;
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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Caitlyn, valeurs du wiki LoL. */
public final class Caitlyn extends BaseChampion {

    // Passif Tir en pleine tête : la 6e attaque inflige des dégâts bonus ; une cible piégée ou prise
    // dans le filet donne un tir en pleine tête immédiat
    private int count = 0;
    private final Map<UUID, Double> exposed = new HashMap<>(); // cible → dégâts bonus du piège
    private final Deque<Snare> traps = new ArrayDeque<>();
    private final Map<UUID, Long> trapImmune = new HashMap<>(); // cible piégée → fin de l'immunité aux autres pièges
    private final List<Display> loaded = new ArrayList<>();     // balle au-dessus de la tête : tir en pleine tête prêt

    /** Balle : douille cuivrée et pointe. */
    private static final List<Fx.Part> BULLET = List.of(new Fx.Part(Material.WAXED_COPPER_BLOCK, 0, 0, 0, 0.35, 0.35, 0.9), new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0.6, 0.2, 0.2, 0.35),
            new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0, -1, 0.5, 0.5, 1.4));
    /** Grosse balle du Tir chirurgical, avec ailettes et traînée rouge. */
    private static final List<Fx.Part> ACE = List.of(new Fx.Part(Material.IRON_BLOCK, 0, 0, 0, 0.4, 0.4, 1.2), new Fx.Part(Material.GOLD_BLOCK, 0, 0, 0.75, 0.25, 0.25, 0.4), new Fx.Part(Material.WAXED_COPPER_BLOCK, 0, 0, -0.5, 0.52, 0.52, 0.25),
            new Fx.Part(Material.RED_CONCRETE, 0, 0, -0.75, 0.8, 0.08, 0.4), new Fx.Part(Material.RED_CONCRETE, 0, 0, -0.75, 0.08, 0.8, 0.4), new Fx.Part(Material.RED_STAINED_GLASS, 0, 0, -1.9, 0.35, 0.35, 2.2));
    /** Filet déployé, face à sa course. */
    private static final List<Fx.Part> NET = List.of(new Fx.Part(Material.WHITE_WOOL, 0, 0, 0, 1.4, 0.07, 0.07), new Fx.Part(Material.WHITE_WOOL, 0, 0.45, 0, 1.4, 0.07, 0.07), new Fx.Part(Material.WHITE_WOOL, 0, -0.45, 0, 1.4, 0.07, 0.07),
            new Fx.Part(Material.WHITE_WOOL, 0, 0, 0, 0.07, 1.4, 0.07), new Fx.Part(Material.WHITE_WOOL, 0.45, 0, 0, 0.07, 1.4, 0.07), new Fx.Part(Material.WHITE_WOOL, -0.45, 0, 0, 0.07, 1.4, 0.07),
            new Fx.Part(Material.IRON_BLOCK, 0.7, 0.7, 0, 0.18, 0.18, 0.18), new Fx.Part(Material.IRON_BLOCK, -0.7, 0.7, 0, 0.18, 0.18, 0.18), new Fx.Part(Material.IRON_BLOCK, 0.7, -0.7, 0, 0.18, 0.18, 0.18), new Fx.Part(Material.IRON_BLOCK, -0.7, -0.7, 0, 0.18, 0.18, 0.18));
    /** Mâchoires du piège, ouvertes autour du plateau. */
    private static final List<Fx.Part> JAWS = List.of(new Fx.Part(Material.WAXED_COPPER_BLOCK, 0, 0.2, 0.55, 1.1, 0.1, 0.3, -0.7), new Fx.Part(Material.WAXED_COPPER_BLOCK, 0, 0.2, -0.55, 1.1, 0.1, 0.3, 0.7),
            new Fx.Part(Material.IRON_BLOCK, 0.35, 0.38, 0.65, 0.1, 0.25, 0.1), new Fx.Part(Material.IRON_BLOCK, -0.35, 0.38, 0.65, 0.1, 0.25, 0.1),
            new Fx.Part(Material.IRON_BLOCK, 0.35, 0.38, -0.65, 0.1, 0.25, 0.1), new Fx.Part(Material.IRON_BLOCK, -0.35, 0.38, -0.65, 0.1, 0.25, 0.1));

    /** Piège posé et son modèle ; reste en place si celui qui marche dessus est encore immunisé. */
    private final class Snare {
        private final Fx.Model model;
        private final Location at;
        private final long end;
        private Kit.Trap trap;
        Snare(Player c, Location at, int life, double bonus) {
            this.at = at;
            end = System.currentTimeMillis() + life * 50L;
            model = Fx.model(at, c.getLocation().getYaw(), 0.9, life, JAWS);
            set(c, 20, life, bonus);
            Kit.repeat(20, 20, life / 20, i -> { if (!active()) model.remove(); });
        }
        private void set(Player c, int arm, int life, double bonus) {
            trap = Kit.trap(c, at, 0.8, arm, life, Material.IRON_TRAPDOOR, true, e -> {
                long now = System.currentTimeMillis();
                if (trapImmune.getOrDefault(e.getUniqueId(), 0L) > now) { // déjà piégé il y a moins de 3 s
                    int left = (int) ((end - now) / 50);
                    if (left > 10) set(c, 10, left, bonus); else model.remove();
                    return;
                }
                model.remove();
                trapImmune.put(e.getUniqueId(), now + 3000);
                Kit.root(e, 30);
                Kit.reveal(c, e, 60);
                Fx.spikes(e.getLocation(), 0.8, 8, Material.IRON_BLOCK, 24); // les mâchoires se referment
                Fx.itemOn(e, Material.TARGET, 2.7, 0.6, 60);
                e.getWorld().playSound(e.getLocation(), Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 1.2f, 0.7f);
                exposed.put(e.getUniqueId(), bonus);
                Kit.later(60, () -> exposed.remove(e.getUniqueId(), bonus));
            });
        }
        boolean active() { return trap.active(); }
        void remove() { trap.remove(); model.remove(); }
    }

    /** Modèle qui vole en ligne droite avec son projectile, jusqu'à la portée ou jusqu'à {@code done[0]}. */
    private static void fly(Location from, Vector dir, double speed, double range, boolean[] done, List<Fx.Part> parts) {
        if (dir.lengthSquared() < 1e-9) return;
        Vector d = dir.clone().normalize();
        Location at = from.clone().setDirection(d);
        double step = speed / 20;
        int n = (int) Math.ceil(range / step);
        Fx.Model m = Fx.model(from, at.getYaw(), 1, n + 5, parts);
        m.pose(at.getYaw(), at.getPitch(), 1, 1);
        Kit.repeat(0, 1, n + 1, i -> {
            if (done[0] || i >= n) { m.remove(); return; }
            m.move(from.clone().add(d.clone().multiply(Math.min(range, (i + 1) * step))));
        });
    }


    public Caitlyn() {
        super("caitlyn", "Caitlyn", ChampionRole.ADC,
                new ChampionStats(580, 62, 0, 27, 33, 0.681, 0, 325, 6.5, 3.5));
        getStats().setGrowthStats(107, 3.8, 4.7, 1.1, 0.04, 0.55);
        setLolAttackRange(650);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.5, ResourceSystem.ResourceType.MANA, 315, 40, 7.4, 0.7);
    }

    private double headshot(Player c, LivingEntity t) {
        double pct = Kit.isChampion(t) ? Kit.byStep(c, new int[]{7, 13}, 0.60, 0.70, 0.80) : 1.10;
        return (pct + 0.80 * Math.min(1, getStats().getFinalCritChance())) * getStats().getFinalAD();
    }

    @Override public void onDeath(Player self, Player killer) { Fx.clear(loaded); }

    class AA extends BasicAttackAbility {
        AA() { super("caitlyn", Material.CROSSBOW, 7.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            Double bonus = exposed.remove(t.getUniqueId());
            if (bonus == null && ++count < 6) {
                if (count == 5) { Fx.clear(loaded); loaded.addAll(Fx.itemOn(c, Material.SPECTRAL_ARROW, 2.7, 0.6, 200)); }
                return;
            }
            if (bonus == null) { count = 0; bonus = 0.0; Fx.clear(loaded); }
            Kit.phys(c, t, headshot(c, t) + bonus);
            Vector v = t.getLocation().add(0, 1.6, 0).toVector().subtract(c.getEyeLocation().toVector());
            if (v.lengthSquared() > 1) Fx.beam(c.getEyeLocation().subtract(0, 0.3, 0), v, v.length(), 0.25, Material.GOLD_BLOCK, Material.ORANGE_STAINED_GLASS, 7);
            Fx.scatter(t.getLocation().add(0, 1, 0), 1, Material.ORANGE_CONCRETE, 8);
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 1.4f);
            Kit.msg(c, "🎯 Tir en pleine tête !", NamedTextColor.GOLD);
        }
    }

    class Q extends BaseAbility {
        private static final double[] BASE = {50, 95, 140, 185, 230}, AD = {1.25, 1.45, 1.65, 1.85, 2.05};
        Q() {
            super("q_caitlyn", "Pacificateur de Piltover", Material.SPYGLASS, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 13, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{55, 60, 65, 70, 75};
            previewLine(13, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), BASE) + Kit.at(getLevel(), AD) * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.slow(c, 0.95, 12); // immobile pendant le tir
            Vector dir = c.getEyeLocation().getDirection(); // direction fixée au lancer, montrée par le viseur
            Fx.beam(c.getEyeLocation().subtract(0, 0.4, 0), dir, 13, 0.12, Material.ORANGE_STAINED_GLASS, null, 12);
            Kit.sound(c, Sound.ITEM_CROSSBOW_LOADING_START, 1f, 0.7f);
            Kit.later(12, () -> {
                if (!Kit.alive(c)) return;
                boolean[] first = {true}, done = {false};
                Location eye = c.getEyeLocation();
                fly(eye, dir, 22, 13, done, BULLET);
                Fx.scatter(c.getLocation().add(Kit.flat(dir)).add(0, 1, 0), 0.9, Material.ORANGE_CONCRETE, 7);
                Kit.shotFrom(c, eye, dir, 13, 0.6, 22, true, null, null, e -> {
                    Fx.cut(e, Material.ORANGE_STAINED_GLASS, 2);
                    Kit.phys(c, e, first[0] || exposed.containsKey(e.getUniqueId()) ? dmg : dmg * 0.6);
                    first[0] = false;
                }, (l, at) -> done[0] = true);
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Balle perforante : %.0f dégâts physiques au premier ennemi, 60%% aux suivants.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_caitlyn", "Piège à yordles", Material.IRON_TRAPDOOR, AbilitySlot.W,
                    new double[]{26, 22, 18, 14, 10}, 8, 0, DamageType.PHYSICAL);
            resourceCost = 20; maxCharges = 3; chargeLockout = 0.5;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int max = (int) Kit.at(getLevel(), 3, 3, 4, 4, 5);
            maxCharges = max;
            double bonus = Kit.at(getLevel(), 35, 80, 125, 170, 215) + 0.30 * s.getBonusAD();
            traps.removeIf(x -> !x.active());
            while (traps.size() >= max) traps.poll().remove();
            traps.add(new Snare(c, Kit.ground(c, 8), (int) Kit.at(getLevel(), 600, 700, 800, 900, 1000), bonus));
            Kit.sound(c, Sound.BLOCK_IRON_TRAPDOOR_OPEN, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Piège, armé après 1 s : le premier champion ennemi est immobilisé 1,5 s et révélé ; la prochaine attaque contre lui est un tir en pleine tête renforcé.";
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_caitlyn", "Filet calibre 90", Material.COBWEB, AbilitySlot.E,
                    new double[]{16, 14, 12, 10, 8}, 8, 0, DamageType.MAGICAL);
            resourceCost = 75;
            previewLine(8, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 130, 180, 230, 280) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            boolean[] done = {false};
            fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 16, 8, done, NET);
            Kit.shot(c, 8, 0.7, 16, false, null, e -> {
                Fx.itemOn(e, Material.COBWEB, 1, 1.6, 20); // pris dans le filet
                Kit.magic(c, e, dmg);
                Kit.slow(e, 0.50, 20);
                exposed.putIfAbsent(e.getUniqueId(), 0.0);
                Kit.later(36, () -> exposed.remove(e.getUniqueId(), 0.0));
            }, (l, at) -> done[0] = true);
            Fx.trail(c, Material.WHITE_STAINED_GLASS, 8);
            Kit.dash(c, c.getLocation().subtract(Kit.facing(c).multiply(3.9)), 10, null);
            Kit.sound(c, Sound.ITEM_CROSSBOW_SHOOT, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Filet : %.0f dégâts magiques et ralentissement de 50%% (1 s). Caitlyn recule.", dmg(s));
        }
    }

    class R extends BaseAbility {
        private boolean aiming = false;
        R() {
            super("r_caitlyn", "Tir chirurgical", Material.TARGET, AbilitySlot.R,
                    new double[]{90, 90, 90}, 35, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) {
            return (Kit.at(getLevel(), 300, 475, 650) + s.getBonusAD()) * (1 + 0.30 * Math.min(1, s.getFinalCritChance()));
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (aiming) { cancelCast(); return; }
            Player target = Kit.aimedChampion(c, 35);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            deferCooldown();
            aiming = true;
            Kit.reveal(c, target, 50);
            List<Display> aim = new ArrayList<>(Fx.ringOn(target, 0.9, Material.RED_STAINED_GLASS, 60)); // viseur sur la cible
            aim.addAll(Fx.itemOn(target, Material.TARGET, 2.8, 0.9, 60));
            Kit.sound(c, Sound.ITEM_SPYGLASS_USE, 1f, 0.6f);
            Kit.msg(target, "🎯 Caitlyn te vise !", NamedTextColor.RED);
            Kit.channel(c, 27, 5, true, i -> { // laser de visée
                if (!Stealth.is(target)) Fx.link(c, target, Material.RED_STAINED_GLASS, 0.07, 6);
            }, done -> {
                aiming = false;
                triggerCooldown(c, s);
                if (!done || !Kit.alive(target)) { Fx.clear(aim); reduceCooldown(c, getRemainingCooldown(c) - 5); return; } // annulé : 5 s
                // Un autre champion ennemi sur la trajectoire intercepte la balle
                chase(c, target, dmg(s), aim);
                Fx.scatter(c.getLocation().add(Kit.facing(c)).add(0, 1, 0), 1.2, Material.RED_CONCRETE, 10);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.6f);
            });
        }
        /** La balle suit sa cible (32 blocs/s) et frappe le premier champion ennemi qu'elle rencontre. */
        private void chase(Player c, Player target, double dmg, List<Display> aim) {
            Location pos = c.getEyeLocation();
            Fx.Model ball = Fx.model(pos, pos.getYaw(), 1, 82, ACE);
            boolean[] over = {false};
            Kit.repeat(0, 1, 80, i -> {
                if (over[0]) return;
                if (i >= 79 || !c.isOnline() || !Kit.hasChampion(c) || !Kit.alive(target) || !target.getWorld().equals(pos.getWorld())) {
                    over[0] = true; ball.remove(); Fx.clear(aim); return;
                }
                Vector to = target.getLocation().add(0, 1, 0).toVector().subtract(pos.toVector());
                double left = Math.min(1.6, to.length());
                Vector dir = to.lengthSquared() < 1e-6 ? Kit.facing(c) : to.normalize();
                for (; left > 1e-6 && !over[0]; left -= 0.4) {
                    Location next = pos.clone().add(dir.clone().multiply(Math.min(0.4, left)));
                    if (Yasuo.blocksProjectile(c, pos, next)) { over[0] = true; break; }
                    pos.add(dir.clone().multiply(Math.min(0.4, left)));
                    for (Player p : Kit.enemyChampions(c, pos, 2.5)) {
                        if (!Kit.alive(p) || p.getLocation().add(0, 1, 0).distance(pos) > 0.9) continue;
                        over[0] = true;
                        Kit.phys(c, p, dmg);
                        Fx.explode(p.getLocation(), 1.8, Material.RED_STAINED_GLASS, Material.WAXED_COPPER_BLOCK);
                        Fx.cut(p, Material.RED_CONCRETE, 3);
                        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.4f);
                        break;
                    }
                }
                if (over[0] || pos.distance(target.getLocation().add(0, 1, 0)) < 0.2) { over[0] = true; ball.remove(); Fx.clear(aim); return; }
                Location face = pos.clone().setDirection(dir);
                ball.move(pos);
                ball.pose(face.getYaw(), face.getPitch(), 1, 1);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vise un champion pendant 1,4 s puis tire une balle qui le suit : %.0f dégâts physiques. Un autre champion peut intercepter la balle.", dmg(s));
        }
    }
}
