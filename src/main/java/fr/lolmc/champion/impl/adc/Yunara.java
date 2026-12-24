package fr.lolmc.champion.impl.adc;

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
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Yunara, valeurs du wiki LoL. */
public final class Yunara extends BaseChampion {

    // Déchaînement spirituel : cumuls gagnés en attaquant (8 au plus), puis 5 s d'attaques qui se propagent
    private int unleash = 0;
    private long unleashUntil = 0, spreadUntil = 0;
    private double appliedAS = 0;

    // Transe : pendant 15 s, W et E sont remplacés
    private BaseAbility normalW, normalE, tranceW, tranceE;
    private BukkitTask trance;
    private Fx.Model beads, halo; // perles du Déchaînement, auréole de la Transe

    private static final Material SPIRIT = Material.LIGHT_BLUE_STAINED_GLASS;
    /** Roue de perles : la perle de l'Arc du jugement, posée à plat. */
    private static final List<Part> WHEEL = wheel();
    private static List<Part> wheel() {
        List<Part> l = new ArrayList<>(circle(Material.QUARTZ_BLOCK, 8, 0.55, 0, 0.2));
        l.addAll(circle(Material.GOLD_BLOCK, 4, 0.3, 0, 0.12));
        l.add(new Part(Material.SEA_LANTERN, 0, 0, 0, 0.36, 0.36, 0.36, 0.78));
        l.add(new Part(SPIRIT, 0, 0, 0, 1.2, 0.1, 1.2));
        return l;
    }
    /** Auréole de perles dans le dos et longs rubans spirituels. */
    private static final List<Part> HALO = halo();
    private static List<Part> halo() {
        List<Part> l = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            double a = 2 * Math.PI * i / 10;
            l.add(new Part(i % 2 == 0 ? Material.QUARTZ_BLOCK : Material.GOLD_BLOCK, 0.95 * Math.cos(a), 1.75 + 0.95 * Math.sin(a), -0.55, 0.2, 0.2, 0.14));
        }
        l.add(new Part(SPIRIT, 1.0, 1.1, -0.7, 0.3, 1.8, 0.1, 0.3)); l.add(new Part(SPIRIT, -1.0, 1.1, -0.7, 0.3, 1.8, 0.1, 0.3));
        return l;
    }

    public Yunara() {
        super("yunara", "Yunara", ChampionRole.ADC,
                new ChampionStats(590, 55, 0, 25, 33, 0.65, 0, 325, 4, 4));
        getStats().setGrowthStats(110, 3, 4.4, 1.1, 0.02, 0.55);
        setLolAttackRange(575);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(4, ResourceSystem.ResourceType.MANA, 275, 45, 7.5, 0.75);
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
    /** Perles en orbite tant que les attaques se propagent. */
    private void showBeads(Player c, int ticks) {
        if (beads != null) beads.remove();
        beads = attach(c, 1, 1, 7, ticks, WHEEL.stream().filter(p -> p.block() == Material.QUARTZ_BLOCK)
                .map(p -> new Part(p.block(), p.x() * 2, p.y(), p.z() * 2, 0.24, 0.24, 0.24)).toList());
    }
    private boolean spreading() { return System.currentTimeMillis() < spreadUntil; }

    private void refreshAS() {
        double as = spreading() ? Kit.at(getLevelSystem().getAbilityRank(1), 0.20, 0.30, 0.40, 0.50, 0.60) : 0;
        if (as != appliedAS) { getStats().addBonusAttackSpeed(as - appliedAS); appliedAS = as; }
    }

    private double qOnHit(int rank) { return Kit.at(rank, 3, 8, 13, 18, 23) + 0.20 * getStats().getFinalAP(); }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        while (unleash > 0 && now > unleashUntil) { unleash--; unleashUntil += 500; } // un cumul perdu toutes les 0,5 s
        refreshAS();
    }

    @Override public void onDeath(Player self, Player killer) {
        unleash = 0;
        endTrance(self);
        spreadUntil = 0;
        refreshAS();
    }

    class AA extends BasicAttackAbility {
        AA() { super("yunara", Material.PRISMARINE_CRYSTALS, 7.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            // Passif Serment aux Terres premières : les critiques infligent des dégâts magiques en plus
            if (ItemEffects.lastAttackCrit) Kit.magic(c, t, dmg * (0.10 + 0.10 * s.getFinalAP() / 100));
            int rank = Kit.rank(c, 1);
            if (rank <= 0) return;
            boolean spread = spreading();
            double magic = qOnHit(rank) * (spread ? 2 : 1);
            Kit.magic(c, t, magic);
            if (!spread) {
                boolean full = unleash >= 8;
                unleash = Math.min(8, unleash + (Kit.isChampion(t) ? 2 : 1));
                unleashUntil = System.currentTimeMillis() + 6000;
                if (!full && unleash >= 8) Fx.rise(c, Material.YELLOW_STAINED_GLASS, 6);
                if (!full && unleash >= 8) Kit.msg(c, "✨ Déchaînement spirituel prêt !", NamedTextColor.AQUA);
                return;
            }
            for (var e : Kit.enemies(c, t.getLocation(), 3.5)) {
                if (e.equals(t)) continue;
                boolean weak = Kit.isMinion(e) && Kit.hpRatio(e) < 0.30;
                Kit.phys(c, e, 0.30 * dmg * (weak ? 2.5 : 1));
                if (Kit.alive(e)) Kit.magic(c, e, 0.30 * magic);
                Fx.link(t, e, SPIRIT, 0.14, 6); // l'attaque se propage de la cible aux voisins
                Fx.cut(e, SPIRIT, 1);
            }
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_yunara", "Déchaînement spirituel", Material.HEART_OF_THE_SEA, AbilitySlot.Q,
                    new double[]{0, 0, 0, 0, 0}, 0, 0, DamageType.MAGICAL);
            resourceCost = 30;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (spreading() || unleash < 8) {
                cancelCast();
                Kit.msg(c, spreading() ? "Déjà actif" : "Déchaînement : " + unleash + "/8 (attaque pour en gagner)", NamedTextColor.GRAY);
                return;
            }
            unleash = 0;
            spreadUntil = System.currentTimeMillis() + 5000;
            refreshAS();
            showBeads(c, 100);
            Fx.wave(c.getLocation(), 1.6, SPIRIT, 9);
            Fx.rise(c, SPIRIT, 8);
            Kit.sound(c, Sound.BLOCK_CONDUIT_ACTIVATE, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : attaques +%.0f dégâts magiques. Actif (8 cumuls, gagnés en attaquant) : 5 s de vitesse d'attaque (+%.0f%%), bonus doublé et 30%% des dégâts propagés aux ennemis proches.",
                    qOnHit(getLevel()), Kit.at(getLevel(), 20, 30, 40, 50, 60));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_yunara", "Arc du jugement", Material.PRISMARINE_SHARD, AbilitySlot.W,
                    new double[]{10, 10, 10, 10, 10}, 11.5, 0, DamageType.MAGICAL);
            resourceCost = 60;
            previewLine(11.5, 1.2);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 55, 95, 135, 175, 215) + 0.85 * s.getBonusAD() + 0.50 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), minion = Kit.at(getLevel(), 0.50, 0.625, 0.75, 0.875, 1);
            int windup = (int) Math.round(9 - 4.5 * Math.min(1, s.getBonusAttackSpeedRatio()));
            Kit.slow(c, 0.99, windup); // lancement de 0,45 à 0,225 s selon la vitesse d'attaque
            attach(c, 1.3, 0.7, 40, windup, WHEEL);
            Kit.later(windup, () -> {
                if (!Kit.alive(c)) return;
                Fx.Model bead = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 11.5, 21.5, 1, 45, WHEEL);
                Kit.shot(c, 11.5, 0.6, 21.5, true, null, e -> {
                    Kit.magic(c, e, dmg * (Kit.isMinion(e) ? minion : 1));
                    Fx.cut(e, SPIRIT, 2);
                    Kit.slowDecaying(e, 0.99, 30);
                }, (hit, end) -> { // la perle s'agrandit et tourne sur place pendant 1 s
                    bead.remove();
                    Location at = end.clone().subtract(0, 1, 0);
                    Fx.Model big = Fx.model(end, 0, 1, 22, WHEEL);
                    Kit.repeat(0, 1, 20, i -> big.pose(45 * i, 0, Math.min(2.4, 1 + 0.35 * i), 1));
                    Kit.zone(c, at, 1.5, 20, 5, SPIRIT, l -> {
                        for (var e : l) Kit.magic(c, e, 0.15 * dmg * (Kit.isMinion(e) ? minion : 1));
                    });
                });
                Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 0.8f, 1.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Perle tournoyante : %.0f dégâts magiques et ralentissement de 99%% dégressif (1,5 s), puis %.0f toutes les 0,25 s pendant 1 s au point d'arrivée.", dmg(s), 0.15 * dmg(s));
        }
    }

    /** Transe : l'Arc du jugement devient un rayon. */
    class W2 extends BaseAbility {
        W2() {
            super("w2_yunara", "Arc de la ruine", Material.PRISMARINE_BRICKS, AbilitySlot.W,
                    new double[]{10, 10, 10, 10, 10}, 11.5, 0, DamageType.MAGICAL);
            resourceCost = 60;
            previewLine(11.5, 1.2);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevelSystem().getAbilityRank(4), 160, 320, 480) + 1.20 * s.getBonusAD() + 0.75 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int windup = (int) Math.round(12 - 3 * Math.min(1, s.getBonusAttackSpeedRatio()));
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.99, windup); // lancement de 0,6 à 0,45 s selon la vitesse d'attaque
            strip(c.getLocation(), dir, 11.5, 1.2, SPIRIT, Material.GOLD_BLOCK, windup + 2);
            attach(c, 1.3, 1, 40, windup, WHEEL);
            Kit.later(windup, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation();
                Fx.beam(from.clone().add(0, 1, 0), dir, 11.5, 1.2, Material.SEA_LANTERN, SPIRIT, 12);
                for (int k = 1; k <= 4; k++) Fx.wave(from.clone().add(dir.clone().multiply(2.6 * k)), 0.8, Material.WHITE_STAINED_GLASS, 8);
                for (var e : Kit.inLine(c, from, dir, 11.5, 0.6)) {
                    Kit.magic(c, e, dmg);
                    Kit.slowDecaying(e, 0.99, 20);
                    Kit.reveal(c, e, 20);
                }
                Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.7f, 1.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rayon : %.0f dégâts magiques à tous les ennemis touchés et ralentissement de 99%% dégressif (1 s).", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_yunara", "Célérité des kanmei", Material.FEATHER, AbilitySlot.E,
                    new double[]{9, 9, 9, 9, 9}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 40;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double ms = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            Kit.repeat(0, 5, 6, i -> { // moitié plus vite face à un champion ennemi
                if (Kit.alive(c)) Kit.speed(c, Kit.aimedChampion(c, 20) != null ? ms * 1.5 : ms, 5);
            });
            Fx.trail(c, SPIRIT, 30);
            Fx.rise(c, Material.WHITE_STAINED_GLASS, 5);
            Kit.sound(c, Sound.ENTITY_BREEZE_JUMP, 0.8f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            double ms = Kit.at(getLevel(), 30, 35, 40, 45, 50);
            return String.format("+%.0f%% de vitesse pendant 1,5 s, +%.0f%% en faisant face à un champion ennemi.", ms, ms * 1.5);
        }
    }

    /** Transe : l'accélération devient une ruée. */
    class E2 extends BaseAbility {
        E2() {
            super("e2_yunara", "Ombres ineffables", Material.PHANTOM_MEMBRANE, AbilitySlot.E,
                    new double[]{9, 9, 9, 9, 9}, 4.5, 0, DamageType.PHYSICAL);
            resourceCost = 40;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dist = Math.clamp(Kit.flatDistance(c.getLocation(), Kit.ground(c, 4.5)), 2.25, 4.5);
            Fx.sphere(c.getLocation().add(0, 1, 0), 0.9, SPIRIT, 9); // silhouette laissée au départ
            Fx.trail(c, SPIRIT, 9);
            Kit.dashForward(c, dist, Kit.at(Kit.rank(c, 4), 13.5, 15, 16.5), null);
            Kit.sound(c, Sound.ENTITY_BREEZE_SLIDE, 0.8f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Ruée de 2,25 à 4,5 blocs vers le point visé.";
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_yunara", "Transe", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{100, 90, 80}, 0, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endTrance(c);
            if (tranceW == null) { tranceW = new W2(); tranceE = new E2(); }
            normalW = getAbility(2); normalE = getAbility(3);
            swap(c, normalW, tranceW, normalE, tranceE);
            if (getLevelSystem().getAbilityRank(1) > 0) spreadUntil = System.currentTimeMillis() + 15000;
            refreshAS();
            trance = Kit.later(300, () -> endTrance(c));
            if (spreading()) showBeads(c, 300);
            halo = attach(c, 0, 1, 0, 300, HALO);
            Fx.explode(c.getLocation(), 3, SPIRIT, Material.QUARTZ_BLOCK);
            Fx.pillar(c.getLocation(), 1.6, 8, SPIRIT, 24);
            Fx.rise(c, Material.YELLOW_STAINED_GLASS, 8);
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Transe de 15 s : Déchaînement spirituel actif, W devient un rayon (%.0f dégâts magiques) et E une ruée.",
                    Kit.at(getLevel(), 160, 320, 480) + 1.20 * s.getBonusAD() + 0.75 * s.getFinalAP());
        }
    }

    /** Change W (80 % de la recharge restante en moins) et E (recharge remise à zéro). */
    private void swap(Player c, BaseAbility oldW, BaseAbility newW, BaseAbility oldE, BaseAbility newE) {
        double left = 0.20 * oldW.getRemainingCooldown(c);
        newW.resetCooldown(c);
        newE.resetCooldown(c);
        newW.setLevel(getLevelSystem().getAbilityRank(2));
        newE.setLevel(getLevelSystem().getAbilityRank(3));
        if (left > 0.05) {
            newW.triggerCooldown(c, getStats());
            newW.reduceCooldown(c, newW.getRemainingCooldown(c) - left);
        }
        setAbility(2, newW);
        setAbility(3, newE);
        refreshSlot(c, 2);
        refreshSlot(c, 3);
    }

    private void endTrance(Player c) {
        if (trance == null) return;
        trance.cancel();
        trance = null;
        if (halo != null) { halo.remove(); halo = null; }
        if (c.isOnline()) swap(c, tranceW, normalW, tranceE, normalE);
        else { setAbility(2, normalW); setAbility(3, normalE); }
    }
}
