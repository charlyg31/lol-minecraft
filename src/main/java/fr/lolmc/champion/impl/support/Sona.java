package fr.lolmc.champion.impl.support;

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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/** Sona, valeurs du wiki LoL. */
public final class Sona extends BaseChampion {

    // Accelerando : 0,5 d'accélération des sorts de base par cumul (120 au plus)
    private int accelerando = 0;
    // Accord de puissance : 3 sorts de base, puis une attaque renforcée selon le dernier sort
    private int chord = 0, lastSong = 0;
    private long lastSongAt = 0;
    // Une seule aura à la fois
    private int auraId = 0;
    private List<Display> auraRing, chordRing; // cercles qui la suivent : mélodie en cours, accord prêt
    // Bonus d'Hymne à la bravoure sur la prochaine attaque de Sona
    private double hymn = 0;
    private long hymnUntil = 0;
    // Mélodie de vélocité : au moins 3 s, puis prend fin si elle est blessée
    private long songStart = 0, songUntil = 0;

    public Sona() {
        super("sona", "Sona", ChampionRole.SUPPORT,
                new ChampionStats(550, 49, 0, 26, 30, 0.644, 0, 325, 5.5, 5.5));
        getStats().setGrowthStats(91, 3, 4.2, 1.3, 0.023, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 340, 45, 11.5, 0.4);
    }

    private double byLvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }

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
    private static Material color(int song) {
        return song == 1 ? Material.BLUE_STAINED_GLASS : song == 2 ? Material.LIME_STAINED_GLASS : Material.PURPLE_STAINED_GLASS;
    }
    private void clearAura() { if (auraRing != null) { Fx.clear(auraRing); auraRing = null; } }
    private void clearChord() { if (chordRing != null) { Fx.clear(chordRing); chordRing = null; } }
    /** Accord prêt : petit cercle à ses pieds, de la couleur du dernier sort. */
    private void showChord(Player c) {
        clearChord();
        chordRing = Fx.ringOn(c, 0.9, color(lastSong), 400);
        chordRing.addAll(Fx.itemOn(c, Material.NOTE_BLOCK, 2.7, 0.5, 400));
    }

    private void accelerate(Player c) {
        if (accelerando >= 120) { getAbility(4).reduceCooldown(c, 1.5); return; }
        accelerando++;
        getStats().addBonusAbilityHaste(0.5);
        getStats().addUltimateHaste(-0.5); // les sorts de base seulement
        if (accelerando % 20 == 0) Kit.msg(c, "🎵 Accelerando " + accelerando + "/120", NamedTextColor.AQUA);
    }

    /** Aura de 3 s qui suit Sona : chaque allié touché reçoit une fois le bonus de la mélodie. */
    private void aura(Player c, Material color, Consumer<Player> bonus) {
        int id = ++auraId;
        Set<UUID> tagged = new HashSet<>();
        clearAura();
        auraRing = Fx.ringOn(c, 4, color, 60);
        Fx.wave(c.getLocation(), 4, color, 10);
        Fx.orbit(c, Material.JUKEBOX, 2, 1.1, 20);
        Kit.repeat(0, 5, 12, i -> {
            if (id != auraId || !Kit.alive(c) || !Kit.hasChampion(c)) return;
            for (Player p : Kit.allies(c, c.getLocation(), 4, true)) if (tagged.add(p.getUniqueId())) {
                bonus.accept(p);
                if (!p.equals(c) && !Stealth.is(p)) Fx.rise(p, color, 6);
            }
        });
    }

    @Override public void onAbilityCast(Player self, int slot) {
        if (slot > 3) return;
        lastSong = slot;
        lastSongAt = System.currentTimeMillis();
        if (chord < 3 && ++chord == 3) Kit.msg(self, "🎶 Accord de puissance prêt !", NamedTextColor.GOLD);
        if (chord == 3) showChord(self);
    }

    @Override public void onTick(Player self) {
        if (chord == 3 && lastSong > 0 && (chordRing == null || chordRing.isEmpty() || !chordRing.getFirst().isValid())
                && !Stealth.is(self) && Kit.alive(self)) showChord(self);
        if (System.currentTimeMillis() < songUntil) Kit.speed(self, 0.20 + 0.02 * getStats().getFinalAP() / 100, 5);
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        songUntil = Math.min(songUntil, Math.max(System.currentTimeMillis(), songStart + 3000));
    }
    @Override public void onDeath(Player self, Player killer) { auraId++; clearAura(); clearChord(); songUntil = 0; hymnUntil = 0; }

    class AA extends BasicAttackAbility {
        AA() { super("sona", Material.NOTE_BLOCK, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (System.currentTimeMillis() < hymnUntil) { hymnUntil = 0; Kit.magic(c, t, hymn); }
            if (chord < 3) return;
            chord = 0;
            clearChord();
            double ap = s.getFinalAP();
            Kit.magic(c, t, lastSong == 1 ? byLvl(30, 360) + 0.30 * ap : byLvl(20, 240) + 0.20 * ap);
            if (lastSong == 2 && t instanceof Player p) LolPlugin.getInstance().getSummonerSpellManager().exhaust(p, 3000);
            if (lastSong == 3) Kit.slow(t, Math.min(0.99, 0.50 + 0.04 * ap / 100), 40);
            Fx.explode(t.getLocation(), 1.3, color(lastSong), Material.GOLD_BLOCK);
            Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 0.8f);
        }
    }

    /** Sort de base : les autres mélodies attendent 0,5 s. */
    abstract class Song extends BaseAbility {
        Song(String id, String name, Material icon, AbilitySlot slot, double cd, double radius) {
            super(id, name, icon, slot, new double[]{cd, cd, cd, cd, cd}, 0, radius, DamageType.MAGICAL);
        }
        @Override public final void cast(Player c, ChampionStats s, Player t) {
            if (System.currentTimeMillis() - lastSongAt < 500) { cancelCast(); return; }
            play(c, s);
        }
        protected abstract void play(Player c, ChampionStats s);
    }

    class Q extends Song {
        Q() {
            super("q_sona", "Hymne à la bravoure", Material.BLUE_DYE, AbilitySlot.Q, 8, 8.25);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 85, 120, 155, 190) + 0.40 * s.getFinalAP(); }
        private double bonus(ChampionStats s) { return Kit.at(getLevel(), 10, 15, 20, 25, 30) + 0.10 * s.getFinalAP(); }
        @Override protected void play(Player c, ChampionStats s) {
            double dmg = dmg(s), bonus = bonus(s);
            List<LivingEntity> near = new ArrayList<>(Kit.enemies(c, c.getLocation(), 8.25));
            near.removeIf(e -> !c.canSee(e));
            near.sort(java.util.Comparator.comparing((LivingEntity e) -> !Kit.isChampion(e))
                    .thenComparingDouble(e -> e.getLocation().distanceSquared(c.getLocation())));
            for (var e : near.subList(0, Math.min(2, near.size())))
                Kit.homing(c, e, 13, Material.SOUL_LANTERN, () -> {
                    Kit.magic(c, e, dmg);
                    Fx.sphere(e.getLocation().add(0, 1, 0), 0.9, Material.BLUE_STAINED_GLASS, 9);
                    Kit.impact(e, Material.LIGHT_BLUE_STAINED_GLASS);
                    if (Kit.isChampion(e)) accelerate(c);
                });
            aura(c, Material.BLUE_STAINED_GLASS, p -> {
                if (p.equals(c)) { hymn = bonus; hymnUntil = System.currentTimeMillis() + 5000; return; }
                // N'écrase pas une attaque déjà renforcée par un sort de l'allié
                if (!EmpoweredAttack.isArmed(p.getUniqueId()))
                    EmpoweredAttack.arm(p, 5000, (a, e, normal) -> { Kit.magic(a, e, bonus); return false; });
            });
            Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_HARP, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts magiques à 2 ennemis proches (champions d'abord). Aura : la prochaine attaque des alliés inflige +%.0f dégâts magiques.", dmg(s), bonus(s));
        }
    }

    class W extends Song {
        W() {
            super("w_sona", "Aria de persévérance", Material.GREEN_DYE, AbilitySlot.W, 10, 10);
            resourceCosts = new double[]{80, 85, 90, 95, 100};
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 30, 45, 60, 75, 90) + 0.30 * s.getFinalAP(); }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 25, 45, 65, 85, 105) + 0.25 * s.getFinalAP(); }
        @Override protected void play(Player c, ChampionStats s) {
            double heal = heal(s), shield = shield(s), needed = Kit.at(getLevel(), 25, 45, 65, 85, 105);
            Player hurt = null;
            for (Player p : Kit.allies(c, c.getLocation(), 10, false))
                if (Kit.missingHp(p) > 1 && (hurt == null || Kit.hpRatio(p) < Kit.hpRatio(hurt))) hurt = p;
            Kit.heal(c, c, heal);
            Fx.rise(c, Material.LIME_STAINED_GLASS, 8);
            if (hurt != null) {
                Player ally = hurt;
                Kit.homing(c, ally, 13, Material.LIME_STAINED_GLASS, () -> { Kit.heal(c, ally, heal); if (!Stealth.is(ally)) Fx.rise(ally, Material.LIME_STAINED_GLASS, 10); accelerate(c); });
            }
            aura(c, Material.LIME_STAINED_GLASS, p -> {
                Kit.shield(c, p, shield, 30);
                Fx.shield(p, Material.LIME_STAINED_GLASS, 30);
                if (p.equals(c)) return;
                double full = Kit.stats(p).getShield();
                Kit.later(28, () -> { // assez de dégâts absorbés : un cumul
                    if (Kit.hasChampion(p) && Kit.hasChampion(c) && full - Kit.stats(p).getShield() >= needed) accelerate(c);
                });
            });
            Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rend %.0f PV à Sona et à l'allié le plus blessé. Aura : bouclier de %.0f aux alliés (1,5 s).", heal(s), shield(s));
        }
    }

    class E extends Song {
        E() {
            super("e_sona", "Mélodie de vélocité", Material.PURPLE_DYE, AbilitySlot.E, 14, 4);
            resourceCost = 65;
        }
        private double ally(ChampionStats s) { return Kit.at(getLevel(), 0.10, 0.12, 0.14, 0.16, 0.18) + 0.02 * s.getFinalAP() / 100; }
        @Override protected void play(Player c, ChampionStats s) {
            double pct = ally(s);
            songStart = System.currentTimeMillis();
            songUntil = songStart + 7000;
            aura(c, Material.PURPLE_STAINED_GLASS, p -> {
                if (!p.equals(c)) Kit.speed(p, pct, 60);
                if (!Stealth.is(p)) Fx.trail(p, Material.PURPLE_STAINED_GLASS, 30);
            });
            Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_FLUTE, 1f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Sona accélère de %.0f%% pendant 7 s (3 s au moins si elle est blessée). Aura : +%.0f%% de vitesse aux alliés (3 s).",
                    20 + 2 * s.getFinalAP() / 100, 100 * ally(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_sona", "Crescendo", Material.GOLD_BLOCK, AbilitySlot.R,
                    new double[]{140, 120, 100}, 10, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(10, 2.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector aim = c.getEyeLocation().getDirection(); // direction fixée au lancer
            // Annonce : la bande exacte de l'accord
            Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 14, List.of(new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0.06, 5, 2.8, 0.04, 10),
                    new Fx.Part(Material.GOLD_BLOCK, 1.4, 0.1, 5, 0.1, 0.1, 10), new Fx.Part(Material.GOLD_BLOCK, -1.4, 0.1, 5, 0.1, 0.1, 10)));
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getEyeLocation();
                boolean[] over = {false};
                fly(score(from), from, aim, 10, 24, 1, 0, over);
                Kit.shotFrom(c, from, aim, 10, 1.4, 24, true, null, null, e -> {
                    Kit.magic(c, e, dmg);
                    Kit.stun(e, 30);
                    Kit.impact(e, Material.YELLOW_STAINED_GLASS);
                    if (!Kit.alive(e)) return;
                    Fx.itemOn(e, Material.NOTE_BLOCK, 2.8, 0.8, 30); // elle danse
                    Fx.ringOn(e, 0.9, Material.YELLOW_STAINED_GLASS, 30);
                }, (l, at) -> over[0] = true);
                Fx.slash(c.getLocation().add(0, 1, 0), aim, 2, 160, Material.YELLOW_STAINED_GLASS);
                Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_PLING, 1.5f, 0.6f);
            });
        }
        /** Portée musicale dorée, large comme le sort, avec ses notes. */
        private Fx.Model score(Location at) {
            List<Fx.Part> l = new ArrayList<>();
            for (int i = 0; i < 5; i++) l.add(new Fx.Part(Material.GOLD_BLOCK, -1.4 + 0.7 * i, -0.4, -1.2, 0.1, 0.1, 3.6));
            l.add(new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, -0.3, 0.7, 2.9, 1.2, 0.2));
            double[][] notes = {{-1.05, 0.1}, {0.35, -0.6}, {1.05, -1.6}, {-0.35, -2.3}};
            for (double[] n : notes) {
                l.add(new Fx.Part(Material.BLACK_CONCRETE, n[0], -0.2, n[1], 0.42, 0.3, 0.36));
                l.add(new Fx.Part(Material.BLACK_CONCRETE, n[0] + 0.18, 0.25, n[1], 0.08, 0.9, 0.08));
                l.add(new Fx.Part(Material.BLACK_CONCRETE, n[0] + 0.18, 0.65, n[1] - 0.18, 0.08, 0.14, 0.4));
            }
            return Fx.model(at, 0, 1, 16, l);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Accord irrésistible en ligne : %.0f dégâts magiques et étourdissement de 1,5 s.", dmg(s));
        }
    }
}
