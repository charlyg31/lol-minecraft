package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Sejuani, valeurs du wiki LoL. */
public final class Sejuani extends BaseChampion {

    // Passif Fureur du nord : armure de givre (tient 3 s après le premier coup reçu) et brise-glace
    private double armorGiven = 0, mrGiven = 0;
    private boolean frostArmor = false;
    private long lastHit = 0, breaksAt = 0;
    private final Map<UUID, Long> frozen = new HashMap<>();
    private final Stacks frost = new Stacks(4, 5000);
    private final Map<UUID, Long> frostImmune = new HashMap<>();
    private final Map<UUID, List<Display>> frostMarks = new HashMap<>(); // 4 cumuls : cible prête pour Permafrost

    /** Tête de sanglier de Crin d'acier, bardée de glace. */
    private static final List<Fx.Part> BOAR = List.of(
            new Fx.Part(Material.BROWN_TERRACOTTA, 0, 0.9, 1.0, 1.0, 0.95, 0.9), new Fx.Part(Material.BROWN_CONCRETE, 0, 0.7, 1.65, 0.6, 0.5, 0.5),
            new Fx.Part(Material.PINK_TERRACOTTA, 0, 0.72, 1.93, 0.45, 0.3, 0.1), new Fx.Part(Material.PACKED_ICE, 0, 1.45, 1.0, 0.8, 0.25, 0.9, 0.25),
            new Fx.Part(Material.BLUE_ICE, 0.45, 0.8, 1.95, 0.14, 0.16, 0.7, -0.6), new Fx.Part(Material.BLUE_ICE, -0.45, 0.8, 1.95, 0.14, 0.16, 0.7, -0.6),
            new Fx.Part(Material.BLACK_CONCRETE, 0.51, 1.05, 1.3, 0.04, 0.14, 0.14), new Fx.Part(Material.BLACK_CONCRETE, -0.51, 1.05, 1.3, 0.04, 0.14, 0.14));
    /** Bola : deux masses de glace reliées par une chaîne. */
    private static final List<Fx.Part> BOLA = List.of(
            new Fx.Part(Material.BLUE_ICE, 0.95, 0, 0, 0.75, 0.75, 0.75, 0.6), new Fx.Part(Material.BLUE_ICE, -0.95, 0, 0, 0.75, 0.75, 0.75, 0.6),
            new Fx.Part(Material.PACKED_ICE, 0.95, 0, 0, 0.3, 1.1, 0.3), new Fx.Part(Material.PACKED_ICE, -0.95, 0, 0, 0.3, 1.1, 0.3),
            new Fx.Part(Material.PACKED_ICE, 0.95, 0, 0, 0.3, 0.3, 1.1), new Fx.Part(Material.PACKED_ICE, -0.95, 0, 0, 0.3, 0.3, 1.1),
            new Fx.Part(Material.IRON_BLOCK, 0, 0, 0, 1.3, 0.12, 0.12), new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, 0, 0.4, 0.4, 0.4));
    /** Gangue de glace autour d'une cible gelée. */
    private static final List<Fx.Part> ICE = List.of(
            new Fx.Part(Material.ICE, 0, 0.95, 0, 1.15, 1.9, 1.15), new Fx.Part(Material.PACKED_ICE, 0.55, 0.35, 0.3, 0.35, 0.9, 0.35, 0.3),
            new Fx.Part(Material.PACKED_ICE, -0.5, 0.45, -0.35, 0.35, 1.1, 0.35, -0.3), new Fx.Part(Material.BLUE_ICE, -0.45, 0.25, 0.5, 0.3, 0.7, 0.3, 0.35),
            new Fx.Part(Material.BLUE_ICE, 0.4, 0.3, -0.55, 0.3, 0.8, 0.3, -0.35));

    /** Modèle collé à une unité ({@code spin} : degrés par tick, 0 = tourné comme elle) ; retiré si elle meurt, devient invisible ou si {@code keep} est faux. */
    private static void wear(Fx.Model m, LivingEntity e, int ticks, double scale, double spin, java.util.function.BooleanSupplier keep) {
        Kit.repeat(0, 1, ticks + 1, i -> {
            if (!m.alive()) return;
            if (i >= ticks || !Kit.alive(e) || e instanceof Player p && fr.lolmc.champion.kit.Stealth.is(p) || !keep.getAsBoolean()) { m.remove(); return; }
            m.move(e.getLocation());
            if (i % 2 == 0) m.pose(spin == 0 ? e.getLocation().getYaw() : i * spin, 0, scale, 2);
        });
    }

    /** Modèle qui avance comme un projectile, jusqu'à ce que {@code over[0]} soit vrai. */
    private static void escort(Fx.Model m, Location from, Vector dir, double speed, double range, double spin, boolean[] over) {
        Vector d = dir.clone().normalize(); double yaw = Math.toDegrees(Math.atan2(-d.getX(), d.getZ()));
        int n = (int) Math.ceil(range / speed * 20) + 1;
        Kit.repeat(0, 1, n, i -> {
            if (over[0] || i == n - 1) { m.remove(); return; }
            m.move(from.clone().add(d.clone().multiply(Math.min(range, (i + 1) * speed / 20))));
            if (i % 2 == 0) m.pose(yaw + i * spin, 0, 1, 2);
        });
    }

    /** Bande teintée au sol : annonce exacte d'un coup en ligne. */
    private static Fx.Model lane(Location from, Vector dir, double length, double width, Material m, int ticks) {
        return Fx.model(from, yaw(dir), 1, ticks, List.of(new Fx.Part(m, 0, 0.06, length / 2, width, 0.04, length)));
    }
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }

    public Sejuani() {
        super("sejuani", "Sejuani", ChampionRole.JUNGLE,
                new ChampionStats(630, 66, 0, 34, 32, 0.688, 0, 340, 2.8, 8.5));
        getStats().setGrowthStats(114, 4, 5.45, 2.05, 0.035, 1);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 400, 40, 7, 0.7);
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        if (!frostArmor && now - lastHit > Kit.byLevel(c, 12, 6) * 1000) {
            frostArmor = true; breaksAt = 0;
            armorGiven = 10 + 0.75 * getStats().getBonusArmor();
            mrGiven = 10 + 0.75 * getStats().getBonusMagicResistValue();
            getStats().addBonusArmor(armorGiven); getStats().addBonusMR(mrGiven);
            Kit.msg(c, "❄ Armure de givre", NamedTextColor.AQUA);
            if (Kit.alive(c)) Fx.shield(c, Material.LIGHT_BLUE_STAINED_GLASS, 16);
        }
        if (!frostArmor) return;
        if (breaksAt > 0 && now >= breaksAt) { removeFrostArmor(c); return; }
        LolPlugin.getInstance().getCCManager().clearSlows(c.getUniqueId()); // insensible aux ralentissements
    }

    @Override public void onDamageTaken(Player c, Player attacker, double taken, boolean ability) {
        if (attacker == null && taken < 40) return; // petits sbires et petits monstres
        lastHit = System.currentTimeMillis();
        if (frostArmor && breaksAt == 0) breaksAt = lastHit + 3000;
    }

    @Override public void onDeath(Player c, Player killer) {
        removeFrostArmor(c);
        for (var l : frostMarks.values()) Fx.clear(l);
        frostMarks.clear();
    }

    private void removeFrostArmor(Player c) {
        if (!frostArmor) return;
        frostArmor = false; breaksAt = 0;
        if (Kit.alive(c)) Fx.scatter(c.getLocation().add(0, 0.8, 0), 1.4, Material.PACKED_ICE, 10);
        getStats().addBonusArmor(-armorGiven); getStats().addBonusMR(-mrGiven);
    }

    private void freeze(LivingEntity t, int ticks) {
        Kit.stun(t, ticks);
        long ms = LolPlugin.getInstance().getCCManager().immobileRemainingMs(t.getUniqueId());
        if (ms <= 0) return;
        frozen.put(t.getUniqueId(), System.currentTimeMillis() + Math.min(ms, ticks * 50L));
        // Bloc de glace tant que la cible est gelée
        wear(Fx.model(t.getLocation(), 0, 1, ticks + 2, ICE), t, (int) Math.min(ticks, ms / 50), 1, 0.01, () -> Kit.immobilized(t));
    }
    private boolean isFrozen(LivingEntity t) { return frozen.getOrDefault(t.getUniqueId(), 0L) > System.currentTimeMillis(); }

    /** Brise-glace : le prochain coup sur une cible gelée inflige 10 % de ses PV max. */
    private void icebreak(Player c, LivingEntity t) {
        Long until = frozen.remove(t.getUniqueId());
        if (until == null || until < System.currentTimeMillis()) return;
        double dmg = 0.10 * Kit.maxHp(t);
        Kit.magic(c, t, Kit.isEpic(t) ? Math.min(250, dmg) : dmg);
        Fx.scatter(t.getLocation().add(0, 0.8, 0), 1.6, Material.BLUE_ICE, 12);
        c.getWorld().playSound(t.getLocation(), Sound.BLOCK_GLASS_BREAK, 1f, 0.7f);
    }

    private void addFrost(Player c, LivingEntity t) {
        if (Kit.rank(c, 3) <= 0 || !(Kit.isChampion(t) || Kit.isMonster(t)) || isFrozen(t)
                || frostImmune.getOrDefault(t.getUniqueId(), 0L) > System.currentTimeMillis()) return;
        if (frost.add(t) < 4) return;
        frostMarks.values().removeIf(l -> l.stream().noneMatch(Display::isValid));
        var old = frostMarks.put(t.getUniqueId(), Fx.itemOn(t, Material.BLUE_ICE, 2.6, 0.6, 100)); // comme les cumuls : 5 s
        if (old != null) Fx.clear(old);
    }

    class AA extends BasicAttackAbility {
        AA() { super("sejuani", Material.MACE, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            icebreak(c, t);
            addFrost(c, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_sejuani", "Assaut arctique", Material.PACKED_ICE, AbilitySlot.Q,
                    new double[]{18, 16.5, 15, 13.5, 12}, 6.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewLine(6.5, 1.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 90, 140, 190, 240, 290) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            boolean[] over = {false};
            wear(Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 16, BOAR), c, 14, 1, 0, () -> !over[0]);
            Fx.trail(c, Material.PACKED_ICE, 13);
            Kit.dashThrough(c, Kit.facing(c), 6.5, 10, 0.75, e -> {
                Fx.spikes(e.getLocation(), 0.8, 5, Material.PACKED_ICE, 6);
                icebreak(c, e);
                Kit.magic(c, e, dmg);
                if (!Kit.isEpic(e)) Kit.knockup(e, 10);
                return Kit.isChampion(e); // s'arrête sur un champion
            }, () -> {
                over[0] = true;
                Fx.wave(c.getLocation(), 1.5, Material.LIGHT_BLUE_STAINED_GLASS, 7);
            });
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 0.8f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge : %.0f dégâts magiques et projette les ennemis traversés. S'arrête sur le premier champion.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_sejuani", "Colère de l'hiver", Material.BLUE_ICE, AbilitySlot.W,
                    new double[]{9, 8, 7, 6, 5}, 6, 0, DamageType.PHYSICAL);
            resourceCost = 60;
            previewLine(6, 1.5);
        }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 5, 15, 25, 35, 45) + 0.30 * s.getFinalAP() + 0.04 * s.getFinalMaxHP(); }
        private double second(ChampionStats s) { return Kit.at(getLevel(), 5, 25, 45, 65, 85) + 0.60 * s.getFinalAP() + 0.08 * s.getFinalMaxHP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double d1 = first(s), d2 = second(s);
            var dir = Kit.facing(c);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Fx.slash(c, 6, 70, Material.PACKED_ICE);
                Fx.slash(c, 3.5, 70, Material.LIGHT_BLUE_STAINED_GLASS);
                for (var e : Kit.cone(c, 6, 70)) {
                    icebreak(c, e);
                    Kit.phys(c, e, d1);
                    addFrost(c, e);
                    if (!Kit.isChampion(e)) Kit.knockback(e, c.getLocation(), 1.5, 8);
                }
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
            });
            // Elle peut marcher pendant ses coups : la bande du second coup part toujours d'elle
            Fx.Model line = lane(c.getLocation(), dir, 6, 1.5, Material.LIGHT_BLUE_STAINED_GLASS, 21);
            Kit.repeat(0, 1, 20, i -> { if (Kit.alive(c)) line.move(c.getLocation()); else line.remove(); });
            Kit.later(20, () -> {
                line.remove();
                if (!Kit.alive(c)) return;
                Fx.thrust(c.getLocation().add(0, 0.9, 0), dir, 6, 1, Material.BLUE_ICE);
                Fx.crack(c.getLocation(), dir, 6, Material.PACKED_ICE, 8);
                Fx.scatter(c.getLocation().add(dir.clone().multiply(5.5)), 1.2, Material.BLUE_ICE, 8);
                for (var e : Kit.inLine(c, c.getLocation(), dir, 6, 0.75)) {
                    icebreak(c, e);
                    Kit.phys(c, e, d2);
                    Kit.slow(e, 0.75, 5);
                    addFrost(c, e);
                }
                Kit.sound(c, Sound.BLOCK_GLASS_BREAK, 1f, 0.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Deux coups de fléau : %.0f dégâts physiques en cône puis %.0f en ligne avec un ralentissement de 75%%. Chaque coup pose du Givre.", first(s), second(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_sejuani", "Permafrost", Material.SNOWBALL, AbilitySlot.E,
                    new double[]{1.5, 1.5, 1.5, 1.5, 1.5}, 11, 0, DamageType.MAGICAL);
            resourceCost = 20;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 55, 105, 155, 205, 255) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            // Cible à 4 cumuls la plus proche du viseur
            LivingEntity best = null; double bestDot = -2;
            for (var e : Kit.enemies(c, c.getLocation(), 11)) {
                if (!frost.isMax(e) || !c.canSee(e)) continue;
                double dot = Kit.toward(c.getLocation(), e.getLocation()).dot(Kit.facing(c));
                if (dot > bestDot) { bestDot = dot; best = e; }
            }
            if (best == null) { cancelCast(); Kit.msg(c, "Aucune cible avec 4 cumuls de Givre", NamedTextColor.GRAY); return; }
            LivingEntity e = best;
            double dmg = dmg(s);
            frost.consume(e);
            var mark = frostMarks.remove(e.getUniqueId());
            if (mark != null) Fx.clear(mark);
            Fx.link(c, e, Material.LIGHT_BLUE_STAINED_GLASS, 0.15, 5);
            frostImmune.values().removeIf(u -> u < System.currentTimeMillis());
            frostImmune.put(e.getUniqueId(), System.currentTimeMillis() + 8000);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.later(5, () -> {
                if (!Kit.alive(c) || !Kit.isEnemy(c, e)) return;
                icebreak(c, e);
                Kit.magic(c, e, dmg);
                freeze(e, 20);
                Fx.spikes(e.getLocation(), 1.1, 8, Material.BLUE_ICE, 14);
                c.getWorld().playSound(e.getLocation(), Sound.BLOCK_GLASS_BREAK, 1f, 0.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : attaques et Colère de l'hiver posent du Givre (4 cumuls). Actif : une cible à 4 cumuls subit %.0f dégâts magiques et est étourdie 1 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_sejuani", "Prison de glace", Material.PRISMARINE_CRYSTALS, AbilitySlot.R,
                    new double[]{120, 105, 90}, 13, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(13, 2.4);
        }
        private double near(ChampionStats s) { return Kit.at(getLevel(), 125, 150, 175) + 0.40 * s.getFinalAP(); }
        private double far(ChampionStats s) { return Kit.at(getLevel(), 200, 300, 400) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double near = near(s), far = far(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location start = c.getEyeLocation();
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.6f);
                LivingEntity[] struck = new LivingEntity[1];
                boolean[] over = {false};
                escort(Fx.model(start, start.getYaw(), 1, 20, BOLA), start, start.getDirection(), 16, 13, 22, over);
                Kit.shotFrom(c, start, start.getDirection(), 13, 1.2, 16, false, null, Kit::isChampion, e -> {
                    boolean full = e.getLocation().distance(start) >= 4.25;
                    struck[0] = e;
                    icebreak(c, e);
                    Kit.magic(c, e, full ? far : near);
                    freeze(e, full ? 30 : 20);
                    Kit.reveal(c, e, 40);
                }, (hit, end) -> { over[0] = true; Fx.scatter(end, 1.5, Material.BLUE_ICE, 10); if (end.distance(start) >= 4.25) storm(c, end.clone().subtract(0, 1.2, 0), far, struck[0]); });
            });
        }
        /** Tempête de givre : ralentit 2 s puis éclate. */
        private void storm(Player c, Location at, double dmg, LivingEntity struck) {
            Kit.reveal(c, at, 4.5, 40);
            Fx.spikes(at, 4.3, 12, Material.PACKED_ICE, 36);
            Fx.tornado(at, 1.8, 4, Material.LIGHT_BLUE_STAINED_GLASS, 38);
            at.getWorld().playSound(at, Sound.ENTITY_PLAYER_HURT_FREEZE, 1f, 0.6f);
            Kit.zone(c, at, 4.5, 40, 5, Material.LIGHT_BLUE_STAINED_GLASS, l -> { for (var e : l) if (e != struck) Kit.slow(e, 0.30, 8); });
            Kit.later(40, () -> {
                if (!Kit.hasChampion(c)) return;
                Fx.explode(at, 4.5, Material.LIGHT_BLUE_STAINED_GLASS, Material.BLUE_ICE);
                Fx.spikes(at, 3.5, 12, Material.BLUE_ICE, 8);
                for (var e : Kit.enemies(c, at, 4.5)) {
                    if (e == struck) continue;
                    icebreak(c, e);
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, 0.80, 20);
                }
                at.getWorld().playSound(at, Sound.BLOCK_GLASS_BREAK, 1f, 0.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bola de glace : %.0f dégâts magiques et étourdit 1 s. Après 4 blocs : %.0f dégâts, étourdit 1,5 s "
                    + "et crée une tempête qui ralentit puis inflige %.0f dégâts.", near(s), far(s), far(s));
        }
    }
}
