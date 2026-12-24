package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import java.util.List;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Rek'Sai, valeurs du wiki LoL : en surface elle frappe, enfouie elle se soigne et sent les vibrations. */
public final class RekSai extends BaseChampion {

    private BaseAbility[] surfaceSet, burrowSet;
    private boolean burrowed;
    private double heldSpeed;                 // vitesse bonus de l'enfouissement
    private long lastCombat, healAfter;
    private int wrath;                        // attaques restantes du Courroux de la reine
    private long wrathUntil;
    private boolean wrathSpeed;
    private int ticks;
    private boolean traveling;
    private Location mound;                   // dernière position sous terre
    private final Stacks prey = new Stacks(1, 5000);              // champions blessés, cibles possibles du R
    private final Map<UUID, Long> knockImmune = new HashMap<>();
    private final Map<UUID, Location> lastSeen = new HashMap<>();
    private final Deque<Burrow> tunnels = new ArrayDeque<>();

    public RekSai() {
        super("reksai", "Rek'Sai", ChampionRole.JUNGLE,
                new ChampionStats(600, 62, 0, 35, 32, 0.667, 0, 340, 1.75, 2.5));
        getStats().setGrowthStats(99, 3, 4.5, 2.05, 0.02, 0.5);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(2.5, ResourceSystem.ResourceType.FURY, 100, 0, 0, 0);
    }

    // ── Fureur des Xer'Sai (passif) ──

    private void fury(Player c, double v) {
        Kit.resource(c, v);
        healAfter = burrowed ? System.currentTimeMillis() + 5000 : 0;
    }
    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) {
        lastCombat = System.currentTimeMillis();
        if (Kit.isChampion(t)) prey.add(t);
    }
    @Override public void onDamageTaken(Player c, Player attacker, double taken, boolean ability) { lastCombat = System.currentTimeMillis(); }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        ticks++;
        if (wrathSpeed && (now >= wrathUntil || wrath <= 0)) endWrath();
        double fury = getResourceSystem().getCurrent();
        if (burrowed) {
            if (fury > 0 && now >= healAfter && Kit.hpRatio(c) < 1) { // 100 de fureur en 3 s
                double used = Math.min(fury, 100 / 12.0);
                Kit.resource(c, -used);
                Kit.heal(c, c, used / 100 * Kit.byLevel(c, 0.09, 0.20) * Kit.maxHp(c));
            }
            if (ticks % 4 == 0) tremorSense(c);
            // Bosse de terre qui trahit son passage sous le sol
            if (mound != null && mound.getWorld().equals(c.getWorld()) && mound.distance(c.getLocation()) > 0.4 && !traveling && !Stealth.is(c))
                Fx.scatter(mound, 0.6, Material.COARSE_DIRT, 4);
            mound = c.getLocation();
        } else if (fury > 0 && now - lastCombat > 8000) Kit.resource(c, -5);
        if (c.isSneaking() && !traveling) for (Burrow b : tunnels) if (b.enter(c)) break;
        for (Burrow b : tunnels.toArray(new Burrow[0])) b.watch(c);
    }
    /** Enfouie, elle repère chaque seconde les champions ennemis en mouvement à moins de 15 blocs. */
    private void tremorSense(Player c) {
        for (Player p : Kit.enemyChampions(c, c.getLocation(), 15)) {
            Location old = lastSeen.put(p.getUniqueId(), p.getLocation());
            if (old == null || !old.getWorld().equals(p.getWorld()) || old.distance(p.getLocation()) < 0.4) continue;
            Kit.reveal(c, p, 22);
            Kit.ring(p.getLocation(), 1.2, Material.PURPLE_STAINED_GLASS, 14);
        }
    }

    private void setBurrowed(Player c, boolean on) {
        if (surfaceSet == null) {
            surfaceSet = getAbilities().clone();
            burrowSet = new BaseAbility[]{surfaceSet[0], new BurrowQ(), new Unburrow(), new Tunnel(), surfaceSet[4]};
        }
        if (burrowed == on) return;
        burrowed = on;
        BaseAbility[] set = on ? burrowSet : surfaceSet;
        for (int i = 1; i < 5; i++) { set[i].setLevel(getLevelSystem().getAbilityRank(i)); setAbility(i, set[i]); }
        set[2].triggerCooldown(c, getStats());
        for (int i = 1; i < 5; i++) refreshSlot(c, i);
        double speed = on ? Kit.at(getLevelSystem().getAbilityRank(2), 5, 10, 15, 20, 25) : 0;
        getStats().addBonusMoveSpeed(speed - heldSpeed);
        heldSpeed = speed;
        setLolAttackRange(on ? 125 : 175);
        healAfter = 0;
        lastSeen.clear();
        if (on) endWrath();
        mound = null;
        if (on) { // elle plonge : la terre s'ouvre
            Fx.scatter(c.getLocation(), 1.6, Material.COARSE_DIRT, 12);
            Fx.disc(c.getLocation(), 1.1, Material.BLACK_STAINED_GLASS, 14);
        } else Fx.scatter(c.getLocation(), 1.6, Material.COARSE_DIRT, 10);
        Kit.sound(c, on ? Sound.ENTITY_WARDEN_DIG : Sound.ENTITY_WARDEN_EMERGE, 0.8f, 1.5f);
    }
    private void endWrath() {
        wrath = 0;
        if (wrathSpeed) { wrathSpeed = false; getStats().addBonusAttackSpeed(-0.35); }
    }
    /** Sort de terre et projette les ennemis proches. */
    private void surface(Player c) {
        int rank = Math.max(1, getLevelSystem().getAbilityRank(2));
        double dmg = Kit.at(rank, 30, 55, 80, 105, 130) + 0.80 * getStats().getFinalAP();
        setBurrowed(c, false);
        long now = System.currentTimeMillis();
        Fx.spikes(c.getLocation(), 2.4, 12, Material.DRIPSTONE_BLOCK, 8);
        Fx.wave(c.getLocation(), 2.5, Material.PURPLE_STAINED_GLASS, 9);
        var hit = Kit.enemies(c, c.getLocation(), 2.5);
        for (var e : hit) {
            Kit.magic(c, e, dmg);
            if (!Kit.alive(e) || knockImmune.getOrDefault(e.getUniqueId(), 0L) > now) continue;
            knockImmune.put(e.getUniqueId(), now + (long) Kit.at(rank, 10000, 9000, 8000, 7000, 6000));
            if (Kit.isMinion(e)) Kit.knockback(e, c.getLocation(), 1.5, 8);
            else Kit.knockup(e, 20);
        }
        if (!hit.isEmpty()) fury(c, 25);
    }
    @Override public void onDeath(Player c, Player killer) { traveling = false; endWrath(); setBurrowed(c, false); }

    class AA extends BasicAttackAbility {
        AA() { super("reksai", Material.PRISMARINE_SHARD, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            fury(c, Kit.isMinion(t) ? 4 : 25);
            if (wrath > 0 && System.currentTimeMillis() < wrathUntil) {
                wrath--;
                wrathUntil = System.currentTimeMillis() + 3000;
                double bonus = wrathPct() * s.getFinalAD();
                Kit.phys(c, t, bonus);
                for (var e : Kit.enemies(c, c.getLocation(), 3.25)) if (!e.equals(t)) Kit.phys(c, e, bonus);
                Fx.slash(c, 3.25, 360, Material.PURPLE_STAINED_GLASS); // ses lames balaient tout autour
            }
            if (burrowed) surface(c); // attaquer la fait sortir de terre
        }
    }
    private double wrathPct() { return Kit.at(Math.max(1, getLevelSystem().getAbilityRank(1)), 0.30, 0.35, 0.40, 0.45, 0.50); }

    // ══ En surface ════════════════════════════════════════════════

    class Q extends BaseAbility {
        Q() { super("q_reksai", "Courroux de la reine", Material.AMETHYST_SHARD, AbilitySlot.Q, new double[]{4, 3.5, 3, 2.5, 2}, 0, 0, DamageType.PHYSICAL); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            wrath = 3;
            wrathUntil = System.currentTimeMillis() + 3000;
            if (!wrathSpeed) { wrathSpeed = true; s.addBonusAttackSpeed(0.35); }
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ATTACK, 1f, 1.4f);
            Fx.rise(c, Material.PURPLE_STAINED_GLASS, 8);
            Fx.icon(c, Material.AMETHYST_SHARD, 20);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("3 prochaines attaques : +35%% de vitesse d'attaque et +%.0f dégâts physiques à la cible et autour.",
                    Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50) * s.getFinalAD());
        }
    }

    class W extends BaseAbility {
        W() { super("w_reksai", "Enfouissement", Material.COARSE_DIRT, AbilitySlot.W, new double[]{4}, 0, 0, DamageType.MAGICAL); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown(); // la recharge passe sur l'autre forme
            setBurrowed(c, true);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("S'enfouit : nouveaux sorts, vitesse +%.0f, la fureur soigne et les ennemis en mouvement sont révélés.",
                    Kit.at(getLevel(), 5, 10, 15, 20, 25));
        }
    }

    class E extends BaseAbility {
        E() { super("e_reksai", "Morsure féroce", Material.BONE_MEAL, AbilitySlot.E, new double[]{6}, 2.9, 0, DamageType.PHYSICAL); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 95, 120, 145, 170) + 0.60 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 2.9);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible à portée", NamedTextColor.GRAY); return; }
            boolean full = getResourceSystem().getCurrent() >= 100;
            if (full) { getResourceSystem().setCurrent(0); Kit.pure(c, e, dmg(s) * 1.20); }
            else { Kit.phys(c, e, dmg(s)); fury(c, 25); }
            jaws(e, full);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ATTACK, 1f, full ? 0.6f : 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Mord la cible : %.0f dégâts physiques. À 100 de fureur : %.0f dégâts bruts.", dmg(s), dmg(s) * 1.20);
        }
    }

    /** Mâchoires qui se referment sur la cible ; blanches et plus grandes à pleine fureur. */
    private void jaws(LivingEntity e, boolean full) {
        Location at = e.getLocation().add(0, 1, 0);
        Material tooth = full ? Material.WHITE_CONCRETE : Material.BONE_BLOCK, gum = full ? Material.RED_CONCRETE : Material.PURPLE_CONCRETE;
        double yaw = at.getYaw(), k = full ? 1.3 : 1;
        for (int side : new int[]{1, -1}) {
            Fx.Model m = Fx.model(at, yaw, k, 9, List.of(new Part(gum, 0, 0.55 * side, 0, 1.4, 0.25, 0.9),
                    new Part(tooth, -0.5, 0.25 * side, 0.3, 0.2, 0.5, 0.2), new Part(tooth, 0, 0.25 * side, 0.4, 0.2, 0.5, 0.2), new Part(tooth, 0.5, 0.25 * side, 0.3, 0.2, 0.5, 0.2)));
            m.pose(yaw, -55 * side, k * 1.4, 0);
            Kit.later(1, () -> m.pose(yaw, 0, k * 0.9, 3));
        }
        Fx.scatter(e.getLocation().add(0, 0.8, 0), 1, gum, 5);
    }

    // ══ Enfouie ═══════════════════════════════════════════════════

    class BurrowQ extends BaseAbility {
        BurrowQ() {
            super("q2_reksai", "Sondeur explosif", Material.ECHO_SHARD, AbilitySlot.Q, new double[]{10}, 15, 0, DamageType.MAGICAL);
            previewLine(15, 1.3);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 80, 110, 140, 170) + 0.25 * s.getBonusAD() + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_CHARGE, 1f, 1.8f);
            Location eye = c.getEyeLocation();
            Fx.Model bolt = fly(eye, eye.getDirection(), 19.5, 15, 1, List.of(
                    new Part(Material.CRYING_OBSIDIAN, 0, 0, 0, 0.5, 0.5, 0.9), new Part(Material.PURPLE_STAINED_GLASS, 0, 0, 0, 0.85, 0.85, 0.85, 0.78),
                    new Part(Material.MAGENTA_STAINED_GLASS, 0, 0, -0.8, 0.45, 0.45, 0.9), new Part(Material.PURPLE_STAINED_GLASS, 0, 0, -1.5, 0.22, 0.22, 0.8)));
            Kit.shotFrom(c, eye, eye.getDirection(), 15, 0.65, 19.5, false, null, null, null, (hits, at) -> {
                bolt.remove();
                if (hits.isEmpty()) return;
                Fx.explode(at.clone().subtract(0, 0.8, 0), 1.5, Material.PURPLE_STAINED_GLASS, Material.CRYING_OBSIDIAN);
                boolean champion = false;
                for (var e : Kit.enemies(c, at, 1.5)) {
                    Kit.magic(c, e, dmg);
                    Kit.reveal(c, e, 100);
                    champion |= Kit.isChampion(e);
                }
                if (champion) fury(c, 25);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projectile qui explose sur le premier ennemi : %.0f dégâts magiques et révélation 5 s.", dmg(s));
        }
    }

    class Unburrow extends BaseAbility {
        Unburrow() { super("w2_reksai", "Jaillissement", Material.POINTED_DRIPSTONE, AbilitySlot.W, new double[]{1}, 0, 2.5, DamageType.MAGICAL); }
        /** Recharge fixe, sans accélération de compétence. */
        @Override public double getCurrentCooldown(ChampionStats s) { return 1; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (traveling) { cancelCast(); return; }
            deferCooldown();
            surface(c);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Sort de terre : %.0f dégâts magiques autour d'elle et projection 1 s.",
                    Kit.at(getLevel(), 30, 55, 80, 105, 130) + 0.80 * s.getFinalAP());
        }
    }

    class Tunnel extends BaseAbility {
        Tunnel() { super("e2_reksai", "Tunnel", Material.IRON_SHOVEL, AbilitySlot.E, new double[]{18, 17, 16, 15, 14}, 8.5, 0, DamageType.PHYSICAL); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location exit = traveling || Kit.immobilized(c) ? null : exit(c);
            if (exit == null) { cancelCast(); Kit.msg(c, "Aucune place pour sortir", NamedTextColor.GRAY); return; }
            while (tunnels.size() >= 8) tunnels.peek().destroy();
            Burrow b = new Burrow(c, c.getLocation(), exit);
            tunnels.add(b);
            b.travel(c, exit);
        }
        /** Point libre le plus loin devant elle, même derrière un mur. */
        private Location exit(Player c) {
            Vector d = Kit.facing(c);
            for (double x = 8.5; x >= 2; x -= 0.5)
                for (int y : new int[]{0, 1, -1, 2, -2, 3, -3}) {
                    Location l = c.getLocation().add(d.clone().multiply(x)).add(0, y, 0);
                    if (Kit.free(l) && l.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) return l;
                }
            return null;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Creuse un tunnel de 8,5 blocs, même sous un mur. Il reste 10 min : accroupis-toi sur une entrée pour le reprendre. 8 au plus ; un ennemi le détruit en restant 1,5 s sur une entrée.";
        }
    }

    /** Un tunnel et ses deux entrées. */
    private final class Burrow {
        private final Location a, b;
        private final Fx.Model da, db;
        private long readyAt;
        private int trampled;
        Burrow(Player c, Location a, Location b) {
            this.a = a.clone(); this.b = b.clone();
            da = hole(this.a); db = hole(this.b);
            Kit.repeat(20, 20, 600, i -> { if (i >= 599 || !c.isOnline() || Kit.champ(c) != RekSai.this) destroy(); });
        }
        /** Trou noir bordé de terre retournée. */
        private Fx.Model hole(Location at) {
            return Fx.model(at, 0, 1, 12050, List.of(new Part(Material.BLACK_CONCRETE, 0, 0.03, 0, 1.2, 0.05, 1.2),
                    new Part(Material.ROOTED_DIRT, 0, 0.1, 0.7, 1.6, 0.3, 0.3, 0.3), new Part(Material.ROOTED_DIRT, 0, 0.1, -0.7, 1.6, 0.3, 0.3, -0.3),
                    new Part(Material.COARSE_DIRT, 0.7, 0.1, 0, 0.3, 0.28, 1.2), new Part(Material.COARSE_DIRT, -0.7, 0.1, 0, 0.3, 0.28, 1.2)));
        }
        boolean enter(Player c) {
            if (System.currentTimeMillis() < readyAt || !a.getWorld().equals(c.getWorld())
                    || Kit.immobilized(c) || !LolPlugin.getInstance().getCCManager().canCastAbility(c.getUniqueId())) return false;
            Location from = c.getLocation();
            if (from.distance(a) <= 1.2) travel(c, b); else if (from.distance(b) <= 1.2) travel(c, a); else return false;
            return true;
        }
        void travel(Player c, Location to) {
            double dist = c.getLocation().distance(to), speed = (500 + getStats().getFinalMovementSpeed()) / 100;
            int time = (int) Math.ceil(dist / speed * 20);
            readyAt = System.currentTimeMillis() + time * 50L
                    + (long) (1000 * Kit.at(Math.max(1, getLevelSystem().getAbilityRank(3)), 6, 5, 4, 3, 2));
            traveling = true;
            boolean wasUp = !burrowed;
            if (wasUp) setBurrowed(c, true);
            Fx.crack(c.getLocation(), to.toVector().subtract(c.getLocation().toVector()), dist, Material.COARSE_DIRT, time);
            Kit.sound(c, Sound.ENTITY_WARDEN_DIG, 0.8f, 1.6f);
            Kit.channel(c, time, 1, true, null, done -> {
                traveling = false;
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                if (done) Kit.blinkTo(c, to);
                if (wasUp && burrowed) surface(c);
            });
        }
        void watch(Player c) {
            boolean enemy = !Kit.enemyChampions(c, a, 1).isEmpty() || !Kit.enemyChampions(c, b, 1).isEmpty();
            trampled = enemy ? trampled + 1 : 0;
            if (trampled >= 6) { destroy(); Kit.msg(c, "Un tunnel a été détruit", NamedTextColor.RED); }
        }
        void destroy() { tunnels.remove(this); da.remove(); db.remove(); }
    }

    // ══ R, commun aux deux formes ═════════════════════════════════

    /** La reine Xer'Sai gueule ouverte, lames en avant. */
    private static final List<Part> QUEEN = List.of(
            new Part(Material.PURPLE_TERRACOTTA, 0, 1.1, -0.5, 1, 0.9, 1.6), new Part(Material.BLACK_CONCRETE, 0, 1.6, -0.5, 0.6, 0.3, 1.7),
            new Part(Material.PURPLE_CONCRETE, 0, 1.55, 0.7, 0.8, 0.35, 0.9, -0.35), new Part(Material.PURPLE_CONCRETE, 0, 0.95, 0.7, 0.7, 0.25, 0.8, 0.35),
            new Part(Material.BONE_BLOCK, -0.25, 1.3, 1.05, 0.12, 0.3, 0.12), new Part(Material.BONE_BLOCK, 0.25, 1.3, 1.05, 0.12, 0.3, 0.12),
            new Part(Material.MAGENTA_STAINED_GLASS, 0, 1.25, 0.6, 0.5, 0.25, 0.5),
            new Part(Material.BONE_BLOCK, -0.85, 1.2, 0.7, 0.14, 0.3, 1.6, 0.3), new Part(Material.BONE_BLOCK, 0.85, 1.2, 0.7, 0.14, 0.3, 1.6, 0.3),
            new Part(Material.PURPLE_TERRACOTTA, 0, 0.8, -1.7, 0.5, 0.45, 1.2, -0.25));

    class R extends BaseAbility {
        R() { super("r_reksai", "Rush du Néant", Material.ENDER_EYE, AbilitySlot.R, new double[]{120, 100, 80}, 15, 0, DamageType.PHYSICAL); }
        private boolean casting;
        private double flat(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player e = Kit.aimedChampion(c, 15.65);
            if (e == null || prey.get(e) == 0 || traveling || casting) {
                cancelCast();
                Kit.msg(c, "Vise un champion blessé depuis moins de 5 s", NamedTextColor.GRAY);
                return;
            }
            double flat = flat(s), pct = Kit.at(getLevel(), 0.15, 0.20, 0.25);
            deferCooldown();
            casting = true;
            Kit.msg(e, "⚠ Rek'Sai te traque !", NamedTextColor.RED);
            Kit.sound(c, Sound.ENTITY_WARDEN_ROAR, 1f, 1.4f);
            Fx.ringOn(e, 1.3, Material.PURPLE_STAINED_GLASS, 26); // proie marquée jusqu'au bond
            Fx.itemOn(e, Material.ENDER_EYE, 2.8, 0.9, 26);
            Kit.channel(c, 5, 5, true, null, done -> {
                casting = false;
                triggerCooldown(c, s);
                if (!done || !Kit.alive(e) || !e.getWorld().equals(c.getWorld()) || c.getLocation().distance(e.getLocation()) > 20) {
                    reduceCooldown(c, getRemainingCooldown(c) - 5); // cible perdue : 5 s
                    return;
                }
                boolean below = burrowed;
                setBurrowed(c, false); // ressort toujours en surface
                Kit.reveal(c, e, 30);
                Kit.untargetable(c, 18);
                Stealth.set(c, 18, 0, false);
                Fx.explode(c.getLocation(), 1.8, Material.PURPLE_STAINED_GLASS, Material.COARSE_DIRT);
                Fx.disc(c.getLocation(), 1.3, Material.BLACK_STAINED_GLASS, 40); // trou qu'elle laisse derrière elle
                Kit.later(18, () -> {
                    if (below && Kit.champ(c) == RekSai.this) { // Enfouissement revient 1 s après le bond
                        BaseAbility w = RekSai.this.getAbility(2);
                        w.triggerCooldown(c, getStats());
                        w.reduceCooldown(c, w.getRemainingCooldown(c) - 1);
                    }
                    if (!Kit.alive(c) || !Kit.alive(e) || !e.getWorld().equals(c.getWorld())) return;
                    Stealth.end(c);
                    Vector dir = Kit.toward(c.getLocation(), e.getLocation());
                    if (!Kit.blinkTo(c, e.getLocation().subtract(dir.clone().multiply(3)))) Kit.blinkTo(c, e.getLocation());
                    Fx.spikes(c.getLocation(), 1.4, 7, Material.DRIPSTONE_BLOCK, 10);
                    Fx.scatter(c.getLocation(), 1.6, Material.COARSE_DIRT, 8);
                    Fx.model(c.getLocation(), c.getLocation().setDirection(dir).getYaw(), 1.2, 18, QUEEN).ride(c, 1.2, 12);
                    Kit.dashTo(c, e, 14, () -> {
                        if (!Kit.alive(e)) return;
                        Kit.phys(c, e, flat + pct * Kit.maxHp(e));
                        fury(c, 25);
                        Fx.cut(e, Material.PURPLE_CONCRETE, 4);
                        Fx.explode(e.getLocation(), 1.6, Material.PURPLE_STAINED_GLASS, Material.CRYING_OBSIDIAN);
                        Kit.sound(c, Sound.ENTITY_RAVAGER_ATTACK, 1.2f, 0.6f);
                        Kit.dash(c, c.getLocation().add(dir.clone().multiply(2.5)), 14, null); // traverse la cible
                    });
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur un champion blessé depuis moins de 5 s : intouchable, puis %.0f + %.0f%% des PV max en dégâts physiques.",
                    flat(s), Kit.at(getLevel(), 15, 20, 25));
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
}
