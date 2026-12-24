package fr.lolmc.champion.impl.jungle;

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
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.List;

/** Rammus, valeurs du wiki LoL. */
public final class Rammus extends BaseChampion {

    private double spikedAD = 0;  // passif Carapace cloutée : AD accordée en ce moment
    private double frenzyAS = 0;  // vitesse d'attaque de la Provocation frénétique
    private long frenzyUntil = 0;
    private int frenzyTicks = 0;

    public Rammus() {
        super("rammus", "Rammus", ChampionRole.JUNGLE,
                new ChampionStats(645, 65, 0, 35, 32, 0.7, 0, 335, 1.25, 8));
        getStats().setGrowthStats(100, 2.75, 4.5, 2.05, 0.02215, 0.55);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 310, 33, 7.85, 0.5);
    }

    /** Carapace roulée en boule, hérissée de piques. */
    private static List<Fx.Part> shell() {
        Material s = Material.GREEN_TERRACOTTA, p = Material.BONE_BLOCK;
        return List.of(new Fx.Part(s, 0, 0, 0, 1.5, 1.3, 1.3), new Fx.Part(s, 0, 0, 0, 1.45, 1.3, 1.3, 0.785),
                new Fx.Part(Material.YELLOW_TERRACOTTA, 0, 0, 0, 0.5, 1.4, 1.4), new Fx.Part(Material.YELLOW_TERRACOTTA, 0, 0, 0, 0.5, 1.4, 1.4, 0.785),
                new Fx.Part(p, 0.45, 0.85, 0, 0.2, 0.4, 0.2), new Fx.Part(p, -0.45, -0.85, 0, 0.2, 0.4, 0.2),
                new Fx.Part(p, -0.45, 0, 0.85, 0.2, 0.2, 0.4), new Fx.Part(p, 0.45, 0, -0.85, 0.2, 0.2, 0.4));
    }
    /** Fissures en étoile autour d'un impact. */
    private static void cracks(Location at, double length, int ticks) {
        for (int a = 0; a < 5; a++) Fx.crack(at, new Vector(0, 0, 1).rotateAroundY(a * Math.PI * 0.4), length, Material.BROWN_TERRACOTTA, ticks);
    }

    private Q q() { return (Q) getAbility(1); }
    private W w() { return (W) getAbility(2); }

    @Override public void onTick(Player self) {
        ChampionStats s = getStats();
        double want = 0.15 * (s.getFinalArmor() + s.getFinalMagicResist());
        s.addBonusAD(want - spikedAD);
        spikedAD = want;
        if (frenzyAS == 0) return;
        long now = System.currentTimeMillis();
        if (now > frenzyUntil) endFrenzy();
        else if (q().roll != null || w().active()) frenzyUntil = now + frenzyTicks * 50L; // la durée se renouvelle
    }
    private void endFrenzy() { getStats().addBonusAttackSpeed(-frenzyAS); frenzyAS = 0; }

    @Override public void onDeath(Player self, Player killer) {
        endFrenzy();
        q().stop(self);
        w().stop(self);
    }
    /** Boule défensive : les attaques de base reçues sont renvoyées en partie. */
    @Override public void onBasicAttacked(Player self, Player attacker) {
        if (!w().active()) return;
        Fx.cut(attacker, Material.LIME_STAINED_GLASS, 1);
        Kit.magic(self, attacker, 15 + 0.10 * (getStats().getFinalArmor() + getStats().getFinalMagicResist()));
    }

    class AA extends BasicAttackAbility {
        AA() { super("rammus", Material.TURTLE_HELMET, 2.55, DamageType.PHYSICAL); }
    }

    class Q extends BaseAbility {
        private BukkitTask roll;
        private Fx.Model ball;
        private double speed = 0; // vitesse accordée en ce moment
        private long startedAt = 0;
        Q() {
            super("q_rammus", "Démolisseur", Material.MAGMA_BLOCK, AbilitySlot.Q,
                    new double[]{12, 10.5, 9, 7.5, 6}, 0, 2.5, DamageType.MAGICAL);
            resourceCost = 60;
        }
        double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + s.getFinalAP(); }
        private void setSpeed(double v) { getStats().addBonusMoveSpeed(v - speed); speed = v; }
        /** Fin de la roulade : la recharge part ici. */
        void stop(Player c) {
            if (roll == null) return;
            roll.cancel(); roll = null;
            if (ball != null) { ball.remove(); ball = null; }
            setSpeed(0);
            clearCostOverride();
            triggerCooldown(c, getStats());
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (roll != null) {
                if (System.currentTimeMillis() < startedAt + 1000) { cancelCast(); return; }
                stop(c);
                return;
            }
            w().stop(c);
            overrideCost(0);
            startedAt = System.currentTimeMillis();
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.40, 0.50, 0.60, 0.70, 0.80), ms = s.getFinalMovementSpeed();
            double perSec = Kit.byLevel(c, 0.25, 0.3917), cap = Kit.byLevel(c, 1.50, 2.35);
            Kit.sound(c, Sound.ENTITY_IRON_GOLEM_STEP, 1f, 0.6f);
            Fx.Model b = ball = Fx.model(c.getLocation().add(0, 0.95, 0), c.getLocation().getYaw(), 1, 124, shell());
            Kit.repeat(0, 1, 121, i -> { // la boule tourne de plus en plus vite
                if (!b.alive()) return;
                if (!Kit.alive(c) || fr.lolmc.champion.kit.Stealth.is(c)) { b.remove(); return; }
                b.move(c.getLocation().add(0, 0.95, 0));
                if (i % 2 == 0) b.pose(c.getLocation().getYaw(), (i * 15 + i * i * 0.15) % 360, 1, 2);
            });
            roll = Kit.repeat(0, 2, 61, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || i >= 60) { stop(c); return; }
                setSpeed(ms * Math.min(cap, perSec * (i / 10.0 + 0.1)));
                if (i % 5 == 0) {
                    Kit.disarm(c, 11); // pas d'attaque en roulant
                    Fx.scatter(c.getLocation(), 0.9, Material.COARSE_DIRT, 5);
                }
                if (Kit.enemies(c, c.getLocation(), 1.4).isEmpty()) return;
                stop(c);
                collide(c, c.getLocation(), 2.5, dmg, slow);
            });
        }
        private void collide(Player c, Location at, double radius, double dmg, double slow) {
            for (var e : Kit.enemies(c, at, radius)) {
                Kit.magic(c, e, dmg);
                Kit.knockback(e, at, 1.25, 8);
                Kit.stun(e, 8);
                Kit.reveal(c, e, 8);
                Kit.slow(e, slow, 28); // 1 s après l'étourdissement
            }
            Fx.explode(at, radius, Material.ORANGE_STAINED_GLASS, Material.COARSE_DIRT);
            Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Roule jusqu'à 6 s en accélérant. Au premier ennemi : %.0f dégâts magiques, recul, étourdissement 0,4 s puis ralentissement de %.0f%%. Relance pour arrêter.",
                    dmg(s), Kit.at(getLevel(), 40, 50, 60, 70, 80));
        }
    }

    class W extends BaseAbility {
        private BukkitTask expiry;
        private Fx.Model guard;
        private double armor, mr;
        private long startedAt = 0;
        W() {
            super("w_rammus", "Boule défensive", Material.TURTLE_SCUTE, AbilitySlot.W,
                    new double[]{7, 7, 7, 7, 7}, 0, 0, DamageType.MAGICAL);
            resourceCost = 40;
        }
        boolean active() { return expiry != null; }
        private double pct() { return Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50); }
        void stop(Player c) {
            if (expiry == null) return;
            expiry.cancel(); expiry = null;
            if (guard != null) { guard.remove(); guard = null; }
            getStats().addBonusArmor(-armor); getStats().addBonusMR(-mr);
            clearCostOverride();
            triggerCooldown(c, getStats());
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (active()) {
                if (System.currentTimeMillis() < startedAt + 1000) { cancelCast(); return; }
                stop(c);
                return;
            }
            q().stop(c);
            overrideCost(0);
            startedAt = System.currentTimeMillis();
            armor = Kit.at(getLevel(), 25, 30, 35, 40, 45) + pct() * s.getFinalArmor();
            mr = Kit.at(getLevel(), 20, 25, 30, 35, 40) + pct() * s.getFinalMagicResist();
            s.addBonusArmor(armor); s.addBonusMR(mr);
            expiry = Kit.later(140, () -> stop(c));
            // Plaques d'écaille autour du corps, piques vers l'extérieur
            Material g = Material.GREEN_TERRACOTTA, p = Material.BONE_BLOCK;
            guard = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 142, List.of(
                    new Fx.Part(g, 0.55, 0.75, 0, 0.15, 1.1, 0.8), new Fx.Part(g, -0.55, 0.75, 0, 0.15, 1.1, 0.8),
                    new Fx.Part(g, 0, 0.95, -0.5, 1.0, 1.4, 0.2), new Fx.Part(Material.YELLOW_TERRACOTTA, 0, 0.6, 0.55, 0.8, 0.7, 0.12),
                    new Fx.Part(p, 0.8, 0.9, 0, 0.4, 0.16, 0.16), new Fx.Part(p, -0.8, 0.9, 0, 0.4, 0.16, 0.16),
                    new Fx.Part(p, 0.25, 1.35, -0.75, 0.16, 0.16, 0.45, -0.5), new Fx.Part(p, -0.25, 1.35, -0.75, 0.16, 0.16, 0.45, -0.5),
                    new Fx.Part(p, 0, 0.75, -0.8, 0.18, 0.18, 0.5)));
            guard.ride(c, 1, 140);
            Fx.rise(c, Material.LIME_STAINED_GLASS, 6);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_TURTLE, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("7 s : +%.0f armure et +%.0f RM (+%.0f%% du total). Les champions qui l'attaquent subissent des dégâts magiques. Relance pour arrêter.",
                    Kit.at(getLevel(), 25, 30, 35, 40, 45), Kit.at(getLevel(), 20, 25, 30, 35, 40), pct() * 100);
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_rammus", "Provocation frénétique", Material.GOAT_HORN, AbilitySlot.E,
                    new double[]{12, 12, 12, 12, 12}, 3.9, 0, DamageType.MAGICAL);
            resourceCost = 50;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 100, 120, 140, 160) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimedChampion(c, 3.9);
            if (e == null) e = Kit.aimed(c, 3.9);
            if (e == null || !Kit.isChampion(e) && !Kit.isMonster(e)) {
                cancelCast(); Kit.msg(c, "Aucun champion ou monstre visé", NamedTextColor.GRAY); return;
            }
            int ticks = (int) Kit.at(getLevel(), 24, 28, 32, 36, 40);
            Kit.taunt(e, c, ticks);
            Fx.icon(e, Material.GOAT_HORN, ticks);
            Fx.link(c, e, Material.RED_STAINED_GLASS, 0.14, 10);
            Fx.cut(e, Material.RED_STAINED_GLASS, 2);
            Fx.rise(c, Material.YELLOW_STAINED_GLASS, 8);
            if (Kit.isMonster(e)) Kit.magic(c, e, dmg(s));
            endFrenzy();
            frenzyAS = Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40);
            frenzyTicks = ticks;
            frenzyUntil = System.currentTimeMillis() + ticks * 50L;
            s.addBonusAttackSpeed(frenzyAS);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 0.8f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Provoque un champion ou un monstre pendant %.1f s et gagne %.0f%% de vitesse d'attaque. Monstres : %.0f dégâts magiques.",
                    Kit.at(getLevel(), 1.2, 1.4, 1.6, 1.8, 2.0), Kit.at(getLevel(), 20, 25, 30, 35, 40), dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_rammus", "Frappe ascendante", Material.ANVIL, AbilitySlot.R,
                    new double[]{120, 105, 90}, 8, 4.0, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(8, 4.0);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean rolling = q().roll != null;
            double range = Math.max(8, 1.5 * s.getFinalMovementSpeed() / 100); // plus loin s'il va vite
            double ballDmg = q().dmg(s), ballSlow = Kit.at(q().getLevel(), 0.40, 0.50, 0.60, 0.70, 0.80);
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.30, 0.40, 0.50);
            q().stop(c);
            w().stop(c);
            Location from = c.getLocation().clone(), dest = Kit.ground(c, range);
            Vector path = dest.toVector().subtract(from.toVector());
            int n = (int) Math.max(6, Math.ceil(path.length() / 14 * 20));
            Kit.ring(dest, 4.0, Material.ORANGE_STAINED_GLASS, n);
            Fx.disc(dest, 4.0, Material.ORANGE_STAINED_GLASS, n);
            if (rolling) Kit.ring(dest, 2.5, Material.RED_STAINED_GLASS, n); // épicentre qui projette
            Fx.Model ball = Fx.model(from.clone().add(0, 0.95, 0), from.getYaw(), 1, n + 2, shell());
            Kit.repeat(0, 1, n, i -> { // saut en cloche, par-dessus les murs
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { ball.remove(); return; }
                double k = (i + 1) / (double) n;
                if (i < n - 1) {
                    Location l = from.clone().add(path.clone().multiply(k)).add(0, Math.sin(Math.PI * k) * 2.5, 0);
                    l.setYaw(c.getLocation().getYaw()); l.setPitch(c.getLocation().getPitch());
                    c.setFallDistance(0);
                    if (Kit.free(l)) c.teleport(l);
                    ball.move(l.clone().add(0, 0.95, 0));
                    if (i % 2 == 0) ball.pose(l.getYaw(), i * 40 % 360, 1.15, 2);
                    return;
                }
                ball.remove();
                Kit.blinkTo(c, dest);
                Location at = c.getLocation().clone();
                for (var e : Kit.enemies(c, at, 4.0)) {
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, slow, 30);
                    if (rolling && Kit.flatDistance(at, e.getLocation()) <= 2.5) {
                        Kit.magic(c, e, ballDmg);
                        Kit.knockup(e, 15);
                        Kit.slow(e, ballSlow, 35);
                    }
                }
                Fx.explode(at, 4.0, Material.BROWN_STAINED_GLASS, Material.COARSE_DIRT);
                cracks(at, 4.0, 60);
                Kit.ring(at, 4.0, Material.BROWN_STAINED_GLASS, 70); // zone des répliques
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.7f);
                Kit.repeat(23, 23, 3, j -> { // trois répliques en 3,5 s
                    if (!Kit.hasChampion(c)) return;
                    Fx.wave(at, 4.0, Material.BROWN_STAINED_GLASS, 10);
                    Fx.spikes(at, 3.6, 8, Material.BROWN_TERRACOTTA, 3);
                    for (var e : Kit.enemies(c, at, 4.0)) Kit.slow(e, slow, 30);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bond sur la zone visée : %.0f dégâts magiques, ralentissement de %.0f%%, renouvelé par 3 répliques. En roulant : projette au centre et ajoute les dégâts de Démolisseur.",
                    dmg(s), Kit.at(getLevel(), 30, 40, 50));
        }
    }
}
