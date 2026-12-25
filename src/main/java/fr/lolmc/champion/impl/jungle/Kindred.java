package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.game.JungleManager.MonsterType;
import fr.lolmc.game.JungleManager;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import fr.lolmc.util.Untargetable;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Wolf;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Kindred, valeurs du wiki LoL. */
public final class Kindred extends BaseChampion {

    private static final MonsterType[][] PREY = {
            {MonsterType.SCUTTLE_CRAB},
            {MonsterType.SCUTTLE_CRAB, MonsterType.RAPTOR, MonsterType.GROMP},
            {MonsterType.KRUG, MonsterType.BLUE_BUFF, MonsterType.MURKWOLF, MonsterType.RED_BUFF}};

    // Marque de Kindred
    private int marks = 0;
    private Player prey;
    private long preyActiveAt = 0, nextPreyAt = 0, nextWolfAt = 0, wolfPreyUntil = 0;
    private MonsterType wolfPrey; // null au-delà de 8 marques : n'importe quel monstre épique
    private final Map<UUID, Long> hunted = new HashMap<>(), lastFight = new HashMap<>();
    // Frénésie de Loup
    private double vigor = 0;
    private Location lastPos;
    private Summon wolf;
    private Location wolfZone;
    private LivingEntity lastTarget;
    // Terreur mortelle
    private LivingEntity dreaded;
    private long dreadUntil = 0;
    private int dreadHits = 0;
    private List<Display> dreadMark = new ArrayList<>(); // croc au-dessus de la cible, plus gros à chaque attaque
    private BukkitTask territory;                        // dessin de la zone de Loup
    // Repos d'Agneau
    private Location respite;
    private long respiteUntil = 0;
    private final Map<UUID, Double> floors = new HashMap<>();

    /** Tête de Loup, gueule vers l'avant. */
    private static final List<Part> WOLF_HEAD = List.of(
            new Part(Material.BLACK_CONCRETE, 0, 0.2, 0, 1.3, 1.1, 1.2), new Part(Material.BLACK_CONCRETE, 0, 0.1, 1, 0.7, 0.35, 1.0),
            new Part(Material.BLACK_CONCRETE, 0, -0.35, 0.8, 0.6, 0.2, 0.9, 0.4), new Part(Material.WHITE_CONCRETE, 0, 0.45, 0.62, 0.9, 0.6, 0.08),
            new Part(Material.LIGHT_BLUE_CONCRETE, 0.28, 0.5, 0.68, 0.22, 0.14, 0.06), new Part(Material.LIGHT_BLUE_CONCRETE, -0.28, 0.5, 0.68, 0.22, 0.14, 0.06),
            new Part(Material.BLACK_CONCRETE, 0.45, 1, -0.2, 0.25, 0.7, 0.2, -0.3), new Part(Material.BLACK_CONCRETE, -0.45, 1, -0.2, 0.25, 0.7, 0.2, -0.3),
            new Part(Material.BONE_BLOCK, 0.25, -0.12, 1.35, 0.1, 0.25, 0.1), new Part(Material.BONE_BLOCK, -0.25, -0.12, 1.35, 0.1, 0.25, 0.1),
            new Part(Material.BLUE_STAINED_GLASS, 0, 0.2, -1.2, 0.9, 0.8, 1.3), new Part(Material.BLUE_STAINED_GLASS, 0, 0.2, -2.1, 0.5, 0.45, 0.9));
    /** Repos d'Agneau : masque d'Agnelle en l'air et six cierges sur le bord. */
    private static final List<Part> SANCTUARY = sanctuary();
    private static List<Part> sanctuary() {
        List<Part> l = new ArrayList<>(List.of(
                new Part(Material.WHITE_CONCRETE, 0, 4.6, 0, 1.1, 1.3, 0.5), new Part(Material.BLACK_CONCRETE, 0, 4.1, 0.05, 0.6, 0.5, 0.55),
                new Part(Material.LIGHT_BLUE_CONCRETE, 0.28, 4.75, 0, 0.22, 0.14, 0.56), new Part(Material.LIGHT_BLUE_CONCRETE, -0.28, 4.75, 0, 0.22, 0.14, 0.56),
                new Part(Material.BONE_BLOCK, 0.7, 5.2, 0, 0.5, 0.25, 0.3), new Part(Material.BONE_BLOCK, -0.7, 5.2, 0, 0.5, 0.25, 0.3)));
        for (int i = 0; i < 6; i++) {
            double a = Math.PI * i / 3, x = Math.cos(a) * 5.35, z = Math.sin(a) * 5.35;
            l.add(new Part(Material.QUARTZ_BLOCK, x, 0.9, z, 0.4, 1.8, 0.4));
            l.add(new Part(Material.SEA_LANTERN, x, 2.0, z, 0.3, 0.4, 0.3));
        }
        return l;
    }
    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    private void markDread(LivingEntity t) {
        Fx.clear(dreadMark);
        dreadMark = Fx.itemOn(t, Material.BONE, 2.7, 0.55 + 0.25 * dreadHits, 80);
    }

    public Kindred() {
        super("kindred", "Kindred", ChampionRole.JUNGLE,
                new ChampionStats(595, 65, 0, 29, 33, 0.625, 0, 325, 5, 7));
        getStats().setGrowthStats(104, 3.25, 4.7, 1.1, 0.03, 0.55);
        setLolAttackRange(500);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.MANA, 300, 35, 7, 0.4);
    }

    /** Portée bonus en blocs : 0,75 à 4 marques, puis 0,25 toutes les 3 marques (max 2,5). */
    private double bonusRange() { return marks < 4 ? 0 : Math.min(2.5, 0.75 + 0.25 * ((marks - 4) / 3)); }
    private void addMark(Player c) {
        marks++;
        Kit.msg(c, "🐺 Marque de Kindred : " + marks, NamedTextColor.AQUA);
        Fx.rise(c, Material.LIGHT_BLUE_STAINED_GLASS, 10);
        Kit.sound(c, Sound.ENTITY_WOLF_GROWL, 0.8f, 1f);
    }
    private boolean inWolfZone(LivingEntity e) {
        return wolf != null && wolf.alive() && e.getWorld().equals(wolfZone.getWorld())
                && Kit.flatDistance(e.getLocation(), wolfZone) <= 8;
    }

    @Override public void onTick(Player self) {
        setAutoAttackRange(6.3 + bonusRange());
        Location pos = self.getLocation();
        if (lastPos != null && lastPos.getWorld().equals(pos.getWorld()) && Kit.rank(self, 2) > 0)
            vigor = Math.min(100, vigor + Kit.flatDistance(lastPos, pos) / 0.27);
        lastPos = pos;
        hunt(self);
    }
    private void hunt(Player self) {
        long now = System.currentTimeMillis();
        // Agnelle : choisit un champion qu'elle n'a pas combattu depuis 6 s ; marque active après 8 s
        if (prey != null && !Kit.hasChampion(prey)) prey = null;
        if (now >= nextPreyAt) {
            List<Player> l = Kit.allEnemies(self);
            l.removeIf(p -> now - hunted.getOrDefault(p.getUniqueId(), 0L) < 240000 || now - lastFight.getOrDefault(p.getUniqueId(), 0L) < 6000);
            if (!l.isEmpty()) {
                prey = l.get((int) (Math.random() * l.size()));
                preyActiveAt = now + 8000; nextPreyAt = now + 75000;
                Kit.msg(self, "🏹 Agnelle chasse " + prey.getName(), NamedTextColor.AQUA);
            }
        }
        // Loup : un type de monstre pendant 180 s, à partir de 2:53
        if (wolfPreyUntil > 0 && now > wolfPreyUntil) { wolfPreyUntil = 0; nextWolfAt = now + 45000; }
        if (wolfPreyUntil == 0 && now >= nextWolfAt && InstanceHelper.gameManager(self).getElapsedSeconds() >= 173) {
            wolfPreyUntil = now + 180000;
            MonsterType[] pool = marks >= 8 ? null : PREY[marks == 0 ? 0 : marks < 4 ? 1 : 2];
            wolfPrey = pool == null ? null : pool[(int) (Math.random() * pool.length)];
            Kit.msg(self, "🐺 Loup chasse : " + (wolfPrey == null ? "monstre épique" : wolfPrey.displayName), NamedTextColor.GRAY);
        }
    }
    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (!victim.equals(prey) || System.currentTimeMillis() < preyActiveAt) return;
        hunted.put(victim.getUniqueId(), System.currentTimeMillis());
        prey = null;
        addMark(self);
    }
    @Override public void onUnitKill(Player self, LivingEntity victim) {
        if (wolfPreyUntil == 0 || !Kit.isMonster(victim)) return;
        if (wolfPrey == null ? !Kit.isEpic(victim) : JungleManager.getMonsterType(victim) != wolfPrey) return;
        if (wolfPrey != null && wolfPrey.groupCount > 1 && !victim.getPersistentDataContainer()
                .has(new NamespacedKey(LolPlugin.getInstance(), "camp_large"), PersistentDataType.BYTE)) return;
        wolfPreyUntil = 0; nextWolfAt = System.currentTimeMillis() + 45000;
        addMark(self);
    }
    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (Kit.isChampion(target)) lastFight.put(target.getUniqueId(), System.currentTimeMillis());
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        if (attacker != null) lastFight.put(attacker.getUniqueId(), System.currentTimeMillis());
    }
    @Override public void onDeath(Player self, Player killer) {
        if (wolf != null) wolf.end();
        vigor = 100; lastPos = null; dreaded = null;
        Fx.clear(dreadMark);
    }
    @Override public boolean preventDeath(Player self, Player killer) {
        if (System.currentTimeMillis() >= respiteUntil || respite == null || !self.getWorld().equals(respite.getWorld())
                || Kit.flatDistance(self.getLocation(), respite) > 5.35) return false;
        getHPSystem().setCurrentHP(floors.getOrDefault(self.getUniqueId(), 0.10 * getHPSystem().getMaxHP()));
        return true;
    }

    class AA extends BasicAttackAbility {
        AA() { super("kindred", Material.BOW, 6.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            lastTarget = t;
            if (Kit.rank(c, 2) > 0) { // passif Vigueur du chasseur
                if (vigor >= 100 && Kit.hpRatio(c) < 0.999) {
                    vigor = 0;
                    Fx.rise(c, Material.WHITE_STAINED_GLASS, 6);
                    Kit.heal(c, c, Kit.byLevel(c, 47, 81) * (1 - Kit.hpRatio(c)));
                } else vigor = Math.min(100, vigor + 5);
            }
            if (!t.equals(dreaded) || System.currentTimeMillis() > dreadUntil) return;
            dreadUntil = System.currentTimeMillis() + 4000;
            if (++dreadHits < 3) { if (Kit.alive(t)) markDread(t); return; }
            dreaded = null;
            Fx.clear(dreadMark);
            fr.lolmc.champion.kit.SkinFx.as(c, 3, () -> ((E) getAbility(3)).pounce(c, s, t));
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_kindred", "Danse des flèches", Material.SPECTRAL_ARROW, AbilitySlot.Q,
                    new double[]{9, 9, 9, 9, 9}, 3, 0, DamageType.PHYSICAL);
            resourceCost = 35;
        }
        double wolfCooldown() { return Kit.at(getLevel(), 4, 3.5, 3, 2.5, 2); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 65, 90, 115, 140) + 0.75 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            boolean zone = inWolfZone(c);
            Kit.attackSpeed(c, 0.35 + 0.05 * marks, 80);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Fx.trail(c, Material.WHITE_STAINED_GLASS, 9);
            Kit.dashForward(c, 3, 5 + s.getFinalMovementSpeed() / 100, () -> {
                if (!Kit.alive(c)) return;
                List<LivingEntity> l = new ArrayList<>(Kit.enemies(c, c.getLocation(), 5.65 + bonusRange()));
                l.sort(Comparator.comparing((LivingEntity e) -> !e.equals(lastTarget))
                        .thenComparingDouble(e -> e.getLocation().distanceSquared(c.getLocation())));
                for (LivingEntity e : l.subList(0, Math.min(3, l.size())))
                    Kit.homing(c, e, 20, Material.SPECTRAL_ARROW, () -> { Kit.phys(c, e, dmg); Fx.cut(e, Material.LIGHT_BLUE_STAINED_GLASS, 1); });
                Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1f, 1.3f);
            });
            if (zone) { // recharge fixe dans le territoire de Loup
                deferCooldown();
                triggerCooldown(c, s);
                hasten(c);
            }
        }
        /** Ramène la recharge en cours à celle du territoire de Loup. */
        void hasten(Player c) {
            double extra = getRemainingCooldown(c) - wolfCooldown();
            if (extra > 0) reduceCooldown(c, extra);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée et flèches sur 3 ennemis : %.0f dégâts physiques, puis vitesse d'attaque accrue 4 s. Recharge de %.1f s dans la Frénésie de Loup.", dmg(s), wolfCooldown());
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_kindred", "Frénésie de Loup", Material.WOLF_ARMOR, AbilitySlot.W,
                    new double[]{18, 17, 16, 15, 14}, 5, 8, DamageType.MAGICAL);
            resourceCost = 40;
        }
        private double flat(ChampionStats s) {
            return Kit.at(getLevel(), 25, 30, 35, 40, 45) + 0.20 * s.getBonusAD() + 0.20 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (wolf != null && wolf.alive()) { cancelCast(); return; }
            double flat = flat(s);
            wolfZone = Kit.ground(c, 5);
            deferCooldown(); // la recharge part quand Loup s'en va
            territory = Kit.zone(c, wolfZone, 8, 170, 10, Material.BLUE_STAINED_GLASS, l -> {});
            // Loup attaque plus vite avec 25 % de la vitesse d'attaque bonus de Kindred
            wolf = Summon.of(c, wolfZone, Wolf.class, "Loup").untargetable().life(170).aggro(0.1).scale(1.4).speed(1.6)
                    .attack(0, 1.0 * (1 + 0.25 * s.getBonusAttackSpeedRatio()), 1.8, DmgType.MAGICAL)
                    .onEnd(pet -> { territory.cancel(); triggerCooldown(c, s); })
                    .onHit((pet, e) -> {
                        Fx.cut(e, Material.BLUE_ICE, 2);
                        double pct = (0.015 + 0.01 * marks) * Kit.hp(e);
                        if (Kit.isMonster(e)) {
                            Kit.magic(c, e, 1.65 * flat + Math.min(1.65 * pct, 112.5 + 15 * marks));
                            Kit.slow(e, 0.50, 40);
                        } else Kit.magic(c, e, flat + pct);
                    })
                    .onTick(pet -> {
                        if (!Kit.alive(c) || !inWolfZone(c)) { pet.end(); return; } // Agnelle quitte la zone
                        pet.focus(choose(c, pet));
                    }).spawn();
            ((Q) getAbility(1)).hasten(c);
            Kit.sound(c, Sound.ENTITY_WOLF_GROWL, 1f, 0.7f);
        }
        /** Dernière cible d'Agnelle, puis champions, puis le plus proche. */
        private LivingEntity choose(Player c, Summon pet) {
            if (Kit.alive(lastTarget) && Kit.isEnemy(c, lastTarget) && inWolfZone(lastTarget)) return lastTarget;
            LivingEntity best = null;
            double bestD = 1e9;
            for (LivingEntity e : Kit.enemies(c, wolfZone, 8)) {
                double d = e.getLocation().distance(pet.location()) + (Kit.isChampion(e) ? 0 : 1000);
                if (d < bestD) { bestD = d; best = e; }
            }
            return best;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : bouger et attaquer charge un soin. Actif : pendant 8,5 s, Loup attaque dans la zone : %.0f dégâts magiques + 1,5%% des PV actuels (+1%% par marque). La recharge part à la fin.", flat(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_kindred", "Terreur mortelle", Material.WOLF_SPAWN_EGG, AbilitySlot.E,
                    new double[]{14, 12.5, 11, 9.5, 8}, 5.65, 0, DamageType.PHYSICAL);
            resourceCost = 50;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 110, 140, 170, 200) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 5.65 + bonusRange());
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible", NamedTextColor.GRAY); return; }
            double slow = Math.min(0.99, 0.30 + 0.05 * s.getFinalAP() / 100);
            Kit.homing(c, e, 20, Material.SPECTRAL_ARROW, () -> {
                Kit.slow(e, slow, 30);
                dreaded = e; dreadHits = 0;
                dreadUntil = System.currentTimeMillis() + 4000;
                lastTarget = e;
                markDread(e);
            });
            Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1f, 0.7f);
        }
        void pounce(Player c, ChampionStats s, LivingEntity t) {
            double missing = (0.05 + 0.005 * marks) * Kit.missingHp(t);
            if (Kit.isMonster(t)) missing = Math.min(200, missing);
            double crit = Math.min(1, s.getFinalCritChance()) * (0.50 + 0.5 * s.getBonusCritDamage());
            Kit.phys(c, t, (dmg(s) + missing) * (1 + crit));
            Vector dir = Kit.toward(c.getLocation(), t.getLocation());
            Location at = t.getLocation().add(0, 1, 0);
            Fx.Model head = Fx.model(at.clone().subtract(dir.clone().multiply(3)).add(0, 1.5, 0), yaw(dir), 1.1, 14, WOLF_HEAD);
            head.pose(yaw(dir), 25, 1.1, 1);
            Kit.repeat(1, 1, 9, i -> { // bond à travers la cible
                double k = i / 4.0;
                head.move(at.clone().add(dir.clone().multiply(-3 + 3 * k)).add(0, 1.5 - 1.3 * Math.min(1, k), 0));
                if (i == 8) head.remove();
            });
            Fx.cut(t, Material.BLUE_ICE, 4);
            Kit.sound(c, Sound.ENTITY_WOLF_GROWL, 1f, 0.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ralentit une cible 1,5 s. À la 3e attaque contre elle, Loup bondit : %.0f + 5%% des PV manquants en dégâts physiques.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_kindred", "Repos d'Agneau", Material.TOTEM_OF_UNDYING, AbilitySlot.R,
                    new double[]{160, 140, 120}, 0, 5.35, DamageType.TRUE);
            resourceCost = 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double heal = Kit.at(getLevel(), 225, 300, 375);
            Location at = c.getLocation();
            respite = at;
            respiteUntil = System.currentTimeMillis() + 4000;
            floors.clear();
            Kit.sound(c, Sound.BLOCK_BELL_RESONATE, 1f, 1.2f);
            // Un gros coup ne tue personne dans la zone, allié comme ennemi
            for (Player p : at.getWorld().getPlayers()) if (Kit.hasChampion(p) && !p.equals(c)) Kit.guardDeath(p, 80, true, () -> {
                if (!p.getWorld().equals(at.getWorld()) || Kit.flatDistance(p.getLocation(), at) > 5.35) return false;
                Kit.champ(p).getHPSystem().setCurrentHP(floors.getOrDefault(p.getUniqueId(), 0.10 * Kit.maxHp(p)));
                return true;
            });
            Kit.zone(c, at, 5.35, 80, 10, Material.WHITE_STAINED_GLASS, l -> {});
            Fx.model(at, c.getLocation().getYaw() + 180, 1, 80, SANCTUARY);
            Kit.repeat(0, 1, 81, i -> {
                if (i == 80) { Fx.wave(at, 5.35, Material.WHITE_STAINED_GLASS, 12); Fx.pillar(at, 2, 6, Material.LIGHT_BLUE_STAINED_GLASS, 14); }
                for (LivingEntity e : at.getWorld().getNearbyLivingEntities(at, 5.35)) {
                    if (!Kit.alive(e) || !(Kit.isChampion(e) || Kit.isMinion(e) || Kit.isMonster(e))
                            || Kit.flatDistance(e.getLocation(), at) > 5.35) continue;
                    if (i == 80) heal(c, e, heal); else protect(e);
                }
            });
        }
        /** À 10 % des PV : plus aucun dégât ni soin tant que la cible reste dans la zone. */
        private void protect(LivingEntity e) {
            double floor = floors.computeIfAbsent(e.getUniqueId(), _ -> Math.min(Kit.hp(e), 0.10 * Kit.maxHp(e)));
            if (Kit.hp(e) > floor + 0.5) return;
            if (e instanceof Player p) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 3, 4, false, false));
                Kit.champ(p).getHPSystem().setCurrentHP(floor);
            } else Untargetable.apply(e, 3);
        }
        private void heal(Player c, LivingEntity e, double amount) {
            if (Kit.isChampion(e)) Fx.rise(e, Material.LIME_STAINED_GLASS, 6);
            if (e instanceof Player p) {
                if (Kit.isEnemy(c, p)) Kit.champ(p).getHPSystem().heal(amount); else Kit.heal(c, p, amount);
            } else fr.lolmc.util.VirtualHP.heal(e, amount);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Zone sacrée de 4 s : à 10%% de ses PV, plus rien ne peut blesser ni soigner un allié ou un ennemi qui s'y trouve. À la fin, soigne tous les présents de %.0f PV.",
                    Kit.at(getLevel(), 225, 300, 375));
        }
    }
}
