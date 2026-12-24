package fr.lolmc.champion.impl.adc;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.rune.RuneManager;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.Balance;
import fr.lolmc.util.TargetingUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Ashe, valeurs du wiki LoL. */
public final class Ashe extends BaseChampion {

    private boolean lastCrit = false;                 // la dernière attaque était-elle critique ?
    // Concentration : 4 charges au plus, gardées 4 s puis perdues une par seconde
    private int focus = 0;
    private long focusUntil = 0;
    // Tir concentré : 6 s d'attaques en rafale
    private long flurryUntil = 0;
    private double flurry = 1.10;

    private static final Material FROST = Material.LIGHT_BLUE_STAINED_GLASS;
    /** Flèche de cristal géante, pointe vers l'avant. */
    private static final List<Part> CRYSTAL_ARROW = List.of(
            new Part(Material.PACKED_ICE, 0, 0, -0.6, 0.3, 0.3, 3.4), new Part(Material.SEA_LANTERN, 0, 0, 1.0, 0.45, 0.45, 0.9),
            new Part(Material.BLUE_ICE, 0, 0, 1.5, 1.7, 0.3, 0.6), new Part(Material.BLUE_ICE, 0, 0, 1.5, 0.3, 1.2, 0.6), new Part(Material.BLUE_ICE, 0, 0, 2.0, 1.0, 0.8, 0.6), new Part(Material.BLUE_ICE, 0, 0, 2.5, 0.4, 0.4, 0.7),
            new Part(FROST, 0, 0, 1.4, 2.2, 0.9, 1.6), new Part(FROST, 0.4, 0, -2.0, 0.7, 0.08, 0.9), new Part(FROST, -0.4, 0, -2.0, 0.7, 0.08, 0.9), new Part(FROST, 0, 0.4, -2.0, 0.08, 0.7, 0.9), new Part(FROST, 0, 0, -3.0, 0.5, 0.5, 1.8));
    /** Esprit faucon aux ailes déployées. */
    private static final List<Part> HAWK = List.of(
            new Part(Material.PACKED_ICE, 0, 0, 0, 0.4, 0.35, 1.1), new Part(Material.SEA_LANTERN, 0, 0.12, 0.65, 0.32, 0.3, 0.35), new Part(Material.GOLD_BLOCK, 0, 0.05, 0.88, 0.1, 0.1, 0.16),
            new Part(FROST, 0.75, 0.12, 0, 1.1, 0.08, 0.7), new Part(FROST, -0.75, 0.12, 0, 1.1, 0.08, 0.7), new Part(FROST, 1.5, 0.2, -0.2, 0.6, 0.06, 0.45), new Part(FROST, -1.5, 0.2, -0.2, 0.6, 0.06, 0.45), new Part(FROST, 0, 0, -0.8, 0.5, 0.06, 0.7));

    public Ashe() {
        super("ashe", "Ashe", ChampionRole.ADC,
                new ChampionStats(610, 59, 0, 26, 33, 0.658, 0, 325, 6, 3.5));
        getStats().setGrowthStats(101, 3, 4.6, 1.1, 0.03, 0.55);
        setLolAttackRange(600);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.5, ResourceSystem.ResourceType.MANA, 280, 35, 7, 0.65);
    }

    /** Modèle accroché à une unité ({@code spin} : degrés par tick, 0 = tourné comme elle) ; disparaît si elle meurt ou devient invisible. */
    private static Fx.Model attach(LivingEntity e, double height, double scale, double spin, int ticks, List<Part> parts) {
        Fx.Model m = Fx.model(e.getLocation().add(0, height, 0), e.getLocation().getYaw(), scale, ticks + 1, parts);
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            if (!Kit.alive(e) || e instanceof Player p && Stealth.is(p)) { m.remove(); return; }
            Location at = e.getLocation().add(0, height, 0);
            m.move(at);
            if (spin != 0) m.pose(spin * (i + 1), 0, scale, 1);
            else if (i % 2 == 0) m.pose(at.getYaw(), 0, scale, 2);
        });
        return m;
    }

    // ── Passif Tir de givre ──

    /** Ralentissement selon le niveau (20 → 30 %). */
    private static double frost(Player c) { return Kit.byLevel(c, 0.20, 0.30); }
    private boolean flurrying() { return System.currentTimeMillis() < flurryUntil; }

    /**
     * Les critiques n'infligent pas de dégâts bonus ; les attaques contre une cible ralentie sont
     * multipliées par 1 + chance de critique × (1 + dégâts critiques bonus).
     */
    @Override public double basicAttackDamage(Player attacker, LivingEntity target, double ad, boolean crit) {
        lastCrit = crit;
        if (flurrying()) ad *= flurry; // rafale de 5 flèches : 110 à 130 % AD au total
        var cc = LolPlugin.getInstance().getCCManager();
        if (cc != null && cc.isSlowed(target)) return ad * (1 + getStats().getFinalCritChance() * (1 + getStats().getBonusCritDamage()));
        return ad;
    }

    /** Charges actuelles, moins une par seconde passé les 4 s. */
    private int focusStacks() {
        long over = System.currentTimeMillis() - focusUntil;
        return over <= 0 ? focus : Math.max(0, focus - 1 - (int) (over / 1000));
    }
    private void gainFocus(Player c) {
        if (flurrying()) return;
        int before = focusStacks();
        focus = Math.min(4, before + 1);
        focusUntil = System.currentTimeMillis() + 4000;
        if (before < 4 && focus == 4) Fx.rise(c, FROST, 6); // Tir concentré prêt
    }
    @Override public void onDeath(Player self, Player killer) { focus = 0; flurryUntil = 0; }

    class AA extends BasicAttackAbility {
        AA() { super("ashe", Material.ARROW, 6.0f, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            gainFocus(c);
            if (flurrying()) Fx.cut(t, FROST, 2);
            if (!(t instanceof Player)) return;
            double slow = frost(c);
            Kit.slow(t, slow, 40);
            // Critique : ralentissement doublé, qui retombe à la valeur normale en 1 s
            if (lastCrit) { Kit.slowDecaying(t, 2 * slow, 40); Kit.impact(t, Material.PACKED_ICE); }
        }
    }

    // ── Sorts ──

    class Q extends BaseAbility {
        Q() {
            super("q_ashe", "Tir concentré", Material.SPECTRAL_ARROW, AbilitySlot.Q,
                    new double[]{0, 0, 0, 0, 0}, 0, 0, DamageType.PHYSICAL); // limité par les charges, pas par une recharge
            resourceCost = 30;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (flurrying() || focusStacks() < 4) {
                cancelCast();
                Kit.msg(c, flurrying() ? "Tir concentré déjà actif" : "🏹 Concentration " + focusStacks() + "/4 : attaque pour charger", NamedTextColor.GRAY);
                return;
            }
            focus = 0;
            flurryUntil = System.currentTimeMillis() + 6000;
            flurry = Kit.at(getLevel(), 1.10, 1.15, 1.20, 1.25, 1.30);
            Kit.attackSpeed(c, Kit.at(getLevel(), 0.20, 0.30, 0.40, 0.50, 0.60), 120);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            // Cinq flèches de glace tournent autour d'elle tant que la rafale dure
            attach(c, 1.1, 1, 9, 120, List.of(
                    new Part(Material.BLUE_ICE, 1.0, 0, 0, 0.1, 0.1, 0.8), new Part(Material.BLUE_ICE, 0.31, 0.15, 0.95, 0.8, 0.1, 0.1), new Part(Material.BLUE_ICE, -0.81, -0.1, 0.59, 0.1, 0.1, 0.8),
                    new Part(Material.BLUE_ICE, -0.81, 0.2, -0.59, 0.1, 0.1, 0.8), new Part(Material.BLUE_ICE, 0.31, -0.15, -0.95, 0.8, 0.1, 0.1), new Part(FROST, 0, 0, 0, 1.5, 0.05, 1.5)));
            Fx.wave(c.getLocation(), 1.6, FROST, 9);
            Kit.msg(c, "🏹 Tir concentré (6 s)", NamedTextColor.AQUA);
            Kit.sound(c, Sound.ITEM_CROSSBOW_QUICK_CHARGE_3, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Demande 4 charges (une par attaque). Pendant 6 s : +%.0f%% de vitesse d'attaque et attaques en rafale (%.0f%% de l'AD).",
                    Kit.at(getLevel(), 20, 30, 40, 50, 60), Kit.at(getLevel(), 110, 115, 120, 125, 130));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_ashe", "Volée", Material.TIPPED_ARROW, AbilitySlot.W,
                    new double[]{18, 14.5, 11, 7.5, 4}, 25, 4, DamageType.PHYSICAL);
            resourceCost = 75; resourceCosts = new double[]{75, 70, 65, 60, 55};
        }
        private int arrows() { return 6 + getLevel(); }
        private double dmg(ChampionStats s) {
            return Balance.base("w_ashe", new double[]{60, 95, 130, 165, 200})[getLevel() - 1] + s.getBonusAD() * Balance.ratio("w_ashe", "ad", 1);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), cone = 4.625 * (arrows() - 1); // 27,75° à 46,25° selon le rang
            Vector dir = c.getEyeLocation().getDirection();
            Set<UUID> struck = new HashSet<>(); // une seule flèche blesse un même ennemi
            Fx.slash(c, 1.8, cone + 20, FROST);
            for (int i = 0; i < arrows(); i++) {
                Vector d = dir.clone().rotateAroundY(Math.toRadians(-cone / 2 + 4.625 * i));
                TargetingUtil.launchSkillshot(c, c.getEyeLocation(), d, 12, 0.4, false, 20,
                        new ItemStack(Material.SPECTRAL_ARROW), 0.8f, FROST, e -> {
                            if (!struck.add(e.getUniqueId())) return;
                            Kit.phys(c, e, dmg);
                            Fx.cut(e, FROST, 1);
                            if (e instanceof Player) Kit.slow(e, frost(c), 40);
                        }, null);
            }
            Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1f, 1.2f);
            Kit.sound(c, Sound.BLOCK_GLASS_BREAK, 0.5f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%d flèches en éventail : %.0f dégâts physiques et Tir de givre (2 s) au premier ennemi touché par chacune.", arrows(), dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ashe", "Faucon", Material.FEATHER, AbilitySlot.E,
                    new double[]{90, 80, 70, 60, 50}, 60, 0, DamageType.TRUE);
            maxCharges = 2; chargeLockout = 5;
        }
        /** Le faucon file au point visé à 14 blocs/s, révèle son trajet, puis la zone d'arrivée pendant 5 s. */
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location start = c.getEyeLocation(), goal = TargetingUtil.getAimedGroundLocation(c, 250, false);
            Vector path = goal.toVector().subtract(start.toVector());
            if (path.lengthSquared() < 1e-6) path = start.getDirection();
            int steps = (int) Math.max(1, Math.ceil(path.length() / 0.7));
            Vector dir = path.normalize();
            var teams = LolPlugin.getInstance().getTeamManager();
            var fog = InstanceHelper.fogOfWarManager(c);
            var team = teams.getTeam(c);
            Location facing = start.clone().setDirection(dir);
            Fx.Model hawk = Fx.model(start, facing.getYaw(), 1, steps + 4, HAWK);
            hawk.pose(facing.getYaw(), facing.getPitch(), 1, 1);
            new BukkitRunnable() {
                int step = 0;
                final Location pos = start.clone();
                @Override public void run() {
                    boolean landed = step >= steps || pos.getBlock().getType().isSolid();
                    if (landed || !c.isOnline()) {
                        cancel();
                        hawk.remove();
                        if (!c.isOnline()) return;
                        Fx.explode(pos, 1.5, FROST, Material.PACKED_ICE);
                        Kit.ring(pos, 10, FROST, 100); // zone révélée
                        if (fog != null && team != null) fog.revealPoint(team, pos, 10, 100L);
                        glow(100);
                        return;
                    }
                    pos.add(dir.clone().multiply(0.7));
                    hawk.move(pos);
                    if (step % 6 == 0) hawk.pose(facing.getYaw(), facing.getPitch() + (step % 12 == 0 ? 10 : -10), 1, 6); // battement
                    if (fog != null && team != null) fog.revealPoint(team, pos, 10, 10L);
                    for (Player p : glow(55)) Kit.msg(c, "🦅 Faucon : " + p.getName() + " détecté !", NamedTextColor.YELLOW);
                    step++;
                }
                private List<Player> glow(int ticks) {
                    List<Player> seen = new ArrayList<>();
                    for (var e : pos.getWorld().getNearbyEntities(pos, 10, 5, 10)) {
                        if (!(e instanceof Player p) || p.equals(c) || !teams.areEnemies(c, p)) continue;
                        p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, ticks, 0, false, false));
                        seen.add(p);
                    }
                    return seen;
                }
            }.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
            Kit.msg(c, "🦅 Faucon envoyé !", NamedTextColor.YELLOW);
            Kit.sound(c, Sound.ENTITY_PARROT_FLY, 0.8f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Envoie un faucon au point visé (portée globale) : révèle son trajet, puis la zone d'arrivée pendant 5 s. 2 charges, 5 s entre deux lancers.";
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_ashe", "Flèche de cristal enchantée", Material.DIAMOND, AbilitySlot.R,
                    new double[]{100, 80, 60}, 25, 2, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) {
            return Balance.base("r_ashe", new double[]{200, 400, 600})[Math.min(getLevel() - 1, 2)] + s.getFinalAP() * Balance.ratio("r_ashe", "ap", 1.2);
        }
        /** 15 blocs/s au départ, accélère jusqu'à 21. */
        private static double speed(double travelled) { return Math.min(21, Math.sqrt(15 * 15 + 4 * travelled)); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getLocation(), eye = c.getEyeLocation();
            Vector dir = eye.getDirection().normalize();
            Fx.Model arrow = Fx.model(eye, eye.getYaw(), 1, 270, CRYSTAL_ARROW);
            arrow.pose(eye.getYaw(), eye.getPitch(), 1, 1);
            double[] done = {0};
            Kit.repeat(0, 1, 265, i -> { // même accélération que le projectile
                if (!arrow.alive()) return;
                done[0] += speed(done[0]) / 20;
                Location at = eye.clone().add(dir.clone().multiply(done[0]));
                arrow.move(at);
                if (i % 3 == 0) Fx.scatter(at, 0.8, FROST, 2); // sillage de givre
            });
            Fx.wave(from, 1.8, FROST, 9);
            // Portée globale, ne percute que les champions
            TargetingUtil.launchSkillshot(c, eye, dir, 250, 1.2, false, R::speed, null, 0.8f, null, e -> e instanceof Player,
                    e -> shatter(c, e, dmg, from.distance(e.getLocation())), (hits, at) -> {
                        arrow.remove();
                        if (hits.isEmpty()) Kit.burst(at, Material.PACKED_ICE, 1.2);
                    });
            Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1.2f, 0.6f);
            Kit.sound(c, Sound.ENTITY_PLAYER_HURT_FREEZE, 1f, 0.6f);
        }
        private void shatter(Player c, LivingEntity main, double dmg, double dist) {
            int stun = (int) Math.min(70, 20 + dist * 2.5); // 1 à 3,5 s selon la distance
            var cc = LolPlugin.getInstance().getCCManager();
            Location at = main.getLocation();
            RuneManager.beginSingleTarget(); // cible principale : dégâts à cible unique
            try { Kit.magic(c, main, dmg); } finally { RuneManager.endSingleTarget(); }
            Kit.stun(main, stun);
            cc.markCoordinatedFire(c, main);
            cc.applyZekeConduit(c, main);
            cc.applyAftershock(c, main);
            if (main instanceof Player p) Kit.msg(p, "❄ Étourdi par la Flèche de cristal !", NamedTextColor.AQUA);
            for (var e : Kit.enemies(c, at, 4)) { // autour : mêmes dégâts et Tir de givre
                if (e.equals(main)) continue;
                Kit.magic(c, e, dmg);
                if (e instanceof Player) Kit.slow(e, frost(c), 40);
            }
            Fx.explode(at, 4, FROST, Material.BLUE_ICE);
            Fx.spikes(at, 3.6, 16, Material.PACKED_ICE, 14);
            // Prison de glace pendant tout l'étourdissement
            if (Kit.alive(main)) attach(main, 0, 1, 0, stun, List.of(
                    new Part(FROST, 0, 1.0, 0, 1.3, 2.1, 1.3), new Part(Material.PACKED_ICE, 0.65, 0.5, 0.4, 0.35, 1.2, 0.35, 0.25), new Part(Material.PACKED_ICE, -0.65, 0.6, 0.3, 0.35, 1.4, 0.35, -0.2),
                    new Part(Material.BLUE_ICE, 0.4, 0.4, -0.65, 0.35, 1.0, 0.35, -0.3), new Part(Material.BLUE_ICE, -0.4, 0.4, -0.65, 0.35, 0.9, 0.35, 0.3)));
            at.getWorld().playSound(at, Sound.BLOCK_GLASS_BREAK, 1.5f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Flèche géante de portée globale : %.0f dégâts magiques, étourdit le premier champion touché de 1 à 3,5 s selon la distance ; mêmes dégâts et ralentissement autour de lui.", dmg(s));
        }
    }
}
