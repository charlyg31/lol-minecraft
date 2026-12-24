package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Singed, valeurs du wiki LoL. */
public final class Singed extends BaseChampion {

    // Passif Sillage toxique : +25 % de vitesse par champion frôlé (2 s, 8 s de délai par champion)
    private int slip = 0;
    private long slipUntil = 0;
    private double appliedMs = 1;
    private final Map<UUID, Long> slipCd = new HashMap<>();

    // Piste empoisonnée
    private boolean trail = false;
    private Location lastCloud;
    private long lastCloudAt = 0;
    private final Map<LivingEntity, Long> poisoned = new HashMap<>();
    private int lastPoisonTick = 0;

    // Flaque de colle en cours, et fin de la potion
    private Location glue;
    private long glueUntil = 0, potionUntil = 0;
    private double potionValue = 0;
    private int clouds = 0, bubbles = 0;

    private static final Material TOXIC = Material.LIME_STAINED_GLASS;
    /** Fiole de colle. */
    private static final List<Fx.Part> FLASK = List.of(
            new Fx.Part(Material.HONEY_BLOCK, 0, 0, 0, 0.55, 0.5, 0.55), new Fx.Part(Material.GLASS, 0, 0.05, 0, 0.65, 0.65, 0.65),
            new Fx.Part(Material.GLASS, 0, 0.5, 0, 0.25, 0.35, 0.25), new Fx.Part(Material.OAK_PLANKS, 0, 0.72, 0, 0.2, 0.15, 0.2));

    public Singed() {
        super("singed", "Singed", ChampionRole.TOP,
                new ChampionStats(650, 63, 0, 34, 32, 0.7, 0, 345, 1.25, 9.5));
        getStats().setGrowthStats(96, 3.4, 4.2, 2.05, 0.019, 0.55);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("singed", Material.WOODEN_SWORD, 2.55, BaseAbility.DamageType.PHYSICAL));
        setAbility(1, new Q()); setAbility(2, new W());
        setAbility(3, new E()); setAbility(4, new R());
        initSystems(9.5, ResourceSystem.ResourceType.MANA, 330, 45, 7.5, 0.55);
    }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        slipCd.values().removeIf(t -> t < now);
        for (Player p : self.getWorld().getPlayers()) {
            if (p.equals(self) || !Kit.isChampion(p) || !Kit.alive(p) || slipCd.containsKey(p.getUniqueId())
                    || p.getLocation().distance(self.getLocation()) > 2.25) continue;
            slipCd.put(p.getUniqueId(), now + 8000);
            slip = Math.min(25, slip + 1);
            slipUntil = now + 2000;
        }
        if (slipUntil < now) slip = 0;
        double want = 1 + 0.25 * slip;
        if (want != appliedMs) { getStats().multiplyMS(want / appliedMs); appliedMs = want; }

        if (trail) {
            if (!getResourceSystem().consume(13 / 4.0)) { // 13 mana par seconde
                trail = false;
                Kit.msg(self, "☠ Plus de mana : traînée coupée", NamedTextColor.GRAY);
            } else if (lastCloud == null || !lastCloud.getWorld().equals(self.getWorld()) || now - lastCloudAt >= 1000
                    || Kit.flatDistance(lastCloud, self.getLocation()) >= 0.9) {
                cloud(self);
            }
        }
        if (now < potionUntil) { // régénération de la potion, même en combat
            getHPSystem().tickRegenForced(potionValue / 20);
            Kit.resource(self, potionValue / 20);
            if (++bubbles % 2 == 0 && !fr.lolmc.champion.kit.Stealth.is(self)) Fx.rise(self, TOXIC, 3);
        }
        poisonTick(self);
    }

    /** Lance un modèle en cloche : il arrive en {@code to} après exactement {@code ticks}, en tournant sur lui-même. */
    private static void lob(Fx.Model m, Location from, Location to, double height, double scale, int ticks) {
        Vector v = to.toVector().subtract(from.toVector());
        double yaw = Math.toDegrees(Math.atan2(-v.getX(), v.getZ()));
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            double x = (i + 1) / (double) ticks;
            m.move(from.clone().add(v.clone().multiply(x)).add(0, 4 * height * x * (1 - x), 0));
            if (i % 2 == 0) m.pose(yaw, i >= ticks - 2 ? 0 : 30 * i, scale, 2);
        });
    }
    /** Une nappe au sol et deux volutes : le nuage couvre le rayon empoisonné (1,8 bloc). */
    private static List<Fx.Part> fumes() {
        var r = java.util.concurrent.ThreadLocalRandom.current();
        return List.of(new Fx.Part(TOXIC, 0, 0.05, 0, 3.0, 0.08, 3.0),
                new Fx.Part(Material.GREEN_STAINED_GLASS, r.nextDouble(-1, 1), 0.45, r.nextDouble(-1, 1), 0.9, 0.7, 0.9, 0.3),
                new Fx.Part(TOXIC, r.nextDouble(-1, 1), 0.7, r.nextDouble(-1, 1), 0.6, 0.6, 0.6, 0.6));
    }

    @Override public void onDeath(Player self, Player killer) { trail = false; }

    /** Nuage de 3,25 s : il empoisonne même après la mort de Singed. */
    private void cloud(Player c) {
        Location at = c.getLocation();
        lastCloud = at; lastCloudAt = System.currentTimeMillis();
        int n = clouds++;
        double yaw = 37 * n;
        // Hauteurs décalées : deux nappes voisines ne scintillent pas
        Fx.Model d = Fx.model(at.clone().add(0, 0.012 * (n % 6), 0), yaw, 0.15, 68, fumes());
        Kit.later(2, () -> d.pose(yaw, 0, 1, 5));
        Kit.later(10, () -> d.pose(yaw + 40, 0, 1.05, 45));
        Kit.repeat(0, 5, 14, i -> {
            if (i == 13) { d.remove(); return; }
            if (!c.isOnline() || Kit.champ(c) != this) return;
            for (var e : Kit.enemies(c, at, 1.8)) poisoned.put(e, System.currentTimeMillis() + 2000);
            poisonTick(c);
        });
    }
    /** Dégâts du poison tous les 5 ticks, une seule fois par période quel que soit l'appelant. */
    private void poisonTick(Player c) {
        int tick = Bukkit.getCurrentTick();
        if (tick - lastPoisonTick < 5 || poisoned.isEmpty()) return;
        lastPoisonTick = tick;
        long now = System.currentTimeMillis();
        poisoned.entrySet().removeIf(e -> e.getValue() < now || !Kit.alive(e.getKey()));
        double dmg = ((Q) getAbility(1)).tickDamage(getStats());
        for (LivingEntity e : java.util.List.copyOf(poisoned.keySet())) {
            if (!Kit.isEnemy(c, e)) continue;
            if (now < potionUntil) Kit.grievousWounds(e, 20);
            Kit.magic(c, e, dmg);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_singed", "Piste empoisonnée", Material.SLIME_BALL, AbilitySlot.Q,
                    new double[]{1, 1, 1, 1, 1}, 0, 1.8, DamageType.MAGICAL);
        }
        double tickDamage(ChampionStats s) { return Kit.at(getLevel(), 5, 7.5, 10, 12.5, 15) + 0.10625 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!trail && getResourceSystem().getCurrent() < 13) {
                cancelCast(); Kit.msg(c, "Pas assez de mana", NamedTextColor.GRAY); return;
            }
            trail = !trail;
            lastCloud = null;
            Kit.msg(c, trail ? "☠ Piste empoisonnée activée" : "Piste empoisonnée coupée", trail ? NamedTextColor.GREEN : NamedTextColor.GRAY);
            if (trail) Fx.rise(c, TOXIC, 6);
            Kit.sound(c, Sound.BLOCK_BREWING_STAND_BREW, 1f, trail ? 1f : 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Active ou coupe une traînée empoisonnée (13 mana par seconde) : %.0f dégâts magiques par seconde pendant 2 s.", 4 * tickDamage(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_singed", "Attrape-mouche", Material.HONEY_BOTTLE, AbilitySlot.W,
                    new double[]{17, 16, 15, 14, 13}, 10, 2.65, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
            previewCircle(10, 2.65);
        }
        private double slow() { return Kit.at(getLevel(), 0.50, 0.55, 0.60, 0.65, 0.70); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 10);
            double slow = slow();
            Kit.ring(at, 2.65, Material.HONEY_BLOCK, 13);
            Fx.Model flask = Fx.model(c.getEyeLocation(), 0, 1, 14, FLASK);
            lob(flask, c.getEyeLocation(), at, 1.6, 1, 13);
            Kit.sound(c, Sound.ENTITY_SPLASH_POTION_THROW, 1f, 0.7f);
            Kit.later(13, () -> { // incantation 0,25 s et vol 0,375 s
                flask.remove();
                Fx.scatter(at, 2.4, Material.HONEY_BLOCK, 10);
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                glue = at; glueUntil = System.currentTimeMillis() + 3000;
                Kit.zone(c, at, 2.65, 60, 5, Material.HONEY_BLOCK, l -> l.forEach(e -> Kit.slow(e, slow, 7)));
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Flaque de colle pendant 3 s : ralentit de %.0f%%. Une cible projetée dedans est immobilisée.", 100 * slow());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_singed", "Projection", Material.PISTON, AbilitySlot.E,
                    new double[]{10, 9.5, 9, 8.5, 8}, 2, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
        }
        private double flat(ChampionStats s) { return Kit.at(getLevel(), 50, 60, 70, 80, 90) + 0.55 * s.getFinalAP(); }
        private double pct() { return Kit.at(getLevel(), 0.06, 0.065, 0.07, 0.075, 0.08); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 2.55);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible", NamedTextColor.GRAY); return; }
            double part = pct() * Kit.maxHp(e);
            if (!Kit.isChampion(e)) part = Math.min(300, part);
            int root = (int) Kit.at(getLevel(), 20, 25, 30, 35, 40);
            var over = Kit.toward(e.getLocation(), c.getLocation()); // par-dessus l'épaule
            Kit.magic(c, e, flat(s) + part);
            Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.8f);
            Fx.slash(c, 2.4, 160, Material.ORANGE_STAINED_GLASS);
            if (!Kit.alive(e)) return;
            Fx.trail(e, Material.ORANGE_STAINED_GLASS, 14);
            Kit.push(e, over, 5.5, 7.94, _ -> {
                Fx.wave(e.getLocation(), 1.2, Material.BROWN_STAINED_GLASS, 7);
                if (glue != null && System.currentTimeMillis() < glueUntil && glue.getWorld().equals(e.getWorld())
                        && Kit.flatDistance(glue, e.getLocation()) <= 2.65 + 0.5) {
                    Kit.root(e, root);
                    Fx.spikes(e.getLocation(), 0.8, 6, Material.HONEY_BLOCK, root - 4); // englué
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projette un ennemi derrière soi : %.0f dégâts magiques + %.1f%% de ses PV max. Immobilise %.2f s s'il retombe dans la colle.",
                    flat(s), 100 * pct(), Kit.at(getLevel(), 1, 1.25, 1.5, 1.75, 2));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_singed", "Potion de démence", Material.DRAGON_BREATH, AbilitySlot.R,
                    new double[]{100, 100, 100}, 0, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double value() { return Kit.at(getLevel(), 25, 55, 85); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double v = value();
            Kit.buff(500, () -> { s.addBonusAP(v); s.addBonusArmor(v); s.addBonusMR(v); s.addBonusMoveSpeed(v); },
                    () -> { s.addBonusAP(-v); s.addBonusArmor(-v); s.addBonusMR(-v); s.addBonusMoveSpeed(-v); });
            potionValue = v;
            potionUntil = System.currentTimeMillis() + 25000;
            Fx.itemOn(c, Material.DRAGON_BREATH, 2.7, 0.9, 20);
            Fx.explode(c.getLocation(), 2, TOXIC, Material.LIME_CONCRETE);
            Fx.rise(c, Material.LIME_CONCRETE, 12);
            Kit.sound(c, Sound.ENTITY_GENERIC_DRINK, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 25 s : +%.0f puissance, armure, résistance magique et vitesse, %.0f PV et mana rendus par seconde ; le poison réduit les soins de 40%%.",
                    value(), value() / 5);
        }
    }
}
