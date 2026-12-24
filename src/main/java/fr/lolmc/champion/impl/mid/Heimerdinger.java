package fr.lolmc.champion.impl.mid;

import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.entity.Display;
import fr.lolmc.util.TargetingUtil;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.IronGolem;
import org.bukkit.util.Vector;

import fr.lolmc.LolPlugin;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.game.GameStructure;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.util.TargetingUtil.DmgType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Heimerdinger, valeurs du wiki LoL. */
public final class Heimerdinger extends BaseChampion {

    private final List<Turret> turrets = new ArrayList<>();
    private List<Display> upgradeMark = new ArrayList<>(); // engrenage au-dessus de la tête tant que l'amélioration est prête
    private boolean upgraded = false; // AMÉLIORATION !!! : le prochain sort de base est renforcé
    private double affinityMS = 0;

    public Heimerdinger() {
        super("heimerdinger", "Heimerdinger", ChampionRole.MID,
                new ChampionStats(558, 56, 0, 19, 30, 0.658, 0, 340, 7, 7));
        getStats().setGrowthStats(105, 2.7, 4.2, 1.3, 0.0136, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("heimerdinger", Material.COPPER_INGOT, 6.8, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.MANA, 385, 20, 8, 0.8);
    }

    // ── Passif Affinité Hextech : +20 % de vitesse près d'une tourelle alliée ──

    @Override public void onTick(Player self) {
        double ms = nearTurret(self) ? 68 : 0;
        if (ms != affinityMS) { getStats().addBonusMoveSpeed(ms - affinityMS); affinityMS = ms; }
    }

    private boolean nearTurret(Player c) {
        for (Turret t : turrets) if (t.pet.alive() && t.pet.location().getWorld().equals(c.getWorld())
                && t.pet.location().distance(c.getLocation()) <= 3.5) return true;
        var map = InstanceHelper.mapManager(c);
        if (map == null) return false;
        var team = LolPlugin.getInstance().getTeamManager().getTeam(c);
        for (GameStructure s : map.getStructures())
            if (s.getType() == GameStructure.Type.TURRET && !s.isDestroyed() && s.getTeam() == team
                    && s.getCenter().getWorld().equals(c.getWorld())
                    && Kit.flatDistance(s.getCenter(), c.getLocation()) <= 4.5) return true;
        return false;
    }

    private static final List<Fx.Part> TURRET = List.of(
            new Fx.Part(Material.CUT_COPPER, 0, 0.12, 0, 0.8, 0.24, 0.8), new Fx.Part(Material.IRON_BLOCK, 0, 0.42, 0, 0.24, 0.45, 0.24),
            new Fx.Part(Material.CUT_COPPER, 0, 0.82, 0, 0.55, 0.45, 0.6), new Fx.Part(Material.IRON_BLOCK, 0.14, 0.85, 0.5, 0.14, 0.14, 0.6),
            new Fx.Part(Material.IRON_BLOCK, -0.14, 0.85, 0.5, 0.14, 0.14, 0.6), new Fx.Part(Material.SEA_LANTERN, 0, 1.12, -0.05, 0.26, 0.2, 0.26));
    private static final List<Fx.Part> APEX = List.of(
            new Fx.Part(Material.CUT_COPPER, 0, 0.12, 0, 1.0, 0.24, 1.0), new Fx.Part(Material.GOLD_BLOCK, 0, 0.42, 0, 0.36, 0.45, 0.36),
            new Fx.Part(Material.RED_CONCRETE, 0, 0.9, 0, 0.75, 0.55, 0.75), new Fx.Part(Material.POLISHED_DEEPSLATE, 0, 0.92, 0.7, 0.42, 0.42, 0.8),
            new Fx.Part(Material.GOLD_BLOCK, 0, 0.92, 1.1, 0.52, 0.52, 0.14), new Fx.Part(Material.IRON_BLOCK, 0.46, 0.9, 0.1, 0.14, 0.3, 0.7),
            new Fx.Part(Material.IRON_BLOCK, -0.46, 0.9, 0.1, 0.14, 0.3, 0.7), new Fx.Part(Material.SEA_LANTERN, 0, 1.28, -0.1, 0.36, 0.26, 0.36));
    private static final List<Fx.Part> ROCKET = List.of(
            new Fx.Part(Material.RED_CONCRETE, 0, 0, 0, 0.2, 0.2, 0.55), new Fx.Part(Material.WHITE_CONCRETE, 0, 0, 0.36, 0.13, 0.13, 0.2),
            new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0, -0.42, 0.14, 0.14, 0.35));
    private static final List<Fx.Part> GRENADE = List.of(
            new Fx.Part(Material.SEA_LANTERN, 0, 0, 0, 0.42, 0.42, 0.42), new Fx.Part(Material.CUT_COPPER, 0, 0, 0, 0.52, 0.14, 0.52),
            new Fx.Part(Material.CUT_COPPER, 0, 0, 0, 0.14, 0.52, 0.52), new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, 0, 0.6, 0.6, 0.6, 0.78));

    /** Projectile dont le modèle avance exactement avec la zone de dégâts. */
    private static void fly(Player c, Location from, Vector dir, double range, double width, double speed, boolean pierce,
                            double scale, List<Fx.Part> parts, java.util.function.Predicate<LivingEntity> canHit,
                            java.util.function.Consumer<LivingEntity> onHit,
                            java.util.function.BiConsumer<List<LivingEntity>, Location> onEnd) {
        Vector d = dir.lengthSquared() < 1e-6 ? Kit.facing(c) : dir.clone().normalize();
        Location look = from.clone().setDirection(d);
        Fx.Model m = Fx.model(from, look.getYaw(), scale, (int) (range / speed * 20) + 10, parts);
        m.pose(look.getYaw(), look.getPitch(), scale, 0);
        TargetingUtil.launchSkillshot(c, from, d, range, width, pierce, done -> {
            m.move(from.clone().add(d.clone().multiply(Math.min(range, done + speed / 20))));
            return speed;
        }, null, 1f, null, canHit, onHit, (hits, at) -> { m.remove(); if (onEnd != null) onEnd.accept(hits, at); });
    }

    /** Habille la créature d'un modèle de tourelle qui se tourne vers sa cible et disparaît avec elle. */
    private static void dress(Summon pet, List<Fx.Part> parts, double scale) {
        pet.mob().setInvisible(true);
        Location at = pet.location();
        Fx.Model m = Fx.model(at, at.getYaw(), 0.2, 1_000_000, parts);
        Fx.scatter(at, 1, Material.CUT_COPPER, 6);
        new BukkitRunnable() { float last = Float.NaN; @Override public void run() {
            if (!pet.alive()) { m.remove(); cancel(); return; }
            float yaw = pet.location().getYaw();
            if (yaw != last) m.pose(yaw, 0, scale, 4);
            last = yaw;
        }}.runTaskTimer(LolPlugin.getInstance(), 1L, 4L);
    }

    /** Tourelle posée : tire toute seule et charge un rayon. */
    private final class Turret {
        final boolean apex;
        final Player owner;
        final double attack, beam;
        Summon pet;
        double charge = 0;
        int away = 0; // ticks passés trop loin de Heimerdinger

        Turret(Player owner, boolean apex, double attack, double beam) {
            this.owner = owner; this.apex = apex; this.attack = attack; this.beam = beam;
        }

        void tick() {
            if (!apex) { // en veille après 8 s sans Heimerdinger à proximité
                boolean near = Kit.alive(owner) && owner.getLocation().distance(pet.location()) <= 14;
                away = near ? 0 : away + 5;
                pet.setDamage(away >= 160 ? 0 : attack);
                if (away >= 160) return;
            }
            charge = Math.min(100, charge + (apex ? 12.5 : 1.1) / 4);
            if (charge < 100) return;
            LivingEntity best = null;
            for (var e : Kit.enemies(owner, pet.location(), 9))
                if (best == null || Kit.isChampion(e) && !Kit.isChampion(best)
                        || Kit.isChampion(e) == Kit.isChampion(best)
                        && e.getLocation().distance(pet.location()) < best.getLocation().distance(pet.location())) best = e;
            if (best == null) return;
            charge = 0;
            Location from = pet.location().add(0, 1, 0);
            Vector dir = best.getLocation().add(0, 1, 0).toVector().subtract(from.toVector());
            if (dir.lengthSquared() < 1e-4) dir = Kit.facing(owner);
            Vector line = dir;
            Fx.sphere(from, 0.6, Material.LIGHT_BLUE_STAINED_GLASS, 9); // le canon s'illumine avant de tirer
            Kit.later(5, () -> {
                if (!pet.alive() || !owner.isOnline() || !Kit.hasChampion(owner)) return;
                Fx.beam(from, line, 9, 1.0, Material.SEA_LANTERN, Material.LIGHT_BLUE_STAINED_GLASS, 9);
                from.getWorld().playSound(from, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.8f);
                for (var e : Kit.inLine(owner, pet.location(), line, 9, 0.5)) Kit.magic(owner, e, beam);
            });
        }
    }

    /** Un sort touche un champion : les tourelles proches chargent leur rayon. */
    private void charge(Player c, double pct) {
        for (Turret t : turrets) if (t.pet.alive() && t.pet.location().getWorld().equals(c.getWorld())
                && t.pet.location().distance(c.getLocation()) <= 10) t.charge = Math.min(100, t.charge + pct);
    }

    /** Sort de base : gratuit tant que l'amélioration est active. */
    private abstract class Basic extends BaseAbility {
        Basic(String id, String name, Material icon, AbilitySlot slot, double[] cd, double range, double radius) {
            super(id, name, icon, slot, cd, range, radius, DamageType.MAGICAL);
        }
        void free(boolean on) { if (on) overrideCost(0); else clearCostOverride(); }
    }

    private void setUpgraded(boolean on) {
        upgraded = on;
        if (!on) Fx.clear(upgradeMark);
        for (int i = 1; i <= 3; i++) ((Basic) getAbility(i)).free(on);
    }

    /** Dépense l'amélioration : la recharge de l'ultime commence. */
    private void spendUpgrade(Player c, ChampionStats s) {
        setUpgraded(false);
        ((R) getAbility(4)).spent(c, s);
        refreshSlot(c, 4);
    }

    private int ultRank() { return Math.max(1, getLevelSystem().getAbilityRank(4)); }

    class Q extends Basic {
        Q() {
            super("q_heimerdinger", "Tourelle H-28G Évolution", Material.DISPENSER, AbilitySlot.Q,
                    new double[]{20, 20, 20, 20, 20}, 3.5, 0);
            resourceCost = 20; maxCharges = 3; chargeLockout = 1;
        }
        @Override void free(boolean on) {
            super.free(on);
            maxCharges = on ? 1 : 3; // la tourelle suprême ne demande aucune trousse
        }
        private double attack(ChampionStats s) { return Kit.at(getLevel(), 7, 11, 15, 19, 23) + 0.35 * s.getFinalAP(); }
        private double beam(ChampionStats s) { return Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.55 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            turrets.removeIf(x -> !x.pet.alive());
            if (upgraded) { apex(c, s); deferCooldown(); spendUpgrade(c, s); return; }
            var basics = turrets.stream().filter(x -> !x.apex).toList();
            for (int i = 0; i <= basics.size() - 3; i++) basics.get(i).pet.end(); // 3 au plus
            Turret tur = new Turret(c, false, attack(s), beam(s));
            tur.pet = Summon.of(c, Kit.ground(c, 3.5), IronGolem.class, "Tourelle H-28G")
                    .hp(Kit.byLevel(c, 130, 640) + Kit.byLevel(c, 0.05, 0.45) * s.getFinalAP())
                    .resist(Kit.byLevel(c, 10, 90), Kit.byLevel(c, 25, 66))
                    .attack(tur.attack, 1.75, 5.5, DmgType.MAGICAL).ranged(Material.IRON_NUGGET)
                    .fixed().scale(0.45).life(1_000_000).onTick(x -> tur.tick()).spawn();
            turrets.add(tur);
            dress(tur.pet, TURRET, 1);
            Kit.sound(c, Sound.BLOCK_ANVIL_PLACE, 0.7f, 1.6f);
        }
        private void apex(Player c, ChampionStats s) {
            int r = ultRank();
            double lvl = Math.max(0, Kit.level(c) - 6) / 12.0; // de 6 à 18
            double atk = Kit.at(r, 80, 100, 120) + 0.35 * s.getFinalAP();
            Turret tur = new Turret(c, true, atk, Kit.at(r, 100, 140, 180) + 0.70 * s.getFinalAP());
            tur.pet = Summon.of(c, Kit.ground(c, 4.5), IronGolem.class, "Tourelle H-28Q suprême")
                    .hp(725 + 800 * lvl + 0.50 * s.getFinalAP()).resist(30 + 60 * lvl, 30 + 60 * lvl)
                    .attack(atk, 1.05, 6.5, DmgType.MAGICAL).ranged(Material.FIRE_CHARGE)
                    .fixed().scale(0.8).life(160).onTick(x -> tur.tick())
                    .onHit((pet, target) -> {
                        tur.charge = Math.min(100, tur.charge + 20);
                        Kit.slow(target, 0.25, 20);
                        Fx.wave(target.getLocation(), 1.5, Material.ORANGE_STAINED_GLASS, 7);
                        for (var e : Kit.enemies(c, target.getLocation(), 1.5)) {
                            if (e.equals(target)) continue;
                            Kit.magic(c, e, atk);
                            Kit.slow(e, 0.25, 20);
                        }
                    }).spawn();
            turrets.add(tur);
            dress(tur.pet, APEX, 1.5);
            Kit.sound(c, Sound.BLOCK_ANVIL_PLACE, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pose une tourelle (3 au plus) : %.0f dégâts magiques par tir, rayon chargé de %.0f. Amélioré : tourelle suprême pendant 8 s.", attack(s), beam(s));
        }
    }

    class W extends Basic {
        W() {
            super("w_heimerdinger", "Micro-roquettes Hextech", Material.FIREWORK_ROCKET, AbilitySlot.W,
                    new double[]{11, 10, 9, 8, 7}, 11.5, 0);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
            previewLine(11.5, 2);
        }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.55 * s.getFinalAP(); }
        private double next(ChampionStats s) { return Kit.at(getLevel(), 10, 15, 20, 25, 30) + 0.12 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean up = upgraded;
            Map<UUID, Integer> count = new HashMap<>();
            int r = ultRank();
            double ap = s.getFinalAP(), first = first(s), next = next(s);
            double minion = Kit.at(getLevel(), 30, 45, 60, 75, 90) + 0.36 * ap;
            double upFirst = Kit.at(r, 135, 180, 225) + 0.45 * ap;
            Kit.repeat(5, 4, up ? 4 : 1, i -> {
                if (Kit.alive(c)) volley(c, e -> {
                    int n = count.merge(e.getUniqueId(), 1, Integer::sum);
                    double dmg;
                    if (up) dmg = n == 1 || Kit.isMinion(e) ? upFirst
                            : n <= 5 ? Kit.at(r, 32, 45, 58) + 0.12 * ap : Kit.at(r, 16, 22.5, 29) + 0.06 * ap;
                    else dmg = n == 1 ? first : Kit.isMinion(e) ? minion : next;
                    Kit.magic(c, e, dmg);
                    if (Kit.isChampion(e)) charge(c, 20);
                });
            });
            if (up) spendUpgrade(c, s);
        }
        /** Cinq roquettes parties en éventail qui se croisent au point visé. */
        private void volley(Player c, java.util.function.Consumer<LivingEntity> onHit) {
            Location eye = c.getEyeLocation();
            Vector look = eye.getDirection(), side = new Vector(-Kit.facing(c).getZ(), 0, Kit.facing(c).getX());
            Location aim = Kit.ground(c, 11).add(0, 1, 0);
            double d = Math.max(3, aim.distance(eye));
            Vector focus = eye.toVector().add(look.clone().multiply(d));
            for (int k = -2; k <= 2; k++) {
                Location from = eye.clone().add(side.clone().multiply(0.7 * k));
                if (from.getBlock().getType().isSolid()) from = eye.clone();
                fly(c, from.subtract(0, 0.3, 0), focus.clone().subtract(from.toVector()), 11.5, 0.4, 20, false, 1.2, ROCKET, null, onHit,
                        (hits, at) -> Fx.scatter(at, 0.8, Material.ORANGE_STAINED_GLASS, 4));
            }
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("5 roquettes convergentes : %.0f dégâts magiques, puis %.0f par roquette de plus sur la même cible. Amélioré : 4 salves.", first(s), next(s));
        }
    }

    class E extends Basic {
        E() {
            super("e_heimerdinger", "Grenade électro-tempête CH-2", Material.LIGHTNING_ROD, AbilitySlot.E,
                    new double[]{11, 11, 11, 11, 11}, 9.25, 2.5);
            resourceCost = 85;
            previewCircle(9.25, 2.5);
        }
        /** Grenade en cloche : touche le sol exactement au moment de chaque explosion. */
        private void lob(Location from, Location at, Vector dir, int flight, int jumps, double scale) {
            int end = flight + 10 * (jumps - 1);
            Fx.Model m = Fx.model(from, 0, scale, end + 4, GRENADE);
            Vector first = at.toVector().subtract(from.toVector());
            Kit.repeat(0, 1, end + 1, i -> {
                if (i >= end) { m.remove(); return; }
                if (i <= flight) {
                    double k = i / (double) flight;
                    m.move(from.clone().add(first.clone().multiply(k)).add(0, 0.3 + 7.2 * k * (1 - k), 0));
                } else {
                    double k = (i - flight) / 10.0, h = k % 1;
                    m.move(at.clone().add(dir.clone().multiply(3 * k)).add(0, 0.3 + 6 * h * (1 - h), 0));
                }
                if (i % 2 == 0) m.pose(0, i * 22, scale, 2);
            });
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 100, 140, 180, 220) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean up = upgraded;
            double dmg = up ? Kit.at(ultRank(), 100, 200, 300) + 0.60 * s.getFinalAP() : dmg(s);
            Location at = Kit.ground(c, 9.25);
            Vector dir = Kit.facing(c);
            int flight = 5 + (int) Math.max(3, at.distance(c.getLocation()) / 12 * 20);
            Set<UUID> hurt = new HashSet<>(); // un champion ne subit les dégâts qu'une fois par lancer
            int jumps = 0;
            for (int i = 0; i < (up ? 3 : 1); i++) {
                Location spot = at.clone().add(dir.clone().multiply(3.0 * i));
                if (i > 0 && Kit.wallAhead(at, dir, 3.0 * i)) break;
                jumps++;
                Kit.ring(spot, up ? 1.5 : 1, Material.YELLOW_STAINED_GLASS, flight + 10 * i);
                Kit.blast(c, spot, up ? 3 : 2.5, flight + 10 * i, Material.LIGHT_BLUE_STAINED_GLASS, l -> {
                    Fx.sphere(spot.clone().add(0, 0.5, 0), up ? 1.5 : 1, Material.SEA_LANTERN, 9); // cœur : zone d'étourdissement
                    Fx.bolt(spot, Material.LIGHT_BLUE_STAINED_GLASS);
                    boolean champion = false;
                    for (var e : l) {
                        if (!Kit.isChampion(e) || hurt.add(e.getUniqueId())) Kit.magic(c, e, dmg);
                        if (Kit.flatDistance(spot, e.getLocation()) <= (up ? 1.5 : 1.0) + 0.3) Kit.stun(e, 30);
                        else Kit.slow(e, 0.35, 40);
                        champion |= Kit.isChampion(e);
                    }
                    if (champion) charge(c, 100);
                    Kit.reveal(c, spot, 3, 25);
                    spot.getWorld().playSound(spot, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.8f, 1.5f);
                });
            }
            lob(c.getEyeLocation(), at, dir, flight, jumps, up ? 1.7 : 1.1);
            Kit.sound(c, Sound.ENTITY_SNOWBALL_THROW, 1f, 0.7f);
            if (up) spendUpgrade(c, s);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Grenade : %.0f dégâts magiques, ralentit de 35%% (2 s), étourdit 1,5 s au centre et charge les tourelles proches. Amélioré : 3 rebonds.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_heimerdinger", "AMÉLIORATION !", Material.REDSTONE_TORCH, AbilitySlot.R,
                    new double[]{100, 85, 70}, 0, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        void spent(Player c, ChampionStats s) { clearCostOverride(); triggerCooldown(c, s); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (upgraded) { // annulation : le mana n'est pas rendu, 3 s avant de pouvoir recommencer
                setUpgraded(false);
                spent(c, s);
                reduceCooldown(c, getRemainingCooldown(c) - 3);
                deferCooldown();
                return;
            }
            setUpgraded(true);
            overrideCost(0);
            deferCooldown();
            upgradeMark = Fx.itemOn(c, Material.COMPARATOR, 2.7, 0.9, 12_000);
            Fx.rise(c, Material.GOLD_BLOCK, 10);
            Kit.msg(c, "🔧 Prochain sort amélioré !", NamedTextColor.GOLD);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Le prochain sort de base est gratuit et bien plus puissant : tourelle suprême, 4 salves de roquettes ou grenade à rebonds. Relancer annule.";
        }
    }
}
