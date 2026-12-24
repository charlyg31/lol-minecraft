package fr.lolmc.champion.impl.mid;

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
            Kit.beam(from, dir, 9, Material.LIGHT_BLUE_STAINED_GLASS, 6);
            from.getWorld().playSound(from, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.8f);
            for (var e : Kit.inLine(owner, pet.location(), dir, 9, 0.5)) Kit.magic(owner, e, beam);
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
                        for (var e : Kit.enemies(c, target.getLocation(), 1.5)) {
                            if (e.equals(target)) continue;
                            Kit.magic(c, e, atk);
                            Kit.slow(e, 0.25, 20);
                        }
                    }).spawn();
            turrets.add(tur);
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
                Kit.shotFrom(c, from, focus.clone().subtract(from.toVector()), 11.5, 0.4, 20, false,
                        Material.FIREWORK_ROCKET, null, onHit, null);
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
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 100, 140, 180, 220) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean up = upgraded;
            double dmg = up ? Kit.at(ultRank(), 100, 200, 300) + 0.60 * s.getFinalAP() : dmg(s);
            Location at = Kit.ground(c, 9.25);
            Vector dir = Kit.facing(c);
            int flight = 5 + (int) Math.max(3, at.distance(c.getLocation()) / 12 * 20);
            Set<UUID> hurt = new HashSet<>(); // un champion ne subit les dégâts qu'une fois par lancer
            for (int i = 0; i < (up ? 3 : 1); i++) {
                Location spot = at.clone().add(dir.clone().multiply(3.0 * i));
                if (i > 0 && Kit.wallAhead(at, dir, 3.0 * i)) break;
                Kit.blast(c, spot, up ? 3 : 2.5, flight + 10 * i, Material.LIGHT_BLUE_STAINED_GLASS, l -> {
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
            Kit.msg(c, "🔧 Prochain sort amélioré !", NamedTextColor.GOLD);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Le prochain sort de base est gratuit et bien plus puissant : tourelle suprême, 4 salves de roquettes ou grenade à rebonds. Relancer annule.";
        }
    }
}
