package fr.lolmc.champion.impl.adc;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Ezreal, valeurs du wiki LoL. */
public final class Ezreal extends BaseChampion {

    // Force grandissante
    private int force = 0;
    private long forceUntil = 0;
    private double asApplied = 0;
    // Flux essentiel
    private LivingEntity marked;
    private long markUntil = 0;

    public Ezreal() {
        super("ezreal", "Ezreal", ChampionRole.ADC,
                new ChampionStats(600, 60, 0, 24, 33, 0.625, 0, 325, 5.5, 4));
        getStats().setGrowthStats(102, 3.75, 4.2, 1.1, 0.025, 0.65);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(4, ResourceSystem.ResourceType.MANA, 375, 70, 8.5, 1);
    }

    private void updateForce() {
        if (System.currentTimeMillis() >= forceUntil) force = 0;
        double want = 0.10 * force;
        getStats().addBonusAttackSpeed(want - asApplied);
        asApplied = want;
    }
    private void addForce() {
        updateForce();
        force = Math.min(5, force + 1);
        forceUntil = System.currentTimeMillis() + 6000;
        updateForce();
    }
    @Override public void onTick(Player self) { updateForce(); }
    @Override public void onDeath(Player self, Player killer) { force = 0; updateForce(); marked = null; }

    private boolean isMarked(LivingEntity e) { return e.equals(marked) && System.currentTimeMillis() < markUntil; }
    /** Fait exploser Flux essentiel. {@code spellCost} : coût du sort déclencheur, ou -1 pour une attaque. */
    private void detonate(Player c, LivingEntity e, double spellCost) {
        if (!isMarked(e)) return;
        marked = null;
        Kit.magic(c, e, ((W) getAbility(2)).dmg(getStats()));
        if (spellCost >= 0) Kit.resource(c, 60 + spellCost);
        Kit.impact(e, Material.YELLOW_STAINED_GLASS);
        Kit.sound(c, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1f, 1.4f);
    }

    class AA extends BasicAttackAbility {
        AA() { super("ezreal", Material.BOW, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { detonate(c, t, -1); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_ezreal", "Tir mystique", Material.SPECTRAL_ARROW, AbilitySlot.Q,
                    new double[]{5.5, 5.25, 5, 4.75, 4.5}, 12, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{28, 31, 34, 37, 40};
            previewLine(12, 1.2);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 20, 45, 70, 95, 120) + 1.30 * s.getFinalAD() + 0.40 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), cost = getResourceCost();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1f, 1.6f);
                Kit.shot(c, 12, 0.6, 20, false, Material.SPECTRAL_ARROW, e -> {
                    addForce();
                    detonate(c, e, cost);
                    Kit.phys(c, e, dmg);
                    Kit.onHitEffects(c, e);
                    for (int i = 1; i <= 4; i++) Ezreal.this.getAbility(i).reduceCooldown(c, 1.5);
                }, null);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projectile : %.0f dégâts physiques et effets à l'impact. S'il touche, toutes les recharges baissent de 1,5 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_ezreal", "Flux essentiel", Material.GLOWSTONE_DUST, AbilitySlot.W,
                    new double[]{8, 8, 8, 8, 8}, 12, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewLine(12, 1.6);
        }
        double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 135, 190, 245, 300) + 1.15 * s.getBonusAD() + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Vector dir = c.getEyeLocation().getDirection();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
                // Traverse les sbires : ne colle qu'à un champion ou à un monstre épique
                Kit.shotFrom(c, c.getEyeLocation(), dir, 12, 0.8, 17, false, Material.GLOWSTONE_DUST,
                        e -> Kit.isChampion(e) || Kit.isEpic(e), e -> {
                            addForce();
                            marked = e; markUntil = System.currentTimeMillis() + 4000;
                            Kit.repeat(0, 10, 8, i -> { if (isMarked(e) && Kit.alive(e)) Kit.impact(e, Material.YELLOW_STAINED_GLASS); });
                        }, null);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Marque un champion ou un monstre épique 4 s. La prochaine attaque ou compétence le fait exploser : %.0f dégâts magiques. Une compétence rend 60 mana plus son coût.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ezreal", "Transfert arcanique", Material.ENDER_PEARL, AbilitySlot.E,
                    new double[]{26, 23, 20, 17, 14}, 4.75, 0, DamageType.MAGICAL);
            resourceCost = 70;
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 80, 130, 180, 230, 280) + 0.60 * s.getBonusAD() + 0.75 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), cost = getResourceCost();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.blink(c, 4.75);
                Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.4f);
                LivingEntity best = null;
                double bestD = 1e9;
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 7.5)) {
                    double d = isMarked(e) ? -1 : e.getLocation().distance(c.getLocation());
                    if (d < bestD) { bestD = d; best = e; }
                }
                if (best == null) return;
                LivingEntity e = best;
                Kit.homing(c, e, 20, Material.GLOWSTONE_DUST, () -> {
                    addForce();
                    detonate(c, e, cost);
                    Kit.magic(c, e, dmg);
                    Kit.reveal(c, e, 20);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Téléportation courte, puis un trait frappe l'ennemi le plus proche (la cible marquée d'abord) : %.0f dégâts magiques.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_ezreal", "Arc térébrant", Material.BLAZE_POWDER, AbilitySlot.R,
                    new double[]{120, 105, 90}, 0, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(40, 3.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 350, 600, 850) + 1.10 * s.getBonusAD() + 1.20 * s.getFinalAP(); }
        private double small(ChampionStats s) { return Kit.at(getLevel(), 150, 225, 300) + s.getBonusAD() + 1.10 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), small = small(s), cost = getResourceCost();
            Vector dir = Kit.facing(c);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.4f);
            // Lancer d'une seconde, puis un arc qui traverse les murs et toute la carte
            Kit.channel(c, 20, 5, true, i -> Kit.beam(c.getEyeLocation(), dir, 2 + i, Material.YELLOW_STAINED_GLASS, 5), done -> {
                if (!done) return;
                Location pos = c.getLocation();
                Vector side = new Vector(-dir.getZ(), 0, dir.getX());
                Set<UUID> hit = new HashSet<>();
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1f, 0.7f);
                Kit.repeat(0, 1, 250, i -> {
                    if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld())) return;
                    pos.add(dir);
                    if (i % 2 == 0) Kit.beam(pos.clone().add(side.clone().multiply(-1.9)).add(0, 1, 0), side, 3.4, Material.YELLOW_STAINED_GLASS, 3);
                    for (LivingEntity e : Kit.enemies(c, pos, 4)) {
                        if (Kit.flatDistance(e.getLocation(), pos) > 2.1 || !hit.add(e.getUniqueId())) continue;
                        addForce();
                        detonate(c, e, cost);
                        Kit.magic(c, e, Kit.isChampion(e) || Kit.isEpic(e) ? dmg : small);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 1 s, arc qui traverse toute la carte : %.0f dégâts magiques (%.0f aux sbires et monstres).", dmg(s), small(s));
        }
    }
}
