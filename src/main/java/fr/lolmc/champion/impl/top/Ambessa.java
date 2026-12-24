package fr.lolmc.champion.impl.top;

import java.util.ArrayList;
import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.Comparator;
import java.util.List;

/** Ambessa, valeurs du wiki LoL. */
public final class Ambessa extends BaseChampion {

    /** Grande lame d'exécution, tenue par le bout du manche (tranchant vers le bas). */
    private static final List<Fx.Part> BLADE = List.of(
            new Fx.Part(Material.DARK_OAK_PLANKS, 0, 0, 0.9, 0.16, 0.16, 2.2), new Fx.Part(Material.GOLD_BLOCK, 0, 0, 1.2, 0.26, 0.26, 0.2),
            new Fx.Part(Material.IRON_BLOCK, 0, -0.55, 1.7, 0.12, 1.0, 0.9), new Fx.Part(Material.RED_CONCRETE, 0, -1.1, 1.7, 0.07, 0.16, 1.15),
            new Fx.Part(Material.IRON_BLOCK, 0, 0.4, 1.7, 0.12, 0.5, 0.6), new Fx.Part(Material.GOLD_BLOCK, 0, 0, -0.25, 0.24, 0.24, 0.2));

    private static float yaw(Vector dir) { return (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())); }

    // Passif Ruée des chiens-dragons : chaque sort donne une charge (3 max, 4 s) qui renforce une attaque
    private int charges = 0;
    private long chargesUntil = 0;
    private boolean boosted = false;
    private double appliedPen = 0;
    private boolean activeHit = false; // le coup en cours vient d'un sort (soin du R)

    public Ambessa() {
        super("ambessa", "Ambessa", ChampionRole.TOP,
                new ChampionStats(630, 63, 0, 35, 32, 0.625, 0, 335, 1.25, 8.5));
        getStats().setGrowthStats(110, 3, 4.9, 2.05, 0.025, 0.75);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.ENERGY, 200, 0, 50, 0);
    }

    // ── Passif ──

    @Override public void onAbilityCast(Player c, int slot) {
        charges = Math.min(3, charges + 1);
        chargesUntil = System.currentTimeMillis() + 4000;
        setBoost(true);
    }

    @Override public void onTick(Player c) {
        if (boosted && System.currentTimeMillis() > chargesUntil) setBoost(false);
    }

    @Override public void onDeath(Player c, Player killer) { setBoost(false); }

    /** +50 % de vitesse d'attaque et +75 de portée tant qu'il reste une charge. */
    private void setBoost(boolean on) {
        if (!on) charges = 0;
        if (on == boosted) return;
        boosted = on;
        getStats().addBonusAttackSpeed(on ? 0.50 : -0.50);
        setAutoAttackRange(getAutoAttackRange() + (on ? 0.75 : -0.75));
    }

    /** Direction des touches de déplacement tenues, ou null si aucune. */
    private static Vector moveKeys(Player c) {
        var in = c.getCurrentInput();
        int f = (in.isForward() ? 1 : 0) - (in.isBackward() ? 1 : 0), r = (in.isRight() ? 1 : 0) - (in.isLeft() ? 1 : 0);
        if (f == 0 && r == 0) return null;
        Vector d = Kit.facing(c);
        return d.clone().multiply(f).add(new Vector(-d.getZ(), 0, d.getX()).multiply(r));
    }

    /** Ruée du passif dans la direction de marche (accroupi : courte) ; faux si elle ne part pas. */
    private boolean houndDash(Player c, Runnable onArrive) {
        if (!Kit.alive(c) || !Kit.hasChampion(c) || Kit.immobilized(c)) return false;
        Vector dir = moveKeys(c);
        if (dir == null) return false;
        Fx.trail(c, Material.RED_STAINED_GLASS, 6);
        double speed = Kit.byStep(c, new int[]{6, 11, 16}, 7.7, 8.3, 8.9, 9.5) + getStats().getFinalMovementSpeed() / 100;
        Kit.dash(c, c.getLocation().add(Kit.flat(dir).multiply(c.isSneaking() ? 1.75 : 3.5)), speed, onArrive);
        return true;
    }

    // ── Passif du R : pénétration d'armure et soin sur les dégâts des sorts ──

    @Override public void onAbilityRanksChanged() {
        int r = getLevelSystem().getAbilityRank(4);
        double pen = r <= 0 ? 0 : Kit.at(r, 0.10, 0.20, 0.30);
        getStats().addBonusArmorPenPercent(pen - appliedPen);
        appliedPen = pen;
    }

    private void hit(Player c, LivingEntity t, double dmg) {
        activeHit = true;
        try { Kit.phys(c, t, dmg); } finally { activeHit = false; }
    }

    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) {
        int r = getLevelSystem().getAbilityRank(4);
        if (!activeHit || r <= 0) return;
        double pct = Kit.at(r, 0.15, 0.175, 0.20) + 0.5 * getStats().getFinalLifeSteal();
        Kit.heal(c, c, dealt * pct * (Kit.isChampion(t) ? 1 : 0.25));
    }

    /** Dégâts en % des PV max, plafonnés (100 à 300) et +75 contre les monstres. */
    private double withHealth(Player c, LivingEntity t, double flat, double pct) {
        double hp = pct * Kit.maxHp(t);
        if (Kit.isChampion(t)) return flat + hp;
        return flat + Math.min(hp, Kit.byLevel(c, 100, 300)) + (Kit.isMonster(t) ? 75 : 0);
    }

    class AA extends BasicAttackAbility {
        AA() { super("ambessa", Material.IRON_AXE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (charges <= 0 || System.currentTimeMillis() > chargesUntil) return;
            if (--charges == 0) setBoost(false);
            Kit.phys(c, t, Kit.byLevel(c, 5, 25) + 0.20 * s.getBonusAD());
            Kit.resource(c, Kit.byStep(c, new int[]{7, 13}, 40, 55, 70));
            Fx.cut(t, Material.RED_STAINED_GLASS, 2);
        }
    }

    class Q extends BaseAbility {
        private final Recast slam = new Recast();
        private long firstAt;
        private List<Display> ready = new ArrayList<>(); // hache au-dessus de la tête tant que la relance est ouverte
        Q() {
            super("q_ambessa", "Frappe fourbe / Frappe fracassante", Material.NETHERITE_AXE, AbilitySlot.Q,
                    new double[]{14, 13, 12, 11, 10}, 6.5, 0, DamageType.PHYSICAL);
            resourceCost = 70;
            previewLine(6.5, 0.8);
        }
        private double flat(ChampionStats s) { return Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.60 * s.getBonusAD(); }
        private double pct(ChampionStats s, double per100) { return Kit.at(getLevel(), 0.04, 0.045, 0.05, 0.055, 0.06) + per100 * s.getBonusAD() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (slam.active()) { slam.close(); Fx.clear(ready); second(c, s); return; }
            // 1er temps : demi-cercle, dégâts doublés au bord
            double flat = flat(s), pct = pct(s, 0.03);
            List<LivingEntity> hits = Kit.cone(c, 4, 180);
            for (var e : hits) {
                double k = Kit.flatDistance(c.getLocation(), e.getLocation()) >= 1.9 ? 1 : 0.5;
                hit(c, e, withHealth(c, e, flat * k, pct * k));
            }
            Fx.slash(c, 4, 180, Material.RED_STAINED_GLASS);
            Fx.slash(c.getLocation().add(0, 1.3, 0), Kit.facing(c), 1.9, 180, Material.LIGHT_GRAY_STAINED_GLASS);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
            if (!hits.isEmpty()) {
                deferCooldown();
                firstAt = System.currentTimeMillis();
                slam.open(80, () -> startCooldown(c, s));
                ready = Fx.itemOn(c, Material.NETHERITE_AXE, 2.75, 0.8, 80);
                Kit.msg(c, "🪓 Frappe fracassante prête !", NamedTextColor.GOLD);
            }
            Kit.later(5, () -> houndDash(c, null));
        }
        private void second(Player c, ChampionStats s) {
            double flat = flat(s) * 1.25 + 0.15 * s.getBonusAD(), pct = pct(s, 0.04); // 50-150 (+90 % AD bonus)
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            List<LivingEntity> hits = Kit.inLine(c, from, dir, 6.5, 0.4);
            hits.sort(Comparator.comparingDouble(e -> Kit.flatDistance(from, e.getLocation())));
            for (int i = 0; i < hits.size(); i++) {
                double k = i == 0 ? 1 : 0.5;
                hit(c, hits.get(i), withHealth(c, hits.get(i), flat * k, pct * k));
            }
            Fx.thrust(from.clone().add(0, 0.7, 0), dir, 6.5, 0.8, Material.IRON_BLOCK);
            Fx.crack(from, dir, 6.5, Material.RED_CONCRETE, 8);
            Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.7f);
            deferCooldown();
            startCooldown(c, s);
            Kit.later(5, () -> houndDash(c, null));
        }
        /** La recharge compte depuis le premier temps. */
        private void startCooldown(Player c, ChampionStats s) {
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - firstAt) / 1000.0);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Balaie un demi-cercle : %.0f dégâts physiques + %.1f%% des PV max au bord, moitié au centre. "
                    + "Si un ennemi est touché, relance (4 s) : frappe en ligne qui touche surtout le premier ennemi.", flat(s), pct(s, 0.03) * 100);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_ambessa", "Égide dévastatrice", Material.SHIELD, AbilitySlot.W,
                    new double[]{18, 17, 16, 15, 14}, 0, 3.25, DamageType.PHYSICAL);
            resourceCost = 70;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100, 125, 150) + 0.50 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.shield(c, c, Kit.byLevel(c, 50, 320) + 1.50 * s.getBonusAD(), 30);
            double before = s.getShield();
            Fx.shield(c, Material.ORANGE_STAINED_GLASS, 30);
            List<Display> zone = Fx.ringOn(c, 3.25, Material.RED_STAINED_GLASS, 30); // zone de la frappe, jusqu'à l'impact
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_NETHERITE, 1f, 0.8f);
            Runnable slam = () -> {
                Fx.clear(zone);
                if (!Kit.alive(c)) return;
                boolean absorbed = s.getShield() < before - 0.5; // le bouclier a encaissé : +50 %
                for (var e : Kit.enemies(c, c.getLocation(), 3.25)) hit(c, e, dmg * (absorbed ? 1.5 : 1));
                Fx.wave(c.getLocation(), 3.25, absorbed ? Material.YELLOW_STAINED_GLASS : Material.RED_STAINED_GLASS, 9);
                Fx.spikes(c.getLocation(), 3, 12, absorbed ? Material.GOLD_BLOCK : Material.POLISHED_BLACKSTONE, 6);
                Fx.scatter(c.getLocation(), 3, Material.STONE, 8);
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.2f);
            };
            Kit.later(5, () -> { // une ruée pendant la garde : la frappe tombe à l'arrivée
                if (houndDash(c, slam)) return;
                Kit.later(5, () -> { slam.run(); houndDash(c, null); });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier (1,5 s), puis frappe le sol : %.0f dégâts physiques autour, +50%% si le bouclier a absorbé des dégâts.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_ambessa", "Lacération", Material.ECHO_SHARD, AbilitySlot.E,
                    new double[]{13, 12, 11, 10, 9}, 0, 3.25, DamageType.PHYSICAL);
            resourceCost = 70;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.50 * s.getBonusAD(); }
        private void spin(Player c, double dmg) {
            if (!Kit.alive(c)) return;
            for (var e : Kit.enemies(c, c.getLocation(), 3.25)) { hit(c, e, dmg); Kit.slowDecaying(e, 0.99, 20); }
            Location at = c.getLocation().add(0, 1, 0); // deux lames opposées : un tour complet
            Fx.slash(at, Kit.facing(c), 3.25, 180, Material.LIGHT_GRAY_STAINED_GLASS);
            Fx.slash(at, Kit.facing(c).multiply(-1), 3.25, 180, Material.RED_STAINED_GLASS);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.9f);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            spin(c, dmg);
            Kit.later(5, () -> houndDash(c, () -> spin(c, dmg)));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fait tournoyer ses lames : %.0f dégâts physiques et ralentissement de 99%% qui s'estompe (1 s). "
                    + "Si elle rue ensuite, second tour à l'arrivée.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_ambessa", "Exécution publique", Material.NETHERITE_SWORD, AbilitySlot.R,
                    new double[]{130, 115, 100}, 12.5, 0, DamageType.PHYSICAL);
            previewLine(12.5, 1.3);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.80 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, 14);
            float yaw = yaw(dir);
            Fx.model(c.getLocation(), yaw, 1, 14, List.of( // couloir annoncé jusqu'à l'impact
                    new Fx.Part(Material.RED_STAINED_GLASS, 0, 0.05, 6.25, 1.3, 0.03, 12.5),
                    new Fx.Part(Material.GOLD_BLOCK, 0.65, 0.08, 6.25, 0.08, 0.08, 12.5), new Fx.Part(Material.GOLD_BLOCK, -0.65, 0.08, 6.25, 0.08, 0.08, 12.5)));
            Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_CHARGE, 1f, 1.2f);
            Kit.later(14, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Location from = c.getLocation();
                LivingEntity target = Kit.inLine(c, from, dir, 12.5, 0.65).stream().filter(Kit::isChampion)
                        .max(Comparator.comparingDouble(e -> Kit.flatDistance(from, e.getLocation()))).orElse(null);
                if (target == null) { Kit.msg(c, "Aucun champion touché", NamedTextColor.GRAY); return; }
                Fx.thrust(from.clone().add(0, 1, 0), dir, Kit.flatDistance(from, target.getLocation()), 0.6, Material.RED_STAINED_GLASS);
                Kit.blinkTo(c, target.getLocation().subtract(dir.clone().multiply(1.2)));
                Kit.stun(target, 15);
                if (!Kit.immobilized(target)) return; // insensible aux contrôles : elle arrive, mais ne le saisit pas
                Fx.link(c, target, Material.NETHERITE_BLOCK, 0.12, 15);
                Fx.Model blade = Fx.model(c.getLocation().add(0, 1.2, 0), yaw, 0.2, 24, BLADE);
                Kit.later(1, () -> blade.pose(yaw, -100, 1.25, 7)); // la lame se lève…
                Kit.later(12, () -> blade.pose(yaw, 40, 1.25, 3));  // … et tombe à l'impact
                Kit.reveal(c, target, 23);
                Kit.slow(c, 0.95, 15);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.6f);
                Kit.later(15, () -> {
                    if (!Kit.alive(c) || !Kit.alive(target)) { blade.remove(); return; }
                    hit(c, target, dmg);
                    Kit.stun(target, 8);
                    Fx.explode(target.getLocation(), 2, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
                    Fx.crack(target.getLocation(), dir, 3, Material.BLACKSTONE, 12);
                    Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
                    houndDash(c, null);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : %.0f%% de pénétration d'armure et soin sur les dégâts des sorts. Actif : bondit sur le champion le plus loin "
                    + "de la ligne, le neutralise 0,75 s, puis %.0f dégâts physiques et étourdissement (0,4 s).", Kit.at(getLevel(), 10, 20, 30), dmg(s));
        }
    }
}
