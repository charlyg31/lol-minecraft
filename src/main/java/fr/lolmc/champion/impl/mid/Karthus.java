package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Karthus, valeurs du wiki LoL. */
public final class Karthus extends BaseChampion {

    private static final int GHOST_TICKS = 140;

    // Passif Déni de mort : 7 s de sursis, sorts gratuits, avant de mourir vraiment
    private boolean ghost = false;
    private long ghostSince;
    private boolean defile = false; // E actif
    private int pulse = 0;

    public Karthus() {
        super("karthus", "Karthus", ChampionRole.MID,
                new ChampionStats(620, 46, 0, 21, 30, 0.625, 0, 335, 4.5, 6.5));
        getStats().setGrowthStats(110, 3.25, 4.7, 1.3, 0.0211, 0.55);
        setLolAttackRange(450);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 467, 31, 8, 0.8);
    }

    private void freeSpells(boolean on) { for (int i = 1; i <= 4; i++) ((Spell) getAbility(i)).free(on); }

    @Override public boolean preventDeath(Player self, Player killer) {
        if (ghost) return true;
        ghost = true;
        ghostSince = System.currentTimeMillis();
        getHPSystem().setCurrentHP(1);
        Kit.cleanse(self);
        Kit.untargetable(self, GHOST_TICKS);
        Kit.disarm(self, GHOST_TICKS);
        freeSpells(true);
        Location spot = self.getLocation();
        Kit.repeat(1, 2, GHOST_TICKS / 2 - 1, i -> { // immobile
            if (!ghost || !Kit.alive(self) || Kit.flatDistance(spot, self.getLocation()) < 0.2) return;
            Location back = spot.clone();
            back.setYaw(self.getLocation().getYaw()); back.setPitch(self.getLocation().getPitch());
            self.teleport(back);
        });
        Kit.later(GHOST_TICKS, () -> {
            if (!ghost || !self.isOnline() || Kit.champ(self) != this || !Kit.alive(self)) return;
            LolPlugin.getInstance().getHUDManager().triggerDeath(self, killer);
        });
        Kit.sound(self, Sound.ENTITY_WITHER_SPAWN, 0.6f, 1.6f);
        Kit.msg(self, "💀 Déni de mort : 7 s de sorts gratuits !", NamedTextColor.DARK_PURPLE);
        return true;
    }

    @Override public void onDeath(Player self, Player killer) {
        ghost = false; defile = false;
        freeSpells(false);
    }

    @Override public void onUnitKill(Player self, LivingEntity victim) { restore(self); }
    @Override public void onTakedown(Player self, Player victim, boolean kill) { if (kill) restore(self); }
    private void restore(Player c) {
        int rank = Kit.rank(c, 3);
        if (rank > 0 && !ghost) Kit.resource(c, Kit.at(rank, 10, 20, 30, 40, 50));
    }

    /** Souillure : une impulsion toutes les 0,25 s. */
    @Override public void onTick(Player self) {
        int rank = Kit.rank(self, 3);
        if (ghost) { // la barre de mana sert de compte à rebours
            double left = 1 - (System.currentTimeMillis() - ghostSince) / (GHOST_TICKS * 50.0);
            getResourceSystem().setCurrent(getResourceSystem().getMax() * left);
            if (rank == 0) return;
        } else {
            if (!defile) return;
            if (!getResourceSystem().consume(Kit.at(rank, 30, 42, 54, 66, 78) / 4)) {
                defile = false;
                Kit.msg(self, "Souillure s'éteint : plus de mana", NamedTextColor.GRAY);
                return;
            }
        }
        defileTick(self, rank);
    }
    private void defileTick(Player c, int rank) {
        double dmg = Kit.at(rank, 7.5, 12.5, 17.5, 22.5, 27.5) + 0.05 * getStats().getFinalAP();
        if (pulse++ % 2 == 0) Kit.ring(c.getLocation(), 5.5, Material.PURPLE_STAINED_GLASS, 12);
        Kit.enemies(c, c.getLocation(), 5.5).forEach(e -> Kit.magic(c, e, dmg));
    }

    class AA extends BasicAttackAbility {
        AA() { super("karthus", Material.PURPLE_DYE, 5.8, DamageType.MAGICAL); }
    }

    /** Sort de Karthus, gratuit pendant Déni de mort. */
    abstract class Spell extends BaseAbility {
        Spell(String id, String name, Material icon, AbilitySlot slot, double[] cd, double range, double radius) {
            super(id, name, icon, slot, cd, range, radius, DamageType.MAGICAL);
        }
        void free(boolean on) { if (on) overrideCost(0); else clearCostOverride(); }
    }

    class Q extends Spell {
        Q() {
            super("q_karthus", "Dévastation", Material.END_CRYSTAL, AbilitySlot.Q, new double[]{1, 1, 1, 1, 1}, 8.75, 1.6);
            resourceCosts = new double[]{20, 25, 30, 35, 40};
            previewCircle(8.75, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 59, 78, 97, 116) + 0.35 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.blast(c, Kit.ground(c, 8.75), 1.6, 15, Material.PURPLE_STAINED_GLASS, l -> {
                l.forEach(e -> Kit.magic(c, e, l.size() == 1 ? dmg * 2 : dmg));
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.4f, 1.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Explosion retardée : %.0f dégâts magiques, doublés (%.0f) si un seul ennemi est touché.", dmg(s), dmg(s) * 2);
        }
    }

    class W extends Spell {
        W() {
            super("w_karthus", "Mur de douleur", Material.SOUL_LANTERN, AbilitySlot.W, new double[]{15, 15, 15, 15, 15}, 10, 0);
            resourceCost = 70;
            previewCircle(10, 4);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location mid = Kit.ground(c, 10);
            double length = Kit.at(getLevel(), 8, 9, 10, 11, 12), slow = Kit.at(getLevel(), 0.40, 0.50, 0.60, 0.70, 0.80);
            Vector side = Kit.facing(c).rotateAroundY(Math.PI / 2);
            Location from = mid.clone().subtract(side.clone().multiply(length / 2));
            for (double y = 0.3; y < 2.5; y += 0.7) Kit.beam(from.clone().add(0, y, 0), side, length, Material.PURPLE_STAINED_GLASS, 100);
            Kit.sound(c, Sound.BLOCK_PORTAL_TRIGGER, 0.6f, 1.6f);
            Set<UUID> hit = new HashSet<>();
            Kit.repeat(0, 2, 50, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (var e : Kit.inLine(c, from, side, length, 0.4)) {
                    if (!hit.add(e.getUniqueId())) continue;
                    Kit.shredMR(e, 0.25, 100);
                    Kit.slowDecaying(e, slow, 100);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Mur de %.0f blocs pendant 5 s : les ennemis qui le traversent perdent 25%% de résistance magique et sont ralentis de %.0f%% (dégressif, 5 s).",
                    Kit.at(getLevel(), 8, 9, 10, 11, 12), Kit.at(getLevel(), 40, 50, 60, 70, 80));
        }
    }

    class E extends Spell {
        E() {
            super("e_karthus", "Souillure", Material.WITHER_ROSE, AbilitySlot.E, new double[]{0.5, 0.5, 0.5, 0.5, 0.5}, 0, 5.5);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (ghost) { cancelCast(); return; } // reste active jusqu'à la mort
            defile = !defile;
            if (!defile) defileTick(c, getLevel()); // dernière impulsion
            Kit.sound(c, Sound.ENTITY_WITHER_AMBIENT, 0.4f, defile ? 1.6f : 0.9f);
            Kit.msg(c, defile ? "☠ Souillure active" : "Souillure éteinte", NamedTextColor.DARK_PURPLE);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Actif/inactif : %.0f dégâts magiques par seconde autour de Karthus pour %.0f mana par seconde. Passif : chaque ennemi tué rend %.0f mana.",
                    Kit.at(getLevel(), 30, 50, 70, 90, 110) + 0.20 * s.getFinalAP(), Kit.at(getLevel(), 30, 42, 54, 66, 78), Kit.at(getLevel(), 10, 20, 30, 40, 50));
        }
    }

    class R extends Spell {
        R() {
            super("r_karthus", "Requiem", Material.WITHER_SKELETON_SKULL, AbilitySlot.R, new double[]{200, 180, 160}, 0, 0);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 350, 500) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (ghost && System.currentTimeMillis() - ghostSince > 4000) {
                cancelCast(); Kit.msg(c, "Trop tard pour Requiem", NamedTextColor.GRAY); return;
            }
            Kit.disarm(c, 60);
            for (Player p : Kit.allEnemies(c)) {
                Kit.msg(p, "☠ Karthus chante Requiem !", NamedTextColor.RED);
                p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.5f, 0.6f);
            }
            Kit.channel(c, 60, 10, true, i -> Kit.ring(c.getLocation(), 1.5 + i * 0.3, Material.RED_STAINED_GLASS, 10), done -> {
                if (!done) return;
                double dmg = dmg(s);
                for (Player p : Kit.allEnemies(c)) {
                    if (!Kit.alive(p)) continue;
                    Kit.beam(p.getLocation().add(0, 6, 0), new Vector(0, -1, 0), 6, Material.RED_STAINED_GLASS, 10);
                    Kit.magic(c, p, dmg);
                }
                Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Canalise 3 s puis inflige %.0f dégâts magiques à tous les champions ennemis, où qu'ils soient.", dmg(s));
        }
    }
}
