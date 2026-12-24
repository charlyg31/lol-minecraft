package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.util.VisualEffectUtil;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Diana, valeurs du wiki LoL. */
public final class Diana extends BaseChampion {

    private double passiveSpeed = 0;   // vitesse d'attaque du passif actuellement appliquée
    private long hastedUntil = 0;      // passif triplé après un sort
    private int hits = 0;
    private long hitsUntil = 0;
    private final Map<UUID, Long> moonlight = new HashMap<>(); // cible → fin du Clair de lune

    public Diana() {
        super("diana", "Diana", ChampionRole.JUNGLE,
                new ChampionStats(640, 57, 0, 31, 32, 0.625, 0, 345, 1.5, 6.5));
        getStats().setGrowthStats(109, 3, 4.3, 2.05, 0.0225, 0.85);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6.5, ResourceSystem.ResourceType.MANA, 375, 25, 8, 0.8);
    }

    // ── Passif : Lame sélène ──

    private void updateSpeed(Player c) {
        double v = Kit.byLevel(c, 0.15, 0.35) * (System.currentTimeMillis() < hastedUntil ? 3 : 1);
        if (Math.abs(v - passiveSpeed) < 1e-9) return;
        getStats().addBonusAttackSpeed(v - passiveSpeed);
        passiveSpeed = v;
    }
    @Override public void onTick(Player c) { updateSpeed(c); }
    @Override public void onAbilityCast(Player c, int slot) {
        hastedUntil = System.currentTimeMillis() + 5000;
        updateSpeed(c);
    }

    private boolean moonlit(LivingEntity e) { return moonlight.getOrDefault(e.getUniqueId(), 0L) > System.currentTimeMillis(); }

    class AA extends BasicAttackAbility {
        AA() { super("diana", Material.DIAMOND_HOE, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (now > hitsUntil) hits = 0;
            hitsUntil = now + 5000;
            if (++hits < 3) return;
            hits = 0;
            double d = Kit.byLevel(c, 20, 220) + 0.50 * s.getFinalAP();
            Set<LivingEntity> all = new HashSet<>(Kit.enemies(c, t.getLocation(), 2.4));
            all.add(t);
            for (LivingEntity e : all) Kit.magic(c, e, Kit.isMonster(e) ? d * 2.7 : d);
            Kit.burst(t.getLocation(), Material.LIGHT_BLUE_STAINED_GLASS, 1.8);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.5f);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_diana", "Croissant lunaire", Material.CLOCK, AbilitySlot.Q,
                    new double[]{8, 7.5, 7, 6.5, 6}, 9, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewCircle(9, 1.85);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 105, 140, 175, 210) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location from = c.getLocation(), to = Kit.ground(c, 9);
            double dist = Math.max(1, from.distance(to));
            Vector f = Kit.toward(from, to), a = from.toVector(), b = to.toVector();
            // Arc de cercle : part sur la droite et revient sur le point visé
            Vector mid = a.clone().midpoint(b).add(new Vector(-f.getZ(), 0, f.getX()).multiply(dist * 0.5));
            int n = (int) Math.max(5, Math.round(dist * 1.2 / 19 * 20));
            Set<UUID> hit = new HashSet<>();
            Location[] prev = {from.clone().add(0, 1, 0)};
            BukkitTask[] task = new BukkitTask[1];
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.5f);
            task[0] = Kit.repeat(4, 1, n, i -> {
                double u = (i + 1) / (double) n;
                Location p = a.clone().multiply((1 - u) * (1 - u)).add(mid.clone().multiply(2 * u * (1 - u)))
                        .add(b.clone().multiply(u * u)).toLocation(from.getWorld()).add(0, 1, 0);
                if (!c.isOnline() || fr.lolmc.champion.impl.mid.Yasuo.blocksProjectile(c, prev[0], p)) { task[0].cancel(); return; }
                prev[0] = p;
                boolean end = i == n - 1;
                VisualEffectUtil.impact(p.getWorld(), p, Material.LIGHT_BLUE_STAINED_GLASS, 0.6f, 8L);
                if (end) Kit.burst(to, Material.LIGHT_BLUE_STAINED_GLASS, 1.85);
                for (LivingEntity e : Kit.enemies(c, p, end ? 1.85 : 1.1)) {
                    if (!hit.add(e.getUniqueId())) continue;
                    moonlight.put(e.getUniqueId(), System.currentTimeMillis() + 3000);
                    Kit.reveal(c, e, 60);
                    Kit.magic(c, e, dmg);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rayon en arc de cercle : %.0f dégâts magiques, révèle et marque les ennemis du Clair de lune (3 s).", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_diana", "Corps célestes", Material.PRISMARINE_CRYSTALS, AbilitySlot.W,
                    new double[]{15, 13.5, 12, 10.5, 9}, 0, 2, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double shield(ChampionStats s) {
            return Kit.at(getLevel(), 45, 60, 75, 90, 105) + 0.30 * s.getFinalAP() + 0.14 * s.getBonusHP();
        }
        private double orb(ChampionStats s) { return Kit.at(getLevel(), 20, 32, 44, 56, 68) + 0.18 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double shield = shield(s), orb = orb(s);
            Kit.shield(c, c, shield, 100);
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
            int[] orbs = {3};
            Kit.repeat(2, 3, 33, i -> {
                if (orbs[0] <= 0 || !Kit.alive(c) || !Kit.hasChampion(c)) return;
                for (int k = 0; k < orbs[0]; k++) { // orbes en rotation
                    double ang = i * 0.5 + k * 2 * Math.PI / 3;
                    VisualEffectUtil.impact(c.getWorld(), c.getLocation().add(Math.cos(ang) * 1.6, 1, Math.sin(ang) * 1.6),
                            Material.SEA_LANTERN, 0.3f, 4L);
                }
                var l = Kit.enemies(c, c.getLocation(), 2.4);
                if (l.isEmpty()) return;
                orbs[0]--;
                for (LivingEntity e : l) { Kit.magic(c, e, orb); Kit.impact(e, Material.LIGHT_BLUE_STAINED_GLASS); }
                if (orbs[0] == 0) Kit.shield(c, c, shield, 100); // les 3 orbes ont explosé : 2e bouclier
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f (5 s) et 3 orbes qui explosent au contact : %.0f dégâts magiques chacun. Si les 3 explosent, le bouclier est accordé une 2e fois.", shield(s), orb(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_diana", "Rush lunaire", Material.ENDER_PEARL, AbilitySlot.E,
                    new double[]{22, 20, 18, 16, 14}, 8.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 70, 90, 110, 130) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 8.9);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            boolean lit = moonlit(e);
            if (lit) moonlight.clear(); // le Clair de lune disparaît de tous les ennemis
            Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.5f);
            Kit.dashTo(c, e, 20, () -> {
                Kit.magic(c, e, dmg);
                Kit.impact(e, Material.WHITE_STAINED_GLASS);
            });
            if (lit) Kit.later(1, () -> reduceCooldown(c, getRemainingCooldown(c) - 0.25));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fonce sur un ennemi : %.0f dégâts magiques. S'il porte le Clair de lune, la recharge tombe à 0,25 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_diana", "Attraction lunaire", Material.END_CRYSTAL, AbilitySlot.R,
                    new double[]{100, 90, 80}, 0, 4.75, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 300, 400) + 0.60 * s.getFinalAP(); }
        private double extra(ChampionStats s) { return Kit.at(getLevel(), 35, 60, 85) + 0.15 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double base = dmg(s), extra = extra(s), slow = Kit.at(getLevel(), 0.40, 0.50, 0.60);
            Kit.ring(c.getLocation(), 4.75, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 0.7f);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                int champs = 0;
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 4.75)) {
                    if (Kit.isChampion(e)) champs++;
                    Kit.reveal(c, e, 40);
                    Kit.pull(e, c.getLocation(), 2.25, 12);
                    Kit.slow(e, slow, 40);
                }
                if (champs == 0) return; // le faisceau ne tombe que si un champion est attiré
                double dmg = base + extra * Math.min(4, champs - 1);
                Kit.later(20, () -> {
                    if (!Kit.alive(c)) return;
                    Kit.burst(c.getLocation(), Material.WHITE_STAINED_GLASS, 4.75);
                    Kit.ring(c.getLocation(), 4.75, Material.WHITE_STAINED_GLASS, 10);
                    Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1f, 1.4f);
                    for (LivingEntity e : Kit.enemies(c, c.getLocation(), 4.75)) Kit.magic(c, e, dmg);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Attire les ennemis proches et les ralentit de %.0f%% (2 s). Si un champion est attiré, un faisceau inflige 1 s plus tard %.0f dégâts magiques, +%.0f par champion supplémentaire.",
                    Kit.at(getLevel(), 40, 50, 60), dmg(s), extra(s));
        }
    }
}
