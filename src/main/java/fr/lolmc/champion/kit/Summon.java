package fr.lolmc.champion.kit;

import fr.lolmc.LolPlugin;
import fr.lolmc.util.MobCombat;
import fr.lolmc.util.TargetingUtil;
import fr.lolmc.util.VirtualHP;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Créature ou tourelle invoquée par un champion (Tentacule, Tourelle H-28G, Araignée…). Elle a de
 * vrais PV LoL, les ennemis peuvent l'attaquer, et ses coups sont attribués à son maître.
 * <pre>
 *   Summon.of(c, loc, Spider.class, "Araignée").hp(200).attack(20, 1.0, 2.0, DmgType.MAGICAL)
 *         .life(400).onHit((pet, target) -&gt; ...).spawn();
 * </pre>
 */
public final class Summon {

    private static final Map<UUID, Summon> ACTIVE = new ConcurrentHashMap<>();

    private final Player owner;
    private final Location at;
    private final Class<? extends Mob> type;
    private final String name;
    private double hp = 100, armor = 0, mr = 0, damage = 0, attacksPerSec = 1, range = 2, aggro = 10, scale = 1, speed = 1.2;
    private TargetingUtil.DmgType dmgType = TargetingUtil.DmgType.MAGICAL;
    private int life = 200;
    private boolean fixed = false, targetable = true;
    private Material projectile;
    private java.util.function.BiConsumer<Summon, LivingEntity> onHit;
    private java.util.function.Consumer<Summon> onTick, onEnd;

    private Mob mob;
    private LivingEntity forced;
    private int age, nextAttack;
    private boolean ended;

    private Summon(Player owner, Location at, Class<? extends Mob> type, String name) {
        this.owner = owner; this.at = at.clone(); this.type = type; this.name = name;
    }

    public static Summon of(Player owner, Location at, Class<? extends Mob> type, String name) {
        return new Summon(owner, at, type, name);
    }

    public Summon hp(double v) { hp = Math.max(1, v); return this; }
    public Summon resist(double armor, double mr) { this.armor = armor; this.mr = mr; return this; }
    /** @param range portée de l'attaque en blocs */
    public Summon attack(double damage, double attacksPerSec, double range, TargetingUtil.DmgType type) {
        this.damage = damage; this.attacksPerSec = Math.max(0.05, attacksPerSec); this.range = range; this.dmgType = type; return this;
    }
    /** Durée de vie en ticks. */
    public Summon life(int ticks) { life = ticks; return this; }
    /** Ne se déplace pas (tourelle, tentacule, plante). */
    public Summon fixed() { fixed = true; return this; }
    /** Les ennemis ne peuvent pas l'attaquer. */
    public Summon untargetable() { targetable = false; return this; }
    /** Attaque à distance avec ce projectile. */
    public Summon ranged(Material projectile) { this.projectile = projectile; return this; }
    /** Distance (blocs) à laquelle elle repère un ennemi. */
    public Summon aggro(double blocks) { aggro = blocks; return this; }
    public Summon scale(double v) { scale = v; return this; }
    /** Vitesse de déplacement relative (1.2 par défaut). */
    public Summon speed(double v) { speed = v; return this; }
    /** Après chaque coup porté. */
    public Summon onHit(java.util.function.BiConsumer<Summon, LivingEntity> v) { onHit = v; return this; }
    /** Toutes les 5 ticks. */
    public Summon onTick(java.util.function.Consumer<Summon> v) { onTick = v; return this; }
    /** Mort ou fin de vie. */
    public Summon onEnd(java.util.function.Consumer<Summon> v) { onEnd = v; return this; }

    public Summon spawn() {
        mob = at.getWorld().spawn(at, type, m -> {
            m.customName(Component.text(name, NamedTextColor.LIGHT_PURPLE));
            m.setCustomNameVisible(true);
            m.setPersistent(false);
            m.setRemoveWhenFarAway(false);
            m.setSilent(true);
            m.setCanPickupItems(false);
            if (m instanceof org.bukkit.entity.Ageable a) a.setAdult();
            if (m.getEquipment() != null) m.getEquipment().clear();
            var sc = m.getAttribute(org.bukkit.attribute.Attribute.SCALE);
            if (sc != null) sc.setBaseValue(scale);
            var kb = m.getAttribute(org.bukkit.attribute.Attribute.KNOCKBACK_RESISTANCE);
            if (kb != null) kb.setBaseValue(1);
        });
        Bukkit.getMobGoals().removeAllGoals(mob); // elle n'obéit qu'à ce code
        if (fixed) mob.setAI(false);
        VirtualHP.init(mob, hp);
        MobCombat.setStats(mob, damage, attacksPerSec, armor, mr, 0, 0);
        ACTIVE.put(mob.getUniqueId(), this);
        new BukkitRunnable() { @Override public void run() {
            if (ended) { cancel(); return; }
            if (!mob.isValid() || mob.isDead() || !owner.isOnline() || !Kit.hasChampion(owner)
                    || !owner.getWorld().equals(mob.getWorld()) || age >= life) { end(); cancel(); return; }
            tick();
            age += 5;
        }}.runTaskTimer(LolPlugin.getInstance(), 5L, 5L);
        return this;
    }

    private void tick() {
        if (onTick != null) onTick.accept(this);
        if (ended || damage <= 0 && onHit == null) return;
        var cc = LolPlugin.getInstance().getCCManager();
        if (cc.isStunned(mob.getUniqueId())) { mob.getPathfinder().stopPathfinding(); return; }
        LivingEntity t = target();
        if (t == null) {
            if (!fixed) {
                double d = mob.getLocation().distance(owner.getLocation());
                if (d > 25) mob.teleport(owner.getLocation());
                else if (d > 4) mob.getPathfinder().moveTo(owner.getLocation(), speed);
            }
            return;
        }
        double d = mob.getLocation().distance(t.getLocation());
        if (d > range + 0.5) {
            if (!fixed && !cc.isRooted(mob.getUniqueId())) mob.getPathfinder().moveTo(t.getLocation(), speed);
            return;
        }
        if (!fixed) mob.getPathfinder().stopPathfinding();
        mob.lookAt(t);
        if (age < nextAttack) return;
        nextAttack = age + (int) Math.max(5, Math.round(20 / attacksPerSec));
        if (!fixed) mob.swingMainHand();
        Runnable hit = () -> {
            if (ended || !TargetingUtil.isEnemy(owner, t)) return;
            if (damage > 0) TargetingUtil.dealDamage(owner, t, damage, dmgType);
            if (onHit != null) onHit.accept(this, t);
        };
        if (projectile != null)
            TargetingUtil.launchHoming(owner, mob.getEyeLocation(), t, 16, new ItemStack(projectile), 0.4f, null, true, hit);
        else hit.run();
        mob.getWorld().playSound(mob.getLocation(), projectile != null ? Sound.ENTITY_ARROW_SHOOT : Sound.ENTITY_PLAYER_ATTACK_WEAK, 0.5f, 1.2f);
    }

    private LivingEntity target() {
        double reach = fixed ? range + 0.5 : aggro;
        if (forced != null) {
            if (TargetingUtil.isEnemy(owner, forced) && forced.isValid() && forced.getWorld().equals(mob.getWorld())
                    && forced.getLocation().distance(mob.getLocation()) <= (fixed ? reach : 20)) return forced;
            if (!fixed || !forced.isValid() || forced.isDead()) forced = null;
        }
        LivingEntity best = null; double bestD = reach;
        for (var e : mob.getWorld().getNearbyLivingEntities(mob.getLocation(), reach)) {
            if (e.equals(mob) || !TargetingUtil.isEnemy(owner, e)) continue;
            double d = e.getLocation().distance(mob.getLocation());
            if (d < bestD) { best = e; bestD = d; }
        }
        return best;
    }

    /** Oblige la créature à attaquer cette cible en priorité. */
    public void focus(LivingEntity target) { forced = target; }

    /** Fait disparaître la créature (appelle onEnd une seule fois). */
    public void end() {
        if (ended) return;
        ended = true;
        if (mob != null) {
            ACTIVE.remove(mob.getUniqueId());
            if (mob.isValid() && !mob.isDead()) mob.remove();
        }
        if (onEnd != null) onEnd.accept(this);
    }

    public boolean alive() { return !ended && mob != null && mob.isValid() && !mob.isDead(); }
    public Mob mob() { return mob; }
    public Player owner() { return owner; }
    public Location location() { return mob.getLocation(); }
    public void setDamage(double v) { damage = v; }
    /** Durée de vie prolongée de {@code ticks}. */
    public void extend(int ticks) { life += ticks; }

    // ── Registre ──

    public static Summon get(org.bukkit.entity.Entity e) { return e == null ? null : ACTIVE.get(e.getUniqueId()); }
    /** Maître d'une créature invoquée, ou null. */
    public static Player ownerOf(org.bukkit.entity.Entity e) { Summon s = get(e); return s == null ? null : s.owner; }
    /** Créatures vivantes de ce joueur portant ce nom (null : toutes). */
    public static List<Summon> of(Player owner, String name) {
        List<Summon> l = new ArrayList<>();
        for (Summon s : ACTIVE.values()) if (s.owner.equals(owner) && (name == null || s.name.equals(name)) && s.alive()) l.add(s);
        l.sort(java.util.Comparator.comparingInt((Summon s) -> s.age).reversed()); // la plus ancienne d'abord
        return l;
    }
    /** {@code caster} peut-il attaquer cette créature ? */
    public static boolean attackable(Player caster, org.bukkit.entity.Entity e) {
        Summon s = get(e);
        return s != null && s.targetable && !s.owner.equals(caster)
                && LolPlugin.getInstance().getTeamManager().areEnemies(s.owner, caster);
    }
    public static void removeAll(UUID ownerId) {
        for (Summon s : new ArrayList<>(ACTIVE.values())) if (s.owner.getUniqueId().equals(ownerId)) s.discard();
    }
    public static void removeAll() { for (Summon s : new ArrayList<>(ACTIVE.values())) s.discard(); }
    private void discard() { onEnd = null; end(); }
}
