package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.util.Vector;
import org.bukkit.entity.Display;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;

/** Karma, valeurs du wiki LoL. */
public final class Karma extends BaseChampion {

    // Mantra : renforce le prochain sort de base lancé dans les 8 s
    private long mantraUntil = 0;
    private final List<Display> halo = new ArrayList<>(); // visible tant que Mantra est prête

    public Karma() {
        super("karma", "Karma", ChampionRole.SUPPORT,
                new ChampionStats(630, 49, 0, 28, 30, 0.625, 0, 335, 5.25, 5.5));
        getStats().setGrowthStats(109, 3, 5, 1.3, 0.023, 0.55);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("karma", Material.EMERALD, 6.55, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 374, 40, 13, 0.8);
    }

    /** Palier de Mantra (1 à 4) : connue dès le niveau 1, elle s'améliore aux niveaux 6, 11 et 16. */
    private int tier() {
        int l = getStats().getChampionLevel();
        return l >= 16 ? 4 : l >= 11 ? 3 : l >= 6 ? 2 : 1;
    }

    @Override public void onTick(Player self) {
        // Mantra ne coûte aucun point : rang plein d'office, ses valeurs suivent tier()
        if (getLevelSystem().getAbilityRank(4) < 3) {
            getLevelSystem().getAbilityRanks()[4] = 3;
            getAbility(4).setLevel(3);
            refreshSlot(self, 4);
        }
    }

    @Override public void onDeath(Player self, Player killer) { mantraUntil = 0; Fx.clear(halo); }

    private boolean useMantra() {
        boolean on = System.currentTimeMillis() < mantraUntil;
        mantraUntil = 0;
        Fx.clear(halo);
        return on;
    }

    /** Fait avancer un modèle au même pas que le projectile (à retirer à l'impact). */
    private static void fly(Fx.Model m, Location from, Vector dir, double scale, double range, double speed) {
        Vector d = dir.clone().normalize();
        Location look = from.clone().setDirection(d);
        m.pose(look.getYaw(), look.getPitch(), scale, 1);
        Kit.repeat(0, 1, (int) Math.ceil(range / speed * 20) + 1, i -> {
            if (m.alive()) m.move(from.clone().add(d.clone().multiply(Math.min(range, (i + 1) * speed / 20))));
        });
    }

    /** Lotus de huit pétales qui s'ouvre au sol. */
    private static void lotus(Location at, double scale, Material petal, int ticks) {
        for (int k = 0; k < 4; k++) {
            float yaw = 45 * k;
            Fx.Model m = Fx.model(at, yaw, 0.05, ticks, List.of(new Fx.Part(petal, 0, 0.35, 0.9, 0.55, 0.1, 1.3, -0.5), new Fx.Part(petal, 0, 0.35, -0.9, 0.55, 0.1, 1.3, 0.5)));
            m.pose(yaw, 0, scale, 5);
            Kit.later(Math.max(6, ticks - 4), () -> m.pose(yaw, 0, 0.05, 4));
        }
    }

    /** Passif Concentration ardente : chaque champion touché réduit la recharge de Mantra de 4 s. */
    private void hit(Player c, LivingEntity e, double dmg) {
        boolean champion = Kit.isChampion(e);
        Kit.magic(c, e, dmg);
        if (champion) getAbility(4).reduceCooldown(c, 4);
    }

    class Q extends BaseAbility {
        Q() {
            super("q_karma", "Flamme intérieure", Material.BLAZE_POWDER, AbilitySlot.Q,
                    new double[]{9, 8, 7, 6, 5}, 9.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 50, 60, 70, 80};
            previewLine(9.5, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 110, 160, 210, 260) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean mantra = useMantra();
            double dmg = dmg(s) + (mantra ? Kit.at(tier(), 40, 100, 160, 220) + 0.30 * s.getFinalAP() : 0);
            double field = Kit.at(tier(), 40, 130, 220, 310) + 0.50 * s.getFinalAP();
            Material core = mantra ? Material.GOLD_BLOCK : Material.EMERALD_BLOCK, glow = mantra ? Material.ORANGE_STAINED_GLASS : Material.LIME_STAINED_GLASS;
            double size = mantra ? 1.4 : 0.9;
            Fx.Model flame = Fx.model(c.getEyeLocation(), 0, size, 16, List.of(new Fx.Part(core, 0, 0, 0.2, 0.45, 0.45, 0.6), new Fx.Part(glow, 0, 0, 0, 0.8, 0.8, 0.9, 0.78),
                    new Fx.Part(glow, 0, 0, -0.7, 0.5, 0.5, 0.8), new Fx.Part(core, 0, 0, -1.2, 0.2, 0.2, 0.7)));
            fly(flame, c.getEyeLocation(), c.getEyeLocation().getDirection(), size, 9.5, 17);
            Kit.shot(c, 9.5, mantra ? 0.8 : 0.6, 17, false, null, null, (hits, at) -> {
                flame.remove();
                if (hits.isEmpty() && !mantra) return;
                Location center = hits.isEmpty() ? at.clone().subtract(0, 1.5, 0) : hits.get(0).getLocation();
                Fx.explode(center, 2.8, glow, core);
                for (var e : Kit.enemies(c, center, 2.8)) { hit(c, e, dmg); Kit.slow(e, 0.40, 30); }
                if (!mantra) return;
                lotus(center, 1.8, Material.ORANGE_STAINED_GLASS, 30);
                Kit.zone(c, center, 2.8, 30, 5, Material.ORANGE_STAINED_GLASS, in -> { for (var e : in) Kit.slow(e, 0.50, 10); });
                Kit.later(30, () -> {
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    Fx.explode(center, 2.8, Material.ORANGE_STAINED_GLASS, Material.GOLD_BLOCK);
                    Fx.pillar(center, 1.6, 4, Material.YELLOW_STAINED_GLASS, 12);
                    for (var e : Kit.enemies(c, center, 2.8)) hit(c, e, field);
                });
            });
            Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 1f, mantra ? 0.7f : 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Explose sur le premier ennemi : %.0f dégâts magiques et ralentissement de 40%% (1,5 s). Mantra : %.0f dégâts en plus, puis une zone ralentit de 50%% et inflige %.0f dégâts.",
                    dmg(s), Kit.at(tier(), 40, 100, 160, 220) + 0.30 * s.getFinalAP(), Kit.at(tier(), 40, 130, 220, 310) + 0.50 * s.getFinalAP());
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_karma", "Volonté concentrée", Material.LEAD, AbilitySlot.W,
                    new double[]{12, 12, 12, 12, 12}, 6.75, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 65, 90, 115, 140) + 0.45 * s.getFinalAP(); }
        private void renew(Player c, ChampionStats s) { Fx.rise(c, Material.LIME_STAINED_GLASS, 10); Kit.heal(c, c, Kit.missingHp(c) * (0.17 + 0.0001 * s.getFinalAP())); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 7.4);
            if (e == null || Kit.isMinion(e)) { cancelCast(); Kit.msg(c, "Vise un champion ou un monstre", NamedTextColor.GRAY); return; }
            boolean mantra = useMantra();
            double dmg = dmg(s);
            int root = (int) (Kit.at(getLevel(), 32, 34, 36, 38, 40) + (mantra ? Kit.at(tier(), 10, 15, 20, 25) : 0));
            hit(c, e, dmg);
            Kit.reveal(c, e, 40);
            if (mantra) renew(c, s);
            Kit.sound(c, Sound.BLOCK_CHAIN_PLACE, 1f, 1.2f);
            BukkitTask[] tether = new BukkitTask[1];
            tether[0] = Kit.repeat(1, 2, 20, i -> {
                boolean dead = !Kit.alive(e);
                if (!Kit.alive(c) || dead || !c.getWorld().equals(e.getWorld()) || c.getLocation().distance(e.getLocation()) > 8.9) {
                    tether[0].cancel();
                    if (mantra && Kit.alive(c) && dead) renew(c, s); // la cible est morte : second soin quand même
                    return;
                }
                Material glow = mantra ? Material.ORANGE_STAINED_GLASS : Material.LIME_STAINED_GLASS;
                if (i % 2 == 0) { // par petits bouts : le lien disparaît dès qu'il casse
                    Fx.link(c, e, glow, 0.22, 5);
                    Fx.link(c, e, mantra ? Material.GOLD_BLOCK : Material.EMERALD_BLOCK, 0.08, 5);
                }
                if (i < 19) return;
                hit(c, e, dmg);
                Kit.root(e, root);
                Fx.ringOn(e, 0.9, glow, root);
                Fx.wave(e.getLocation(), 1.6, glow, 8);
                Kit.reveal(c, e, root);
                if (mantra) renew(c, s);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lien de 2 s : %.0f dégâts magiques, puis autant et une immobilisation de %.1f s s'il tient. Mantra : immobilise plus longtemps et rend deux fois %.0f%% des PV manquants.",
                    dmg(s), Kit.at(getLevel(), 1.6, 1.7, 1.8, 1.9, 2.0), 17 + 0.01 * s.getFinalAP());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_karma", "Exaltation", Material.SHIELD, AbilitySlot.E,
                    new double[]{10, 9.5, 9, 8.5, 8}, 8, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 80, 130, 180, 230, 280) + 0.60 * s.getFinalAP(); }
        private double bonus(ChampionStats s) { return Kit.at(tier(), 45, 85, 125, 165) + 0.45 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAllyOrSelf(c, 8.65);
            boolean mantra = useMantra();
            Kit.shield(c, ally, shield(s) + (mantra ? bonus(s) : 0), 50);
            Kit.speed(ally, 0.40, 40);
            Fx.shield(ally, mantra ? Material.ORANGE_STAINED_GLASS : Material.LIME_STAINED_GLASS, 50);
            Fx.rise(ally, Material.LIME_STAINED_GLASS, 8);
            if (mantra) {
                Fx.wave(ally.getLocation(), 7, Material.LIME_STAINED_GLASS, 10);
                for (Player p : Kit.allies(c, ally.getLocation(), 7, true)) {
                    if (p.equals(ally)) continue;
                    Kit.shield(c, p, bonus(s), 50);
                    Fx.shield(p, Material.LIME_STAINED_GLASS, 50);
                    Kit.speed(p, 0.15, 40);
                }
            }
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Protège un allié (ou Karma) : bouclier de %.0f (2,5 s) et +40%% de vitesse (2 s). Mantra : bouclier renforcé de %.0f, partagé aux alliés proches avec +15%% de vitesse.", shield(s), bonus(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_karma", "Mantra", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{40, 38, 36}, 0, 0, DamageType.MAGICAL);
        }
        @Override public double getCurrentCooldown(ChampionStats s) {
            return Kit.at(tier(), 40, 38, 36, 34) * (s == null ? 1 : s.getUltimateCooldownMultiplier());
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            mantraUntil = System.currentTimeMillis() + 8000;
            Fx.clear(halo);
            halo.addAll(Fx.ringOn(c, 0.9, Material.GOLD_BLOCK, 160));
            halo.addAll(Fx.itemOn(c, Material.NETHER_STAR, 2.75, 0.8, 160));
            lotus(c.getLocation(), 1.2, Material.ORANGE_STAINED_GLASS, 24);
            Kit.msg(c, "Mantra : prochain sort renforcé (8 s)", NamedTextColor.GOLD);
            Kit.sound(c, Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Renforce le prochain sort de base lancé dans les 8 s. Connue dès le niveau 1, s'améliore aux niveaux 6, 11 et 16. Chaque champion touché par un sort réduit sa recharge de 4 s.";
        }
    }
}
