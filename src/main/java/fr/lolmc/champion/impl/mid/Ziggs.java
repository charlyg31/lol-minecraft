package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.game.GameStructure;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Ziggs, valeurs du wiki LoL. */
public final class Ziggs extends BaseChampion {

    // Passif Mèche courte : attaque explosive toutes les 12 s, avancée par chaque sort
    private long fuseAt;

    public Ziggs() {
        super("ziggs", "Ziggs", ChampionRole.MID,
                new ChampionStats(606, 55, 0, 21, 30, 0.656, 0, 325, 5.5, 6.5));
        getStats().setGrowthStats(106, 3.1, 4.7, 1.3, 0.02, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 420, 40, 8, 0.8);
    }

    @Override public void onAbilityCast(Player c, int slot) {
        fuseAt -= (long) Kit.byStep(c, new int[]{7, 13}, 4000, 5000, 6000);
    }

    class AA extends BasicAttackAbility {
        AA() { super("ziggs", Material.FIRE_CHARGE, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (now < fuseAt) return;
            fuseAt = now + 12000;
            Kit.magic(c, t, Kit.byLevel(c, 20, 160) + 0.50 * s.getFinalAP());
            Kit.burst(t.getLocation(), Material.ORANGE_STAINED_GLASS, 0.8);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.7f);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_ziggs", "Bombe rebondissante", Material.TNT, AbilitySlot.Q, new double[]{6, 5.5, 5, 4.5, 4}, 8.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewCircle(8.5, 2.4);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 80, 130, 180, 230, 280) + Kit.at(getLevel(), 0.60, 0.65, 0.70, 0.75, 0.80) * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location to = Kit.ground(c, 8.5).add(0, 0.6, 0);
                double dist = Kit.flatDistance(c.getLocation(), to);
                Kit.sound(c, Sound.ENTITY_TNT_PRIMED, 1f, 1.4f);
                fly(c, c.getEyeLocation(), to, 17, 0, dist * 5.5 / 8.5 / 2, dmg);
            });
        }
        /** Un vol, puis explosion sur un ennemi, un mur ou au dernier rebond ; sinon rebond suivant. */
        private void fly(Player c, Location from, Location to, double speed, int bounce, double hop, double dmg) {
            Vector way = to.toVector().subtract(from.toVector());
            Kit.shotFrom(c, from, way, Math.max(0.3, way.length()), 0.4, speed, true, Material.TNT, e -> false, null, (l, at) -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                boolean blocked = at.distance(to) > 1;
                if (!blocked && bounce < 2 && hop > 0.4 && Kit.enemies(c, at, 1.8).isEmpty()) {
                    at.getWorld().playSound(at, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1f, 1.2f);
                    fly(c, at, at.clone().add(Kit.flat(way).multiply(hop)), hop / 0.495, bounce + 1, hop, dmg);
                    return;
                }
                Kit.burst(at, Material.ORANGE_STAINED_GLASS, 2.4);
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.2f);
                for (var e : Kit.enemies(c, at, 2.4)) Kit.magic(c, e, dmg);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bombe qui rebondit jusqu'à 2 fois et explose : %.0f dégâts magiques en zone.", dmg(s));
        }
    }

    class W extends BaseAbility {
        private Location charge;
        private BlockDisplay bag;
        private BukkitTask fuse;
        private boolean thrown;
        private long castAt;
        W() {
            super("w_ziggs", "Charge explosive", Material.GUNPOWDER, AbilitySlot.W, new double[]{20, 18, 16, 14, 12}, 10, 0, DamageType.MAGICAL);
            resourceCost = 80;
            previewCircle(10, 3.25);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 115, 160, 205, 250) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (thrown) {
                if (charge == null) { consumeDeferred(); cancelCast(); return; } // encore en vol
                explode(c, s);
                return;
            }
            thrown = true;
            castAt = System.currentTimeMillis();
            Location at = Kit.ground(c, 10);
            Kit.sound(c, Sound.ENTITY_SNOWBALL_THROW, 1f, 0.7f);
            Vector way = at.toVector().subtract(c.getEyeLocation().toVector());
            Kit.shotFrom(c, c.getEyeLocation(), way, way.length(), 0.4, 17.5, true, Material.GUNPOWDER, e -> false, null, (l, end) -> {
                charge = at;
                bag = Kit.display(at, Material.TNT, 0.6f, 0.6f);
                Kit.reveal(c, at, 4, 80);
                overrideCost(0);
                fuse = Kit.later(80, () -> explode(c, s));
                refreshSlot(c, 2);
            });
        }
        private void explode(Player c, ChampionStats s) {
            if (charge == null) return;
            Location at = charge;
            charge = null; thrown = false;
            fuse.cancel();
            bag.remove();
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - castAt) / 1000.0); // la recharge compte depuis le lancer
            if (!c.isOnline() || !Kit.hasChampion(c) || !at.getWorld().equals(c.getWorld())) return;
            double dmg = dmg(s);
            Kit.burst(at, Material.ORANGE_STAINED_GLASS, 3.25);
            at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 1f);
            for (var e : Kit.enemies(c, at, 3.25)) {
                Kit.magic(c, e, dmg);
                if (Kit.alive(e)) Kit.knockback(e, at, 5, 10);
            }
            demolish(c, at);
            if (Kit.alive(c) && c.getLocation().distance(at) <= 3.25 && !Kit.immobilized(c)) { // Ziggs est propulsé
                Vector away = Kit.flatDistance(at, c.getLocation()) < 0.3 ? Kit.facing(c) : Kit.toward(at, c.getLocation());
                Kit.dash(c, c.getLocation().add(away.multiply(8.25)), 12, null);
            }
        }
        /** Détruit une tourelle ennemie affaiblie touchée par l'explosion. */
        private void demolish(Player c, Location at) {
            var mm = InstanceHelper.mapManager(c);
            var sdl = LolPlugin.getInstance().getStructureDamageListener();
            if (mm == null || sdl == null) return;
            double limit = Kit.at(getLevel(), 25, 27.5, 30, 32.5, 35);
            var team = LolPlugin.getInstance().getTeamManager().getTeam(c);
            if (team == null) return;
            for (var st : new ArrayList<>(mm.getStructures())) {
                if (st.getType() != GameStructure.Type.TURRET || st.isDestroyed() || st.getTeam() == team || mm.isInvulnerable(st)
                        || !at.getWorld().equals(st.getCenter().getWorld()) || st.getHealthPercent() > limit
                        || fr.lolmc.game.StructureTargeting.edgeDistance(mm, st, at) > 3.25) continue;
                st.takeDamage(st.getCurrentHP());
                sdl.onStructureDestroyedBy(st, c);
                return;
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge (4 s, relance pour la faire sauter) : %.0f dégâts magiques, repousse les ennemis et propulse Ziggs. Détruit une tourelle sous %.1f%% de ses PV.",
                    dmg(s), Kit.at(getLevel(), 25, 27.5, 30, 32.5, 35));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ziggs", "Mines Hexplosives", Material.STONE_PRESSURE_PLATE, AbilitySlot.E, new double[]{16}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 80, 90, 100, 110};
            previewCircle(9, 3.35);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 30, 70, 110, 150, 190) + Kit.at(getLevel(), 0.25, 0.30, 0.35, 0.40, 0.45) * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.10, 0.20, 0.30, 0.40, 0.50);
            Location at = Kit.ground(c, 9);
            Set<UUID> struck = new HashSet<>();
            Kit.sound(c, Sound.ENTITY_SNOWBALL_THROW, 1f, 1f);
            Kit.later(5 + (int) (at.distance(c.getEyeLocation()) / 15.5 * 20), () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Kit.reveal(c, at, 4, 40);
                for (int i = 0; i < 11; i++) { // 3 mines au centre, 8 autour
                    double a = i < 3 ? 2 * Math.PI * i / 3 : 2 * Math.PI * (i - 3) / 8, r = i < 3 ? 1 : 2.7;
                    Location mine = at.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r);
                    if (!Kit.free(mine)) continue;
                    Kit.trap(c, mine, 1.35, 10, 200, Material.STONE_PRESSURE_PLATE, false, e -> {
                        Kit.magic(c, e, struck.add(e.getUniqueId()) ? dmg : dmg * 0.40);
                        Kit.slow(e, slow, 30);
                        Kit.impact(e, Material.ORANGE_STAINED_GLASS);
                        mine.getWorld().playSound(mine, Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 1.8f);
                    });
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("11 mines (10 s) : %.0f dégâts magiques chacune, 40%% après la première, et ralentissement de %.0f%% (1,5 s).",
                    dmg(s), Kit.at(getLevel(), 10, 20, 30, 40, 50));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_ziggs", "Méga bombe infernale", Material.TNT_MINECART, AbilitySlot.R, new double[]{120, 95, 70}, 50, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(50, 5.25);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 300, 500, 700) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, 50);
            double far = Math.clamp((at.distance(c.getLocation()) - 27) / 23, 0.0, 1.0);
            int delay = (int) Math.round((0.375 + 1.617 + (2.64 - 1.617) * far) * 20); // temps de vol
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1.5f, 0.5f);
            at.getWorld().playSound(at, Sound.ENTITY_TNT_PRIMED, 2f, 0.6f);
            Kit.reveal(c, at, 6, 80);
            Kit.ring(at, 2.5, Material.RED_CONCRETE, delay);
            Kit.blast(c, at, 5.25, delay, Material.TNT, l -> {
                for (var e : l) Kit.magic(c, e, Kit.flatDistance(e.getLocation(), at) <= 2.5 ? dmg : dmg * 0.65);
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 3f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bombe géante à longue portée : %.0f dégâts magiques au centre, %.0f autour.", dmg(s), dmg(s) * 0.65);
        }
    }
}
