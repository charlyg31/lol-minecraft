package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.LolPlugin;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Qiyana, valeurs du wiki LoL. */
public final class Qiyana extends BaseChampion {

    private enum Element {
        RIVER("Rivière", Material.LIGHT_BLUE_STAINED_GLASS, Material.PACKED_ICE, Material.PRISMARINE_CRYSTALS, NamedTextColor.AQUA),
        BRUSH("Herbe", Material.GREEN_STAINED_GLASS, Material.MOSS_BLOCK, Material.FERN, NamedTextColor.GREEN),
        TERRAIN("Roche", Material.BROWN_STAINED_GLASS, Material.TERRACOTTA, Material.COBBLESTONE, NamedTextColor.GOLD);
        final String label; final Material block, solid, item; final NamedTextColor color; // verre, bloc plein, objet affiché
        Element(String label, Material block, Material solid, Material item, NamedTextColor color) {
            this.label = label; this.block = block; this.solid = solid; this.item = item; this.color = color;
        }
    }
    private record Mark(long until, Element element) {}

    private Element element; // élément porté par la lame (null : aucun)
    private double appliedAs = 0, appliedMs = 1;
    private boolean longArm = false;
    private final Map<UUID, Mark> privilege = new HashMap<>(); // passif : une fois toutes les 25 s par cible
    private final List<Display> held = new ArrayList<>(); // élément affiché au-dessus d'elle
    private int pulse = 0;
    private int grassId = 0; // change dès que le champ d'herbe ne la cache plus

    public Qiyana() {
        super("qiyana", "Qiyana", ChampionRole.MID,
                new ChampionStats(590, 64, 0, 31, 32, 0.688, 0, 335, 1.5, 8));
        getStats().setGrowthStats(115, 3.1, 4.5, 2.05, 0.021, 0.9);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 375, 60, 8, 0.7);
    }

    /** Bonus de l'élément porté : vitesse d'attaque, portée, et vitesse hors combat. */
    private void syncElement(Player c) {
        int rank = Kit.rank(c, 2);
        boolean on = element != null && rank > 0;
        if (!on) Fx.clear(held);
        double as = on ? Kit.at(rank, 0.15, 0.20, 0.25, 0.30, 0.35) : 0;
        if (as != appliedAs) { getStats().addBonusAttackSpeed(as - appliedAs); appliedAs = as; }
        double ms = on && !getHPSystem().isInCombat() ? 1 + Kit.at(rank, 0.03, 0.05, 0.07, 0.09, 0.11) : 1;
        if (ms != appliedMs) { getStats().multiplyMS(ms / appliedMs); appliedMs = ms; }
        if (on != longArm) { longArm = on; setAutoAttackRange(getAutoAttackRange() + (on ? 0.25 : -0.25)); }
    }
    private void gather(Player c, Element e) {
        element = e;
        privilege.values().removeIf(m -> m.element() != e); // le passif revient sur les cibles d'un autre élément
        syncElement(c);
        pulse = 3; // affiché dès le prochain passage
    }
    /** Montre l'élément porté, sauf si cela trahissait sa position (invisible ou dans un buisson). */
    private void showElement(Player c) {
        if (element == null || Kit.rank(c, 2) == 0 || ++pulse % 4 != 0) return;
        var bush = LolPlugin.getInstance().getBushManager();
        Fx.clear(held);
        if (Stealth.is(c) || bush != null && bush.bushIdAt(c.getLocation()) != null) return;
        held.addAll(Fx.itemOn(c, element.item, 2.7, 0.6, 24));
    }
    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    private double enchant(Player c) {
        return Kit.at(Kit.rank(c, 2), 8, 16, 24, 32, 40) + 0.20 * getStats().getBonusAD() + 0.45 * getStats().getFinalAP();
    }
    /** Attaque ou sort de base : Privilège royal et dégâts magiques de l'élément {@code held}. */
    private void strike(Player c, LivingEntity t, Element held) {
        if (held != null) Kit.magic(c, t, enchant(c));
        Mark m = privilege.get(t.getUniqueId());
        if (m != null && m.until() > System.currentTimeMillis()) return;
        privilege.put(t.getUniqueId(), new Mark(System.currentTimeMillis() + 25000, held));
        Kit.phys(c, t, Kit.byLevel(c, 15, 83) + 0.25 * getStats().getBonusAD() + 0.30 * getStats().getFinalAP());
        Fx.cut(t, held == null ? Material.YELLOW_STAINED_GLASS : held.block, 2);
    }

    @Override public void onTick(Player self) {
        syncElement(self);
        showElement(self);
        privilege.values().removeIf(m -> m.until() < System.currentTimeMillis());
    }
    @Override public void onAbilityCast(Player self, int slot) { if (slot != 2) grassId++; }
    @Override public void onDeath(Player self, Player killer) {
        grassId++;
        element = Kit.rank(self, 2) > 0 ? Element.TERRAIN : null; // réapparaît avec la roche
    }

    /** Élément présent exactement ici, ou null. */
    private static Element elementAt(Location l) {
        for (int y = -1; y <= 1; y++)
            if (l.clone().add(0, y, 0).getBlock().getType() == Material.WATER) return Element.RIVER;
        var bush = LolPlugin.getInstance().getBushManager();
        if (bush != null && bush.bushIdAt(l) != null) return Element.BRUSH;
        Location up = l.clone().add(0, 1, 0);
        return up.getBlock().getType().isSolid() && up.add(0, 1, 0).getBlock().getType().isSolid() ? Element.TERRAIN : null;
    }
    /** Élément le plus proche de ce point, dans ce rayon. */
    private static Element nearestElement(Location center, double radius) {
        for (double r = 0; r <= radius; r += 0.6) {
            int n = r == 0 ? 1 : (int) Math.ceil(r * 6);
            for (int i = 0; i < n; i++) {
                double a = 2 * Math.PI * i / n;
                Element e = elementAt(center.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r));
                if (e != null) return e;
            }
        }
        return null;
    }

    class AA extends BasicAttackAbility {
        AA() { super("qiyana", Material.GOLDEN_SWORD, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            grassId++;
            strike(c, t, element);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_qiyana", "Lame d'Ixtal", Material.GOLDEN_AXE, AbilitySlot.Q,
                    new double[]{7, 7, 7, 7, 7}, 5.25, 0, DamageType.PHYSICAL);
            resourceCost = 35;
            previewLine(5.25, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 100, 130, 160, 190) + 0.90 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Element used = element;
            element = null;
            syncElement(c);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, used == null ? 1.2f : 0.7f);
            if (used == null) {
                Location hand = c.getLocation().add(0, 1, 0);
                Fx.thrust(hand, Kit.facing(c), 5.25, 1.4, Material.YELLOW_STAINED_GLASS);
                Fx.thrust(hand, Kit.facing(c), 5.25, 0.35, Material.GOLD_BLOCK);
                Fx.slash(c, 2, 120, Material.YELLOW_STAINED_GLASS);
                var l = Kit.inLine(c, c.getLocation(), Kit.facing(c), 5.25, 0.7);
                l.sort(java.util.Comparator.comparingDouble(e -> e.getLocation().distanceSquared(c.getLocation())));
                for (int i = 0; i < l.size(); i++) hit(c, l.get(i), dmg, i == 0, null);
                return;
            }
            // Courroux élémentaire : traverse les ennemis et laisse l'effet de l'élément
            Location from = c.getLocation();
            boolean[] first = {true};
            Fx.slash(c, 2.2, 150, used.block);
            Kit.shot(c, 8.65, 1.0, 16, true, used.solid, e -> {
                hit(c, e, dmg, first[0], used);
                first[0] = false;
            }, (_, at) -> {
                Vector dir = Kit.toward(from, at);
                double len = Kit.flatDistance(from, at);
                if (used != Element.BRUSH) Fx.crack(from, dir, Math.max(1, len), used.solid, 8);
                if (used == Element.TERRAIN) Fx.spikes(from.clone().add(dir.multiply(len)), 1.2, 7, Material.TERRACOTTA, 6);
                if (used == Element.BRUSH && Kit.alive(c)) grass(c, from, at);
            });
        }
        private void hit(Player c, LivingEntity e, double dmg, boolean first, Element used) {
            boolean crushed = used == Element.TERRAIN && Kit.hpRatio(e) < 0.50;
            double mult = first ? (crushed ? 1.60 : 1) : (crushed ? 1.35 : 0.75);
            Kit.phys(c, e, dmg * mult * (Kit.isMonster(e) ? 1.60 : 1));
            strike(c, e, used);
            if (used == Element.RIVER) {
                Kit.root(e, 10);
                Fx.spikes(e.getLocation(), 0.8, 6, Material.PACKED_ICE, 6);
                Kit.later(10, () -> { if (Kit.alive(e)) Kit.slow(e, 0.20, 20); });
            }
        }
        /** Champ d'herbe : invisible et +20 % de vitesse tant qu'elle y reste sans agir. */
        private void grass(Player c, Location from, Location end) {
            int id = grassId;
            Vector dir = Kit.toward(from, end);
            double len = Kit.flatDistance(from, end);
            // Bande d'herbe sur toute la zone : elle ne suit pas Qiyana, donc ne la trahit pas
            List<Fx.Part> field = new ArrayList<>();
            field.add(new Fx.Part(Material.GREEN_STAINED_GLASS, 0, 0.04, len / 2, 3, 0.05, len + 3));
            for (int k = 0; k < 24; k++)
                field.add(new Fx.Part(k % 3 == 0 ? Material.FERN : Material.SHORT_GRASS, (k % 4 - 1.5) * 0.75 + (k % 3 - 1) * 0.15, 0.55, -1 + (len + 2) * k / 23.0, 1, 1.1, 1));
            Fx.model(from, yaw(dir), 1, 60, field);
            Kit.repeat(0, 4, 15, i -> {
                if (id != grassId || !Kit.alive(c) || !c.getWorld().equals(from.getWorld())) return;
                Vector to = c.getLocation().toVector().subtract(from.toVector()).setY(0);
                double along = to.dot(dir);
                if (along < -1.5 || along > len + 1.5 || to.subtract(dir.clone().multiply(along)).length() > 1.5) {
                    if (i > 0) grassId++; // sortie du champ
                    return;
                }
                Stealth.invisible(c, 6);
                Kit.speed(c, 0.20, 4);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Entaille : %.0f dégâts physiques (75%% au-delà du premier ennemi, 160%% aux monstres). Avec un élément, portée accrue. Rivière : immobilise 0,5 s. Herbe : rend invisible. Roche : +60%% de dégâts sous 50%% des PV.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_qiyana", "Terraforce", Material.HEART_OF_THE_SEA, AbilitySlot.W,
                    new double[]{7, 7, 7, 7, 7}, 11, 3.66, DamageType.MAGICAL);
            resourceCosts = new double[]{25, 30, 35, 40, 45};
            previewCircle(11, 3.66);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location aim = TargetingUtil.getAimedGroundLocation(c, 11, false);
            Element e = nearestElement(aim, 3.66);
            if (e == null) { cancelCast(); Kit.msg(c, "Vise une rivière, des herbes ou un mur", NamedTextColor.GRAY); return; }
            gather(c, e);
            Qiyana.this.getAbility(1).resetCooldown(c);
            refreshSlot(c, 1);
            double dist = Math.min(3, Kit.flatDistance(c.getLocation(), aim));
            Kit.dash(c, c.getLocation().add(Kit.toward(c.getLocation(), aim).multiply(dist)),
                    4.4 + s.getFinalMovementSpeed() / 100, null);
            Fx.spikes(aim, 1.2, 6, e.solid, 5);
            // L'élément arraché rejoint sa lame
            Fx.Model orb = Fx.model(aim, 0, 1, 12, List.of(new Fx.Part(e.solid, 0, 0, 0, 0.45, 0.45, 0.45), new Fx.Part(e.block, 0, 0, 0, 0.75, 0.75, 0.75)));
            Kit.repeat(0, 1, 11, i -> {
                if (!orb.alive()) return;
                if (i >= 10 || !Kit.alive(c) || !c.getWorld().equals(aim.getWorld())) { orb.remove(); if (Kit.alive(c)) Fx.rise(c, e.block, 7); return; }
                double x = (i + 1) / 10.0;
                orb.move(aim.clone().add(c.getLocation().add(0, 1, 0).toVector().subtract(aim.toVector()).multiply(x)).add(0, 4 * x * (1 - x), 0));
                if (i % 2 == 0) orb.pose(40 * i, 20 * i, 1, 2);
            });
            Kit.msg(c, "✦ Élément : " + e.label, e.color);
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit vers une rivière, des herbes ou un mur et en prend l'élément ; le Q est relancé et renforcé. Élément porté : +%.0f%% vitesse d'attaque, vitesse accrue hors combat et %.0f dégâts magiques sur les attaques et sorts de base.",
                    Kit.at(getLevel(), 15, 20, 25, 30, 35), Kit.at(getLevel(), 8, 16, 24, 32, 40) + 0.20 * s.getBonusAD() + 0.45 * s.getFinalAP());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_qiyana", "Audace", Material.FEATHER, AbilitySlot.E,
                    new double[]{11, 10, 9, 8, 7}, 6.5, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 90, 130, 170, 210) + 0.50 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 7.15);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.8f, 1.6f);
            double speed = 6 + s.getFinalMovementSpeed() / 100;
            Fx.trail(c, Material.YELLOW_STAINED_GLASS, (int) Math.ceil(Kit.flatDistance(c.getLocation(), e.getLocation()) / speed * 20));
            Kit.dashTo(c, e, speed, () -> {
                Fx.cut(e, Material.GOLD_BLOCK, 2);
                Kit.phys(c, e, dmg);
                strike(c, e, element);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fonce sur un ennemi : %.0f dégâts physiques.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_qiyana", "Tour de force suprême", Material.GOLDEN_HELMET, AbilitySlot.R,
                    new double[]{120, 120, 120}, 8.75, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(8.75, 2.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 200, 300) + 1.25 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), cap = Kit.at(getLevel(), 500, 750, 1000);
            Vector dir = Kit.facing(c);
            Location from = c.getLocation();
            Fx.slash(c, 2.6, 200, Material.YELLOW_STAINED_GLASS); // grand moulinet de l'anneau
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                // Mur de vent large de 2,8 blocs, à la vitesse exacte du souffle
                Location eye = c.getEyeLocation();
                Vector step = dir.clone();
                Fx.Model gust = Fx.model(eye, yaw(dir), 1, 12, gust());
                Kit.repeat(0, 1, 9, i -> { if (gust.alive()) gust.move(eye.clone().add(step.clone().multiply(Math.min(8.75, i + 1)))); });
                Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.8f, 1.4f);
                Kit.shotFrom(c, c.getEyeLocation(), dir, 8.75, 1.4, 20, true, null, null,
                        e -> Kit.push(e, dir, 3.75, 20, null),
                        (_, at) -> { gust.remove(); Kit.later(4, () -> shockwave(c, from, dir, at, dmg, cap)); });
            });
        }
        /** Croissants de vent emboîtés autour de l'anneau d'or. */
        private static List<Fx.Part> gust() {
            List<Fx.Part> l = new ArrayList<>();
            for (int i = -3; i <= 3; i++) {
                double x = 0.4 * i, z = -0.16 * i * i, h = 2.2 - 0.18 * i * i;
                l.add(new Fx.Part(Material.YELLOW_STAINED_GLASS, x, -0.4, z, 0.42, h, 0.3));
                l.add(new Fx.Part(Material.WHITE_STAINED_GLASS, x, -0.4, z - 0.6, 0.3, h * 0.7, 0.5));
            }
            l.add(new Fx.Part(Material.GOLD_BLOCK, 0, 0.35, 0.25, 1.1, 0.14, 0.14)); l.add(new Fx.Part(Material.GOLD_BLOCK, 0, -1.05, 0.25, 1.1, 0.14, 0.14));
            l.add(new Fx.Part(Material.GOLD_BLOCK, 0.6, -0.35, 0.25, 0.14, 1.3, 0.14)); l.add(new Fx.Part(Material.GOLD_BLOCK, -0.6, -0.35, 0.25, 0.14, 1.3, 0.14));
            return l;
        }
        /** Onde de choc : autour de chaque rivière, herbe ou mur traversé ou longé par le souffle. */
        private void shockwave(Player c, Location from, Vector dir, Location end, double dmg, double cap) {
            if (!c.isOnline() || !Kit.hasChampion(c)) return;
            double len = Kit.flatDistance(from, end) + 1; // +1 : le mur qui a arrêté le souffle
            Set<LivingEntity> hits = new LinkedHashSet<>();
            int blasts = 0;
            for (double x = 1; x <= len + 0.5; x += 1) {
                Location p = from.clone().add(dir.clone().multiply(x));
                Element e = nearestElement(p, 1.8);
                if (e == null) continue;
                Fx.spikes(p, 1.8, 5, e.solid, 6);
                if (blasts++ % 3 == 0) Fx.wave(p, 3, e.block, 9);
                hits.addAll(Kit.enemies(c, p, 3));
            }
            if (hits.isEmpty()) return;
            for (var e : hits) {
                double part = 0.10 * Kit.maxHp(e);
                if (Kit.isMonster(e)) part = Math.min(cap, part);
                double near = Math.min(1, Kit.flatDistance(c.getLocation(), e.getLocation()) / 8.75);
                Kit.phys(c, e, dmg + part);
                Kit.stun(e, (int) Math.round(20 - 10 * near)); // 1 s de près, 0,5 s au loin
                Kit.reveal(c, e, 15);
            }
            end.getWorld().playSound(end, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Souffle qui repousse les ennemis ; les rivières, herbes et murs touchés explosent : %.0f dégâts physiques + 10%% des PV max et étourdissement de 0,5 à 1 s.", dmg(s));
        }
    }
}
