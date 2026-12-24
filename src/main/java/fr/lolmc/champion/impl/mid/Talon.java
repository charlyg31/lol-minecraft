package fr.lolmc.champion.impl.mid;

import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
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

/** Talon, valeurs du wiki LoL. */
public final class Talon extends BaseChampion {

    // Passif Saignée fatale : 3 blessures puis une attaque de base font saigner
    private final Stacks wounds = new Stacks(3, 6000);
    private final Map<UUID, Long> bleeding = new HashMap<>();

    private double qRange = 0;          // portée ajoutée après un bond
    private long qRangeUntil, leapUntil;

    // R : lames au sol, en attente de revenir
    private final List<Location> blades = new ArrayList<>();
    private boolean shadow = false;
    private final List<Fx.Model> planted = new ArrayList<>(); // lames affichées, plantées en anneau

    /** Lame de Talon : pointe vers l'avant. */
    private static final List<Fx.Part> BLADE = List.of(new Fx.Part(Material.IRON_BLOCK, 0, 0, 0.3, 0.22, 0.06, 1), new Fx.Part(Material.POLISHED_BLACKSTONE, 0, 0, -0.35, 0.4, 0.1, 0.14));
    private void clearPlanted() { planted.forEach(Fx.Model::remove); planted.clear(); }
    private long shadowAt;

    public Talon() {
        super("talon", "Talon", ChampionRole.MID,
                new ChampionStats(658, 68, 0, 30, 36, 0.625, 0, 335, 1.25, 8.5));
        getStats().setGrowthStats(109, 3.1, 4.7, 2.05, 0.029, 0.75);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 400, 37, 7.6, 0.8);
    }

    private void wound(LivingEntity t) {
        if (!Kit.alive(t) || !Kit.isChampion(t) && !Kit.isMonster(t)) return;
        if (bleeding.getOrDefault(t.getUniqueId(), 0L) > System.currentTimeMillis()) return;
        if (wounds.add(t) == 3) { Fx.cut(t, Material.RED_STAINED_GLASS, 2); Fx.icon(t, Material.REDSTONE, 40); } // prête à saigner
    }

    private void setQRange(double v) { setAutoAttackRange(getAutoAttackRange() + v - qRange); qRange = v; }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (qRange > 0 && now > qRangeUntil) setQRange(0);
        if (shadow && now > leapUntil && (now - shadowAt >= 2500 || !Stealth.is(self))) converge(self, null);
    }
    @Override public void onDeath(Player self, Player killer) {
        setQRange(0);
        if (shadow) { shadow = false; blades.clear(); clearPlanted(); ((R) getAbility(4)).finish(self); }
    }

    /** Les lames d'Assaut ténébreux reviennent vers la cible, ou vers Talon. */
    private void converge(Player c, LivingEntity target) {
        if (!shadow) return;
        shadow = false;
        List<Location> from = new ArrayList<>(blades);
        blades.clear();
        R r = (R) getAbility(4);
        double dmg = r.dmg(getStats());
        Stealth.end(c);
        r.finish(c);
        int wait = (int) Math.max(1, (800 - (System.currentTimeMillis() - shadowAt)) / 50);
        Kit.later(wait, () -> {
            clearPlanted();
            if (!c.isOnline() || !Kit.hasChampion(c)) return;
            Location dest = (Kit.alive(target) ? target : c).getLocation().add(0, 1, 0);
            Set<UUID> hit = new HashSet<>();
            for (Location b : from) {
                if (!b.getWorld().equals(dest.getWorld())) continue;
                Vector v = dest.toVector().subtract(b.toVector());
                Kit.shotFrom(c, b, v, v.length() + 0.5, 0.9, 40, true, Material.IRON_SWORD, null, e -> {
                    if (hit.add(e.getUniqueId())) { Kit.phys(c, e, dmg); wound(e); }
                }, null);
            }
            Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 1.2f);
        });
    }

    class AA extends BasicAttackAbility {
        AA() { super("talon", Material.IRON_SWORD, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            setQRange(0);
            if (wounds.isMax(t)) {
                wounds.consume(t);
                bleeding.put(t.getUniqueId(), System.currentTimeMillis() + 2000);
                Kit.dot(c, t, Kit.byLevel(c, 80, 280) + 2.10 * s.getBonusAD(), 8, 5, DmgType.PHYSICAL);
                Fx.cut(t, Material.RED_CONCRETE, 3);
                Fx.scatter(t.getLocation(), 1.3, Material.REDSTONE_BLOCK, 8);
                Kit.repeat(10, 10, 3, i -> { if (Kit.alive(t)) Kit.impact(t, Material.REDSTONE_BLOCK); }); // saigne 2 s
                Kit.msg(c, "🩸 Saignée fatale !", NamedTextColor.RED);
            } else if (wounds.get(t) > 0) wounds.add(t.getUniqueId(), 0); // durée prolongée
            converge(c, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_talon", "Diplomatie noxienne", Material.NETHERITE_SWORD, AbilitySlot.Q,
                    new double[]{8, 7.5, 7, 6.5, 6}, 5.75, 0, DamageType.PHYSICAL);
            resourceCost = 40;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 85, 105, 125, 145) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 6.4);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible à portée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            leapUntil = System.currentTimeMillis() + 1000;
            if (c.getLocation().distance(target.getLocation()) <= 3) { // au contact : coup critique
                LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
                Kit.later(4, () -> { if (Kit.alive(c) && Kit.alive(target)) Fx.slash(c, 2.8, 130, Material.LIGHT_GRAY_STAINED_GLASS); strike(c, target, dmg * 1.5); });
                return;
            }
            if (Kit.immobilized(c)) { cancelCast(); leapUntil = 0; return; }
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 1.4f);
            Fx.trail(c, Material.GRAY_STAINED_GLASS, 8);
            Kit.dashTo(c, target, 14, () -> {
                strike(c, target, dmg);
                setQRange(0.75); qRangeUntil = System.currentTimeMillis() + 1000;
            });
        }
        private void strike(Player c, LivingEntity t, double dmg) {
            leapUntil = 0;
            if (!Kit.alive(c) || !Kit.alive(t) || !Kit.isEnemy(c, t)) return;
            Kit.phys(c, t, dmg);
            Fx.thrust(c.getLocation().add(0, 1.1, 0), Kit.toward(c.getLocation(), t.getLocation()), 2.2, 0.3, Material.IRON_BLOCK);
            Fx.cut(t, Material.RED_STAINED_GLASS, 2);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.8f);
            if (!Kit.alive(t) || Kit.hp(t) <= 0) { // cible tuée
                Kit.heal(c, c, Kit.byLevel(c, 9, 55));
                reduceCooldown(c, getRemainingCooldown(c) * 0.5);
            } else wound(t);
            converge(c, t);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur la cible : %.0f dégâts physiques. Au contact, coup critique à %.0f. Tuer la cible soigne Talon et rend 50%% de la recharge.",
                    dmg(s), dmg(s) * 1.5);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_talon", "Ratissage", Material.IRON_NUGGET, AbilitySlot.W,
                    new double[]{9, 8.5, 8, 7.5, 7}, 9, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(9, 3);
        }
        private double out(ChampionStats s) { return Kit.at(getLevel(), 50, 60, 70, 80, 90) + 0.40 * s.getBonusAD(); }
        private double back(ChampionStats s) { return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.90 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double out = out(s), back = back(s), slow = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            Set<UUID> first = new HashSet<>(), second = new HashSet<>();
            for (int a = -11; a <= 11; a += 11)
                Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection().rotateAroundY(Math.toRadians(a)), 9, 0.75, 25.7, true,
                        Material.IRON_SWORD, null, e -> {
                    if (first.add(e.getUniqueId())) { Kit.phys(c, e, out); wound(e); }
                }, (l, end) -> {
                    // La lame tourne sur place 0,7 s avant de revenir
                    Fx.Model hover = Fx.model(end, 0, 1.2, 16, BLADE);
                    Kit.repeat(1, 2, 7, i -> hover.pose((i + 1) * 60, 0, 1.2, 2));
                    Kit.later(14, () -> {
                    hover.remove();
                    if (!c.isOnline() || !Kit.hasChampion(c) || !end.getWorld().equals(c.getWorld())) return;
                    Vector v = c.getEyeLocation().toVector().subtract(end.toVector());
                    Kit.shotFrom(c, end, v, Math.min(50, v.length()), 0.75, 30, true, Material.IRON_SWORD, null, e -> {
                        if (!second.add(e.getUniqueId())) return;
                        Kit.phys(c, e, back); Kit.slow(e, slow, 20); wound(e);
                    }, null);
                    });
                });
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Trois lames : %.0f dégâts physiques à l'aller, %.0f au retour avec un ralentissement de %.0f%% (1 s).",
                    out(s), back(s), Kit.at(getLevel(), 40, 45, 50, 55, 60));
        }
    }

    class E extends BaseAbility {
        private final Map<Location, Long> used = new HashMap<>(); // murs déjà franchis → fin du blocage
        E() {
            super("e_talon", "Voie de l'assassin", Material.FEATHER, AbilitySlot.E,
                    new double[]{2, 2, 2, 2, 2}, 8, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location from = c.getLocation(), wall = null, dest = null;
            Vector dir = Kit.facing(c);
            for (double x = 0.5; x <= 11; x += 0.5) {
                Location l = from.clone().add(dir.clone().multiply(x));
                if (!Kit.free(l.clone().add(0, 1, 0))) { if (wall == null) wall = l; continue; }
                if (wall == null) { if (x > 3) break; continue; } // le mur doit être tout proche
                for (int y = 1; y >= -2 && dest == null; y--) {
                    Location p = l.clone().add(0, y, 0);
                    if (Kit.free(p) && p.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) dest = p;
                }
                if (dest != null) break;
            }
            if (dest == null || Kit.immobilized(c)) { cancelCast(); Kit.msg(c, "Aucun mur à franchir", NamedTextColor.GRAY); return; }
            long now = System.currentTimeMillis();
            used.values().removeIf(v -> v < now);
            for (var u : used.entrySet()) {
                if (!u.getKey().getWorld().equals(c.getWorld())) continue;
                if (u.getKey().distance(wall) > 4 && u.getKey().distance(dest) > 4) continue;
                cancelCast();
                Kit.msg(c, "Mur déjà franchi (" + (u.getValue() - now) / 1000 + " s)", NamedTextColor.GRAY);
                return;
            }
            used.put(wall, now + (long) (1000 * Kit.at(getLevel(), 160, 135, 110, 85, 60)));
            // Rester invisible : franchir un mur n'interrompt pas Assaut ténébreux
            if (!shadow) Fx.scatter(from, 1.2, Material.LIGHT_GRAY_STAINED_GLASS, 8); // rien de visible pendant l'ultime
            if (shadow) Stealth.invisible(c, (int) Math.max(1, (2500 - (now - shadowAt)) / 50));
            Location end = dest;
            Vector path = end.toVector().subtract(from.toVector());
            int n = Math.max(8, (int) (path.length() * 1.6));
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_NODAMAGE, 1f, 1.5f);
            Kit.repeat(0, 1, n, i -> {
                if (!Kit.alive(c)) return;
                if (i == n - 1) { Kit.blinkTo(c, end); c.setFallDistance(0); return; }
                double p = (i + 1) / (double) n;
                Location l = from.clone().add(path.clone().multiply(p)).add(0, Math.sin(Math.PI * p) * 3, 0);
                l.setYaw(c.getLocation().getYaw()); l.setPitch(c.getLocation().getPitch());
                c.teleport(l);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Saute par-dessus le mur devant Talon. Le même mur ne peut être refranchi pendant %.0f s.",
                    Kit.at(getLevel(), 160, 135, 110, 85, 60));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_talon", "Assaut ténébreux", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{100, 80, 60}, 0, 5.5, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 90, 135, 180) + s.getBonusAD(); }
        /** Fin de l'ultime : la recharge part. */
        void finish(Player c) { clearCostOverride(); triggerCooldown(c, getStats()); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (shadow) {
                if (System.currentTimeMillis() - shadowAt < 1000) {
                    cancelCast();
                    Stealth.invisible(c, (int) Math.max(1, (2500 - (System.currentTimeMillis() - shadowAt)) / 50));
                    return;
                }
                converge(c, null);
                return;
            }
            double dmg = dmg(s);
            shadow = true; shadowAt = System.currentTimeMillis();
            overrideCost(0);
            blades.clear();
            Location center = c.getLocation().add(0, 1, 0);
            Set<UUID> hit = new HashSet<>();
            for (int i = 0; i < 12; i++) {
                Vector dir = new Vector(1, 0, 0).rotateAroundY(Math.PI * i / 6);
                Location end = center.clone().add(dir.clone().multiply(5.5));
                blades.add(end);
                Kit.shotFrom(c, center, dir, 5.5, 0.9, 24, true, Material.IRON_SWORD, null, e -> {
                    if (hit.add(e.getUniqueId())) { Kit.phys(c, e, dmg); wound(e); }
                }, null);
            }
            // Les lames se plantent au bout de leur course et y restent jusqu'à leur retour
            clearPlanted();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                for (int i = 0; i < 12; i++) {
                    Location end = center.clone().add(new Vector(1, 0, 0).rotateAroundY(Math.PI * i / 6).multiply(5.5)).subtract(0, 0.5, 0);
                    Fx.Model b = Fx.model(end, end.getYaw(), 1.2, 70, BLADE);
                    b.pose(end.clone().setDirection(new Vector(1, 0, 0).rotateAroundY(Math.PI * i / 6)).getYaw(), 65, 1.2, 2);
                    planted.add(b);
                }
            });
            Fx.wave(c.getLocation(), 5.5, Material.LIGHT_GRAY_STAINED_GLASS, 10);
            Kit.ring(c.getLocation(), 5.5, Material.GRAY_STAINED_GLASS, 50);
            Stealth.invisible(c, 50);
            Kit.speed(c, Kit.at(getLevel(), 0.40, 0.55, 0.70), 50);
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Anneau de lames : %.0f dégâts physiques, puis invisible 2,5 s et +%.0f%% de vitesse. À la fin, à la relance ou en attaquant, "
                    + "les lames reviennent et infligent les mêmes dégâts.", dmg(s), Kit.at(getLevel(), 40, 55, 70));
        }
    }
}
