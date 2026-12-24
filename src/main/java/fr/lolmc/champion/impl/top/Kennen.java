package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stacks;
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

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Kennen, valeurs du wiki LoL. */
public final class Kennen extends BaseChampion {

    // Passif Marque de tempête : 3 marques étourdissent et rendent 25 d'énergie
    private final Stacks marks = new Stacks(3, 6000);
    private final Map<UUID, Long> stunnedUntil = new HashMap<>();  // étourdi il y a moins de 6 s : 0,5 s seulement
    private final Map<UUID, Long> stormImmune = new HashMap<>();   // plus de marque du Maelström pendant 6 s
    private int surge = 4;                                         // attaques accumulées pour le passif de Surtension
    private long stormUntil = 0;
    // Vitesse d'attaque après Rush foudroyant
    private double rushAS = 0;
    private long rushASUntil = 0;

    // Modèles : shuriken, boule de foudre, nuages d'orage
    private static final Material BOLT = Material.YELLOW_STAINED_GLASS, STORM = Material.LIGHT_BLUE_STAINED_GLASS;
    private static final List<Part> SHURIKEN = List.of(
            new Part(Material.IRON_BLOCK, 0, 0, 0, 0.3, 0.12, 0.3), new Part(BOLT, 0, 0, 0, 0.5, 0.06, 0.5),
            new Part(Material.IRON_BLOCK, 0.36, 0, 0.08, 0.5, 0.08, 0.16), new Part(Material.IRON_BLOCK, -0.36, 0, -0.08, 0.5, 0.08, 0.16),
            new Part(Material.IRON_BLOCK, -0.08, 0, 0.36, 0.16, 0.08, 0.5), new Part(Material.IRON_BLOCK, 0.08, 0, -0.36, 0.16, 0.08, 0.5));
    private static final List<Part> SPARK = List.of(
            new Part(BOLT, 0, 0, 0, 1.3, 1.7, 1.3, 0.3), new Part(STORM, 0, 0, 0, 1.0, 2.0, 1.0),
            new Part(Material.GOLD_BLOCK, 0.95, 0.5, 0, 0.1, 0.1, 0.7, 0.6), new Part(Material.GOLD_BLOCK, -0.95, -0.3, 0, 0.1, 0.1, 0.7, -0.6),
            new Part(Material.GOLD_BLOCK, 0, 0.2, 0.95, 0.7, 0.1, 0.1), new Part(Material.GOLD_BLOCK, 0, -0.6, -0.95, 0.7, 0.1, 0.1));
    private static final List<Part> CLOUDS = List.of(
            new Part(Material.GRAY_WOOL, 3.4, 0, 0, 1.6, 0.6, 2.4), new Part(Material.LIGHT_GRAY_WOOL, 3.2, 0.35, 0.3, 1.0, 0.5, 1.4),
            new Part(Material.GRAY_WOOL, -3.4, 0.1, 0, 1.6, 0.6, 2.4), new Part(Material.LIGHT_GRAY_WOOL, -3.2, 0.45, -0.3, 1.0, 0.5, 1.4),
            new Part(Material.GRAY_WOOL, 0, 0.05, 3.4, 2.4, 0.6, 1.6), new Part(Material.LIGHT_GRAY_WOOL, 0.3, 0.4, 3.2, 1.4, 0.5, 1.0),
            new Part(Material.GRAY_WOOL, 0, 0.15, -3.4, 2.4, 0.6, 1.6), new Part(Material.LIGHT_GRAY_WOOL, -0.3, 0.5, -3.2, 1.4, 0.5, 1.0),
            new Part(STORM, 0, 0, 0, 5.0, 0.12, 0.3), new Part(STORM, 0, 0, 0, 0.3, 0.12, 5.0));

    public Kennen() {
        super("kennen", "Kennen", ChampionRole.TOP,
                new ChampionStats(580, 48, 0, 29, 30, 0.625, 0, 335, 5.5, 5.5));
        getStats().setGrowthStats(98, 3.75, 4.95, 1.3, 0.034, 0.65);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.ENERGY, 200, 0, 50, 0);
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

    private void mark(Player c, LivingEntity t, boolean storm) {
        long now = System.currentTimeMillis();
        UUID id = t.getUniqueId();
        if (storm && stormImmune.getOrDefault(id, 0L) > now) return;
        int n = marks.add(t);
        if (n == 2) Fx.itemOn(t, Material.NETHER_STAR, 2.7, 0.6, 40); // la prochaine marque étourdit
        if (n < 3) return;
        marks.consume(t);
        if (storm) stormImmune.put(id, now + 6000);
        Kit.stun(t, stunnedUntil.getOrDefault(id, 0L) > now ? 10 : 25);
        stunnedUntil.put(id, now + 6000);
        Kit.resource(c, 25);
        Fx.sphere(t.getLocation().add(0, 1, 0), 0.9, BOLT, 14);
        Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.6f, 1.6f);
    }

    private void dropRushAS() {
        if (rushAS != 0) { getStats().addBonusAttackSpeed(-rushAS); rushAS = 0; }
    }

    @Override public void onTick(Player self) {
        if (rushAS != 0 && System.currentTimeMillis() >= rushASUntil) dropRushAS();
    }
    @Override public void onDeath(Player self, Player killer) { surge = 4; stormUntil = 0; dropRushAS(); }

    class AA extends BasicAttackAbility {
        AA() { super("kennen", Material.NETHER_STAR, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (rushAS != 0 && ItemEffects.lastAttackCrit) // un critique prolonge le bonus d'une seconde
                rushASUntil = Math.min(System.currentTimeMillis() + 5000, rushASUntil + 1000);
            int r = getLevelSystem().getAbilityRank(2);
            if (r <= 0) return;
            if (surge < 4) { surge++; return; }
            surge = 0;
            Kit.magic(c, t, Kit.at(r, 35, 45, 55, 65, 75) + Kit.at(r, 0.8, 0.9, 1.0, 1.1, 1.2) * s.getBonusAD() + 0.35 * s.getFinalAP());
            Fx.cut(t, BOLT, 2);
            mark(c, t, false);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_kennen", "Shuriken foudroyant", Material.PRISMARINE_SHARD, AbilitySlot.Q,
                    new double[]{7, 6.25, 5.5, 4.75, 4}, 10.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 55, 50, 45, 40};
            previewLine(10.5, 1.0);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 125, 175, 225, 275) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(3, () -> {
                if (!Kit.alive(c)) return;
                Fx.Model star = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 10.5, 17, 1, 50, SHURIKEN);
                Kit.shot(c, 10.5, 0.5, 17, false, null, e -> { Kit.magic(c, e, dmg); Fx.cut(e, BOLT, 2); mark(c, e, false); }, (hits, at) -> star.remove());
                Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 0.8f, 1.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Shuriken : %.0f dégâts magiques au premier ennemi et une marque. 3 marques étourdissent 1,25 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_kennen", "Surtension", Material.LIGHTNING_ROD, AbilitySlot.W,
                    new double[]{13, 11.25, 9.5, 7.75, 6}, 7.75, 0, DamageType.MAGICAL);
            resourceCost = 40;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 95, 120, 145, 170) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean storm = System.currentTimeMillis() < stormUntil;
            List<LivingEntity> hit = Kit.enemies(c, c.getLocation(), 7.75);
            hit.removeIf(e -> marks.get(e) == 0 && !(storm && e.getLocation().distance(c.getLocation()) <= 5.5));
            if (hit.isEmpty()) { cancelCast(); Kit.msg(c, "Aucun ennemi marqué à portée", NamedTextColor.GRAY); return; }
            Fx.wave(c.getLocation(), 1.6, STORM, 8);
            int shown = 0;
            for (var e : hit) {
                if (shown++ < 3) Fx.bolt(e.getLocation(), BOLT); else Kit.impact(e, BOLT);
                Fx.link(c, e, STORM, 0.14, 7);
                Kit.magic(c, e, dmg(s));
                mark(c, e, false);
            }
            Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.7f, 1.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : après 4 attaques, la suivante inflige des dégâts magiques bonus et marque. Actif : %.0f dégâts magiques aux ennemis marqués proches.", dmg(s));
        }
    }

    class E extends BaseAbility {
        private final Recast recast = new Recast();
        private long startedAt;
        private Fx.Model form;               // boule de foudre autour de Kennen
        private List<Display> reach;         // zone touchée
        E() {
            super("e_kennen", "Rush foudroyant", Material.FIREWORK_STAR, AbilitySlot.E,
                    new double[]{10, 9, 8, 7, 6}, 0, 0, DamageType.MAGICAL);
            resourceCost = 80;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (System.currentTimeMillis() - startedAt < 500) { cancelCast(); return; }
                recast.close();
                finish(c);
                return;
            }
            double dmg = dmg(s);
            startedAt = System.currentTimeMillis();
            long run = startedAt;
            s.multiplyMS(2.0);
            deferCooldown(); overrideCost(0);
            recast.open(40, () -> { finish(c); triggerCooldown(c, s); refreshSlot(c, 3); });
            form = attach(c, 1, 1, 34, 40, SPARK);
            reach = Fx.ringOn(c, 2, BOLT, 40);
            Set<UUID> hit = new HashSet<>();
            Kit.repeat(0, 2, 20, i -> {
                if (!recast.active() || run != startedAt || !Kit.alive(c)) return;
                if (i % 2 == 0) Kit.disarm(c, 5);
                for (var e : Kit.enemies(c, c.getLocation(), 2.0)) {
                    if (!hit.add(e.getUniqueId())) continue;
                    if (hit.size() == 1) Kit.resource(c, 40);
                    Kit.magic(c, e, Kit.isChampion(e) ? dmg : dmg * 0.65);
                    Kit.impact(e, BOLT);
                    mark(c, e, false);
                }
                if (i % 4 == 0) Fx.trail(c, BOLT, 8);
            });
            Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.4f, 2f);
        }
        private void finish(Player c) {
            clearCostOverride();
            getStats().multiplyMS(0.5);
            if (form != null) { form.remove(); form = null; }
            if (reach != null) { Fx.clear(reach); reach = null; }
            if (!Kit.alive(c)) return;
            Fx.rise(c, BOLT, 8);
            dropRushAS();
            rushAS = Kit.at(getLevel(), 0.50, 0.65, 0.80, 0.95, 1.10);
            rushASUntil = System.currentTimeMillis() + 5000;
            getStats().addBonusAttackSpeed(rushAS);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Devient un éclair 2 s : vitesse doublée, %.0f dégâts magiques et une marque aux ennemis traversés, attaques impossibles. À la fin (ou relance) : vitesse d'attaque bonus.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_kennen", "Maelström", Material.CONDUIT, AbilitySlot.R,
                    new double[]{120, 120, 120}, 0, 5.5, DamageType.MAGICAL);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 85, 120) + 0.25 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), res = Kit.at(getLevel(), 25, 50, 75);
            stormUntil = System.currentTimeMillis() + 3250;
            Map<UUID, Integer> bolts = new HashMap<>();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.resist(c, res, res, 60);
                attach(c, 4.6, 1, 7, 60, CLOUDS);
                Fx.ringOn(c, 5.5, STORM, 60);
                Kit.aura(c, 5.5, 60, 10, null, list -> {
                    int shown = 0;
                    for (var e : list) {
                        if (shown++ < 3) Fx.bolt(e.getLocation(), BOLT); else Kit.impact(e, BOLT);
                        int n = bolts.merge(e.getUniqueId(), 1, Integer::sum) - 1;
                        Kit.magic(c, e, dmg * Math.min(1.5, 1 + 0.1 * n));
                        mark(c, e, true);
                    }
                    if (!list.isEmpty()) Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.5f, 1.4f);
                });
            });
            Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tempête de 3 s autour de Kennen : %.0f dégâts magiques toutes les 0,5 s (+10%% par éclair sur la même cible), jusqu'à 3 marques. Armure et résistance magique bonus.", dmg(s));
        }
    }
}
