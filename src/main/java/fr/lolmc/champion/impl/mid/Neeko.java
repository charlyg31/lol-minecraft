package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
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
            bloom(c, at, delay, first(s), next(s), Kit.at(getLevel(), 35, 50, 65, 80, 95), 2);
            Kit.sound(c, Sound.BLOCK_AZALEA_LEAVES_PLACE, 1f, 1.2f);
        }
        private void bloom(Player c, Location at, int delay, double dmg, double next, double monster, int left) {
            Kit.blast(c, at, 2.5, delay, Material.PINK_STAINED_GLASS, l -> {
                boolean again = false;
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
            Kit.later(10, () -> { if (Kit.alive(c)) spawnClone(c, at, goal); });
            deferCooldown(); overrideCost(0);
            recast.open(70, () -> finish(c, s));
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
            // Un seul coup suffit à dissiper le clone
            Summon g = Summon.of(c, at, Husk.class, "Clone de Neeko").hp(1).life(60).onEnd(x -> look.remove()).spawn();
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
                boolean[] grown = {false}; // renforcée dès qu'elle a traversé un ennemi
                Kit.shot(c, 10, 0.7, 13, true, Material.VINE, e -> {
                    Kit.magic(c, e, dmg);
                    Kit.root(e, grown[0] ? strong : root);
                    Kit.impact(e, Material.GREEN_STAINED_GLASS);
                    grown[0] = true;
                }, null);
                Kit.sound(c, Sound.BLOCK_VINE_BREAK, 1f, 0.8f);
            });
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
                if (!hidden || i >= 2) Kit.ring(c.getLocation(), 5.9, Material.PINK_STAINED_GLASS, 7);
            });
            Kit.later(25, () -> {
                if (!Kit.alive(c)) return;
                c.setVelocity(new Vector(0, 0.75, 0));
                for (var e : Kit.enemies(c, c.getLocation(), 5.9)) Kit.knockup(e, 12);
                Kit.sound(c, Sound.ENTITY_SLIME_JUMP, 1f, 0.6f);
                Kit.later(12, () -> {
                    if (!Kit.alive(c)) return;
                    for (var e : Kit.enemies(c, c.getLocation(), 5.9)) { Kit.magic(c, e, dmg); Kit.stun(e, 15); }
                    Kit.burst(c.getLocation(), Material.PINK_STAINED_GLASS, 5);
                    Kit.ring(c.getLocation(), 5.9, Material.MAGENTA_STAINED_GLASS, 12);
                    Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.4f);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 1,25 s, bondit et projette les ennemis en l'air, puis retombe : %.0f dégâts magiques et étourdissement de 0,75 s.", dmg(s));
        }
    }
}
