package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Zilean, valeurs du wiki LoL. */
public final class Zilean extends BaseChampion {

    // Passif Temps dans une bouteille : expérience stockée, donnée à un allié en restant accroupi
    private double bottled = 0;
    private long nextBottle = 0, giftReadyAt = 0;
    private int gifting = 0;
    private UUID giftTarget;

    private final Map<UUID, Bomb> bombs = new HashMap<>(); // bombes collées, par porteur

    // R sur soi : protection et soin

    /** PV de réserve prêtés à l'allié protégé : y toucher équivaut à un coup fatal. */

    public Zilean() {
        super("zilean", "Zilean", ChampionRole.SUPPORT,
                new ChampionStats(574, 52, 0, 24, 30, 0.658, 0, 335, 5.5, 5.5));
        getStats().setGrowthStats(96, 3, 5, 1.3, 0.0213, 0.5);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 452, 50, 11.35, 0.8);
    }

    @Override public void onTick(Player self) {
        long now = System.currentTimeMillis();
        if (now >= nextBottle) {
            if (nextBottle > 0) bottled += Kit.byStep(self, new int[]{6, 11, 16, 18}, 2, 3.5, 5, 6, 12);
            nextBottle = now + 5000;
        }
        // Accroupi en visant un allié 1,7 s, hors combat : lui donne de quoi gagner un niveau
        Player a = self.isSneaking() && now >= giftReadyAt && !hpSystem.isInCombat() ? Kit.aimedAlly(self, 8.75) : null;
        if (a == null) { gifting = 0; return; }
        var ls = Kit.champ(a).getLevelSystem();
        double need = ls.getXPToNext() - ls.getCurrentXP();
        if (need <= 0) return;
        if (bottled < need) { Kit.msg(self, String.format("⏳ Expérience stockée : %.0f / %.0f", bottled, need), NamedTextColor.GRAY); return; }
        if (!a.getUniqueId().equals(giftTarget)) { giftTarget = a.getUniqueId(); gifting = 0; }
        Kit.ring(a.getLocation(), 1, Material.GOLD_BLOCK, 6);
        if (++gifting < 7) return;
        gifting = 0;
        bottled -= need;
        giftReadyAt = now + 120_000;
        var rewards = InstanceHelper.rewardManager(self);
        rewards.grantKillXP(a, need + 0.01);
        rewards.grantKillXP(self, need);
        Kit.sound(a, Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.8f);
        Kit.msg(self, "⏳ Niveau offert à " + a.getName(), NamedTextColor.GOLD);
    }

    /** Résurrection : 3 s hors du temps, puis PV rendus. */
    private static void rewind(Player p, double heal) {
        var hp = Kit.champ(p).getHPSystem();
        hp.setCurrentHP(1);
        Kit.cleanse(p);
        Kit.untargetable(p, 60);
        Kit.stun(p, 60);
        Kit.msg(p, "⏳ Retour temporel…", NamedTextColor.GOLD);
        Kit.repeat(0, 10, 6, i -> Kit.ring(p.getLocation(), 1.5, Material.GOLD_BLOCK, 12));
        Kit.later(60, () -> {
            if (!p.isOnline() || !Kit.alive(p) || !Kit.hasChampion(p) || Kit.champ(p).getHPSystem() != hp) return;
            hp.setCurrentHP(heal);
            Kit.sound(p, Sound.ITEM_TOTEM_USE, 0.8f, 1.2f);
        });
    }

    class AA extends BasicAttackAbility {
        AA() { super("zilean", Material.CLOCK, 6.8, DamageType.MAGICAL); }
    }

    /** Bombe au sol ou collée à une unité (ennemie ou alliée), qui explose après 3 s. */
    private final class Bomb {
        private final Player c;
        private final double dmg;
        private final int stun;
        private Location at;
        private LivingEntity on;
        private boolean done = false;
        private BukkitTask task;

        Bomb(Player c, Location at, double dmg, int stun) { this.c = c; this.at = at; this.dmg = dmg; this.stun = stun; }

        void start() {
            if (!Kit.hasChampion(c)) return;
            stick(1.4);
            task = Kit.repeat(2, 2, 30, i -> {
                if (done) return;
                if (on != null) {
                    if (!Kit.alive(on) || !on.getWorld().equals(at.getWorld())) { explode(false); return; } // porteur mort
                    at = on.getLocation();
                } else stick(1);
                if (done) return;
                if (i % 5 == 0) Kit.ring(at, 0.9, i < 20 ? Material.ORANGE_STAINED_GLASS : Material.RED_STAINED_GLASS, 10);
                if (i == 29) explode(false);
            });
        }
        private void stick(double radius) {
            List<LivingEntity> near = new ArrayList<>(Kit.enemies(c, at, radius + 0.5));
            near.addAll(Kit.allies(c, at, radius + 0.5, true));
            LivingEntity best = null; double dist = Double.MAX_VALUE;
            for (var e : near) {
                double d = e.getLocation().distance(at) + (Kit.isChampion(e) ? 0 : 1); // champions d'abord
                if (d < dist) { dist = d; best = e; }
            }
            if (best == null) return;
            on = best;
            Bomb old = bombs.put(best.getUniqueId(), this);
            if (old != null && !old.done) old.explode(true); // deuxième bombe : la première explose et étourdit
        }
        private void explode(boolean stuns) {
            if (done) return;
            done = true;
            if (task != null) task.cancel();
            if (on != null) bombs.remove(on.getUniqueId(), this);
            if (!c.isOnline() || !Kit.hasChampion(c)) return;
            Kit.burst(at, Material.ORANGE_STAINED_GLASS, 3.5);
            at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.4f);
            for (var e : Kit.enemies(c, at, 3.5)) { Kit.magic(c, e, dmg); if (stuns) Kit.stun(e, stun); }
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_zilean", "Bombe à retardement", Material.TNT, AbilitySlot.Q,
                    new double[]{10, 9.5, 9, 8.5, 8}, 9, 3.5, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewCircle(9, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 115, 165, 230, 300) + 0.90 * s.getFinalAP(); }
        private double stun() { return Kit.at(getLevel(), 1.1, 1.2, 1.3, 1.4, 1.5); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAlly(c, 9);
            Location at = ally != null ? ally.getLocation() : Kit.ground(c, 9);
            Bomb b = new Bomb(c, at, dmg(s), (int) (stun() * 20));
            Kit.ring(at, 1.4, Material.ORANGE_STAINED_GLASS, 10);
            Kit.later(8, b::start); // temps de vol
            Kit.sound(c, Sound.ENTITY_TNT_PRIMED, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bombe collée à l'unité la plus proche : %.0f dégâts magiques après 3 s. Une 2e bombe sur la même unité fait exploser la 1re et étourdit %.1f s.", dmg(s), stun());
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_zilean", "Retour rapide", Material.CLOCK, AbilitySlot.W, new double[]{14, 12, 10, 8, 6}, 0, 0, DamageType.MAGICAL);
            resourceCost = 35;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            BaseAbility q = getAbility(1), e = getAbility(3);
            if (!q.isOnCooldown(c) && !e.isOnCooldown(c)) { cancelCast(); Kit.msg(c, "Aucun sort en recharge", NamedTextColor.GRAY); return; }
            q.reduceCooldown(c, 10); e.reduceCooldown(c, 10);
            refreshSlot(c, 1); refreshSlot(c, 3);
            Kit.ring(c.getLocation(), 1.2, Material.GOLD_BLOCK, 10);
            Kit.sound(c, Sound.BLOCK_BELL_RESONATE, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Réduit de 10 s la recharge de Bombe à retardement et de Distorsion temporelle.";
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_zilean", "Distorsion temporelle", Material.SUGAR, AbilitySlot.E, new double[]{15}, 6.15, 0, DamageType.MAGICAL);
            resourceCost = 50;
        }
        private double pct() { return Kit.at(getLevel(), 0.40, 0.55, 0.70, 0.85, 0.99); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAlly(c, 6.15), enemy = Kit.aimedChampion(c, 6.15);
            if (enemy != null && ally == null) {
                Kit.slow(enemy, pct(), 50);
                Kit.burst(enemy.getLocation(), Material.PURPLE_STAINED_GLASS, 1);
            } else {
                Player a = ally != null ? ally : c;
                Kit.speed(a, pct(), 50);
                Kit.burst(a.getLocation(), Material.YELLOW_STAINED_GLASS, 1);
            }
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 2,5 s : ralentit un champion ennemi, ou accélère un allié (ou soi), de %.0f%%.", pct() * 100);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_zilean", "Retour temporel", Material.TOTEM_OF_UNDYING, AbilitySlot.R,
                    new double[]{120, 90, 60}, 9.65, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{125, 150, 175};
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 600, 850, 1100) + 2 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player a = Kit.aimedAllyOrSelf(c, 9.65);
            double heal = heal(s);
            Kit.sound(a, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
            Kit.msg(a, "⏳ Protégé de la mort pendant 5 s", NamedTextColor.GOLD);
            boolean[] used = {false};
            Kit.guardDeath(a, 100, false, () -> { used[0] = true; rewind(a, heal); return true; });
            Kit.repeat(0, 10, 10, i -> { if (!used[0] && Kit.alive(a)) Kit.ring(a.getLocation(), 1, Material.GOLD_BLOCK, 12); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Protège un allié (ou soi) 5 s : un coup fatal le met hors du temps 3 s, puis il revient avec %.0f PV.", heal(s));
        }
    }
}
