package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Endermite;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Malzahar, valeurs du wiki LoL. */
public final class Malzahar extends BaseChampion {

    private static final long PASSIVE_SHIELD_MS = 3_600_000;

    // Passif Plan du Néant : 90 % de réduction et immunité aux contrôles, perdues 0,25 s après un coup
    private boolean shifted = false;
    private long lingerUntil = 0, readyAt = 0;
    private int swarm = 0; // cumuls de Nuée du Néant (2 au plus)
    private final Map<UUID, Vision> visions = new HashMap<>();
    private BukkitTask grasp;
    private Fx.Model claw; // griffes du Néant autour de la cible de l'ultime

    public Malzahar() {
        super("malzahar", "Malzahar", ChampionRole.MID,
                new ChampionStats(580, 55, 0, 18, 30, 0.625, 0, 335, 5, 6));
        getStats().setGrowthStats(101, 3, 4.7, 1.3, 0.015, 0.6);
        setLolAttackRange(500);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 375, 28, 8, 0.8);
    }

    // ── Passif ──
    private long shiftCooldown(Player c) { return (long) (1000 * Kit.byStep(c, new int[]{6, 11, 16}, 30, 24, 18, 12)); }
    private void setShift(Player c, boolean on) {
        if (shifted == on) return;
        shifted = on;
        // L'immunité aux contrôles du jeu tient tant qu'un bouclier magique existe : 1 point suffit
        getStats().addMagicShield(on ? 1 : -1);
        LolPlugin.getInstance().getCCManager().grantSpellShieldImmunity(c, on ? PASSIVE_SHIELD_MS : 0);
    }
    private void breakShift(Player c) {
        if (!shifted || lingerUntil > 0) return;
        lingerUntil = System.currentTimeMillis() + 250;
        Kit.later(5, () -> { lingerUntil = 0; setShift(c, false); });
        Fx.sphere(c.getLocation().add(0, 1, 0), 1.2, Material.PURPLE_STAINED_GLASS, 9);
        Fx.scatter(c.getLocation(), 1.4, Material.MAGENTA_STAINED_GLASS, 8);
    }
    @Override public void onTick(Player self) {
        if (!shifted && Kit.impaired(self)) readyAt = Math.max(readyAt, System.currentTimeMillis() + shiftCooldown(self));
        if (!shifted && System.currentTimeMillis() >= readyAt) {
            setShift(self, true);
            Kit.msg(self, "🟣 Plan du Néant prêt", NamedTextColor.LIGHT_PURPLE);
        }
        if (shifted && Kit.alive(self) && !Stealth.is(self) && self.getTicksLived() % 20 < 5)
            Fx.orbit(self, Material.PURPLE_STAINED_GLASS, 4, 0.9, 20);
    }
    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        if (!shifted || attacker == null) return 1; // les sbires ne comptent pas
        breakShift(self);
        return 0.10;
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        if (attacker == null) return;
        readyAt = System.currentTimeMillis() + shiftCooldown(self);
        breakShift(self); // dégâts bruts : non réduits, mais ils le consomment
        if (shifted) { // le coup a pu user le bouclier : l'immunité dure encore 0,25 s
            getStats().addMagicShield(-1);
            getStats().addMagicShield(1);
            LolPlugin.getInstance().getCCManager().grantSpellShieldImmunity(self, 250);
        }
    }
    @Override public void onDeath(Player self, Player killer) {
        setShift(self, false);
        readyAt = 0; // de nouveau prêt à la réapparition
        stopGrasp();
    }

    @Override public void onAbilityCast(Player self, int slot) {
        if (slot != 2) swarm = Math.min(2, swarm + 1);
        if (slot != 4) stopGrasp(); // lancer un autre sort rompt l'ultime
    }
    private void stopGrasp() {
        if (grasp != null) { grasp.cancel(); grasp = null; }
        if (claw != null) { claw.remove(); claw = null; }
    }
    /** Portail dressé, tourné vers l'avant (z). */
    private static List<Fx.Part> portal() {
        Material o = Material.CRYING_OBSIDIAN;
        return new ArrayList<>(List.of(new Fx.Part(o, 0.95, 1.1, 0, 0.25, 1.8, 0.25), new Fx.Part(o, -0.95, 1.1, 0, 0.25, 1.8, 0.25),
                new Fx.Part(o, 0, 2.1, 0, 1.7, 0.25, 0.25), new Fx.Part(o, 0, 0.12, 0, 1.7, 0.25, 0.25),
                new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 1.1, 0, 1.7, 1.8, 0.1), new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 1.1, 0, 0.8, 1.0, 0.2)));
    }

    class AA extends BasicAttackAbility {
        AA() { super("malzahar", Material.PURPLE_DYE, 6.3, DamageType.MAGICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_malzahar", "Appel du Néant", Material.CRYING_OBSIDIAN, AbilitySlot.Q,
                    new double[]{6, 6, 6, 6, 6}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewCircle(9, 1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 105, 140, 175, 210) + 0.55 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 9);
            double dmg = dmg(s);
            int silence = (int) Kit.at(getLevel(), 20, 25, 30, 35, 40);
            // Deux portails de part et d'autre du point visé, perpendiculaires au regard
            Vector side = Kit.toward(c.getLocation(), at).rotateAroundY(Math.PI / 2);
            Location a = at.clone().subtract(side.clone().multiply(4)), b = at.clone().add(side.clone().multiply(4));
            float yaw = a.clone().setDirection(side).getYaw();
            List<Fx.Part> first = portal(); // avec la bande au sol qui sera frappée
            first.add(new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0.04, 4, 1.7, 0.04, 8));
            Fx.Model left = Fx.model(a, yaw, 0.1, 20, first), right = Fx.model(b, yaw + 180, 0.1, 20, portal());
            Kit.later(1, () -> { left.pose(yaw, 0, 1, 6); right.pose(yaw + 180, 0, 1, 6); });
            Kit.later(13, () -> { // 0,25 s d'incantation puis 0,4 s
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (var e : Kit.inLine(c, a, side, 8, 0.85)) {
                    Kit.magic(c, e, dmg);
                    Kit.silence(e, silence);
                    refresh(e);
                }
                Fx.beam(a.clone().add(0, 1.1, 0), side, 8, 1.6, Material.MAGENTA_STAINED_GLASS, Material.PURPLE_STAINED_GLASS, 10);
                at.getWorld().playSound(at, Sound.ENTITY_ENDERMAN_SCREAM, 0.8f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Deux portails se rejoignent : %.0f dégâts magiques et silence de %.2f s.",
                    dmg(s), Kit.at(getLevel(), 1, 1.25, 1.5, 1.75, 2));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_malzahar", "Nuée du Néant", Material.ENDERMITE_SPAWN_EGG, AbilitySlot.W,
                    new double[]{8, 8, 8, 8, 8}, 1.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double dmg(ChampionStats s) {
            return 5 + 59.5 * (getLevelSystem().getLevel() - 1) / 17.0 + Kit.at(getLevel(), 12, 14, 16, 18, 20)
                    + 0.40 * s.getBonusAD() + 0.20 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = c.getLocation().add(Kit.facing(c).multiply(Kit.wallAhead(c.getLocation(), Kit.facing(c), 1.5) ? 0 : 1.5));
            int life = (int) Kit.at(getLevel(), 160, 160, 180, 180, 200), n = 1 + swarm;
            swarm = 0;
            double dmg = dmg(s);
            Kit.ring(at, 0.9, Material.PURPLE_STAINED_GLASS, 10 * n + 4); // faille d'où sortent les Voidlings
            Fx.disc(at, 0.9, Material.BLACK_STAINED_GLASS, 10 * n + 4);
            Kit.repeat(10, 10, n, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Fx.spikes(at, 0.8, 5, Material.CRYING_OBSIDIAN, 3);
                Fx.scatter(at, 1.2, Material.MAGENTA_STAINED_GLASS, 6);
                Summon.of(c, at, Endermite.class, "Voidling").hp(Kit.byLevel(c, 65, 201))
                        .resist(Kit.byLevel(c, 16, 50), Kit.byLevel(c, 8, 25))
                        .attack(0, Kit.byLevel(c, 0.665, 0.891), 1.5, DmgType.MAGICAL)
                        .speed(1.4).life(life).onHit((pet, e) -> bite(c, pet, e, dmg)).spawn();
            });
            Kit.sound(c, Sound.ENTITY_ENDERMITE_AMBIENT, 1f, 0.6f);
        }
        private void bite(Player c, Summon pet, LivingEntity e, double dmg) {
            boolean infected = visions.containsKey(e.getUniqueId());
            if (Kit.isMinion(e)) dmg *= infected ? 9 : 3; // triple aux sbires, encore triplé si infectés
            else if (Kit.isEpic(e)) dmg *= 0.5;
            Fx.cut(e, Material.PURPLE_STAINED_GLASS, 1);
            Kit.magic(c, e, dmg);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Invoque un Voidling, plus un par autre sort lancé avant (2 max) : %.0f dégâts magiques par morsure, triplés contre les sbires.", dmg(s));
        }
    }

    // ── Visions maléfiques ──
    private final class Vision {
        private int left = 16; // coups restants, un tous les quarts de seconde
        private final BukkitTask task;
        private final List<Display> eye;
        private Location last;
        Vision(Player c, LivingEntity e, double perTick) {
            last = e.getLocation();
            eye = Fx.itemOn(e, Material.FERMENTED_SPIDER_EYE, 2.7, 0.7, 2400); // suit la cible jusqu'à la fin
            task = Kit.repeat(5, 5, 2400, i -> {
                if (!c.isOnline() || !Kit.hasChampion(c) || i >= 2399) { stop(e); return; }
                if (Kit.alive(e)) {
                    last = e.getLocation();
                    Kit.magic(c, e, perTick);
                    if (Kit.isMinion(e) && Kit.alive(e) && Kit.hp(e) < Kit.byLevel(c, 10, 30)) Kit.pure(c, e, 100);
                    if (i % 4 == 0) Kit.impact(e, Material.MAGENTA_STAINED_GLASS);
                }
                if (!Kit.alive(e)) { stop(e); spread(c, last, perTick); return; }
                if (--left <= 0) stop(e);
            });
        }
        void stop(LivingEntity e) { task.cancel(); Fx.clear(eye); visions.remove(e.getUniqueId(), this); }
    }
    private void infect(Player c, LivingEntity e, double perTick) {
        Vision old = visions.get(e.getUniqueId());
        if (old != null) old.stop(e);
        visions.put(e.getUniqueId(), new Vision(c, e, perTick));
    }
    /** La cible est morte infectée : 2 % du mana max et passage au plus proche ennemi. */
    private void spread(Player c, Location from, double perTick) {
        Kit.resource(c, 0.02 * getResourceSystem().getMax());
        LivingEntity best = null; double bestD = 5.01;
        for (var e : Kit.enemies(c, from, 5)) {
            double d = e.getLocation().distance(from);
            if (d < bestD && !visions.containsKey(e.getUniqueId())) { best = e; bestD = d; }
        }
        if (best == null) return;
        Vector jump = best.getLocation().toVector().subtract(from.toVector());
        if (jump.length() > 0.5) Fx.beam(from.clone().add(0, 1, 0), jump, jump.length(), 0.4, Material.MAGENTA_STAINED_GLASS, null, 10);
        infect(c, best, perTick);
    }
    private void refresh(LivingEntity e) { Vision v = visions.get(e.getUniqueId()); if (v != null) v.left = 16; }

    class E extends BaseAbility {
        E() {
            super("e_malzahar", "Visions maléfiques", Material.FERMENTED_SPIDER_EYE, AbilitySlot.E,
                    new double[]{11, 10, 9, 8, 7}, 7.15, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
        }
        private double total(ChampionStats s) { return Kit.at(getLevel(), 80, 115, 150, 185, 220) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 7.15);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            Fx.link(c, e, Material.MAGENTA_STAINED_GLASS, 0.2, 8);
            Fx.cut(e, Material.PURPLE_STAINED_GLASS, 2);
            infect(c, e, total(s) / 16);
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Infecte une cible : %.0f dégâts magiques en 4 s. Si elle meurt, passe à l'ennemi le plus proche et rend 2%% du mana. Appel du Néant et Poigne du Néant renouvellent la durée.", total(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_malzahar", "Poigne du Néant", Material.WITHER_SKELETON_SKULL, AbilitySlot.R,
                    new double[]{140, 110, 80}, 7.65, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double total(ChampionStats s) { return Kit.at(getLevel(), 125, 200, 275) + 0.80 * s.getFinalAP(); }
        private double zonePct(ChampionStats s) { return Kit.at(getLevel(), 0.10, 0.15, 0.20) + 0.00025 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player e = Kit.aimedChampion(c, 7.65);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            stopGrasp();
            double dmg = total(s) / 10, pct = zonePct(s) / 10;
            Kit.reveal(c, e, 50);
            // Cinq griffes sorties du sol, recourbées sur la cible
            List<Fx.Part> parts = new ArrayList<>();
            for (int k = 0; k < 5; k++) {
                double a = k * Math.PI * 0.4, x = Math.cos(a), z = Math.sin(a);
                parts.add(new Fx.Part(Material.CRYING_OBSIDIAN, x * 1.25, 0.5, z * 1.25, 0.3, 1.1, 0.3, -0.3 * z));
                parts.add(new Fx.Part(Material.PURPLE_CONCRETE, x * 1.1, 1.35, z * 1.1, 0.24, 0.8, 0.24, 0.45 * -z));
                parts.add(new Fx.Part(Material.MAGENTA_STAINED_GLASS, x * 0.8, 1.9, z * 0.8, 0.35, 0.18, 0.35));
            }
            claw = Fx.model(e.getLocation(), 0, 1, 52, parts);
            claw.ride(e, 1, 50);
            grasp = Kit.channel(c, 50, 5, true, i -> {
                if (!Kit.alive(e) || !c.getWorld().equals(e.getWorld()) || c.getLocation().distance(e.getLocation()) > 12.5) { stopGrasp(); return; }
                Kit.stun(e, Math.min(8, 50 - 5 * i)); // finit avec le canal ; neutralisée tant que le rayon tient
                Kit.disarm(c, 6);
                Kit.magic(c, e, dmg);
                refresh(e);
                Fx.link(c, e, Material.MAGENTA_STAINED_GLASS, 0.25, 6);
                Fx.link(c, e, Material.PURPLE_STAINED_GLASS, 0.5, 6);
            }, done -> stopGrasp());
            Kit.zone(c, e.getLocation(), 2.5, 100, 10, Material.PURPLE_STAINED_GLASS, in -> {
                for (var x : in) Kit.magic(c, x, Kit.isChampion(x) ? Kit.maxHp(x) * pct : Math.min(120, Kit.maxHp(x) * pct));
            });
            Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_CHARGE, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Neutralise un champion 2,5 s (canalisé) : %.0f dégâts magiques, et crée sous lui une zone de 5 s : %.0f%% de ses PV max.",
                    total(s), 100 * zonePct(s));
        }
    }
}
