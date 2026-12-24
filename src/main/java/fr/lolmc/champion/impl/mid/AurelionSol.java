package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.game.MinionManager;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Aurelion Sol, valeurs du wiki LoL. */
public final class AurelionSol extends BaseChampion {

    // Passif Créateur cosmique : poussière d'étoiles permanente qui améliore les sorts
    private int stardust = 0;
    private int gathered = 0;      // récoltée depuis le dernier ultime (75 : version améliorée)
    private final Map<UUID, Long> damaged = new HashMap<>(); // champions blessés récemment

    public AurelionSol() {
        super("aurelionsol", "Aurelion Sol", ChampionRole.MID,
                new ChampionStats(600, 58, 0, 22, 30, 0.625, 0, 340, 5.5, 5.5));
        getStats().setGrowthStats(90, 3.2, 4, 1.3, 0.015, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 530, 40, 8, 0.75);
    }

    private Q q() { return (Q) getAbility(1); }
    private W w() { return (W) getAbility(2); }

    private void gain(Player c, int n) {
        stardust += n;
        if (Kit.rank(c, 4) > 0 && gathered < 75 && (gathered += n) >= 75)
            Kit.msg(c, "🌌 Apocalypse est prête !", NamedTextColor.GOLD);
    }
    /** Rayon (blocs) dont la surface grandit avec la poussière d'étoiles. */
    private double radius(double base, double perStack) { return Math.sqrt(base * base + perStack * perStack * stardust) / 100; }
    private static double reach(Player c) { return Kit.byLevel(c, 7.5, 9.2); }

    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (Kit.isChampion(target)) damaged.put(target.getUniqueId(), System.currentTimeMillis());
    }
    /** Élimination dans les 3 s : 90 % de la recharge du Vol astral rendue. */
    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (System.currentTimeMillis() - damaged.getOrDefault(victim.getUniqueId(), 0L) <= 3000)
            w().reduceCooldown(self, 0.90 * w().getCurrentCooldown(getStats()));
    }
    @Override public void onAbilityCast(Player self, int slot) { if (slot >= 3) q().end(self); }
    @Override public void onDeath(Player self, Player killer) { q().end(self); }

    class AA extends BasicAttackAbility {
        AA() { super("aurelionsol", Material.NETHER_STAR, 6.8, DamageType.MAGICAL); }
    }

    class Q extends BaseAbility {
        private BukkitTask breath;
        private UUID lastTarget;
        private int focus;       // huitièmes de seconde passés sur la même cible
        private int grounded;    // ticks de souffle hors vol
        private Location anchor;
        Q() {
            super("q_aurelionsol", "Souffle de lumière", Material.AMETHYST_SHARD, AbilitySlot.Q,
                    new double[]{3, 3, 3, 3, 3}, 9.2, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{30, 35, 40, 45, 50};
            previewLine(9.2, 1.2);
        }
        private double flat() { return Kit.at(getLevel(), 45, 60, 75, 90, 105); }
        private double burst(ChampionStats s) { return Kit.at(getLevel(), 60, 70, 80, 90, 100) + 0.30 * s.getFinalAP(); }
        boolean active() { return breath != null; }
        void end(Player c) {
            if (breath == null) return;
            breath.cancel(); breath = null;
            clearCostOverride();
            if (!w().flying()) triggerCooldown(c, getStats()); // aucune recharge pendant le vol
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (breath != null) { end(c); return; }
            overrideCost(0);
            focus = 0; grounded = 0; lastTarget = null; anchor = null;
            int limit = getLevel() >= 5 ? 3200 : 65;
            double mana = Kit.at(getLevel(), 7.5, 8.75, 10, 11.25, 12.5);
            var cc = LolPlugin.getInstance().getCCManager();
            breath = Kit.repeat(0, 1, 3200, i -> {
                if (i >= 3199 || !Kit.alive(c) || !Kit.hasChampion(c) || !cc.canCastAbility(c.getUniqueId())) { end(c); return; }
                if (w().flying()) anchor = null;
                else {
                    if (++grounded > limit) { end(c); return; }
                    hold(c);
                }
                if ((i + 1) * 2 / 5 == i * 2 / 5) return; // brûle tous les 0,125 s
                if (getResourceSystem().getCurrent() < mana / 2) { end(c); return; }
                Kit.resource(c, -mana / 2);
                burn(c, s);
            });
        }
        /** Immobile pendant le souffle, sauf en vol. */
        private void hold(Player c) {
            if (anchor == null) { anchor = c.getLocation().clone(); return; }
            if (Kit.flatDistance(anchor, c.getLocation()) <= 0.2) return;
            Location back = anchor.clone(); back.setY(c.getLocation().getY());
            back.setYaw(c.getLocation().getYaw()); back.setPitch(c.getLocation().getPitch());
            c.teleport(back);
        }
        /** Un huitième de seconde de souffle : premier ennemi touché, puis moitié des dégâts autour de lui. */
        private void burn(Player c, ChampionStats s) {
            Vector eye = c.getEyeLocation().toVector(), dir = c.getEyeLocation().getDirection();
            double range = reach(c), best = range + 0.65;
            LivingEntity first = null;
            for (var e : Kit.enemies(c, c.getLocation(), range + 1)) {
                Vector to = e.getLocation().add(0, 1, 0).toVector().subtract(eye);
                double along = to.dot(dir);
                if (along < 0 || along > best || to.subtract(dir.clone().multiply(along)).length() > 1.1 || !c.hasLineOfSight(e)) continue;
                best = along; first = e;
            }
            // Feu stellaire : cœur blanc dans une gaine bleue, arrêté par la première cible
            Fx.beam(c.getEyeLocation().subtract(0, 0.45, 0).add(dir.clone().multiply(0.5)), dir, Math.max(1, (first == null ? range : best) - 0.5),
                    0.8, Material.SEA_LANTERN, Material.LIGHT_BLUE_STAINED_GLASS, 8);
            if (first != null) Fx.scatter(first.getLocation().add(0, 0.8, 0), 1.5, Material.LIGHT_BLUE_STAINED_GLASS, 3);
            if (first == null) { lastTarget = null; focus = 0; return; }
            double flat = flat() * (w().flying() ? Kit.at(w().getLevel(), 1.08, 1.09, 1.10, 1.11, 1.12) : 1);
            double dmg = (flat + 0.55 * s.getFinalAP()) / 8;
            if (first.getUniqueId().equals(lastTarget)) focus++; else { lastTarget = first.getUniqueId(); focus = 1; }
            boolean champion = Kit.isChampion(first), full = focus >= 8;
            double pct = Kit.maxHp(first) * 0.00031 * stardust;
            for (var e : Kit.enemies(c, first.getLocation(), 1.5)) if (!e.equals(first)) Kit.magic(c, e, dmg / 2);
            Kit.magic(c, first, dmg);
            if (!full) return;
            focus = 0;
            if (Kit.alive(first)) Kit.magic(c, first, burst(s) + (champion ? pct : Math.min(300, pct)));
            Fx.sphere(first.getLocation().add(0, 1, 0), 1.1, Material.PURPLE_STAINED_GLASS, 9);
            Fx.scatter(first.getLocation(), 1.6, Material.AMETHYST_BLOCK, 8);
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1f);
            if (champion) gain(c, 2);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Souffle continu (%s) : %.0f dégâts magiques/s, moitié autour. Chaque seconde sur la même cible : explosion de %.0f + %.1f%% des PV max. Relance pour arrêter. Poussière d'étoiles : %d.",
                    getLevel() >= 5 ? "sans limite" : "3,25 s max", flat() + 0.55 * s.getFinalAP(), burst(s), 0.031 * stardust, stardust);
        }
    }

    class W extends BaseAbility {
        private BukkitTask flight;
        private Fx.Model wings;
        private long startedAt = 0;
        W() {
            super("w_aurelionsol", "Vol astral", Material.ELYTRA, AbilitySlot.W,
                    new double[]{22, 20, 18, 16, 14}, 15, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        boolean flying() { return flight != null; }
        private void land(Player c) {
            if (flight == null) return;
            flight.cancel(); flight = null;
            if (wings != null) { wings.remove(); wings = null; }
            c.removePotionEffect(PotionEffectType.LEVITATION);
            clearCostOverride();
            triggerCooldown(c, getStats());
            if (!Kit.alive(c)) return;
            Location l = c.getLocation().clone();
            for (int i = 0; i < 60 && !l.clone().add(0, -0.25, 0).getBlock().getType().isSolid(); i++) l.add(0, -0.25, 0);
            c.setFallDistance(0);
            c.teleport(l);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (flight != null) {
                if (System.currentTimeMillis() < startedAt + 500) { cancelCast(); return; }
                land(c);
                return;
            }
            Location dest = Kit.ground(c, 15 + 0.075 * stardust);
            double total = Kit.flatDistance(c.getLocation(), dest);
            Vector dir = Kit.toward(c.getLocation(), dest);
            if (total < 1) { cancelCast(); return; }
            overrideCost(0);
            q().resetCooldown(c);
            startedAt = System.currentTimeMillis() + 400;
            double[] done = {0};
            double ceiling = c.getLocation().getY() + 3;
            var cc = LolPlugin.getInstance().getCCManager();
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 1.2f);
            Fx.rise(c, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            Fx.wave(c.getLocation(), 1.8, Material.PURPLE_STAINED_GLASS, 8);
            // Dragon d'étoiles : ailes, queue et joyaux derrière lui
            Material b = Material.BLUE_CONCRETE, v = Material.PURPLE_STAINED_GLASS, l = Material.SEA_LANTERN;
            wings = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 612, List.of(
                    new Fx.Part(b, 0.8, 1.45, -0.4, 1.1, 0.12, 0.2), new Fx.Part(b, -0.8, 1.45, -0.4, 1.1, 0.12, 0.2),
                    new Fx.Part(v, 0.9, 1.4, -0.8, 1.1, 0.06, 0.7, 0.2), new Fx.Part(v, -0.9, 1.4, -0.8, 1.1, 0.06, 0.7, 0.2),
                    new Fx.Part(v, 1.75, 1.6, -0.6, 0.7, 0.06, 0.5), new Fx.Part(v, -1.75, 1.6, -0.6, 0.7, 0.06, 0.5),
                    new Fx.Part(b, 0, 0.8, -0.8, 0.35, 0.35, 0.9, 0.3), new Fx.Part(b, 0, 0.6, -1.6, 0.25, 0.25, 0.9, 0.1),
                    new Fx.Part(v, 0, 0.55, -2.2, 0.5, 0.1, 0.5), new Fx.Part(l, 0, 1.1, -0.45, 0.2, 0.2, 0.15)));
            wings.ride(c, 1, 610);
            flight = Kit.repeat(8, 1, 600, i -> {
                // Un contrôle immobilisant le fait tomber
                if (i >= 599 || !Kit.alive(c) || !Kit.hasChampion(c) || cc.isStunned(c.getUniqueId()) || cc.isRooted(c.getUniqueId())) { land(c); return; }
                if (i % 10 == 0) Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, 10);
                if (i % 5 == 0) c.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 8, 0, false, false));
                double ms = s.getFinalMovementSpeed() / 100, speed = q().active() ? 1.7 + 0.5 * ms : 3.4 + ms;
                double step = Math.min(speed / 20, total - done[0]);
                Location next = c.getLocation().add(dir.clone().multiply(step));
                next.setY(Math.min(Math.max(ceiling, next.getY() - 0.3), next.getY() + 0.3));
                int up = 0;
                while (up < 12 && !Kit.free(next)) { next.add(0, 1, 0); up++; } // passe par-dessus les murs
                if (!Kit.free(next)) { land(c); return; }
                c.setFallDistance(0);
                c.teleport(next);
                done[0] += step;
                if (done[0] >= total - 1e-3) land(c);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vole vers le point visé (%.0f blocs max), par-dessus les murs. En vol, Souffle de lumière n'a ni recharge ni limite et gagne %.0f%% de dégâts. Relance pour se poser.",
                    15 + 0.075 * stardust, Kit.at(getLevel(), 8, 9, 10, 11, 12));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_aurelionsol", "Trou noir", Material.BLACK_CONCRETE, AbilitySlot.E,
                    new double[]{12, 12, 12, 12, 12}, 9.2, 2.75, DamageType.MAGICAL);
            resourceCost = 90;
            previewCircle(9.2, 2.75);
        }
        private double total(ChampionStats s) {
            return Kit.at(getLevel(), 50, 80, 110, 140, 170) + Kit.at(getLevel(), 0.60, 0.65, 0.70, 0.75, 0.80) * s.getFinalAP();
        }
        /** Poussière donnée par un ennemi mort dans la zone. */
        private int worth(LivingEntity e) {
            if (Kit.isChampion(e) || Kit.isEpic(e)) return 2;
            if (Kit.isMinion(e)) {
                String type = MinionManager.getMinionTypeTag(e);
                return "cannon".equals(type) || "super".equals(type) ? 2 : 1;
            }
            return Kit.isMonster(e) && Kit.maxHp(e) >= 1000 ? 2 : Kit.isMonster(e) ? 1 : 0;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, reach(c));
            double r = radius(275, 16.93), core = radius(137.5, 8.46), dmg = total(s) / 20, limit = 0.05 + 0.00026 * stardust;
            Map<LivingEntity, Integer> inside = new HashMap<>();
            int[] n = {0};
            Kit.ring(at, r, Material.PURPLE_STAINED_GLASS, 14);
            Fx.disc(at, r, Material.PURPLE_STAINED_GLASS, 14);
            // Trou noir : cœur opaque et deux bras d'étoiles qui s'enroulent vers lui
            List<Fx.Part> hole = new ArrayList<>(List.of(new Fx.Part(Material.BLACK_CONCRETE, 0, 1, 0, 0.9, 0.9, 0.9),
                    new Fx.Part(Material.BLACK_CONCRETE, 0, 1, 0, 0.9, 0.9, 0.9, 0.785), new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 1, 0, 1.5, 0.1, 1.5, 0.25)));
            for (int i = 0; i < 12; i++) {
                double a = i * 0.45 + (i % 2) * Math.PI, d = r * (0.25 + 0.72 * i / 11);
                hole.add(new Fx.Part(i % 3 == 0 ? Material.SEA_LANTERN : Material.MAGENTA_STAINED_GLASS, Math.cos(a) * d, 0.3, Math.sin(a) * d, 0.35, 0.2, 0.35));
            }
            Fx.Model[] spiral = new Fx.Model[1];
            Kit.later(14, () -> spiral[0] = Fx.model(at, 0, 1, 101, hole));
            Kit.later(14, () -> Kit.ring(at, core, Material.MAGENTA_STAINED_GLASS, 100)); // centre qui exécute
            Kit.later(14, () -> Kit.zone(c, at, r, 100, 5, Material.BLACK_STAINED_GLASS, in -> {
                n[0]++;
                spiral[0].pose(50 * n[0] % 360, 0, 1, 5);
                boolean champion = false;
                for (var e : in) {
                    inside.put(e, worth(e));
                    champion |= Kit.isChampion(e);
                    drag(e, at);
                    Kit.magic(c, e, dmg);
                    if (Kit.alive(e) && !Kit.isEpic(e) && Kit.flatDistance(e.getLocation(), at) <= core && Kit.hpRatio(e) < limit)
                        Kit.pure(c, e, Kit.maxHp(e) * 2 + (Kit.isChampion(e) ? Kit.stats((Player) e).getShield() : 0));
                }
                if (champion && n[0] % 4 == 0) gain(c, 1);
                inside.entrySet().removeIf(x -> {
                    if (!Kit.alive(x.getKey())) { gain(c, x.getValue()); return true; }
                    return !in.contains(x.getKey());
                });
            }));
            Kit.sound(c, Sound.BLOCK_PORTAL_TRIGGER, 0.6f, 1.6f);
        }
        private void drag(LivingEntity e, Location at) {
            if (Kit.isEpic(e) || LolPlugin.getInstance().getCCManager().isCcImmune(e)) return;
            if (!Kit.isChampion(e)) Kit.root(e, 6); // sbires et monstres ne peuvent plus marcher
            if (Kit.flatDistance(e.getLocation(), at) < 0.5) return;
            e.setVelocity(Kit.toward(e.getLocation(), at).multiply(0.16).setY(e.getVelocity().getY()));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Trou noir de 5 s qui attire : %.0f dégâts magiques au total. Au centre, exécute sous %.1f%% des PV. Rapporte de la poussière d'étoiles.",
                    total(s), 5 + 0.026 * stardust);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_aurelionsol", "Étoile finale", Material.FIRE_CHARGE, AbilitySlot.R,
                    new double[]{120, 110, 100}, 12.5, 2.75, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(12.5, 2.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.75 * s.getFinalAP(); }
        private double wave(ChampionStats s) { return Kit.at(getLevel(), 135, 225, 315) + 0.675 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 12.5);
            boolean big = gathered >= 75;
            gathered = 0;
            double dmg = dmg(s) * (big ? 1.25 : 1), wave = wave(s), r = big ? radius(388.91, 21.85) : radius(275, 16.93);
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8f, big ? 0.6f : 1.2f);
            fall(at, big ? 2.4 : 1.2, big ? 40 : 25);
            Kit.blast(c, at, r, big ? 40 : 25, Material.ORANGE_STAINED_GLASS, hit -> {
                Set<UUID> done = new HashSet<>();
                int dust = 0;
                for (var e : hit) {
                    done.add(e.getUniqueId());
                    if (Kit.isChampion(e)) dust += 5;
                    Kit.magic(c, e, dmg);
                    if (big) Kit.knockup(e, 20); else Kit.stun(e, 20);
                }
                if (dust > 0) gain(c, dust);
                Fx.sphere(at, r * 0.7, Material.YELLOW_STAINED_GLASS, 10);
                Fx.scatter(at, r, Material.MAGMA_BLOCK, 14);
                Fx.pillar(at, 1.5, 12, Material.LIGHT_BLUE_STAINED_GLASS, 14);
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
                if (big) shockwave(c, at, r, wave, done);
            });
        }
        /** Étoile qui tombe du ciel et touche le sol exactement à l'impact. */
        private void fall(Location at, double size, int ticks) {
            Material y = Material.SHROOMLIGHT, o = Material.ORANGE_STAINED_GLASS, b = Material.LIGHT_BLUE_STAINED_GLASS;
            Fx.Model star = Fx.model(at.clone().add(0, 26, 0), 0, size, ticks + 1, List.of(
                    new Fx.Part(y, 0, 0.6, 0, 1.2, 1.2, 1.2), new Fx.Part(y, 0, 0.6, 0, 1.2, 1.2, 1.2, 0.785),
                    new Fx.Part(o, 0, 0.6, 0, 1.7, 1.7, 1.7, 0.4), new Fx.Part(y, 1, 0.6, 0, 0.8, 0.25, 0.25), new Fx.Part(y, -1, 0.6, 0, 0.8, 0.25, 0.25),
                    new Fx.Part(y, 0, 0.6, 1, 0.25, 0.25, 0.8), new Fx.Part(y, 0, 0.6, -1, 0.25, 0.25, 0.8),
                    new Fx.Part(o, 0, 2.0, 0, 0.9, 1.6, 0.9), new Fx.Part(b, 0, 3.3, 0, 0.5, 1.8, 0.5), new Fx.Part(b, 0, 4.6, 0, 0.25, 1.6, 0.25)));
            Kit.repeat(0, 1, ticks, i -> {
                star.move(at.clone().add(0, 26 * (1 - (i + 1) / (double) ticks), 0));
                if (i % 5 == 0) star.pose((i + 5) * 14 % 360, 0, size, 5);
            });
        }
        /** Onde de choc : 50 blocs en 3 s ; dégâts aux champions et monstres épiques seulement. */
        private void shockwave(Player c, Location at, double from, double dmg, Set<UUID> done) {
            List<Fx.Part> ring = new ArrayList<>(); // rayon 1, agrandi au rayon réel de l'onde
            for (int k = 0; k < 32; k++)
                ring.add(new Fx.Part(k % 2 == 0 ? Material.PURPLE_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS,
                        Math.cos(k * Math.PI / 16), 0.02, Math.sin(k * Math.PI / 16), 0.12, 0.04, 0.12));
            Fx.Model front = Fx.model(at, 0, from, 64, ring);
            Kit.later(1, () -> front.pose(0, 0, from + (50 - from) / 20, 2));
            Kit.repeat(3, 3, 20, i -> {
                if (!Kit.hasChampion(c)) return;
                double r = from + (50 - from) * (i + 1) / 20.0;
                if (i < 19) front.pose(0, 0, from + (50 - from) * (i + 2) / 20.0, 3);
                for (var e : Kit.enemies(c, at, r)) {
                    if (!done.add(e.getUniqueId())) continue;
                    if (Kit.isChampion(e) || Kit.isEpic(e)) Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.50, 20);
                    Kit.reveal(c, e, 30);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Une étoile tombe : %.0f dégâts magiques, étourdit 1 s. Tous les 75 de poussière (%d/75), devient Apocalypse : %.0f dégâts, projection et onde de choc immense (%.0f dégâts, ralentit de 50%%).",
                    dmg(s), Math.min(75, gathered), dmg(s) * 1.25, wave(s));
        }
    }
}
