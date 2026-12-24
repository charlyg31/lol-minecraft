package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.ProjectileBlock;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.MobCombat;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Mel, valeurs du wiki LoL. */
public final class Mel extends BaseChampion {

    // Passif Submersion : chaque coup empile des dégâts en réserve, qui partent dès qu'ils peuvent tuer
    private final Stacks overwhelm = new Stacks(999, 5000);
    private final Set<UUID> marked = new HashSet<>();
    // Luminescence incandescente : 3 traits par sort (9 au plus), tirés par la prochaine attaque
    private int bolts;
    private long boltsUntil;

    public Mel() {
        super("mel", "Mel", ChampionRole.MID,
                new ChampionStats(590, 52, 0, 21, 30, 0.625, 0, 330, 5.5, 6));
        getStats().setGrowthStats(107, 3.3, 5.4, 1.3, 0.0275, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 455, 38, 9, 0.9);
    }

    @Override public void onAbilityCast(Player c, int slot) {
        if (System.currentTimeMillis() >= boltsUntil) bolts = 0;
        bolts = Math.min(9, bolts + 3);
        boltsUntil = System.currentTimeMillis() + 5000;
    }
    @Override public void onDeath(Player c, Player killer) { bolts = 0; }

    /** Dégâts en réserve pour {@code n} cumuls (le rang du R les augmente). */
    private double storedDamage(LivingEntity t, int n) {
        if (n <= 0) return 0;
        int r = getLevelSystem().getAbilityRank(4) + 1;
        double ap = getStats().getFinalAP();
        double first = Kit.isMinion(t) ? Kit.at(r, 27.5, 33, 38.5, 44) + 0.055 * ap : Kit.at(r, 50, 60, 70, 80) + 0.10 * ap;
        return first + (n - 1) * (Kit.at(r, 2, 3, 4, 5) + 0.0075 * ap);
    }
    private void burn(Player c, LivingEntity t, double dmg) { Kit.magic(c, t, dmg); stack(c, t); }
    private void stack(Player c, LivingEntity t) {
        if (!Kit.alive(t)) return;
        int n = overwhelm.get(t);
        double raw = storedDamage(t, n), shield = 0, real;
        if (t instanceof Player p && Kit.hasChampion(p)) {
            real = getStats().calcMagicalDamage(raw, Kit.stats(p));
            shield = Kit.stats(p).getShield();
        } else real = getStats().calcMagicalDamageVs(raw, MobCombat.getMR(t));
        if (n > 0 && real >= Kit.hp(t) + shield) {
            overwhelm.consume(t);
            marked.remove(t.getUniqueId());
            Kit.magic(c, t, raw);
            Fx.pillar(t.getLocation(), 0.9, 6, Material.YELLOW_STAINED_GLASS, 14); // la réserve suffit à tuer
            Fx.explode(t.getLocation(), 1.3, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
            return;
        }
        overwhelm.add(t);
        marked.add(t.getUniqueId());
    }

    class AA extends BasicAttackAbility {
        AA() { super("mel", Material.GLOWSTONE_DUST, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            stack(c, t);
            int n = System.currentTimeMillis() < boltsUntil ? bolts : 0;
            bolts = 0;
            double each = Kit.byLevel(c, 4, 30) + 0.04 * s.getFinalAP();
            if (n > 0) Kit.repeat(1, 1, n, i -> { if (i % 3 == 0) Kit.homing(c, t, 32, Material.GLOWSTONE_DUST, null); if (Kit.alive(t) && Kit.isEnemy(c, t)) burn(c, t, each); });
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_mel", "Salve radieuse", Material.SUNFLOWER, AbilitySlot.Q, new double[]{10, 9, 8, 7, 6}, 9.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewCircle(9.5, 2);
        }
        private double first(ChampionStats s) { return 60 + 0.25 * s.getFinalAP(); }
        private double next(ChampionStats s) { return Kit.at(getLevel(), 6, 11, 16, 21, 26) + 0.09 * s.getFinalAP(); }
        private int count() { return (int) Kit.at(getLevel(), 6, 7, 8, 9, 10); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double first = first(s), next = next(s);
            int n = count();
            Location at = Kit.ground(c, 9.5);
            Set<UUID> struck = new HashSet<>();
            boolean[] refunded = {false};
            int flight = (int) Math.round(at.distance(c.getEyeLocation()) / 32 * 20); // 3200 unités/s
            Kit.slow(c, 0.95, 7);
            Kit.ring(at, 2, Material.GOLD_BLOCK, 7 + flight + 10);
            Fx.disc(at, 2, Material.YELLOW_STAINED_GLASS, 7 + flight + 10);
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
            Kit.later(7, () -> { // 0,35 s d'incantation
                if (!Kit.alive(c)) return;
                for (int i = 0; i < n; i++) { // n explosions en 0,5 s
                    double a = Math.random() * 2 * Math.PI;
                    Location hit = at.clone().add(Math.cos(a) * 0.5, 0, Math.sin(a) * 0.5);
                    int leave = Math.round(10f * i / n);
                    boolean big = i % 2 == 0;
                    Kit.later(1 + leave, () -> bolt(c, hit));
                    Kit.later(1 + leave + flight, () -> {
                        if (!c.isOnline() || !Kit.hasChampion(c)) return;
                        if (big) Fx.sphere(hit.clone().add(0, 0.4, 0), 1, Material.YELLOW_STAINED_GLASS, 9);
                        Fx.scatter(hit, 1.6, Material.GOLD_BLOCK, 3);
                        for (var e : Kit.enemies(c, hit, 2)) {
                            burn(c, e, struck.add(e.getUniqueId()) ? first : next);
                            if (!refunded[0] && Kit.isChampion(e)) { refunded[0] = true; reduceCooldown(c, Kit.byLevel(c, 0.5, 1)); }
                        }
                    });
                }
            });
        }
        /** Trait de lumière tiré vers le point d'impact. */
        private void bolt(Player c, Location to) {
            if (!Kit.alive(c)) return;
            Location from = c.getEyeLocation().add(Math.random() - 0.5, 0.4 * Math.random(), Math.random() - 0.5);
            Vector way = to.toVector().subtract(from.toVector());
            if (way.lengthSquared() > 1) fly(from, way, 32, way.length() - 0.5, 1, List.of(
                    new Part(Material.GLOWSTONE, 0, 0, 0, 0.16, 0.16, 1.1), new Part(Material.YELLOW_STAINED_GLASS, 0, 0, -0.3, 0.32, 0.32, 1.5)));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%d explosions en 0,5 s : %.0f dégâts magiques puis %.0f par explosion suivante. Toucher un champion réduit la recharge.",
                    count(), first(s), next(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_mel", "Réfutation", Material.SHIELD, AbilitySlot.W, new double[]{30, 28.5, 27, 25.5, 24}, 0, 4, DamageType.MAGICAL);
            resourceCosts = new double[]{100, 75, 50, 25, 0};
        }
        /** Huit miroirs dorés autour d'elle : ouverts en 0,25 s, puis lentement jusqu'à 0,75 s. */
        private void nova(Player c) {
            List<Fx.Model> l = new ArrayList<>();
            for (int i = 0; i < 4; i++) l.add(Fx.model(c.getLocation(), 45 * i, 0.15, 16, List.of(
                    new Part(Material.YELLOW_STAINED_GLASS, 0, 1.3, 3.9, 2, 1.9, 0.08), new Part(Material.GOLD_BLOCK, 0, 2.4, 3.9, 0.9, 0.2, 0.14),
                    new Part(Material.YELLOW_STAINED_GLASS, 0, 1.3, -3.9, 2, 1.9, 0.08), new Part(Material.GOLD_BLOCK, 0, 2.4, -3.9, 0.9, 0.2, 0.14))));
            Kit.repeat(1, 1, 14, i -> {
                for (int k = 0; k < l.size(); k++) {
                    if (!Kit.alive(c)) { l.get(k).remove(); continue; }
                    l.get(k).move(c.getLocation());
                    if (i == 0) l.get(k).pose(45 * k + 15, 0, 0.85, 5);
                    if (i == 5) l.get(k).pose(45 * k + 30, 0, 1, 9);
                }
            });
        }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 50, 90, 130, 170, 210) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double first = Kit.at(getLevel(), 35, 45, 55, 65, 75) + 0.10 * s.getFinalAP();
            double next = Kit.at(getLevel(), 5, 10, 15, 20, 25) + 0.05 * s.getFinalAP();
            Kit.shield(c, c, shield(s), 40);
            Kit.speed(c, Kit.byLevel(c, 0.10, 0.30) + 0.0004 * s.getFinalAP(), 40);
            Fx.shield(c, Material.YELLOW_STAINED_GLASS, 40);
            Fx.ringOn(c, 4, Material.GOLD_BLOCK, 15);
            nova(c);
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 1.5f);
            Map<UUID, Integer> caught = new HashMap<>();
            // Chaque projectile détruit (7 au plus par ennemi) est renvoyé à son auteur
            ProjectileBlock.front(c, 4, 360, 15, from -> {
                int n = caught.merge(from.getUniqueId(), 1, Integer::sum);
                if (n > 7) return;
                Kit.later(16 + n, () -> {
                    if (!Kit.alive(c) || !Kit.isEnemy(c, from) || !from.getWorld().equals(c.getWorld())) return;
                    Kit.homing(c, from, 30, Material.GLOWSTONE_DUST, () -> { if (Kit.alive(from)) burn(c, from, n == 1 ? first : next); });
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f et vitesse de déplacement (2 s) ; pendant 0,75 s, les projectiles ennemis proches sont détruits et renvoyés à leur auteur.", shield(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_mel", "Piège solaire", Material.OCHRE_FROGLIGHT, AbilitySlot.E, new double[]{11, 10.5, 10, 9.5, 9}, 10, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 50, 60, 70, 80};
            previewLine(10, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 105, 150, 195, 240) + 0.70 * s.getFinalAP(); }
        /** Soleil miniature et son champ au sol, qui avancent à 1100 unités/s puis s'éteignent. */
        private void sun(Location from, Vector dir, Location[] stop) {
            Fx.Model core = Fx.model(from, 0, 1, 33, List.of(
                    new Part(Material.OCHRE_FROGLIGHT, 0, 0, 0, 0.75, 0.75, 0.75), new Part(Material.YELLOW_STAINED_GLASS, 0, 0, 0, 1.15, 1.15, 1.15, 0.78),
                    new Part(Material.GOLD_BLOCK, 0, 0, 0, 1.9, 0.1, 0.1), new Part(Material.GOLD_BLOCK, 0, 0, 0, 0.1, 1.9, 0.1), new Part(Material.GOLD_BLOCK, 0, 0, 0, 0.1, 0.1, 1.9)));
            Location ground = from.clone().subtract(0, 1.4, 0);
            List<Fx.Model> field = hoop(ground, 2.6, 14, Material.GOLD_BLOCK, 33);
            double side = 2.6 * Math.sqrt(2);
            for (int i = 0; i < 4; i++) field.add(Fx.model(ground, 22.5 * i, 1, 33, List.of(new Part(Material.YELLOW_STAINED_GLASS, 0, 0.03 + 0.01 * i, 0, side, 0.02, side))));
            Kit.repeat(0, 1, 32, i -> {
                Location at = stop[0] != null ? stop[0].clone() : from.clone().add(dir.clone().multiply(Math.min(10, 11 * (i + 1) / 20.0)));
                core.move(at);
                core.pose(18 * i, 0, 1, 1);
                at.subtract(0, 1.4, 0);
                for (var m : field) m.move(at);
            });
        }
        private double field(ChampionStats s) { return Kit.at(getLevel(), 16, 28, 40, 52, 64) + 0.08 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), perHit = field(s) / 4, slow = Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40);
            double min = Kit.at(getLevel(), 16, 17, 18, 19, 20), max = Kit.at(getLevel(), 32, 35, 38, 41, 44);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getEyeLocation();
                Vector dir = from.getDirection();
                Location[] stop = new Location[1];
                Set<UUID> inField = new HashSet<>();
                Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.7f);
                sun(from, dir, stop);
                Kit.shotFrom(c, from, dir, 10, 0.8, 11, true, null, null, e -> {
                    burn(c, e, Kit.isMinion(e) ? dmg * 0.5 : dmg);
                    // Immobilisation d'autant plus longue que la cible est loin
                    double far = Math.min(1, Kit.flatDistance(from, e.getLocation()) / 10);
                    Kit.root(e, (int) Math.round(min + (max - min) * far));
                }, (l, at) -> stop[0] = at);
                // Champ autour de l'orbe : dégâts et ralentissement tous les 0,25 s
                Kit.repeat(2, 5, 6, i -> {
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    Location at = stop[0] != null ? stop[0].clone() : from.clone().add(dir.clone().multiply(Math.min(10, 11 * (2 + 5 * i) / 20.0)));
                    for (var e : Kit.enemies(c, at, 2.6)) {
                        double d = Kit.isMinion(e) ? perHit * 0.5 : perHit;
                        if (inField.add(e.getUniqueId())) burn(c, e, d); else Kit.magic(c, e, d);
                        Kit.slow(e, slow, 10);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Orbe : %.0f dégâts magiques et immobilisation (%.2f à %.2f s selon la distance). Autour : %.0f dégâts/s et ralentissement.",
                    dmg(s), Kit.at(getLevel(), 0.8, 0.85, 0.9, 0.95, 1), Kit.at(getLevel(), 1.6, 1.75, 1.9, 2.05, 2.2), field(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_mel", "Éclipse dorée", Material.GOLD_BLOCK, AbilitySlot.R, new double[]{120, 90, 60}, 0, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        /** Soleil noir couronné d'or qui descend sur la cible jusqu'à l'impact. */
        private void eclipse(LivingEntity e) {
            List<Part> l = new ArrayList<>(List.of(new Part(Material.BLACK_CONCRETE, 0, 0, 0, 1.1, 1.1, 1.1), new Part(Material.BLACK_CONCRETE, 0, 0, 0, 1.05, 1.05, 1.05, 0.78),
                    new Part(Material.GOLD_BLOCK, 0, 0, 0, 0.5, 1.45, 1.45), new Part(Material.GOLD_BLOCK, 0, 0, 0, 0.45, 1.4, 1.4, 0.78)));
            for (int i = 0; i < 8; i++) {
                double a = Math.PI / 4 * i;
                l.add(new Part(Material.GLOWSTONE, 0, Math.cos(a) * 1.35, Math.sin(a) * 1.35, 0.14, 0.18, i % 2 == 0 ? 0.9 : 0.5, a - Math.PI / 2));
            }
            Fx.Model m = Fx.model(e.getLocation().add(0, 6, 0), 0, 0.2, 16, l);
            Kit.repeat(1, 1, 14, i -> {
                if (!Kit.alive(e)) { m.remove(); return; }
                m.move(e.getLocation().add(0, i < 9 ? 6 : 6 - 0.9 * (i - 8), 0));
                m.pose(12 * i, 0, Math.min(1.2, 0.3 + 0.12 * i), 1);
            });
        }
        private double flat(ChampionStats s) { return Kit.at(getLevel(), 125, 200, 275) + 0.30 * s.getFinalAP(); }
        private double each(ChampionStats s) { return Kit.at(getLevel(), 4, 7, 10) + 0.04 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Map<LivingEntity, Integer> targets = new HashMap<>();
            boolean champion = false;
            for (UUID id : new HashSet<>(marked)) {
                int n = overwhelm.get(id);
                if (n == 0 || !(Bukkit.getEntity(id) instanceof LivingEntity e) || !Kit.alive(e) || !e.getWorld().equals(c.getWorld())) {
                    marked.remove(id);
                    continue;
                }
                targets.put(e, n);
                champion |= Kit.isChampion(e);
            }
            if (!champion) { cancelCast(); Kit.msg(c, "Aucun champion submergé", NamedTextColor.GRAY); return; }
            double flat = flat(s), each = each(s);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1.5f, 0.7f);
            Kit.slow(c, 0.95, 15);
            Fx.rise(c, Material.GOLD_BLOCK, 8);
            targets.keySet().forEach(e -> {
                Kit.reveal(c, e, 20);
                if (Kit.isChampion(e)) eclipse(e);
                Fx.ringOn(e, 1.2, Material.GOLD_BLOCK, 15);
            });
            Kit.later(15, () -> {
                if (!Kit.alive(c)) return;
                targets.forEach((e, before) -> {
                    if (!Kit.alive(e) || !Kit.isEnemy(c, e)) return;
                    int n = Math.max(before, overwhelm.get(e)); // les cumuls ne se perdent pas pendant l'incantation
                    Fx.pillar(e.getLocation(), 1.5, 12, Material.YELLOW_STAINED_GLASS, 18);
                    if (Kit.isChampion(e)) Fx.explode(e.getLocation(), 2, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
                    Kit.magic(c, e, flat + each * n);
                    if (Kit.alive(e)) { overwhelm.consume(e); overwhelm.add(e.getUniqueId(), n); stack(c, e); }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Frappe tous les ennemis submergés, où qu'ils soient : %.0f dégâts magiques + %.0f par cumul. Passif : Submersion renforcée.", flat(s), each(s));
        }
    }

    /** Modèle qui file droit avec un projectile ; à retirer quand le projectile s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double speed, double range, double scale, List<Part> parts) {
        Location p = from.clone().setDirection(dir);
        Vector step = dir.clone().normalize().multiply(speed / 20);
        int n = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(p, p.getYaw(), scale, n + 2, parts);
        m.pose(p.getYaw(), p.getPitch(), scale, 0);
        Kit.repeat(0, 1, n, i -> m.move(p.add(step)));
        return m;
    }

    /** Bordure de cercle que l'on peut retirer ou déplacer avant la fin. */
    private static List<Fx.Model> hoop(Location at, double radius, int n, Material m, int ticks) {
        List<Fx.Model> l = new ArrayList<>();
        double len = 2 * Math.PI * radius / n * 1.1;
        for (int i = 0; i < n; i++) l.add(Fx.model(at, 360.0 * i / n, 1, ticks, List.of(new Part(m, 0, 0.1, radius, len, 0.12, 0.12))));
        return l;
    }
}
