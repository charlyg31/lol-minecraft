package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.impl.mid.Yasuo;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Yuumi, valeurs du wiki LoL. */
public final class Yuumi extends BaseChampion {

    private static final double ATTACK_RANGE = 5.55;

    private Player anchor;                                      // allié auquel Yuumi est attachée
    private long attachedAt = 0;
    private long passiveReady = 0, sharedHealUntil = 0;         // passif : prochain soin, partage différé
    private double sharedHeal = 0;
    private final Map<UUID, Double> friendship = new HashMap<>();
    private double friendPower = 0;                             // puissance de soin donnée par la meilleure amitié
    private int tick = 0;

    public Yuumi() {
        super("yuumi", "Yuumi", ChampionRole.SUPPORT,
                new ChampionStats(500, 49, 0, 25, 25, 0.625, 0, 330, 4.25, 5));
        getStats().setGrowthStats(69, 3.1, 4.2, 1.1, 0.01, 0.55);
        setLolAttackRange(425);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("yuumi", Material.PUFFERFISH, 5.55, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5, ResourceSystem.ResourceType.MANA, 440, 45, 10, 0.4);
    }

    private boolean attached() { return anchor != null; }

    /** Meilleur ami : l'allié avec le plus d'amitié. */
    private boolean bestFriend(Player p) {
        double mine = friendship.getOrDefault(p.getUniqueId(), 0.0);
        return mine > 0 && friendship.values().stream().allMatch(v -> v <= mine);
    }
    private boolean onBestFriend() { return attached() && bestFriend(anchor); }

    private void setFriendPower(double v) {
        if (v == friendPower) return;
        getStats().addHealShieldPower(v - friendPower);
        friendPower = v;
    }

    private void attach(Player c, Player ally) {
        anchor = ally;
        attachedAt = System.currentTimeMillis();
        setAutoAttackRange(0); // pas d'attaque de base tant qu'elle est attachée
        if (attachedAt < sharedHealUntil) { Kit.heal(c, ally, sharedHeal); sharedHealUntil = 0; }
        Kit.msg(ally, "Yuumi est avec toi", NamedTextColor.LIGHT_PURPLE);
        Fx.rise(ally, Material.PINK_STAINED_GLASS, 8);
        Fx.itemOn(ally, Material.PINK_TULIP, 2.75, 0.7, 30);
        Kit.sound(c, Sound.ENTITY_CAT_PURREOW, 1f, 1.2f);
        follow(c);
    }

    private void detach() {
        if (anchor == null) return;
        anchor = null;
        setFriendPower(0);
        setAutoAttackRange(ATTACK_RANGE);
    }

    /** Suit l'allié pendant 5 ticks (relancé par onTick). */
    private void follow(Player c) {
        Player a = anchor;
        Kit.repeat(0, 1, 5, i -> {
            if (anchor != a || !Kit.alive(c) || !Kit.alive(a) || !a.getWorld().equals(c.getWorld())) return;
            Kit.untargetable(c, 8);
            Location at = a.getLocation().subtract(Kit.facing(a).multiply(0.8));
            if (!Kit.free(at)) at = a.getLocation();
            if (c.getLocation().distanceSquared(at) < 0.09) return;
            at.setYaw(c.getLocation().getYaw()); at.setPitch(c.getLocation().getPitch());
            c.teleport(at);
        });
    }

    @Override public void onTick(Player self) {
        tick++;
        if (!attached()) {
            setAutoAttackRange(System.currentTimeMillis() >= passiveReady ? ATTACK_RANGE + 0.5 : ATTACK_RANGE);
            return;
        }
        if (!Kit.alive(anchor) || !Kit.hasChampion(anchor) || !anchor.getWorld().equals(self.getWorld())) {
            detach();
            getAbility(2).triggerCooldown(self, getStats());
            return;
        }
        follow(self);
        if (tick % 20 == 0) friendship.merge(anchor.getUniqueId(), 0.5, Double::sum);
        int rank = Kit.rank(self, 2);
        boolean friend = onBestFriend();
        setFriendPower(friend ? Kit.at(rank, 0.04, 0.05, 0.06, 0.07, 0.08) : 0);
        if (friend && tick % 4 == 0 && champInCombat(anchor))
            Kit.heal(self, anchor, Kit.at(rank, 3, 4, 5, 6, 7) + 0.03 * getStats().getFinalAP());
    }

    private static boolean champInCombat(Player p) { return Kit.champ(p).getHPSystem().isInCombat(); }

    @Override public void onDeath(Player self, Player killer) { detach(); sharedHealUntil = 0; }

    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (attached()) friendship.merge(anchor.getUniqueId(), 2.0, Double::sum);
    }

    /** Passif Chat-maraderie : toucher un champion soigne Yuumi et l'allié auquel elle est attachée. */
    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (Kit.isChampion(target)) felineHeal(self);
    }
    private void felineHeal(Player self) {
        long now = System.currentTimeMillis();
        if (now < passiveReady) return;
        if (Kit.missingHp(self) < 1 && (!attached() || Kit.missingHp(anchor) < 1)) return;
        passiveReady = now + (long) (Kit.byLevel(self, 20, 8) * 1000);
        double heal = Kit.byLevel(self, 20, 110) + 0.30 * getStats().getFinalAP();
        Kit.heal(self, self, heal);
        Fx.rise(attached() ? anchor : self, Material.LIME_STAINED_GLASS, 8);
        if (attached()) Kit.heal(self, anchor, heal);
        else { sharedHeal = heal; sharedHealUntil = now + 4000; }
        Kit.sound(self, Sound.ENTITY_CAT_PURR, 1f, 1.3f);
    }

    class Q extends BaseAbility {
        Q() {
            super("q_yuumi", "Tête chat-sseuse", Material.COD, AbilitySlot.Q,
                    new double[]{6.5, 6.5, 6.5, 6.5, 6.5}, 8.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(8.5, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 95, 130, 165, 200) + 0.20 * s.getFinalAP(); }
        private double fast(ChampionStats s) { return Kit.at(getLevel(), 80, 135, 190, 245, 300) + 0.30 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean guided = attached();
            double dmg = dmg(s), fast = fast(s);
            int rank = getLevel(), life = guided ? 37 : (int) Math.ceil(8.5 / 9.5 * 20); // attachée : 1,35 s guidée puis 0,5 s accélérée
            Location pos = c.getEyeLocation();
            Vector dir = c.getEyeLocation().getDirection();
            Material scale = Material.ORANGE_CONCRETE, light = Material.PINK_STAINED_GLASS;
            Fx.Model fish = Fx.model(pos, pos.getYaw(), 0.9, life + 3, List.of(new Fx.Part(scale, 0, 0, 0, 0.35, 0.5, 0.9), new Fx.Part(Material.WHITE_CONCRETE, 0, -0.05, 0.5, 0.28, 0.35, 0.25),
                    new Fx.Part(scale, 0, 0, -0.65, 0.12, 0.7, 0.35), new Fx.Part(scale, 0, 0.32, -0.05, 0.1, 0.25, 0.4, -0.3),
                    new Fx.Part(Material.BLACK_CONCRETE, 0, 0.08, 0.48, 0.38, 0.1, 0.1), new Fx.Part(light, 0, 0, 0, 0.7, 0.8, 1.3)));
            BukkitTask[] flight = new BukkitTask[1];
            flight[0] = Kit.repeat(0, 1, life, i -> {
                boolean boosted = guided && i >= 27;
                if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(pos.getWorld())) { fish.remove(); flight[0].cancel(); return; }
                if (!boosted && Kit.alive(c)) steer(c, pos, dir);
                double left = (boosted ? 16.5 : guided ? 8.5 : 9.5) / 20;
                boolean stop = i == life - 1;
                while (left > 1e-6) {
                    double st = Math.min(0.45, left);
                    left -= st;
                    Location next = pos.clone().add(dir.clone().multiply(st));
                    if (next.getBlock().getType().isSolid() || Yasuo.blocksProjectile(c, pos, next)) { stop = true; break; }
                    pos.add(dir.clone().multiply(st));
                    LivingEntity hit = null;
                    for (var e : Kit.enemies(c, pos.clone().subtract(0, 1, 0), 1.1)) { hit = e; break; }
                    if (hit == null) continue;
                    strike(c, hit, boosted ? fast : dmg, boosted, rank);
                    stop = true;
                    break;
                }
                fish.move(pos);
                if (i % 2 == 0) {
                    Location look = pos.clone().setDirection(dir);
                    fish.pose(look.getYaw(), look.getPitch(), boosted ? 1.5 : 0.9, 2);
                }
                if (guided && i == 27) pos.getWorld().playSound(pos, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.8f, 1.6f);
                if (stop) { fish.remove(); flight[0].cancel(); }
            });
            Kit.sound(c, Sound.ENTITY_CAT_HISS, 0.8f, 1.5f);
        }
        /** Tourne vers le point regardé, au plus 9° par tick (90° par demi-seconde). */
        private void steer(Player c, Location pos, Vector dir) {
            Location eye = c.getEyeLocation();
            Vector want = eye.toVector().add(eye.getDirection().multiply(eye.distance(pos) + 3)).subtract(pos.toVector());
            if (want.lengthSquared() < 1e-6) return;
            want.normalize();
            double angle = dir.angle(want), max = Math.toRadians(9);
            if (!(angle > 1e-3)) return;
            double k = Math.min(1, max / angle);
            Vector turned = dir.clone().multiply(1 - k).add(want.multiply(k));
            if (turned.lengthSquared() > 1e-6) dir.copy(turned.normalize());
        }
        private void strike(Player c, LivingEntity e, double dmg, boolean boosted, int rank) {
            boolean champion = Kit.isChampion(e);
            Kit.magic(c, e, dmg);
            Fx.scatter(e.getLocation().add(0, 0.6, 0), boosted ? 1.8 : 1.1, boosted ? Material.MAGENTA_STAINED_GLASS : Material.PINK_STAINED_GLASS, 10);
            if (boosted) Fx.wave(e.getLocation(), 1.6, Material.MAGENTA_STAINED_GLASS, 8);
            if (!champion) return;
            Kit.reveal(c, e, 20);
            boolean friend = onBestFriend();
            if (boosted || friend) { Kit.slow(e, 0.20, 40); Kit.slowDecaying(e, Kit.at(rank, 0.50, 0.53, 0.56, 0.59, 0.62), 40); }
            else Kit.slow(e, 0.20, 20);
            if (!friend) return;
            double bonus = (Kit.at(rank, 10, 12, 14, 16, 18) + 0.05 * getStats().getFinalAP()) * (1 + 0.75 * Kit.stats(anchor).getFinalCritChance());
            Kit.bonusAD(anchor, bonus, 100);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projectile dirigé au regard : %.0f dégâts magiques, ralentit de 20%%. Attachée : il accélère après 1,35 s, inflige %.0f dégâts et ralentit davantage.", dmg(s), fast(s));
        }
    }

    class W extends BaseAbility {
        private boolean interrupted = false;
        private long busyUntil = 0;
        W() {
            super("w_yuumi", "Félin pour l'autre !", Material.LEAD, AbilitySlot.W,
                    new double[]{10, 10, 10, 10, 10}, 7, 0, DamageType.MAGICAL);
        }
        /** Recharge selon le niveau, insensible à l'accélération ; 5 s si la ruée est interrompue. */
        @Override public double getCurrentCooldown(ChampionStats s) {
            if (interrupted) return 5;
            int l = Yuumi.this.getStats().getChampionLevel();
            return l >= 11 ? 0 : l >= 6 ? 5 : 10;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            long now = System.currentTimeMillis();
            if (now < busyUntil || attached() && now - attachedAt < 500) { cancelCast(); return; }
            interrupted = false;
            Player ally = Kit.aimedAlly(c, 7.65);
            if (ally != null && ally.equals(anchor)) ally = null;
            if (ally == null) {
                if (!attached()) { cancelCast(); Kit.msg(c, "Aucun allié visé", NamedTextColor.GRAY); return; }
                detach();
                busyUntil = now + 250;
                Fx.trail(c, Material.PINK_STAINED_GLASS, 5);
                Kit.dashForward(c, 2.5, 12, null);
                return;
            }
            deferCooldown();
            busyUntil = now + 2500;
            Player to = ally;
            double speed = Kit.at(getLevel(), 12, 13, 14, 15, 16);
            Kit.channel(c, 5, 5, false, null, done -> {
                if (!done || !Kit.alive(to)) { busyUntil = 0; return; }
                detach();
                Fx.trail(c, Material.PINK_STAINED_GLASS, 12);
                Kit.dashTo(c, to, speed, () -> {
                    busyUntil = 0;
                    if (Kit.immobilized(c)) { interrupted = true; triggerCooldown(c, s); return; }
                    if (Kit.alive(to)) attach(c, to);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "S'attache à un allié : Yuumi le suit, intouchable, et lance ses sorts depuis lui. Relancer sur un autre allié pour changer, ou ailleurs pour se détacher. Avec son meilleur ami, ses soins et boucliers sont renforcés.";
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_yuumi", "Zouuu !", Material.RABBIT_FOOT, AbilitySlot.E,
                    new double[]{10, 10, 10, 10, 10}, 0, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{80, 90, 100, 110, 120};
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 65, 90, 115, 140, 165) + 0.40 * s.getFinalAP(); }
        private double haste(ChampionStats s) { return Kit.at(getLevel(), 0.25, 0.275, 0.30, 0.325, 0.35) + 0.0008 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player p = attached() ? anchor : c;
            Kit.shield(c, p, shield(s), 60);
            Kit.attackSpeed(p, haste(s), 60);
            // La vitesse dure tant que le bouclier tient
            Kit.repeat(0, 5, 12, i -> { if (Kit.alive(p) && Kit.hasChampion(p) && Kit.stats(p).getShield() > 0) Kit.speed(p, 0.20, 5); });
            var res = Kit.champ(p).getResourceSystem();
            if (attached() && res != null && res.getType() == ResourceSystem.ResourceType.MANA)
                Kit.resource(p, Kit.at(getLevel(), 20, 24, 28, 32, 36) * (2 - res.getRatio()));
            Fx.shield(p, Material.PINK_STAINED_GLASS, 60);
            Fx.rise(p, Material.MAGENTA_STAINED_GLASS, 8);
            Fx.trail(p, Material.PINK_STAINED_GLASS, 15);
            Kit.sound(c, Sound.ENTITY_CAT_AMBIENT, 1f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f et +%.0f%% de vitesse d'attaque pendant 3 s, +20%% de vitesse tant que le bouclier tient. Attachée : l'allié en profite et récupère du mana.", shield(s), 100 * haste(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_yuumi", "Chat-pitre final", Material.ENCHANTED_BOOK, AbilitySlot.R,
                    new double[]{120, 110, 100}, 11, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(11, 4.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 125, 175) + 0.25 * s.getFinalAP(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 30, 50, 70) + 0.12 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), heal = heal(s);
            Map<UUID, Integer> hits = new HashMap<>();
            Material cover = Material.PURPLE_CONCRETE, page = Material.WHITE_CONCRETE;
            Fx.Model book = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 72, List.of( // grand livre ouvert devant elle
                    new Fx.Part(cover, 0.62, 1.7, 1.3, 1.25, 1.6, 0.1), new Fx.Part(cover, -0.62, 1.7, 1.3, 1.25, 1.6, 0.1),
                    new Fx.Part(page, 0.58, 1.7, 1.4, 1.05, 1.4, 0.12), new Fx.Part(page, -0.58, 1.7, 1.4, 1.05, 1.4, 0.12),
                    new Fx.Part(Material.GOLD_BLOCK, 0, 1.7, 1.25, 0.15, 1.65, 0.15), new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 1.7, 1.5, 0.7, 0.7, 0.1)));
            book.ride(c, 1, 70);
            Kit.channel(c, 70, 14, false, wave -> {
                Kit.sound(c, Sound.ITEM_BOOK_PAGE_TURN, 1.5f, 0.8f);
                launch(c, wave, dmg, heal, hits);
            }, done -> book.remove());
        }
        /** Une vague : elle part droit devant à 30 blocs/s et agit sur ceux qu'elle rejoint. */
        private void launch(Player c, int wave, double dmg, double heal, Map<UUID, Integer> hits) {
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            Material glow = wave == 4 ? Material.MAGENTA_STAINED_GLASS : Material.PINK_STAINED_GLASS;
            Fx.Model crest = Fx.model(from, from.getYaw(), 1, 10, List.of(new Fx.Part(glow, 0, 0.7, 0, 1.6, 1.4, 0.4, -0.3),
                    new Fx.Part(glow, 1.4, 0.55, -0.3, 1.3, 1.1, 0.4, -0.3), new Fx.Part(glow, -1.4, 0.55, -0.3, 1.3, 1.1, 0.4, -0.3),
                    new Fx.Part(Material.WHITE_CONCRETE, 0.8, 1.2, 0.1, 0.5, 0.06, 0.7), new Fx.Part(Material.WHITE_CONCRETE, -0.9, 0.9, 0.1, 0.5, 0.06, 0.7),
                    new Fx.Part(glow, 0, 0.1, -0.6, 4.5, 0.15, 0.8)));
            Set<UUID> reached = new HashSet<>();
            if (attached() && Kit.alive(anchor)) { reached.add(anchor.getUniqueId()); mend(c, anchor, heal, wave); }
            Kit.repeat(0, 1, 8, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c) || !from.getWorld().equals(c.getWorld())) return;
                double front = Math.min(11, 1.5 * (i + 1));
                crest.move(from.clone().add(dir.clone().multiply(front)));
                for (var e : Kit.inLine(c, from, dir, front, 2.25)) {
                    if (!reached.add(e.getUniqueId())) continue;
                    int n = hits.merge(e.getUniqueId(), 1, Integer::sum);
                    Kit.magic(c, e, n == 1 ? dmg : 0.25 * dmg);
                    Kit.slow(e, Math.min(0.50, 0.10 * n), 25);
                    Kit.impact(e, glow);
                }
                for (Player p : Kit.allies(c, from, 13, false)) {
                    Vector to = p.getLocation().toVector().subtract(from.toVector()).setY(0);
                    double along = to.dot(dir);
                    if (along >= -1 && along <= front + 0.5 && to.subtract(dir.clone().multiply(along)).length() <= 2.75
                            && Kit.alive(p) && reached.add(p.getUniqueId())) mend(c, p, heal, wave);
                }
            });
        }
        private void mend(Player c, Player p, double heal, int wave) {
            double v = heal * (bestFriend(p) ? 1 + Kit.byLevel(c, 0.30, 0.60) : 1), missing = Kit.missingHp(p);
            Kit.heal(c, p, v);
            Fx.rise(p, Material.LIME_STAINED_GLASS, 5);
            if (v > missing) Kit.shield(c, p, v - missing, 30 + 14 * (4 - wave)); // surplus en bouclier
            if (attached()) felineHeal(c);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cinq vagues en 3,5 s dans la direction visée. Ennemis : %.0f dégâts magiques puis 25%% aux vagues suivantes, ralentis jusqu'à 50%%. Alliés : %.0f PV par vague, le surplus devient un bouclier.", dmg(s), heal(s));
        }
    }
}
