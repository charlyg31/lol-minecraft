package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Gangplank, valeurs du wiki LoL. */
public final class Gangplank extends BaseChampion {

    private static final double LINK = 6.9; // deux barils sont reliés quand leurs zones se touchent
    private static final int UPGRADE_COST = 500;

    // Passif Épreuve du feu : attaque enflammée toutes les 15 s, rechargée par l'explosion d'un baril
    private long fireReady = 0;
    private boolean parrley = false;     // un coup de Pourparlers est en cours : pas de passif
    private boolean plundering = false;  // une élimination maintenant rapporte or et serpents
    private int serpents = 0, upgrades = 0;
    private final Deque<Keg> kegs = new ArrayDeque<>();

    public Gangplank() {
        super("gangplank", "Gangplank", ChampionRole.TOP,
                new ChampionStats(630, 64, 0, 31, 32, 0.658, 0, 345, 1.25, 6));
        getStats().setGrowthStats(114, 4.2, 4.7, 2.05, 0.032, 0.6);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 280, 60, 8, 0.7);
    }

    /** Guérison du scorbut se lance même sous contrôle : on le lève juste avant. */
    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (slot == 2 && getLevelSystem().isAbilityUnlocked(2) && !getAbility(2).isOnCooldown(c)
                && getResourceSystem().getCurrent() >= getAbility(2).getResourceCost()) Kit.cleanse(c);
        super.tryUseAbility(c, slot, target);
    }

    private double attackDamage(double base) {
        ChampionStats s = getStats();
        boolean crit = Math.random() < s.getFinalCritChance();
        return base + s.getFinalAD() * (crit ? s.getFinalCritDamage() : 1);
    }

    // ── Boulets et mèches ──
    /** Boulet (ou étincelle) qui va d'un point à l'autre en {@code ticks}. */
    private static void fly(Location from, Location to, double size, int ticks, Material m) {
        Fx.Model ball = Fx.model(from, 0, size, ticks + 1, List.of(new Fx.Part(m, 0, 0, 0, 0.7, 0.7, 0.7),
                new Fx.Part(m, 0, 0, 0, 0.7, 0.7, 0.7, 0.785)));
        Vector path = to.toVector().subtract(from.toVector());
        Kit.repeat(0, 1, ticks, i -> ball.move(from.clone().add(path.clone().multiply((i + 1) / (double) ticks))));
    }
    private static void cannonball(Location at, double size, int ticks) {
        fly(at.clone().add(2, 15, 0), at.clone().add(0, 0.3, 0), size, ticks, Material.BLACK_CONCRETE);
    }

    // ── Butin ──
    @Override public void onUnitKill(Player self, LivingEntity victim) { if (plundering) plunder(self); }
    @Override public void onTakedown(Player self, Player victim, boolean kill) { if (kill && plundering) plunder(self); }
    private void plunder(Player c) {
        int rank = Kit.rank(c, 1);
        LolPlugin.getInstance().getGoldManager().addGold(c.getUniqueId(), (int) Kit.at(rank, 3, 4, 5, 6, 7));
        serpents += (int) Kit.at(rank, 4, 5, 6, 7, 8);
        // Les améliorations de l'ultime s'achètent toutes seules, dans l'ordre
        if (upgrades < 3 && serpents >= UPGRADE_COST && Kit.rank(c, 4) > 0) {
            serpents -= UPGRADE_COST;
            upgrades++;
            c.sendMessage(net.kyori.adventure.text.Component.text("🏴‍☠ Tir de barrage amélioré : "
                    + (upgrades == 1 ? "Feu à volonté" : upgrades == 2 ? "Fille de la mort" : "Bonne humeur"), NamedTextColor.GOLD));
        } else Kit.msg(c, "🪙 Butin ! Serpents d'argent : " + serpents, NamedTextColor.GOLD);
    }

    class AA extends BasicAttackAbility {
        AA() { super("gangplank", Material.IRON_SWORD, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (parrley || System.currentTimeMillis() < fireReady) return;
            fireReady = System.currentTimeMillis() + 15_000;
            Kit.dot(c, t, Kit.byLevel(c, 50, 250) + s.getBonusAD(), 10, 5, DmgType.TRUE);
            Kit.speed(c, Kit.byLevel(c, 0.15, 0.30), 40);
            Fx.cut(t, Material.ORANGE_STAINED_GLASS, 2);
            Fx.icon(t, Material.BLAZE_POWDER, 50); // brûle 2,5 s
            Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 0.8f, 1f);
        }
    }

    // ── Barils ──
    private final class Keg {
        private final Player owner;
        private final Location at;
        private final BlockDisplay display;
        private final BukkitTask task;
        private final Map<UUID, Float> swing = new HashMap<>();
        private final Map<UUID, Integer> held = new HashMap<>();
        private final Map<UUID, Long> nextHit = new HashMap<>();
        private final Fx.Model outline;                            // mèche et cercle de poudre
        private final List<Fx.Model> powder = new ArrayList<>();   // traînées vers les barils reliés
        private int hp = 3, sinceDecay = 0;
        private boolean gone = false;

        Keg(Player c, Location where) {
            owner = c; at = where.clone();
            display = Kit.display(at, Material.BARREL, 0.9f, 1.0f);
            List<Fx.Part> parts = new ArrayList<>(List.of(
                    new Fx.Part(Material.WHITE_WOOL, 0, 1.12, 0, 0.08, 0.25, 0.08, 0.3), new Fx.Part(Material.SHROOMLIGHT, 0, 1.28, 0.04, 0.14, 0.14, 0.14)));
            for (int i = 0; i < 18; i++) // rayon exact de l'explosion
                parts.add(new Fx.Part(Material.ORANGE_STAINED_GLASS, Math.cos(i * Math.PI / 9) * 3.45, 0.06, Math.sin(i * Math.PI / 9) * 3.45, 0.55, 0.1, 0.55));
            outline = Fx.model(at, 0, 1, 502, parts);
            for (Keg o : kegs) {
                if (!o.at.getWorld().equals(at.getWorld()) || o.at.distance(at) > LINK) continue;
                Vector v = o.at.toVector().subtract(at.toVector());
                int n = (int) Math.max(2, v.length() * 1.6);
                List<Fx.Part> dots = new ArrayList<>();
                for (int i = 1; i < n; i++) {
                    Vector p = v.clone().multiply(i / (double) n); // x du modèle vers la droite : signe inversé
                    dots.add(new Fx.Part(Material.BLACK_CONCRETE_POWDER, -p.getX(), p.getY() + 0.05, p.getZ(), 0.3, 0.08, 0.3));
                }
                Fx.Model line = Fx.model(at, 0, 1, 502, dots);
                powder.add(line); o.powder.add(line);
            }
            task = Kit.repeat(0, 1, 500, this::tick);
        }
        private void tick(int i) {
            if (gone) return;
            if (i >= 499 || !owner.isOnline() || Kit.champ(owner) != Gangplank.this) { remove(); return; }
            if (hp > 1 && ++sinceDecay >= Kit.byStep(owner, new int[]{7, 13}, 40, 20, 10)) hurt();
            if (swung(owner)) { strike(this, attackDamage(0), false); return; }
            // Un ennemi qui porte le dernier coup désamorce le baril
            for (Player p : Kit.enemyChampions(owner, at, 8)) {
                if (!swung(p)) continue;
                if (hp > 1) { hurt(); continue; }
                Kit.msg(p, "🛢 Baril désamorcé !", NamedTextColor.GREEN);
                remove();
                return;
            }
        }
        /** Ce joueur vient-il de frapper (clic gauche) en visant le baril à portée d'attaque ? */
        private boolean swung(Player p) {
            float cd = p.getAttackCooldown();
            int slot = p.getInventory().getHeldItemSlot();
            Float old = swing.put(p.getUniqueId(), cd);
            Integer oldSlot = held.put(p.getUniqueId(), slot);
            if (old == null || cd >= old || oldSlot != slot) return false; // changer d'objet n'est pas une attaque
            long now = System.currentTimeMillis();
            if (now < nextHit.getOrDefault(p.getUniqueId(), 0L) || Kit.isDisarmed(p.getUniqueId()) || Kit.immobilized(p)
                    || !Kit.hasChampion(p) || dot(p) < 0.93
                    || p.getLocation().distance(at) > Kit.champ(p).getAutoAttackRange() + 0.4) return false;
            nextHit.put(p.getUniqueId(), now + (long) (1000 / Kit.stats(p).getFinalAttackSpeed()));
            return true;
        }
        double dot(Player p) {
            Vector to = at.clone().add(0, 0.5, 0).toVector().subtract(p.getEyeLocation().toVector());
            return to.lengthSquared() < 1e-6 ? 1 : to.normalize().dot(p.getEyeLocation().getDirection());
        }
        void hurt() {
            hp--; sinceDecay = 0;
            if (hp <= 1) display.setBlock(Material.TNT.createBlockData()); // prêt à exploser
        }
        void remove() {
            if (gone) return;
            gone = true; task.cancel(); display.remove(); kegs.remove(this);
            outline.remove();
            powder.forEach(Fx.Model::remove);
        }
    }

    /** Coup du propriétaire : le baril perd 1 PV, ou explose s'il n'en a plus qu'un. */
    private void strike(Keg k, double dmg, boolean fromQ) {
        if (k.gone) return;
        if (k.hp > 1) { k.hurt(); return; }
        explode(k, dmg, fromQ, new HashSet<>());
    }
    private void explode(Keg k, double dmg, boolean fromQ, Set<UUID> hit) {
        if (k.gone) return;
        k.remove();
        Player c = k.owner;
        fireReady = 0;
        Fx.explode(k.at, 3.45, Material.ORANGE_STAINED_GLASS, Material.OAK_PLANKS);
        for (Keg o : kegs) // l'étincelle court le long de la poudre
            if (o.at.getWorld().equals(k.at.getWorld()) && o.at.distance(k.at) <= LINK)
                fly(k.at.clone().add(0, 0.2, 0), o.at.clone().add(0, 0.2, 0), 0.5, 7, Material.SHROOMLIGHT);
        k.at.getWorld().playSound(k.at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
        int rank = Kit.rank(c, 3);
        for (var e : Kit.enemies(c, k.at, 3.45)) {
            if (!hit.add(e.getUniqueId())) continue; // une seule fois par réaction en chaîne
            double d = dmg;
            if (Kit.isChampion(e)) { // ignore 40 % de l'armure
                double armor = Math.max(0, Kit.stats((Player) e).getFinalArmor());
                d = (d + Kit.at(rank, 75, 95, 115, 135, 155)) * (100 + armor) / (100 + 0.60 * armor);
            }
            Kit.slow(e, Kit.at(rank, 0.40, 0.50, 0.60, 0.70, 0.80), 40);
            plundering = fromQ;
            try { Kit.phys(c, e, d); } finally { plundering = false; }
        }
        Kit.later(7, () -> {
            if (!c.isOnline() || !Kit.hasChampion(c)) return;
            for (Keg o : new ArrayList<>(kegs))
                if (o.at.getWorld().equals(k.at.getWorld()) && o.at.distance(k.at) <= LINK) explode(o, dmg, fromQ, hit);
        });
    }

    class Q extends BaseAbility {
        Q() {
            super("q_gangplank", "Pourparlers", Material.FLINT_AND_STEEL, AbilitySlot.Q,
                    new double[]{4.5, 4.5, 4.5, 4.5, 4.5}, 6.9, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 45, 40, 35, 30};
        }
        private double base() { return Kit.at(getLevel(), 10, 40, 70, 100, 130); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Keg keg = null; double best = 0.985;
            for (Keg k : kegs) {
                double d = k.dot(c);
                if (d > best && k.at.getWorld().equals(c.getWorld()) && k.at.distance(c.getLocation()) <= 6.9) { best = d; keg = k; }
            }
            LivingEntity target = keg != null ? null : Kit.aimed(c, 6.9);
            if (keg == null && target == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = attackDamage(base());
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 0.8f);
            Location muzzle = c.getEyeLocation().subtract(0, 0.3, 0);
            Fx.thrust(muzzle.clone().add(Kit.facing(c).multiply(0.6)), c.getEyeLocation().getDirection(), 1.3, 0.45, Material.ORANGE_STAINED_GLASS);
            if (keg != null) {
                Keg k = keg;
                Vector v = k.at.clone().add(0, 0.5, 0).toVector().subtract(c.getEyeLocation().toVector());
                int travel = Math.max(1, (int) Math.ceil(v.length() / 26 * 20));
                fly(muzzle, k.at.clone().add(0, 0.5, 0), 0.4, travel, Material.IRON_BLOCK);
                Kit.later(travel, () -> { if (Kit.hasChampion(c)) strike(k, dmg, true); });
                return;
            }
            Kit.homing(c, target, 26, Material.IRON_NUGGET, () -> {
                if (!Kit.hasChampion(c)) return;
                Fx.cut(target, Material.ORANGE_STAINED_GLASS, 1);
                plundering = true;
                try { Kit.phys(c, target, dmg); } finally { plundering = false; }
                parrley = true;
                try { Kit.onHitEffects(c, target); } finally { parrley = false; }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coup de pistolet : %.0f dégâts physiques et effets à l'impact, peut être critique. Une élimination rapporte de l'or et des serpents d'argent (500 améliorent l'ultime). Peut viser un baril.",
                    base() + s.getFinalAD());
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_gangplank", "Guérison du scorbut", Material.GOLDEN_CARROT, AbilitySlot.W,
                    new double[]{22, 20, 18, 16, 14}, 0, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
        }
        private double base(ChampionStats s) { return Kit.at(getLevel(), 45, 70, 95, 120, 145) + 0.90 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.cleanse(c);
            Kit.heal(c, c, base(s) + 0.13 * Kit.missingHp(c));
            Fx.rise(c, Material.ORANGE_STAINED_GLASS, 10);
            Fx.rise(c, Material.LIME_STAINED_GLASS, 6);
            Fx.orbit(c, Material.GOLDEN_CARROT, 3, 0.8, 16);
            Kit.sound(c, Sound.ENTITY_GENERIC_EAT, 1f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Retire les contrôles subis (utilisable même étourdi) et rend %.0f PV + 13%% des PV manquants.", base(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_gangplank", "Baril de poudre", Material.BARREL, AbilitySlot.E,
                    new double[]{17, 16, 15, 14, 13}, 10, 3.45, DamageType.PHYSICAL);
            maxCharges = 3; chargeLockout = 0.5;
            previewCircle(10, 3.45);
        }
        @Override public void setLevel(int l) { super.setLevel(l); maxCharges = (int) Kit.at(getLevel(), 3, 3, 4, 4, 5); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            while (kegs.size() >= maxCharges) kegs.peek().remove();
            kegs.add(new Keg(c, Kit.ground(c, 10)));
            Kit.sound(c, Sound.BLOCK_BARREL_CLOSE, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Baril (25 s) qui perd des PV jusqu'à 1 (il devient rouge). Frappe-le ou tire dessus : l'explosion inflige les dégâts du coup, +%.0f aux champions, ignore 40%% de l'armure, ralentit de %.0f%% et fait sauter les barils proches.",
                    Kit.at(getLevel(), 75, 95, 115, 135, 155), Kit.at(getLevel(), 40, 50, 60, 70, 80));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_gangplank", "Tir de barrage", Material.FIRE_CHARGE, AbilitySlot.R,
                    new double[]{160, 140, 120}, 100, 5.8, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double wave(ChampionStats s) { return Kit.at(getLevel(), 40, 70, 100) + 0.10 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 100);
            double dmg = wave(s);
            boolean fireAtWill = upgrades >= 1, daughter = upgrades >= 2, morale = upgrades >= 3;
            int clusters = fireAtWill ? 6 : 4;
            double period = fireAtWill ? 80 / 3.0 : 40; // une salve de 3 vagues toutes les 2 s (1,33 s)
            int total = (int) Math.round(20 + (clusters - 1) * period);
            Kit.ring(at, 5.8, Material.RED_STAINED_GLASS, total + 4);
            Fx.disc(at, 5.8, Material.RED_STAINED_GLASS, total + 4);
            Fx.pillar(c.getLocation(), 0.4, 12, Material.RED_STAINED_GLASS, 16); // fusée de signal
            if (daughter) { // énorme boulet au centre, juste après la première salve
                Kit.blast(c, at, 1.7, 25, Material.BLACK_STAINED_GLASS, hit -> {
                    for (var e : hit) { Kit.pure(c, e, dmg * 3); Kit.slow(e, 0.75, 20); }
                });
                Kit.later(13, () -> cannonball(at, 3, 12));
            }
            for (int k = 0; k < 3 * clusters; k++) {
                int hitAt = (int) Math.round(10 + (k / 3) * period) + 5 * (k % 3); // vagues espacées de 0,25 s
                Location[] balls = new Location[2];
                for (int b = 0; b < balls.length; b++) {
                    double a = Math.random() * 2 * Math.PI, r = Math.sqrt(Math.random()) * 5;
                    balls[b] = at.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r);
                }
                Kit.later(hitAt - 8, () -> { for (Location b : balls) cannonball(b, 1.1, 8); });
                Kit.later(hitAt, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (var e : Kit.enemies(c, at, 5.8)) { Kit.magic(c, e, dmg); Kit.slow(e, 0.30, 10); }
                for (Location b : balls) {
                    Fx.wave(b, 1.5, Material.ORANGE_STAINED_GLASS, 8);
                    Fx.scatter(b, 1.6, Material.BLACK_CONCRETE, 4);
                }
                at.getWorld().playSound(balls[0], Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.2f);
                });
            }
            if (morale) Kit.repeat(0, 40, (total + 39) / 40, i -> {
                if (!Kit.hasChampion(c)) return;
                for (Player p : Kit.allies(c, at, 5.8, true)) Kit.speed(p, 0.40, 40);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            List<String> up = new ArrayList<>();
            if (upgrades >= 1) up.add("Feu à volonté"); if (upgrades >= 2) up.add("Fille de la mort"); if (upgrades >= 3) up.add("Bonne humeur");
            return String.format("Canonnade très loin sur la zone visée : %d salves de %.0f dégâts magiques, ralentissement 30%%. Améliorations : %s.",
                    upgrades >= 1 ? 18 : 12, wave(s), up.isEmpty() ? "aucune" : String.join(", ", up));
        }
    }
}
