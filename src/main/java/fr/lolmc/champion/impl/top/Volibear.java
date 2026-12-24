package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.game.GameStructure;
import fr.lolmc.game.StructureTargeting;
import fr.lolmc.game.TurretManager;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Volibear, valeurs du wiki LoL. */
public final class Volibear extends BaseChampion {

    // Tempête impitoyable
    private int stacks = 0;
    private long stacksUntil = 0;
    private double asApplied = 0;
    private long qUntil = 0;                       // Coup fulgurant prêt
    private final Stacks wounds = new Stacks(1, 8000); // Folie mutilatrice
    private double rHP = 0;                        // Tempête incarnée : PV bonus en cours
    private int rSerial = 0;
    private List<Display> pounce = new ArrayList<>();                   // Coup fulgurant prêt
    private final Map<UUID, List<Display>> woundMarks = new HashMap<>();
    private Fx.Model storm;                                             // cristaux de foudre dans le dos (R)
    private long clawsShownAt = 0;

    private static final List<Part> UPPER_JAW = List.of(
            new Part(Material.WHITE_CONCRETE, 0, 0.4, 0.8, 1.5, 0.45, 1.8), new Part(Material.BLACK_CONCRETE, 0, 0.5, 1.75, 0.4, 0.25, 0.15),
            new Part(Material.LIGHT_BLUE_CONCRETE, 0.45, 0.7, 0.9, 0.22, 0.14, 0.3), new Part(Material.LIGHT_BLUE_CONCRETE, -0.45, 0.7, 0.9, 0.22, 0.14, 0.3),
            new Part(Material.BONE_BLOCK, 0.55, 0.05, 1.5, 0.2, 0.4, 0.2), new Part(Material.BONE_BLOCK, 0.2, 0.08, 1.6, 0.16, 0.3, 0.16),
            new Part(Material.BONE_BLOCK, -0.2, 0.08, 1.6, 0.16, 0.3, 0.16), new Part(Material.BONE_BLOCK, -0.55, 0.05, 1.5, 0.2, 0.4, 0.2));
    private static final List<Part> LOWER_JAW = List.of(
            new Part(Material.WHITE_CONCRETE, 0, -0.45, 0.8, 1.3, 0.3, 1.6), new Part(Material.RED_CONCRETE, 0, -0.28, 0.8, 0.9, 0.08, 1.4),
            new Part(Material.BONE_BLOCK, 0.4, -0.15, 1.4, 0.18, 0.35, 0.18), new Part(Material.BONE_BLOCK, -0.4, -0.15, 1.4, 0.18, 0.35, 0.18));
    private static final List<Part> SPIKES = List.of(
            new Part(Material.BLUE_ICE, 0, 2.2, -0.35, 0.2, 0.9, 0.2, -0.5), new Part(Material.BLUE_ICE, 0.4, 1.9, -0.4, 0.2, 0.9, 0.2, -0.7),
            new Part(Material.BLUE_ICE, -0.4, 1.9, -0.4, 0.2, 0.9, 0.2, -0.7), new Part(Material.BLUE_ICE, 0, 1.4, -0.55, 0.2, 0.9, 0.2, -1),
            new Part(Material.SEA_LANTERN, 0.6, 1.5, -0.2, 0.25, 0.25, 0.25), new Part(Material.SEA_LANTERN, -0.6, 1.5, -0.2, 0.25, 0.25, 0.25),
            new Part(Material.LIGHT_BLUE_STAINED_GLASS, 0.75, 0.8, 0.3, 0.3, 0.3, 0.7), new Part(Material.LIGHT_BLUE_STAINED_GLASS, -0.75, 0.8, 0.3, 0.3, 0.3, 0.7));
    /** Orientation Minecraft (degrés) d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Mâchoires d'ours qui claquent sur la cible. */
    private static void bite(LivingEntity t, Vector dir) {
        Location at = t.getLocation().add(0, 1.1, 0).subtract(dir.clone().multiply(1));
        double yaw = yaw(dir);
        Fx.Model up = Fx.model(at, yaw, 0.9, 13, UPPER_JAW), down = Fx.model(at, yaw, 0.9, 13, LOWER_JAW);
        up.pose(yaw, -45, 0.9, 1); down.pose(yaw, 45, 0.9, 1);
        Kit.later(3, () -> { up.pose(yaw, 5, 0.9, 2); down.pose(yaw, -5, 0.9, 2); });
    }

    public Volibear() {
        super("volibear", "Volibear", ChampionRole.TOP,
                new ChampionStats(650, 65, 0, 35, 32, 0.625, 0, 340, 1.5, 9));
        getStats().setGrowthStats(104, 3.5, 5.2, 2.05, 0.02, 0.75);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 350, 70, 6.25, 0.5);
    }

    private void addStack() {
        stacks = System.currentTimeMillis() < stacksUntil ? Math.min(5, stacks + 1) : 1;
        stacksUntil = System.currentTimeMillis() + 6000;
        updateSpeed();
    }
    private void updateSpeed() {
        if (System.currentTimeMillis() >= stacksUntil) stacks = 0;
        double want = stacks * (0.05 + 0.04 * getStats().getFinalAP() / 100);
        getStats().addBonusAttackSpeed(want - asApplied);
        asApplied = want;
    }

    @Override public void onTick(Player self) {
        updateSpeed();
        if (stacks == 5 && System.currentTimeMillis() - clawsShownAt >= 950 && Kit.alive(self) && !Stealth.is(self)) { // griffes chargées
            clawsShownAt = System.currentTimeMillis();
            Fx.orbit(self, Material.LIGHT_BLUE_STAINED_GLASS, 2, 0.9, 20);
        }
        if (storm != null && Stealth.is(self)) { storm.remove(); storm = null; }
        boolean q = System.currentTimeMillis() < qUntil;
        setAutoAttackRange(2.8 + (q ? 0.25 : 0) + (rHP > 0 ? 0.5 : 0));
        if (!q) { Fx.clear(pounce); return; }
        if (Kit.immobilized(self)) { // immobilisé : effet perdu, sort de nouveau prêt
            qUntil = 0;
            Fx.clear(pounce);
            EmpoweredAttack.clear(self.getUniqueId());
            getAbility(1).resetCooldown(self);
            return;
        }
        double pct = Kit.at(getLevelSystem().getAbilityRank(1), 0.12, 0.155, 0.19, 0.225, 0.26);
        for (Player p : Kit.enemyChampions(self, self.getLocation(), 20))
            if (self.canSee(p) && Kit.toward(self.getLocation(), p.getLocation()).dot(Kit.facing(self)) > 0.5) { pct *= 2; break; }
        Kit.speed(self, pct, 5);
    }

    private static NamespacedKey sizeKey() { return new NamespacedKey(LolPlugin.getInstance(), "volibear_r"); }
    private void endR(Player c) {
        rSerial++;
        if (storm != null) { storm.remove(); storm = null; }
        if (rHP <= 0) return;
        getStats().addBonusHP(-rHP);
        rHP = 0;
        var size = c.getAttribute(Attribute.SCALE);
        if (size != null) size.removeModifier(sizeKey());
    }
    @Override public void onDeath(Player self, Player killer) { endR(self); Fx.clear(pounce); qUntil = 0; stacks = 0; updateSpeed(); }

    class AA extends BasicAttackAbility {
        AA() { super("volibear", Material.LIGHTNING_ROD, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            addStack();
            if (stacks < 5) return;
            double claw = Kit.byLevel(c, 11, 60) + 0.20 * s.getBonusAD() + 0.45 * s.getFinalAP();
            Set<UUID> hit = new HashSet<>();
            LivingEntity from = t;
            hit.add(t.getUniqueId());
            Location at = t.getLocation();
            Kit.magic(c, t, claw);
            for (int i = 0; i < 4; i++) { // rebondit sur 4 autres ennemis
                LivingEntity next = null;
                double best = 4.5;
                for (LivingEntity e : Kit.enemies(c, at, 4.5)) {
                    double d = e.getLocation().distance(at);
                    if (!hit.contains(e.getUniqueId()) && d <= best) { best = d; next = e; }
                }
                if (next == null) break;
                hit.add(next.getUniqueId());
                at = next.getLocation();
                Fx.link(from, next, Material.LIGHT_BLUE_STAINED_GLASS, 0.18, 7);
                Fx.cut(next, Material.SEA_LANTERN, 1);
                from = next;
                Kit.magic(c, next, claw);
            }
            Fx.cut(t, Material.SEA_LANTERN, 3);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_volibear", "Coup fulgurant", Material.RABBIT_FOOT, AbilitySlot.Q,
                    new double[]{12, 11.5, 11, 10.5, 10}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 50;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 10, 20, 30, 40, 50) + 1.60 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            qUntil = System.currentTimeMillis() + 4000;
            Fx.clear(pounce);
            pounce = Fx.itemOn(c, Material.LIGHTNING_ROD, 2.7, 0.8, 80);
            Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, 20);
            EmpoweredAttack.arm(c, 4000, (a, e, normal) -> {
                qUntil = 0;
                Fx.clear(pounce);
                Kit.phys(a, e, dmg(s));
                Kit.stun(e, 20);
                Fx.bolt(e.getLocation(), Material.LIGHT_BLUE_STAINED_GLASS);
                Fx.cut(e, Material.WHITE_CONCRETE, 2);
                Kit.sound(a, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.7f, 1.2f);
                return false;
            });
            Kit.sound(c, Sound.ENTITY_POLAR_BEAR_WARNING, 1f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("4 s : vitesse accrue, doublée face à un champion ennemi. La prochaine attaque inflige %.0f dégâts physiques bonus et étourdit 1 s.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_volibear", "Folie mutilatrice", Material.BONE, AbilitySlot.W,
                    new double[]{5, 5, 5, 5, 5}, 3.9, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{20, 25, 30, 35, 40};
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 5, 30, 55, 80, 105) + 1.10 * s.getFinalAD() + 0.06 * s.getBonusHP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, rHP > 0 ? 4.15 : 3.9);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible", NamedTextColor.GRAY); return; }
            boolean wounded = wounds.get(e) > 0;
            Kit.phys(c, e, wounded ? dmg(s) * (1.5 + 0.25 * s.getBonusAD() / 100) : dmg(s));
            if (wounded) {
                double heal = Kit.at(getLevel(), 20, 35, 50, 65, 80) + Kit.at(getLevel(), 0.08, 0.11, 0.14, 0.17, 0.20) * Kit.missingHp(c);
                Kit.heal(c, c, Kit.isMinion(e) ? heal / 2 : heal);
                bite(e, Kit.toward(c.getLocation(), e.getLocation()));
                Fx.rise(c, Material.RED_STAINED_GLASS, 8);
            } else Fx.cut(e, Material.WHITE_CONCRETE, 4);
            List<Display> old = woundMarks.remove(e.getUniqueId());
            if (old != null) Fx.clear(old);
            if (Kit.alive(e)) woundMarks.put(e.getUniqueId(), Fx.itemOn(e, Material.REDSTONE, 2.6, 0.6, 160)); // blessure
            wounds.add(e);
            if (Kit.alive(e)) Kit.onHitEffects(c, e); else addStack();
            Kit.sound(c, Sound.ENTITY_POLAR_BEAR_WARNING, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Mord une cible : %.0f dégâts physiques, effets à l'impact et blessure de 8 s. Sur une cible déjà blessée : au moins 50%% de dégâts en plus et soin de %.0f + %.0f%% des PV manquants.",
                    dmg(s), Kit.at(getLevel(), 20, 35, 50, 65, 80), Kit.at(getLevel(), 8, 11, 14, 17, 20));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_volibear", "Foudroiement", Material.TRIDENT, AbilitySlot.E,
                    new double[]{16, 16, 16, 16, 16}, 12, 3.25, DamageType.MAGICAL);
            resourceCost = 50;
            previewCircle(12, 3.25);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 110, 140, 170, 200) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), pct = Kit.at(getLevel(), 0.11, 0.12, 0.13, 0.14, 0.15);
            double cap = Kit.at(getLevel(), 150, 265, 380, 495, 610) + 0.70 * s.getFinalAP();
            Location at = Kit.ground(c, 12);
            Kit.blast(c, at, 3.25, 40, Material.LIGHT_BLUE_STAINED_GLASS, hit -> {
                at.getWorld().strikeLightningEffect(at);
                Fx.pillar(at, 1.2, 11, Material.LIGHT_BLUE_STAINED_GLASS, 14);
                Fx.bolt(at, Material.SEA_LANTERN);
                for (LivingEntity e : hit) {
                    double v = dmg + pct * Kit.maxHp(e);
                    Kit.magic(c, e, Kit.isChampion(e) ? v : Math.min(v, cap));
                    Kit.slow(e, 0.40, 40);
                    addStack();
                }
                if (Kit.alive(c) && c.getWorld().equals(at.getWorld()) && Kit.flatDistance(c.getLocation(), at) <= 3.55) {
                    Fx.shield(c, Material.LIGHT_BLUE_STAINED_GLASS, 60);
                    Kit.shield(c, c, 0.14 * s.getFinalMaxHP() + 0.75 * s.getFinalAP(), 60);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Éclair après 2 s : %.0f + %.0f%% des PV max en dégâts magiques et ralentissement de 40%% (2 s). Volibear gagne un bouclier de %.0f s'il est dans la zone.",
                    dmg(s), Kit.at(getLevel(), 11, 12, 13, 14, 15), 0.14 * s.getFinalMaxHP() + 0.75 * s.getFinalAP());
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_volibear", "Tempête incarnée", Material.HEAVY_CORE, AbilitySlot.R,
                    new double[]{160, 135, 110}, 7, 5, DamageType.PHYSICAL);
            resourceCost = 100;
            previewCircle(7, 3);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 300, 500, 700) + 2.50 * s.getBonusAD() + 1.25 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endR(c);
            int id = rSerial;
            double dmg = dmg(s);
            Location at = Kit.ground(c, 7);
            rHP = Kit.at(getLevel(), 175, 350, 525);
            s.addBonusHP(rHP);
            var size = c.getAttribute(Attribute.SCALE);
            if (size != null) {
                size.removeModifier(sizeKey());
                size.addTransientModifier(new AttributeModifier(sizeKey(), 0.35, AttributeModifier.Operation.ADD_SCALAR));
            }
            Kit.later(240, () -> { if (rSerial == id) endR(c); });
            Kit.ring(at, 3, Material.LIGHT_BLUE_STAINED_GLASS, 20);
            Fx.disc(at, 3, Material.LIGHT_BLUE_STAINED_GLASS, 20);
            Fx.trail(c, Material.BLUE_STAINED_GLASS, 20);
            Kit.ring(at, 5, Material.BLUE_STAINED_GLASS, 20);
            Kit.dash(c, at, Math.max(1, Kit.flatDistance(c.getLocation(), at)), null); // toujours 1 s
            Kit.ccImmune(c, 20); // inarrêtable en l'air
            Kit.sound(c, Sound.ENTITY_POLAR_BEAR_WARNING, 1f, 0.5f);
            Kit.later(20, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(at.getWorld())) return;
                if (Kit.flatDistance(c.getLocation(), at) > 1) Kit.blinkTo(c, at); // par-dessus les murs
                for (LivingEntity e : Kit.enemies(c, at, 5)) {
                    Kit.slowDecaying(e, 0.50, 20);
                    if (Kit.flatDistance(e.getLocation(), at) <= 3.5) { Kit.phys(c, e, dmg); addStack(); }
                }
                Fx.wave(at, 5, Material.LIGHT_BLUE_STAINED_GLASS, 10);
                Fx.scatter(at, 3, Material.BLUE_ICE, 12);
                for (int i = 0; i < 4; i++) {
                    Vector v = new Vector(1, 0, 0).rotateAroundY(Math.PI * (0.25 + 0.5 * i));
                    Fx.crack(at, v, 4, Material.SEA_LANTERN, 12);
                    if (i % 2 == 0) Fx.bolt(at.clone().add(v.multiply(2.5)), Material.LIGHT_BLUE_STAINED_GLASS);
                }
                if (rSerial == id) {
                    storm = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1.35, 221, SPIKES);
                    storm.ride(c, 1.35, 220);
                }
                at.getWorld().strikeLightningEffect(at);
                hitTurrets(c, s, at, dmg);
            });
        }
        /** Les tourelles ennemies de la zone subissent les mêmes dégâts. */
        private void hitTurrets(Player c, ChampionStats s, Location at, double dmg) {
            var maps = InstanceHelper.mapManager(c);
            var turrets = InstanceHelper.turretManager(c);
            var team = LolPlugin.getInstance().getTeamManager().getTeam(c);
            if (maps == null || turrets == null || team == null) return;
            for (GameStructure g : new ArrayList<>(maps.getStructures())) {
                if (g.getType() != GameStructure.Type.TURRET || g.isDestroyed() || g.getTeam() == team
                        || !g.getCenter().getWorld().equals(at.getWorld())
                        || StructureTargeting.edgeDistance(maps, g, at) > 5 || maps.isInvulnerable(g)) continue;
                double v = s.calcPhysicalDamageVs(dmg, turrets.getArmor(g));
                if (turrets.hasReinforcedArmor(g, team)) v *= TurretManager.REINFORCED_ARMOR_MULT;
                double before = g.getCurrentHP();
                boolean phase = g.takeDamage(v);
                turrets.onTurretDamaged(g, before, team);
                if (phase) maps.updateStructurePhase(g);
                var listener = LolPlugin.getInstance().getStructureDamageListener();
                if (g.isDestroyed() && listener != null) listener.onStructureDestroyedBy(g, c);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bond : %.0f dégâts physiques au centre et ralentissement, tourelles comprises. 12 s : +%.0f PV et portée d'attaque accrue.",
                    dmg(s), Kit.at(getLevel(), 175, 350, 525));
        }
    }
}
