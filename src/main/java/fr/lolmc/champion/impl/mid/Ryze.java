package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.champion.kit.Stacks;
import org.bukkit.Location;
import org.bukkit.util.Vector;

/** Ryze, valeurs du wiki LoL. */
public final class Ryze extends BaseChampion {

    private double bonusMax = 0;                // mana max du passif
    private final Stacks flux = new Stacks(1, 4000);
    private int runes = 0;
    private long runesUntil = 0;

    public Ryze() {
        super("ryze", "Ryze", ChampionRole.MID,
                new ChampionStats(620, 55, 0, 22, 32, 0.658, 0, 340, 5.5, 8));
        getStats().setGrowthStats(124, 3, 4.7, 1.3, 0.0211, 0.8);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 300, 70, 8, 1);
    }

    /** Mana bonus (objets et passif), sans la base ni la croissance. */
    private double bonusMana(ChampionStats s) {
        ResourceSystem r = getResourceSystem();
        return r == null ? 0 : Math.max(0, r.getMax() - 300 - s.growthAt(70));
    }
    private double fluxBonus() { return Kit.at(getLevelSystem().getAbilityRank(4) + 1, 0.10, 0.40, 0.70, 1.0); }

    @Override public void onTick(Player c) {
        // Passif Maîtrise des arcanes : +10 % de mana max par tranche de 100 AP
        ResourceSystem r = getResourceSystem();
        double want = (r.getMax() - bonusMax) * 0.10 * getStats().getFinalAP() / 100;
        if (Math.abs(want - bonusMax) > 0.5) { r.addMaxResource(want - bonusMax); bonusMax = want; }
        if (runes > 0 && System.currentTimeMillis() > runesUntil) runes = 0;
    }

    @Override public void onDeath(Player c, Player killer) { runes = 0; }

    @Override public void onAbilityCast(Player c, int slot) {
        if (slot != 2 && slot != 3) return;
        getAbility(1).resetCooldown(c);
        if (Kit.rank(c, 1) == 0) return;
        runes = Math.min(2, runes + 1);
        runesUntil = System.currentTimeMillis() + 4000;
        Kit.msg(c, "🔷 Runes : " + runes + "/2", NamedTextColor.AQUA);
        refreshSlot(c, 1);
    }

    class AA extends BasicAttackAbility {
        AA() { super("ryze", Material.LAPIS_LAZULI, 6.8, DamageType.MAGICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_ryze", "Court-circuit", Material.LAPIS_BLOCK, AbilitySlot.Q,
                    new double[]{5, 5, 5, 5, 5}, 10, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 38, 36, 34, 32};
            previewLine(10, 1.1);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 75, 95, 115, 135, 155) + 0.60 * s.getFinalAP() + 0.02 * bonusMana(s);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), bonus = 1 + fluxBonus();
            if (runes >= 2) {
                runes = 0;
                Kit.speed(c, Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50), 40);
            }
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 1.4f);
            Kit.shot(c, 10, 0.55, 17, false, Material.LAPIS_BLOCK, e -> {
                boolean marked = flux.consume(e) > 0;
                Location at = e.getLocation().clone();
                Kit.magic(c, e, marked ? dmg * bonus : dmg);
                if (!marked) return;
                for (LivingEntity o : Kit.enemies(c, at, 4)) { // rebondit sur les ennemis marqués proches
                    if (o.equals(e) || flux.consume(o) == 0) continue;
                    Vector v = o.getLocation().toVector().subtract(at.toVector());
                    if (v.lengthSquared() > 0.5) Kit.beam(at.clone().add(0, 1, 0), v, v.length(), Material.BLUE_STAINED_GLASS, 6);
                    Kit.magic(c, o, dmg * bonus);
                }
            }, null);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Décharge : %.0f dégâts magiques, %.0f sur une cible marquée par le Flux (et rebond sur les marquées proches). "
                    + "Les autres sorts de base réinitialisent la recharge.", dmg(s), dmg(s) * (1 + fluxBonus()));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_ryze", "Prison runique", Material.IRON_BARS, AbilitySlot.W,
                    new double[]{11, 10.5, 10, 9.5, 9}, 5.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.70 * s.getFinalAP() + 0.03 * bonusMana(s);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 6.15);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            Kit.magic(c, e, dmg(s));
            if (flux.consume(e) > 0) Kit.root(e, 30); else Kit.slow(e, 0.50, 30);
            Kit.ring(e.getLocation(), 1, Material.BLUE_STAINED_GLASS, 30);
            Kit.sound(c, Sound.BLOCK_CHAIN_PLACE, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts magiques et ralentit de 50%% pendant 1,5 s ; immobilise une cible marquée par le Flux.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ryze", "Flux envoûtant", Material.ENDER_EYE, AbilitySlot.E,
                    new double[]{3.5, 3.25, 3, 2.75, 2.5}, 5.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 50, 60, 70, 80};
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.60 * s.getFinalAP() + 0.02 * bonusMana(s);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 6.15);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Kit.sound(c, Sound.ENTITY_ENDER_EYE_LAUNCH, 1f, 1.2f);
            Kit.homing(c, e, 40, Material.ENDER_PEARL, () -> {
                double radius = flux.get(e) > 0 ? 5 : 3.5; // se propage plus loin depuis une cible déjà marquée
                Location at = e.getLocation().clone();
                Kit.magic(c, e, dmg);
                flux.add(e);
                Kit.impact(e, Material.PURPLE_STAINED_GLASS);
                for (LivingEntity o : Kit.enemies(c, at, radius)) {
                    flux.add(o);
                    if (!o.equals(e)) Kit.impact(o, Material.PURPLE_STAINED_GLASS);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts magiques et marque de Flux 4 s sur la cible et les ennemis proches.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_ryze", "Portail transdimensionnel", Material.END_PORTAL_FRAME, AbilitySlot.R,
                    new double[]{180, 160, 140}, 30, 4.65, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(30, 4.65);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location from = c.getLocation().clone(), to = Kit.ground(c, 30);
            if (Kit.flatDistance(from, to) < 10) {
                cancelCast(); Kit.msg(c, "Vise un point à 10 blocs au moins", NamedTextColor.GRAY); return;
            }
            Kit.sound(c, Sound.BLOCK_PORTAL_TRIGGER, 0.6f, 1.5f);
            Kit.channel(c, 40, 10, false, i -> {
                Kit.ring(from, 4.65, Material.BLUE_STAINED_GLASS, 11);
                Kit.ring(to, 4.65, Material.PURPLE_STAINED_GLASS, 11);
            }, done -> {
                if (!done) return;
                for (Player a : Kit.allies(c, from, 4.65, true)) {
                    Location dest = to.clone().add(a.getLocation().toVector().subtract(from.toVector()).setY(0)); // positions relatives gardées
                    if (!Kit.blinkTo(a, dest) && !Kit.blinkTo(a, to)) continue;
                    Kit.untargetable(a, 15);
                    Kit.root(a, 15); Kit.silence(a, 15); Kit.disarm(a, 15);
                }
                to.getWorld().playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : Court-circuit inflige +%.0f%% de dégâts aux cibles marquées. Actif : après 2 s, "
                    + "téléporte Ryze et les alliés dans le cercle jusqu'à 30 blocs.", Kit.at(getLevel(), 40, 70, 100));
        }
    }
}
