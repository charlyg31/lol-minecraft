package fr.lolmc.champion.impl.mid;

import java.util.List;
import fr.lolmc.champion.kit.Fx.Part;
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
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Summon;
import org.bukkit.Location;
import org.bukkit.entity.Husk;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Lissandra, valeurs du wiki LoL. */
public final class Lissandra extends BaseChampion {

    private static final List<Part> SHARD = List.of(
            new Part(Material.BLUE_ICE, 0, 0, 0, 0.4, 0.4, 1.4), new Part(Material.PACKED_ICE, 0, 0, 0.95, 0.22, 0.22, 0.6),
            new Part(Material.ICE, 0.35, 0, -0.3, 0.22, 0.22, 0.9), new Part(Material.ICE, -0.35, 0, -0.3, 0.22, 0.22, 0.9));
    private static final List<Part> SPLINTERS = List.of( // l'éclat brisé, étalé sur 1,8 bloc
            new Part(Material.PACKED_ICE, 0, 0, 0.3, 0.25, 0.25, 0.9), new Part(Material.ICE, 0.5, 0.1, 0, 0.2, 0.2, 0.8), new Part(Material.ICE, -0.5, 0.1, 0, 0.2, 0.2, 0.8),
            new Part(Material.BLUE_ICE, 0.85, -0.1, -0.3, 0.16, 0.16, 0.6), new Part(Material.BLUE_ICE, -0.85, -0.1, -0.3, 0.16, 0.16, 0.6));
    private static final List<Part> CLAW = List.of( // main de glace qui rampe, doigts recourbés
            new Part(Material.BLUE_ICE, 0, 0.45, -0.3, 1.5, 0.6, 1.2), new Part(Material.PACKED_ICE, 0, 0.3, -1.2, 0.8, 0.5, 0.9),
            new Part(Material.PACKED_ICE, 0.6, 0.75, 0.6, 0.28, 0.28, 1.0, -0.3), new Part(Material.PACKED_ICE, 0, 0.85, 0.7, 0.28, 0.28, 1.1, -0.3), new Part(Material.PACKED_ICE, -0.6, 0.75, 0.6, 0.28, 0.28, 1.0, -0.3),
            new Part(Material.ICE, 0.6, 0.55, 1.25, 0.2, 0.2, 0.9, 0.9), new Part(Material.ICE, 0, 0.6, 1.4, 0.2, 0.2, 1.0, 0.9), new Part(Material.ICE, -0.6, 0.55, 1.25, 0.2, 0.2, 0.9, 0.9),
            new Part(Material.PACKED_ICE, 1.1, 0.4, 0.1, 0.8, 0.26, 0.3), new Part(Material.ICE, 1.45, 0.3, 0.5, 0.2, 0.2, 0.8, 0.4));
    private static final List<Part> TOMB = List.of( // cristal qui enferme la cible
            new Part(Material.ICE, 0, 1.2, 0, 1.5, 2.5, 1.5), new Part(Material.BLUE_ICE, 0, 0.12, 0, 2.1, 0.25, 2.1),
            new Part(Material.PACKED_ICE, 0, 0.9, 1.0, 0.4, 2.2, 0.4, 0.3), new Part(Material.PACKED_ICE, 0, 0.8, -1.0, 0.4, 2.0, 0.4, -0.3),
            new Part(Material.BLUE_ICE, 1.0, 1.0, 0.2, 0.35, 2.4, 0.4, 0.15), new Part(Material.BLUE_ICE, -1.0, 0.9, -0.2, 0.35, 2.1, 0.4, -0.15),
            new Part(Material.PACKED_ICE, 0.7, 0.6, 0.8, 0.3, 1.5, 0.3, 0.35), new Part(Material.PACKED_ICE, -0.7, 0.6, -0.8, 0.3, 1.5, 0.3, -0.35));

    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Modèle qui avance avec un projectile ; celui-ci le retire en s'arrêtant. */
    private static Fx.Model fly(Location start, Vector dir, double speed, double range, List<Part> parts) {
        Location from = start.clone();
        Vector d = dir.clone().normalize();
        double yaw = yaw(d), pitch = -Math.toDegrees(Math.asin(Math.clamp(d.getY(), -1, 1)));
        int life = (int) (range / speed * 20) + 3;
        Fx.Model m = Fx.model(from, yaw, 1, life, parts);
        m.pose(yaw, pitch, 1, 1);
        Kit.repeat(0, 1, life, i -> { if (m.alive()) m.move(from.clone().add(d.clone().multiply(speed / 20 * (i + 1)))); });
        return m;
    }

    public Lissandra() {
        super("lissandra", "Lissandra", ChampionRole.MID,
                new ChampionStats(620, 55, 0, 22, 30, 0.656, 0, 325, 5.5, 7));
        getStats().setGrowthStats(110, 2.7, 4.2, 1.3, 0.015, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("lissandra", Material.PACKED_ICE, 6.8, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W());
        setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.MANA, 475, 30, 8, 0.4);
    }

    /** Passif Emprise de la Sublimée : le champion tué devient un serf gelé qui poursuit puis explose. */
    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        Location at = victim.getLocation();
        if (!at.getWorld().equals(self.getWorld()) || at.distance(self.getLocation()) > 13.5) return;
        double dmg = Kit.byLevel(self, 120, 520) + 0.50 * getStats().getFinalAP();
        Summon.of(self, at, Husk.class, "Serf gelé").untargetable().life(80).aggro(13.5).speed(1.3)
                .attack(0, 1, 1, fr.lolmc.util.TargetingUtil.DmgType.MAGICAL)
                .onHit((pet, t) -> {}) // il ne frappe pas : il colle à sa cible
                .onTick(pet -> {
                    Player near = null; double best = 13.5;
                    for (Player e : Kit.enemyChampions(self, pet.location(), 13.5)) {
                        double d = e.getLocation().distance(pet.location());
                        if (Kit.alive(e) && self.canSee(e) && d < best) { near = e; best = d; }
                    }
                    if (near != null) pet.focus(near);
                    for (var e : Kit.enemies(self, pet.location(), 4.5)) Kit.slow(e, 0.25, 7);
                })
                .onEnd(pet -> {
                    Location boom = pet.location();
                    Kit.burst(boom, Material.PACKED_ICE, 4.5);
                    Fx.spikes(boom, 4, 14, Material.BLUE_ICE, 10);
                    for (var e : Kit.enemies(self, boom, 4.5)) Kit.magic(self, e, dmg);
                }).spawn();
    }

    class Q extends BaseAbility {
        Q() {
            super("q_lissandra", "Éclat de glace", Material.PRISMARINE_SHARD, AbilitySlot.Q,
                    new double[]{7, 6, 5, 4, 3}, 8.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{55, 60, 65, 70, 75};
            previewLine(8.25, 1.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 115, 150, 185, 220) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.20, 0.24, 0.28, 0.32, 0.36);
            Location from = c.getEyeLocation();
            Vector dir = from.getDirection();
            java.util.function.Consumer<LivingEntity> hit = e -> {
                Kit.magic(c, e, dmg);
                Kit.slow(e, slow, 30);
                Kit.impact(e, Material.ICE);
            };
            Fx.Model shard = fly(from, dir, 22, 8.25, SHARD);
            Kit.shotFrom(c, from, dir, 8.25, 0.75, 22, false, null, null, hit, (list, at) -> {
                shard.remove();
                if (list.isEmpty()) return;
                LivingEntity first = list.get(0); // l'éclat se brise et continue, plus large
                double left = Math.max(0.5, 9.5 - from.distance(at));
                Fx.scatter(at.clone().subtract(0, 0.8, 0), 0.9, Material.ICE, 8);
                Fx.Model splinters = fly(at, dir, 22, left, SPLINTERS);
                Kit.shotFrom(c, at, dir, left, 0.9, 22, true, null, e -> !e.equals(first), hit, (more, end) -> splinters.remove());
            });
            Kit.sound(c, Sound.BLOCK_GLASS_BREAK, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Éclat : %.0f dégâts magiques et ralentissement de %.0f%% (1,5 s). Il se brise sur le premier ennemi et touche ceux derrière.",
                    dmg(s), Kit.at(getLevel(), 20, 24, 28, 32, 36));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_lissandra", "Cercle de givre", Material.SNOWBALL, AbilitySlot.W,
                    new double[]{10, 9.5, 9, 8.5, 8}, 0, 2.75, DamageType.MAGICAL);
            resourceCost = 40;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 105, 140, 175, 210) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            for (var e : Kit.enemies(c, c.getLocation(), 2.75)) {
                Kit.magic(c, e, dmg(s));
                if (!Kit.alive(e)) continue;
                int root = (int) Kit.at(getLevel(), 25, 27, 29, 31, 33);
                Kit.root(e, root);
                Fx.spikes(e.getLocation(), 0.7, 4, Material.PACKED_ICE, root - 4); // pieds pris dans la glace
            }
            Fx.wave(c.getLocation(), 2.75, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            Fx.spikes(c.getLocation(), 2.6, 18, Material.BLUE_ICE, 12);
            Kit.sound(c, Sound.BLOCK_POWDER_SNOW_BREAK, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Gèle les ennemis autour : %.0f dégâts magiques et immobilisation %.2f s.", dmg(s), Kit.at(getLevel(), 1.25, 1.35, 1.45, 1.55, 1.65));
        }
    }

    class E extends BaseAbility {
        private final Recast path = new Recast();
        private Location claw;
        private Fx.Model display;
        private long start;
        E() {
            super("e_lissandra", "Chemin glacial", Material.BLUE_ICE, AbilitySlot.E,
                    new double[]{24, 21, 18, 15, 12}, 10.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{80, 85, 90, 95, 100};
            previewLine(10.25, 2.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 105, 140, 175, 210) + 0.60 * s.getFinalAP(); }
        private void finish(Player c, ChampionStats s) {
            path.close(); clearCostOverride();
            if (display != null) { display.remove(); display = null; }
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - start) / 1000.0); // compte depuis le lancer
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (path.active()) {
                if (System.currentTimeMillis() - start < 500 || Kit.immobilized(c) || !Kit.blinkTo(c, claw)) {
                    cancelCast(); Kit.msg(c, "Téléportation impossible pour l'instant", NamedTextColor.GRAY); return;
                }
                deferCooldown();
                finish(c, s);
                Kit.burst(c.getLocation(), Material.PACKED_ICE, 1.5);
                Kit.sound(c, Sound.ENTITY_PLAYER_TELEPORT, 1f, 1.3f);
                return;
            }
            start = System.currentTimeMillis();
            long id = start;
            deferCooldown(); overrideCost(0);
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            double dmg = dmg(s);
            claw = from.clone();
            double yaw = yaw(dir);
            Fx.Model d = display = Fx.model(from, yaw, 1.1, 40, CLAW);
            path.open(31, () -> finish(c, s));
            Set<UUID> hit = new HashSet<>();
            Kit.repeat(1, 1, 25, i -> {
                double u = (i + 1) / 25.0; // 12 blocs/s qui tombent à 6,4 ; traverse les murs
                Location now = from.clone().add(dir.clone().multiply(10.25 * (1.3046 * u - 0.3046 * u * u)));
                if (path.active() && start == id) claw = now;
                d.move(now);
                if (i % 5 == 0) { // les doigts griffent le sol
                    d.pose(yaw, i % 10 == 0 ? 12 : -8, 1.1, 5);
                    Fx.spikes(now, 1.4, 4, Material.PACKED_ICE, 5);
                }
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (var e : Kit.enemies(c, now, 1.75)) if (hit.add(e.getUniqueId())) Kit.magic(c, e, dmg);
                if (i == 24) Kit.reveal(c, now, 6, 30);
            });
            Kit.sound(c, Sound.BLOCK_SNOW_STEP, 1f, 0.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Griffe de glace qui avance : %.0f dégâts magiques. Relance : téléportation jusqu'à la griffe, même à travers un mur.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_lissandra", "Tombeau polaire", Material.PACKED_ICE, AbilitySlot.R,
                    new double[]{120, 100, 80}, 5.5, 5.5, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.75 * s.getFinalAP(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 100, 150, 200) + 0.55 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player target = Kit.aimedChampion(c, 6.15); // personne de visé : sur elle-même
            double dmg = dmg(s), heal = heal(s);
            if (target != null) Kit.slow(c, 0.95, 8); // lancer de 0,375 s ; instantané sur elle-même
            Kit.later(target == null ? 1 : 8, () -> {
                if (!Kit.alive(c)) return;
                Player at = target == null ? c : target;
                if (target != null && (!Kit.alive(target) || fr.lolmc.util.Untargetable.is(target)
                        || target.getLocation().distance(c.getLocation()) > 9)) { // cible perdue : sort rendu
                    resetCooldown(c); Kit.resource(c, getResourceCost()); return;
                }
                if (target != null) Kit.stun(target, 30);
                else {
                    Kit.untargetable(c, 50);
                    Kit.stun(c, 50);
                    Kit.repeat(5, 5, 10, i -> Kit.heal(c, c, heal / 10 * (2 - Kit.hpRatio(c))));
                }
                entomb(at.getLocation(), target == null ? 50 : 30);
                spread(c, at.getLocation(), dmg);
                Kit.sound(c, Sound.BLOCK_GLASS_BREAK, 1f, 0.5f);
            });
        }
        /** Le tombeau se dresse, tient aussi longtemps que le contrôle, puis vole en éclats. */
        private void entomb(Location at, int ticks) {
            Fx.Model tomb = Fx.model(at, at.getYaw(), 0.2, ticks + 2, TOMB);
            Kit.later(1, () -> tomb.pose(at.getYaw(), 0, 1, 4));
            Kit.later(ticks, () -> {
                tomb.remove();
                Fx.scatter(at, 2, Material.PACKED_ICE, 14);
                at.getWorld().playSound(at, Sound.BLOCK_GLASS_BREAK, 1f, 0.8f);
            });
        }
        /** La glace gagne tout le rayon en 1,5 s puis reste 3 s ; chaque ennemi n'est blessé qu'une fois. */
        private void spread(Player c, Location at, double dmg) {
            double slow = Kit.at(getLevel(), 0.45, 0.60, 0.75);
            Set<UUID> hit = new HashSet<>();
            Kit.repeat(0, 5, 18, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                double radius = Math.min(5.5, 1.5 + 4 * i / 6.0);
                if (i < 6 && i % 2 == 0) {
                    Kit.ring(at, radius, Material.BLUE_ICE, 12);
                    Fx.spikes(at, radius, 8, Material.PACKED_ICE, 8);
                }
                if (i == 6) { // rayon complet : la glace reste 3 s
                    Kit.ring(at, 5.5, Material.BLUE_ICE, 60);
                    Fx.disc(at, 5.5, Material.LIGHT_BLUE_STAINED_GLASS, 60);
                    Fx.spikes(at, 5.3, 20, Material.BLUE_ICE, 50);
                }
                for (var e : Kit.enemies(c, at, radius)) {
                    if (hit.add(e.getUniqueId())) Kit.magic(c, e, dmg);
                    Kit.slow(e, slow, 10);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Sur un champion : étourdi 1,5 s. Sans cible : Lissandra est intouchable 2,5 s et se soigne de %.0f à %.0f. La glace s'étend : %.0f dégâts magiques et ralentissement.",
                    heal(s), 2 * heal(s), dmg(s));
        }
    }
}
