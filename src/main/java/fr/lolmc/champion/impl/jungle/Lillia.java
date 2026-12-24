package fr.lolmc.champion.impl.jungle;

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
        final LivingEntity target; int left = 6;
        Dust(LivingEntity target) { this.target = target; }
    }
    private final Map<UUID, Dust> dust = new HashMap<>();
    private int ticks = 0;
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
            if ((Kit.isChampion(e) || Kit.isMonster(e)) && Kit.alive(e)) dust.put(e.getUniqueId(), new Dust(e));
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
        if (++ticks % 2 != 0 || dust.isEmpty()) return;
        double ap = getStats().getFinalAP(), pct = (0.05 + 0.0125 * ap / 100) / 6;
        double heal = (Kit.byLevel(c, 6, 90) + 0.30 * ap) / 6;
        int champions = 0; boolean monster = false;
        for (Dust d : new ArrayList<>(dust.values())) {
            LivingEntity t = d.target;
            if (!Kit.alive(t) || d.left <= 0 || !t.getWorld().equals(c.getWorld())) { dust.remove(t.getUniqueId(), d); continue; }
            if (Kit.isAsleep(t)) continue; // la poussière ne réveille pas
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
            Kit.ring(c.getLocation(), 2.25, Material.WHITE_STAINED_GLASS, 8);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                List<LivingEntity> hits = Kit.enemies(c, c.getLocation(), 4.85);
                for (var e : hits) {
                    Kit.magic(c, e, dmg);
                    if (Kit.flatDistance(c.getLocation(), e.getLocation()) >= 2.25) Kit.pure(c, e, dmg); // couronne extérieure
                }
                spellHit(c, hits);
                Kit.ring(c.getLocation(), 4.85, Material.PINK_STAINED_GLASS, 10);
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
            Kit.ring(at, 0.8, Material.RED_STAINED_GLASS, 15);
            Kit.blast(c, at, 2.5, 15, Material.PINK_STAINED_GLASS, hits -> {
                for (var e : hits) {
                    double k = Kit.flatDistance(at, e.getLocation()) <= 1.1 ? 3 : 1; // au centre : triplés
                    Kit.magic(c, e, dmg * k * (Kit.isMinion(e) ? 0.5 : 1));
                }
                spellHit(c, hits);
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
            Kit.sound(c, Sound.ENTITY_EGG_THROW, 1f, 0.8f);
            Kit.later(10, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                if (!Kit.enemies(c, land, 1.5).isEmpty()) { burst(c, land, dmg); return; }
                // Personne au point de chute : la graine roule jusqu'à un ennemi ou un mur
                Kit.shotFrom(c, land.clone().add(0, 0.8, 0), dir, 80, 0.6, 14, false, Material.SPORE_BLOSSOM, null, e -> { },
                        (hits, end) -> burst(c, hits.isEmpty() ? end : hits.get(0).getLocation(), dmg));
            });
        }
        private void burst(Player c, Location at, double dmg) {
            if (!Kit.hasChampion(c)) return;
            List<LivingEntity> hits = Kit.enemies(c, at, 1.8);
            for (var e : hits) { Kit.magic(c, e, dmg); Kit.slow(e, 0.40, 60); Kit.reveal(c, e, 40); }
            spellHit(c, hits);
            Kit.burst(at, Material.PINK_STAINED_GLASS, 1.5);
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
            Kit.later(14, () -> {
                for (var e : targets) {
                    if (!Kit.alive(e)) continue;
                    Kit.slow(e, 0.10, 30); // somnolence
                    if (e instanceof Player p) Kit.msg(p, "💤 Tu as sommeil…", NamedTextColor.LIGHT_PURPLE);
                    Kit.repeat(0, 10, 3, i -> { if (Kit.alive(e)) Kit.ring(e.getLocation(), 0.9, Material.MAGENTA_STAINED_GLASS, 10); });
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
            Kit.repeat(1, 1, ticks, i -> {
                if (done[0] || Kit.isAsleep(e)) return;
                done[0] = true;
                if (System.currentTimeMillis() >= end - 60 || !Kit.alive(e) || !Kit.hasChampion(c)) return;
                Kit.magic(c, e, dmg);
                Kit.impact(e, Material.MAGENTA_STAINED_GLASS);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Les champions couverts de poussière de rêve s'endorment %.2f s après 1,5 s de somnolence. "
                    + "Le coup qui les réveille inflige %.0f dégâts magiques de plus.", Kit.at(getLevel(), 2.5, 2.75, 3), dmg(s));
        }
    }
}
