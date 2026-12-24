package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Rengar, valeurs du wiki LoL. */
public final class Rengar extends BaseChampion {

    // Férocité : 4 cumuls, le prochain sort de base est alors renforcé
    private boolean leapFerocity = false;
    private long lastCombat = 0;
    // Bond depuis un buisson ou pendant la traque
    private long lastBrush = 0, leapUntil = 0;
    // Collier : un trophée par champion différent éliminé
    private final Set<UUID> trophies = new HashSet<>();
    private double trophyAD = 0;
    // Vitesse d'attaque d'Esprit sauvage
    private double speedBonus = 0;
    private int speedHits = 0;
    private long speedUntil = 0;
    // PV gris : dégâts subis dans la dernière 1,5 s
    private record Wound(long at, double amount) {}
    private final Deque<Wound> wounds = new ArrayDeque<>();
    // Traque
    private long huntStart = 0, huntUntil = 0;
    private UUID quarry;
    // Visuels : griffes prêtes, marque de la proie
    private List<Display> claws, preyMark;
    private UUID preyMarked;

    public Rengar() {
        super("rengar", "Rengar", ChampionRole.JUNGLE,
                new ChampionStats(590, 68, 0, 34, 32, 0.667, 0, 345, 1.25, 6));
        getStats().setGrowthStats(104, 3, 4.2, 2.05, 0.03, 0.5);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.FURY, 4, 0, 0, 0);
    }

    private double byLvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }
    private boolean ferocious() { return getResourceSystem() != null && getResourceSystem().getCurrent() >= 4; }
    private void gain(Player c) {
        Kit.resource(c, 1);
        if (!ferocious()) return;
        Kit.msg(c, "🦁 Férocité : prochain sort renforcé !", NamedTextColor.GOLD);
        if (!Stealth.is(c)) Fx.rise(c, Material.ORANGE_STAINED_GLASS, 8);
    }
    private void clearClaws() { if (claws != null) { Fx.clear(claws); claws = null; } }
    private void clearPrey() { if (preyMark != null) { Fx.clear(preyMark); preyMark = null; } preyMarked = null; }
    /** Modèle qui accompagne un projectile à la même vitesse, jusqu'à ce que {@code over[0]} soit vrai. */
    private static void fly(Fx.Model m, Location from, Vector dir, double range, double speed, double scale, double spin, boolean[] over) {
        Vector d = dir.clone().normalize();
        double yaw = Math.toDegrees(Math.atan2(-d.getX(), d.getZ())), pitch = -Math.toDegrees(Math.asin(d.getY()));
        m.pose(yaw, pitch, scale, 0);
        Kit.repeat(0, 1, (int) Math.ceil(range / speed * 20) + 3, i -> {
            if (over[0] || !m.alive()) { m.remove(); return; }
            m.move(from.clone().add(d.clone().multiply(Math.min(range, speed / 20 * (i + 1)))));
            if (spin != 0) m.pose(yaw + spin * (i + 1), pitch, scale, 1);
        });
    }
    /** Consomme la férocité pleine ; vrai si le sort est renforcé. */
    private boolean spend(Player c) {
        if (!ferocious()) return false;
        getResourceSystem().setCurrent(0);
        leapFerocity = false;
        Kit.speed(c, Kit.byStep(c, new int[]{7, 13}, 0.30, 0.40, 0.50), 30);
        return true;
    }
    private void setSpeed(double v) { getStats().addBonusAttackSpeed(v - speedBonus); speedBonus = v; }
    private boolean hunting() { return System.currentTimeMillis() < huntUntil; }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (now - lastCombat > 10000 && getResourceSystem().getCurrent() > 0) { getResourceSystem().setCurrent(0); leapFerocity = false; }
        if (speedBonus != 0 && now > speedUntil) setSpeed(0);
        wounds.removeIf(w -> now - w.at() > 1500);
        // Trophées : 1, 4, 9, 16 puis 25 % d'AD bonus
        double own = getStats().getBonusAD() - trophyAD, want = trophies.size() * trophies.size() / 100.0 * Math.max(0, own);
        if (Math.abs(want - trophyAD) > 0.01) { getStats().addBonusAD(want - trophyAD); trophyAD = want; }
        setAutoAttackRange(EmpoweredAttack.isArmed(self.getUniqueId()) ? 2.8 : 2.55);
        if (hunting()) hunt(self, now); else clearPrey();
        var bush = LolPlugin.getInstance().getBushManager();
        if (bush != null && bush.isInBush(self)) lastBrush = now;
        if (now - lastBrush < 350 || hunting() && now - huntStart > 2000) tryLeap(self, now);
    }

    private void hunt(Player self, long now) {
        Kit.speed(self, Kit.at(Kit.rank(self, 4), 0.40, 0.50, 0.60), 5);
        if (now - huntStart > 2000) Stealth.camouflage(self, 8, 7.1);
        Player near = null;
        double best = Kit.at(Kit.rank(self, 4), 25, 30, 35);
        for (Player p : Kit.enemyChampions(self, self.getLocation(), best)) {
            double d = p.getLocation().distance(self.getLocation());
            if (Kit.alive(p) && d <= best) { best = d; near = p; }
        }
        quarry = near == null ? null : near.getUniqueId();
        if (near == null || best >= 16) clearPrey();
        if (near == null) return;
        Kit.reveal(self, near, 8);
        if (best >= 16) return;
        Kit.msg(near, "🦁 Rengar te traque !", NamedTextColor.RED);
        // Marque au-dessus de la proie, dès qu'elle est prévenue
        if (near.getUniqueId().equals(preyMarked) && !preyMark.isEmpty() && preyMark.getFirst().isValid()) return;
        clearPrey();
        preyMarked = near.getUniqueId();
        preyMark = Fx.itemOn(near, Material.REDSTONE, 2.8, 0.8, 400);
    }

    /** Bondit sur la cible verrouillée quand l'attaque est prête ; l'attaque part à l'arrivée. */
    private void tryLeap(Player self, long now) {
        var aa = LolPlugin.getInstance().getAutoAttackManager();
        if (now < leapUntil || !aa.canAutoAttack(self) || Kit.immobilized(self)) return;
        for (var e : Kit.enemies(self, self.getLocation(), 8.05)) {
            if (!aa.isLockedOn(self, e) || !self.canSee(e) || e.getLocation().distance(self.getLocation()) < 2.6) continue;
            leapUntil = now + 1500;
            Kit.dashTo(self, e, 14.5, null);
            if (!Stealth.is(self)) Fx.trail(self, Material.ORANGE_STAINED_GLASS, 10);
            Kit.sound(self, Sound.ENTITY_CAT_HISS, 0.8f, 0.6f);
            return;
        }
    }

    @Override public void onDamageDealt(Player self, LivingEntity t, double dealt, boolean ability) { lastCombat = System.currentTimeMillis(); }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        lastCombat = System.currentTimeMillis();
        wounds.add(new Wound(lastCombat, attacker == null ? taken : taken * 0.5)); // 100 % contre les monstres
    }
    @Override public void onAbilityCast(Player self, int slot) {
        lastCombat = System.currentTimeMillis();
        if (slot == 2 || slot == 3) huntUntil = 0;
    }
    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (trophies.size() < 5 && trophies.add(victim.getUniqueId()))
            Kit.msg(self, "🦷 Trophée " + trophies.size() + "/5", NamedTextColor.GOLD);
    }
    @Override public void onDeath(Player self, Player killer) {
        setSpeed(0); huntUntil = 0; clearClaws(); clearPrey(); wounds.clear(); leapFerocity = false; getResourceSystem().setCurrent(0);
    }

    class AA extends BasicAttackAbility {
        AA() { super("rengar", Material.BONE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            boolean leap = System.currentTimeMillis() < leapUntil;
            leapUntil = 0;
            if (leap) Fx.cut(t, Material.WHITE_STAINED_GLASS, 3);
            if (leap && !leapFerocity) { leapFerocity = true; gain(c); }
            if (hunting()) {
                if (leap || t.getUniqueId().equals(quarry)) {
                    Kit.phys(c, t, s.getFinalAD());
                    if (t instanceof Player p && Kit.hasChampion(p)) {
                        double v = Kit.at(Kit.rank(c, 4), 15, 20, 25);
                        ChampionStats ts = Kit.stats(p);
                        Kit.buff(80, () -> ts.addBonusArmor(-v), () -> ts.addBonusArmor(v));
                    }
                    Fx.cut(t, Material.RED_CONCRETE, 5); // coup de grâce de la traque
                    Fx.explode(t.getLocation(), 1.6, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
                }
                huntUntil = 0;
            }
            if (speedBonus != 0 && --speedHits <= 0) setSpeed(0);
        }
    }

    /** Sort de base : disponible pendant sa recharge quand la férocité est pleine. */
    abstract class FerocitySpell extends BaseAbility {
        FerocitySpell(String id, String name, Material icon, AbilitySlot slot, double[] cd, double range, double radius, DamageType type) {
            super(id, name, icon, slot, cd, range, radius, type);
        }
        @Override public boolean isOnCooldown(Player p) { return !ferocious() && super.isOnCooldown(p); }
        @Override public double getRemainingCooldown(Player p) { return ferocious() ? 0 : super.getRemainingCooldown(p); }
        /** Vrai si renforcé : la recharge normale n'est alors pas touchée. */
        protected boolean empower(Player c) {
            boolean strong = spend(c);
            if (strong) deferCooldown();
            return strong;
        }
    }

    class Q extends FerocitySpell {
        Q() {
            super("q_rengar", "Esprit sauvage", Material.IRON_SWORD, AbilitySlot.Q,
                    new double[]{6, 5.5, 5, 4.5, 4}, 0, 0, DamageType.PHYSICAL);
        }
        private double normal(ChampionStats s) { return Kit.at(getLevel(), 20, 55, 90, 125, 160) + 0.05 * s.getFinalAD(); }
        private double strong(ChampionStats s) { return byLvl(35, 240) + 0.20 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean strong = empower(c);
            double bonus = strong ? strong(s) : normal(s);
            setSpeed(strong ? byLvl(0.50, 1.01) : 0.40);
            speedHits = strong ? Integer.MAX_VALUE : 2;
            speedUntil = System.currentTimeMillis() + (strong ? 5000 : 3000);
            clearClaws();
            claws = Fx.itemOn(c, Material.IRON_SWORD, 2.7, strong ? 1.0 : 0.7, 60);
            Fx.rise(c, strong ? Material.RED_STAINED_GLASS : Material.ORANGE_STAINED_GLASS, strong ? 12 : 6);
            EmpoweredAttack.arm(c, 3000, (a, e, dmg) -> {
                clearClaws();
                Kit.phys(a, e, bonus);
                Fx.slash(a, 2.6, 120, strong ? Material.RED_STAINED_GLASS : Material.ORANGE_STAINED_GLASS);
                Fx.cut(e, strong ? Material.RED_CONCRETE : Material.ORANGE_CONCRETE, strong ? 5 : 3);
                if (!strong) gain(a);
                return false;
            });
            Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 0.7f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque : +%.0f dégâts physiques ; +40%% de vitesse d'attaque sur 2 attaques. Férocité : +%.0f dégâts et +%.0f%% pendant 5 s.",
                    normal(s), strong(s), 100 * byLvl(0.50, 1.01));
        }
    }

    class W extends FerocitySpell {
        W() {
            super("w_rengar", "Rugissement", Material.GOAT_HORN, AbilitySlot.W,
                    new double[]{16, 14.5, 13, 11.5, 10}, 0, 4.5, DamageType.MAGICAL);
        }
        private double normal(ChampionStats s) { return Kit.at(getLevel(), 50, 80, 110, 140, 170) + 0.80 * s.getFinalAP(); }
        private double strong(ChampionStats s) { return byLvl(50, 220) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean strong = empower(c);
            double dmg = strong ? strong(s) : normal(s), grey = 0;
            for (var e : Kit.enemies(c, c.getLocation(), 4.5)) Kit.magic(c, e, dmg + (Kit.isMonster(e) ? byLvl(65, 130) : 0));
            long now = System.currentTimeMillis();
            for (Wound w : wounds) if (now - w.at() <= 1500) grey += w.amount();
            wounds.clear();
            Kit.heal(c, c, grey);
            if (strong) Kit.cleanse(c); else gain(c);
            // Rugissement : deux ondes au rayon de la zone, rouge et or s'il est renforcé
            Location at = c.getLocation();
            Fx.wave(at, 4.5, strong ? Material.RED_STAINED_GLASS : Material.ORANGE_STAINED_GLASS, 10);
            Kit.later(4, () -> Fx.wave(at, 4.5, strong ? Material.YELLOW_STAINED_GLASS : Material.WHITE_STAINED_GLASS, 10));
            if (grey > 0 || strong) Fx.rise(c, Material.LIME_STAINED_GLASS, 8);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 0.8f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts magiques autour de lui et rend 50%% des dégâts subis depuis 1,5 s (100%% contre les monstres). Férocité : %.0f dégâts et retire les contrôles.",
                    normal(s), strong(s));
        }
    }

    class E extends FerocitySpell {
        E() {
            super("e_rengar", "Bolas", Material.LEAD, AbilitySlot.E,
                    new double[]{10, 10, 10, 10, 10}, 10, 0, DamageType.PHYSICAL);
            previewLine(10, 1.4);
        }
        private double normal(ChampionStats s) { return Kit.at(getLevel(), 55, 100, 145, 190, 235) + 0.80 * s.getBonusAD(); }
        private double strong(ChampionStats s) { return byLvl(50, 305) + 0.80 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean strong = empower(c);
            double dmg = strong ? strong(s) : normal(s), slow = Kit.at(getLevel(), 0.30, 0.45, 0.60, 0.75, 0.90);
            if (!strong) gain(c);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getEyeLocation();
                Vector dir = from.getDirection();
                boolean[] over = {false};
                // Bolas : trois boulets reliés, qui tournoient
                Material ball = strong ? Material.RED_CONCRETE : Material.POLISHED_ANDESITE;
                fly(Fx.model(from, 0, 1, 24, List.of(new Fx.Part(ball, 0, 0, 0.6, 0.36, 0.36, 0.36), new Fx.Part(ball, 0.55, 0, -0.35, 0.36, 0.36, 0.36), new Fx.Part(ball, -0.55, 0, -0.35, 0.36, 0.36, 0.36),
                        new Fx.Part(Material.BROWN_CONCRETE, 0, 0, 0.1, 0.07, 0.07, 0.9), new Fx.Part(Material.BROWN_CONCRETE, 0, 0, -0.35, 1.1, 0.07, 0.07))), from, dir, 10, 15, 1.1, 50, over);
                Kit.shotFrom(c, from, dir, 10, 0.7, 15, false, null, null, e -> {
                    Kit.phys(c, e, dmg);
                    if (strong) Kit.root(e, 35); else Kit.slow(e, slow, 35);
                    Kit.reveal(c, e, 40);
                    if (!Kit.alive(e)) return;
                    Fx.ringOn(e, 0.7, strong ? Material.RED_CONCRETE : Material.BROWN_CONCRETE, 35); // liens autour des jambes
                    Kit.impact(e, Material.BROWN_CONCRETE);
                }, (l, at) -> over[0] = true);
                Kit.sound(c, Sound.ENTITY_FISHING_BOBBER_THROW, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bolas : %.0f dégâts physiques et ralentissement de %.0f%% (1,75 s). Férocité : %.0f dégâts et immobilisation.",
                    normal(s), 100 * Kit.at(getLevel(), 0.30, 0.45, 0.60, 0.75, 0.90), strong(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_rengar", "Chasseur-né", Material.OCELOT_SPAWN_EGG, AbilitySlot.R,
                    new double[]{100, 90, 80}, 0, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            huntStart = System.currentTimeMillis();
            huntUntil = huntStart + (long) Kit.at(getLevel(), 12000, 16000, 20000);
            beast(c);
            Kit.sound(c, Sound.ENTITY_RAVAGER_AMBIENT, 1f, 0.6f);
        }
        /** Tête de fauve qui surgit au-dessus de lui, puis s'efface avant le camouflage. */
        private void beast(Player c) {
            Material fur = Material.LIGHT_GRAY_CONCRETE, white = Material.WHITE_CONCRETE;
            Fx.Model m = Fx.model(c.getLocation().add(0, 3.4, 0), c.getLocation().getYaw(), 0.2, 30, List.of(
                    new Fx.Part(Material.WHITE_WOOL, 0, 0, -0.45, 1.9, 1.7, 0.5), new Fx.Part(fur, 0, 0, 0, 1.2, 1.0, 1.0), new Fx.Part(fur, 0, -0.1, 0.65, 0.65, 0.35, 0.5),
                    new Fx.Part(white, 0, -0.55, 0.55, 0.55, 0.14, 0.5, 0.35), new Fx.Part(white, 0.22, -0.36, 0.82, 0.1, 0.28, 0.1), new Fx.Part(white, -0.22, -0.36, 0.82, 0.1, 0.28, 0.1),
                    new Fx.Part(fur, 0.45, 0.65, 0, 0.3, 0.4, 0.2), new Fx.Part(fur, -0.45, 0.65, 0, 0.3, 0.4, 0.2),
                    new Fx.Part(Material.RED_CONCRETE, 0.32, 0.16, 0.5, 0.24, 0.12, 0.06), new Fx.Part(Material.RED_CONCRETE, -0.32, 0.16, 0.5, 0.24, 0.12, 0.06)));
            Kit.repeat(1, 1, 28, i -> {
                if (!Kit.alive(c) || Stealth.is(c)) { m.remove(); return; }
                m.move(c.getLocation().add(0, 3.4, 0));
                if (i % 2 == 0) m.pose(c.getLocation().getYaw(), 0, i < 22 ? Math.min(1.4, 0.3 + 0.18 * i) : 0.05, i < 22 ? 2 : 5);
            });
            Fx.wave(c.getLocation(), 2.5, Material.RED_STAINED_GLASS, 10);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant %.0f s : +%.0f%% de vitesse, champion ennemi le plus proche révélé, camouflage après 2 s. L'attaque suivante bondit, inflige +%.0f dégâts physiques et retire %.0f d'armure (4 s).",
                    Kit.at(getLevel(), 12, 16, 20), 100 * Kit.at(getLevel(), 0.40, 0.50, 0.60), s.getFinalAD(), Kit.at(getLevel(), 15, 20, 25));
        }
    }
}
