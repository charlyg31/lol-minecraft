package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Sett, valeurs du wiki LoL. */
public final class Sett extends BaseChampion {

    // Cran : dégâts subis stockés, chaque part décroît de 30 %/s après 4 s
    private static final class Grit { final double total; final long at; double left; Grit(double v, long at) { total = v; left = v; this.at = at; } }
    private final Deque<Grit> grit = new ArrayDeque<>();
    // Alternance gauche / droite
    private boolean right = false;
    private long rightUntil = 0;
    // Rogne : attaques renforcées restantes
    private int qHits = 0;
    private long qUntil = 0;
    private List<Display> fists; // poings prêts, visibles au-dessus de lui

    public Sett() {
        super("sett", "Sett", ChampionRole.TOP,
                new ChampionStats(670, 60, 0, 33, 28, 0.625, 0, 340, 1.25, 7));
        getStats().setGrowthStats(114, 4, 4.7, 2.05, 0.0175, 0.5);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.FURY, 335, 0, 0, 0);
    }

    private double byLvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }
    private boolean qActive() { return qHits > 0 && System.currentTimeMillis() < qUntil; }
    private double gritTotal() { double v = 0; for (Grit g : grit) v += g.left; return v; }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        // Jauge : au plus 50 % des PV max
        ResourceSystem r = getResourceSystem();
        double max = 0.5 * getStats().getFinalMaxHP();
        if (Math.abs(max - r.getMax()) > 0.5) r.addMaxResource(max - r.getMax());
        for (Grit g : grit) if (now - g.at > 4000) g.left -= g.total * 0.075;
        grit.removeIf(g -> g.left <= 0);
        r.setCurrent(gritTotal());
        // Cœur du demi-fauve : régénération par tranche de 5 % de PV manquants
        int tiers = (int) (20 * (1 - Kit.hpRatio(self)));
        if (tiers > 0) getHPSystem().heal(tiers * Kit.byStep(self, new int[]{6, 11, 16}, 0.075, 0.25, 0.5, 1) / 2);
        if (right && now > rightUntil) right = false;
        if (!qActive()) clearFists();
        updateRange();
    }

    /** Orientation Minecraft d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Poing géant lancé de {@code from} vers {@code dir} sur {@code dist} blocs en {@code ticks}. */
    private static void fist(Location from, Vector dir, double dist, int ticks, double scale, Material skin) {
        List<Fx.Part> l = new ArrayList<>(List.of(new Fx.Part(skin, 0, 0, 0, 1.7, 1.4, 1.3), new Fx.Part(skin, 0.95, -0.25, 0.3, 0.35, 0.5, 1.0),
                new Fx.Part(Material.RED_CONCRETE, 0, 0, -0.95, 1.25, 1.1, 0.6), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0, -2.1, 0.9, 0.8, 1.7)));
        for (int i = 0; i < 4; i++) l.add(new Fx.Part(skin, -0.63 + 0.42 * i, 0.2, 0.8, 0.36, 0.75, 0.45));
        double yaw = yaw(dir);
        Fx.Model m = Fx.model(from, yaw, scale * 0.4, ticks + 8, l);
        Kit.later(1, () -> m.pose(yaw, 0, scale, Math.max(1, ticks - 1)));
        Kit.repeat(0, 1, ticks, i -> m.move(from.clone().add(dir.clone().multiply(dist * (i + 1) / ticks))));
        Kit.later(ticks + 3, () -> m.pose(yaw, 0, 0.01, 4));
    }
    private void clearFists() { if (fists != null) { Fx.clear(fists); fists = null; } }

    private void updateRange() { setAutoAttackRange(2.55 + (qActive() || right ? 0.5 : 0)); }

    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        double room = 0.5 * getStats().getFinalMaxHP() - gritTotal();
        if (room > 0) grit.add(new Grit(Math.min(room, taken), System.currentTimeMillis()));
    }

    @Override public void onDeath(Player self, Player killer) { grit.clear(); getResourceSystem().setCurrent(0); right = false; qHits = 0; clearFists(); updateRange(); }

    class AA extends BasicAttackAbility {
        AA() { super("sett", Material.IRON_NUGGET, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (qActive()) {
                qHits--;
                double pct = 0.01 + Kit.at(Kit.rank(c, 1), 0.01, 0.015, 0.02, 0.025, 0.03) * s.getFinalAD() / 100;
                double bonus = Kit.at(Kit.rank(c, 1), 10, 20, 30, 40, 50) + pct * Kit.maxHp(t);
                Kit.phys(c, t, Kit.isMonster(t) ? Math.min(400, bonus) : bonus);
                fist(c.getLocation().add(0, 1.1, 0), Kit.toward(c.getLocation(), t.getLocation()), Math.max(0.8, Kit.flatDistance(c.getLocation(), t.getLocation()) - 0.6), 3, 0.5, Material.ORANGE_TERRACOTTA);
                Kit.impact(t, Material.ORANGE_STAINED_GLASS);
            }
            if (right) {
                right = false;
                Fx.cut(t, Material.YELLOW_STAINED_GLASS, 2);
                Kit.phys(c, t, byLvl(5, 90) + 0.55 * s.getBonusAD());
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 0.8f, 0.8f);
            } else {
                // Le poing droit suit 8 fois plus vite
                right = true;
                rightUntil = System.currentTimeMillis() + 2000;
                Kit.later((int) Math.max(2, 20 / Math.max(0.1, s.getFinalAttackSpeed()) / 8), () -> {
                    if (right && Kit.alive(c)) LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
                });
            }
            updateRange();
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_sett", "Rogne", Material.IRON_BLOCK, AbilitySlot.Q,
                    new double[]{9, 8, 7, 6, 5}, 0, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            qHits = 2;
            qUntil = System.currentTimeMillis() + 5000;
            right = false;
            updateRange();
            Fx.rise(c, Material.ORANGE_STAINED_GLASS, 10);
            clearFists();
            fists = Fx.itemOn(c, Material.BLAZE_POWDER, 2.7, 0.7, 100);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Vector look = Kit.facing(c);
            for (Player e : Kit.enemyChampions(c, c.getLocation(), 20))
                if (c.canSee(e) && Kit.toward(c.getLocation(), e.getLocation()).dot(look) > 0.3) { Kit.speed(c, 0.30, 30); break; }
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Les 2 prochaines attaques (5 s) infligent +%.0f dégâts physiques et %.1f%% des PV max. +30%% de vitesse vers un champion ennemi.",
                    Kit.at(getLevel(), 10, 20, 30, 40, 50), 1 + Kit.at(getLevel(), 1, 1.5, 2, 2.5, 3) * s.getFinalAD() / 100);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_sett", "Coup cathartique", Material.MACE, AbilitySlot.W,
                    new double[]{18, 16.5, 15, 13.5, 12}, 7.9, 0, DamageType.MIXED);
            previewLine(7.9, 3);
        }
        private double dmg(ChampionStats s, double spent) {
            return Kit.at(getLevel(), 80, 100, 120, 140, 160) + spent * (0.25 + 0.25 * s.getBonusAD() / 100);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double spent = gritTotal();
            boolean golden = spent >= 0.45 * s.getFinalMaxHP(); // 90 % de la jauge
            grit.clear();
            getResourceSystem().setCurrent(0);
            double dmg = dmg(s, spent);
            // Bouclier de 3 s qui décroît après 0,75 s : 5 parts qui expirent l'une après l'autre
            for (int i = 1; i <= 5 && spent > 0; i++) {
                double part = spent / 5;
                s.addShield(part);
                Kit.later(15 + 9 * i, () -> s.addShield(-part));
            }
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, 15);
            // Annonce : le cône qui s'élargit, avec la bande centrale des dégâts bruts, jusqu'au coup
            List<Fx.Part> floor = new ArrayList<>();
            for (int i = 0; i < 10; i++) floor.add(new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0.06, 0.79 * (i + 0.5), 2 * (1.5 + 0.16 * (i + 0.5)), 0.04, 0.79));
            floor.add(new Fx.Part(Material.YELLOW_CONCRETE, 0, 0.09, 3.95, 0.8, 0.04, 7.9));
            Fx.Model sign = Fx.model(c.getLocation(), yaw(dir), 1, 16, floor);
            Kit.repeat(0, 1, 15, i -> { if (Kit.alive(c)) sign.move(c.getLocation()); else sign.remove(); });
            Fx.orbit(c, golden ? Material.GOLD_BLOCK : Material.ORANGE_STAINED_GLASS, 4, 0.9, 15);
            if (spent > 0) Fx.shield(c, golden ? Material.YELLOW_STAINED_GLASS : Material.ORANGE_STAINED_GLASS, 60);
            Kit.later(15, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation();
                List<LivingEntity> center = Kit.inLine(c, from, dir, 7.9, 0.4);
                for (var e : Kit.inLine(c, from, dir, 7.9, 3.1)) {
                    if (center.contains(e)) { Kit.pure(c, e, dmg); continue; }
                    // Le cône s'élargit de 300 à 620 unités
                    Vector to = e.getLocation().toVector().subtract(from.toVector()).setY(0);
                    double along = to.dot(dir), side = to.subtract(dir.clone().multiply(along)).length();
                    if (side <= 2.0 + 1.6 * Math.max(0, along) / 7.9) Kit.phys(c, e, dmg);
                }
                fist(from.clone().add(0, 1.3, 0), dir, 6.8, 4, golden ? 1.9 : 1.5, golden ? Material.GOLD_BLOCK : Material.ORANGE_TERRACOTTA);
                Fx.crack(from, dir, 7.9, Material.YELLOW_CONCRETE, 10);
                Fx.slash(from.clone().add(0, 0.6, 0), dir, 7.9, 46, Material.ORANGE_STAINED_GLASS);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Dépense tout le cran : bouclier du même montant (3 s), puis %.0f dégâts physiques + %.0f%% du cran. Dégâts bruts au centre.",
                    dmg(s, 0), 25 + 0.25 * s.getBonusAD());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_sett", "Casse-tête", Material.ANVIL, AbilitySlot.E,
                    new double[]{16, 14.5, 13, 11.5, 10}, 4.5, 0, DamageType.PHYSICAL);
            previewLine(4.5, 2.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 70, 90, 110, 130) + 0.60 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, 10);
            Fx.model(c.getLocation(), yaw(dir), 1, 9, List.of(new Fx.Part(Material.RED_STAINED_GLASS, 0, 0.06, 0, 2.8, 0.04, 9),
                    new Fx.Part(Material.RED_CONCRETE, 1.4, 0.1, 0, 0.12, 0.12, 9), new Fx.Part(Material.RED_CONCRETE, -1.4, 0.1, 0, 0.12, 0.12, 9)));
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location at = c.getLocation();
                // Deux mains se referment sur lui, une de chaque côté
                for (int side = -1; side <= 1; side += 2) {
                    Vector out = dir.clone().multiply(side);
                    fist(at.clone().add(out.clone().multiply(4.5)).add(0, 1, 0), out.clone().multiply(-1), 3.3, 5, 0.9, Material.ORANGE_TERRACOTTA);
                }
                List<LivingEntity> front = new ArrayList<>(), back = new ArrayList<>();
                for (var e : Kit.inLine(c, at.clone().subtract(dir.clone().multiply(4.5)), dir, 9, 1.4))
                    (e.getLocation().toVector().subtract(at.toVector()).dot(dir) >= 0 ? front : back).add(e);
                boolean both = !front.isEmpty() && !back.isEmpty();
                List<LivingEntity> all = new ArrayList<>(front);
                all.addAll(back);
                for (var e : all) {
                    Kit.phys(c, e, dmg + (Kit.isMonster(e) ? byLvl(125, 250) : 0));
                    int flight = (int) Math.ceil(Math.min(4.5, Math.max(0, Kit.flatDistance(e.getLocation(), at) - 1.2)) / 18 * 20);
                    Kit.pull(e, at, 4.5, 18);
                    Kit.slow(e, 0.70, 10);
                    if (both) Kit.stun(e, flight + 20); // 1 s à partir de l'arrivée
                    Kit.impact(e, Material.RED_STAINED_GLASS);
                }
                Kit.sound(c, both ? Sound.BLOCK_ANVIL_LAND : Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.8f, 0.9f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Attire les ennemis devant et derrière : %.0f dégâts physiques et ralentissement de 70%%. S'il y en a des deux côtés, tous sont étourdis 1 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_sett", "Le Clou du spectacle", Material.NETHERITE_BLOCK, AbilitySlot.R,
                    new double[]{120, 100, 80}, 4.65, 0, DamageType.PHYSICAL);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 300, 400) + 1.20 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player target = Kit.aimedChampion(c, 4.65);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            double dmg = dmg(s) + Kit.at(getLevel(), 0.40, 0.50, 0.60) * Math.max(0, Kit.stats(target).getBonusHP());
            Kit.dashTo(c, target, 14, () -> {
                Vector dir = Kit.facing(c);
                Kit.reveal(c, target, 40);
                Kit.stun(target, 24);
                // La cible est portée jusqu'au point d'impact (sauf si elle est immunisée)
                boolean held = Kit.immobilized(target);
                boolean[] flying = {held};
                Kit.repeat(0, 1, 24, i -> {
                    if (!flying[0] || !Kit.alive(c) || !Kit.alive(target)) return;
                    Location at = c.getLocation().add(dir.clone().multiply(0.8)).add(0, 0.6, 0);
                    if (!Kit.free(at)) at = c.getLocation();
                    at.setYaw(target.getLocation().getYaw()); at.setPitch(target.getLocation().getPitch());
                    target.teleport(at);
                });
                // Annonce de l'écrasement : même point et même rayon que l'onde de choc
                Location crash = c.getLocation();
                for (int i = 0; i < 12; i++) {
                    Location next = crash.clone().add(dir.clone().multiply(0.5));
                    if (!Kit.free(next) && !Kit.free(next.add(0, 1, 0))) break;
                    crash = next;
                }
                Kit.ring(crash, 6, Material.RED_STAINED_GLASS, 19);
                Fx.disc(crash, 6, Material.ORANGE_STAINED_GLASS, 19);
                Fx.trail(c, Material.YELLOW_STAINED_GLASS, 19);
                Kit.dash(c, c.getLocation().add(dir.clone().multiply(6)), 6.3, () -> { // choc 1,2 s après le lancer à portée maximale
                    flying[0] = false;
                    if (!Kit.alive(c)) return;
                    Location at = c.getLocation();
                    for (var e : Kit.enemies(c, at, 6)) {
                        double far = Math.min(1, Kit.flatDistance(at, e.getLocation()) / 6);
                        Kit.phys(c, e, e.equals(target) && held ? dmg : dmg * (1 - 0.75 * far));
                        Kit.slow(e, 0.99, 20);
                    }
                    // Cratère : fissures en étoile, dalles soulevées et onde de choc
                    for (int i = 0; i < 6; i++) {
                        double a = Math.PI / 3 * i;
                        Fx.crack(at, new Vector(Math.cos(a), 0, Math.sin(a)), 5.8, Material.ORANGE_CONCRETE, 20);
                    }
                    Fx.spikes(at, 3, 12, Material.COARSE_DIRT, 18);
                    Fx.wave(at, 6, Material.YELLOW_STAINED_GLASS, 10);
                    Kit.sound(c, Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 0.8f);
                    Kit.dash(c, at.clone().add(dir.clone().multiply(2.5)), 9.3, null); // glissade finale
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Attrape un champion et l'écrase plus loin : %.0f dégâts physiques + %.0f%% de ses PV bonus. Les ennemis autour en subissent jusqu'à 75%% de moins selon la distance.",
                    dmg(s), 100 * Kit.at(getLevel(), 0.40, 0.50, 0.60));
        }
    }
}
