package fr.lolmc.champion.kit;

import fr.lolmc.LolPlugin;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.game.JungleManager;
import fr.lolmc.game.MinionManager;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.util.TargetingUtil;
import fr.lolmc.util.TargetingUtil.DmgType;
import fr.lolmc.util.VisualEffectUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Boîte à outils des champions : ciblage, dégâts, soins, contrôles, projectiles, zones, ruées,
 * pièges et murs. Distances en blocs (100 unités LoL = 1 bloc), durées en ticks (20 = 1 s).
 */
public final class Kit {

    private Kit() {}

    // ══ Champion ══════════════════════════════════════════════════

    public static boolean hasChampion(Player p) { return LolPlugin.getInstance().getChampionManager().hasChampion(p); }
    /** Champion du joueur (null s'il n'en a pas). */
    public static BaseChampion champ(Player p) { return LolPlugin.getInstance().getChampionManager().getChampion(p); }
    public static ChampionStats stats(Player p) { return champ(p).getStats(); }
    public static int level(Player p) { return hasChampion(p) ? champ(p).getLevelSystem().getLevel() : 1; }
    /** Rang du sort (1=Q … 4=R) ; 0 s'il n'est pas appris. */
    public static int rank(Player p, int slot) { return hasChampion(p) ? champ(p).getLevelSystem().getAbilityRank(slot) : 0; }
    /** Valeur entre {@code lvl1} et {@code lvl18}, linéaire selon le niveau. */
    public static double byLevel(Player p, double lvl1, double lvl18) { return lvl1 + (lvl18 - lvl1) * (level(p) - 1) / 17.0; }
    /** Valeur par paliers : {@code values[0]} dès le niveau 1, puis values[i] dès levels[i-1]. */
    public static double byStep(Player p, int[] levels, double... values) {
        int i = 0, l = level(p);
        while (i < levels.length && i + 1 < values.length && l >= levels[i]) i++;
        return values[i];
    }
    /** Valeur du rang (1…), sans déborder. */
    public static double at(int rank, double... values) { return values[Math.max(0, Math.min(rank, values.length) - 1)]; }
    public static boolean alive(LivingEntity e) {
        return e != null && e.isValid() && !e.isDead() && !(e instanceof Player p && p.getGameMode() == GameMode.SPECTATOR);
    }

    public static double hp(LivingEntity e) { return TargetingUtil.getRealHealth(e); }
    public static double maxHp(LivingEntity e) { return TargetingUtil.getRealMaxHealth(e); }
    public static double missingHp(LivingEntity e) { return Math.max(0, maxHp(e) - hp(e)); }
    public static double hpRatio(LivingEntity e) { double m = maxHp(e); return m <= 0 ? 0 : hp(e) / m; }

    public static boolean isChampion(LivingEntity e) { return e instanceof Player p && hasChampion(p); }
    public static boolean isMinion(LivingEntity e) { return MinionManager.isMinion(e); }
    public static boolean isMonster(LivingEntity e) { return JungleManager.isJungleMonster(e); }
    /** Dragon, larve, Héraut ou Baron. */
    public static boolean isEpic(LivingEntity e) {
        if (!isMonster(e)) return false;
        var t = JungleManager.getMonsterType(e);
        return t != null && (t.name().startsWith("DRAGON_") || t == JungleManager.MonsterType.VOIDGRUB
                || t == JungleManager.MonsterType.HERALD || t == JungleManager.MonsterType.BARON);
    }

    // ══ Messages et sons ══════════════════════════════════════════

    public static void msg(Player p, String text, NamedTextColor color) { p.sendActionBar(Component.text(text, color)); }
    public static void sound(Player c, Sound s, float volume, float pitch) { c.getWorld().playSound(c.getLocation(), s, volume, pitch); }

    // ══ Ciblage ═══════════════════════════════════════════════════

    public static boolean isEnemy(Player c, LivingEntity e) { return TargetingUtil.isEnemy(c, e); }
    /** Ennemi visé (champion, sbire ou monstre), ou null. */
    public static LivingEntity aimed(Player c, double range) { return TargetingUtil.getTargetedEnemy(c, range); }
    /** Champion ennemi visé, ou null. */
    public static Player aimedChampion(Player c, double range) {
        Player best = null; double bestDot = 0.94;
        Vector dir = c.getEyeLocation().getDirection();
        for (Player p : enemyChampions(c, c.getLocation(), range)) {
            if (!c.canSee(p)) continue;
            Vector to = p.getLocation().add(0, 1, 0).toVector().subtract(c.getEyeLocation().toVector());
            double dot = to.lengthSquared() < 1e-6 ? 1 : to.normalize().dot(dir);
            if (dot > bestDot) { bestDot = dot; best = p; }
        }
        return best;
    }
    /** Champion allié visé (jamais soi-même), ou null. */
    public static Player aimedAlly(Player c, double range) {
        Player best = null; double bestDot = 0.94;
        Vector dir = c.getEyeLocation().getDirection();
        for (Player p : allies(c, c.getLocation(), range, false)) {
            Vector to = p.getLocation().add(0, 1, 0).toVector().subtract(c.getEyeLocation().toVector());
            double dot = to.lengthSquared() < 1e-6 ? 1 : to.normalize().dot(dir);
            if (dot > bestDot) { bestDot = dot; best = p; }
        }
        return best;
    }
    /** Allié visé, sinon soi-même. */
    public static Player aimedAllyOrSelf(Player c, double range) { Player a = aimedAlly(c, range); return a != null ? a : c; }
    /** Point au sol visé. */
    public static Location ground(Player c, double range) { return TargetingUtil.getAimedGroundLocation(c, range); }
    public static List<LivingEntity> enemies(Player c, Location center, double radius) {
        return TargetingUtil.entitiesInRadius(c, center, radius);
    }
    public static List<LivingEntity> cone(Player c, double range, double angleDeg) { return TargetingUtil.enemiesInCone(c, range, angleDeg); }
    public static List<Player> enemyChampions(Player c, Location center, double radius) {
        List<Player> l = new ArrayList<>();
        for (Player p : center.getWorld().getPlayers())
            if (hasChampion(p) && isEnemy(c, p) && p.getLocation().distance(center) <= radius) l.add(p);
        return l;
    }
    /** Tous les champions ennemis vivants de la partie. */
    public static List<Player> allEnemies(Player c) { return enemyChampions(c, c.getLocation(), 1e6); }
    public static List<Player> allies(Player c, Location center, double radius, boolean includeSelf) {
        List<Player> l = new ArrayList<>();
        var tm = LolPlugin.getInstance().getTeamManager();
        for (Player p : center.getWorld().getPlayers()) {
            if (!hasChampion(p) || p.getGameMode() == GameMode.SPECTATOR || p.getLocation().distance(center) > radius) continue;
            if (p.equals(c) ? includeSelf : tm.areAllies(c, p)) l.add(p);
        }
        return l;
    }
    /** Ennemis dans un rectangle au sol partant de {@code from} vers {@code dir}. */
    public static List<LivingEntity> inLine(Player c, Location from, Vector dir, double length, double halfWidth) {
        List<LivingEntity> l = new ArrayList<>();
        Vector d = flat(dir);
        for (var e : TargetingUtil.entitiesInRadius(c, from.clone().add(d.clone().multiply(length / 2)), length / 2 + halfWidth + 1)) {
            Vector to = e.getLocation().toVector().subtract(from.toVector()).setY(0);
            double along = to.dot(d);
            if (along < -0.5 || along > length + 0.5) continue;
            if (to.subtract(d.clone().multiply(along)).length() <= halfWidth + 0.5) l.add(e);
        }
        return l;
    }
    /** Direction horizontale normalisée (vers l'avant si nulle). */
    public static Vector flat(Vector v) {
        Vector f = v.clone().setY(0);
        return f.lengthSquared() < 1e-6 ? new Vector(0, 0, 1) : f.normalize();
    }
    /** Direction horizontale du regard. */
    public static Vector facing(Player c) { return flat(c.getEyeLocation().getDirection()); }
    public static Vector toward(Location from, Location to) { return flat(to.toVector().subtract(from.toVector())); }

    // ══ Dégâts, soins, boucliers ══════════════════════════════════

    public static void magic(Player c, LivingEntity t, double amount) { TargetingUtil.dealDamage(c, t, amount, DmgType.MAGICAL); }
    public static void phys(Player c, LivingEntity t, double amount) { TargetingUtil.dealDamage(c, t, amount, DmgType.PHYSICAL); }
    public static void pure(Player c, LivingEntity t, double amount) { TargetingUtil.dealDamage(c, t, amount, DmgType.TRUE); }

    private static int onHitDepth = 0;
    /** Applique les effets à l'impact (objets et passif d'attaque) comme le ferait une attaque de base. */
    public static void onHitEffects(Player c, LivingEntity t) {
        if (!hasChampion(c) || !alive(t) || onHitDepth > 0) return;
        onHitDepth++;
        try {
            double ad = stats(c).getFinalAD();
            if (champ(c).getAbility(0) instanceof fr.lolmc.ability.base.BasicAttackAbility baa) baa.applyOnHit(c, stats(c), t, ad);
            fr.lolmc.item.ItemEffects.onAttackHit(c, t, ad, false);
        } finally { onHitDepth--; }
    }

    /** Dégâts répartis en {@code hits} coups égaux espacés de {@code period} ticks. */
    public static BukkitTask dot(Player c, LivingEntity t, double total, int hits, int period, DmgType type) {
        return repeat(period, period, hits, i -> { if (alive(t) && isEnemy(c, t)) TargetingUtil.dealDamage(c, t, total / hits, type); });
    }

    /** Soigne {@code target} (soi-même ou un allié), objets de soin compris. */
    public static void heal(Player c, Player target, double amount) {
        if (amount <= 0 || !hasChampion(target) || !alive(target)) return;
        if (hasChampion(c)) amount *= 1 + stats(c).getHealShieldPower();
        champ(target).getHPSystem().heal(amount);
        fr.lolmc.item.ItemEffects.onAllyHealShield(c, target, amount, 0);
    }
    /** Bouclier de {@code ticks} ticks ; renvoie la tâche qui le retire. */
    public static BukkitTask shield(Player c, Player target, double amount, int ticks) {
        if (amount <= 0 || !hasChampion(target)) return null;
        double v = hasChampion(c) ? amount * (1 + stats(c).getHealShieldPower()) : amount;
        ChampionStats s = stats(target);
        s.addShield(v);
        fr.lolmc.item.ItemEffects.onAllyHealShield(c, target, 0, v);
        return later(ticks, () -> s.addShield(-v));
    }
    /** Rend de la ressource (mana, énergie, furie). */
    public static void resource(Player c, double amount) {
        if (hasChampion(c) && champ(c).getResourceSystem() != null) champ(c).getResourceSystem().addCurrent(amount);
    }
    /** Bonus temporaire : {@code apply} maintenant, {@code revert} après {@code ticks}. */
    public static BukkitTask buff(int ticks, Runnable apply, Runnable revert) { apply.run(); return later(ticks, revert); }
    public static void attackSpeed(Player p, double pct, int ticks) {
        ChampionStats s = stats(p); buff(ticks, () -> s.addBonusAttackSpeed(pct), () -> s.addBonusAttackSpeed(-pct));
    }
    public static void resist(Player p, double armor, double mr, int ticks) {
        ChampionStats s = stats(p);
        buff(ticks, () -> { s.addBonusArmor(armor); s.addBonusMR(mr); }, () -> { s.addBonusArmor(-armor); s.addBonusMR(-mr); });
    }
    public static void bonusAD(Player p, double ad, int ticks) {
        ChampionStats s = stats(p); buff(ticks, () -> s.addBonusAD(ad), () -> s.addBonusAD(-ad));
    }
    /** Réduit l'armure (0.2 = 20 %) de la cible pendant {@code ticks} (champions). */
    public static void shredArmor(LivingEntity t, double pct, int ticks) {
        if (!(t instanceof Player p) || !hasChampion(p)) return;
        double v = stats(p).getFinalArmor() * pct; ChampionStats s = stats(p);
        buff(ticks, () -> s.addBonusArmor(-v), () -> s.addBonusArmor(v));
    }
    public static void shredMR(LivingEntity t, double pct, int ticks) {
        if (!(t instanceof Player p) || !hasChampion(p)) return;
        double v = stats(p).getFinalMagicResist() * pct; ChampionStats s = stats(p);
        buff(ticks, () -> s.addBonusMR(-v), () -> s.addBonusMR(v));
    }
    public static void grievousWounds(LivingEntity t, int ticks) {
        if (t instanceof Player p && hasChampion(p)) stats(p).applyGrievousWounds(0.40, ticks * 50L);
    }

    // ══ Contrôles ═════════════════════════════════════════════════

    private static fr.lolmc.game.CCManager cc() { return LolPlugin.getInstance().getCCManager(); }
    public static void stun(LivingEntity t, int ticks) { cc().stun(t, ticks); }
    public static void root(LivingEntity t, int ticks) { cc().root(t, ticks); }
    public static void silence(LivingEntity t, int ticks) { cc().silence(t, ticks); }
    /** @param pct 0.4 = 40 % */
    public static void slow(LivingEntity t, double pct, int ticks) { cc().slowPct(t, pct, ticks); }
    public static void slowDecaying(LivingEntity t, double pct, int ticks) { cc().slowDecaying(t, pct, ticks); }
    public static void speed(Player p, double pct, int ticks) { cc().speedPct(p, pct, ticks); }
    public static void speedDecaying(Player p, double pct, int ticks) { cc().speedDecaying(p, pct, ticks); }
    public static boolean immobilized(LivingEntity t) { return cc().immobileRemainingMs(t.getUniqueId()) > 0; }
    public static boolean impaired(LivingEntity t) { return cc().isImpaired(t); }
    public static void cleanse(LivingEntity t) { cc().cleanse(t); cc().clearSlows(t.getUniqueId()); }

    /** Insensible aux contrôles et aux déplacements forcés ; retire aussi ceux en cours. */
    public static void ccImmune(LivingEntity t, int ticks) { cleanse(t); cc().grantCcImmunity(t, ticks); }

    /** Projette en l'air : la cible ne peut rien faire pendant {@code ticks}. */
    public static void knockup(LivingEntity t, int ticks) { cc().setAirborne(t, ticks); cc().stun(t, ticks); }

    /** Déplace la cible de {@code dist} blocs dans {@code dir} à {@code speed} blocs/s (s'arrête aux murs). */
    public static void push(LivingEntity t, Vector dir, double dist, double speed, Consumer<Boolean> onEnd) {
        if (cc().isCcImmune(t) || isEpic(t)) { if (onEnd != null) onEnd.accept(false); return; }
        cc().stun(t, Math.max(1, (int) Math.ceil(dist / speed * 20)));
        glide(t, () -> flat(dir), dist, speed, 60, onEnd);
    }
    /** Repousse la cible loin de {@code from}. */
    public static void knockback(LivingEntity t, Location from, double dist, double speed) {
        push(t, toward(from, t.getLocation()), dist, speed, null);
    }
    /** Attire la cible vers {@code to}, au plus {@code dist} blocs. */
    public static void pull(LivingEntity t, Location to, double dist, double speed) {
        double d = Math.min(dist, Math.max(0, flatDistance(t.getLocation(), to) - 1.2));
        if (d > 0.1) push(t, toward(t.getLocation(), to), d, speed, null);
    }
    /** Attire la cible jusque devant {@code c}, même s'il bouge. */
    public static void pullTo(LivingEntity t, Player c, double speed) {
        if (cc().isCcImmune(t) || isEpic(t)) return;
        cc().stun(t, 10);
        TargetingUtil.pullTo(t, c, 1.5, speed);
    }
    public static double flatDistance(Location a, Location b) { return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()); }

    /** Peur : la cible fuit {@code from} sans pouvoir agir. */
    public static void fear(LivingEntity t, Location from, int ticks) {
        Location src = from.clone();
        forcedWalk(t, ticks, "😱 Effrayé!", () -> toward(src, t.getLocation()), () -> false);
    }
    /** Charme : la cible marche vers {@code to} sans pouvoir agir. */
    public static void charm(LivingEntity t, LivingEntity to, int ticks) {
        forcedWalk(t, ticks, "💗 Charmé!", () -> toward(t.getLocation(), to.getLocation()),
                () -> !alive(to) || flatDistance(t.getLocation(), to.getLocation()) < 1.3);
    }
    /** Provocation : la cible marche vers le lanceur et l'attaque. */
    public static void taunt(LivingEntity t, Player by, int ticks) {
        forcedWalk(t, ticks, "😡 Provoqué!", () -> toward(t.getLocation(), by.getLocation()),
                () -> !alive(by) || flatDistance(t.getLocation(), by.getLocation()) < 1.6);
        if (t instanceof Player p && hasChampion(p) && !cc().isCcImmune(t)) repeat(5, 10, Math.max(1, ticks / 10), i -> {
            if (alive(p) && alive(by) && hasChampion(p) && p.getWorld().equals(by.getWorld())
                    && p.getLocation().distance(by.getLocation()) <= champ(p).getAutoAttackRange() && i % 2 == 0)
                TargetingUtil.dealDamage(p, by, stats(p).getFinalAD(), DmgType.PHYSICAL);
        });
        else if (t instanceof org.bukkit.entity.Mob m) m.setTarget(by);
    }
    private static void forcedWalk(LivingEntity t, int ticks, String text, java.util.function.Supplier<Vector> dir, BooleanSupplier hold) {
        if (cc().isCcImmune(t) || isEpic(t)) return;
        cc().stun(t, ticks); // aucune action ; la ténacité raccourcit l'étourdissement, donc la marche aussi
        if (t instanceof Player p) msg(p, text, NamedTextColor.LIGHT_PURPLE);
        new EffectTask() { int n = 0; @Override public void run() {
            if (n++ >= ticks || !alive(t) || !cc().isStunned(t.getUniqueId())) { cancel(); return; }
            if (!hold.getAsBoolean()) step(t, dir.get(), 0.11);
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }
    private static final Map<UUID, Long> ASLEEP = new ConcurrentHashMap<>();
    /** Sommeil : étourdie, réveillée par le prochain dégât (voir {@link #wake}). */
    public static void sleep(LivingEntity t, int ticks) {
        cc().stun(t, ticks);
        if (!cc().isStunned(t.getUniqueId())) return;
        ASLEEP.put(t.getUniqueId(), System.currentTimeMillis() + cc().immobileRemainingMs(t.getUniqueId()));
        if (t instanceof Player p) msg(p, "💤 Endormi!", NamedTextColor.LIGHT_PURPLE);
    }
    public static boolean isAsleep(LivingEntity t) { return ASLEEP.getOrDefault(t.getUniqueId(), 0L) > System.currentTimeMillis(); }
    /** Réveille la cible ; vrai si elle dormait. Appelé automatiquement quand elle subit des dégâts. */
    public static boolean wake(LivingEntity t) {
        if (ASLEEP.isEmpty()) return false;
        Long until = ASLEEP.remove(t.getUniqueId());
        if (until == null || until <= System.currentTimeMillis()) return false;
        cc().cleanse(t);
        return true;
    }
    private static final Map<UUID, Long> DISARMED = new ConcurrentHashMap<>();
    /** Désarme ou aveugle : plus d'attaque de base pendant {@code ticks}. */
    public static void disarm(LivingEntity t, int ticks) {
        if (cc().isCcImmune(t)) return;
        DISARMED.merge(t.getUniqueId(), System.currentTimeMillis() + ticks * 50L, Math::max);
        if (t instanceof Player p) msg(p, "🚫 Attaques impossibles!", NamedTextColor.GRAY);
    }
    public static boolean isDisarmed(UUID id) { return DISARMED.getOrDefault(id, 0L) > System.currentTimeMillis(); }
    /** Change la cible en créature inoffensive : ni attaque ni sort, vitesse réduite. */
    public static void polymorph(LivingEntity t, int ticks) { cc().silence(t, ticks); disarm(t, ticks); cc().slowPct(t, 0.60, ticks); }
    /** Intouchable : ni ciblé ni blessé. */
    public static void untargetable(LivingEntity t, int ticks) { fr.lolmc.util.Untargetable.apply(t, ticks); }
    /** Révèle ce point à l'équipe de {@code c}. */
    public static void reveal(Player c, Location at, double radius, int ticks) {
        for (Player p : enemyChampions(c, at, radius)) {
            Stealth.end(p);
            for (Player a : allies(c, c.getLocation(), 1e6, true)) REVEALED.put(new Pair(a.getUniqueId(), p.getUniqueId()), System.currentTimeMillis() + ticks * 50L);
        }
    }
    private record Pair(UUID viewer, UUID target) {}
    private static final Map<Pair, Long> REVEALED = new ConcurrentHashMap<>();
    /** Révèle un champion précis à l'équipe de {@code c}. */
    public static void reveal(Player c, LivingEntity t, int ticks) {
        if (!(t instanceof Player p)) return;
        for (Player a : allies(c, c.getLocation(), 1e6, true)) REVEALED.put(new Pair(a.getUniqueId(), p.getUniqueId()), System.currentTimeMillis() + ticks * 50L);
    }
    /** Le brouillard de guerre demande si {@code target} est révélé à {@code viewer}. */
    public static boolean isRevealedTo(Player viewer, Player target) {
        if (REVEALED.isEmpty()) return false;
        Pair k = new Pair(viewer.getUniqueId(), target.getUniqueId());
        Long until = REVEALED.get(k);
        if (until == null) return false;
        if (until > System.currentTimeMillis()) return true;
        REVEALED.remove(k);
        return false;
    }

    // ══ Protection contre la mort ═════════════════════════════════

    private record Guard(long until, java.util.function.BooleanSupplier save) {}
    private static final Map<UUID, List<Guard>> GUARDS = new ConcurrentHashMap<>();
    /**
     * Protège un joueur (soi-même ou un autre) d'un coup fatal pendant {@code ticks} : {@code save} est
     * appelé quand ses PV tombent à 0 et renvoie vrai s'il lui a rendu des PV. Un seul usage si vrai,
     * sauf {@code reusable}.
     */
    public static void guardDeath(Player target, int ticks, boolean reusable, java.util.function.BooleanSupplier save) {
        var list = GUARDS.computeIfAbsent(target.getUniqueId(), _ -> new java.util.concurrent.CopyOnWriteArrayList<>());
        long until = System.currentTimeMillis() + ticks * 50L;
        Guard[] g = new Guard[1];
        g[0] = new Guard(until, () -> {
            if (!save.getAsBoolean()) return false;
            if (!reusable) list.remove(g[0]);
            return true;
        });
        list.add(g[0]);
    }
    /** PV à 0 : quelque chose sauve-t-il ce joueur ? (sorts des alliés, passif du champion, Ange gardien) */
    public static boolean survives(Player victim, Player killer) {
        var list = GUARDS.get(victim.getUniqueId());
        if (list != null) {
            long now = System.currentTimeMillis();
            list.removeIf(g -> g.until() < now);
            for (Guard g : list) if (g.save().getAsBoolean() && hp(victim) > 0) return true;
        }
        return champ(victim).preventDeath(victim, killer) || fr.lolmc.item.ItemEffects.tryRevive(victim);
    }

    // ══ Projectiles et zones ══════════════════════════════════════

    /**
     * Projectile en ligne depuis les yeux du lanceur.
     * @param speed blocs/s ; @param width demi-largeur ; @param onEnd reçoit les touchés et le point d'arrêt (peut être null)
     */
    public static void shot(Player c, double range, double width, double speed, boolean pierce, Material visual,
                            Consumer<LivingEntity> onHit, BiConsumer<List<LivingEntity>, Location> onEnd) {
        shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), range, width, speed, pierce, visual, null, onHit, onEnd);
    }
    /** Projectile depuis un point et une direction quelconques ; {@code canHit} (peut être null) filtre les cibles. */
    public static void shotFrom(Player c, Location from, Vector dir, double range, double width, double speed, boolean pierce,
                                Material visual, java.util.function.Predicate<LivingEntity> canHit,
                                Consumer<LivingEntity> onHit, BiConsumer<List<LivingEntity>, Location> onEnd) {
        if (dir.lengthSquared() < 1e-6) dir = facing(c);
        TargetingUtil.launchSkillshot(c, from, dir, range, width, pierce, speed,
                visual == null ? null : new ItemStack(visual), (float) Math.clamp(width * 1.7, 0.9, 2.2), null, canHit, onHit, onEnd);
    }
    /** Projectile qui suit sa cible. */
    public static void homing(Player c, LivingEntity t, double speed, Material visual, Runnable onArrive) {
        homingFrom(c, c.getEyeLocation(), t, speed, visual, onArrive);
    }
    public static void homingFrom(Player c, Location from, LivingEntity t, double speed, Material visual, Runnable onArrive) {
        TargetingUtil.launchHoming(c, from, t, speed, visual == null ? null : new ItemStack(visual), 0.85f, null, true, onArrive);
    }
    /** Zone annoncée au sol qui frappe après {@code delay} ticks. */
    public static void blast(Player c, Location center, double radius, int delay, Material block, Consumer<List<LivingEntity>> onHit) {
        Location at = center.clone();
        ring(at, radius, block, Math.max(6, delay)); // annonce : bordure et sol teinté jusqu'à l'impact
        if (delay >= 6) Fx.disc(at, radius, block, delay);
        later(delay, () -> {
            if (!c.isOnline() || !hasChampion(c)) return;
            burst(at, block, radius);
            onHit.accept(enemies(c, at, radius));
        });
    }
    /** Zone persistante : {@code onTick} reçoit les ennemis présents tous les {@code period} ticks. */
    public static BukkitTask zone(Player c, Location center, double radius, int ticks, int period, Material block, Consumer<List<LivingEntity>> onTick) {
        Location at = center.clone();
        SkinFx.moment(SkinArt.When.ZONE, at, radius, ticks, null);
        return repeat(0, period, Math.max(1, ticks / period), i -> {
            if (!c.isOnline() || !hasChampion(c)) return;
            if (i % Math.max(1, 20 / period) == 0) { // redessinée chaque seconde, sans clignoter
                int left = Math.min(ticks - i * period, Math.max(period, 20)) + 2;
                Fx.edge(at, radius, block, left, i == 0);
                Fx.disc(at, radius, block, left, i == 0);
            }
            onTick.accept(enemies(c, at, radius));
        });
    }
    /** Zone qui suit le lanceur. */
    public static BukkitTask aura(Player c, double radius, int ticks, int period, Material block, Consumer<List<LivingEntity>> onTick) {
        BukkitTask task = repeat(0, period, Math.max(1, ticks / period), i -> {
            if (alive(c) && hasChampion(c)) onTick.accept(enemies(c, c.getLocation(), radius));
        });
        if (block != null) { // cercle collé au lanceur, retiré avec l'aura si elle est annulée avant la fin
            var ring = Fx.ringOn(c, radius, block, ticks);
            new EffectTask() { int n = 0; @Override public void run() {
                if (task.isCancelled() || ++n * 2 >= ticks) { Fx.clear(ring); cancel(); }
            }}.runTaskTimer(LolPlugin.getInstance(), 2L, 2L);
        }
        return task;
    }

    // ══ Effets visuels (jamais de particules : certains joueurs les coupent) ══

    public static void ring(Location at, double radius, Material block, int ticks) {
        Fx.edge(at, radius, block, ticks, true);
    }
    public static void burst(Location at, Material block, double radius) {
        Fx.scatter(at, Math.max(0.8, radius), block, (int) Math.clamp(8 + radius * 3, 8, 18));
        if (radius >= 1.5) Fx.wave(at, radius, block, 8);
        else SkinFx.moment(SkinArt.When.IMPACT, at, radius, 16, null);
    }
    public static void impact(LivingEntity t, Material block) {
        Fx.counted();
        VisualEffectUtil.impactBurst(t.getWorld(), t.getLocation().add(0, 1.1, 0), block, 0.32f, 0.7, 5, 7L);
    }
    /** Rayon droit de {@code length} blocs. */
    public static void beam(Location from, Vector dir, double length, Material block, int ticks) {
        if (dir.lengthSquared() < 1e-9 || length <= 0) return;
        Fx.beam(from, dir, length, 0.3, block, null, Math.max(6, ticks));
    }

    // ══ Déplacements du lanceur ═══════════════════════════════════

    /** Ruée vers un point (glissade réelle, s'arrête aux murs) à {@code speed} blocs/s. */
    public static void dash(Player c, Location dest, double speed, Runnable onArrive) {
        Vector v = dest.toVector().subtract(c.getLocation().toVector()).setY(0);
        double dist = v.length();
        LolPlugin.getInstance().getRuneManager().onDash(c);
        SkinFx.moment(SkinArt.When.RUEE, c.getLocation(), 1, (int) (dist / speed * 20) + 2, c);
        if (dist < 0.05) { if (onArrive != null) onArrive.run(); return; }
        glide(c, () -> flat(v), dist, speed, 60, blocked -> { if (onArrive != null) onArrive.run(); });
    }
    /** Ruée de {@code dist} blocs dans la direction visée. */
    public static void dashForward(Player c, double dist, double speed, Runnable onArrive) {
        dash(c, c.getLocation().add(facing(c).multiply(dist)), speed, onArrive);
    }
    /** Ruée jusqu'au contact de la cible, même si elle bouge. */
    public static void dashTo(Player c, LivingEntity t, double speed, Runnable onArrive) {
        SkinFx.moment(SkinArt.When.RUEE, c.getLocation(), 1, 12, c);
        LolPlugin.getInstance().getRuneManager().onDash(c);
        new EffectTask() { int n = 0; @Override public void run() {
            if (!alive(c) || !alive(t) || !c.getWorld().equals(t.getWorld()) || n++ > 40) { cancel(); return; }
            double d = flatDistance(c.getLocation(), t.getLocation());
            if (d <= 1.6 || !step(c, toward(c.getLocation(), t.getLocation()), Math.min(speed / 20, d - 1.4))) {
                cancel();
                if (d <= 3 && onArrive != null) onArrive.run();
            }
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }
    /**
     * Ruée qui touche les ennemis traversés, une fois chacun.
     * @param stopOnHit {@code true} renvoyé par {@code onHit} : la ruée s'arrête sur cette cible
     */
    public static void dashThrough(Player c, Vector dir, double dist, double speed, double width,
                                   java.util.function.Predicate<LivingEntity> stopOnHit, Runnable onArrive) {
        LolPlugin.getInstance().getRuneManager().onDash(c);
        SkinFx.moment(SkinArt.When.RUEE, c.getLocation(), 1, (int) (dist / speed * 20) + 2, c);
        Vector d = flat(dir);
        Set<UUID> hit = new HashSet<>();
        new EffectTask() { double done = 0; @Override public void run() {
            if (!alive(c) || !hasChampion(c)) { cancel(); return; }
            double st = Math.min(speed / 20, dist - done);
            boolean moved = st > 1e-6 && step(c, d, st);
            done += st;
            boolean stop = false;
            for (var e : enemies(c, c.getLocation(), width + 0.5))
                if (hit.add(e.getUniqueId()) && stopOnHit != null && stopOnHit.test(e)) { stop = true; break; }
            if (stop || !moved || done >= dist - 1e-6) { cancel(); if (onArrive != null) onArrive.run(); }
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }
    /** Téléportation courte vers le point visé (sans finir dans un mur) ; renvoie le point d'arrivée. */
    public static Location blink(Player c, double range) {
        Location aim = TargetingUtil.getAimedGroundLocation(c, range, false);
        blinkTo(c, aim);
        return c.getLocation();
    }
    public static boolean blinkTo(Player c, Location dest) {
        Location d = dest.clone();
        for (int i = 0; i < 4 && !free(d); i++) d.add(0, 1, 0);
        if (!free(d)) return false;
        d.setYaw(c.getLocation().getYaw()); d.setPitch(c.getLocation().getPitch());
        LolPlugin.getInstance().getRuneManager().onDash(c);
        return c.teleport(d);
    }
    /** Emplacement libre (deux blocs non pleins). */
    public static boolean free(Location l) {
        return !l.getBlock().getType().isSolid() && !l.clone().add(0, 1, 0).getBlock().getType().isSolid();
    }
    /** Un mur se trouve-t-il à moins de {@code dist} blocs dans cette direction ? */
    public static boolean wallAhead(Location from, Vector dir, double dist) {
        Vector d = flat(dir);
        for (double x = 0.5; x <= dist; x += 0.5) {
            Location l = from.clone().add(d.clone().multiply(x)).add(0, 1, 0);
            if (l.getBlock().getType().isSolid() && l.add(0, 1, 0).getBlock().getType().isSolid()) return true;
        }
        return false;
    }
    private static boolean step(LivingEntity e, Vector dir, double dist) {
        Location next = e.getLocation().add(dir.clone().multiply(Math.max(0, dist)));
        if (!free(next)) { next.add(0, 1, 0); if (!free(next)) return false; }
        return e.teleport(next);
    }
    private static void glide(LivingEntity e, java.util.function.Supplier<Vector> dir, double dist, double speed, int maxTicks, Consumer<Boolean> onEnd) {
        new EffectTask() { double done = 0; int n = 0; @Override public void run() {
            if (!alive(e)) { cancel(); return; }
            double st = Math.min(speed / 20, dist - done);
            boolean blocked = st > 1e-6 && !step(e, dir.get(), st);
            done += st;
            if (blocked || done >= dist - 1e-6 || ++n >= maxTicks) { cancel(); if (onEnd != null) onEnd.accept(blocked); }
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }

    // ══ Temps ═════════════════════════════════════════════════════

    public static BukkitTask later(int ticks, Runnable r) {
        return new EffectTask() { @Override public void run() { r.run(); } }.runTaskLater(LolPlugin.getInstance(), Math.max(1, ticks));
    }
    /** Répète {@code times} fois ; {@code body} reçoit 0, 1, 2… La tâche renvoyée peut être annulée. */
    public static BukkitTask repeat(int delay, int period, int times, IntConsumer body) {
        return new EffectTask() { int i = 0; @Override public void run() {
            if (i >= times) { cancel(); return; }
            body.accept(i++);
            if (i >= times) cancel();
        }}.runTaskTimer(LolPlugin.getInstance(), Math.max(0, delay), Math.max(1, period));
    }
    /**
     * Canalisation : interrompue par un étourdissement, un silence ou la mort.
     * @param onEnd {@code true} si elle est allée au bout
     */
    public static BukkitTask channel(Player c, int ticks, int period, boolean rooted, IntConsumer onTick, Consumer<Boolean> onEnd) {
        Location start = c.getLocation().clone();
        return new EffectTask() { int age = 0, n = 0; @Override public void run() {
            if (!alive(c) || !hasChampion(c) || !cc().canCastAbility(c.getUniqueId())) { cancel(); if (onEnd != null) onEnd.accept(false); return; }
            if (rooted && flatDistance(start, c.getLocation()) > 0.2) {
                Location back = start.clone(); back.setY(c.getLocation().getY());
                back.setYaw(c.getLocation().getYaw()); back.setPitch(c.getLocation().getPitch());
                c.teleport(back);
            }
            if (age % Math.max(1, period) == 0 && onTick != null) onTick.accept(n++);
            if (++age >= ticks) { cancel(); if (onEnd != null) onEnd.accept(true); }
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }

    // ══ Pièges et murs ════════════════════════════════════════════

    /** Piège posé au sol. */
    public static final class Trap {
        private final BlockDisplay display;
        private final BukkitTask task;
        private boolean gone;
        private final Location at;
        private Trap(BlockDisplay display, BukkitTask task, Location at) { this.display = display; this.task = task; this.at = at; }
        public Location location() { return at.clone(); }
        public boolean active() { return !gone; }
        /** Visible seulement par le poseur et ses alliés. */
        public Trap hidden(Player owner) {
            display.setVisibleByDefault(false);
            for (Player p : allies(owner, owner.getLocation(), 1e6, true)) p.showEntity(LolPlugin.getInstance(), display);
            return this;
        }
        public void remove() { if (gone) return; gone = true; task.cancel(); display.remove(); }
    }
    /**
     * Pose un piège : après {@code armTicks}, le premier ennemi à moins de {@code radius} blocs le
     * déclenche ({@code championsOnly} : champions seulement) ; il disparaît au bout de {@code life} ticks.
     * Pour limiter leur nombre, garder les pièges dans une liste et retirer le plus ancien.
     */
    public static Trap trap(Player c, Location where, double radius, int armTicks, int life, Material block,
                            boolean championsOnly, Consumer<LivingEntity> onTrigger) {
        Location at = where.clone();
        BlockDisplay d = display(at, block, 0.7f, 0.12f);
        Trap[] self = new Trap[1];
        BukkitTask task = new EffectTask() { int age = 0; @Override public void run() {
            if (!c.isOnline() || !hasChampion(c) || age >= life) { self[0].remove(); return; }
            age += 2;
            if (age < armTicks) return;
            for (var e : enemies(c, at, radius)) {
                if (championsOnly && !isChampion(e)) continue;
                self[0].remove();
                onTrigger.accept(e);
                return;
            }
        }}.runTaskTimer(LolPlugin.getInstance(), 2L, 2L);
        return self[0] = new Trap(d, task, at);
    }
    /** Bloc décoratif (sans collision) à retirer soi-même avec remove(). */
    public static BlockDisplay display(Location at, Material block, float width, float height) {
        Location l = at.clone(); l.setYaw(0); l.setPitch(0);
        Fx.counted();
        return l.getWorld().spawn(l, BlockDisplay.class, d -> {
            d.setBlock(SkinFx.block(block).createBlockData());
            d.setPersistent(false);
            d.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(-width / 2, 0, -width / 2),
                    new org.joml.Quaternionf(), new org.joml.Vector3f(width, height, width), new org.joml.Quaternionf()));
        });
    }

    /** Blocs posés par des sorts : ce qu'il y avait avant, et combien de murs s'appuient dessus (deux murs peuvent se croiser). */
    private static final Map<Block, WallBlock> WALLS = new ConcurrentHashMap<>();
    private static final class WallBlock {
        final org.bukkit.block.data.BlockData before;
        int owners = 1;
        WallBlock(org.bukkit.block.data.BlockData before) { this.before = before; }
    }
    /** Mur de vrais blocs entre deux points, haut de {@code height}, retiré après {@code ticks} ; seuls les blocs vides sont remplacés. */
    public static BukkitTask wall(Location a, Location b, int height, Material block, int ticks) {
        Set<Block> placed = new LinkedHashSet<>();
        Vector v = b.toVector().subtract(a.toVector()).setY(0);
        int n = (int) Math.ceil(v.length() * 2) + 1;
        for (int i = 0; i < n; i++) {
            Location l = a.clone().add(v.clone().multiply(n == 1 ? 0 : i / (double) (n - 1)));
            for (int y = 0; y < height; y++) placeWall(l.clone().add(0, y, 0).getBlock(), block, placed);
        }
        return removeLater(placed, ticks);
    }
    /** Mur circulaire (arène). */
    public static BukkitTask circleWall(Location center, double radius, int height, Material block, int ticks) {
        Set<Block> placed = new LinkedHashSet<>();
        int n = (int) Math.ceil(2 * Math.PI * radius * 2);
        for (int i = 0; i < n; i++) {
            double ang = 2 * Math.PI * i / n;
            Location l = center.clone().add(Math.cos(ang) * radius, 0, Math.sin(ang) * radius);
            for (int y = 0; y < height; y++) placeWall(l.clone().add(0, y, 0).getBlock(), block, placed);
        }
        return removeLater(placed, ticks);
    }
    private static void placeWall(Block b, Material m, Set<Block> placed) {
        if (placed.contains(b)) return;
        WallBlock shared = WALLS.get(b);
        if (shared != null) { shared.owners++; placed.add(b); return; }
        if (!b.getType().isAir()) return;
        for (var e : b.getWorld().getNearbyLivingEntities(b.getLocation().add(0.5, 0.5, 0.5), 0.8))
            if (e instanceof Player) return; // ne jamais enfermer un joueur dans un bloc
        WALLS.put(b, new WallBlock(b.getBlockData()));
        b.setType(SkinFx.wall(m), false);
        placed.add(b);
    }
    private static BukkitTask removeLater(Set<Block> placed, int ticks) {
        return later(ticks, () -> { for (Block b : placed) release(b); });
    }
    private static void release(Block b) { var w = WALLS.get(b); if (w != null && --w.owners <= 0) restore(b); }
    private static void restore(Block b) { var old = WALLS.remove(b); if (old != null) b.setBlockData(old.before, false); }
    /** Les murs posés par un sort ne se cassent pas à la main. */
    public static boolean isSpellWall(Block b) { return WALLS.containsKey(b); }

    /** Fin de partie ou arrêt : tout ce qui a été posé disparaît. */
    public static void clearAll() {
        for (Block b : new ArrayList<>(WALLS.keySet())) restore(b);
        ASLEEP.clear(); DISARMED.clear(); GUARDS.clear(); REVEALED.clear();
        Stealth.clearAll(); ProjectileBlock.clearAll(); Summon.removeAll();
    }
}
