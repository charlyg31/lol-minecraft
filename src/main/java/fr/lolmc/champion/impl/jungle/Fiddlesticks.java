package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Fiddlesticks, valeurs du wiki LoL. */
public final class Fiddlesticks extends BaseChampion {

    private static final String EFFIGY = "Épouvantail";

    // Passif Épouvantable épouvantail : immobile hors combat, il passe pour une de ses effigies.
    // Passif de Terreur : caché ou déguisé, son prochain sort effraie.
    private Location lastPos;
    private int stillTicks = 0, unseenTicks = 0;
    private long lastCombat = 0, fearReadyUntil = 0, nextEffigy = 0;
    private boolean disguised = false;
    private final Map<UUID, Long> feared = new HashMap<>(); // cible → fin de l'immunité à une nouvelle peur

    public Fiddlesticks() {
        super("fiddlesticks", "Fiddlesticks", ChampionRole.JUNGLE,
                new ChampionStats(650, 55, 0, 34, 30, 0.625, 0, 335, 6.1, 5.5));
        getStats().setGrowthStats(106, 2.65, 4.7, 1.3, 0.0211, 0.6);
        setLolAttackRange(480);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 500, 28, 8, 0.8);
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        Location at = c.getLocation();
        boolean calm = now - lastCombat > 2250;
        boolean still = lastPos != null && lastPos.getWorld().equals(at.getWorld()) && lastPos.distanceSquared(at) < 0.01;
        lastPos = at;
        stillTicks = still && calm ? stillTicks + 5 : 0;
        boolean seen = false;
        for (Player p : Kit.enemyChampions(c, at, 40)) if (Kit.alive(p) && p.canSee(c)) { seen = true; break; }
        unseenTicks = !seen && calm ? unseenTicks + 5 : 0;

        boolean was = disguised;
        disguised = stillTicks >= 45;
        if (disguised && !was) {
            Kit.msg(c, "🎃 Tu ressembles à un épouvantail", NamedTextColor.GOLD);
            placeEffigy(c, now);
        }
        // Courte marge après avoir été repéré
        if (disguised || unseenTicks >= 45) {
            if (now > fearReadyUntil && Kit.rank(c, 1) > 0) Kit.msg(c, "😱 Ton prochain sort effraie", NamedTextColor.DARK_PURPLE);
            fearReadyUntil = now + 1000;
        }
    }

    /** Laisse une effigie qui lui ressemble et révèle les ennemis proches (2 au plus). */
    private void placeEffigy(Player c, long now) {
        if (now < nextEffigy) return;
        nextEffigy = now + 60000;
        List<Summon> old = Summon.of(c, EFFIGY);
        for (int i = 0; i <= old.size() - 2; i++) old.get(i).end();
        int[] n = {0};
        Summon s = Summon.of(c, c.getLocation(), WitherSkeleton.class, EFFIGY).hp(150).fixed().life(2400).onTick(x -> {
            if (n[0]++ % 4 == 0) for (Player p : Kit.enemyChampions(c, x.location(), 9)) Kit.reveal(c, p, 25);
        }).spawn();
        if (s.mob().getEquipment() != null) s.mob().getEquipment().setHelmet(new org.bukkit.inventory.ItemStack(Material.CARVED_PUMPKIN));
    }

    @Override public void onAbilityCast(Player c, int slot) { lastCombat = System.currentTimeMillis(); fearReadyUntil = 0; }
    @Override public void onDamageTaken(Player c, Player attacker, double taken, boolean ability) { lastCombat = System.currentTimeMillis(); }
    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) { lastCombat = System.currentTimeMillis(); }

    private boolean fearReady() { return System.currentTimeMillis() < fearReadyUntil; }
    private int fearTicks(Player c) { return (int) Kit.at(Kit.rank(c, 1), 24, 28, 32, 36, 40); }
    private boolean recentlyFeared(LivingEntity t) { return feared.getOrDefault(t.getUniqueId(), 0L) > System.currentTimeMillis(); }

    /** Effraie la cible, sauf si elle l'a déjà été récemment. */
    private void scare(Player c, LivingEntity t) {
        if (Kit.rank(c, 1) <= 0 || recentlyFeared(t)) return;
        feared.values().removeIf(u -> u < System.currentTimeMillis());
        feared.put(t.getUniqueId(), System.currentTimeMillis() + (long) (getAbility(1).getCurrentCooldown(getStats()) * 1000));
        Kit.fear(t, c.getLocation(), fearTicks(c));
    }

    class AA extends BasicAttackAbility {
        AA() { super("fiddlesticks", Material.IRON_HOE, 6.1, DamageType.MAGICAL); }
    }

    class Q extends BaseAbility {
        private static final double[] PCT = {0.04, 0.045, 0.05, 0.055, 0.06}, MIN = {40, 60, 80, 100, 120};
        Q() {
            super("q_fiddlesticks", "Terreur", Material.CARVED_PUMPKIN, AbilitySlot.Q,
                    new double[]{15, 14.5, 14, 13.5, 13}, 5.75, 0, DamageType.MAGICAL);
            resourceCost = 65;
        }
        private double pct(ChampionStats s) { return Kit.at(getLevel(), PCT) + 0.03 * s.getFinalAP() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 6.4);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            double pct = pct(s), min = Kit.at(getLevel(), MIN);
            Kit.later(7, () -> {
                if (!Kit.alive(c) || !Kit.alive(e)) return;
                Kit.homing(c, e, 22, Material.CARVED_PUMPKIN, () -> {
                    int mult = recentlyFeared(e) ? 2 : 1; // déjà effrayée : dégâts doublés, pas de nouvelle peur
                    double dmg = Math.max(min, pct * Kit.hp(e)) * mult;
                    if (Kit.isMonster(e)) dmg = Math.min(400, dmg);
                    scare(c, e);
                    Kit.magic(c, e, dmg);
                });
                Kit.sound(c, Sound.ENTITY_WITCH_CELEBRATE, 1f, 0.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Effraie la cible %.1f s et inflige %.1f%% de ses PV actuels (au moins %.0f) en dégâts magiques, doublés si elle a déjà eu peur. "
                    + "Passif : caché ou déguisé hors combat, ton prochain sort effraie.",
                    Kit.at(getLevel(), 1.2, 1.4, 1.6, 1.8, 2.0), pct(s) * 100, Kit.at(getLevel(), MIN));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_fiddlesticks", "Moisson fructueuse", Material.WHEAT, AbilitySlot.W,
                    new double[]{10, 9.5, 9, 8.5, 8}, 0, 6.5, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
        }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 15, 22.5, 30, 37.5, 45) + 0.1125 * s.getFinalAP(); }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            List<LivingEntity> linked = new ArrayList<>(Kit.enemies(c, c.getLocation(), 6.5));
            if (linked.isEmpty()) { cancelCast(); Kit.msg(c, "Aucun ennemi à portée", NamedTextColor.GRAY); return; }
            double dmg = tick(s), missing = Kit.at(getLevel(), 0.12, 0.145, 0.17, 0.195, 0.22);
            double healPct = Kit.at(getLevel(), 0.25, 0.325, 0.40, 0.475, 0.55);
            if (fearReady()) for (var e : linked) scare(c, e);
            BukkitTask[] task = new BukkitTask[1];
            task[0] = Kit.channel(c, 40, 5, true, i -> {
                linked.removeIf(e -> !Kit.isEnemy(c, e) || !e.getWorld().equals(c.getWorld())
                        || e.getLocation().distance(c.getLocation()) > 7.75);
                if (linked.isEmpty()) { task[0].cancel(); refund(c); return; } // plus personne à moissonner
                double heal = 0;
                for (var e : new ArrayList<>(linked)) {
                    double d = dmg;
                    if (i == 7) {
                        d += missing * Kit.missingHp(e);
                        if (Kit.isMonster(e)) d = Math.min(400, d);
                    }
                    heal += d * (Kit.isMonster(e) ? 0.45 : Kit.isMinion(e) ? 0.15 : healPct);
                    Kit.beam(c.getLocation().add(0, 1, 0), e.getLocation().toVector().subtract(c.getLocation().toVector()),
                            e.getLocation().distance(c.getLocation()), Material.RED_STAINED_GLASS, 4);
                    Kit.magic(c, e, d);
                }
                Kit.heal(c, c, heal);
                Kit.sound(c, Sound.ENTITY_WITCH_DRINK, 0.8f, 0.6f);
            }, done -> { if (done) refund(c); });
        }
        private void refund(Player c) { reduceCooldown(c, getRemainingCooldown(c) * 0.60); }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Canalise 2 s et draine les ennemis proches : %.0f dégâts magiques, puis %.1f%% de leurs PV manquants à la fin. "
                            + "Soigne %.1f%% des dégâts contre les champions. Menée à terme : 60%% de la recharge rendue.",
                    tick(s) * 8, Kit.at(getLevel(), 12, 14.5, 17, 19.5, 22), Kit.at(getLevel(), 25, 32.5, 40, 47.5, 55));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_fiddlesticks", "Fauchaison", Material.NETHERITE_HOE, AbilitySlot.E,
                    new double[]{10, 9, 8, 7, 6}, 8.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
            previewCircle(8.5, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 105, 140, 175, 210) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            boolean fear = fearReady();
            Location at = Kit.ground(c, 8.5);
            Kit.blast(c, at, 2, 8, Material.BLACK_STAINED_GLASS, hit -> {
                for (var e : hit) {
                    if (fear) scare(c, e);
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, slow, 25);
                    if (Kit.flatDistance(at, e.getLocation()) <= 1.1) Kit.silence(e, 25);
                }
                c.getWorld().playSound(at, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coup de faux : %.0f dégâts magiques et ralentissement de %.0f%% (1,25 s). Au centre : réduit au silence 1,25 s.",
                    dmg(s), Kit.at(getLevel(), 30, 35, 40, 45, 50));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_fiddlesticks", "Rafale de corbeaux", Material.FEATHER, AbilitySlot.R,
                    new double[]{140, 110, 80}, 8, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(8, 6);
        }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 37.5, 62.5, 87.5) + 0.125 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location dest = Kit.ground(c, 8);
            double dmg = tick(s);
            boolean fear = fearReady();
            Kit.channel(c, 30, 10, true, i -> Kit.ring(c.getLocation(), 1.5, Material.BLACK_CONCRETE, 12), done -> {
                if (!done) return;
                Kit.blinkTo(c, dest);
                Kit.sound(c, Sound.ENTITY_PHANTOM_SWOOP, 1f, 0.5f);
                Set<UUID> met = new HashSet<>();
                Kit.aura(c, 6, 100, 5, Material.BLACK_CONCRETE, hit -> {
                    for (var e : hit) {
                        if (fear && met.add(e.getUniqueId())) scare(c, e);
                        Kit.magic(c, e, dmg);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Canalise 1,5 s, apparaît au point visé et déchaîne des corbeaux pendant 5 s : %.0f dégâts magiques par seconde autour de lui.", tick(s) * 4);
        }
    }
}
