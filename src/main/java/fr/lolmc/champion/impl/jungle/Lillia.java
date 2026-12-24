package fr.lolmc.champion.impl.jungle;

import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Lillia, valeurs du wiki LoL. */
public final class Lillia extends BaseChampion {

    // Passif Bâton chargé de rêves : poussière sur la cible, 6 coups de 0,5 s
    private static final class Dust {
        final LivingEntity target; int left = 6, age = 0; // premier coup 0,5 s après l'application
        Dust(LivingEntity target) { this.target = target; }
    }
    private final Map<UUID, Dust> dust = new HashMap<>();
    /** Encensoir fleuri au bout de son bâton (origine : la main). */
    private static final List<Fx.Part> CENSER = List.of(
            new Fx.Part(Material.STRIPPED_CHERRY_LOG, 0, 0, 1.0, 0.12, 0.12, 2.2), new Fx.Part(Material.PINK_CONCRETE, 0, 0, 2.2, 0.55, 0.55, 0.55),
            new Fx.Part(Material.PINK_STAINED_GLASS, 0, 0, 2.2, 0.8, 0.8, 0.8, 0.78), new Fx.Part(Material.LIME_CONCRETE, 0, 0, 1.85, 0.35, 0.35, 0.2),
            new Fx.Part(Material.YELLOW_CONCRETE, 0, 0, 2.55, 0.25, 0.25, 0.2));
    /** Graine ronde à pétales, qui roule. */
    private static final List<Fx.Part> SEED = List.of(
            new Fx.Part(Material.PINK_CONCRETE, 0, 0, 0, 0.6, 0.6, 0.6), new Fx.Part(Material.PINK_STAINED_GLASS, 0, 0, 0, 0.55, 0.8, 0.8, 0.78),
            new Fx.Part(Material.LIME_CONCRETE, 0, 0.42, 0, 0.3, 0.2, 0.3), new Fx.Part(Material.YELLOW_CONCRETE, 0, -0.4, 0, 0.25, 0.15, 0.25),
            new Fx.Part(Material.LIME_CONCRETE, 0, 0, 0.42, 0.2, 0.2, 0.2), new Fx.Part(Material.LIME_CONCRETE, 0, 0, -0.42, 0.2, 0.2, 0.2));
    /** Fleur de sommeil : six pétales inclinés autour du dormeur et une lune au-dessus. */
    private static final List<Fx.Part> SLEEP = List.of(
            new Fx.Part(Material.PINK_STAINED_GLASS, 0, 0.55, 0.85, 0.7, 1.2, 0.1, 0.45), new Fx.Part(Material.PINK_STAINED_GLASS, 0, 0.55, -0.85, 0.7, 1.2, 0.1, -0.45),
            new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0.75, 0.45, 0.4, 0.1, 0.9, 0.7), new Fx.Part(Material.MAGENTA_STAINED_GLASS, -0.75, 0.45, 0.4, 0.1, 0.9, 0.7),
            new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0.75, 0.45, -0.4, 0.1, 0.9, 0.7), new Fx.Part(Material.MAGENTA_STAINED_GLASS, -0.75, 0.45, -0.4, 0.1, 0.9, 0.7),
            new Fx.Part(Material.YELLOW_CONCRETE, 0, 3.0, 0, 0.15, 0.55, 0.15), new Fx.Part(Material.YELLOW_CONCRETE, 0.17, 3.24, 0, 0.3, 0.14, 0.15),
            new Fx.Part(Material.YELLOW_CONCRETE, 0.17, 2.76, 0, 0.3, 0.14, 0.15));

    private static float yaw(Vector dir) { return (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())); }
    // Passif du Q : jusqu'à 4 cumuls de vitesse
    private int prance = 0;
    private long pranceUntil = 0;
    private double msMult = 1;

    public Lillia() {
        super("lillia", "Lillia", ChampionRole.JUNGLE,
                new ChampionStats(605, 61, 0, 24, 32, 0.625, 0, 330, 3.25, 2.5));
        getStats().setGrowthStats(105, 3.1, 4.5, 1.55, 0.027, 0.55);
        setLolAttackRange(325);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("lillia", Material.PINK_PETALS, 4.55, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(2.5, ResourceSystem.ResourceType.MANA, 410, 50, 11.5, 0.95);
    }

    /** Un sort touche ces ennemis : poussière de rêve, et un cumul de vitesse s'il y en a au moins un. */
    private void spellHit(Player c, List<? extends LivingEntity> hits) {
        if (hits.isEmpty()) return;
        for (var e : hits)
            if ((Kit.isChampion(e) || Kit.isMonster(e)) && Kit.alive(e)) {
                Dust d = new Dust(e), old = dust.put(e.getUniqueId(), d);
                if (old != null && old.left > 0) d.age = old.age; // une nouvelle application ne décale pas le rythme
                else if (!(e instanceof Player p && Stealth.is(p))) Fx.rise(e, Material.PINK_STAINED_GLASS, 6);
            }
        if (getLevelSystem().getAbilityRank(1) <= 0) return;
        prance = Math.min(4, prance + 1);
        pranceUntil = System.currentTimeMillis() + 6500;
        updateSpeed();
    }

    private void updateSpeed() {
        int r = getLevelSystem().getAbilityRank(1);
        double m = r <= 0 ? 1 : 1 + prance * (Kit.at(r, 0.03, 0.04, 0.05, 0.06, 0.07) + 0.03 * getStats().getFinalAP() / 100);
        if (Math.abs(m - msMult) < 1e-9) return;
        getStats().multiplyMS(m / msMult);
        msMult = m;
    }

    @Override public void onTick(Player c) {
        if (prance > 0 && System.currentTimeMillis() > pranceUntil) { prance--; pranceUntil = System.currentTimeMillis() + 1500; }
        updateSpeed();
        if (dust.isEmpty()) return;
        double ap = getStats().getFinalAP(), pct = (0.05 + 0.0125 * ap / 100) / 6;
        double heal = (Kit.byLevel(c, 6, 90) + 0.30 * ap) / 6;
        int champions = 0; boolean monster = false;
        for (Dust d : new ArrayList<>(dust.values())) {
            LivingEntity t = d.target;
            if (!Kit.alive(t) || d.left <= 0 || !t.getWorld().equals(c.getWorld())) { dust.remove(t.getUniqueId(), d); continue; }
            if (++d.age % 2 != 0 || Kit.isAsleep(t)) continue; // un coup toutes les 0,5 s ; la poussière ne réveille pas
            d.left--;
            double dmg = pct * Kit.maxHp(t);
            if (Kit.isChampion(t)) { Kit.heal(c, c, champions++ == 0 ? heal : heal * 0.15); }
            else {
                dmg = Math.min(dmg, Kit.byLevel(c, 70, 180) / 6);
                if (!monster) { monster = true; Kit.heal(c, c, 6.5 + 0.025 * ap); }
            }
            Kit.magic(c, t, dmg);
        }
    }

    @Override public void onDeath(Player c, Player killer) { dust.clear(); prance = 0; updateSpeed(); }

    class Q extends BaseAbility {
        Q() {
            super("q_lillia", "Frappe fleurie", Material.PINK_TULIP, AbilitySlot.Q,
                    new double[]{6, 5.5, 5, 4.5, 4}, 0, 4.85, DamageType.MAGICAL);
            resourceCost = 65;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 35, 45, 55, 65, 75) + 0.35 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Fx.ringOn(c, 4.85, Material.PINK_STAINED_GLASS, 6); // couronne visée pendant l'élan
            float start = c.getLocation().getYaw();
            Fx.Model censer = Fx.model(c.getLocation().add(0, 1.1, 0), start + 90, 1.2, 16, CENSER);
            Kit.repeat(1, 1, 13, i -> { // un tour complet, du lancer à l'impact
                if (!Kit.alive(c)) { censer.remove(); return; }
                censer.move(c.getLocation().add(0, 1.1, 0));
                censer.pose(start + 90 - 40 * i, 0, 1.8, 1);
            });
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                List<LivingEntity> hits = Kit.enemies(c, c.getLocation(), 4.85);
                for (var e : hits) {
                    Kit.magic(c, e, dmg);
                    if (Kit.flatDistance(c.getLocation(), e.getLocation()) >= 2.25) Kit.pure(c, e, dmg); // couronne extérieure
                }
                spellHit(c, hits);
                Fx.slash(c.getLocation().add(0, 0.8, 0), Kit.facing(c), 4.85, 360, Material.PINK_STAINED_GLASS);
                Fx.scatter(c.getLocation(), 4.6, Material.PINK_PETALS, 10);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fait tourner son bâton : %.0f dégâts magiques, et autant en dégâts bruts au bord de la zone. "
                    + "Passif : chaque sort qui touche accélère Lillia (4 cumuls).", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_lillia", "Attention, désolée !", Material.PINK_DYE, AbilitySlot.W,
                    new double[]{14, 13, 12, 11, 10}, 5, 2.5, DamageType.MAGICAL);
            resourceCost = 50;
            previewCircle(5, 2.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 100, 120, 140, 160) + 0.35 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location aim = Kit.ground(c, 5);
            if (Kit.flatDistance(aim, c.getLocation()) < 3.5) aim = c.getLocation().add(Kit.facing(c).multiply(3.5));
            Location at = aim;
            Kit.dash(c, c.getLocation().add(Kit.toward(c.getLocation(), at).multiply(1.5)), 2, null);
            Kit.ring(at, 0.65, Material.RED_CONCRETE, 15); // épicentre
            float yaw = yaw(Kit.toward(c.getLocation(), at));
            Fx.trail(c, Material.PINK_STAINED_GLASS, 15);
            // Encensoir géant levé au-dessus de la zone, abattu à l'impact
            Fx.Model censer = Fx.model(at.clone().subtract(Kit.toward(c.getLocation(), at).multiply(4)).add(0, 0.6, 0), yaw, 0.4, 22, CENSER);
            Kit.later(1, () -> censer.pose(yaw, -85, 1.8, 9));
            Kit.later(11, () -> { if (Kit.alive(c)) censer.pose(yaw, 5, 1.8, 4); else censer.remove(); });
            Kit.blast(c, at, 2.5, 15, Material.PINK_STAINED_GLASS, hits -> {
                if (!Kit.alive(c)) return; // morte avant d'avoir frappé
                for (var e : hits) {
                    double k = Kit.flatDistance(at, e.getLocation()) <= 1.1 ? 3 : 1; // au centre : triplés
                    Kit.magic(c, e, dmg * k * (Kit.isMinion(e) ? 0.5 : 1));
                }
                spellHit(c, hits);
                Fx.scatter(at, 2.4, Material.PINK_PETALS, 10);
                Fx.pillar(at, 0.9, 2.5, Material.YELLOW_STAINED_GLASS, 9); // centre : dégâts triplés
                Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit et abat son bâton : %.0f dégâts magiques, triplés au centre (%.0f). Moitié contre les sbires.", dmg(s), dmg(s) * 3);
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_lillia", "Graine tournoyante", Material.SPORE_BLOSSOM, AbilitySlot.E,
                    new double[]{12, 12, 12, 12, 12}, 7, 1.5, DamageType.MAGICAL);
            resourceCost = 70;
            previewCircle(7, 1.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 85, 110, 135, 160) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location land = Kit.ground(c, 7);
            Vector dir = Kit.toward(c.getLocation(), land);
            Kit.slow(c, 0.95, 8); // lancement : 0,4 s
            int air = Math.max(1, (int) Math.round(Kit.flatDistance(c.getLocation(), land) / 50 * 20)); // puis vol à 5000 unités/s
            Kit.ring(land, 1.5, Material.PINK_STAINED_GLASS, 8 + air);
            boolean[] thrown = {false};
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                thrown[0] = true;
                Kit.sound(c, Sound.ENTITY_EGG_THROW, 1f, 0.8f);
                Location from = c.getEyeLocation();
                Fx.Model seed = Fx.model(from, yaw(dir), 1, air + 3, SEED);
                Vector path = land.toVector().subtract(from.toVector());
                Kit.repeat(0, 1, air, i -> seed.move(from.clone().add(path.clone().multiply((i + 1.0) / air)).add(0, 0.6, 0)));
            });
            Kit.later(8 + air, () -> {
                if (!thrown[0] || !c.isOnline() || !Kit.hasChampion(c)) return;
                if (!Kit.enemies(c, land, 1.5).isEmpty()) { burst(c, land, dmg); return; }
                // Personne au point de chute : la graine roule jusqu'à un ennemi ou un mur
                Location from = land.clone().add(0, 0.8, 0);
                Fx.Model seed = Fx.model(from, yaw(dir), 1.2, 120, SEED);
                Kit.repeat(0, 1, 118, i -> {
                    if (!seed.alive()) return;
                    seed.move(from.clone().add(dir.clone().multiply(0.7 * (i + 1))));
                    seed.pose(yaw(dir), i * 45, 1.2, 1);
                });
                Kit.shotFrom(c, from, dir, 80, 0.6, 14, false, null, null, e -> { }, (hits, end) -> {
                    seed.remove();
                    burst(c, hits.isEmpty() ? end : hits.get(0).getLocation(), dmg);
                });
            });
        }
        private void burst(Player c, Location at, double dmg) {
            if (!Kit.hasChampion(c)) return;
            List<LivingEntity> hits = Kit.enemies(c, at, 1.8);
            for (var e : hits) { Kit.magic(c, e, dmg); Kit.slow(e, 0.40, 60); Kit.reveal(c, e, 40); }
            spellHit(c, hits);
            Fx.explode(at, 1.8, Material.PINK_STAINED_GLASS, Material.LIME_STAINED_GLASS);
            for (var e : hits) Fx.ringOn(e, 0.8, Material.LIME_STAINED_GLASS, 60); // ralenti 3 s
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance une graine qui roule jusqu'à un ennemi ou un mur : %.0f dégâts magiques, ralentit de 40%% (3 s) et révèle.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_lillia", "Douce berceuse", Material.BLUE_ORCHID, AbilitySlot.R,
                    new double[]{150, 130, 110}, 0, 0, DamageType.MAGICAL);
            resourceCost = 50;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 100, 150, 200) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            List<LivingEntity> targets = new ArrayList<>();
            for (Dust d : dust.values()) if (d.left > 0 && Kit.isChampion(d.target) && Kit.alive(d.target)) targets.add(d.target);
            if (targets.isEmpty()) { cancelCast(); Kit.msg(c, "Aucun champion couvert de poussière de rêve", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            int sleep = (int) Kit.at(getLevel(), 50, 55, 60);
            Kit.sound(c, Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 0.8f);
            Fx.tornado(c.getLocation(), 1.8, 2.8, Material.PINK_STAINED_GLASS, 12);
            Fx.orbit(c, Material.PINK_TULIP, 4, 1.4, 14);
            boolean[] sung = {false};
            Kit.later(8, () -> { // 0,4 s de chant, puis les pétales volent 0,3 s
                if (!Kit.alive(c)) return;
                sung[0] = true;
                for (var e : targets) if (Kit.alive(e) && e.getWorld().equals(c.getWorld()))
                    Kit.homing(c, e, Math.max(8, c.getLocation().distance(e.getLocation()) / 0.3), Material.PINK_PETALS, null);
            });
            Kit.later(14, () -> {
                if (!sung[0]) return;
                for (var e : targets) {
                    if (!Kit.alive(e)) continue;
                    Kit.slow(e, 0.10, 30); // somnolence
                    if (e instanceof Player p) Kit.msg(p, "💤 Tu as sommeil…", NamedTextColor.LIGHT_PURPLE);
                    Fx.ringOn(e, 0.9, Material.MAGENTA_STAINED_GLASS, 30);
                    Fx.itemOn(e, Material.BLUE_ORCHID, 2.75, 0.8, 30);
                    Kit.later(30, () -> { if (Kit.alive(e) && Kit.isChampion(e)) fallAsleep(c, e, sleep, dmg); });
                }
            });
        }
        /** Endort la cible ; réveillée par un coup, elle subit les dégâts bonus. */
        private void fallAsleep(Player c, LivingEntity e, int ticks, double dmg) {
            Kit.sleep(e, ticks);
            if (!Kit.isAsleep(e)) return;
            long end = System.currentTimeMillis() + LolPlugin.getInstance().getCCManager().immobileRemainingMs(e.getUniqueId());
            boolean[] done = {false};
            // Une fleur se referme autour du dormeur, sous un croissant de lune
            Fx.Model bloom = Fx.model(e.getLocation(), e.getLocation().getYaw(), 0.2, ticks + 5, SLEEP);
            Kit.later(1, () -> bloom.pose(e.getLocation().getYaw(), 0, 1, 8));
            Kit.repeat(1, 1, ticks, i -> {
                if (Kit.alive(e) && bloom.alive()) {
                    if (e instanceof Player p && Stealth.is(p)) bloom.remove(); else bloom.move(e.getLocation());
                }
                if (done[0] || Kit.isAsleep(e)) return;
                done[0] = true;
                bloom.remove();
                if (System.currentTimeMillis() >= end - 60 || !Kit.alive(e) || !Kit.hasChampion(c)) return;
                Kit.magic(c, e, dmg);
                Fx.explode(e.getLocation(), 1.6, Material.MAGENTA_STAINED_GLASS, Material.PINK_PETALS);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Les champions couverts de poussière de rêve s'endorment %.2f s après 1,5 s de somnolence. "
                    + "Le coup qui les réveille inflige %.0f dégâts magiques de plus.", Kit.at(getLevel(), 2.5, 2.75, 3), dmg(s));
        }
    }
}
