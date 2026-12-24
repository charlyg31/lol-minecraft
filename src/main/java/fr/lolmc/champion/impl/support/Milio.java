package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Milio, valeurs du wiki LoL. */
public final class Milio extends BaseChampion {

    private long firedUpUntil = 0; // passif sur Milio lui-même
    private long busyUntil = 0;    // aucun autre sort juste après Q ou R
    private final Map<UUID, List<Display>> embers = new HashMap<>(); // flammèche au-dessus des alliés enflammés

    private static final Material FIRE = Material.ORANGE_STAINED_GLASS, GLOW = Material.YELLOW_STAINED_GLASS;
    private static final List<Part> BALL = List.of(
            new Part(Material.SHROOMLIGHT, 0, 0, 0, 0.7, 0.7, 0.7), new Part(Material.MAGMA_BLOCK, 0, 0, 0, 0.78, 0.5, 0.5, 0.78), new Part(FIRE, 0, 0, 0, 1.05, 1.05, 1.05, 0.78),
            new Part(GLOW, 0, 0.1, -0.8, 0.5, 0.5, 0.8), new Part(FIRE, 0, 0.15, -1.4, 0.25, 0.25, 0.7));
    /** Petite flamme aux grands yeux. */
    private static final List<Part> FUEMIGO = List.of(
            new Part(FIRE, 0, 0.75, 0, 0.9, 0.9, 0.9), new Part(Material.SHROOMLIGHT, 0, 0.6, 0, 0.6, 0.6, 0.6), new Part(GLOW, 0, 1.3, 0, 0.6, 0.5, 0.6, 0.4), new Part(FIRE, 0.05, 1.7, 0, 0.3, 0.6, 0.3, 0.3),
            new Part(Material.BLACK_CONCRETE, 0.2, 0.75, 0.44, 0.13, 0.2, 0.06), new Part(Material.BLACK_CONCRETE, -0.2, 0.75, 0.44, 0.13, 0.2, 0.06),
            new Part(FIRE, 0.55, 0.65, 0.1, 0.3, 0.2, 0.2), new Part(FIRE, -0.55, 0.65, 0.1, 0.3, 0.2, 0.2));
    private static final List<Part> CAMP = List.of(
            new Part(Material.OAK_LOG, 0, 0.12, 0, 1.3, 0.24, 0.24), new Part(Material.OAK_LOG, 0, 0.14, 0, 0.24, 0.24, 1.3), new Part(Material.COBBLESTONE, 0, 0.05, 0, 1.0, 0.1, 1.0));

    public Milio() {
        super("milio", "Milio", ChampionRole.SUPPORT,
                new ChampionStats(560, 48, 0, 26, 30, 0.625, 0, 330, 5.25, 5));
        getStats().setGrowthStats(88, 3.2, 4.6, 1.3, 0.03, 0.5);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("milio", Material.BLAZE_POWDER, 6.55, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5, ResourceSystem.ResourceType.MANA, 365, 43, 11.5, 0.4);
    }

    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (slot >= 1 && System.currentTimeMillis() < busyUntil) return;
        super.tryUseAbility(c, slot, target);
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
    /** Cercle de {@code n} cubes, rayon {@code r} (pièces d'un modèle). */
    private static List<Part> circle(Material m, int n, double r, double y, double size) {
        List<Part> l = new ArrayList<>();
        for (int i = 0; i < n; i++) l.add(new Part(m, r * Math.cos(2 * Math.PI * i / n), y, r * Math.sin(2 * Math.PI * i / n), size, size, size));
        return l;
    }

    // ── Passif Tout feu tout flamme : la prochaine attaque de l'allié touché brûle sa cible ──

    private void fireUp(Player c, Player ally) {
        if (ally.equals(c)) firedUpUntil = System.currentTimeMillis() + 4000;
        else if (!EmpoweredAttack.isArmed(ally.getUniqueId())) // ne remplace pas une attaque renforcée de l'allié
            EmpoweredAttack.arm(ally, 4000, (a, t, normal) -> { burn(c, a, t); return false; });
        douse(ally);
        embers.put(ally.getUniqueId(), Fx.itemOn(ally, Material.BLAZE_POWDER, 2.7, 0.6, 80));
    }
    private void douse(Player ally) { var l = embers.remove(ally.getUniqueId()); if (l != null) Fx.clear(l); }
    private void burn(Player c, Player ally, LivingEntity t) {
        if (!Kit.hasChampion(c) || !Kit.hasChampion(ally)) return;
        Kit.magic(c, t, Kit.byStep(c, new int[]{7, 13}, 0.07, 0.11, 0.15) * Kit.stats(ally).getFinalAD());
        Kit.dot(c, t, Kit.byLevel(c, 10, 50) + 0.20 * getStats().getFinalAP(), 6, 5, DmgType.MAGICAL);
        douse(ally);
        Fx.sphere(t.getLocation().add(0, 1, 0), 0.8, FIRE, 9);
        Kit.repeat(5, 5, 6, i -> { if (Kit.alive(t) && i % 2 == 0) Fx.rise(t, FIRE, 3); });
    }
    @Override public void onDamageDealt(Player self, LivingEntity t, double dealt, boolean ability) {
        if (System.currentTimeMillis() >= firedUpUntil) return;
        firedUpUntil = 0;
        burn(self, self, t);
    }
    @Override public void onDeath(Player self, Player killer) { firedUpUntil = 0; douse(self); }

    class Q extends BaseAbility {
        Q() {
            super("q_milio", "Ultra méga boule de feu", Material.FIRE_CHARGE, AbilitySlot.Q,
                    new double[]{10, 10, 10, 10, 10}, 12, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(12, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 140, 200, 260, 320) + 1.20 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), cost = getResourceCost();
            double slow = Math.min(0.99, Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60) + 0.05 * s.getFinalAP() / 100);
            busyUntil = System.currentTimeMillis() + 250;
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation();
                Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 1f, 1.2f);
                Fx.Model ball = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 12, 12, 1.1, 0, BALL);
                Kit.shot(c, 12, 0.6, 12, false, null, null, (hits, at) -> {
                    ball.remove();
                    LivingEntity first = hits.isEmpty() ? null : hits.get(0);
                    boolean small = first == null || Kit.isChampion(first);
                    if (first != null) {
                        Kit.push(first, Kit.toward(from, first.getLocation()), small ? 1.5 : 2.5, 10, null);
                        Kit.stun(first, 20);
                    }
                    // Le ballon rebondit puis explose là où la cible a été repoussée
                    double reach = small ? 2.5 : 2.75;
                    Location ground = at.clone().subtract(0, 1, 0);
                    if (first != null) { Fx.wave(first.getLocation(), 1.2, GLOW, 6); Fx.ringOn(first, reach, FIRE, 12); }
                    else Kit.ring(ground, reach, FIRE, 12);
                    Fx.Model bounce = Fx.model(at, 0, 1.1, 14, BALL);
                    Kit.repeat(0, 1, 12, i -> {
                        double k = (i + 1) / 12.0;
                        Location to = Kit.alive(first) ? first.getLocation().add(0, 0.8, 0) : at;
                        if (!to.getWorld().equals(at.getWorld())) return;
                        bounce.move(at.clone().add(to.toVector().subtract(at.toVector()).multiply(k)).add(0, 10 * k * (1 - k), 0));
                        bounce.pose(30 * i, 0, 1.1 + 0.4 * k, 1);
                    });
                    Kit.later(12, () -> {
                        if (!c.isOnline() || !Kit.hasChampion(c)) return;
                        Location end = Kit.alive(first) ? first.getLocation() : ground;
                        double radius = reach;
                        boolean champ = false;
                        for (var e : Kit.enemies(c, end, radius)) {
                            champ |= Kit.isChampion(e);
                            Kit.magic(c, e, dmg);
                            Kit.slow(e, slow, 30);
                        }
                        if (champ) Kit.resource(c, cost * 0.5);
                        Fx.explode(end, radius, FIRE, Material.MAGMA_BLOCK);
                        c.getWorld().playSound(end, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.5f);
                    });
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ballon de feu : repousse et étourdit le premier ennemi 1 s, puis explose : %.0f dégâts magiques et ralentissement de %.0f%% (1,5 s). Rend la moitié du mana sur un champion.",
                    dmg(s), Kit.at(getLevel(), 40, 45, 50, 55, 60) + 0.05 * s.getFinalAP());
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private Player followed;
        private long lastMove;
        private Location at;
        // Portée ajoutée : {portée d'origine, portée posée}
        private final Map<Player, double[]> ranged = new HashMap<>();
        W() {
            super("w_milio", "Feu de camp", Material.CAMPFIRE, AbilitySlot.W,
                    new double[]{29, 27, 25, 23, 21}, 6.5, 4.15, DamageType.MAGICAL);
            resourceCosts = new double[]{90, 100, 110, 120, 130};
            previewCircle(6.5, 4.15);
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 70, 90, 110, 130, 150) + 0.15 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (System.currentTimeMillis() - lastMove < 500) { cancelCast(); return; }
                Player ally = Kit.aimedAllyOrSelf(c, 30);
                deferCooldown();
                followed = ally; lastMove = System.currentTimeMillis();
                Kit.msg(c, "🔥 Le feu suit " + ally.getName(), NamedTextColor.GOLD);
                return;
            }
            Player aimed = Kit.aimedAlly(c, 7.15);
            at = aimed != null ? aimed.getLocation() : Kit.ground(c, 6.5);
            followed = aimed;
            for (Player a : Kit.allies(c, at, 4.15, true))
                if (followed == null || aimed == null && a.getLocation().distance(at) < followed.getLocation().distance(at)) followed = a;
            lastMove = System.currentTimeMillis();
            deferCooldown(); overrideCost(0);
            recast.open(124, () -> end(c, s));
            double tick = heal(s) / 24, bonus = Kit.at(getLevel(), 0.10, 0.125, 0.15, 0.175, 0.20);
            // Fuemigo sur son feu de bois, dans un cercle au rayon exact du soin ; tout glisse avec lui
            List<Part> camp = new ArrayList<>(FUEMIGO);
            camp.addAll(CAMP);
            Fx.Model fire = Fx.model(at, c.getLocation().getYaw(), 1, 126, camp), edge = Fx.model(at, 0, 1, 126, circle(FIRE, 26, 4.15, 0.12, 0.3));
            Fx.disc(at, 4.15, FIRE, 12);
            Location[] shown = {at.clone()};
            Kit.repeat(0, 1, 121, i -> {
                if (!fire.alive()) return;
                if (!shown[0].getWorld().equals(at.getWorld())) shown[0] = at.clone();
                Vector left = at.toVector().subtract(shown[0].toVector());
                if (left.lengthSquared() > 0.01) shown[0].add(left.multiply(0.3));
                fire.move(shown[0].clone().add(0, 0.08 * Math.sin(i * 0.4), 0));
                edge.move(shown[0]);
                if (i % 2 == 0) { edge.pose(2 * i, 0, 1, 2); fire.pose(Kit.alive(c) ? c.getLocation().getYaw() : 0, 0, 1 + 0.06 * Math.sin(i * 0.5), 2); }
            });
            Kit.repeat(0, 5, 25, i -> {
                if (i >= 24 || !c.isOnline() || !Kit.hasChampion(c)) {
                    fire.remove(); edge.remove();
                    for (Player p : new ArrayList<>(ranged.keySet())) dropRange(p);
                    return;
                }
                if (Kit.alive(followed) && followed.getWorld().equals(at.getWorld())) {
                    double d = Kit.flatDistance(at, followed.getLocation());
                    if (d > 1.5) at = d > 6 ? followed.getLocation() // déplacé par une relance : arrive vite
                            : at.clone().add(Kit.toward(at, followed.getLocation()).multiply(Math.min(1.6, d - 1.2)));
                    at.setY(followed.getLocation().getY());
                }
                List<Player> in = Kit.allies(c, at, 4.15, true);
                for (Player p : new ArrayList<>(ranged.keySet())) if (!in.contains(p)) dropRange(p);
                for (Player p : in) {
                    Kit.heal(c, p, tick);
                    if (i % 12 == 0) fireUp(c, p);
                    if (i % 4 == 0) Fx.rise(p, GLOW, 3);
                    if (ranged.containsKey(p)) continue;
                    BaseChampion ch = Kit.champ(p);
                    double r = ch.getAutoAttackRange(), v = r + (r - 1.3) * bonus;
                    ranged.put(p, new double[]{r, v});
                    ch.setAutoAttackRange(v);
                }
            });
            Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 1f);
        }
        private void dropRange(Player p) {
            double[] r = ranged.remove(p);
            if (r == null || !Kit.hasChampion(p)) return;
            BaseChampion ch = Kit.champ(p);
            double left = ch.getAutoAttackRange() - (r[1] - r[0]);
            if (left >= r[0] - 1e-6) ch.setAutoAttackRange(left); // sinon le champion a déjà réglé sa portée lui-même
        }
        private void end(Player c, ChampionStats s) {
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, 6); // la recharge compte depuis le lancer
            refreshSlot(c, 2);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Feu de 6 s qui suit un allié : rend %.0f PV au total et donne +%.0f%% de portée d'attaque autour de lui. Relance : il rejoint l'allié visé.",
                    heal(s), 100 * Kit.at(getLevel(), 0.10, 0.125, 0.15, 0.175, 0.20));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_milio", "Chaud devant !", Material.ORANGE_WOOL, AbilitySlot.E,
                    new double[]{17, 16, 15, 14, 13}, 6.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
            maxCharges = 2; chargeLockout = 0.5;
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 45, 75, 105, 135, 165) + 0.45 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAllyOrSelf(c, 7.15);
            Kit.shield(c, ally, shield(s), 50);
            Fx.shield(ally, FIRE, 50);
            List<Part> flames = new ArrayList<>(circle(Material.SHROOMLIGHT, 3, 1.0, 0, 0.2));
            flames.addAll(circle(FIRE, 3, 1.0, 0.1, 0.36));
            attach(ally, 1, 1, 12, 50, flames);
            Kit.speed(ally, Kit.at(getLevel(), 0.12, 0.14, 0.16, 0.18, 0.20), 50);
            fireUp(c, ally);
            Kit.sound(c, Sound.BLOCK_FIRE_AMBIENT, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Allié visé ou soi-même : bouclier de %.0f et +%.0f%% de vitesse (2,5 s). 2 charges, cumulables.",
                    shield(s), 100 * Kit.at(getLevel(), 0.12, 0.14, 0.16, 0.18, 0.20));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_milio", "Flammes vitales", Material.SOUL_CAMPFIRE, AbilitySlot.R,
                    new double[]{160, 145, 130}, 0, 7, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double heal = heal(s);
            busyUntil = System.currentTimeMillis() + 750;
            for (Player a : Kit.allies(c, c.getLocation(), 7, true)) {
                Kit.cleanse(a);
                Kit.heal(c, a, heal);
                ChampionStats as = Kit.stats(a);
                Kit.buff(60, () -> as.addTenacity(0.65), () -> as.addTenacity(-0.65));
                fireUp(c, a);
                Fx.rise(a, GLOW, 8);
                if (!a.equals(c)) Fx.pillar(a.getLocation(), 1.1, 3.5, FIRE, 16);
            }
            // Fuemigo géant qui jaillit au-dessus de Milio, et vague de flammes jusqu'au rayon exact
            Location at = c.getLocation();
            Fx.wave(at, 7, FIRE, 14);
            Fx.disc(at, 7, GLOW, 16);
            Fx.Model giant = Fx.model(at.clone().add(0, 1.5, 0), at.getYaw(), 0.3, 32, FUEMIGO);
            Kit.later(1, () -> giant.pose(at.getYaw(), 0, 3.2, 7));
            Kit.later(20, () -> giant.pose(at.getYaw() + 90, 0, 0.05, 8));
            Kit.repeat(0, 1, 28, i -> giant.move(at.clone().add(0, 1.5 + 0.07 * i, 0)));
            Kit.sound(c, Sound.ITEM_TOTEM_USE, 0.7f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rend %.0f PV à Milio et aux alliés proches, retire leurs contrôles et donne 65%% de ténacité (3 s).", heal(s));
        }
    }
}
