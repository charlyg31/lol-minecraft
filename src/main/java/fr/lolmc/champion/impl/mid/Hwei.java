package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.item.ItemEffects;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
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

/** Hwei : trois sujets (Q, W, E) qui ouvrent chacun trois sorts, valeurs du wiki LoL. */
public final class Hwei extends BaseChampion {

    // Coût et recharge du sujet, payés au lancer du sort choisi
    private static final double[][] CD = {{10, 9, 8, 7, 6}, {18, 17.5, 17, 16.5, 16}, {12, 11.5, 11, 10.5, 10}};
    private static final double[][] COST = {{80, 90, 100, 110, 120}, {90, 95, 100, 105, 110}, {50, 55, 60, 65, 70}};
    private static final BaseAbility.AbilitySlot[] SLOTS = {null, BaseAbility.AbilitySlot.Q, BaseAbility.AbilitySlot.W, BaseAbility.AbilitySlot.E};

    private final BaseAbility[] base = {null, getAbility(1), getAbility(2), getAbility(3), getAbility(4)};
    private final BaseAbility[][] palettes = new BaseAbility[4][];
    private int mood = 0; // 0 : aucun sujet choisi

    // Passif Signature du Visionnaire : un deuxième sort sur une cible marquée la fait exploser
    private record Mark(int cast, long until) {}
    private final Map<UUID, Mark> marks = new HashMap<>();
    private final Map<UUID, Integer> consumedBy = new HashMap<>();
    private int casts = 0;
    // Lueurs vibrantes : 3 prochains coups renforcés
    private int lights = 0, lastLightCast = -1;
    private long lightsUntil = 0;
    private double lightDmg = 0, lightMana = 0;

    public Hwei() {
        super("hwei", "Hwei", ChampionRole.MID,
                new ChampionStats(580, 54, 0, 21, 30, 0.69, 0, 330, 5.5, 5.5));
        getStats().setGrowthStats(109, 3.3, 4.7, 1.3, 0.025, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA());
        setAbility(1, new Mood(1, "q_hwei", "Sujet : Désastres", Material.RED_DYE,
                "Q Feu dévastateur, W Éclair tranchant, E Fissure en fusion"));
        setAbility(2, new Mood(2, "w_hwei", "Sujet : Sérénités", Material.LIME_DYE,
                "Q Courant fugace, W Bassin de réflexion, E Lueurs vibrantes"));
        setAbility(3, new Mood(3, "e_hwei", "Sujet : Tourments", Material.PURPLE_DYE,
                "Q Visage sinistre, W Regard des abysses, E Mâchoire broyeuse"));
        setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 480, 30, 7.5, 0.75);
    }

    // ── Dégâts et passif ──

    private void hit(Player c, LivingEntity t, double dmg, int cast) {
        dmg += light(c, t, cast);
        Kit.magic(c, t, dmg);
        long now = System.currentTimeMillis();
        UUID id = t.getUniqueId();
        Mark m = marks.get(id);
        if (m != null && m.until() >= now && m.cast() != cast) {
            marks.remove(id);
            consumedBy.put(id, cast);
            Location at = t.getLocation();
            Kit.blast(c, at, 2.85, 17, Material.MAGENTA_STAINED_GLASS, list -> {
                for (var e : list) Kit.magic(c, e, Kit.byLevel(c, 40, 285) + 0.35 * getStats().getFinalAP());
            });
        } else if (consumedBy.getOrDefault(id, -1) != cast) marks.put(id, new Mark(cast, now + 4000));
    }
    /** Dégâts bonus des Lueurs vibrantes (une charge par sort ou par attaque). */
    private double light(Player c, LivingEntity t, int cast) {
        if (lights <= 0 || cast == lastLightCast || System.currentTimeMillis() > lightsUntil) return 0;
        lights--; lastLightCast = cast;
        Kit.resource(c, lightMana);
        Kit.impact(t, Material.YELLOW_STAINED_GLASS);
        return Kit.isChampion(t) ? lightDmg : lightDmg / 2;
    }

    // ── Sujets ──

    private void enterMood(Player c, int m) {
        if (palettes[m] == null) palettes[m] = switch (m) {
            case 1 -> new BaseAbility[]{new QQ(), new QW(), new QE(), new Wash()};
            case 2 -> new BaseAbility[]{new WQ(), new WW(), new WE(), new Wash()};
            default -> new BaseAbility[]{new EQ(), new EW(), new EE(), new Wash()};
        };
        mood = m;
        for (int i = 1; i <= 4; i++) {
            palettes[m][i - 1].setLevel(1);
            setAbility(i, palettes[m][i - 1]);
            refreshSlot(c, i);
        }
        Kit.sound(c, Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.2f);
    }
    private void leaveMood(Player c) {
        mood = 0;
        for (int i = 1; i <= 4; i++) {
            base[i].setLevel(getLevelSystem().getAbilityRank(i));
            setAbility(i, base[i]);
            refreshSlot(c, i);
        }
    }
    @Override public void onDeath(Player self, Player killer) { if (mood != 0) leaveMood(self); lights = 0; }

    /** Sujet ouvert : les sorts dépendent du rang du sujet, pas de celui de l'emplacement. */
    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (mood == 0 || slot < 1 || slot > 4) { super.tryUseAbility(c, slot, target); return; }
        if (slot == 4) { leaveMood(c); return; }
        var plugin = LolPlugin.getInstance();
        if (!plugin.getCCManager().canCastAbility(c.getUniqueId())) { Kit.msg(c, "Action impossible", NamedTextColor.YELLOW); return; }
        BaseAbility a = getAbility(slot);
        a.setLevel(1);
        double cost = a.getResourceCost();
        if (!getResourceSystem().consume(cost)) { Kit.msg(c, "❌ Pas assez de mana", NamedTextColor.RED); return; }
        Stealth.onAction(c);
        a.consumeCancelled(); a.consumeDeferred();
        a.cast(c, getStats(), target);
        a.consumeDeferred();
        if (a.consumeCancelled()) { getResourceSystem().addCurrent(cost); return; }
        fr.lolmc.instance.InstanceHelper.baseManager(c).onAction(c);
        if (plugin.getBushManager() != null) plugin.getBushManager().revealOnAttack(c);
        if (plugin.getPassiveManager() != null) plugin.getPassiveManager().onAbilityCast(c, slot);
        ItemEffects.onCast(c, slot, cost);
    }

    class Mood extends BaseAbility {
        private final int index;
        private final String list;
        Mood(int index, String id, String name, Material icon, String list) {
            super(id, name, icon, SLOTS[index], CD[index - 1], 0, 0, DamageType.MAGICAL);
            this.index = index; this.list = list;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) { deferCooldown(); enterMood(c, index); }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ouvre une palette : %s, R annuler. Coût du sort choisi : %.0f mana.", list, Kit.at(getLevel(), COST[index - 1]));
        }
    }

    /** Sort d'une palette : rang, coût et recharge du sujet. */
    abstract class Paint extends BaseAbility {
        private final int subject;
        Paint(String id, String name, Material icon, int subject, int slot, double range, double radius) {
            super(id, name, icon, SLOTS[slot], CD[subject - 1], range, radius, DamageType.MAGICAL);
            this.subject = subject;
            resourceCosts = COST[subject - 1];
        }
        @Override public void setLevel(int ignored) { super.setLevel(getLevelSystem().getAbilityRank(subject)); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            paint(c, s, ++casts);
            leaveMood(c);
            base[subject].triggerCooldown(c, s);
            refreshSlot(c, subject);
        }
        abstract void paint(Player c, ChampionStats s, int cast);
    }

    class Wash extends BaseAbility {
        Wash() { super("r2_hwei", "Rincer le pinceau", Material.WATER_BUCKET, AbilitySlot.R, new double[]{0}, 0, 0, DamageType.MAGICAL); }
        @Override public void cast(Player c, ChampionStats s, Player t) { deferCooldown(); leaveMood(c); }
        @Override public String getDynamicDescription(ChampionStats s) { return "Referme la palette, sans coût ni recharge."; }
    }

    class AA extends BasicAttackAbility {
        AA() { super("hwei", Material.AMETHYST_SHARD, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            double bonus = light(c, t, ++casts);
            if (bonus > 0) Kit.magic(c, t, bonus);
        }
    }

    // ── Désastres ──

    class QQ extends Paint {
        QQ() { super("qq_hwei", "Feu dévastateur", Material.FIRE_CHARGE, 1, 1, 10.75, 0); previewLine(10.75, 1.4); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 80, 110, 140, 170) + 0.80 * s.getFinalAP(); }
        @Override void paint(Player c, ChampionStats s, int cast) {
            double dmg = dmg(s), pct = Kit.at(getLevel(), 0.03, 0.04, 0.05, 0.06, 0.07);
            Kit.shot(c, 10.75, 0.7, 20, false, Material.FIRE_CHARGE, null, (hits, at) -> {
                Kit.burst(at, Material.ORANGE_STAINED_GLASS, 1.75);
                Set<LivingEntity> all = new HashSet<>(Kit.enemies(c, at, 1.75));
                all.addAll(hits);
                for (var e : all) {
                    double hp = pct * Kit.maxHp(e);
                    hit(c, e, dmg + (Kit.isMonster(e) ? Math.min(250, hp) : hp), cast);
                }
                c.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.3f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Boule de feu explosive : %.0f dégâts magiques + %.0f%% des PV max.", dmg(s), Kit.at(getLevel(), 3, 4, 5, 6, 7));
        }
    }

    class QW extends Paint {
        QW() { super("qw_hwei", "Éclair tranchant", Material.LIGHTNING_ROD, 1, 2, 19, 2.25); previewCircle(19, 2.25); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 85, 110, 135, 160) + 0.30 * s.getFinalAP(); }
        @Override void paint(Player c, ChampionStats s, int cast) {
            double dmg = dmg(s), max = Kit.at(getLevel(), 2.0, 2.375, 2.75, 3.125, 3.5);
            Kit.blast(c, Kit.ground(c, 19), 2.25, 30, Material.YELLOW_STAINED_GLASS, list -> {
                for (var e : list) {
                    boolean alone = Kit.enemies(c, e.getLocation(), 4).size() <= 1;
                    double bonus = alone || Kit.immobilized(e) ? dmg * (max - 1) * (1 - Kit.hpRatio(e)) : 0;
                    if (Kit.isMonster(e)) bonus = Math.min(300, bonus);
                    double total = dmg + bonus;
                    hit(c, e, Kit.isMinion(e) || Kit.isMonster(e) && !Kit.isEpic(e) ? total * 0.5 : total, cast);
                }
                Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.7f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Éclair très lointain (1,5 s) : %.0f dégâts magiques, jusqu'à %.0f%% selon les PV manquants d'une cible isolée ou immobilisée.",
                    dmg(s), 100 * Kit.at(getLevel(), 2.0, 2.375, 2.75, 3.125, 3.5));
        }
    }

    class QE extends Paint {
        QE() { super("qe_hwei", "Fissure en fusion", Material.MAGMA_BLOCK, 1, 3, 12, 0); previewLine(12, 4.5); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 20, 35, 50, 65, 80) + 0.30 * s.getFinalAP(); }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 5, 8.75, 12.5, 16.25, 20) + 0.06 * s.getFinalAP(); }
        private double scale(LivingEntity e) { return Kit.isMinion(e) ? 0.60 : Kit.isMonster(e) ? 1.35 : 1; }
        @Override void paint(Player c, ChampionStats s, int cast) {
            double dmg = dmg(s), tick = tick(s);
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            Set<UUID> blown = new HashSet<>();
            List<Location> lava = new ArrayList<>();
            for (int k = 0; k < 7; k++) {
                Location at = from.clone().add(dir.clone().multiply(1.8 + 1.7 * k));
                Kit.blast(c, at, 2.25, 12 + 4 * k, Material.MAGMA_BLOCK, list -> {
                    for (var e : list) if (blown.add(e.getUniqueId())) hit(c, e, dmg * scale(e), cast);
                    lava.add(at);
                    Kit.ring(at, 2.25, Material.MAGMA_BLOCK, 50);
                    Kit.later(50, () -> lava.remove(at));
                });
            }
            Kit.repeat(17, 5, 15, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Set<LivingEntity> in = new HashSet<>(); // une seule brûlure même si deux fissures se chevauchent
                for (Location at : lava) in.addAll(Kit.enemies(c, at, 2.25));
                for (var e : in) { hit(c, e, tick * scale(e), cast); Kit.slow(e, 0.35, 7); }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Traînée de 7 éruptions : %.0f dégâts magiques, puis lave pendant 2,5 s (%.0f par quart de seconde, ralentit de 35%%).", dmg(s), tick(s));
        }
    }

    // ── Sérénités ──

    class WQ extends Paint {
        WQ() { super("wq_hwei", "Courant fugace", Material.LIGHT_BLUE_CARPET, 2, 1, 12, 0); previewLine(12, 2.25); }
        @Override void paint(Player c, ChampionStats s, int cast) {
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            double ms = Kit.at(getLevel(), 0.30, 0.325, 0.35, 0.375, 0.40) + 0.03 * s.getFinalAP() / 100;
            Kit.repeat(5, 10, (int) Kit.at(getLevel(), 8, 9, 10, 11, 12), i -> {
                if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(from.getWorld())) return;
                if (i % 2 == 0) for (double d = 1; d <= 12; d += 2.2)
                    Kit.ring(from.clone().add(dir.clone().multiply(d)), 1.1, Material.LIGHT_BLUE_STAINED_GLASS, 22);
                for (Player a : Kit.allies(c, from, 14, true)) {
                    Vector to = a.getLocation().toVector().subtract(from.toVector()).setY(0);
                    double along = to.dot(dir);
                    if (along >= -1 && along <= 12.5 && to.subtract(dir.clone().multiply(along)).length() <= 1.6) Kit.speed(a, ms, 10);
                }
            });
            Kit.sound(c, Sound.AMBIENT_UNDERWATER_ENTER, 0.7f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Trace un courant : +%.0f%% de vitesse pour Hwei et ses alliés à l'intérieur (%.1f s).",
                    100 * Kit.at(getLevel(), 0.30, 0.325, 0.35, 0.375, 0.40) + 0.03 * s.getFinalAP(), Kit.at(getLevel(), 4, 4.5, 5, 5.5, 6));
        }
    }

    class WW extends Paint {
        WW() { super("ww_hwei", "Bassin de réflexion", Material.HEART_OF_THE_SEA, 2, 2, 6.5, 3.5); previewCircle(6.5, 3.5); }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 50, 70, 90, 110, 130) + 0.30 * s.getFinalAP(); }
        @Override void paint(Player c, ChampionStats s, int cast) {
            Location at = Kit.ground(c, 6.5);
            double first = first(s);
            Map<UUID, Integer> given = new HashMap<>();
            Kit.repeat(5, 5, 12, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(at.getWorld())) return;
                if (i % 2 == 0) Kit.ring(at, 3.5, Material.CYAN_STAINED_GLASS, 12);
                for (Player a : Kit.allies(c, at, 3.5, true)) {
                    int n = given.merge(a.getUniqueId(), 1, Integer::sum);
                    if (n > 7) continue; // bouclier plein : le double du bouclier initial
                    double v = (n == 1 ? first : first / 6) * (a.equals(c) ? 1 : 0.85);
                    Kit.shield(c, a, v, 60 - 5 * i);
                }
            });
            Kit.sound(c, Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_INSIDE, 1f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bassin de 3 s : bouclier de %.0f puis croissant jusqu'à %.0f (85%% pour les alliés).", first(s), 2 * first(s));
        }
    }

    class WE extends Paint {
        WE() { super("we_hwei", "Lueurs vibrantes", Material.GLOWSTONE_DUST, 2, 3, 0, 0); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 20, 30, 40, 50, 60) + 0.15 * s.getFinalAP(); }
        @Override void paint(Player c, ChampionStats s, int cast) {
            lights = 3; lightsUntil = System.currentTimeMillis() + 9000;
            lightDmg = dmg(s); lightMana = Kit.at(getLevel(), 45, 50, 55, 60, 65);
            Kit.ring(c.getLocation(), 1, Material.YELLOW_STAINED_GLASS, 20);
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Les 3 prochaines attaques ou sorts (9 s) infligent %.0f dégâts magiques bonus et rendent %.0f mana.", dmg(s), Kit.at(getLevel(), 45, 50, 55, 60, 65));
        }
    }

    // ── Tourments ──

    private double torment(int rank, ChampionStats s) { return Kit.at(rank, 70, 110, 150, 190, 230) + 0.65 * s.getFinalAP(); }

    class EQ extends Paint {
        EQ() { super("eq_hwei", "Visage sinistre", Material.CARVED_PUMPKIN, 3, 1, 11, 0); previewLine(11, 1.4); }
        @Override void paint(Player c, ChampionStats s, int cast) {
            double dmg = torment(getLevel(), s);
            int dur = (int) Math.round(20 * Kit.at(getLevel(), 1, 1.125, 1.25, 1.375, 1.5));
            Kit.shot(c, 11, 0.7, 13, false, Material.CARVED_PUMPKIN, e -> {
                hit(c, e, dmg, cast);
                Kit.fear(e, c.getLocation(), dur);
                Kit.slow(e, 0.99 - 0.29 * Math.min(1, e.getLocation().distance(c.getLocation()) / 11), dur);
            }, null);
            Kit.sound(c, Sound.ENTITY_GHAST_SCREAM, 0.6f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Visage qui effraie le premier ennemi : %.0f dégâts magiques, peur de %.2f s.", torment(getLevel(), s), Kit.at(getLevel(), 1, 1.125, 1.25, 1.375, 1.5));
        }
    }

    class EW extends Paint {
        EW() { super("ew_hwei", "Regard des abysses", Material.ENDER_EYE, 3, 2, 9, 3.5); previewCircle(9, 3.5); }
        @Override void paint(Player c, ChampionStats s, int cast) {
            double dmg = torment(getLevel(), s);
            int root = (int) Math.round(20 * Kit.at(getLevel(), 1.2, 1.4, 1.6, 1.8, 2.0));
            Location at = Kit.ground(c, 9);
            var eye = Kit.display(at.clone().add(0, 1, 0), Material.SEA_LANTERN, 0.5f, 0.5f);
            boolean[] done = {false};
            Kit.repeat(5, 2, 31, i -> {
                if (done[0]) return;
                if (i >= 30 || !c.isOnline() || !Kit.hasChampion(c)) { done[0] = true; eye.remove(); return; }
                if (i % 5 == 0) Kit.ring(at, 3.5, Material.PURPLE_STAINED_GLASS, 12);
                if (i < 7) return; // l'œil s'ouvre après 0,7 s
                Player best = null;
                for (Player p : Kit.enemyChampions(c, at, 3.5))
                    if (Kit.alive(p) && (best == null || p.getLocation().distance(at) < best.getLocation().distance(at))) best = p;
                if (best == null) return;
                done[0] = true;
                Player target = best;
                Kit.later(6, () -> {
                    eye.remove();
                    if (!Kit.alive(target) || !Kit.hasChampion(c)) return;
                    Kit.homingFrom(c, at.clone().add(0, 1, 0), target, 17, Material.ENDER_EYE, () -> {
                        hit(c, target, dmg, cast);
                        Kit.root(target, root);
                        Kit.reveal(c, target, 50);
                    });
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Œil de 3 s : fond sur le champion ennemi le plus proche, %.0f dégâts magiques et immobilisation de %.1f s.", torment(getLevel(), s), Kit.at(getLevel(), 1.2, 1.4, 1.6, 1.8, 2.0));
        }
    }

    class EE extends Paint {
        EE() { super("ee_hwei", "Mâchoire broyeuse", Material.IRON_TRAPDOOR, 3, 3, 8, 3.4); previewCircle(8, 3.4); }
        @Override void paint(Player c, ChampionStats s, int cast) {
            double dmg = torment(getLevel(), s), slow = Kit.at(getLevel(), 0.40, 0.475, 0.55, 0.625, 0.70);
            Location at = Kit.ground(c, 8);
            Vector f = Kit.facing(c), side = new Vector(-f.getZ(), 0, f.getX());
            Location from = at.clone().subtract(side.clone().multiply(3.4));
            Kit.beam(from.clone().add(0, 0.2, 0), side, 6.8, Material.PURPLE_STAINED_GLASS, 12);
            Kit.later(12, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (var e : Kit.inLine(c, from, side, 6.8, 1.7)) {
                    hit(c, e, dmg, cast);
                    Kit.pull(e, at, 3.4, 17);
                    Kit.slowDecaying(e, slow, 25);
                }
                Kit.burst(at, Material.PURPLE_STAINED_GLASS, 2);
                Kit.sound(c, Sound.ENTITY_EVOKER_FANGS_ATTACK, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Mâchoire : %.0f dégâts magiques, attire les ennemis au centre et les ralentit de %.0f%% (dégressif).", torment(getLevel(), s), 100 * Kit.at(getLevel(), 0.40, 0.475, 0.55, 0.625, 0.70));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_hwei", "Vision de désespoir", Material.ECHO_SHARD, AbilitySlot.R,
                    new double[]{120, 100, 80}, 13.4, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(13.4, 1.8);
        }
        private double end(ChampionStats s) { return Kit.at(getLevel(), 200, 325, 450) + 0.80 * s.getFinalAP(); }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 2.5, 5, 7.5) + 0.0125 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double end = end(s), tick = tick(s);
            int cast = ++casts;
            Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 13.4, 0.9, 14, false, Material.ECHO_SHARD,
                    Kit::isChampion, e -> despair(c, e, end, tick, cast), null);
            Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_CHARGE, 0.7f, 1.4f);
        }
        private void despair(Player c, LivingEntity e, double end, double tick, int cast) {
            Map<UUID, Integer> stacks = new HashMap<>();
            Location[] at = {e.getLocation()};
            boolean[] done = {false};
            Kit.reveal(c, e, 60);
            Kit.repeat(0, 5, 13, i -> {
                if (done[0] || !c.isOnline() || !Kit.hasChampion(c)) return;
                if (Kit.alive(e)) at[0] = e.getLocation();
                if (i < 12 && Kit.alive(e)) {
                    if (i % 2 == 0) Kit.ring(at[0], 5, Material.BLACK_STAINED_GLASS, 12);
                    for (var x : Kit.enemies(c, at[0], 5)) {
                        int n = stacks.merge(x.getUniqueId(), 1, Integer::sum);
                        hit(c, x, tick, cast);
                        Kit.slow(x, Math.min(0.99, 0.10 * n), 6);
                    }
                    return;
                }
                done[0] = true;
                Kit.burst(at[0], Material.BLACK_STAINED_GLASS, 5);
                for (var x : Kit.enemies(c, at[0], 5)) hit(c, x, end, cast);
                Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.7f, 1.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vision accrochée à un champion pendant 3 s : ralentit de plus en plus autour de lui (%.1f dégâts par quart de seconde), puis explose : %.0f dégâts magiques.", tick(s), end(s));
        }
    }
}
