package fr.lolmc.champion.impl.support;

import org.bukkit.util.Vector;
import java.util.function.BooleanSupplier;
import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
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

    /**
     * Horloge posée aux pieds d'une unité, qui la suit : douze repères d'or et deux aiguilles.
     * @param speed degrés par tick de la grande aiguille (négatif : le temps recule)
     */
    private static void clock(LivingEntity e, double radius, double speed, Material glass, int ticks, BooleanSupplier on) {
        List<Part> dial = new ArrayList<>(), big = List.of(new Part(Material.GOLD_BLOCK, 0, 0.16, radius * 0.42, 0.1, 0.06, radius * 0.84), new Part(Material.GOLD_BLOCK, 0, 0.16, 0, 0.26, 0.1, 0.26)),
                small = List.of(new Part(Material.POLISHED_BLACKSTONE, 0, 0.12, radius * 0.27, 0.14, 0.06, radius * 0.54));
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6, s = i % 3 == 0 ? 0.26 : 0.14;
            dial.add(new Part(i % 3 == 0 ? Material.GOLD_BLOCK : Material.RAW_GOLD_BLOCK, radius * Math.sin(a), 0.1, radius * Math.cos(a), s, 0.1, s));
        }
        double w = radius * 1.41;
        dial.add(new Part(glass, 0, 0.05, 0, w, 0.03, w));
        Fx.Model[] m = {Fx.model(e.getLocation(), 0, 0.1, ticks + 2, dial), Fx.model(e.getLocation(), 0, 0.1, ticks + 2, big), Fx.model(e.getLocation(), 90, 0.1, ticks + 2, small)};
        BukkitTask[] task = {null};
        task[0] = Kit.repeat(1, 1, ticks, i -> {
            if (!Kit.alive(e) || !on.getAsBoolean() || e instanceof Player p && Stealth.is(p)) { for (var x : m) x.remove(); task[0].cancel(); return; }
            for (var x : m) x.move(e.getLocation());
            if (i == 0) m[0].pose(0, 0, 1, 4);
            if (i % 2 == 0) { m[1].pose(i * speed, 0, 1, 2); m[2].pose(90 + i * speed / 6, 0, 1, 2); }
        });
    }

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
        Fx.rise(a, Material.GOLD_BLOCK, 14);
        Fx.link(self, a, Material.YELLOW_STAINED_GLASS, 0.25, 12);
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
        // L'horloge s'emballe à l'envers pendant 3 s, puis une colonne de lumière le ramène
        clock(p, 2.2, -28, Material.WHITE_STAINED_GLASS, 60, () -> true);
        Fx.sphere(p.getLocation().add(0, 1, 0), 1.2, Material.YELLOW_STAINED_GLASS, 60);
        Fx.pillar(p.getLocation(), 0.8, 9, Material.WHITE_STAINED_GLASS, 60);
        Kit.later(60, () -> {
            if (!p.isOnline() || !Kit.alive(p) || !Kit.hasChampion(p) || Kit.champ(p).getHPSystem() != hp) return;
            hp.setCurrentHP(heal);
            Fx.explode(p.getLocation(), 2.2, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
            Fx.rise(p, Material.GOLD_BLOCK, 14);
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
        private Fx.Model model;
        private final List<Display> zone = new ArrayList<>(); // rayon d'explosion, collé au porteur
        private int left = 60; // ticks avant l'explosion

        Bomb(Player c, Location at, double dmg, int stun) { this.c = c; this.at = at; this.dmg = dmg; this.stun = stun; }

        /** La bombe vole en cloche pendant {@code ticks}, puis commence son compte à rebours. */
        void launch(int ticks) {
            Location from = c.getEyeLocation();
            model = Fx.model(from, 0, 0.8, ticks + 66, List.of(new Part(Material.BLACK_CONCRETE, 0, 0.4, 0, 0.6, 0.6, 0.6), new Part(Material.POLISHED_BLACKSTONE, 0, 0.4, 0, 0.45, 0.72, 0.45),
                    new Part(Material.GOLD_BLOCK, 0, 0.4, 0, 0.68, 0.12, 0.68), new Part(Material.WHITE_CONCRETE, 0, 0.4, 0.33, 0.36, 0.36, 0.04), new Part(Material.RED_CONCRETE, 0, 0.47, 0.36, 0.06, 0.18, 0.03),
                    new Part(Material.STRIPPED_OAK_WOOD, 0, 0.85, 0, 0.1, 0.25, 0.1), new Part(Material.SHROOMLIGHT, 0, 1, 0, 0.16, 0.14, 0.16)));
            Vector path = at.toVector().subtract(from.toVector());
            Kit.repeat(0, 1, ticks - 1, i -> {
                double k = (i + 1) / (double) (ticks - 1);
                model.move(from.clone().add(path.clone().multiply(k)).add(0, 1.8 * Math.sin(Math.PI * k), 0));
                if (i % 2 == 0) model.pose(i * 40, i * 30, 0.8, 2);
            });
            Kit.later(ticks, this::start);
        }
        /** Au-dessus du porteur (cachée s'il est invisible) ou au sol ; elle bat de plus en plus vite. */
        private void draw(int i) {
            boolean unseen = on instanceof Player p && Stealth.is(p);
            Location l = on == null ? at.clone() : on.getLocation().add(0, unseen ? -60 : 2.1, 0);
            model.move(l);
            int beat = i < 40 ? 10 : 4;
            if (i % beat == 0) model.pose(i * 6, 0, 1.15, beat / 2);
            else if (i % beat == beat / 2) model.pose(i * 6, 0, 0.8, beat / 2);
        }
        void start() {
            if (!Kit.hasChampion(c)) { model.remove(); return; }
            stick(1.4);
            task = Kit.repeat(2, 2, 30, i -> {
                if (done) return;
                if (on != null) {
                    if (!Kit.alive(on) || !on.getWorld().equals(at.getWorld())) { explode(false); return; } // porteur mort
                    at = on.getLocation();
                } else stick(1);
                left = 58 - 2 * i;
                if (done) return;
                if (on == null && i % 5 == 0) Kit.ring(at, 1.4, i < 20 ? Material.ORANGE_STAINED_GLASS : Material.RED_STAINED_GLASS, 10); // zone où elle se colle
                if (i == 29) explode(false);
            });
            Kit.repeat(0, 1, 60, i -> { if (!done) draw(i); });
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
            zone.addAll(Fx.ringOn(best, 3.5, Material.ORANGE_STAINED_GLASS, Math.max(2, left)));
            Bomb old = bombs.put(best.getUniqueId(), this);
            if (old != null && !old.done) old.explode(true); // deuxième bombe : la première explose et étourdit
        }
        private void explode(boolean stuns) {
            if (done) return;
            done = true;
            if (task != null) task.cancel();
            Fx.clear(zone);
            model.remove();
            if (on != null) bombs.remove(on.getUniqueId(), this);
            if (!c.isOnline() || !Kit.hasChampion(c)) return;
            Fx.explode(at, 3.5, stuns ? Material.YELLOW_STAINED_GLASS : Material.ORANGE_STAINED_GLASS, Material.GOLD_BLOCK);
            if (stuns) Fx.pillar(at, 1, 6, Material.YELLOW_STAINED_GLASS, 14);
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
            Kit.ring(at, 1.4, Material.ORANGE_STAINED_GLASS, 8);
            b.launch(8); // temps de vol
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
            clock(c, 1.6, -32, Material.LIGHT_BLUE_STAINED_GLASS, 22, () -> true); // les aiguilles reculent
            Fx.rise(c, Material.GOLD_BLOCK, 8);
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
                clock(enemy, 1.1, 3, Material.PURPLE_STAINED_GLASS, 50, () -> true); // temps ralenti
                Kit.impact(enemy, Material.PURPLE_STAINED_GLASS);
            } else {
                Player a = ally != null ? ally : c;
                Kit.speed(a, pct(), 50);
                clock(a, 1.1, 36, Material.LIGHT_BLUE_STAINED_GLASS, 50, () -> true); // temps accéléré
                Fx.rise(a, Material.LIGHT_BLUE_STAINED_GLASS, 8);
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
            clock(a, 1.5, 6, Material.YELLOW_STAINED_GLASS, 100, () -> !used[0]); // rune du temps, 5 s
            Fx.pillar(a.getLocation(), 1.2, 7, Material.YELLOW_STAINED_GLASS, 16);
            Fx.rise(a, Material.GOLD_BLOCK, 12);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Protège un allié (ou soi) 5 s : un coup fatal le met hors du temps 3 s, puis il revient avec %.0f PV.", heal(s));
        }
    }
}
