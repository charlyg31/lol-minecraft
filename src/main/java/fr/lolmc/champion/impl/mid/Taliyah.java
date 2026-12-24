package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Taliyah, valeurs du wiki LoL. */
public final class Taliyah extends BaseChampion {

    // Passif Surf tellurique : plus rapide le long des murs, hors combat
    private double surfRatio = 0, surfMS = 1;
    private long lastFight = 0, lastHurt = 0;
    private int ticks = 0;
    // Sol travaillé laissé par Rafale filée (30 s)
    private record Ground(Location at, long until) {}
    private final List<Ground> worked = new ArrayList<>();
    private final Map<UUID, Long> shoved = new HashMap<>(); // projetés par Poussée sismique

    private static final Material ROCK = Material.DRIPSTONE_BLOCK, DUST = Material.BROWN_STAINED_GLASS;
    private static final List<Part> BOULDER = List.of(
            new Part(Material.STONE, 0, 0, 0, 1.3, 1.3, 1.3), new Part(Material.COBBLESTONE, 0, 0, 0, 1.45, 0.9, 1.1, 0.6), new Part(ROCK, 0, 0.1, 0, 1.0, 1.55, 0.9, -0.5),
            new Part(Material.COBBLESTONE, 0.1, 0, 0.1, 0.9, 1.0, 1.6), new Part(Material.ORANGE_STAINED_GLASS, 0, 0, 0, 1.6, 0.14, 1.6));
    /** Corniche qui se soulève et penche dans le sens de la poussée. */
    private static final List<Part> LEDGE = List.of(
            new Part(ROCK, 0, 0.5, -0.9, 2.6, 0.5, 1.6, -0.6), new Part(Material.STONE, 0.9, 0.9, -0.2, 1.0, 1.6, 0.7, 0.5), new Part(Material.STONE, -0.9, 0.8, -0.2, 1.0, 1.4, 0.7, 0.5),
            new Part(ROCK, 0, 1.1, 0.1, 1.1, 2.0, 0.8, 0.6), new Part(Material.COBBLESTONE, 1.5, 0.3, 0.1, 0.7, 0.8, 0.7, 0.4), new Part(Material.COBBLESTONE, -1.5, 0.3, 0.1, 0.7, 0.8, 0.7, 0.4));
    /** Tête de la vague de roche du Mur de la tisseuse. */
    private static final List<Part> CREST = List.of(
            new Part(ROCK, 0, 1.5, 0, 1.4, 3.0, 1.2, 0.4), new Part(Material.STONE, 0.8, 0.9, 0.4, 0.8, 1.8, 0.9, 0.6), new Part(Material.STONE, -0.8, 0.9, 0.4, 0.8, 1.8, 0.9, 0.6),
            new Part(ROCK, 0, 0.7, 1.1, 1.0, 1.3, 1.0, 0.8), new Part(Material.COBBLESTONE, 0, 2.7, 0.6, 0.8, 0.8, 0.8, 0.5), new Part(DUST, 0, 0.6, 0.6, 3.0, 1.2, 2.2));

    public Taliyah() {
        super("taliyah", "Taliyah", ChampionRole.MID,
                new ChampionStats(550, 58, 0, 18, 28, 0.658, 0, 330, 5.25, 6.5));
        getStats().setGrowthStats(104, 3.3, 4.7, 1.3, 0.0136, 0.65);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("taliyah", Material.COBBLESTONE, 6.55, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 470, 30, 8, 0.8);
    }

    /** Modèle qui vole comme un projectile, à la même vitesse ; à retirer quand le projectile s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double range, double speed, double scale, double spin, List<Part> parts) {
        Vector d = dir.clone().normalize();
        Location start = from.clone().setDirection(d);
        int ticks = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(start, start.getYaw(), scale, ticks + 2, parts);
        m.pose(start.getYaw(), start.getPitch(), scale, 1);
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            m.move(start.clone().add(d.clone().multiply(Math.min(range, speed / 20 * (i + 1)))));
            if (spin != 0) m.pose(start.getYaw() + spin * (i + 1), start.getPitch(), scale, 1);
        });
        return m;
    }
    /** Bande au sol de la longueur et de la largeur exactes du sort, pendant {@code ticks}. */
    private static void strip(Location from, Vector dir, double length, double width, Material fill, Material edge, int ticks) {
        double yaw = from.clone().setDirection(dir).getYaw(), w = width / 2;
        Fx.Model m = Fx.model(from, yaw, 0.05, ticks, List.of(
                new Part(fill, 0, 0.06, length / 2, width, 0.03, length),
                new Part(edge, w, 0.1, length / 2, 0.1, 0.1, length), new Part(edge, -w, 0.1, length / 2, 0.1, 0.1, length)));
        Kit.later(1, () -> m.pose(yaw, 0, 1, 4));
    }

    private boolean nearWall(Location at) {
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            if (Kit.wallAhead(at, new Vector(Math.cos(a), 0, Math.sin(a)), 3.5)) return true;
        }
        return false;
    }
    private void surf(double ratio) {
        surfRatio = Math.max(0, Math.min(1, ratio));
        double lvl = getLevelSystem().getLevel();
        double want = 1 + surfRatio * (lvl >= 13 ? 0.40 : lvl >= 9 ? 0.25 : lvl >= 5 ? 0.15 : 0.10);
        if (want == surfMS) return;
        getStats().multiplyMS(want / surfMS);
        surfMS = want;
    }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        ticks++;
        if (now - lastFight < 2000) surf(0);
        else if (ticks % 2 == 0) surf(surfRatio + (nearWall(self.getLocation()) ? 0.5 : -0.5));
        worked.removeIf(g -> g.until() < now);
        if (getAbility(1) instanceof Q q) q.setOnWorked(onWorked(self));
    }
    private boolean onWorked(Player c) {
        for (Ground g : worked)
            if (g.at().getWorld().equals(c.getWorld()) && Kit.flatDistance(g.at(), c.getLocation()) <= 4) return true;
        return false;
    }
    @Override public void onAbilityCast(Player self, int slot) { lastFight = System.currentTimeMillis(); surf(0); }
    @Override public void onDamageDealt(Player self, LivingEntity t, double dealt, boolean ability) {
        if (Kit.isChampion(t)) lastFight = System.currentTimeMillis();
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        if (attacker != null) lastFight = lastHurt = System.currentTimeMillis();
    }
    @Override public void onDeath(Player self, Player killer) { surf(0); }

    class Q extends BaseAbility {
        private boolean onWorked = false, boulder = false;
        Q() {
            super("q_taliyah", "Rafale filée", Material.DRIPSTONE_BLOCK, AbilitySlot.Q,
                    new double[]{7, 6, 5, 4, 3}, 10, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{55, 60, 65, 70, 75};
            previewLine(10, 2);
        }
        /** Sur un sol travaillé : 10 mana et un seul gros rocher. */
        void setOnWorked(boolean v) {
            onWorked = v;
            if (v) overrideCost(10); else clearCostOverride();
        }
        @Override public double getCurrentCooldown(ChampionStats s) {
            double cd = super.getCurrentCooldown(s);
            return boulder ? Math.max(0.75, cd * 0.5) : cd;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 55, 72.5, 90, 107.5, 125) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), monster = Kit.at(getLevel(), 20, 25, 30, 35, 40);
            boulder = onWorked;
            if (boulder) {
                double slow = Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40);
                Kit.later(5, () -> {
                    if (!Kit.alive(c)) return;
                    Fx.Model rock = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 10, 20, 1.2, 25, BOULDER);
                    Kit.shot(c, 10, 1.0, 20, false, null, null, (hits, at) -> {
                        rock.remove();
                        Fx.explode(at.clone().subtract(0, 1, 0), 2.25, DUST, Material.COBBLESTONE);
                        Set<LivingEntity> all = new HashSet<>(Kit.enemies(c, at, 2.25));
                        all.addAll(hits);
                        for (var e : all) {
                            double mult = hits.contains(e) ? 1.8 : 1;
                            Kit.magic(c, e, mult * (dmg + (Kit.isMonster(e) ? monster : 0)));
                            Kit.slow(e, slow, 30);
                            Kit.reveal(c, e, 10);
                            if (Kit.isMonster(e) && !Kit.isEpic(e)) Kit.stun(e, 60);
                        }
                    });
                });
                Kit.sound(c, Sound.BLOCK_STONE_BREAK, 1f, 0.5f);
                return;
            }
            worked.add(new Ground(c.getLocation(), System.currentTimeMillis() + 30_000));
            Fx.disc(c.getLocation(), 4, DUST, 600); // sol travaillé, visible pendant ses 30 s
            Fx.wave(c.getLocation(), 4, Material.COARSE_DIRT, 10);
            Fx.orbit(c, Material.COBBLESTONE, 5, 1.1, 35);
            Map<UUID, Integer> struck = new HashMap<>(); // éclats suivants : 40 %
            Kit.disarm(c, 19);
            // Premier éclat aussitôt lancé, les deux suivants en 1 s, les deux derniers en 0,5 s
            for (int when : new int[]{5, 15, 25, 30, 35}) Kit.later(when, () -> {
                if (!Kit.alive(c)) return;
                Kit.shot(c, 10, 0.6, 24, false, Material.POINTED_DRIPSTONE, null, (hits, at) -> {
                    if (!hits.isEmpty()) Kit.burst(at, Material.COBBLESTONE, 1);
                    Set<LivingEntity> all = new HashSet<>(hits.isEmpty() ? List.of() : Kit.enemies(c, at, 1.75));
                    all.addAll(hits);
                    for (var e : all) {
                        boolean first = struck.merge(e.getUniqueId(), 1, Integer::sum) == 1;
                        Kit.magic(c, e, (first ? dmg : dmg * 0.4) + (Kit.isMonster(e) ? monster : 0));
                        Kit.reveal(c, e, 10);
                    }
                });
                Kit.sound(c, Sound.BLOCK_STONE_HIT, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("5 éclats : %.0f dégâts magiques, 40%% pour les suivants. Laisse un sol travaillé ; dessus, le sort coûte 10 mana et lance un gros rocher (%.0f dégâts, ralentit).", dmg(s), 1.8 * dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_taliyah", "Poussée sismique", Material.POINTED_DRIPSTONE, AbilitySlot.W,
                    new double[]{14, 12.5, 11, 9.5, 8}, 9, 2.25, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 30, 20, 10, 0};
            previewCircle(9, 2.25);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Vector dir = Kit.facing(c).multiply(c.isSneaking() ? -1 : 1);
            Location at = Kit.ground(c, 9);
            double yaw = at.clone().setDirection(dir).getYaw();
            strip(at, dir, 4, 0.5, Material.ORANGE_STAINED_GLASS, Material.ORANGE_STAINED_GLASS, 16); // sens de la poussée
            Fx.Model ledge = Fx.model(at.clone().subtract(0, 2.6, 0), yaw, 1, 34, LEDGE);
            Kit.repeat(13, 1, 4, i -> ledge.move(at.clone().subtract(0, 2.6 * (3 - i) / 4, 0)));
            Kit.repeat(27, 1, 6, i -> ledge.move(at.clone().subtract(0, 0.5 * (i + 1), 0)));
            Kit.blast(c, at, 2.25, 16, DUST, list -> {
                Fx.spikes(at, 2.1, 8, ROCK, 12);
                for (var e : list) {
                    shoved.put(e.getUniqueId(), System.currentTimeMillis() + 1000);
                    Kit.push(e, dir, 4, 4, null);
                }
                Kit.sound(c, Sound.BLOCK_DEEPSLATE_BREAK, 1f, 0.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Le sol se soulève après 0,8 s et projette les ennemis de 4 blocs vers l'avant (accroupi : vers Taliyah).";
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_taliyah", "Défilage tellurique", Material.GRAVEL, AbilitySlot.E,
                    new double[]{14, 14, 14, 14, 14}, 8, 0, DamageType.MAGICAL);
            resourceCost = 90;
            previewLine(8, 8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 115, 160, 205, 250) + 0.70 * s.getFinalAP(); }
        private double boom(ChampionStats s) { return Kit.at(getLevel(), 30, 45, 60, 75, 90) + 0.30 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), boom = boom(s);
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            // 22 pierres en 6 rangées sur un cône de 80° ; après 0,25 s, une rangée sort toutes les 0,17 s
            List<Location> stones = new ArrayList<>();
            List<BlockDisplay> shown = new ArrayList<>();
            Set<UUID> grazed = new HashSet<>();
            boolean[] over = {false};
            int[] rows = {2, 4, 4, 4, 4, 4};
            for (int row = 0; row < rows.length; row++) {
                int r = row;
                Kit.later(5 + (int) Math.round(3.4 * r), () -> {
                    if (over[0] || !c.isOnline() || !Kit.hasChampion(c)) return;
                    double far = 1.3 * (r + 1);
                    for (int k = 0; k < rows[r]; k++) {
                        double a = Math.toRadians(-34 + 68.0 * k / (rows[r] - 1));
                        Location l = from.clone().add(dir.clone().rotateAroundY(a).multiply(far));
                        stones.add(l);
                        shown.add(Kit.display(l, k % 2 == 0 ? Material.COBBLESTONE : ROCK, 0.5f, 0.4f));
                        Fx.scatter(l, 0.6, Material.GRAVEL, 2);
                    }
                    Fx.slash(from.clone().add(0, 0.2, 0), dir, far + 0.3, 80, DUST); // front de la vague
                    for (var e : inCone(c, from, dir))
                        if (Kit.flatDistance(from, e.getLocation()) <= far + 0.9 && grazed.add(e.getUniqueId())) Kit.magic(c, e, dmg);
                    from.getWorld().playSound(from, Sound.BLOCK_GRAVEL_BREAK, 1f, 0.6f);
                });
            }
            Map<UUID, Location> last = new HashMap<>();
            Map<UUID, Integer> used = new HashMap<>();
            var cc = LolPlugin.getInstance().getCCManager();
            Kit.repeat(5, 2, 50, i -> { // 4 s après la sortie de la dernière rangée
                if (i >= 49 || !c.isOnline() || !Kit.hasChampion(c)) { over[0] = true; shown.forEach(BlockDisplay::remove); shown.clear(); stones.clear(); return; }
                if (stones.isEmpty()) return;
                long now = System.currentTimeMillis();
                for (var e : inCone(c, from, dir)) {
                    if (i % 5 == 0 && grazed.contains(e.getUniqueId())) Kit.slow(e, 0.20, 12);
                    Location prev = last.put(e.getUniqueId(), e.getLocation());
                    double moved = prev == null || !prev.getWorld().equals(e.getWorld()) ? 0 : Kit.flatDistance(prev, e.getLocation());
                    boolean dashing = moved > 1 && moved < 5; // ruée (un saut instantané ne compte pas)
                    if (!dashing && shoved.getOrDefault(e.getUniqueId(), 0L) < now && !cc.isAirborne(e.getUniqueId())) continue;
                    for (int k = 0; k < stones.size(); k++) {
                        if (Kit.flatDistance(stones.get(k), e.getLocation()) > 1.0) continue;
                        Fx.explode(stones.remove(k), 0.9, Material.ORANGE_STAINED_GLASS, Material.COBBLESTONE);
                        shown.remove(k).remove();
                        int n = used.merge(e.getUniqueId(), 1, Integer::sum) - 1;
                        Kit.magic(c, e, boom * Math.max(0.25, 1 - 0.25 * n) * (Kit.isMonster(e) ? 2.25 : 1));
                        // L'étourdissement commence quand la projection se termine
                        int stun = Kit.isMonster(e) ? 40 : 15, wait = (int) Math.max(0, (shoved.getOrDefault(e.getUniqueId(), 0L) - now) / 50);
                        if (wait == 0) Kit.stun(e, stun);
                        else if (n == 0) Kit.later(wait, () -> { if (Kit.alive(e)) Kit.stun(e, stun); });
                        break;
                    }
                }
            });
        }
        private List<LivingEntity> inCone(Player c, Location from, Vector dir) {
            List<LivingEntity> l = Kit.enemies(c, from, 8.5);
            l.removeIf(e -> Kit.flatDistance(from, e.getLocation()) > 1 && Kit.toward(from, e.getLocation()).dot(dir) < 0.766);
            return l;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cône de pierres (4 s) : %.0f dégâts magiques, ralentit de 20%%. Un ennemi projeté ou en ruée fait exploser les pierres : %.0f dégâts et étourdissement de 0,75 s.", dmg(s), boom(s));
        }
    }

    class R extends BaseAbility {
        private final Recast recast = new Recast();
        private boolean surfing;
        private long ridingSince;
        R() {
            super("r_taliyah", "Mur de la tisseuse", Material.STONE_BRICK_WALL, AbilitySlot.R,
                    new double[]{180, 150, 120}, 25, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(25, 1);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                deferCooldown();
                if (ridingSince == 0) { surfing = !surfing; Kit.msg(c, surfing ? "Tu surferas sur le mur" : "Tu restes au sol", NamedTextColor.GOLD); }
                else if (ridingSince > 0 && System.currentTimeMillis() - ridingSince >= 750) surfing = false; // saute du mur
                return;
            }
            if (System.currentTimeMillis() - lastHurt < 3000) {
                cancelCast(); Kit.msg(c, "Impossible juste après avoir été blessée", NamedTextColor.GRAY); return;
            }
            double len = Kit.at(getLevel(), 25, 45, 65);
            Vector dir = Kit.facing(c);
            surfing = false; ridingSince = 0;
            deferCooldown(); overrideCost(0);
            recast.open(200, () -> close(c, s));
            Kit.msg(c, "Relance pour surfer sur le mur", NamedTextColor.GOLD);
            Kit.sound(c, Sound.BLOCK_GRINDSTONE_USE, 1f, 0.5f);
            strip(c.getLocation(), dir, len, 1, DUST, Material.ORANGE_STAINED_GLASS, 22); // tracé du futur mur
            Fx.orbit(c, Material.COBBLESTONE, 8, 1.5, 20);
            Kit.channel(c, 20, 20, true, null, done -> {
                if (!done) { recast.close(); close(c, s); return; }
                raise(c, s, dir, len);
            });
        }
        private void close(Player c, ChampionStats s) { clearCostOverride(); surfing = false; ridingSince = 0; triggerCooldown(c, s); refreshSlot(c, 4); }

        private void raise(Player c, ChampionStats s, Vector dir, double len) {
            Location from = c.getLocation();
            Vector side = new Vector(-dir.getZ(), 0, dir.getX());
            double step = 1.5; // 15 blocs/s, un tronçon tous les 2 ticks
            int n = (int) Math.ceil(len / step);
            ridingSince = surfing ? System.currentTimeMillis() : -1; // -1 : trop tard pour monter
            boolean[] stopped = {false};
            Fx.Model crest = Fx.model(from, from.clone().setDirection(dir).getYaw(), 1, 2 * n + 6, CREST);
            Kit.repeat(0, 2, n + 1, i -> {
                if (stopped[0]) return;
                Location head = from.clone().add(dir.clone().multiply(i * step));
                if (i >= n || !c.isOnline() || !Kit.hasChampion(c) || !hasGround(head)) {
                    stopped[0] = true;
                    crest.remove();
                    if (c.isOnline() && Kit.hasChampion(c) && recast.active()) { recast.close(); close(c, s); }
                    return;
                }
                for (Player p : Kit.enemyChampions(c, head, 2)) { // les champions sont écartés du mur
                    double d = p.getLocation().toVector().subtract(head.toVector()).dot(side);
                    Kit.push(p, d >= 0 ? side : side.clone().multiply(-1), 1.8, 12, null);
                }
                crest.move(head);
                // Le mur se dresse derrière la vague : 4 s une fois terminé, puis s'effrite depuis son début
                if (i >= 2) Kit.wall(from.clone().add(dir.clone().multiply((i - 2) * step)), from.clone().add(dir.clone().multiply((i - 1) * step)),
                        3, Material.DRIPSTONE_BLOCK, 2 * (n - i) + 80 + i / 2);
                if (i % 2 == 0) Kit.burst(head, ROCK, 1);
                if (!surfing) return;
                boolean cc = !LolPlugin.getInstance().getCCManager().canCastAbility(c.getUniqueId());
                Location top = head.clone().add(0, 3.1, 0);
                if (cc || !Kit.alive(c) || !Kit.free(top)) { surfing = false; return; }
                top.setYaw(c.getLocation().getYaw()); top.setPitch(c.getLocation().getPitch());
                c.setFallDistance(0);
                c.teleport(top);
            });
        }
        private boolean hasGround(Location l) {
            for (int y = 0; y <= 6; y++) if (l.clone().subtract(0, y, 0).getBlock().getType().isSolid()) return true;
            return false;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Dresse un immense mur de %.0f blocs après 1 s, pendant 4 s. Relance pendant la canalisation pour surfer dessus, puis encore pour sauter.", Kit.at(getLevel(), 25, 45, 65));
        }
    }
}
