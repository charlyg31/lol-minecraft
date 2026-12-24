package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Ryze, valeurs du wiki LoL. */
public final class Ryze extends BaseChampion {

    private double bonusMax = 0;                // mana max du passif
    private final Stacks flux = new Stacks(1, 4000);
    private int runes = 0;
    private long runesUntil = 0;

    private final Map<UUID, List<Display>> fluxMarks = new HashMap<>(); // œil au-dessus des cibles marquées
    private final List<Display> runeMarks = new ArrayList<>();

    /** Sphère runique : cœur lumineux dans deux cubes de verre croisés. */
    private static final List<Fx.Part> ORB = List.of(
            new Fx.Part(Material.SEA_LANTERN, 0, 0, 0, 0.4, 0.4, 0.4), new Fx.Part(Material.BLUE_STAINED_GLASS, 0, 0, 0, 0.75, 0.75, 0.75, 0.78),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, -0.7, 0.45, 0.45, 0.8), new Fx.Part(Material.BLUE_STAINED_GLASS, 0, 0, -1.4, 0.25, 0.25, 0.8));
    /** Prison : quatre barreaux runiques et deux cercles. */
    private static final List<Fx.Part> CAGE = List.of(
            new Fx.Part(Material.LAPIS_BLOCK, 0.7, 1.1, 0.7, 0.14, 2.2, 0.14), new Fx.Part(Material.LAPIS_BLOCK, -0.7, 1.1, 0.7, 0.14, 2.2, 0.14),
            new Fx.Part(Material.LAPIS_BLOCK, 0.7, 1.1, -0.7, 0.14, 2.2, 0.14), new Fx.Part(Material.LAPIS_BLOCK, -0.7, 1.1, -0.7, 0.14, 2.2, 0.14),
            new Fx.Part(Material.BLUE_STAINED_GLASS, 0, 1.1, 0, 1.5, 0.12, 1.5), new Fx.Part(Material.SEA_LANTERN, 0, 2.3, 0, 0.35, 0.35, 0.35, 0.78),
            new Fx.Part(Material.BLUE_STAINED_GLASS, 0, 0.1, 0, 1.7, 0.12, 1.7), new Fx.Part(Material.BLUE_STAINED_GLASS, 0, 2.2, 0, 1.7, 0.12, 1.7));
    /** Portail : quatre stèles et un disque flottant. */
    private static List<Fx.Part> gate(Material glass) {
        return List.of(new Fx.Part(Material.LAPIS_BLOCK, 0, 1.1, 4.4, 0.6, 2.2, 0.3), new Fx.Part(Material.LAPIS_BLOCK, 0, 1.1, -4.4, 0.6, 2.2, 0.3),
                new Fx.Part(Material.LAPIS_BLOCK, 4.4, 1.1, 0, 0.3, 2.2, 0.6), new Fx.Part(Material.LAPIS_BLOCK, -4.4, 1.1, 0, 0.3, 2.2, 0.6),
                new Fx.Part(Material.SEA_LANTERN, 0, 2.5, 4.4, 0.35, 0.35, 0.35, 0.78), new Fx.Part(Material.SEA_LANTERN, 0, 2.5, -4.4, 0.35, 0.35, 0.35, 0.78),
                new Fx.Part(Material.SEA_LANTERN, 4.4, 2.5, 0, 0.35, 0.35, 0.35, 0.78), new Fx.Part(Material.SEA_LANTERN, -4.4, 2.5, 0, 0.35, 0.35, 0.35, 0.78),
                new Fx.Part(glass, 0, 0.05, 0, 6.4, 0.03, 6.4), new Fx.Part(glass, 0, 0.09, 0, 3.2, 0.03, 3.2));
    }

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

    private void mark(LivingEntity e) {
        flux.add(e);
        unmark(e);
        fluxMarks.put(e.getUniqueId(), Fx.itemOn(e, Material.ENDER_EYE, 2.6, 0.7, 80));
    }
    private boolean consume(LivingEntity e) { unmark(e); return flux.consume(e) > 0; }
    private void unmark(LivingEntity e) { var l = fluxMarks.remove(e.getUniqueId()); if (l != null) Fx.clear(l); }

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

    @Override public void onDeath(Player c, Player killer) { runes = 0; Fx.clear(runeMarks); }

    @Override public void onAbilityCast(Player c, int slot) {
        if (slot != 2 && slot != 3) return;
        getAbility(1).resetCooldown(c);
        if (Kit.rank(c, 1) == 0) return;
        runes = Math.min(2, runes + 1);
        runesUntil = System.currentTimeMillis() + 4000;
        Kit.msg(c, "🔷 Runes : " + runes + "/2", NamedTextColor.AQUA);
        Fx.clear(runeMarks);
        for (int i = 0; i < runes; i++) runeMarks.addAll(Fx.itemOn(c, Material.LAPIS_LAZULI, 2.5 + 0.55 * i, 0.55, 80));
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
                Kit.speed(c, Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50), 40);
                Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, 40);
            }
            runes = 0; // toutes les runes sont déchargées
            Fx.clear(runeMarks);
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 1.4f);
            Fx.Model orb = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 17, 10, ORB);
            Kit.shot(c, 10, 0.55, 17, false, null, e -> {
                boolean marked = consume(e);
                Location at = e.getLocation().clone();
                Kit.magic(c, e, marked ? dmg * bonus : dmg);
                Fx.scatter(at.clone().add(0, 0.8, 0), 1.2, Material.LAPIS_BLOCK, 8);
                if (!marked) return;
                Fx.sphere(at.clone().add(0, 1, 0), 0.9, Material.PURPLE_STAINED_GLASS, 9);
                for (LivingEntity o : Kit.enemies(c, at, 4)) { // rebondit sur les ennemis marqués proches
                    if (o.equals(e) || !consume(o)) continue;
                    Vector v = o.getLocation().toVector().subtract(at.toVector());
                    if (v.lengthSquared() > 0.5) Fx.beam(at.clone().add(0, 1, 0), v, v.length(), 0.35, Material.SEA_LANTERN, Material.BLUE_STAINED_GLASS, 8);
                    Kit.magic(c, o, dmg * bonus);
                }
            }, (hit, end) -> orb.remove());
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
            boolean marked = consume(e);
            Fx.beam(c.getEyeLocation().subtract(0, 0.4, 0), e.getLocation().add(0, 1, 0).toVector().subtract(c.getEyeLocation().subtract(0, 0.4, 0).toVector()),
                    c.getLocation().distance(e.getLocation()), 0.2, Material.BLUE_STAINED_GLASS, null, 6);
            if (marked) Kit.root(e, 30); else Kit.slow(e, 0.50, 30);
            if (!Kit.alive(e)) return;
            if (marked) cage(e); // immobilisée : prison fermée ; ralentie : simple cercle de runes
            else Fx.ringOn(e, 0.9, Material.BLUE_STAINED_GLASS, 30);
            Kit.sound(c, Sound.BLOCK_CHAIN_PLACE, 1f, 0.8f);
        }
        private void cage(LivingEntity e) {
            Fx.Model m = Fx.model(e.getLocation(), 0, 0.2, 31, CAGE);
            Kit.repeat(0, 2, 15, i -> {
                if (!Kit.alive(e)) { m.remove(); return; }
                m.move(e.getLocation());
                m.pose(i * 8, 0, 1, 2);
            });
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
                mark(e);
                Fx.wave(at, radius, Material.PURPLE_STAINED_GLASS, 9);
                Fx.scatter(at.clone().add(0, 0.8, 0), 1, Material.PURPUR_BLOCK, 6);
                for (LivingEntity o : Kit.enemies(c, at, radius)) // le Flux se propage à 15 blocs/s
                    if (!o.equals(e)) Kit.homingFrom(c, at.clone().add(0, 1, 0), o, 15, Material.ENDER_PEARL, () -> mark(o));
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
            Fx.Model in = Fx.model(from, 0, 0.1, 42, gate(Material.BLUE_STAINED_GLASS)), out = Fx.model(to, 0, 0.1, 42, gate(Material.PURPLE_STAINED_GLASS));
            Kit.later(1, () -> { in.pose(20, 0, 1, 9); out.pose(-20, 0, 1, 9); });
            Kit.channel(c, 40, 10, false, i -> {
                if (i > 0) { in.pose(20 + 40 * i, 0, 1, 10); out.pose(-20 - 40 * i, 0, 1, 10); }
                Kit.ring(from, 4.65, Material.BLUE_STAINED_GLASS, 11);
                Kit.ring(to, 4.65, Material.PURPLE_STAINED_GLASS, 11);
            }, done -> {
                in.remove(); out.remove();
                if (!done) return;
                Fx.wave(from, 4.65, Material.BLUE_STAINED_GLASS, 10);
                Fx.wave(to, 4.65, Material.PURPLE_STAINED_GLASS, 10);
                Fx.pillar(to, 2.5, 10, Material.PURPLE_STAINED_GLASS, 15);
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
