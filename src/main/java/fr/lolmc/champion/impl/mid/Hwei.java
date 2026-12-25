package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.item.ItemEffects;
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
    private final Map<UUID, List<Display>> markIcons = new HashMap<>();
    // Lueurs vibrantes : 3 prochains coups renforcés
    private int lights = 0, lastLightCast = -1;
    private long lightsUntil = 0;
    private double lightDmg = 0, lightMana = 0;
    private final Fx.Model[] flares = new Fx.Model[3]; // une lueur par charge restante
    private Fx.Model brush;                            // taches de peinture tant que la palette est ouverte

    // ── Modèles ──
    private static final Material LAVA = Material.ORANGE_STAINED_GLASS, WATER = Material.LIGHT_BLUE_STAINED_GLASS, DREAD = Material.PURPLE_STAINED_GLASS;
    private static final Material[] TINT = {null, Material.ORANGE_CONCRETE, Material.CYAN_CONCRETE, Material.PURPLE_CONCRETE};
    private static final List<Part> FIREBALL = List.of(
            new Part(Material.SHROOMLIGHT, 0, 0, 0, 0.6, 0.6, 0.6), new Part(LAVA, 0, 0, 0, 1.1, 1.1, 1.1, 0.78), new Part(Material.MAGMA_BLOCK, 0, 0, -0.1, 0.8, 0.8, 0.8, 0.4),
            new Part(LAVA, 0, 0, -0.9, 0.7, 0.7, 0.9), new Part(Material.YELLOW_STAINED_GLASS, 0, 0, -1.5, 0.35, 0.35, 0.8));
    private static final List<Part> CREST = List.of(
            new Part(WATER, 0, 0.25, 0, 2.2, 0.4, 0.3, -0.5), new Part(Material.WHITE_STAINED_GLASS, 0, 0.45, 0.15, 1.9, 0.12, 0.25), new Part(WATER, 0, 0.12, -0.5, 1.6, 0.2, 0.7));
    /** Visage au rictus : masque pâle, yeux et sourire violets. */
    private static final List<Part> GRIN = List.of(
            new Part(Material.BLACK_CONCRETE, 0, 0, 0, 1.4, 1.4, 0.5), new Part(DREAD, 0, 0, -0.6, 1.1, 1.1, 0.9), new Part(DREAD, 0, 0, -1.3, 0.6, 0.6, 0.8),
            new Part(Material.PEARLESCENT_FROGLIGHT, 0.36, 0.3, 0.26, 0.34, 0.2, 0.06), new Part(Material.PEARLESCENT_FROGLIGHT, -0.36, 0.3, 0.26, 0.34, 0.2, 0.06),
            new Part(Material.BONE_BLOCK, 0, -0.35, 0.26, 0.7, 0.2, 0.06), new Part(Material.BONE_BLOCK, 0.45, -0.18, 0.26, 0.24, 0.24, 0.06), new Part(Material.BONE_BLOCK, -0.45, -0.18, 0.26, 0.24, 0.24, 0.06));
    /** Œil des abysses, pupille vers l'avant. */
    private static final List<Part> EYE = List.of(
            new Part(Material.WHITE_CONCRETE, 0, 0, 0, 0.9, 0.9, 0.9), new Part(Material.WHITE_CONCRETE, 0, 0, 0, 1.05, 0.7, 0.7), new Part(Material.PURPLE_CONCRETE, 0, 0, 0.44, 0.55, 0.55, 0.1),
            new Part(Material.BLACK_CONCRETE, 0, 0, 0.5, 0.2, 0.42, 0.1), new Part(Material.BLACK_CONCRETE, 0, 0.5, 0.1, 1.15, 0.2, 1.0, -0.3), new Part(Material.BLACK_CONCRETE, 0, -0.5, 0.1, 1.15, 0.2, 1.0, 0.3), new Part(DREAD, 0, 0, -0.1, 1.5, 1.5, 1.1));
    /** Moitié de mâchoire : gencive de 6,8 blocs de large sur la demi-largeur du sort (1,7), crocs au bout. */
    private static final List<Part> JAW = List.of(
            new Part(Material.BLACK_CONCRETE, 0, 0.35, 0.75, 6.8, 0.3, 1.5), new Part(DREAD, 0, 0.55, 0.7, 6.4, 0.25, 1.2),
            new Part(Material.BONE_BLOCK, -2.9, 0.1, 1.5, 0.4, 0.7, 0.35), new Part(Material.BONE_BLOCK, -1.45, 0.1, 1.5, 0.4, 0.9, 0.35), new Part(Material.BONE_BLOCK, 0, 0.1, 1.5, 0.4, 1.0, 0.35),
            new Part(Material.BONE_BLOCK, 1.45, 0.1, 1.5, 0.4, 0.9, 0.35), new Part(Material.BONE_BLOCK, 2.9, 0.1, 1.5, 0.4, 0.7, 0.35));
    private static final List<Part> DESPAIR = List.of(
            new Part(Material.BLACK_CONCRETE, 0, 0, 0, 0.7, 0.7, 0.7, 0.78), new Part(Material.BLACK_STAINED_GLASS, 0, 0, 0, 1.2, 1.2, 1.2), new Part(DREAD, 0, 0, 0, 1.5, 0.9, 0.9, 0.5),
            new Part(Material.PEARLESCENT_FROGLIGHT, 0, 0, 0.62, 0.5, 0.12, 0.06), new Part(Material.BLACK_STAINED_GLASS, 0, 0, -1.0, 0.5, 0.5, 0.9));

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

    /** Modèle accroché à une unité ({@code spin} : degrés par tick, 0 = tourné comme elle) ; disparaît si elle meurt ou devient invisible. */
    private static Fx.Model attach(LivingEntity e, double height, double scale, double spin, int ticks, List<Part> parts) {
        Fx.Model m = Fx.model(e.getLocation().add(0, height, 0), e.getLocation().getYaw(), scale, ticks + 1, parts);
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            if (!Kit.alive(e) || e instanceof Player p && Stealth.is(p)) { m.remove(); return; }
            Location at = e.getLocation().add(0, height, 0);
            m.move(at);
            if (spin != 0) m.pose(spin * (i + 1), 0, scale, 1);
            else if (i % 2 == 0) m.pose(at.getYaw(), 0, scale, 2);
        });
        return m;
    }
    /** Modèle qui vole comme un projectile, à la même vitesse ; à retirer quand le projectile s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double range, double speed, double scale, double spin, List<Part> parts) {
        Vector d = dir.clone().normalize();
        Location start = from.clone().setDirection(d);
        int ticks = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(start, start.getYaw(), scale, ticks + 2, parts);
        m.pose(start.getYaw(), start.getPitch(), scale, 1);
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            m.move(start.clone().add(d.clone().multiply(Math.min(range, speed / 20 * (i + 1)))));
            if (spin != 0) m.pose(start.getYaw() + spin * (i + 1), start.getPitch(), scale, 1);
        });
        return m;
    }
    /** Bande au sol de la longueur et de la largeur exactes du sort, pendant {@code ticks}. */
    private static void strip(Location from, Vector dir, double length, double width, Material fill, Material edge, int ticks) {
        double yaw = from.clone().setDirection(dir).getYaw(), w = width / 2;
        Fx.Model m = Fx.model(from, yaw, 0.05, ticks, List.of(
                new Part(fill, 0, 0.06, length / 2, width, 0.03, length),
                new Part(edge, w, 0.1, length / 2, 0.1, 0.1, length), new Part(edge, -w, 0.1, length / 2, 0.1, 0.1, length)));
        Kit.later(1, () -> m.pose(yaw, 0, 1, 4));
    }
    /** Cercle de {@code n} cubes, rayon {@code r} (pièces d'un modèle). */
    private static List<Part> circle(Material m, int n, double r, double y, double size) {
        List<Part> l = new ArrayList<>();
        for (int i = 0; i < n; i++) l.add(new Part(m, r * Math.cos(2 * Math.PI * i / n), y, r * Math.sin(2 * Math.PI * i / n), size, size, size));
        return l;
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
            var icon = markIcons.remove(id);
            if (icon != null) Fx.clear(icon);
            Location at = t.getLocation();
            Kit.blast(c, at, 2.85, 17, Material.MAGENTA_STAINED_GLASS, list -> {
                Fx.sphere(at.clone().add(0, 0.8, 0), 1.6, Material.MAGENTA_STAINED_GLASS, 10);
                for (var e : list) Kit.magic(c, e, Kit.byLevel(c, 40, 285) + 0.35 * getStats().getFinalAP());
            });
        } else if (consumedBy.getOrDefault(id, -1) != cast) {
            marks.put(id, new Mark(cast, now + 4000));
            var icon = markIcons.get(id);
            if (icon == null || icon.isEmpty() || !icon.getFirst().isValid()) markIcons.put(id, Fx.itemOn(t, Material.MAGENTA_DYE, 2.7, 0.6, 80));
        }
    }
    /** Dégâts bonus des Lueurs vibrantes (une charge par sort ou par attaque). */
    private double light(Player c, LivingEntity t, int cast) {
        if (lights <= 0 || cast == lastLightCast || System.currentTimeMillis() > lightsUntil) return 0;
        lights--; lastLightCast = cast;
        if (flares[lights] != null) flares[lights].remove();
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
        if (brush != null) brush.remove();
        List<Part> paint = new ArrayList<>(circle(TINT[m], 3, 0.8, 0, 0.26));
        paint.addAll(circle(Material.WHITE_STAINED_GLASS, 6, 0.8, 0, 0.12));
        brush = attach(c, 1.3, 1, 8, 300, paint);
        for (int i = 1; i <= 4; i++) {
            palettes[m][i - 1].setLevel(1);
            setAbility(i, palettes[m][i - 1]);
            refreshSlot(c, i);
        }
        Kit.sound(c, Sound.ITEM_BOOK_PAGE_TURN, 0.8f, 1.2f);
    }
    private void leaveMood(Player c) {
        mood = 0;
        if (brush != null) { brush.remove(); brush = null; }
        for (int i = 1; i <= 4; i++) {
            base[i].setLevel(getLevelSystem().getAbilityRank(i));
            setAbility(i, base[i]);
            refreshSlot(c, i);
        }
    }
    @Override public void onDeath(Player self, Player killer) { if (mood != 0) leaveMood(self); lights = 0; markIcons.values().forEach(Fx::clear); markIcons.clear(); }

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
        int subject = mood; // la palette se referme pendant le sort
        fr.lolmc.champion.kit.SkinFx.as(c, subject, () -> a.cast(c, getStats(), target));
        a.consumeDeferred();
        if (a.consumeCancelled()) { getResourceSystem().addCurrent(cost); return; }
        fr.lolmc.champion.kit.SkinFx.flourish(c, subject);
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
            Fx.Model ball = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 10.75, 20, 1, 0, FIREBALL);
            Kit.shot(c, 10.75, 0.7, 20, false, null, null, (hits, at) -> {
                ball.remove();
                Fx.explode(at.clone().subtract(0, 1, 0), 1.75, LAVA, Material.MAGMA_BLOCK);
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
            Location at = Kit.ground(c, 19);
            Kit.slow(c, 0.99, 10); // 0,5 s de lancement, puis 1 s avant la foudre
            Kit.blast(c, at, 2.25, 30, Material.YELLOW_STAINED_GLASS, list -> {
                Fx.bolt(at, Material.YELLOW_STAINED_GLASS);
                Fx.pillar(at, 0.9, 11, Material.WHITE_STAINED_GLASS, 10);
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
            Kit.slow(c, 0.99, 7); // 0,35 s de lancement, puis 0,6 s avant la première éruption
            strip(from, dir, 14.2, 4.5, LAVA, Material.MAGMA_BLOCK, 19);
            Fx.crack(from, dir, 13, Material.MAGMA_BLOCK, 20);
            for (int k = 0; k < 7; k++) {
                Location at = from.clone().add(dir.clone().multiply(1.8 + 1.7 * k));
                Kit.later(19 + 4 * k, () -> {
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    Fx.pillar(at, 1.3, 3.5, LAVA, 12);
                    Fx.scatter(at, 2.25, Material.MAGMA_BLOCK, 6);
                    Fx.disc(at, 2.25, LAVA, 50); // lave : même rayon et même durée que la brûlure
                    c.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 0.8f);
                    for (var e : Kit.enemies(c, at, 2.25)) if (blown.add(e.getUniqueId())) hit(c, e, dmg * scale(e), cast);
                    lava.add(at);
                    Kit.later(50, () -> lava.remove(at));
                });
            }
            Kit.repeat(24, 5, 15, i -> {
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
            int waves = (int) Kit.at(getLevel(), 8, 9, 10, 11, 12);
            Kit.later(5, () -> strip(from, dir, 12, 2.25, WATER, Material.WHITE_STAINED_GLASS, 10 * waves));
            Kit.repeat(5, 10, waves, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(from.getWorld())) return;
                fly(from, dir, 11.5, 12, 1, 0, CREST); // vaguelettes qui montrent le sens du courant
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
            Kit.later(5, () -> {
                Fx.disc(at, 3.5, Material.CYAN_STAINED_GLASS, 60);
                Kit.ring(at, 3.5, WATER, 60);
                Fx.wave(at, 3.5, WATER, 12);
            });
            Kit.repeat(5, 5, 12, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(at.getWorld())) return;
                for (Player a : Kit.allies(c, at, 3.5, true)) {
                    int n = given.merge(a.getUniqueId(), 1, Integer::sum);
                    if (n > 7) continue; // bouclier plein : le double du bouclier initial
                    if (n == 1) Fx.shield(a, Material.CYAN_STAINED_GLASS, 60 - 5 * i);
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
            Fx.rise(c, Material.YELLOW_STAINED_GLASS, 6);
            for (int k = 0; k < 3; k++) {
                double a = 2 * Math.PI * k / 3;
                if (flares[k] != null) flares[k].remove();
                flares[k] = attach(c, 1.3, 1, 6, 180, List.of(
                        new Part(Material.SHROOMLIGHT, Math.cos(a), 0, Math.sin(a), 0.22, 0.22, 0.22), new Part(Material.YELLOW_STAINED_GLASS, Math.cos(a), 0, Math.sin(a), 0.38, 0.38, 0.38, 0.78)));
            }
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
            Fx.Model face = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 11, 13, 1, 0, GRIN);
            Kit.shot(c, 11, 0.7, 13, false, null, e -> {
                hit(c, e, dmg, cast);
                Kit.fear(e, c.getLocation(), dur);
                Kit.slow(e, 0.99 - 0.29 * Math.min(1, e.getLocation().distance(c.getLocation()) / 11), dur);
                Fx.itemOn(e, Material.WITHER_SKELETON_SKULL, 2.7, 0.8, dur);
                Fx.sphere(e.getLocation().add(0, 1, 0), 1, DREAD, 10);
            }, (hits, at) -> face.remove());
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
            Location hover = at.clone().add(0, 1.4, 0);
            float yaw = c.getLocation().getYaw();
            // Lancement (0,25 s), puis vol jusqu'au point visé à 17 blocs/s : l'œil ne guette qu'une fois posé
            int landing = 5 + (int) Math.round(c.getEyeLocation().distance(hover) / 17 * 20);
            Fx.Model eye = Fx.model(c.getEyeLocation(), yaw, 0.4, landing + 74, EYE);
            Location start = c.getEyeLocation();
            Kit.repeat(5, 1, landing - 4, i -> eye.move(start.clone().add(hover.toVector().subtract(start.toVector()).multiply(Math.min(1, (i + 1.0) / Math.max(1, landing - 5))))));
            Kit.later(landing, () -> { eye.pose(yaw, 0, 1, 4); });
            boolean[] done = {false};
            Kit.repeat(landing, 2, 31, i -> {
                if (done[0]) return;
                if (i >= 30 || !c.isOnline() || !Kit.hasChampion(c)) { done[0] = true; eye.remove(); return; }
                if (i % 10 == 0) { Kit.ring(at, 3.5, DREAD, 21); Fx.disc(at, 3.5, Material.BLACK_STAINED_GLASS, 21); }
                if (i < 7) return; // l'œil s'ouvre après 0,7 s
                Player best = null;
                for (Player p : Kit.enemyChampions(c, at, 3.5))
                    if (Kit.alive(p) && (best == null || p.getLocation().distance(at) < best.getLocation().distance(at))) best = p;
                if (best == null) return;
                done[0] = true;
                Player target = best;
                eye.pose(target.getLocation().setDirection(target.getLocation().toVector().subtract(hover.toVector())).getYaw(), 0, 1.25, 4); // l'œil fixe sa proie
                Kit.later(6, () -> {
                    eye.remove();
                    if (!Kit.alive(target) || !Kit.hasChampion(c)) return;
                    Fx.beam(hover, target.getLocation().add(0, 1, 0).toVector().subtract(hover.toVector()), hover.distance(target.getLocation().add(0, 1, 0)), 0.3, Material.PURPLE_CONCRETE, DREAD, 8);
                    Kit.homingFrom(c, hover, target, 17, Material.ENDER_EYE, () -> {
                        hit(c, target, dmg, cast);
                        Kit.root(target, root);
                        if (Kit.alive(target)) { Fx.ringOn(target, 0.9, Material.PURPLE_CONCRETE, root); Fx.spikes(target.getLocation(), 1, 6, Material.BLACK_CONCRETE, root); }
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
            Kit.slow(c, 0.99, 7); // 0,35 s de lancement, puis 0,6 s avant que la mâchoire claque
            strip(from, side, 6.8, 3.4, Material.BLACK_STAINED_GLASS, DREAD, 20);
            double yaw = from.clone().setDirection(f).getYaw();
            Fx.Model near = Fx.model(at.clone().subtract(f.clone().multiply(1.7)), yaw, 1, 30, JAW), far = Fx.model(at.clone().add(f.clone().multiply(1.7)), yaw + 180, 1, 30, JAW);
            near.pose(yaw, -20, 0.05, 1); far.pose(yaw + 180, -20, 0.05, 1);
            Kit.later(3, () -> { near.pose(yaw, -75, 1, 8); far.pose(yaw + 180, -75, 1, 8); });
            Kit.later(16, () -> { near.pose(yaw, 0, 1, 3); far.pose(yaw + 180, 0, 1, 3); });
            Kit.later(19, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (var e : Kit.inLine(c, from, side, 6.8, 1.7)) {
                    hit(c, e, dmg, cast);
                    Kit.pull(e, at, 3.4, 17);
                    Kit.slowDecaying(e, slow, 25);
                }
                Fx.scatter(at, 2.5, Material.BONE_BLOCK, 10);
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
            Fx.Model blob = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 13.4, 14, 1.2, 0, DESPAIR);
            Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 13.4, 0.9, 14, false, null,
                    Kit::isChampion, e -> despair(c, e, end, tick, cast), (hits, at) -> blob.remove());
            Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_CHARGE, 0.7f, 1.4f);
        }
        /** Rayon de l'aura après {@code ticks} : elle s'étend de 2 à 5 blocs en 3 s. */
        private static double radius(int ticks) { return 2 + 3 * Math.min(1, ticks / 60.0); }
        private void despair(Player c, LivingEntity e, double end, double tick, int cast) {
            Map<UUID, Integer> stacks = new HashMap<>();
            Location[] at = {e.getLocation()};
            boolean[] done = {false};
            Kit.reveal(c, e, 60);
            // Le tableau grandit avec la zone : cercle au rayon exact, vision au-dessus de la victime
            Fx.Model edge = Fx.model(at[0].clone().add(0, 0.15, 0), 0, radius(0), 64, circle(Material.BLACK_CONCRETE, 28, 1, 0, 0.09));
            Fx.Model inner = Fx.model(at[0].clone().add(0, 0.1, 0), 0, radius(0), 64, circle(DREAD, 14, 0.6, 0, 0.12));
            Fx.Model orb = Fx.model(at[0].clone().add(0, 3.4, 0), 0, 0.5, 64, DESPAIR);
            Kit.repeat(0, 1, 60, i -> {
                if (done[0] || !Kit.alive(e) || !c.isOnline()) { edge.remove(); inner.remove(); orb.remove(); return; }
                if (e instanceof Player p && Stealth.is(p)) return; // ne pas trahir une victime devenue invisible
                Location l = e.getLocation();
                edge.move(l.clone().add(0, 0.15, 0)); inner.move(l.clone().add(0, 0.1, 0)); orb.move(l.clone().add(0, 3.4, 0));
                edge.pose(3 * i, 0, radius(i + 1), 1); inner.pose(-6 * i, 0, radius(i + 1), 1); orb.pose(8 * i, 0, 0.5 + i / 50.0, 1);
            });
            Kit.repeat(0, 5, 13, i -> {
                if (done[0] || !c.isOnline() || !Kit.hasChampion(c)) return;
                if (Kit.alive(e)) at[0] = e.getLocation();
                if (i < 12 && Kit.alive(e)) {
                    for (var x : Kit.enemies(c, at[0], radius(5 * i))) {
                        int n = stacks.merge(x.getUniqueId(), 1, Integer::sum);
                        hit(c, x, tick, cast);
                        Kit.slow(x, Math.min(0.99, 0.10 * n), 6);
                    }
                    return;
                }
                done[0] = true;
                double r = radius(5 * i); // rayon atteint, 5 blocs au bout des 3 s
                Fx.explode(at[0], r, Material.BLACK_STAINED_GLASS, Material.PURPLE_CONCRETE);
                Fx.spikes(at[0], r, 14, DREAD, 8);
                for (var x : Kit.enemies(c, at[0], r)) hit(c, x, end, cast);
                Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.7f, 1.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Vision accrochée à un champion pendant 3 s : ralentit de plus en plus autour de lui, sur une zone qui s'étend (%.1f dégâts par quart de seconde), puis explose : %.0f dégâts magiques.", tick(s), end(s));
        }
    }
}
