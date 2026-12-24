package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Husk;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;

/** Neeko, valeurs du wiki LoL. */
public final class Neeko extends BaseChampion {

    // Passif : apparence d'un champion allié
    private PlayerProfile ownLook;
    private ProfileProperty disguise;
    private int gathering = 0;
    private long disguiseReadyAt = 0;
    // Métaclonage : cumuls d'attaque et clone en cours
    private int stacks = 0;
    private Summon clone;

    public Neeko() {
        super("neeko", "Neeko", ChampionRole.MID,
                new ChampionStats(610, 48, 0, 21, 30, 0.625, 0, 340, 5.5, 7.5));
        getStats().setGrowthStats(104, 2.5, 5.2, 1.3, 0.035, 0.75);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.MANA, 450, 30, 7, 0.7);
    }

    /** Modèle qui accompagne un projectile à la même vitesse, jusqu'à ce que {@code over[0]} soit vrai. */
    private static void fly(Fx.Model m, Location from, Vector dir, double range, double speed, double scale, double spin, boolean[] over) {
        Vector d = dir.clone().normalize();
        double yaw = Math.toDegrees(Math.atan2(-d.getX(), d.getZ())), pitch = -Math.toDegrees(Math.asin(d.getY()));
        m.pose(yaw, pitch, scale, 0);
        Kit.repeat(0, 1, (int) Math.ceil(range / speed * 20) + 3, i -> {
            if (over[0] || !m.alive()) { m.remove(); return; }
            m.move(from.clone().add(d.clone().multiply(Math.min(range, speed / 20 * (i + 1)))));
            if (spin != 0) m.pose(yaw + spin * (i + 1), pitch, scale, 1);
        });
    }
    /** Grande fleur qui s'ouvre au sol : {@code reach} = longueur des pétales en blocs. */
    private static void flower(Location at, int petals, double reach, Material inner, Material tip, int hold) {
        double k = reach / 3.1;
        List<Fx.Part> petal = List.of(new Fx.Part(inner, 0, 0.45, 1.3, 1.1, 0.12, 2.2, -0.3), new Fx.Part(tip, 0, 0.95, 2.6, 0.7, 0.12, 1.1, -0.5));
        for (int i = 0; i < petals; i++) {
            double yaw = 360.0 * i / petals;
            Fx.Model m = Fx.model(at, yaw, 0.05, hold + 8, petal);
            m.pose(yaw, -70, 0.1 * k, 0); // bouton fermé
            Kit.later(1, () -> m.pose(yaw, 0, k, 4));
            Kit.later(Math.max(6, hold), () -> m.pose(yaw, 20, 0.02, 6));
        }
    }

    // ── Mirage inné : accroupie 2 s près d'un allié, Neeko prend son apparence ──

    private static ProfileProperty textures(PlayerProfile p) {
        for (ProfileProperty x : p.getProperties()) if (x.getName().equals("textures")) return x;
        return null;
    }

    @Override public void onTick(Player self) {
        if (disguise != null) { if (Kit.immobilized(self)) reveal(self, 500); return; }
        if (!self.isSneaking() || System.currentTimeMillis() < disguiseReadyAt) { gathering = 0; return; }
        Player ally = null;
        for (Player p : Kit.allies(self, self.getLocation(), 4, false)) { ally = p; break; }
        if (ally == null) { gathering = 0; return; }
        if (++gathering < 8) return;
        gathering = 0;
        ProfileProperty look = textures(ally.getPlayerProfile());
        if (look == null) return;
        ownLook = self.getPlayerProfile().clone();
        disguise = look;
        PlayerProfile p = self.getPlayerProfile();
        p.setProperty(look);
        self.setPlayerProfile(p);
        Kit.msg(self, "🦎 Apparence de " + ally.getName(), NamedTextColor.GREEN);
        Kit.repeat(20, 20, 600, i -> { // partie finie ou 10 min : retour à la normale
            if (disguise == look && (i == 599 || !self.isOnline() || !Kit.hasChampion(self) || Kit.champ(self) != this)) reveal(self, 500);
        });
    }

    private void reveal(Player self, long readyInMs) {
        disguiseReadyAt = Math.max(disguiseReadyAt, System.currentTimeMillis() + readyInMs);
        if (disguise == null) return;
        ProfileProperty worn = textures(self.getPlayerProfile());
        // Ne rien remettre si l'apparence a déjà été changée ailleurs (fin de partie)
        if (self.isOnline() && worn != null && worn.getValue().equals(disguise.getValue())) self.setPlayerProfile(ownLook);
        disguise = null; ownLook = null;
        if (self.isOnline()) Kit.burst(self.getLocation(), Material.LIME_STAINED_GLASS, 0.8);
    }

    @Override public void onAbilityCast(Player self, int slot) { if (slot == 1 || slot == 3) reveal(self, 500); }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        if (attacker != null) disguiseReadyAt = System.currentTimeMillis() + 2000;
    }
    @Override public void onDeath(Player self, Player killer) { reveal(self, 500); stacks = 0; if (clone != null) clone.end(); }

    class AA extends BasicAttackAbility {
        AA() { super("neeko", Material.PINK_PETALS, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            reveal(c, 500);
            int rank = Kit.rank(c, 2);
            if (rank < 1) return;
            if (stacks < 2) { stacks++; return; }
            stacks = 0;
            Kit.magic(c, t, Kit.at(rank, 30, 65, 100, 135, 170) + 0.30 * s.getBonusAD() + 0.60 * s.getFinalAP() + (Kit.isMonster(t) ? 75 : 0));
            Kit.speed(c, Kit.at(rank, 0.10, 0.175, 0.25, 0.325, 0.40), 20);
            Fx.cut(t, Material.PINK_STAINED_GLASS, 2);
            Kit.impact(t, Material.PINK_STAINED_GLASS);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_neeko", "Explosion florale", Material.SPORE_BLOSSOM, AbilitySlot.Q,
                    new double[]{9, 8.5, 8, 7.5, 7}, 8, 2.5, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
            previewCircle(8, 2.5);
        }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 60, 110, 160, 210, 260) + 0.60 * s.getFinalAP(); }
        private double next(ChampionStats s) { return Kit.at(getLevel(), 35, 60, 85, 110, 135) + 0.25 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 8);
            int delay = 5 + (int) (c.getLocation().distance(at)); // graine à 20 blocs/s
            // La graine vole en cloche et touche le sol au moment de l'explosion
            Location from = c.getEyeLocation();
            Fx.Model seed = Fx.model(from, 0, 1, delay + 1, List.of(new Fx.Part(Material.MOSS_BLOCK, 0, 0, 0, 0.5, 0.5, 0.5), new Fx.Part(Material.PINK_CONCRETE, 0, 0.35, 0, 0.3, 0.3, 0.3)));
            Vector path = at.toVector().subtract(from.toVector());
            int flight = Math.max(1, delay - 5);
            Kit.repeat(5, 1, flight, i -> {
                double k = (i + 1) / (double) flight;
                seed.move(from.clone().add(path.clone().multiply(k)).add(0, 4 * k * (1 - k) * path.length() * 0.2, 0));
                seed.pose(40 * i, 0, 1, 1);
            });
            bloom(c, at, delay, first(s), next(s), Kit.at(getLevel(), 35, 50, 65, 80, 95), 2);
            Kit.sound(c, Sound.BLOCK_AZALEA_LEAVES_PLACE, 1f, 1.2f);
        }
        private void bloom(Player c, Location at, int delay, double dmg, double next, double monster, int left) {
            Kit.blast(c, at, 2.5, delay, Material.PINK_STAINED_GLASS, l -> {
                boolean again = false;
                flower(at, 6, 2.5, Material.PINK_CONCRETE, Material.YELLOW_CONCRETE, 10);
                for (var e : l) {
                    boolean big = Kit.isChampion(e) || Kit.isMonster(e) && Kit.maxHp(e) >= 1000;
                    Kit.magic(c, e, dmg + (Kit.isMonster(e) ? monster : 0));
                    again |= big || !Kit.alive(e) || Kit.hp(e) <= 0;
                }
                at.getWorld().playSound(at, Sound.BLOCK_BIG_DRIPLEAF_TILT_UP, 1f, 0.8f);
                if (again && left > 0) bloom(c, at, 15, next, next, monster, left - 1);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Graine : %.0f dégâts magiques. Si elle tue ou touche un champion ou un grand monstre, elle refleurit (2 fois au plus) : %.0f dégâts.", first(s), next(s));
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private long start;
        W() {
            super("w_neeko", "Métaclonage", Material.LIME_DYE, AbilitySlot.W,
                    new double[]{16, 15, 14, 13, 12}, 9, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (clone == null || !clone.alive()) { cancelCast(); return; }
                clone.mob().getPathfinder().moveTo(Kit.ground(c, 9), 1.3);
                recast.close();
                deferCooldown();
                finish(c, s);
                return;
            }
            start = System.currentTimeMillis();
            Location at = c.getLocation().clone();
            Location goal = at.clone().add(Kit.facing(c).multiply(12));
            Stealth.invisible(c, 10);
            Kit.speed(c, Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40), 60);
            Fx.scatter(at, 1.1, Material.LIME_STAINED_GLASS, 10); // le clone et Neeko se séparent ici
            spawnClone(c, at, goal);
            deferCooldown(); overrideCost(0);
            recast.open(60, () -> finish(c, s));
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 0.8f, 1.4f);
        }
        private void finish(Player c, ChampionStats s) {
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - start) / 1000.0);
        }
        /** Double visible suivi d'une créature invisible, qui encaisse les coups à sa place. */
        private void spawnClone(Player c, Location at, Location goal) {
            Mannequin look = at.getWorld().spawn(at, Mannequin.class, m -> {
                m.setProfile(ResolvableProfile.resolvableProfile(c.getPlayerProfile()));
                m.setDescription(null);
                m.customName(c.name());
                m.setCustomNameVisible(true);
                m.setPersistent(false);
                m.setInvulnerable(true);
                m.setGravity(false);
                m.setCollidable(false);
                if (c.getInventory().getItemInMainHand().getType() != Material.AIR)
                    m.getEquipment().setItemInMainHand(c.getInventory().getItemInMainHand().clone());
            });
            // Intouchable 0,5 s ; se dissipe 0,5 s après le premier coup reçu
            boolean[] hurt = {false};
            Summon g = Summon.of(c, at, Husk.class, "Clone de Neeko").hp(5000).life(60).onTick(x -> {
                if (hurt[0] || Kit.missingHp(x.mob()) < 0.5) return;
                hurt[0] = true;
                Kit.later(8, x::end); // vérifié tous les 5 ticks
            }).onEnd(x -> {
                if (look.isValid()) Fx.scatter(look.getLocation(), 1.1, Material.LIME_STAINED_GLASS, 10);
                look.remove();
            }).spawn();
            Kit.untargetable(g.mob(), 10);
            g.mob().setInvisible(true);
            g.mob().setCustomNameVisible(false);
            g.mob().setCollidable(false);
            g.mob().getPathfinder().moveTo(goal, 1.3);
            clone = g;
            Kit.repeat(1, 1, 80, i -> {
                if (g.alive() && look.isValid()) look.teleport(g.location());
                else if (look.isValid()) look.remove();
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : une attaque sur trois inflige +%.0f dégâts magiques et accélère. Actif : invisible 0,5 s, +%.0f%% de vitesse (3 s) et un clone court devant. Relance : déplace le clone.",
                    Kit.at(getLevel(), 30, 65, 100, 135, 170) + 0.30 * s.getBonusAD() + 0.60 * s.getFinalAP(), 100 * Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_neeko", "Spirale épineuse", Material.VINE, AbilitySlot.E,
                    new double[]{12, 11.5, 11, 10.5, 10}, 10, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewLine(10, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 115, 150, 185, 220) + 0.65 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int root = (int) Kit.at(getLevel(), 18, 22, 26, 30, 34), strong = (int) Kit.at(getLevel(), 40, 45, 50, 55, 60);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getEyeLocation();
                Vector dir = from.getDirection();
                boolean[] over = {false};
                fly(tangle(from), from, dir, 10, 13, 1, 35, over);
                Kit.shotFrom(c, from, dir, 10, 0.7, 13, false, null, null, e -> tie(c, e, dmg, root), (l, at) -> {
                    over[0] = true;
                    double left = 10 - from.distance(at);
                    if (l.isEmpty() || left < 0.3) return;
                    // Elle a traversé un ennemi : plus large, plus rapide et immobilisation plus longue
                    LivingEntity first = l.getFirst();
                    boolean[] end = {false};
                    fly(tangle(at), at, dir, left, 15, 1.5, 35, end);
                    Kit.shotFrom(c, at, dir, left, 1, 15, true, null, e -> !e.equals(first), e -> tie(c, e, dmg, strong), (l2, at2) -> end[0] = true);
                });
                Kit.sound(c, Sound.BLOCK_VINE_BREAK, 1f, 0.8f);
            });
        }
        private void tie(Player c, LivingEntity e, double dmg, int ticks) {
            Kit.magic(c, e, dmg);
            Kit.root(e, ticks);
            Kit.impact(e, Material.LIME_STAINED_GLASS);
            if (!Kit.alive(e)) return;
            Fx.spikes(e.getLocation(), 0.8, 7, Material.MOSS_BLOCK, ticks); // ronces autour des jambes
            Fx.ringOn(e, 0.75, Material.PINK_CONCRETE, ticks);
        }
        /** Spirale de ronces fleuries. */
        private Fx.Model tangle(Location at) {
            Material vine = Material.MOSS_BLOCK, petal = Material.PINK_CONCRETE;
            return Fx.model(at, 0, 1, 24, List.of(new Fx.Part(petal, 0, 0, 0, 0.4, 0.4, 0.4), new Fx.Part(vine, 0.45, 0, 0.2, 0.2, 0.2, 0.9), new Fx.Part(vine, -0.45, 0, -0.2, 0.2, 0.2, 0.9),
                    new Fx.Part(vine, 0.2, 0, -0.5, 0.9, 0.2, 0.2), new Fx.Part(vine, -0.2, 0, 0.5, 0.9, 0.2, 0.2), new Fx.Part(petal, 0.65, 0.15, 0.6, 0.22, 0.22, 0.22), new Fx.Part(petal, -0.65, 0.15, -0.6, 0.22, 0.22, 0.22)));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Spirale perforante : %.0f dégâts magiques et immobilisation de %.1f s, portée à %.2f s après avoir traversé un ennemi.",
                    dmg(s), Kit.at(getLevel(), 0.9, 1.1, 1.3, 1.5, 1.7), Kit.at(getLevel(), 2, 2.25, 2.5, 2.75, 3));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_neeko", "Floraison renversante", Material.FLOWERING_AZALEA, AbilitySlot.R,
                    new double[]{120, 105, 90}, 0, 5.9, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 350, 550) + 1.20 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            if (clone != null) clone.end();
            boolean hidden = disguise != null; // déguisée : la zone n'apparaît qu'après 0,5 s
            Kit.repeat(0, 5, 5, i -> {
                if (!Kit.alive(c)) return;
                if (i == 2) reveal(c, 500);
                if (i == (hidden ? 2 : 0)) { // le cercle la suit jusqu'au bond
                    Fx.ringOn(c, 5.9, Material.PINK_CONCRETE, 25 - 5 * i);
                    Fx.orbit(c, Material.PINK_PETALS, 6, 1.3, 25 - 5 * i);
                }
            });
            Kit.later(25, () -> {
                if (!Kit.alive(c)) return;
                c.setVelocity(new Vector(0, 0.75, 0));
                Kit.later(8, () -> { if (Kit.alive(c)) c.setVelocity(new Vector(0, -0.9, 0)); }); // retombe à temps pour l'impact
                Kit.ring(c.getLocation(), 5.9, Material.PINK_CONCRETE, 12);
                Fx.disc(c.getLocation(), 5.9, Material.PINK_STAINED_GLASS, 12);
                for (var e : Kit.enemies(c, c.getLocation(), 5.9)) Kit.knockup(e, 12);
                Kit.sound(c, Sound.ENTITY_SLIME_JUMP, 1f, 0.6f);
                Kit.later(12, () -> {
                    if (!Kit.alive(c)) return;
                    for (var e : Kit.enemies(c, c.getLocation(), 5.9)) { Kit.magic(c, e, dmg); Kit.stun(e, 15); }
                    Location at = c.getLocation();
                    flower(at, 10, 5.9, Material.PINK_CONCRETE, Material.MAGENTA_CONCRETE, 16);
                    flower(at.clone().add(0, 0.3, 0), 6, 3, Material.YELLOW_CONCRETE, Material.LIME_CONCRETE, 16);
                    Fx.wave(at, 5.9, Material.MAGENTA_STAINED_GLASS, 10);
                    Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.4f);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 1,25 s, bondit et projette les ennemis en l'air, puis retombe : %.0f dégâts magiques et étourdissement de 0,75 s.", dmg(s));
        }
    }
}
