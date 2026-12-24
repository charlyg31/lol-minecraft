package fr.lolmc.champion.impl.top;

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
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Shen, valeurs du wiki LoL. */
public final class Shen extends BaseChampion {

    // Passif Barrière de ki : un sort donne un bouclier (recharge réduite s'il touche un champion)
    private long kiReadyAt = 0;
    private Location blade; // lame spirituelle (null : sur Shen)
    private int bladeAge = 0;
    private boolean bladeFlying = false;
    private Fx.Model bladeModel;
    private final List<Display> chargeMark = new ArrayList<>();

    /** Lame spirituelle plantée pointe en bas. */
    private static final List<Fx.Part> BLADE = List.of(
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0.85, 0, 0.32, 1.7, 0.12), new Fx.Part(Material.IRON_BLOCK, 0, 0.85, 0, 0.14, 1.7, 0.16),
            new Fx.Part(Material.GOLD_BLOCK, 0, 1.75, 0, 0.7, 0.12, 0.2), new Fx.Part(Material.PURPLE_CONCRETE, 0, 2.05, 0, 0.13, 0.5, 0.13),
            new Fx.Part(Material.GOLD_BLOCK, 0, 2.33, 0, 0.2, 0.12, 0.2));

    // Assaut crépusculaire : 3 attaques renforcées
    private int charges = 0;
    private long chargesUntil = 0;
    private boolean strong = false, empowered = false, kiReduced = false;

    public Shen() {
        super("shen", "Shen", ChampionRole.TOP,
                new ChampionStats(610, 64, 0, 34, 32, 0.751, 0, 340, 2.5, 8.5));
        getStats().setGrowthStats(99, 3, 4.2, 2.05, 0.03, 0.75);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.ENERGY, 400, 0, 50, 0);
    }

    @Override public void onAbilityCast(Player c, int slot) {
        long now = System.currentTimeMillis();
        if (now < kiReadyAt) return;
        kiReadyAt = now + 11000;
        Kit.shield(c, c, Kit.byLevel(c, 47, 120) + 0.13 * getStats().getBonusHP(), 50);
        Fx.shield(c, Material.MAGENTA_STAINED_GLASS, 50);
    }

    /** Un sort a touché un champion : la Barrière de ki revient plus vite. */
    private void abilityHitChampion(Player c) { kiReadyAt -= (long) (Kit.byLevel(c, 4, 8) * 1000); }
    private void restoreEnergy(Player c) { Kit.resource(c, Kit.byStep(c, new int[]{7, 13}, 30, 40, 50)); }

    private Location bladeLoc(Player c) {
        return blade != null && blade.getWorld().equals(c.getWorld()) ? blade.clone() : c.getLocation();
    }

    @Override public void onTick(Player c) {
        if (charges > 0 && System.currentTimeMillis() > chargesUntil) endCharges();
        if (blade == null) blade = c.getLocation();
        // Lame plantée au sol : renouvelée avant d'expirer, pour s'effacer seule si Shen quitte
        if (bladeFlying || !Kit.alive(c)) return;
        if (bladeAge++ % 18 == 0 || bladeModel == null || !bladeModel.alive()) placeBlade(c);
    }
    private void placeBlade(Player c) {
        if (bladeModel != null) bladeModel.remove();
        bladeAge = 1;
        bladeModel = Fx.model(bladeLoc(c), 0, 1, 110, BLADE);
    }

    @Override public void onDeath(Player c, Player killer) {
        endCharges(); blade = null; bladeFlying = false;
        if (bladeModel != null) bladeModel.remove();
    }

    private void startCharges(Player c, boolean hitChampion) {
        endCharges();
        charges = 3; chargesUntil = System.currentTimeMillis() + 8000;
        strong = hitChampion; empowered = true; kiReduced = hitChampion;
        chargeMark.addAll(Fx.itemOn(c, strong ? Material.NETHERITE_SWORD : Material.DIAMOND_SWORD, 2.7, 0.7, 160));
        setAutoAttackRange(getAutoAttackRange() + 0.75);
        if (strong) getStats().addBonusAttackSpeed(0.50);
    }
    private void endCharges() {
        charges = 0;
        Fx.clear(chargeMark);
        if (!empowered) return;
        empowered = false;
        setAutoAttackRange(getAutoAttackRange() - 0.75);
        if (strong) getStats().addBonusAttackSpeed(-0.50);
    }

    class AA extends BasicAttackAbility {
        AA() { super("shen", Material.IRON_SWORD, 2.5, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (charges <= 0) return;
            int r = Math.max(1, Kit.rank(c, 1));
            double pct = strong ? Kit.at(r, 0.05, 0.055, 0.06, 0.065, 0.07) + 0.02 * s.getFinalAP() / 100
                    : Kit.at(r, 0.02, 0.025, 0.03, 0.035, 0.04) + 0.015 * s.getFinalAP() / 100;
            double bonus = Kit.byLevel(c, 10, 40) + pct * Kit.maxHp(t);
            if (Kit.isMonster(t)) bonus = Math.min(bonus, Kit.at(r, 120, 140, 160, 180, 200));
            if (--charges == 0) endCharges();
            Kit.magic(c, t, bonus);
            if (Kit.isChampion(t)) {
                restoreEnergy(c);
                if (!kiReduced) { kiReduced = true; abilityHitChampion(c); } // une fois par lancer
            }
            Fx.cut(t, strong ? Material.MAGENTA_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS, 2);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_shen", "Assaut crépusculaire", Material.DIAMOND_SWORD, AbilitySlot.Q,
                    new double[]{8, 7.25, 6.5, 5.75, 5}, 0, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{140, 130, 120, 110, 100};
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location from = bladeLoc(c);
            double dist = Kit.flatDistance(from, c.getLocation());
            double slow = Kit.at(getLevel(), 0.25, 0.30, 0.35, 0.40, 0.45);
            double speed = Math.clamp(dist, 20, 50); // 20 à 50 blocs/s, plus vite de loin
            if (bladeModel != null) bladeModel.remove();
            bladeFlying = true;
            blade = from; // Refuge spirituel lancé pendant le vol part de la lame
            Fx.Model m = Fx.model(from, 0, 1, 72, BLADE);
            Set<LivingEntity> crossed = new HashSet<>();
            boolean[] champion = {false};
            BukkitTask[] task = new BukkitTask[1];
            // La lame revient vers Shen même s'il bouge et ralentit ceux qu'elle traverse
            task[0] = Kit.repeat(0, 1, 70, i -> {
                if (!Kit.alive(c) || !from.getWorld().equals(c.getWorld())) { bladeFlying = false; m.remove(); task[0].cancel(); return; }
                Vector v = c.getLocation().toVector().subtract(from.toVector());
                double left = v.length(), st = speed / 20;
                if (left > 1e-3) from.add(v.clone().multiply(Math.min(1, st / left)));
                m.move(from);
                if (i % 2 == 0) m.pose(Math.toDegrees(Math.atan2(-v.getX(), v.getZ())), left > 1 ? 70 : 0, 1, 2);
                if (i > 0 || left > 1) for (var e : Kit.enemies(c, from, 1.3)) if (crossed.add(e)) {
                    Kit.slow(e, slow, 40);
                    Fx.cut(e, Material.LIGHT_BLUE_STAINED_GLASS, 1);
                    champion[0] |= Kit.isChampion(e);
                }
                if (left > st && i < 69) return;
                task[0].cancel(); m.remove();
                bladeFlying = false;
                blade = c.getLocation();
                placeBlade(c);
                startCharges(c, champion[0]);
                if (champion[0]) abilityHitChampion(c);
                Fx.rise(c, champion[0] ? Material.MAGENTA_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS, 8);
                Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 1.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rappelle la lame spirituelle (ralentit de %.0f%%) : les 3 prochaines attaques infligent en plus "
                            + "10 à 40 + %.1f%% des PV max en dégâts magiques, ou %.1f%% et +50%% de vitesse d'attaque si la lame traverse un champion.",
                    Kit.at(getLevel(), 25, 30, 35, 40, 45), Kit.at(getLevel(), 2, 2.5, 3, 3.5, 4) + 0.015 * s.getFinalAP(),
                    Kit.at(getLevel(), 5, 5.5, 6, 6.5, 7) + 0.02 * s.getFinalAP());
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_shen", "Refuge spirituel", Material.SHIELD, AbilitySlot.W,
                    new double[]{16, 14.5, 13, 11.5, 10}, 0, 0, DamageType.MAGICAL);
            resourceCost = 40;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = bladeLoc(c);
            boolean[] started = {false};
            List<Fx.Part> stones = new ArrayList<>(); // cercle d'attente, retiré dès que la zone s'ouvre
            for (int k = 0; k < 20; k++) stones.add(new Fx.Part(k % 2 == 0 ? Material.PURPLE_CONCRETE : Material.CYAN_STAINED_GLASS,
                    3.5 * Math.cos(k * Math.PI / 10), 0.12, 3.5 * Math.sin(k * Math.PI / 10), 0.3, 0.24, 0.3));
            Fx.Model waiting = Fx.model(at, 0, 1, 42, stones);
            // La zone s'active dès qu'un champion allié y entre, au plus tard après 2 s
            Kit.repeat(0, 2, 21, i -> {
                if (started[0] || i < 20 && Kit.allies(c, at, 3.5, true).isEmpty()) return;
                started[0] = true;
                waiting.remove();
                if (Kit.hasChampion(c)) open(c, at);
            });
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
        }
        private void open(Player c, Location at) {
            Kit.ring(at, 3.5, Material.MAGENTA_STAINED_GLASS, 35);
            Fx.disc(at, 3.5, Material.PURPLE_STAINED_GLASS, 35);
            Fx.sphere(at, 3, Material.LIGHT_BLUE_STAINED_GLASS, 35);
            at.getWorld().playSound(at, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.3f);
            Set<ChampionStats> covered = new HashSet<>();
            Kit.repeat(0, 1, 36, i -> {
                Set<ChampionStats> now = new HashSet<>();
                if (i < 35) for (Player a : Kit.allies(c, at, 3.5, true)) now.add(Kit.stats(a));
                for (var st : now) if (!covered.contains(st)) st.addAAPercentReduction(1);
                for (var st : covered) if (!now.contains(st)) st.addAAPercentReduction(-1);
                covered.clear(); covered.addAll(now);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Zone autour de la lame spirituelle : pendant 1,75 s, les attaques de base (sauf tourelles) contre Shen et ses alliés à l'intérieur sont bloquées.";
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_shen", "Rush des ombres", Material.ENDER_PEARL, AbilitySlot.E,
                    new double[]{18, 16, 14, 12, 10}, 6, 0, DamageType.PHYSICAL);
            resourceCost = 150;
            previewLine(6, 1.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 85, 110, 135, 160) + 0.11 * s.getBonusHP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            double dist = Math.clamp(Kit.flatDistance(c.getLocation(), Kit.ground(c, 6)), 3, 6);
            boolean[] energy = {false}, champion = {false};
            Kit.dashThrough(c, Kit.facing(c), dist, 8 + s.getFinalMovementSpeed() / 100, 0.75, e -> {
                if (!Kit.isChampion(e) && !Kit.isMonster(e)) return false;
                Kit.phys(c, e, dmg);
                Kit.taunt(e, c, 30);
                Fx.cut(e, Material.PURPLE_STAINED_GLASS, 2);
                Fx.link(c, e, Material.MAGENTA_STAINED_GLASS, 0.1, 30); // provoqué
                if (!energy[0]) { energy[0] = true; restoreEnergy(c); } // une fois par ruée
                if (Kit.isChampion(e) && !champion[0]) { champion[0] = true; abilityHitChampion(c); }
                return false;
            }, null);
            Fx.trail(c, Material.PURPLE_STAINED_GLASS, 14);
            Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée : %.0f dégâts physiques aux champions et monstres traversés, provoqués 1,5 s. Rend de l'énergie.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_shen", "Soutien indéfectible", Material.TOTEM_OF_UNDYING, AbilitySlot.R,
                    new double[]{200, 180, 160}, 0, 0, DamageType.MAGICAL);
        }
        private double min(ChampionStats s) { return Kit.at(getLevel(), 120, 220, 320) + 1.35 * s.getFinalAP() + 0.15 * s.getBonusHP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAlly(c, 1e6);
            // Personne dans le viseur : l'allié le plus blessé de la partie
            if (ally == null) for (Player p : Kit.allies(c, c.getLocation(), 1e6, false))
                if (ally == null || Kit.hpRatio(p) < Kit.hpRatio(ally)) ally = p;
            if (ally == null) { cancelCast(); Kit.msg(c, "Aucun allié à protéger", NamedTextColor.GRAY); return; }
            Player target = ally;
            Kit.shield(c, target, min(s) * (1 + Math.min(0.60, 1 - Kit.hpRatio(target))), 100);
            Kit.msg(target, "🛡 Shen arrive !", NamedTextColor.AQUA);
            Kit.msg(c, "🛡 Tu rejoins " + target.getName(), NamedTextColor.AQUA);
            Fx.shield(target, Material.PURPLE_STAINED_GLASS, 100);
            // Lames spirituelles géantes : l'une veille sur l'allié, l'autre s'enfonce avec Shen
            Fx.Model above = Fx.model(target.getLocation(), 0, 0.1, 75, BLADE), mine = Fx.model(c.getLocation(), 0, 0.1, 75, BLADE);
            boolean[] over = {false};
            Kit.repeat(0, 1, 62, i -> {
                if (over[0] || i == 61 || !Kit.alive(target) || fr.lolmc.champion.kit.Stealth.is(target)) above.remove();
                if (over[0] || i == 61 || !Kit.alive(c)) mine.remove();
                above.move(target.getLocation().add(0, i < 50 ? 3.2 : 3.2 - 0.3 * (i - 50), 0));
                mine.move(c.getLocation().add(0, 2.6, 0));
                if (i % 2 == 1) { above.pose(i * 9, 0, 1.4, 2); mine.pose(-i * 9, 0, 0.8, 2); }
            });
            BukkitTask[] task = new BukkitTask[1];
            task[0] = Kit.channel(c, 60, 10, true, i -> {
                if (!Kit.alive(target)) { over[0] = true; task[0].cancel(); return; } // cible morte : canalisation annulée
                Kit.ring(c.getLocation(), 1.2, Material.MAGENTA_STAINED_GLASS, 12);
                if (!fr.lolmc.champion.kit.Stealth.is(target)) Kit.ring(target.getLocation(), 1.5, Material.MAGENTA_STAINED_GLASS, 12);
            }, done -> {
                over[0] = true;
                if (!done || !Kit.alive(target) || !target.getWorld().equals(c.getWorld())) return;
                Player foe = null; double best = 15;
                for (Player p : Kit.enemyChampions(c, target.getLocation(), 15)) {
                    double d = p.getLocation().distance(target.getLocation());
                    if (Kit.alive(p) && d < best) { best = d; foe = p; }
                }
                var dir = foe != null ? Kit.toward(target.getLocation(), foe.getLocation()) : Kit.facing(target);
                Location side = target.getLocation().add(dir.multiply(1.5));
                if (!Kit.blinkTo(c, side)) Kit.blinkTo(c, target.getLocation());
                blade = c.getLocation();
                placeBlade(c);
                Fx.pillar(blade, 1.6, 7, Material.MAGENTA_STAINED_GLASS, 14);
                Fx.explode(blade, 2, Material.PURPLE_STAINED_GLASS, Material.LIGHT_BLUE_STAINED_GLASS);
                Kit.sound(c, Sound.ENTITY_PLAYER_TELEPORT, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Protège un allié n'importe où (bouclier de %.0f à %.0f selon ses PV manquants, 5 s), puis Shen le rejoint après 3 s de canalisation.",
                    min(s), min(s) * 1.6);
        }
    }
}
