package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Evelynn, valeurs du wiki LoL. */
public final class Evelynn extends BaseChampion {

    // Passif Ombre démoniaque
    private long shadeAt = 0;
    private boolean shade = false, whipReady = false;
    // Marque de Piques de haine : 3 prochains coups
    private UUID marked;
    private int markHits = 0;
    private long markUntil = 0;
    private List<Display> markIcon;
    // Malédiction de Séduction
    private UUID cursed;
    private long cursedAt = 0;

    public Evelynn() {
        super("evelynn", "Evelynn", ChampionRole.JUNGLE,
                new ChampionStats(642, 61, 0, 37, 32, 0.667, 0, 335, 1.25, 8.5));
        getStats().setGrowthStats(98, 3, 4.7, 2.05, 0.021, 0.75);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 315, 42, 8.11, 0.6);
    }

    private double byLvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }

    /** Orientation Minecraft d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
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
    private void clearMark() { if (markIcon != null) { Fx.clear(markIcon); markIcon = null; } }
    /** Cœur au-dessus de la cible : il grandit pendant 2,5 s, puis devient rouge jusqu'à la fin des 5 s. */
    private void heart(LivingEntity e, long at) {
        Fx.Model[] m = {heartModel(e, Material.PINK_CONCRETE, 0.25)};
        double yaw = e.getLocation().getYaw();
        Kit.later(1, () -> m[0].pose(yaw, 0, 1, 49));
        Kit.repeat(0, 1, 100, i -> {
            boolean on = cursedAt == at && e.getUniqueId().equals(cursed) && Kit.alive(e) && !(e instanceof Player p && Stealth.is(p));
            if (!on || i == 99) { m[0].remove(); return; }
            if (i == 50) { m[0].remove(); m[0] = heartModel(e, Material.RED_CONCRETE, 1); }
            if (i > 50 && i % 10 == 0) m[0].pose(yaw, 0, i % 20 == 0 ? 1.5 : 1.15, 9); // il bat
            m[0].move(e.getLocation().add(0, 3, 0));
        });
    }
    private static Fx.Model heartModel(LivingEntity e, Material m, double scale) {
        return Fx.model(e.getLocation().add(0, 3, 0), e.getLocation().getYaw(), scale, 102, List.of(new Fx.Part(m, 0.26, 0.34, 0, 0.36, 0.26, 0.2), new Fx.Part(m, -0.26, 0.34, 0, 0.36, 0.26, 0.2),
                new Fx.Part(m, 0, 0.12, 0, 1.04, 0.26, 0.2), new Fx.Part(m, 0, -0.1, 0, 0.72, 0.2, 0.2), new Fx.Part(m, 0, -0.27, 0, 0.42, 0.18, 0.2), new Fx.Part(m, 0, -0.42, 0, 0.16, 0.14, 0.2)));
    }

    private void breakShade(Player self, long ms) {
        shadeAt = System.currentTimeMillis() + ms;
        if (shade) { shade = false; Stealth.end(self); }
    }

    @Override public void onTick(Player self) {
        if (System.currentTimeMillis() < shadeAt) return;
        if (!shade) {
            shade = true;
            whipReady = true;
            getAbility(3).resetCooldown(self);
            Fx.rise(self, Material.PURPLE_STAINED_GLASS, 10); // bouffée de fumée, sans la suivre
            Kit.msg(self, "🌑 Ombre démoniaque", NamedTextColor.DARK_PURPLE);
        }
        if (getLevelSystem().getLevel() >= 6) Stealth.camouflage(self, 8, 7);
        double limit = byLvl(250, 590) + 2.5 * getStats().getFinalAP();
        double hp = Kit.hp(self);
        if (hp < limit) getHPSystem().heal(Math.min(limit - hp, byLvl(15, 150) / 4));
    }

    @Override public void onAbilityCast(Player self, int slot) {
        if (slot != 2) breakShade(self, slot == 4 ? 1250 : 4000); // Séduction ne révèle pas
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        if (attacker != null && !attacker.equals(self)) breakShade(self, Math.max(1500, shadeAt - System.currentTimeMillis()));
    }
    @Override public void onDeath(Player self, Player killer) { breakShade(self, 1500); clearMark(); marked = null; cursed = null; }

    @Override public void onDamageDealt(Player self, LivingEntity t, double dealt, boolean ability) {
        long now = System.currentTimeMillis();
        UUID id = t.getUniqueId();
        if (id.equals(cursed)) expunge(self, t, now);
        if (id.equals(marked) && markHits > 0 && now < markUntil) {
            if (--markHits <= 0) clearMark();
            Kit.magic(self, t, Kit.at(Kit.rank(self, 1), 15, 25, 35, 45, 55) + 0.25 * getStats().getFinalAP());
            Fx.cut(t, Material.MAGENTA_STAINED_GLASS, 1);
        }
    }

    /** Rompt la malédiction : charme si elle est mûre (2,5 s), simple ralentissement sinon. */
    private void expunge(Player c, LivingEntity t, long now) {
        cursed = null;
        if (now - cursedAt > 5000) return;
        int rank = Kit.rank(c, 2);
        Kit.resource(c, getAbility(2).getResourceCost());
        if (now - cursedAt < 2500) { Kit.slow(t, 0.45, 15); return; }
        if (Kit.isChampion(t)) {
            int ticks = (int) Kit.at(rank, 25, 30, 35, 40, 45);
            Kit.charm(t, c, ticks);
            Kit.slow(t, 0.45, ticks);
            Kit.shredMR(t, Kit.at(rank, 0.35, 0.375, 0.40, 0.425, 0.45), 80);
        } else {
            Kit.charm(t, c, (int) Kit.at(rank, 70, 75, 80, 85, 90));
            Kit.magic(c, t, Kit.at(rank, 250, 300, 350, 400, 450) + 0.60 * getStats().getFinalAP());
        }
        Fx.explode(t.getLocation(), 1.4, Material.PINK_STAINED_GLASS, Material.RED_STAINED_GLASS);
        Fx.link(t, c, Material.PINK_STAINED_GLASS, 0.12, 20);
        Kit.sound(c, Sound.ENTITY_ALLAY_ITEM_GIVEN, 1f, 0.6f);
    }

    class AA extends BasicAttackAbility {
        AA() { super("evelynn", Material.AMETHYST_SHARD, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { breakShade(c, 4000); }
    }

    class Q extends BaseAbility {
        private final Recast recast = new Recast();
        private long start, last;
        Q() {
            super("q_evelynn", "Piques de haine", Material.AMETHYST_CLUSTER, AbilitySlot.Q,
                    new double[]{4, 4, 4, 4, 4}, 8, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
            previewLine(8, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 25, 30, 35, 40, 45) + 0.25 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            long now = System.currentTimeMillis();
            if (recast.active()) { spikes(c, s, dmg, now); return; }
            start = last = now;
            Kit.later(6, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getEyeLocation();
                Vector dir = from.getDirection();
                boolean[] over = {false};
                fly(Fx.model(from, 0, 1, 20, List.of(new Fx.Part(Material.AMETHYST_BLOCK, 0, 0, 0, 0.4, 0.4, 1.2), new Fx.Part(Material.MAGENTA_CONCRETE, 0, 0, 0.9, 0.2, 0.2, 0.8),
                        new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0, -1.2, 0.55, 0.25, 1.4))), from, dir, 8, 24, 1, 0, over);
                Kit.shotFrom(c, from, dir, 8, 0.6, 24, false, null, null, e -> {
                    Kit.magic(c, e, dmg);
                    marked = e.getUniqueId(); markHits = 3; markUntil = System.currentTimeMillis() + 4000;
                    clearMark();
                    if (Kit.alive(e)) markIcon = Fx.itemOn(e, Material.AMETHYST_SHARD, 2.4, 0.6, 80);
                }, (l, at) -> over[0] = true);
            });
            deferCooldown(); overrideCost(0);
            recast.open(80, () -> finish(c, s));
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 0.7f);
        }
        // Relance : pointes vers l'ennemi visé, sinon le plus proche
        private void spikes(Player c, ChampionStats s, double dmg, long now) {
            LivingEntity near = now - last < 450 ? null : Kit.aimed(c, 5.65);
            if (near == null && now - last >= 450)
                for (var e : Kit.enemies(c, c.getLocation(), 5.65))
                    if (c.canSee(e) && (near == null || Kit.flatDistance(c.getLocation(), e.getLocation()) < Kit.flatDistance(c.getLocation(), near.getLocation()))) near = e;
            if (near == null) { cancelCast(); return; }
            last = now;
            Vector dir = Kit.toward(c.getLocation(), near.getLocation());
            for (var e : Kit.inLine(c, c.getLocation(), dir, 5.5, 0.9)) Kit.magic(c, e, dmg);
            for (int i = 0; i < 6; i++) { // rangée de piques qui avance
                Location spot = c.getLocation().add(dir.clone().multiply(0.6 + 0.9 * i));
                Kit.later(1 + i / 2, () -> Fx.spikes(spot, 0.8, 4, Material.AMETHYST_BLOCK, 5));
            }
            Kit.sound(c, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1f, 0.8f);
            deferCooldown();
            if (recast.step() >= 3) { recast.close(); finish(c, s); return; }
            recast.open((int) Math.max(1, 80 - (now - start) / 50), () -> finish(c, s));
        }
        // La recharge compte depuis la première pointe
        private void finish(Player c, ChampionStats s) {
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - start) / 1000.0);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pointe : %.0f dégâts magiques et marque ; les 3 prochains coups infligent +%.0f. Relance 3 fois : pointes en ligne, %.0f dégâts chacune.",
                    dmg(s), Kit.at(getLevel(), 15, 25, 35, 45, 55) + 0.25 * s.getFinalAP(), dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_evelynn", "Séduction", Material.PINK_TULIP, AbilitySlot.W,
                    new double[]{15, 14, 13, 12, 11}, 16.65, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double range = Kit.at(getLevel(), 12, 13, 14, 15, 16) + 0.65;
            LivingEntity target = Kit.aimedChampion(c, range);
            if (target == null) target = Kit.aimed(c, range);
            if (target == null || !Kit.isChampion(target) && !Kit.isMonster(target)) {
                cancelCast(); Kit.msg(c, "Aucun champion ni monstre visé", NamedTextColor.GRAY); return;
            }
            LivingEntity e = target;
            cursed = e.getUniqueId();
            long at = cursedAt = System.currentTimeMillis();
            heart(e, at);
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8f, 0.8f);
            Kit.later(50, () -> {
                if (cursedAt != at || cursed == null || !Kit.alive(e)) return;
                Fx.wave(e.getLocation(), 1.2, Material.PINK_STAINED_GLASS, 8);
                Kit.msg(c, "💗 Séduction prête", NamedTextColor.LIGHT_PURPLE);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Maudit la cible 5 s ; la toucher la ralentit de 45%% et rend le mana. Après 2,5 s : charme et -%.0f%% de RM (champions) ou %.0f dégâts magiques (monstres).",
                    100 * Kit.at(getLevel(), 0.35, 0.375, 0.40, 0.425, 0.45), Kit.at(getLevel(), 250, 300, 350, 400, 450) + 0.60 * s.getFinalAP());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_evelynn", "Coup de fouet", Material.LEAD, AbilitySlot.E,
                    new double[]{8, 8, 8, 8, 8}, 2.75, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double dmg(ChampionStats s, LivingEntity t, boolean strong) {
            double ap = s.getFinalAP() / 100;
            double pct = Kit.maxHp(t) * (strong ? 0.04 + 0.025 * ap : 0.03 + 0.015 * ap);
            if (Kit.isMonster(t)) pct = Math.max(25, Math.min(450, pct));
            return (strong ? Kit.at(getLevel(), 80, 120, 160, 200, 240) : Kit.at(getLevel(), 60, 90, 120, 150, 180)) + pct;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean strong = whipReady;
            LivingEntity target = Kit.aimed(c, strong ? 4.65 : 2.75);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible à portée", NamedTextColor.GRAY); return; }
            whipReady = false;
            Kit.speed(c, Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50), 40);
            if (!strong) { hit(c, s, target, false); return; }
            Location from = c.getLocation().clone();
            Fx.trail(c, Material.MAGENTA_STAINED_GLASS, 8);
            Kit.dashTo(c, target, 16, () -> {
                double len = Kit.flatDistance(from, target.getLocation());
                for (var e : Kit.inLine(c, from, Kit.toward(from, target.getLocation()), len, 0.7))
                    if (!e.equals(target)) Kit.magic(c, e, dmg(s, e, true));
                hit(c, s, target, true);
            });
        }
        private void hit(Player c, ChampionStats s, LivingEntity t, boolean strong) {
            Kit.magic(c, t, dmg(s, t, strong));
            Kit.onHitEffects(c, t);
            Fx.link(c, t, Material.MAGENTA_CONCRETE, 0.14, 6); // les deux fouets
            Fx.slash(c, strong ? 3.2 : 2.7, strong ? 200 : 110, Material.MAGENTA_STAINED_GLASS);
            Fx.cut(t, Material.PURPLE_CONCRETE, strong ? 4 : 2);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            double ap = s.getFinalAP() / 100;
            return String.format("Fouette la cible : %.0f dégâts magiques + %.1f%% de ses PV max, et accélère. Après l'Ombre démoniaque : ruée, %.0f + %.1f%%.",
                    Kit.at(getLevel(), 60, 90, 120, 150, 180), 3 + 1.5 * ap, Kit.at(getLevel(), 80, 120, 160, 200, 240), 4 + 2.5 * ap);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_evelynn", "Faiseuse de veuves", Material.WITHER_ROSE, AbilitySlot.R,
                    new double[]{120, 100, 80}, 5, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 125, 250, 375) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            Kit.untargetable(c, 17);
            Kit.slow(c, 0.95, 7);
            // Annonce : le demi-cercle frappé, jusqu'au coup
            List<Fx.Part> floor = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                double z = 5.0 / 8 * (i + 0.5);
                floor.add(new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0.06, z, 2 * Math.sqrt(25 - z * z), 0.04, 0.625));
            }
            Fx.model(c.getLocation(), yaw(dir), 1, 8, floor);
            Kit.later(7, () -> {
                if (!Kit.alive(c)) return;
                Location at = c.getLocation();
                for (var e : Kit.enemies(c, at, 5)) {
                    Vector to = e.getLocation().toVector().subtract(at.toVector()).setY(0);
                    if (to.length() > 0.6 && to.dot(dir) < 0) continue; // demi-cercle devant elle
                    Kit.magic(c, e, Kit.hpRatio(e) < 0.30 ? dmg * 2.4 : dmg);
                }
                lashers(at, dir);
                Fx.slash(at.clone().add(0, 0.9, 0), dir, 5, 180, Material.MAGENTA_STAINED_GLASS);
                Fx.slash(at.clone().add(0, 1.6, 0), dir, 3.6, 180, Material.BLACK_STAINED_GLASS);
                Kit.sound(c, Sound.ENTITY_WITHER_SHOOT, 0.8f, 1.4f);
            });
            Kit.later(17, () -> {
                if (!Kit.alive(c)) return;
                Location at = c.getLocation();
                Fx.scatter(at.clone().add(0, 0.5, 0), 1.2, Material.PURPLE_STAINED_GLASS, 10); // elle se dissipe
                for (double d = 7; d >= 1; d--)
                    if (Kit.blinkTo(c, at.clone().subtract(dir.clone().multiply(d)))) break;
            });
        }
        /** Forme démoniaque : sept grands fouets jaillissent de son dos et s'abattent en éventail. */
        private void lashers(Location at, Vector dir) {
            List<Fx.Part> whip = List.of(new Fx.Part(Material.BLACK_CONCRETE, 0, 1.7, 0.6, 0.3, 0.3, 1.8, -0.7), new Fx.Part(Material.PURPLE_CONCRETE, 0, 2.2, 2.0, 0.24, 0.24, 1.6, 0.1),
                    new Fx.Part(Material.MAGENTA_CONCRETE, 0, 1.5, 3.5, 0.18, 0.18, 1.9, 0.75), new Fx.Part(Material.PINK_CONCRETE, 0, 0.5, 4.6, 0.14, 0.14, 1.1, 0.8));
            for (int i = 0; i < 7; i++) {
                double yaw = yaw(dir) - 78 + 26 * i;
                Fx.Model m = Fx.model(at, yaw, 0.3, 18, whip);
                m.pose(yaw, -60, 0.3, 0);
                Kit.later(1, () -> m.pose(yaw, 0, 1, 3));
                Kit.later(10, () -> m.pose(yaw, -40, 0.05, 6));
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Intouchable, frappe devant elle : %.0f dégâts magiques (%.0f sous 30%% de PV), puis recule de 7 blocs.", dmg(s), 2.4 * dmg(s));
        }
    }
}
