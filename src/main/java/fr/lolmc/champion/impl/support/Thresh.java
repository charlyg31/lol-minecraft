package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.game.MinionManager;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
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

/** Thresh, valeurs du wiki LoL. */
public final class Thresh extends BaseChampion {

    // Passif Damnation : âmes laissées par les ennemis morts à proximité
    private record Soul(Location at, BlockDisplay display) {}
    private final List<Soul> dropped = new ArrayList<>();
    private Set<LivingEntity> near = new HashSet<>();
    private int souls = 0;
    private Location lantern;
    // Fauchage (passif) : l'attaque se charge pendant 10 s sans attaquer
    private long lastAttack = 0;

    private static final Material SPIRIT = Material.LIME_STAINED_GLASS;
    /** Faucille au bout de la chaîne. */
    private static final List<Fx.Part> HOOK = List.of(
            new Fx.Part(Material.IRON_BLOCK, 0, 0, 0, 0.2, 0.2, 1.0), new Fx.Part(Material.IRON_BLOCK, 0.35, 0, 0.5, 0.9, 0.14, 0.25), new Fx.Part(Material.IRON_BLOCK, 0.8, 0, 0.15, 0.2, 0.12, 0.8),
            new Fx.Part(SPIRIT, 0.35, 0, 0.62, 1.0, 0.2, 0.12), new Fx.Part(SPIRIT, 0, 0, -0.6, 0.4, 0.4, 0.5, 0.78));
    private static final List<Fx.Part> CHAIN = List.of(new Fx.Part(Material.GRAY_CONCRETE, 0, 0, 0.25, 0.22, 0.08, 0.42), new Fx.Part(SPIRIT, 0, 0, -0.22, 0.08, 0.22, 0.42));
    /** Lanterne d'âmes, bien plus grande que nature. */
    private static final List<Fx.Part> LANTERN = List.of(
            new Fx.Part(Material.SEA_LANTERN, 0, 0.55, 0, 0.45, 0.55, 0.45), new Fx.Part(SPIRIT, 0, 0.55, 0, 0.75, 0.75, 0.75),
            new Fx.Part(Material.DARK_PRISMARINE, 0, 0.1, 0, 0.9, 0.15, 0.9), new Fx.Part(Material.DARK_PRISMARINE, 0, 1.0, 0, 0.9, 0.15, 0.9),
            new Fx.Part(Material.DARK_PRISMARINE, 0, 1.2, 0, 0.5, 0.25, 0.5), new Fx.Part(Material.GRAY_CONCRETE, 0, 1.5, 0, 0.1, 0.4, 0.3));
    /** Pan de la cage : vitre spectrale, deux piliers et pointes. */
    private static final List<Fx.Part> WALL = List.of(
            new Fx.Part(SPIRIT, 0, 0.9, 0, 4.7, 1.7, 0.12), new Fx.Part(Material.DARK_PRISMARINE, 0, 0.08, 0, 4.7, 0.15, 0.25), new Fx.Part(Material.DARK_PRISMARINE, 0, 1.75, 0, 4.7, 0.12, 0.2),
            new Fx.Part(Material.DARK_PRISMARINE, 2.3, 1.2, 0, 0.3, 2.4, 0.3), new Fx.Part(SPIRIT, 1.1, 2.1, 0, 0.2, 0.7, 0.2), new Fx.Part(SPIRIT, -1.1, 2.1, 0, 0.2, 0.7, 0.2));

    /** Modèle qui avance avec le projectile ; à retirer quand celui-ci s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double speed, double range, List<Fx.Part> parts) {
        Location l = from.clone().setDirection(dir);
        int ticks = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(from, l.getYaw(), 1, ticks + 3, parts);
        m.pose(l.getYaw(), l.getPitch(), 1, 1);
        Vector step = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, ticks, i -> m.move(from.clone().add(step.clone().multiply(i + 1))));
        return m;
    }

    /** Fait voler un modèle en cloche jusqu'à {@code to}, où il arrive après {@code ticks}. */
    private static void lob(Location from, Location to, int ticks, double height, List<Fx.Part> parts) {
        Fx.Model m = Fx.model(from, 0, 1, ticks + 3, parts);
        Vector v = to.toVector().subtract(from.toVector());
        Kit.repeat(1, 1, ticks, i -> {
            double k = (i + 1.0) / ticks;
            m.move(from.clone().add(v.clone().multiply(k)).add(0, 4 * height * k * (1 - k), 0));
            if (i % 2 == 0) m.pose(i * 25, i * 40, 1, 2);
            if (i + 1 >= ticks) m.remove();
        });
    }

    public Thresh() {
        super("thresh", "Thresh", ChampionRole.SUPPORT,
                new ChampionStats(620, 54, 0, 33, 30, 0.625, 0, 330, 4.5, 7));
        getStats().setGrowthStats(120, 2.2, 0, 1.55, 0.035, 0.55);
        setLolAttackRange(450);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.MANA, 274, 44, 6, 0.8);
    }

    @Override public void onTick(Player c) {
        for (LivingEntity e : near)
            if (e instanceof Player p ? p.isOnline() && p.getGameMode() == GameMode.SPECTATOR : e.isDead()) drop(e);
        Set<LivingEntity> now = new HashSet<>();
        for (LivingEntity e : c.getWorld().getNearbyLivingEntities(c.getLocation(), 19))
            if ((Kit.isChampion(e) || Kit.isMinion(e) || Kit.isMonster(e)) && Kit.isEnemy(c, e)) now.add(e);
        near = now;
        for (Soul soul : new ArrayList<>(dropped)) {
            boolean taken = soul.at().getWorld().equals(c.getWorld()) && Kit.flatDistance(soul.at(), c.getLocation()) < 2
                    || lantern != null && Kit.flatDistance(soul.at(), lantern) < 2.5;
            if (!taken) continue;
            dropped.remove(soul);
            soul.display().remove();
            souls++;
            Fx.rise(c, SPIRIT, 4);
            getStats().addBonusAP(1);
            getStats().addBonusArmor(1);
            Kit.msg(c, "👻 Âmes : " + souls, NamedTextColor.GREEN);
        }
    }

    @Override public void onDeath(Player c, Player killer) { near = new HashSet<>(); }

    private void drop(LivingEntity e) {
        String type = MinionManager.getMinionTypeTag(e);
        boolean large = e instanceof Player || "cannon".equals(type) || "super".equals(type)
                || Kit.isMonster(e) && Kit.maxHp(e) >= 1000;
        if (!large && Math.random() >= 0.333) return;
        for (int i = 0; i < (Kit.isEpic(e) ? 2 : 1); i++) {
            Location at = e.getLocation().add(i * 0.6, 0.2, 0);
            Soul soul = new Soul(at, Kit.display(at, Material.LIME_STAINED_GLASS, 0.35f, 0.35f));
            dropped.add(soul);
            Kit.later(160, () -> { if (dropped.remove(soul)) soul.display().remove(); });
        }
    }

    class AA extends BasicAttackAbility {
        AA() { super("thresh", Material.SOUL_LANTERN, 5.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            double charge = Math.min(1, (now - lastAttack) / 10_000.0);
            lastAttack = now;
            int rank = Kit.rank(c, 3);
            if (rank > 0) Kit.magic(c, t, 1.7 * souls + charge * Kit.at(rank, 0.90, 1.20, 1.50, 1.80, 2.10) * s.getFinalAD());
            if (rank > 0 && charge > 0.9) Fx.cut(t, SPIRIT, 2); // fléau pleinement chargé
        }
    }

    class Q extends BaseAbility {
        private final Recast recast = new Recast();
        private boolean flying = false;
        private long start;
        private LivingEntity caught;
        private long hookedAt;
        private final List<Fx.Model> chain = new ArrayList<>();
        Q() {
            super("q_thresh", "Peine capitale", Material.TRIPWIRE_HOOK, AbilitySlot.Q,
                    new double[]{19, 16.5, 14, 11.5, 9}, 11, 0, DamageType.MAGICAL);
            resourceCost = 70;
            previewLine(11, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 150, 200, 250, 300) + 0.90 * s.getFinalAP(); }
        /** La recharge compte depuis le lancer ; {@code refund} secondes rendues si le crochet a touché. */
        private void end(Player c, ChampionStats s, double refund) {
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - start) / 1000.0 + refund);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (flying) { cancelCast(); return; }
            if (recast.active()) {
                // Sur un champion, la relance n'est possible qu'après 0,5 s
                if (Kit.immobilized(c) || !Kit.alive(caught) || Kit.isChampion(caught) && System.currentTimeMillis() - hookedAt < 500) { cancelCast(); return; }
                recast.close();
                deferCooldown();
                Fx.trail(c, SPIRIT, 12);
                Kit.dashTo(c, caught, 18, null);
                caught = null; // plus de secousse
                Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 0.8f);
                end(c, s, 2);
                return;
            }
            double dmg = dmg(s);
            start = System.currentTimeMillis();
            flying = true;
            deferCooldown(); overrideCost(0);
            Kit.slow(c, 0.95, 10);
            Kit.sound(c, Sound.BLOCK_CHAIN_PLACE, 1f, 0.6f);
            Fx.orbit(c, Material.IRON_CHAIN, 3, 1.1, 10); // il fait tournoyer la chaîne
            Kit.later(10, () -> {
                if (!Kit.alive(c)) { flying = false; end(c, s, 0); return; }
                Location from = c.getEyeLocation().subtract(0, 0.3, 0);
                Vector dir = c.getEyeLocation().getDirection();
                Fx.Model hook = fly(c.getEyeLocation(), dir, 19, 11, HOOK);
                Location link = from.clone().setDirection(dir);
                Kit.repeat(0, 1, 12, i -> { // la chaîne se déroule derrière la faucille ; Thresh ne bouge pas
                    if (!flying) return;
                    Kit.slow(c, 0.95, 2); Kit.disarm(c, 2);
                    if (i == 0) return;
                    Fx.Model m = Fx.model(from.clone().add(dir.clone().multiply(0.95 * i - 0.4)), link.getYaw(), 1, 16, CHAIN);
                    m.pose(link.getYaw(), link.getPitch(), 1, 1);
                    chain.add(m);
                });
                Kit.shot(c, 11, 0.7, 19, false, null, e -> hook(c, s, e, dmg), (hit, at) -> {
                    flying = false;
                    hook.remove();
                    chain.forEach(Fx.Model::remove); chain.clear();
                    if (hit.isEmpty()) end(c, s, 0);
                });
            });
        }
        private void hook(Player c, ChampionStats s, LivingEntity e, double dmg) {
            caught = e;
            hookedAt = System.currentTimeMillis();
            Fx.scatter(e.getLocation().add(0, 0.8, 0), 1.1, SPIRIT, 8);
            Kit.repeat(0, 5, 6, i -> { // chaîne tendue tant que la prise tient
                if (caught == e && Kit.alive(c) && Kit.alive(e)) Fx.link(c, e, i % 2 == 0 ? SPIRIT : Material.GRAY_STAINED_GLASS, 0.18, 6);
            });
            Kit.magic(c, e, dmg);
            Kit.stun(e, 30);
            Kit.reveal(c, e, 30);
            Kit.slow(c, 0.20, 20);
            Kit.disarm(c, 30);
            Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 0.6f, 1.6f);
            // Deux secousses vers Thresh
            for (int delay : new int[]{2, 14}) Kit.later(delay, () -> {
                if (Kit.alive(c) && Kit.alive(e) && caught == e && c.getWorld().equals(e.getWorld())) Kit.pull(e, c.getLocation(), 1.25, 6);
            });
            recast.open(30, () -> { caught = null; end(c, s, 2); });
            Kit.msg(c, "⛓ Relance pour bondir sur la cible", NamedTextColor.GREEN);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Crochet : %.0f dégâts magiques, étourdit 1,5 s et tire la cible vers Thresh. Relance : bondit sur elle. "
                    + "Toucher rend 2 s de recharge.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_thresh", "Lien des ténèbres", Material.LANTERN, AbilitySlot.W,
                    new double[]{21, 20, 19, 18, 17}, 9.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewCircle(9.5, 3.5);
        }
        private double shield() { return Kit.at(getLevel(), 50, 70, 90, 110, 130) + 2 * souls; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 9.5);
            double shield = shield();
            lob(c.getEyeLocation(), at, 10, 1.5, LANTERN); // elle met 0,5 s à se poser
            Fx.Model[] d = {null};
            Set<UUID> shielded = new HashSet<>();
            boolean[] state = {false, false}; // allié protégé, lanterne utilisée ou perdue
            Kit.sound(c, Sound.BLOCK_LANTERN_PLACE, 1f, 0.8f);
            Kit.repeat(10, 2, 60, i -> {
                if (state[1]) return;
                if (i == 0) { d[0] = Fx.model(at, 0, 1, 121, LANTERN); lantern = at; }
                d[0].pose(i * 6, 0, 1, 2);
                if (!Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(at.getWorld())
                        || Kit.flatDistance(c.getLocation(), at) > 15) { state[1] = true; close(at, d[0]); return; }
                if (i % 10 == 0) Kit.ring(at, 2.5, SPIRIT, 21);
                for (Player a : Kit.allies(c, at, 3.5, true)) {
                    boolean self = a.equals(c);
                    if ((self || !state[0]) && shielded.add(a.getUniqueId())) {
                        if (!self) state[0] = true;
                        Kit.shield(c, a, shield, 80);
                        Fx.shield(a, SPIRIT, 80);
                    }
                    if (self || Kit.flatDistance(a.getLocation(), at) > 2.5) continue;
                    if (i % 5 == 0) Kit.msg(a, "🏮 Accroupis-toi pour rejoindre Thresh", NamedTextColor.GREEN);
                    if (!a.isSneaking() || Kit.immobilized(a)) continue;
                    state[1] = true;
                    if (shielded.add(a.getUniqueId())) { Kit.shield(c, a, shield, 80); Fx.shield(a, SPIRIT, 80); }
                    Fx.link(c, a, SPIRIT, 0.2, 12);
                    Fx.trail(a, SPIRIT, 12);
                    Kit.dash(a, c.getLocation(), 15, null);
                    close(at, d[0]);
                    return;
                }
            });
            Kit.later(130, () -> { if (!state[1]) close(at, d[0]); });
        }
        private void close(Location at, Fx.Model d) {
            if (d != null) d.remove();
            if (lantern == at) lantern = null;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lanterne 6 s : bouclier de %.0f à Thresh et au premier allié proche ; un allié à côté peut "
                    + "s'accroupir pour rejoindre Thresh. Récolte aussi les âmes.", shield());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_thresh", "Fauchage", Material.IRON_HOE, AbilitySlot.E,
                    new double[]{13, 12.25, 11.5, 10.75, 10}, 5.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewLine(5.25, 2.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 110, 155, 200, 245) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40);
            Vector look = Kit.facing(c), sweep = look.clone().multiply(c.isSneaking() ? -1 : 1);
            Kit.sound(c, Sound.BLOCK_CHAIN_BREAK, 1f, 0.6f);
            Kit.slow(c, 0.95, 8);
            Location start = c.getLocation().subtract(sweep.clone().multiply(5.4)).add(0, 0.2, 0).setDirection(sweep);
            // Bande annoncée au sol, à la vraie largeur
            Fx.model(start, start.getYaw(), 1, 19, List.of(new Fx.Part(SPIRIT, 0, -0.1, 5.4, 2.2, 0.04, 10.8),
                    new Fx.Part(Material.DARK_PRISMARINE, 1.1, -0.08, 5.4, 0.08, 0.08, 10.8), new Fx.Part(Material.DARK_PRISMARINE, -1.1, -0.08, 5.4, 0.08, 0.08, 10.8)));
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                Fx.Model flail = Fx.model(start, start.getYaw(), 1, 13, List.of(
                        new Fx.Part(Material.GRAY_CONCRETE, 0, 0.7, 0, 2.2, 0.16, 0.16), new Fx.Part(Material.IRON_BLOCK, 1.0, 0.7, 0.25, 0.3, 0.3, 0.5), new Fx.Part(Material.IRON_BLOCK, -1.0, 0.7, 0.25, 0.3, 0.3, 0.5),
                        new Fx.Part(SPIRIT, 0, 0.7, -0.5, 2.0, 0.5, 0.8), new Fx.Part(SPIRIT, 0, 0.6, -1.2, 1.5, 0.3, 0.7)));
                Set<LivingEntity> struck = new HashSet<>();
                Kit.repeat(0, 1, 11, i -> { // la chaîne balaie à 20 blocs/s, dans le sens de la poussée
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    double reach = Math.min(10.8, i + 1);
                    flail.move(start.clone().add(sweep.clone().multiply(reach)));
                    for (LivingEntity e : Kit.inLine(c, start, sweep, reach, 1.1)) {
                        if (!struck.add(e)) continue;
                        Kit.magic(c, e, dmg);
                        Kit.push(e, sweep, 2, 10, null);
                        Kit.slow(e, slow, 20);
                        Fx.cut(e, SPIRIT, 1);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Balaie devant et derrière : %.0f dégâts magiques, repousse vers l'avant (accroupi : ramène vers Thresh) "
                    + "et ralentit. Passif : attaques renforcées par les âmes et par 10 s sans attaquer.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_thresh", "La cage", Material.SOUL_CAMPFIRE, AbilitySlot.R,
                    new double[]{120, 100, 80}, 0, 4, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 350, 500) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.slow(c, 0.95, 9);
            Kit.ring(c.getLocation(), 4, SPIRIT, 9);
            Fx.orbit(c, Material.SOUL_LANTERN, 5, 1.5, 9);
            Kit.later(9, () -> { if (Kit.alive(c) && Kit.hasChampion(c)) build(c, dmg); });
        }
        private void build(Player c, double dmg) {
            Location center = c.getLocation().clone();
            Vector[] corner = new Vector[5];
            for (int i = 0; i < 5; i++) {
                double a = 2 * Math.PI * i / 5;
                corner[i] = center.toVector().add(new Vector(Math.cos(a) * 4, 0, Math.sin(a) * 4));
            }
            Map<Integer, Fx.Model> walls = new HashMap<>();
            for (int i = 0; i < 5; i++) {
                Vector out = corner[i].clone().add(corner[(i + 1) % 5]).multiply(0.5).subtract(center.toVector());
                Location mid = center.clone().add(out).setDirection(out);
                Fx.Model wall = Fx.model(mid, mid.getYaw(), 0.1, 101, WALL);
                Kit.later(1, () -> wall.pose(mid.getYaw(), 0, 1, 4)); // les murs se dressent
                walls.put(i, wall);
            }
            Fx.wave(center, 4, SPIRIT, 8);
            Kit.sound(c, Sound.ENTITY_WITHER_SHOOT, 1f, 0.6f);
            Map<UUID, Long> free = new HashMap<>(); // un mur au plus par seconde et par ennemi
            boolean[] first = {true};
            Kit.repeat(0, 2, 50, i -> {
                if (walls.isEmpty() || !c.isOnline() || !Kit.hasChampion(c)) return;
                long now = System.currentTimeMillis();
                for (Player e : Kit.enemyChampions(c, center, 6)) {
                    if (free.getOrDefault(e.getUniqueId(), 0L) > now) continue;
                    for (int w : new ArrayList<>(walls.keySet())) {
                        if (distance(e.getLocation().toVector(), corner[w], corner[(w + 1) % 5]) > 0.7) continue;
                        walls.remove(w).remove();
                        Fx.scatter(corner[w].clone().add(corner[(w + 1) % 5]).multiply(0.5).toLocation(center.getWorld()), 2, SPIRIT, 14);
                        free.put(e.getUniqueId(), now + 1000);
                        if (first[0]) Kit.magic(c, e, dmg);
                        Kit.slow(e, 0.99, first[0] ? 40 : 20);
                        first[0] = false;
                        e.getWorld().playSound(e.getLocation(), Sound.BLOCK_GLASS_BREAK, 1f, 0.7f);
                        break;
                    }
                }
            });
            Kit.later(101, () -> { walls.values().forEach(Fx.Model::remove); walls.clear(); });
        }
        /** Distance horizontale d'un point à un pan de mur. */
        private double distance(Vector p, Vector a, Vector b) {
            Vector ab = b.clone().subtract(a).setY(0), ap = p.clone().subtract(a).setY(0);
            double k = Math.max(0, Math.min(1, ap.dot(ab) / ab.lengthSquared()));
            return ap.subtract(ab.multiply(k)).length();
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cinq murs spectraux autour de Thresh (5 s) : le premier franchi inflige %.0f dégâts magiques et "
                    + "ralentit de 99%% pendant 2 s, les suivants ralentissent 1 s.", dmg(s));
        }
    }
}
