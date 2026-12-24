package fr.lolmc.champion.impl.adc;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.game.RewardManager;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import fr.lolmc.util.MobCombat;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Nilah, valeurs du wiki LoL. */
public final class Nilah extends BaseChampion {

    /** Origine des dégâts en cours, pour les soins qui en dépendent. */
    private enum Source { NONE, BLADE, CONE, WHIRL }
    private Source source = Source.NONE;

    private double pen = 0;            // pénétration d'armure de la Lame fluide
    private boolean allyNear = false;  // passif : soins reçus renforcés près d'un allié
    private boolean empowered = false; // attaques en cône de la Lame fluide
    private double empoweredAS = 0;
    private long empoweredUntil = 0, veilUntil = 0, dashUntil = 0, whirlUntil = 0;
    private boolean bladeInDash = false;
    private final Map<UUID, Long> veiledAllies = new HashMap<>();

    public Nilah() {
        super("nilah", "Nilah", ChampionRole.ADC,
                new ChampionStats(570, 58, 0, 27, 32, 0.697, 0, 340, 2.25, 6));
        getStats().setGrowthStats(101, 2, 4.2, 2.05, 0.0125, 0.9);
        setLolAttackRange(225);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 350, 35, 8.2, 0.7);
    }

    private double crit() { return Math.min(1, getStats().getFinalCritChance()); }

    /** Pendant l'Apothéose, aucun autre sort. */
    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (System.currentTimeMillis() < whirlUntil) return;
        super.tryUseAbility(c, slot, target);
    }

    @Override public void onTick(Player self) {
        double want = Kit.rank(self, 1) > 0 ? 0.30 * crit() : 0;
        if (want != pen) { getStats().addBonusArmorPenPercent(want - pen); pen = want; }
        // Passif Joie éternelle : soins reçus renforcés de 7,5 % près d'un champion allié
        boolean ally = !Kit.allies(self, self.getLocation(), 10, false).isEmpty();
        if (ally != allyNear) { allyNear = ally; getStats().addRuneHealAmp(ally ? 0.075 : -0.075); }
        if (empowered && System.currentTimeMillis() > empoweredUntil) endEmpower();
    }
    @Override public void onDeath(Player self, Player killer) { endEmpower(); veilUntil = 0; dashUntil = 0; whirlUntil = 0; bladeInDash = false; }

    private void empower(Player c) {
        empoweredUntil = System.currentTimeMillis() + 4000;
        if (empowered) return;
        Fx.orbit(c, Material.PRISMARINE_SHARD, 3, 1.1, 40); // lame renforcée
        empowered = true;
        empoweredAS = Kit.byLevel(c, 0.10, 0.60);
        getStats().addBonusAttackSpeed(empoweredAS);
        autoAttackRange += 1.25;
    }
    private void endEmpower() {
        if (!empowered) return;
        empowered = false;
        getStats().addBonusAttackSpeed(-empoweredAS);
        autoAttackRange -= 1.25;
    }

    /** Dernier coup sur un sbire : moitié de l'XP perdue par le partage, pour elle et l'allié le plus proche. */
    @Override public void onUnitKill(Player self, LivingEntity victim) {
        if (!Kit.isMinion(victim)) return;
        Player ally = null; double best = 10.01;
        int sharers = 1;
        for (Player p : Kit.allies(self, self.getLocation(), 10, false)) {
            sharers++;
            double d = p.getLocation().distance(self.getLocation());
            if (d < best) { best = d; ally = p; }
        }
        if (ally == null) return;
        double xp = MobCombat.getXP(victim, 0), lost = 0.50 * (xp - RewardManager.sharedXP(xp, sharers));
        var rewards = InstanceHelper.rewardManager(self);
        if (lost <= 0 || rewards == null) return;
        rewards.grantProximityXP(self, lost);
        rewards.grantProximityXP(ally, lost);
    }

    /** Voile de liesse : esquive les attaques des champions, 25 % de dégâts magiques en moins. */
    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        if (System.currentTimeMillis() >= veilUntil) return 1;
        if (!ability && attacker != null) return 0;
        return type == DamageUtil.Type.MAGICAL ? 0.75 : 1;
    }

    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        boolean champion = Kit.isChampion(target);
        if (source == Source.WHIRL) {
            double heal = dealt * (champion ? 0.20 + 0.30 * crit() : 0.10);
            for (Player p : Kit.allies(self, self.getLocation(), 15, true)) healOver(self, p, heal);
        } else if (champion && Kit.rank(self, 1) > 0 && (source != Source.NONE || !ability)) {
            healOver(self, self, dealt * 0.20 * crit());
        }
    }
    /** Le surplus de soin devient un bouclier de 6 s. */
    private void healOver(Player c, Player p, double amount) {
        if (amount <= 0) return;
        double missing = Kit.missingHp(p);
        Kit.heal(c, p, amount);
        if (amount > missing + 1) Kit.shield(c, p, amount - missing, 120);
    }
    private void strike(Player c, LivingEntity e, double dmg, Source from) {
        source = from;
        try { Kit.phys(c, e, dmg); } finally { source = Source.NONE; }
    }

    class AA extends BasicAttackAbility {
        AA() { super("nilah", Material.PRISMARINE_SHARD, 3.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!empowered) return;
            Vector dir = Kit.toward(c.getLocation(), t.getLocation());
            for (var e : Kit.enemies(c, c.getLocation(), getAutoAttackRange())) {
                if (e.equals(t) || Kit.toward(c.getLocation(), e.getLocation()).dot(dir) < 0.82) continue; // cône de 70°
                strike(c, e, s.getFinalAD() * (Kit.isChampion(e) ? 1 : Kit.isMinion(e) ? 0.33 : 0.10), Source.CONE);
                if (Kit.isMinion(e) && Kit.alive(e) && Kit.hp(e) < 20) Kit.pure(c, e, 40);
            }
            Fx.slash(c.getLocation().add(0, 1, 0), dir, getAutoAttackRange(), 70, Material.LIGHT_BLUE_STAINED_GLASS);
        }
    }

    /** Lame-fouet liquide droit devant, ondulant sur toute la largeur du coup. */
    private static List<Part> whip(double length, double half) {
        List<Part> l = new ArrayList<>();
        int n = (int) Math.max(4, Math.round(length * 1.4));
        for (int i = 0; i < n; i++) {
            double z = (i + 0.5) * length / n, x = half * 0.55 * Math.sin(i * 1.2), w = 0.45 - 0.25 * i / n;
            l.add(new Part(i % 2 == 0 ? Material.LIGHT_BLUE_STAINED_GLASS : Material.BLUE_STAINED_GLASS, x, 0, z, w + 0.2, w, length / n * 1.25));
            if (i % 2 == 0) l.add(new Part(Material.PRISMARINE_BRICKS, x, 0, z, 0.14, 0.14, length / n));
        }
        l.add(new Part(Material.SEA_LANTERN, 0, 0, length - 0.15, 0.25, 0.25, 0.4));
        return l;
    }

    class Q extends BaseAbility {
        Q() {
            super("q_nilah", "Lame fluide", Material.PRISMARINE_CRYSTALS, AbilitySlot.Q,
                    new double[]{4, 4, 4, 4, 4}, 6, 0, DamageType.PHYSICAL);
            resourceCost = 30;
            previewLine(6, 1.5);
        }
        /** Dégâts augmentés jusqu'à 70 % par les critiques (91 % avec la Lame d'infini). */
        private double dmg(ChampionStats s) {
            double bonus = 0.70 + Math.min(0.21, 0.70 * Math.max(0, s.getBonusCritDamage()));
            return (Kit.at(getLevel(), 0, 10, 20, 30, 40) + s.getFinalAD()) * (1 + bonus * Math.min(1, s.getFinalCritChance()));
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            if (System.currentTimeMillis() < dashUntil) { bladeInDash = true; return; } // vague à la fin du Torrent
            Vector dir = Kit.facing(c);
            int delay = (int) Math.round(7 - 1.4 * Math.min(1, s.getBonusAttackSpeedRatio())); // 0,35 à 0,28 s
            Kit.slow(c, 0.95, delay);
            lane(c.getLocation(), dir, 6, 1.5, Material.LIGHT_BLUE_STAINED_GLASS, delay);
            Kit.later(delay, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Location from = c.getLocation().clone();
                lash(c, from, dir, 6, 0.75, dmg);
            });
        }
        void lash(Player c, Location from, Vector dir, double length, double half, double dmg) {
            boolean first = true;
            for (var e : Kit.inLine(c, from, dir, length, half)) {
                double before = Kit.hp(e);
                strike(c, e, dmg, Source.BLADE);
                if (first) Kit.heal(c, c, getStats().getFinalLifeSteal() * Math.max(0, before - Kit.hp(e))); // vol de vie sur une cible
                first = false;
            }
            if (!first) empower(c);
            // Le fouet d'eau claque en ondulant jusqu'au bout de la ligne
            float yaw = from.clone().setDirection(dir).getYaw();
            Fx.Model whip = Fx.model(from.clone().add(0, 1, 0), yaw, 0.15, 10, whip(length, half));
            Kit.later(1, () -> whip.pose(yaw, 0, 1, 2));
            Kit.later(6, () -> whip.pose(yaw, 0, 0.6, 3));
            Location tip = from.clone().add(dir.clone().multiply(length));
            Fx.scatter(tip, 1, Material.LIGHT_BLUE_STAINED_GLASS, 6);
            Fx.wave(tip, 0.9, Material.BLUE_STAINED_GLASS, 7);
            Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_1, 0.8f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fouet en ligne : %.0f dégâts physiques. S'il touche, 4 s de portée et vitesse d'attaque bonus, attaques en cône. Passif : les critiques donnent jusqu'à 30%% de pénétration et 20%% de soin.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_nilah", "Voile de liesse", Material.HEART_OF_THE_SEA, AbilitySlot.W,
                    new double[]{26, 25, 24, 23, 22}, 0, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 45, 30, 15, 0};
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double speed = Kit.at(getLevel(), 0.15, 0.175, 0.20, 0.225, 0.25);
            veilUntil = System.currentTimeMillis() + 2250;
            Kit.speed(c, speed, 45);
            Kit.sound(c, Sound.AMBIENT_UNDERWATER_ENTER, 1f, 1.4f);
            Fx.shield(c, Material.LIGHT_BLUE_STAINED_GLASS, 45); // voile de brume
            Fx.wave(c.getLocation(), 1.9, Material.WHITE_STAINED_GLASS, 10);
            Kit.repeat(0, 3, 15, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                long now = System.currentTimeMillis();
                for (Player p : Kit.allies(c, c.getLocation(), 1.9, false)) {
                    if (veiledAllies.getOrDefault(p.getUniqueId(), 0L) > now) continue;
                    veiledAllies.put(p.getUniqueId(), now + 6000);
                    ChampionStats a = Kit.stats(p);
                    Kit.buff(30, () -> a.addAAPercentReduction(1), () -> a.addAAPercentReduction(-1));
                    Kit.speed(p, speed, 30);
                    Fx.shield(p, Material.LIGHT_BLUE_STAINED_GLASS, 30);
                    Kit.msg(p, "💧 Voile de liesse : attaques esquivées !", NamedTextColor.AQUA);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("2,25 s : esquive les attaques de base, 25%% de dégâts magiques en moins et %.1f%% de vitesse. Les alliés touchés esquivent aussi 1,5 s.",
                    Kit.at(getLevel(), 15, 17.5, 20, 22.5, 25));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_nilah", "Torrent", Material.WATER_BUCKET, AbilitySlot.E,
                    new double[]{26, 22.5, 19, 15.5, 12}, 5.5, 0, DamageType.PHYSICAL);
            resourceCost = 30; maxCharges = 2; chargeLockout = 0.5;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 70, 80, 90, 100) + 0.20 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 5.5);
            if (target == null) target = Kit.aimedAlly(c, 5.5);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Location from = c.getLocation().clone();
            Vector dir = Kit.toward(from, target.getLocation());
            bladeInDash = false;
            dashUntil = System.currentTimeMillis() + 300;
            Kit.sound(c, Sound.ENTITY_DOLPHIN_JUMP, 1f, 1f);
            Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, 6);
            Fx.wave(from, 1.1, Material.BLUE_STAINED_GLASS, 7);
            Kit.dashThrough(c, dir, 5.5, 22, 1.0, e -> {
                Kit.phys(c, e, dmg);
                Fx.cut(e, Material.LIGHT_BLUE_STAINED_GLASS, 1);
                return false;
            }, () -> {
                dashUntil = 0;
                LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
                if (!bladeInDash) return;
                bladeInDash = false;
                Q q = (Q) getAbility(1); // la vague suit tout le trajet de la ruée
                q.lash(c, from, dir, Math.max(1, Kit.flatDistance(from, c.getLocation())), 1.5, q.dmg(s));
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée à travers un ennemi ou un allié visé : %.0f dégâts physiques aux ennemis traversés. 2 charges. Lame fluide lancée pendant la ruée frappe tout le trajet.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_nilah", "Apothéose", Material.CONDUIT, AbilitySlot.R,
                    new double[]{110, 95, 80}, 0, 4.5, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        /** Trois lames-fouets de 4,5 blocs qui tournent autour d'elle pendant 1 s. */
        private void whirl(Player c) {
            List<Fx.Model> arms = new ArrayList<>();
            for (int k = 0; k < 3; k++) arms.add(Fx.model(c.getLocation().add(0, 1, 0), 120 * k, 0.2, 22, whip(4.5, 0.9)));
            Kit.repeat(0, 1, 20, i -> {
                for (int k = 0; k < 3; k++) {
                    Fx.Model m = arms.get(k);
                    if (!Kit.alive(c)) { m.remove(); continue; }
                    m.move(c.getLocation().add(0, 1, 0));
                    m.pose(120 * k + 40 * (i + 1), 0, Math.min(1, 0.3 + 0.2 * i), 1);
                }
            });
        }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 15, 25, 35) + 0.10 * s.getBonusAD(); }
        private double burst(ChampionStats s) { return Kit.at(getLevel(), 125, 225, 325) + s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double tick = tick(s), burst = burst(s);
            whirlUntil = System.currentTimeMillis() + 1000;
            Kit.disarm(c, 20);
            Fx.sphere(c.getLocation().add(0, 1, 0), 1.2, Material.BLUE_STAINED_GLASS, 14);
            whirl(c);
            Kit.aura(c, 4.5, 20, 5, Material.LIGHT_BLUE_STAINED_GLASS, in -> {
                for (var e : in) { strike(c, e, tick, Source.WHIRL); Kit.slow(e, 0.10, 60); }
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.5f);
            });
            Kit.later(20, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                for (var e : Kit.enemies(c, c.getLocation(), 4.5)) {
                    strike(c, e, burst, Source.WHIRL);
                    Kit.slow(e, 0.10, 60);
                    if (!Kit.alive(e)) continue;
                    if (Kit.isChampion(e)) Fx.link(c, e, Material.LIGHT_BLUE_STAINED_GLASS, 0.18, 6); // attirée par l'eau
                    Kit.pull(e, c.getLocation(), 2.5, 10);
                }
                Fx.explode(c.getLocation(), 4.5, Material.LIGHT_BLUE_STAINED_GLASS, Material.BLUE_STAINED_GLASS);
                Fx.pillar(c.getLocation(), 1.4, 5, Material.LIGHT_BLUE_STAINED_GLASS, 14);
                Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_3, 1f, 1f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tournoie 1 s (%.0f dégâts physiques toutes les 0,25 s) puis attire tous les ennemis proches : %.0f dégâts. Soigne Nilah et ses alliés de 20 à 50%% des dégâts aux champions ; le surplus devient un bouclier.",
                    tick(s), burst(s));
        }
    }

    /** Bande au sol : montre la ligne touchée jusqu'à l'impact. */
    private static void lane(Location from, Vector dir, double length, double width, Material m, int ticks) {
        Fx.model(from, from.clone().setDirection(dir).getYaw(), 1, ticks, List.of(new Part(m, 0, 0.06, length / 2, width, 0.04, length)));
    }
}
