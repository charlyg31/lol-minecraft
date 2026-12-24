package fr.lolmc.champion.impl.jungle;

import org.bukkit.entity.Display;
import java.util.List;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Briar, valeurs du wiki LoL. Ses sorts coûtent des PV et elle n'a aucune régénération naturelle. */
public final class Briar extends BaseChampion {

    // Malédiction écarlate : saignement de 5 s (10 coups), 5 cumuls au plus
    private static final class Bleed {
        final LivingEntity target; int stacks = 0, ticks = 0;
        Bleed(LivingEntity target) { this.target = target; }
    }
    private final Map<UUID, Bleed> bleeds = new HashMap<>();
    private int tickCount = 0;

    // Frénésie (Folie sanguinaire, ou Hémomanie quand prey != null)
    private BukkitTask frenzy;
    private Player prey;
    private double frenzyAS, frenzyMS, frenzyResist, frenzySteal;
    private boolean screaming = false;
    private List<Display> frenzyMark = new ArrayList<>(); // icônes de la frénésie, retirées avec elle

    private static final List<Fx.Part> JAW = List.of( // une mâchoire, dents vers le haut
            new Fx.Part(Material.RED_NETHER_BRICKS, 0, 0, 0.1, 1.1, 0.22, 0.9), new Fx.Part(Material.QUARTZ_BLOCK, 0.42, 0.25, 0.45, 0.16, 0.4, 0.16),
            new Fx.Part(Material.QUARTZ_BLOCK, -0.42, 0.25, 0.45, 0.16, 0.4, 0.16), new Fx.Part(Material.QUARTZ_BLOCK, 0.14, 0.2, 0.5, 0.14, 0.24, 0.12),
            new Fx.Part(Material.QUARTZ_BLOCK, -0.14, 0.2, 0.5, 0.14, 0.24, 0.12), new Fx.Part(Material.QUARTZ_BLOCK, 0.45, 0.2, 0, 0.14, 0.24, 0.3),
            new Fx.Part(Material.QUARTZ_BLOCK, -0.45, 0.2, 0, 0.14, 0.24, 0.3));
    private static final List<Fx.Part> JAW_TOP = JAW.stream()
            .map(p -> new Fx.Part(p.block(), p.x(), -p.y(), p.z(), p.sx(), p.sy(), p.sz())).toList();
    private static final List<Fx.Part> HEMOLITH = List.of( // gemme de sang lancée par l'ultime
            new Fx.Part(Material.REDSTONE_BLOCK, 0, 0, 0, 0.9, 0.9, 1.4, 0.78), new Fx.Part(Material.RED_STAINED_GLASS, 0, 0, 0, 1.5, 1.5, 1.5, 0.4),
            new Fx.Part(Material.RED_NETHER_BRICKS, 0, 0, 1.1, 0.5, 0.5, 1.0), new Fx.Part(Material.REDSTONE_BLOCK, 0, 0, 1.8, 0.22, 0.22, 0.7),
            new Fx.Part(Material.RED_NETHER_BRICKS, 0.75, 0, -0.5, 0.3, 0.3, 1.1), new Fx.Part(Material.RED_NETHER_BRICKS, -0.75, 0, -0.5, 0.3, 0.3, 1.1),
            new Fx.Part(Material.RED_NETHER_BRICKS, 0, 0.75, -0.5, 0.3, 0.3, 1.1), new Fx.Part(Material.RED_NETHER_BRICKS, 0, -0.75, -0.5, 0.3, 0.3, 1.1));
    /** Deux mâchoires qui se referment sur {@code at}. */
    private static void chomp(Location at, double yaw, double size) {
        Fx.Model low = Fx.model(at, yaw, size, 14, JAW), top = Fx.model(at.clone().add(0, 2.4 * size, 0), yaw, size, 14, JAW_TOP);
        Kit.repeat(1, 1, 10, i -> {
            double k = Math.min(1, (i + 1) / 4.0);
            low.move(at.clone().add(0, 0.75 * size * k, 0));
            top.move(at.clone().add(0, size * (2.4 - 1.05 * k), 0));
            if (i == 6) { low.pose(yaw, 0, 0.02, 3); top.pose(yaw, 0, 0.02, 3); }
        });
    }

    public Briar() {
        super("briar", "Briar", ChampionRole.JUNGLE,
                new ChampionStats(625, 60, 0, 30, 32, 0.644, 0, 340, 1.25, 0));
        getStats().setGrowthStats(95, 2.5, 4.5, 2.05, 0.02, 0);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(0, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
    }

    private double bonusHP() {
        return Math.max(0, getHPSystem().getMaxHP() - getStats().getFinalMaxHP() + getStats().getBonusHP());
    }
    /** Chaque sort coûte 5 % des PV actuels. */
    private void payHP() { getHPSystem().setCurrentHP(getHPSystem().getCurrentHP() * 0.95); }
    /** Soin augmenté par les PV manquants (jusqu'à 40 %) et les PV bonus. */
    private void healSelf(Player c, double amount) {
        Kit.heal(c, c, amount * (1 + 0.40 * (1 - Kit.hpRatio(c)) + 0.025 * bonusHP() / 100));
    }

    // ── Passif ──
    private void bleed(LivingEntity t) {
        if (!Kit.alive(t)) return;
        Bleed b = bleeds.computeIfAbsent(t.getUniqueId(), _ -> new Bleed(t));
        b.stacks = Math.min(5, b.stacks + 1);
        b.ticks = 10;
    }
    /** Dégâts d'un coup de saignement (les cumuls après le premier comptent pour 25 %). */
    private double bleedTick(Player c, Bleed b) {
        return (Kit.byLevel(c, 10, 50) + 0.50 * getStats().getBonusAD()) * (1 + 0.25 * (b.stacks - 1)) / 10;
    }
    private void bleedEnded(Player c, LivingEntity victim) {
        Bleed b = bleeds.remove(victim.getUniqueId());
        if (b != null && Kit.alive(c)) healSelf(c, 1.25 * bleedTick(c, b) * b.ticks);
    }
    @Override public void onTakedown(Player c, Player victim, boolean kill) { bleedEnded(c, victim); }
    @Override public void onUnitKill(Player c, LivingEntity victim) { bleedEnded(c, victim); }

    @Override public void onTick(Player c) {
        if (++tickCount % 2 != 0) return; // toutes les 0,5 s
        for (Bleed b : new ArrayList<>(bleeds.values())) {
            if (!Kit.alive(b.target)) { bleedEnded(c, b.target); continue; }
            if (b.ticks <= 0) { bleeds.remove(b.target.getUniqueId()); continue; }
            double dmg = bleedTick(c, b);
            b.ticks--;
            if (!Kit.isEnemy(c, b.target)) continue; // intouchable : ni dégâts ni soin
            Kit.phys(c, b.target, dmg);
            healSelf(c, 0.25 * dmg);
            Kit.impact(b.target, Material.REDSTONE_BLOCK);
        }
    }

    @Override public double incomingMultiplier(Player c, Player attacker, DamageUtil.Type type, boolean ability) {
        return screaming ? 0.65 : 1;
    }

    @Override public void onDeath(Player c, Player killer) { endFrenzy(c); bleeds.clear(); screaming = false; }

    // ── Frénésie : Briar court vers sa proie et l'attaque sans s'arrêter ──
    private void startFrenzy(Player c, Player target, int ticks) {
        endFrenzy(c);
        int w = Kit.rank(c, 2);
        ChampionStats s = getStats();
        prey = target;
        frenzyAS = Kit.at(w, 0.55, 0.65, 0.75, 0.85, 0.95);
        frenzyMS = 1 + Kit.at(w, 0.24, 0.33, 0.42, 0.51, 0.60);
        frenzyResist = 0; frenzySteal = 0;
        if (target != null) {
            int r = Kit.rank(c, 4);
            frenzyMS += Kit.at(r, 0.10, 0.20, 0.30);
            frenzyResist = 0.20 * s.getFinalAD();
            frenzySteal = Kit.at(r, 0.10, 0.15, 0.20);
        }
        s.addBonusAttackSpeed(frenzyAS); s.multiplyMS(frenzyMS);
        s.addBonusArmor(frenzyResist); s.addBonusMR(frenzyResist); s.addBonusLifeSteal(frenzySteal);
        var aa = LolPlugin.getInstance().getAutoAttackManager();
        aa.resetAttackTimer(c);
        Kit.msg(c, target != null ? "🩸 HÉMOMANIE !" : "🩸 Folie sanguinaire !", NamedTextColor.DARK_RED);
        frenzyMark.addAll(Fx.itemOn(c, Material.NETHER_WART, 2.65, 0.6, ticks));
        if (target != null) frenzyMark.addAll(Fx.itemOn(target, Material.REDSTONE_BLOCK, 2.75, 0.6, ticks)); // la proie
        frenzy = Kit.repeat(0, 2, ticks / 2, i -> {
            LivingEntity t = victim(c);
            if (t == null || !Kit.alive(c) || i == ticks / 2 - 1) { endFrenzy(c); return; }
            if (!aa.isLockedOn(c, t)) aa.lockTarget(c, t);
            if (i % 5 == 0) Fx.trail(c, Material.RED_STAINED_GLASS, 10);
            // Attirée vers sa proie jusqu'à être à portée
            if (!Kit.immobilized(c) && Kit.flatDistance(c.getLocation(), t.getLocation()) > 1.8) {
                Vector v = Kit.toward(c.getLocation(), t.getLocation())
                        .multiply(0.22 * s.getFinalMovementSpeed() / 345);
                v.setY(c.getVelocity().getY());
                // Petite marche devant elle : elle saute
                Location ahead = c.getLocation().add(v.clone().setY(0).normalize().multiply(0.7));
                if (!Kit.free(ahead) && Kit.free(ahead.add(0, 1, 0)) && ((org.bukkit.entity.Entity) c).isOnGround()) v.setY(0.42);
                c.setVelocity(v);
            }
        });
    }
    private LivingEntity victim(Player c) {
        if (prey != null) return Kit.alive(prey) && Kit.hasChampion(prey) && prey.getWorld().equals(c.getWorld()) ? prey : null;
        LivingEntity best = null; double bestScore = Double.MAX_VALUE;
        for (LivingEntity e : Kit.enemies(c, c.getLocation(), 10)) {
            if (!c.canSee(e)) continue;
            double score = Kit.flatDistance(c.getLocation(), e.getLocation()) + (Kit.isChampion(e) ? 0 : 100);
            if (score < bestScore) { bestScore = score; best = e; }
        }
        return best;
    }
    private void endFrenzy(Player c) {
        if (frenzy == null) return;
        frenzy.cancel(); frenzy = null;
        Fx.clear(frenzyMark);
        ChampionStats s = getStats();
        s.addBonusAttackSpeed(-frenzyAS); s.multiplyMS(1 / frenzyMS);
        s.addBonusArmor(-frenzyResist); s.addBonusMR(-frenzyResist); s.addBonusLifeSteal(-frenzySteal);
        boolean own = prey == null;
        prey = null;
        LolPlugin.getInstance().getAutoAttackManager().clearLock(c);
        if (own) getAbility(2).triggerCooldown(c, s); // la recharge de Folie sanguinaire part à la fin
    }

    class AA extends BasicAttackAbility {
        AA() { super("briar", Material.IRON_NUGGET, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            bleed(t);
            if (frenzy == null) return;
            Fx.slash(t.getLocation().add(0, 1, 0), Kit.toward(c.getLocation(), t.getLocation()), 2.75, 160, Material.RED_STAINED_GLASS);
            double cleave = Kit.at(Kit.rank(c, 2), 0.60, 0.70, 0.80, 0.90, 1.00) * s.getFinalAD();
            for (LivingEntity e : Kit.enemies(c, t.getLocation(), 2.75)) if (!e.equals(t)) Kit.phys(c, e, cleave);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_briar", "À table !", Material.PLAYER_HEAD, AbilitySlot.Q,
                    new double[]{13, 12, 11, 10, 9}, 5.4, 0, DamageType.PHYSICAL);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 60, 85, 110, 135, 160) + 0.60 * s.getBonusAD() + 0.60 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 5.4);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun ennemi visé", NamedTextColor.GRAY); return; }
            payHP();
            double dmg = dmg(s), shred = Kit.at(getLevel(), 0.10, 0.125, 0.15, 0.175, 0.20);
            // Ruée de 6 à 9 blocs/s selon la distance
            double speed = Math.clamp(6 + 3 * Kit.flatDistance(c.getLocation(), target.getLocation()) / 4.75, 6, 9);
            Fx.trail(c, Material.RED_STAINED_GLASS, 12);
            Kit.dashTo(c, target, speed, () -> {
                if (!Kit.alive(c) || !Kit.isEnemy(c, target)) return;
                Kit.phys(c, target, dmg);
                Kit.stun(target, 17);
                Fx.explode(target.getLocation(), 1.4, Material.RED_STAINED_GLASS, Material.OAK_PLANKS); // coup de pilori
                Fx.cut(target, Material.REDSTONE_BLOCK, 2);
                Kit.shredArmor(target, shred, 100);
                Kit.shredMR(target, shred, 100);
                Kit.onHitEffects(c, target); // applique aussi le saignement
                LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
                Kit.sound(c, Sound.ENTITY_ZOMBIE_ATTACK_WOODEN_DOOR, 0.7f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur l'ennemi visé : %.0f dégâts physiques, étourdit 0,85 s et réduit armure et résistance magique de %.1f%% (5 s). Coûte 5%% des PV actuels.",
                    dmg(s), Kit.at(getLevel(), 10, 12.5, 15, 17.5, 20));
        }
    }

    class W extends BaseAbility {
        private boolean snacked = false, dashing = false;
        private BukkitTask rangeTask;
        private List<Display> hungry = new ArrayList<>();
        W() {
            super("w_briar", "Folie sanguinaire", Material.NETHER_WART, AbilitySlot.W,
                    new double[]{14, 13, 12, 11, 10}, 3, 0, DamageType.PHYSICAL);
        }
        private void endRange() {
            if (rangeTask == null) return;
            rangeTask.cancel(); rangeTask = null;
            Fx.clear(hungry);
            setAutoAttackRange(getAutoAttackRange() - 0.5);
        }
        private double bite(ChampionStats s) { return Kit.at(getLevel(), 5, 20, 35, 50, 65) + 0.05 * s.getFinalAD(); }
        private double missing(ChampionStats s) { return 0.09 + 0.025 * s.getBonusAD() / 100; }
        /** Juste un croc : la prochaine attaque de la frénésie mord. */
        private void snack(Player c, ChampionStats s) {
            endRange();
            setAutoAttackRange(getAutoAttackRange() + 0.5);
            rangeTask = Kit.later(100, this::endRange);
            hungry = Fx.itemOn(c, Material.BEEF, 3.2, 0.7, 100); // morsure prête
            double flat = bite(s), pct = missing(s), heal = Kit.at(getLevel(), 0.24, 0.28, 0.32, 0.36, 0.40);
            EmpoweredAttack.arm(c, 5000, (a, target, normal) -> {
                endRange();
                double raw = (flat + pct * Kit.missingHp(target)) * (Kit.isChampion(target) ? 1 : 1.10);
                double before = Kit.hp(target);
                Kit.phys(a, target, raw);
                double dealt = Math.max(0, before - Kit.hp(target));
                healSelf(a, heal * dealt * (1 + normal / raw)); // l'attaque elle-même compte aussi
                chomp(target.getLocation(), a.getLocation().getYaw(), 1);
                Fx.scatter(target.getLocation().add(0, 0.8, 0), 1.2, Material.REDSTONE_BLOCK, 8);
                Kit.sound(a, Sound.ENTITY_FOX_BITE, 1f, 0.7f);
                return false;
            });
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (frenzy != null) {
                if (prey != null) { snack(c, s); return; } // en Hémomanie : recharge normale
                if (snacked) { cancelCast(); return; }
                snacked = true;
                deferCooldown();
                snack(c, s);
                return;
            }
            if (dashing) { cancelCast(); return; }
            deferCooldown();
            payHP();
            dashing = true; snacked = false;
            Fx.trail(c, Material.REDSTONE_BLOCK, 6);
            Fx.scatter(c.getLocation(), 1.2, Material.OAK_PLANKS, 8); // le pilori s'ouvre
            Location dest = Kit.ground(c, 3);
            Vector dir = Kit.facing(c);
            double dist = Math.clamp(Kit.flatDistance(c.getLocation(), dest), 0.75, 3);
            Kit.dash(c, c.getLocation().add(dir.multiply(dist)), 12, null);
            Kit.later(6, () -> {
                dashing = false;
                if (frenzy != null) return; // l'Hémomanie a pris le relais
                if (Kit.alive(c) && !screaming && victim(c) != null) startFrenzy(c, null, 100);
                else triggerCooldown(c, s);
            });
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 0.7f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée, puis 5 s de frénésie : Briar fonce sur l'ennemi le plus proche, +%.0f%% de vitesse d'attaque, +%.0f%% de vitesse, attaques de zone (%.0f%% AD). Relance (Juste un croc) : la prochaine attaque inflige +%.0f et %.1f%% des PV manquants, et soigne de %.0f%% des dégâts.",
                    Kit.at(getLevel(), 55, 65, 75, 85, 95), Kit.at(getLevel(), 24, 33, 42, 51, 60), Kit.at(getLevel(), 60, 70, 80, 90, 100),
                    bite(s), missing(s) * 100, Kit.at(getLevel(), 24, 28, 32, 36, 40));
        }
    }

    class E extends BaseAbility {
        private BukkitTask charge;
        private long startedAt;
        E() {
            super("e_briar", "Cri sanglant", Material.GOAT_HORN, AbilitySlot.E,
                    new double[]{16, 16, 16, 16, 16}, 6, 0, DamageType.MAGICAL);
            previewLine(6, 3.8);
        }
        private double min(ChampionStats s) {
            return Kit.at(getLevel(), 2, 2.875, 3.75, 4.625, 5.5) + 0.025 * (s.getBonusAD() + s.getFinalAP());
        }
        private double max(ChampionStats s) { return Kit.at(getLevel(), 80, 115, 150, 185, 220) + s.getBonusAD() + s.getFinalAP(); }
        private double wall(ChampionStats s) {
            return Kit.at(getLevel(), 120, 185, 250, 315, 380) + 2.0 * s.getBonusAD() + 2.4 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charge != null) { scream(c, s); return; } // relance : la recharge part ici
            payHP();
            endFrenzy(c);
            deferCooldown();
            startedAt = System.currentTimeMillis();
            screaming = true;
            double heal = Kit.at(getLevel(), 0.025, 0.02875, 0.0325, 0.03625, 0.04);
            Location start = c.getLocation();
            charge = Kit.repeat(0, 1, 21, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { stop(); triggerCooldown(c, s); return; }
                if (Kit.flatDistance(start, c.getLocation()) > 0.2) { // immobile pendant la charge
                    Location back = start.clone(); back.setY(c.getLocation().getY());
                    back.setYaw(c.getLocation().getYaw()); back.setPitch(c.getLocation().getPitch());
                    c.teleport(back);
                }
                if (i > 0 && i % 5 == 0) healSelf(c, heal * getHPSystem().getMaxHP());
                if (i % 5 == 0 && i < 20) { // le sang s'accumule et le couloir du cri s'allonge
                    Fx.sphere(c.getLocation().add(0, 1.2, 0), 0.7 + i * 0.05, Material.RED_STAINED_GLASS, 8);
                    double reach = 4 + i / 10.0;
                    Vector dir = Kit.facing(c), side = new Vector(-dir.getZ(), 0, dir.getX()).multiply(1.9);
                    Fx.crack(c.getLocation().add(side), dir, reach, Material.RED_STAINED_GLASS, 2);
                    Fx.crack(c.getLocation().subtract(side), dir, reach, Material.RED_STAINED_GLASS, 2);
                }
                if (i == 20) { scream(c, s); triggerCooldown(c, s); }
            });
            Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_CHARGE, 0.8f, 1.6f);
        }
        private void stop() {
            screaming = false;
            if (charge != null) { charge.cancel(); charge = null; }
        }
        private void scream(Player c, ChampionStats s) {
            double k = Math.min(1, (System.currentTimeMillis() - startedAt) / 950.0);
            stop();
            double dmg = min(s) + (max(s) - min(s)) * k, wall = wall(s);
            Vector dir = Kit.facing(c);
            // Ondes du cri : arcs larges de 3,8 blocs qui avancent avec le projectile
            Location mouth = c.getLocation().add(0, 1.2, 0);
            Material wave = k >= 1 ? Material.REDSTONE_BLOCK : Material.RED_STAINED_GLASS;
            for (double r = 2; r <= 4 + 2 * k + 0.01; r++) {
                double reach = r;
                Kit.later((int) Math.round(r / 0.95), () -> Fx.slash(mouth, dir, reach, 2 * Math.toDegrees(Math.asin(1.9 / reach)), wave));
            }
            Kit.shotFrom(c, c.getEyeLocation(), dir, 4 + 2 * k, 1.9, 19, true, null, null, e -> {
                Kit.magic(c, e, dmg);
                bleed(e);
                Kit.slow(e, 0.80, 10);
                if (k < 1 || !Kit.alive(e)) return;
                Kit.push(e, dir, 5.75, 19, blocked -> {
                    if (!blocked || !Kit.isEnemy(c, e)) return;
                    Kit.magic(c, e, wall);
                    Fx.explode(e.getLocation(), 1.6, Material.RED_STAINED_GLASS, Material.STONE);
                    Kit.knockup(e, 10);
                    Kit.stun(e, 30);
                });
            }, null);
            Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 0.8f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Met fin à la frénésie et charge jusqu'à 1 s (35%% de dégâts subis en moins, %.1f%% des PV max soignés au total). Relance : cri de %.0f à %.0f dégâts magiques, ralentit de 80%%. À pleine charge, repousse ; contre un mur : +%.0f dégâts et étourdissement de 1,5 s.",
                    Kit.at(getLevel(), 10, 11.5, 13, 14.5, 16), min(s), max(s), wall(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_briar", "Vol mortel", Material.REDSTONE_BLOCK, AbilitySlot.R,
                    new double[]{120, 100, 80}, 120, 0, DamageType.MAGICAL);
            previewLine(30, 3.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 1.30 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            payHP();
            double dmg = dmg(s);
            Vector dir = c.getEyeLocation().getDirection();
            Kit.slow(c, 0.95, 20);
            // La gemme de sang grossit devant elle, et sa trajectoire se dessine
            Location held = c.getEyeLocation().add(dir.clone().multiply(1.8));
            Fx.Model gem = Fx.model(held, held.getYaw(), 0.1, 21, HEMOLITH);
            gem.pose(held.getYaw(), held.getPitch(), 1, 18);
            Kit.repeat(0, 1, 20, i -> { if (!Kit.alive(c)) gem.remove(); });
            Fx.beam(c.getEyeLocation(), dir, 30, 0.3, Material.RED_STAINED_GLASS, null, 20);
            Kit.ring(c.getLocation(), 1.5, Material.REDSTONE_BLOCK, 20);
            Fx.rise(c, Material.REDSTONE_BLOCK, 8);
            Kit.sound(c, Sound.ENTITY_WARDEN_HEARTBEAT, 1f, 0.8f);
            Kit.later(20, () -> {
                gem.remove();
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_WITHER_SHOOT, 1f, 0.6f);
                Fx.Model shot = launch(HEMOLITH, c.getEyeLocation(), dir, 1.4, 20, 124);
                Kit.shotFrom(c, c.getEyeLocation(), dir, 120, 1.6, 20, false, null, Kit::isChampion, e -> {
                    if (!Kit.alive(c)) return;
                    Player target = (Player) e;
                    Kit.reveal(c, target, 100);
                    Kit.cleanse(c);
                    Kit.msg(target, "🩸 Briar arrive pour toi !", NamedTextColor.DARK_RED);
                    Fx.explode(target.getLocation(), 1.8, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
                    Fx.icon(target, Material.REDSTONE_BLOCK, 20);
                    Fx.trail(c, Material.REDSTONE_BLOCK, (int) (Kit.flatDistance(c.getLocation(), target.getLocation()) / 1.6) + 2);
                    fly(c, target, () -> land(c, target, dmg));
                }, (hit, end) -> shot.remove());
            });
        }
        private void land(Player c, Player target, double dmg) {
            Fx.explode(target.getLocation(), 5.75, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
            Fx.spikes(target.getLocation(), 5, 16, Material.RED_NETHER_BRICKS, 12);
            chomp(target.getLocation(), c.getLocation().getYaw(), 1.9);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.7f);
            for (LivingEntity e : Kit.enemies(c, target.getLocation(), 5.75)) {
                Kit.magic(c, e, dmg);
                bleed(e);
                if (e.equals(target)) continue;
                Kit.fear(e, c.getLocation(), 30);
                Kit.slow(e, 0.35, 30);
            }
            if (Kit.alive(target)) startFrenzy(c, target, 2400); // jusqu'à la mort de l'un des deux, ou Cri sanglant
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Projectile à très longue portée : Briar vole jusqu'au premier champion touché, %.0f dégâts magiques autour de lui, effraie les autres 1,5 s, puis le traque en Hémomanie : frénésie, armure et RM (+20%% AD), %.0f%% de vol de vie, +%.0f%% de vitesse.",
                    dmg(s), Kit.at(getLevel(), 10, 15, 20), Kit.at(getLevel(), 10, 20, 30));
        }
    }

    /** Vol au-dessus des murs jusqu'à la cible, de plus en plus vite (25 à 50 blocs/s). */
    private static void fly(Player c, Player t, Runnable onArrive) {
        new BukkitRunnable() { int n = 0; @Override public void run() {
            if (!Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(t.getWorld()) || n++ > 200) { cancel(); return; }
            c.setFallDistance(0);
            Location at = c.getLocation();
            if (!Kit.alive(t)) { cancel(); touchDown(c, at); return; }
            double left = Kit.flatDistance(at, t.getLocation());
            if (left <= 1.6) {
                cancel();
                touchDown(c, t.getLocation().subtract(Kit.toward(at, t.getLocation()).multiply(1.2)));
                onArrive.run();
                return;
            }
            double speed = Math.min(50, 25 + n) / 20.0;
            Location next = at.clone().add(Kit.toward(at, t.getLocation()).multiply(Math.min(speed, left - 1.4)));
            next.setY(at.getY() + Math.clamp(t.getLocation().getY() + (left > 8 ? 4 : 0.5) - at.getY(), -1.2, 1.2));
            c.teleport(next);
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }
    /** Pose Briar au plus près de {@code at}, hors des murs. */
    private static void touchDown(Player c, Location at) {
        if (Kit.blinkTo(c, at)) return;
        for (int r = 1; r <= 4; r++) for (int a = 0; a < 8; a++)
            if (Kit.blinkTo(c, at.clone().add(Math.cos(a * Math.PI / 4) * r, 0, Math.sin(a * Math.PI / 4) * r))) return;
    }

    /** Modèle qui avance avec son projectile (mêmes départ, direction et vitesse) ; à retirer à l'impact. */
    private static Fx.Model launch(List<Fx.Part> parts, Location from, Vector dir, double scale, double speed, int ticks) {
        Location aim = from.clone().setDirection(dir);
        Fx.Model m = Fx.model(from, aim.getYaw(), scale, ticks, parts);
        m.pose(aim.getYaw(), aim.getPitch(), scale, 1);
        Vector v = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, ticks, i -> { if (m.alive()) m.move(from.clone().add(v.clone().multiply(i + 1))); });
        return m;
    }
}
