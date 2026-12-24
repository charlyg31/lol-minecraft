package fr.lolmc.champion.impl.jungle;

import org.bukkit.util.Vector;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Ivern, valeurs du wiki LoL. */
public final class Ivern extends BaseChampion {

    // Passif Ami de la forêt : un bosquet planté sur un camp mûrit, puis libère tout le camp
    private static final double GROVE_RADIUS = 6;
    private record Grove(Location at, long readyAt) {
        boolean covers(Location l) { return l.getWorld().equals(at.getWorld()) && l.distance(at) <= GROVE_RADIUS; }
    }
    private final List<Grove> groves = new ArrayList<>();
    private boolean planting = false, freeing = false;
    private int ticks = 0;

    // W : bonus d'attaque dans les buissons
    private long bushUntil = 0;
    private record AllyBuff(ChampionStats stats, double ad, long until) {}
    private final Map<Player, AllyBuff> allyBuffs = new HashMap<>();

    private Summon daisy;

    public Ivern() {
        super("ivern", "Ivern", ChampionRole.JUNGLE,
                new ChampionStats(630, 50, 0, 27, 30, 0.644, 0, 330, 4.75, 7));
        getStats().setGrowthStats(99, 3, 4.7, 1.3, 0.034, 0.85);
        setLolAttackRange(475);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.MANA, 450, 60, 6, 0.75);
    }

    private static boolean camp(LivingEntity e) { return Kit.isMonster(e) && !Kit.isEpic(e); }

    /** Ivern ne blesse pas les monstres non épiques, sauf pour libérer un camp. */
    @Override public double outgoingMultiplier(Player self, LivingEntity t, DamageUtil.Type type, boolean ability) {
        return camp(t) && !freeing ? 0 : 1;
    }

    // ── Bosquets ──

    private void tendCamp(Player c, LivingEntity monster) {
        if (planting) return;
        Grove g = null;
        for (Grove x : groves) if (x.covers(monster.getLocation())) g = x;
        if (g != null) {
            long left = g.readyAt() - System.currentTimeMillis();
            if (left > 0) { Kit.msg(c, String.format("🌱 Bosquet mûr dans %.0f s", left / 1000.0), NamedTextColor.GREEN); return; }
            Grove ready = g;
            planting = true;
            Kit.channel(c, 10, 5, true, null, done -> { planting = false; if (done) free(c, ready); });
            return;
        }
        double hpCost = 94.5 - 0.14 * Kit.level(c), manaCost = 90 - 0.37 * Kit.level(c);
        if (hpSystem.getCurrentHP() <= hpCost + 1 || resourceSystem.getCurrent() < manaCost) {
            Kit.msg(c, "Pas assez de PV ou de mana pour planter un bosquet", NamedTextColor.RED);
            return;
        }
        Location at = monster.getLocation();
        planting = true;
        Kit.msg(c, "🌱 Tu plantes un bosquet…", NamedTextColor.GREEN);
        Kit.channel(c, 50, 10, true, i -> { Kit.ring(at, 2, Material.MOSS_BLOCK, 12); Fx.rise(monster, Material.OAK_LEAVES, 5); }, done -> {
            planting = false;
            if (!done || !resourceSystem.consume(manaCost)) return;
            hpSystem.setCurrentHP(Math.max(1, hpSystem.getCurrentHP() - hpCost));
            groves.add(new Grove(at, System.currentTimeMillis() + (long) (1000 * Kit.byLevel(c, 40, 1))));
            Fx.spikes(at, 2, 10, Material.MOSS_BLOCK, 20);
            Kit.sound(c, Sound.ITEM_BONE_MEAL_USE, 1f, 1f);
        });
    }

    /** Libère le camp : or et expérience complets (les Krugs divisés aussi). */
    private void free(Player c, Grove g) {
        groves.remove(g);
        Fx.explode(g.at(), 3, Material.LIME_STAINED_GLASS, Material.FLOWERING_AZALEA_LEAVES);
        Fx.pillar(g.at(), 1.2, 6, Material.LIME_STAINED_GLASS, 20);
        Kit.repeat(0, 10, 3, i -> {
            if (!Kit.alive(c)) return;
            freeing = true;
            try {
                for (var e : Kit.enemies(c, g.at(), GROVE_RADIUS + 2)) if (camp(e)) Kit.pure(c, e, 5000 + 2 * Kit.maxHp(e));
            } finally { freeing = false; }
        });
    }

    /** Châtiment sur un camp planté : il est libéré tout de suite. */
    @Override public void onUnitKill(Player self, LivingEntity victim) {
        if (freeing || !camp(victim)) return;
        for (Grove g : new ArrayList<>(groves)) if (g.covers(victim.getLocation())) { free(self, g); return; }
    }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (++ticks % 6 == 0) for (Grove g : groves)
            if (g.at().getWorld().equals(self.getWorld()) && g.at().distance(self.getLocation()) < 30)
                Kit.ring(g.at(), 2, g.readyAt() <= now ? Material.FLOWERING_AZALEA_LEAVES : Material.MOSS_BLOCK, 32);
        // Camp vidé par quelqu'un d'autre : le bosquet mûr disparaît
        if (ticks % 20 == 0) groves.removeIf(g -> g.readyAt() <= now
                && Kit.enemies(self, g.at(), GROVE_RADIUS + 2).stream().noneMatch(Ivern::camp));
        var bush = LolPlugin.getInstance().getBushManager();
        int rank = Kit.rank(self, 2);
        if (rank > 0 && bush != null) {
            if (bush.isInBush(self)) bushUntil = now + 3000;
            double v = Kit.at(rank, 10, 15, 20, 25, 30) + 0.10 * getStats().getFinalAP();
            for (Player a : Kit.allies(self, self.getLocation(), 10, false)) {
                if (!bush.isInBush(a)) continue;
                AllyBuff b = allyBuffs.get(a);
                if (b == null) { Kit.stats(a).addBonusAD(v); b = new AllyBuff(Kit.stats(a), v, 0); }
                allyBuffs.put(a, new AllyBuff(b.stats(), b.ad(), now + 1500));
            }
        }
        allyBuffs.values().removeIf(b -> { if (b.until() > now) return false; b.stats().addBonusAD(-b.ad()); return true; });
    }

    @Override public void onDeath(Player self, Player killer) {
        for (AllyBuff b : allyBuffs.values()) b.stats().addBonusAD(-b.ad());
        allyBuffs.clear();
    }

    class AA extends BasicAttackAbility {
        AA() { super("ivern", Material.WHEAT_SEEDS, 6.05, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (camp(t)) { tendCamp(c, t); return; }
            int rank = Kit.rank(c, 2);
            if (rank > 0 && System.currentTimeMillis() < bushUntil) {
                Kit.impact(t, Material.LIME_CONCRETE);
                Kit.magic(c, t, Kit.at(rank, 20, 30, 40, 50, 60) + 0.30 * s.getFinalAP());
            }
        }
    }

    class Q extends BaseAbility {
        private final Recast recast = new Recast();
        private boolean flying = false;
        private LivingEntity rooted;
        private long castAt;
        Q() {
            super("q_ivern", "Enracinement", Material.HANGING_ROOTS, AbilitySlot.Q,
                    new double[]{14, 13, 12, 11, 10}, 11.5, 0, DamageType.MAGICAL);
            resourceCost = 60;
            previewLine(11.5, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 125, 170, 215, 260) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (flying) { cancelCast(); return; }
            if (recast.active()) {
                recast.close();
                deferCooldown();
                if (Kit.alive(rooted) && rooted.getWorld().equals(c.getWorld())) {
                    // S'arrête à portée d'attaque
                    double d = Kit.flatDistance(c.getLocation(), rooted.getLocation()) - 5.5;
                    if (d > 0) Fx.trail(c, Material.OAK_LEAVES, (int) Math.ceil(d / 14 * 20) + 1);
                    if (d > 0) Kit.dash(c, c.getLocation().add(Kit.toward(c.getLocation(), rooted.getLocation()).multiply(d)), 14, null);
                }
                end(c, s, false);
                return;
            }
            double dmg = dmg(s);
            int root = (int) (20 * Kit.at(getLevel(), 1.6, 1.7, 1.8, 1.9, 2));
            castAt = System.currentTimeMillis();
            flying = true;
            deferCooldown(); overrideCost(0);
            // Racine qui file : tige torsadée, épines et feuilles, large comme le sort
            Location from = c.getEyeLocation();
            Vector dir = from.getDirection();
            var vine = Fx.model(from, c.getLocation().getYaw(), 1, 25, List.of(
                    new Part(Material.STRIPPED_OAK_WOOD, 0, 0, 0.5, 0.35, 0.35, 0.8), new Part(Material.OAK_WOOD, 0.12, 0.05, -0.3, 0.28, 0.28, 1),
                    new Part(Material.OAK_WOOD, -0.12, -0.05, -1.1, 0.22, 0.22, 1), new Part(Material.OAK_WOOD, 0.05, 0, -1.9, 0.15, 0.15, 0.9),
                    new Part(Material.OAK_LEAVES, 0.45, 0, -0.2, 0.6, 0.12, 0.4), new Part(Material.OAK_LEAVES, -0.45, 0, -0.8, 0.6, 0.12, 0.4),
                    new Part(Material.LIME_CONCRETE, 0, 0, 1, 0.18, 0.18, 0.35)));
            vine.pose(c.getLocation().getYaw(), c.getLocation().getPitch(), 1, 1);
            Kit.repeat(0, 1, 18, i -> vine.move(from.clone().add(dir.clone().multiply(0.65 * (i + 1)))));
            Kit.shot(c, 11.5, 0.8, 13, false, null, e -> {
                Kit.magic(c, e, dmg);
                Kit.root(e, root);
                Fx.spikes(e.getLocation(), 0.9, 9, Material.OAK_WOOD, root);
                Kit.burst(e.getLocation(), Material.OAK_LEAVES, 1);
                Fx.link(c, e, Material.OAK_WOOD, 0.12, root); // liane tendue tant que la ruée est possible
                Kit.reveal(c, e, root);
                if (daisy != null && daisy.alive() && !camp(e)) daisy.focus(e);
            }, (hits, at) -> {
                flying = false;
                vine.remove();
                if (hits.isEmpty()) { end(c, s, false); return; }
                rooted = hits.getFirst();
                boolean half = camp(rooted);
                recast.open(root, () -> end(c, s, half));
            });
            Kit.sound(c, Sound.BLOCK_ROOTS_BREAK, 1f, 0.8f);
        }
        /** La recharge compte depuis le lancer ; moitié moins longue sur un monstre. */
        private void end(Player c, ChampionStats s, boolean half) {
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - castAt) / 1000.0 + (half ? getCurrentCooldown(s) / 2 : 0));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Racine : %.0f dégâts magiques et immobilise %.1f s. Relancer : ruée jusqu'à portée d'attaque de la cible.",
                    dmg(s), Kit.at(getLevel(), 1.6, 1.7, 1.8, 1.9, 2));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_ivern", "Main verte", Material.TALL_GRASS, AbilitySlot.W, new double[]{20}, 10, 0, DamageType.MAGICAL);
            resourceCost = 30; maxCharges = 3; chargeLockout = 0.5;
            previewCircle(10, 2);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 10).getBlock().getLocation().add(0.5, 0, 0.5);
            Runnable refresh = () -> {
                var bush = LolPlugin.getInstance().getBushManager();
                if (bush == null) return;
                for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) bush.invalidateAround(at.clone().add(x, 0, z));
            };
            for (int z = -2; z <= 2; z++) {
                int w = Math.abs(z) == 2 ? 1 : 2;
                Kit.wall(at.clone().add(-w, 0, z), at.clone().add(w, 0, z), 1, Material.TALL_GRASS, 900);
            }
            refresh.run();
            Fx.spikes(at, 2, 10, Material.OAK_LEAVES, 6);
            Kit.ring(at, 2.3, Material.LIME_STAINED_GLASS, 14);
            Kit.later(901, refresh);
            Kit.repeat(0, 10, 16, i -> { if (c.isOnline() && Kit.hasChampion(c)) Kit.reveal(c, at, 3, 12); });
            Kit.sound(c, Sound.BLOCK_GRASS_PLACE, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fait pousser un buisson (45 s). Dans un buisson, les attaques d'Ivern infligent %.0f dégâts magiques bonus ; celles des alliés proches %.0f dégâts bonus.",
                    Kit.at(getLevel(), 20, 30, 40, 50, 60) + 0.30 * s.getFinalAP(), Kit.at(getLevel(), 10, 15, 20, 25, 30) + 0.10 * s.getFinalAP());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ivern", "Graine à retardement", Material.PITCHER_POD, AbilitySlot.E,
                    new double[]{11, 10, 9, 8, 7}, 8.15, 5, DamageType.MAGICAL);
            resourceCost = 70;
        }
        @Override public Location getAoeTargetFor(Player p) { return Kit.aimedAllyOrSelf(p, 8.15).getLocation(); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 90, 110, 130, 150) + 0.80 * s.getFinalAP(); }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 75, 110, 145, 180, 215) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player a = Kit.aimedAllyOrSelf(c, 8.15);
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            Kit.shield(c, a, shield(s), 40);
            Fx.shield(a, Material.LIME_STAINED_GLASS, 40);
            Fx.ringOn(a, 5, Material.LIME_STAINED_GLASS, 40); // zone de l'explosion, collée au porteur
            Fx.itemOn(a, Material.PITCHER_POD, 2.8, 0.7, 40);
            Kit.later(40, () -> {
                if (!Kit.alive(a) || !Kit.hasChampion(c)) return;
                Fx.explode(a.getLocation(), 5, Material.LIME_STAINED_GLASS, Material.FLOWERING_AZALEA_LEAVES);
                Kit.sound(a, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.6f);
                for (var e : Kit.enemies(c, a.getLocation(), 5)) { Kit.magic(c, e, dmg); Kit.slow(e, slow, 40); }
            });
            Kit.sound(c, Sound.BLOCK_AZALEA_LEAVES_PLACE, 1f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f sur un allié (ou soi) ; après 2 s il explose : %.0f dégâts magiques et ralentissement de %.0f%%.",
                    shield(s), dmg(s), Kit.at(getLevel(), 40, 45, 50, 55, 60));
        }
    }

    class R extends BaseAbility {
        private Fx.Model crown;
        private long summoning = 0; // fin du lancer en cours
        R() {
            super("r_ivern", "Marguerite !", Material.OXEYE_DAISY, AbilitySlot.R,
                    new double[]{140, 130, 120}, 12, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double ad(ChampionStats s) { return Kit.at(getLevel(), 70, 100, 130) + 0.15 * s.getFinalAP(); }
        private double wave(ChampionStats s) { return Kit.at(getLevel(), 90, 140, 190) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (System.currentTimeMillis() < summoning) { cancelCast(); return; }
            if (daisy != null && daisy.alive()) { // relance : ordre donné à Marguerite
                deferCooldown();
                LivingEntity e = Kit.aimed(c, 25);
                daisy.focus(e);
                if (e == null) daisy.mob().getPathfinder().moveTo(Kit.ground(c, 25), 1.6);
                Kit.msg(c, e != null ? "🌼 Marguerite attaque !" : "🌼 Marguerite se déplace", NamedTextColor.YELLOW);
                return;
            }
            Location front = c.getLocation().add(Kit.facing(c).multiply(3.5));
            Location at = Kit.free(front) ? front : c.getLocation();
            // 0,5 s de lancer : une pâquerette géante s'ouvre là où Marguerite va surgir
            summoning = System.currentTimeMillis() + 500;
            deferCooldown(); overrideCost(0);
            Kit.slow(c, 0.95, 10);
            Kit.ring(at, 1.6, Material.LIME_STAINED_GLASS, 10);
            var bloom = Fx.model(at, 0, 0.2, 16, flower(0.15, 1.6));
            Kit.later(1, () -> bloom.pose(90, 0, 1, 9));
            Kit.later(10, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { clearCostOverride(); bloom.remove(); return; }
                Fx.explode(at, 2, Material.LIME_STAINED_GLASS, Material.WHITE_CONCRETE);
                Fx.crack(at, Kit.facing(c), 2, Material.DIRT, 14);
                call(c, s, at);
            });
            Kit.sound(c, Sound.BLOCK_ROOTED_DIRT_BREAK, 1f, 0.5f);
        }
        /** Fleur : cœur jaune et huit pétales blancs, à la hauteur {@code y}. */
        private List<Part> flower(double y, double size) {
            List<Part> l = new ArrayList<>(List.of(new Part(Material.YELLOW_CONCRETE, 0, y + 0.06, 0, 0.4 * size, 0.16, 0.4 * size)));
            for (int i = 0; i < 8; i++) {
                double a = i * Math.PI / 4, k = 0.42 * size;
                l.add(new Part(Material.WHITE_CONCRETE, Math.cos(a) * k, y, Math.sin(a) * k, 0.3 * size, 0.08, 0.3 * size));
            }
            return l;
        }
        private void call(Player c, ChampionStats s, Location at) {
            double wave = wave(s), res = Kit.byLevel(c, 30, 90);
            long castAt = System.currentTimeMillis();
            Stacks smash = new Stacks(3, 4000);
            long[] nextWave = {0};
            daisy = Summon.of(c, at, IronGolem.class, "Marguerite")
                    .hp(Kit.byLevel(c, 1000, 4400) + 0.50 * s.getFinalAP()).resist(res, res)
                    .attack(ad(s), Kit.at(getLevel(), 0.975, 1.088, 1.2), 2.4, DmgType.PHYSICAL)
                    .life(900).speed(1.5).aggro(10)
                    .onTick(d -> { // elle préfère les champions aux monstres et aux sbires
                        Player near = null; double best = 8;
                        for (Player p : Kit.enemyChampions(c, d.location(), 8)) {
                            double x = p.getLocation().distance(d.location());
                            if (x < best && c.canSee(p)) { best = x; near = p; }
                        }
                        if (near != null && smash.get(near) == 0) d.focus(near);
                    })
                    .onHit((d, e) -> {
                        if (smash.add(e) < 3 || System.currentTimeMillis() < nextWave[0]) return;
                        smash.consume(e);
                        nextWave[0] = System.currentTimeMillis() + 3000;
                        var dir = Kit.toward(d.location(), e.getLocation());
                        // Onde de choc : le sol se fend sur 8 blocs, des mottes et des fleurs jaillissent
                        Fx.crack(d.location(), dir, 8, Material.ROOTED_DIRT, 12);
                        for (int k = 1; k <= 4; k++) Fx.spikes(d.location().add(dir.clone().multiply(2 * k - 0.6)), 0.9, 4, k % 2 == 0 ? Material.MOSS_BLOCK : Material.ROOTED_DIRT, 8);
                        d.location().getWorld().playSound(d.location(), Sound.ITEM_MACE_SMASH_GROUND, 1f, 0.7f);
                        for (var x : Kit.inLine(c, d.location(), dir, 8, 1)) { Kit.magic(c, x, wave); Kit.knockup(x, 20); }
                    })
                    .onEnd(d -> {
                        if (crown != null) crown.remove();
                        clearCostOverride();
                        triggerCooldown(c, s);
                        reduceCooldown(c, (System.currentTimeMillis() - castAt) / 1000.0);
                    }).spawn();
            crown = Fx.model(at, 0, 1, 902, flower(2.85, 1.3)); // sa fleur sur la tête
            crown.ride(daisy.mob(), 1, 900);
            Kit.sound(c, Sound.ENTITY_IRON_GOLEM_REPAIR, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Appelle Marguerite 45 s : %.0f dégâts par coup ; au 3e coup sur la même cible, onde de %.0f dégâts magiques qui projette 1 s. Relancer pour lui donner un ordre.", ad(s), wave(s));
        }
    }
}
