package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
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

/** Ornn, valeurs du wiki LoL. */
public final class Ornn extends BaseChampion {

    // Friable : cible → fin de l'effet. Un contrôle le consomme.
    private final Map<LivingEntity, Long> brittle = new HashMap<>();
    private final Set<UUID> alreadyHeld = new HashSet<>(); // déjà immobilisée quand elle est devenue Friable
    private final Map<LivingEntity, List<Display>> brittleFx = new HashMap<>(); // braise au-dessus de la cible
    // Forgeron ambulant
    private final Set<UUID> upgraded = new HashSet<>();
    private double appliedHp, appliedArmor, appliedMr;

    public Ornn() {
        super("ornn", "Ornn", ChampionRole.TOP,
                new ChampionStats(660, 69, 0, 33, 32, 0.625, 0, 335, 6.5, 9));
        getStats().setGrowthStats(109, 3.5, 5.2, 2.05, 0.02, 0.9);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 341, 65, 8, 0.6);
    }

    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }

    // ── Friable ──

    private void unmark(LivingEntity e) { var l = brittleFx.remove(e); if (l != null) Fx.clear(l); }
    private void makeBrittle(LivingEntity e) {
        brittle.put(e, System.currentTimeMillis() + 3000);
        if (Kit.immobilized(e)) alreadyHeld.add(e.getUniqueId()); else alreadyHeld.remove(e.getUniqueId());
        unmark(e);
        brittleFx.put(e, Fx.itemOn(e, Material.MAGMA_CREAM, 2.6, 0.6, 60));
        Fx.rise(e, Material.MAGMA_BLOCK, 6);
    }
    /** Consomme Friable : dégâts en PV max ; vrai si la cible l'était. */
    private boolean shatter(Player c, LivingEntity e) {
        Long until = brittle.remove(e);
        alreadyHeld.remove(e.getUniqueId());
        unmark(e);
        if (until == null || until < System.currentTimeMillis()) return false;
        double dmg = Kit.maxHp(e) * Kit.byLevel(c, 0.09, 0.17);
        if (Kit.isMonster(e)) dmg = Math.min(dmg, Kit.at(Math.max(1, Kit.rank(c, 2)), 200, 275, 350, 425, 500));
        Kit.magic(c, e, dmg);
        Fx.explode(e.getLocation(), 1.3, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
        return true;
    }
    /** Projection en l'air, 30 % plus longue si la cible est Friable. */
    private void launch(Player c, LivingEntity e, int ticks) {
        boolean b = shatter(c, e);
        if (Kit.alive(e)) Kit.knockup(e, b ? (int) Math.round(ticks * 1.3) : ticks);
    }

    /** Sol le plus proche au-dessus ou au-dessous de ce point. */
    private static Location floor(Location l) {
        Location p = l.clone();
        for (int i = 0; i < 4 && p.getBlock().getType().isSolid(); i++) p.setY(p.getBlockY() + 1);
        for (int i = 0; i < 6 && !p.clone().subtract(0, 0.5, 0).getBlock().getType().isSolid(); i++) p.subtract(0, 1, 0);
        return p;
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        // Contrôle posé par un allié : il consomme aussi Friable
        for (var en : new HashMap<>(brittle).entrySet()) {
            LivingEntity e = en.getKey();
            if (en.getValue() < now || !Kit.alive(e)) { brittle.remove(e); alreadyHeld.remove(e.getUniqueId()); unmark(e); continue; }
            long left = LolPlugin.getInstance().getCCManager().immobileRemainingMs(e.getUniqueId());
            if (left <= 0) alreadyHeld.remove(e.getUniqueId());
            else if (!alreadyHeld.contains(e.getUniqueId()) && shatter(c, e) && Kit.alive(e))
                Kit.stun(e, (int) (left * 1.3 / 50));
        }
        // Forgeron ambulant : un chef-d'œuvre pour Ornn au niveau 13, puis un par niveau pour un allié proche
        if (Kit.level(c) >= 13 && upgraded.add(c.getUniqueId())) masterwork(c, c);
        if (upgraded.size() < Math.min(5, Kit.level(c) - 12))
            for (Player a : Kit.allies(c, c.getLocation(), 6, false))
                if (upgraded.size() < Math.min(5, Kit.level(c) - 12) && upgraded.add(a.getUniqueId())) masterwork(c, a);
        // PV, armure et résistance magique bonus : +10 %, puis +4 % par chef-d'œuvre
        double pct = 0.10 + 0.04 * Math.min(5, upgraded.size());
        ChampionStats s = getStats();
        double hp = (s.getBonusHP() - appliedHp) * pct, ar = (s.getBonusArmor() - appliedArmor) * pct,
                mr = (s.getBonusMagicResistValue() - appliedMr) * pct;
        s.addBonusHP(hp - appliedHp); appliedHp = hp;
        s.addBonusArmor(ar - appliedArmor); appliedArmor = ar;
        s.addBonusMR(mr - appliedMr); appliedMr = mr;
    }

    /** Chef-d'œuvre : 1000 PO de statistiques selon le profil du champion. */
    private void masterwork(Player c, Player a) {
        ChampionStats s = Kit.stats(a);
        if (s.getFinalAP() > s.getBonusAD() && s.getFinalAP() > s.getBonusHP() / 15) s.addBonusAP(50);
        else if (s.getBonusAD() > s.getBonusHP() / 25) s.addBonusAD(28);
        else { s.addBonusHP(175); s.addBonusArmor(13); s.addBonusMR(13); }
        Kit.msg(a, "🔨 Chef-d'œuvre d'Ornn : équipement amélioré !", NamedTextColor.GOLD);
        a.getWorld().playSound(a.getLocation(), Sound.BLOCK_ANVIL_USE, 1f, 0.8f);
    }

    class AA extends BasicAttackAbility {
        AA() { super("ornn", Material.MACE, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (shatter(c, t) && Kit.alive(t)) Kit.knockback(t, c.getLocation(), 2, 5); // recul en 0,4 s
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_ornn", "Fracture magmatique", Material.MAGMA_BLOCK, AbilitySlot.Q,
                    new double[]{9, 8.5, 8, 7.5, 7}, 7.5, 0, DamageType.PHYSICAL);
            resourceCost = 45;
            previewLine(7.5, 1.3);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 20, 45, 70, 95, 120) + 1.10 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            Location from = c.getLocation().add(0, 1, 0);
            double[] stop = {7.5}; // 2 blocs derrière le premier champion touché
            Location foot = c.getLocation();
            boolean[] over = {false};
            Kit.repeat(0, 1, 9, i -> { // la fissure s'ouvre à la vitesse du sort
                double at = 0.9 * i;
                if (over[0] || at + 0.4 > stop[0]) return;
                Fx.crack(floor(foot.clone().add(dir.clone().multiply(at))), dir, Math.min(0.9, stop[0] - at), i % 2 == 0 ? Material.MAGMA_BLOCK : Material.SHROOMLIGHT, 14);
            });
            Kit.shotFrom(c, from, dir, 7.5, 0.65, 18, true, null,
                    e -> Kit.flatDistance(from, e.getLocation()) <= stop[0] + 0.5, e -> {
                Kit.phys(c, e, dmg);
                Kit.slow(e, 0.40, 40);
                if (Kit.isChampion(e)) stop[0] = Math.min(stop[0], Kit.flatDistance(from, e.getLocation()) + 2);
            }, (hits, end) -> {
                over[0] = true;
                double d = Math.min(stop[0], Kit.flatDistance(from, end));
                Location at = floor(from.clone().subtract(0, 1, 0).add(dir.clone().multiply(d)));
                Kit.ring(at, 1.3, Material.ORANGE_STAINED_GLASS, 23);
                Fx.disc(at, 1.3, Material.ORANGE_STAINED_GLASS, 23);
                Kit.later(23, () -> { // 1,125 s après l'arrêt de la fissure
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    for (var e : Kit.enemies(c, at, 1.3)) Kit.knockback(e, at, 1.5, 10);
                    Fx.explode(at, 1.3, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
                    Fx.pillar(at, 1, 3, Material.MAGMA_BLOCK, 11);
                    Vector side = new Vector(-dir.getZ(), 0, dir.getX()).multiply(0.5);
                    // Les ennemis sont écartés avant que le pilier ne devienne solide
                    Kit.later(3, () -> Kit.wall(at.clone().subtract(side), at.clone().add(side), 3, Material.MAGMA_BLOCK, 77));
                    at.getWorld().playSound(at, Sound.BLOCK_LAVA_EXTINGUISH, 1f, 0.6f);
                });
            });
            Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 0.8f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fissure : %.0f dégâts physiques et ralentissement de 40%% (2 s). Un pilier de magma infranchissable en sort au bout pendant 4 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_ornn", "Fournaise", Material.BLAZE_POWDER, AbilitySlot.W,
                    new double[]{12, 11.5, 11, 10.5, 10}, 5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{45, 50, 55, 60, 65};
            previewLine(5, 3.5);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double pct = Kit.at(getLevel(), 0.024, 0.026, 0.028, 0.030, 0.032),
                    min = Kit.at(getLevel(), 16, 26, 36, 46, 56), cap = Kit.at(getLevel(), 52, 64, 76, 88, 100);
            Vector dir = Kit.facing(c);
            // Avance lentement droit devant pendant 0,75 s
            double ms = s.getFinalMovementSpeed() / 100 * 0.35;
            Kit.dash(c, c.getLocation().add(dir.clone().multiply(ms * 0.75)), ms, null);
            var cc = LolPlugin.getInstance().getCCManager();
            Kit.repeat(3, 3, 5, i -> { // une flamme toutes les 0,15 s, la dernière à 0,75 s
                if (!Kit.alive(c)) return;
                if (cc.isAirborne(c.getUniqueId())) Kit.cleanse(c); // insensible aux projections
                for (var e : Kit.inLine(c, c.getLocation(), dir, 5, 1.25)) {
                    double dmg = Math.max(min, Kit.maxHp(e) * pct);
                    if (Kit.isMinion(e)) dmg = min; else if (Kit.isMonster(e)) dmg = Math.min(cap, dmg);
                    Kit.magic(c, e, dmg);
                    if (i == 4 && Kit.alive(e)) makeBrittle(e);
                }
                Vector side = new Vector(-dir.getZ(), 0, dir.getX());
                for (int k = -1; k <= 1; k++) // trois langues de feu sur toute la largeur du sort
                    Fx.thrust(c.getLocation().add(0, 0.9, 0).add(side.clone().multiply(0.83 * k)), dir, 5, 0.8,
                            i == 4 ? Material.SHROOMLIGHT : (i + k) % 2 == 0 ? Material.ORANGE_STAINED_GLASS : Material.YELLOW_STAINED_GLASS);
                Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 0.6f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Avance en crachant du feu : %.0f%% des PV max en dégâts magiques (%.0f au minimum). La dernière flamme rend Friable 3 s : le prochain contrôle dure 30%% de plus et inflige un pourcentage des PV max.",
                    Kit.at(getLevel(), 12, 13, 14, 15, 16), Kit.at(getLevel(), 80, 130, 180, 230, 280));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ornn", "Ruée ardente", Material.NETHERITE_HELMET, AbilitySlot.E,
                    new double[]{14, 13.5, 13, 12.5, 12}, 8, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{35, 40, 45, 50, 55};
            previewLine(8, 3);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 80, 125, 170, 215, 260) + 0.40 * s.getBonusArmor() + 0.40 * s.getBonusMagicResistValue();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.slow(c, 0.95, 7);
            Fx.rise(c, Material.ORANGE_STAINED_GLASS, 10);
            Kit.later(7, () -> {
                if (!Kit.alive(c) || Kit.immobilized(c)) return;
                Vector dir = Kit.facing(c);
                Set<UUID> hit = new HashSet<>();
                Fx.trail(c, Material.MAGMA_BLOCK, 11);
                Kit.dashThrough(c, dir, 8, 16, 1.0, e -> { hit.add(e.getUniqueId()); Kit.phys(c, e, dmg); return false; }, () -> {
                    if (!Kit.alive(c)) return;
                    // Fin de charge : 0,5 s sans pouvoir agir
                    Kit.slow(c, 0.95, 10); Kit.silence(c, 10); Kit.disarm(c, 10);
                    if (!Kit.wallAhead(c.getLocation(), dir, 1.0)) return;
                    Fx.explode(c.getLocation(), 3.6, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
                    for (int a = 0; a < 360; a += 90)
                        Fx.crack(c.getLocation(), dir.clone().rotateAroundY(Math.toRadians(45 + a)), 3.4, Material.MAGMA_BLOCK, 14);
                    Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.7f);
                    for (var e : Kit.enemies(c, c.getLocation(), 3.6)) {
                        if (!hit.contains(e.getUniqueId())) Kit.phys(c, e, dmg);
                        if (Kit.alive(e)) launch(c, e, 25);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge : %.0f dégâts physiques aux ennemis traversés. Contre un mur ou un pilier, une onde de choc projette en l'air 1,25 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        private static final double SPAWN = 25.5;
        private Ram ram;
        R() {
            super("r_ornn", "Appel du dieu de la forge", Material.LAVA_BUCKET, AbilitySlot.R,
                    new double[]{140, 120, 100}, 25, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(25, 3.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 125, 175, 225) + 0.20 * s.getFinalAP(); }

        /** Élémentaire de lave : fonce vers Ornn, puis dans la direction du coup de tête. */
        private final class Ram {
            final Set<UUID> hit = new HashSet<>();
            final Fx.Model body;
            final long start = System.currentTimeMillis();
            Location pos; Vector dir;
            double travelled = 0, speed = 4.5;
            boolean second = false, over = false, firstChampion = true;
            int age = 0, headbuttUntil = -1;
            Ram(Location pos, Vector dir) { this.pos = pos; this.dir = dir; body = beast(pos.clone().subtract(0, 3, 0), dir); }
        }
        /** Bélier de lave : corps de magma, toison de feu, cornes enroulées. */
        private static Fx.Model beast(Location at, Vector dir) {
            Material k = Material.MAGMA_BLOCK, h = Material.POLISHED_BLACKSTONE, o = Material.SHROOMLIGHT;
            return Fx.model(at, yaw(dir), 1, 330, List.of(
                    new Fx.Part(k, 0, 1.6, -0.2, 2.0, 1.6, 3.0), new Fx.Part(o, 0, 2.45, -0.3, 1.6, 0.35, 2.4), new Fx.Part(k, 0, 2.1, 1.7, 1.2, 1.2, 1.2, 0.25),
                    new Fx.Part(h, 0, 1.75, 2.4, 0.9, 0.6, 0.5), new Fx.Part(o, 0.4, 2.3, 2.32, 0.2, 0.2, 0.1), new Fx.Part(o, -0.4, 2.3, 2.32, 0.2, 0.2, 0.1),
                    new Fx.Part(h, 0.95, 2.7, 1.6, 0.4, 0.4, 1.1, 0.5), new Fx.Part(h, -0.95, 2.7, 1.6, 0.4, 0.4, 1.1, 0.5),
                    new Fx.Part(h, 1.2, 2.1, 1.9, 0.35, 0.9, 0.4, -0.5), new Fx.Part(h, -1.2, 2.1, 1.9, 0.35, 0.9, 0.4, -0.5),
                    new Fx.Part(k, 0.7, 0.45, 0.9, 0.5, 0.9, 0.5), new Fx.Part(k, -0.7, 0.45, 0.9, 0.5, 0.9, 0.5),
                    new Fx.Part(k, 0.7, 0.45, -1.3, 0.5, 0.9, 0.5), new Fx.Part(k, -0.7, 0.45, -1.3, 0.5, 0.9, 0.5)));
        }

        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (ram != null) { headbutt(c); return; }
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.40, 0.50, 0.60);
            Vector dir = Kit.facing(c);
            deferCooldown(); overrideCost(0);
            Ram r = ram = new Ram(floor(c.getLocation().add(dir.clone().multiply(SPAWN))), dir.clone().multiply(-1));
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1.5f, 0.6f);
            Kit.slow(c, 0.95, 10); // 0,5 s d'incantation : le bélier sort de terre
            Fx.explode(r.pos, 2, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
            Kit.repeat(1, 1, 9, i -> { if (!r.over) r.body.move(r.pos.clone().subtract(0, 3 * (1 - (i + 1) / 9.0), 0)); });
            // Couloir de la charge, à la largeur du sort
            Fx.model(r.pos, yaw(r.dir), 1, 30, List.of(
                    new Fx.Part(Material.ORANGE_STAINED_GLASS, 1.7, 0.06, SPAWN / 2, 0.12, 0.08, SPAWN),
                    new Fx.Part(Material.ORANGE_STAINED_GLASS, -1.7, 0.06, SPAWN / 2, 0.12, 0.08, SPAWN)));
            Kit.repeat(10, 1, 300, i -> {
                if (r.over) return;
                r.age++;
                if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(r.pos.getWorld()) || i == 299
                        || r.travelled > SPAWN + (r.second ? 0 : 1.5)) { end(c, s, r); return; }
                if (!r.second) r.speed = Math.min(12.5, r.speed + 0.2);
                double st = r.speed / 20;
                r.travelled += st;
                r.pos = floor(r.pos.add(r.dir.clone().multiply(st)));
                r.body.move(r.pos.clone().add(0, 0.35 * Math.abs(Math.sin(i * 0.45)), 0)); // galop
                if (i % 4 == 0) Fx.scatter(r.pos, 1.7, i % 8 == 0 ? Material.MAGMA_BLOCK : Material.ORANGE_STAINED_GLASS, 6);
                for (var e : Kit.enemies(c, r.pos, 2.2)) {
                    if (!r.hit.add(e.getUniqueId())) continue;
                    Kit.magic(c, e, dmg); // la même valeur à chaque passage, soit le double au total
                    if (!Kit.alive(e)) continue;
                    if (r.second) {
                        launch(c, e, r.firstChampion ? 20 : 10);
                        if (Kit.isChampion(e)) r.firstChampion = false;
                    } else Kit.slow(e, slow, 40);
                    if (Kit.alive(e)) makeBrittle(e);
                }
                if (!r.second && r.age <= r.headbuttUntil && Kit.flatDistance(c.getLocation(), r.pos) < 2.8) {
                    r.second = true; r.travelled = 0; r.speed = 16;
                    r.dir = Kit.facing(c);
                    r.hit.clear();
                    r.body.pose(yaw(r.dir), 0, 1, 2);
                    Fx.explode(r.pos, 2.2, Material.YELLOW_STAINED_GLASS, Material.MAGMA_BLOCK);
                    Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 1.5f, 0.5f);
                }
            });
        }
        private void headbutt(Player c) {
            if (ram.age < 15 || ram.second || ram.headbuttUntil >= 0) { cancelCast(); return; } // relance 1,25 s après le lancer
            deferCooldown();
            ram.headbuttUntil = ram.age + 12;
            Fx.trail(c, Material.ORANGE_STAINED_GLASS, 7);
            Kit.dashForward(c, 3.5, 12, null);
        }
        /** La recharge compte depuis le premier lancer. */
        private void end(Player c, ChampionStats s, Ram r) {
            r.over = true;
            r.body.remove();
            Fx.explode(r.pos, 1.7, Material.ORANGE_STAINED_GLASS, Material.MAGMA_BLOCK);
            ram = null;
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - r.start) / 1000.0);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Un élémentaire de lave fonce vers Ornn : %.0f dégâts magiques, ralentit et rend Friable. Relance : coup de tête qui le renvoie dans la direction visée (%.0f dégâts, projette en l'air 1 s).", dmg(s), dmg(s));
        }
    }

    @Override public void onDeath(Player self, Player killer) { brittle.clear(); alreadyHeld.clear(); brittleFx.values().forEach(Fx::clear); brittleFx.clear(); }
}
