package fr.lolmc.champion.impl.adc;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.entity.Display;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Kog'Maw, valeurs du wiki LoL. */
public final class KogMaw extends BaseChampion {

    private boolean dying = false;      // Surprise d'Icathia en cours
    private double passiveAS = 0;       // vitesse d'attaque du passif de Bave caustique
    private BukkitTask barrage;         // Barrage bio-arcanique actif
    private final List<Display> barrageMark = new ArrayList<>();
    private double barrageRange = 0, barragePct = 0;

    public KogMaw() {
        super("kogmaw", "Kog'Maw", ChampionRole.ADC,
                new ChampionStats(635, 61, 0, 24, 33, 0.665, 0, 330, 5, 3.75));
        getStats().setGrowthStats(99, 3.1, 4.45, 1.1, 0.0265, 0.55);
        setLolAttackRange(500);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.75, ResourceSystem.ResourceType.MANA, 325, 40, 8.75, 0.7);
    }

    @Override public void onAbilityRanksChanged() {
        int rank = getLevelSystem().getAbilityRank(1);
        double as = rank > 0 ? Kit.at(rank, 0.05, 0.10, 0.15, 0.20, 0.25) : 0;
        getStats().addBonusAttackSpeed(as - passiveAS);
        passiveAS = as;
    }

    // ── Passif : à la mort, il court 4 s, intouchable, puis explose ──
    @Override public boolean preventDeath(Player c, Player killer) {
        if (dying) return false;
        if (fr.lolmc.item.ItemEffects.tryRevive(c)) return true; // une résurrection passe avant
        dying = true;
        endBarrage();
        getHPSystem().setCurrentHP(getHPSystem().getMaxHP());
        LolPlugin.getInstance().getCCManager().clear(c.getUniqueId());
        Kit.untargetable(c, 82);
        Kit.disarm(c, 82);
        Kit.msg(c, "💥 Surprise d'Icathia : explosion dans 4 s !", NamedTextColor.RED);
        Kit.sound(c, Sound.ENTITY_CREEPER_PRIMED, 1f, 0.6f);
        double dmg = Kit.byLevel(c, 140, 650);
        List<Display> area = Fx.ringOn(c, 4, Material.LIME_CONCRETE, 82); // zone de l'explosion, collée à lui
        area.addAll(Fx.itemOn(c, Material.TNT, 2.6, 0.7, 82));
        Kit.repeat(0, 5, 17, i -> {
            if (!dying || !Kit.alive(c) || !Kit.hasChampion(c)) return;
            if (i < 16) {
                Kit.speed(c, 0.10 + 0.40 * i / 15, 6);
                if (i % 2 == 0 || i > 11) Fx.rise(c, i > 11 ? Material.PURPLE_STAINED_GLASS : Material.LIME_STAINED_GLASS, 5); // il enfle, de plus en plus vite
                return;
            }
            Fx.clear(area);
            Fx.explode(c.getLocation(), 4, Material.LIME_STAINED_GLASS, Material.SLIME_BLOCK);
            Fx.spikes(c.getLocation(), 3.6, 12, Material.PURPLE_CONCRETE, 8);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 4)) Kit.pure(c, e, dmg);
            getHPSystem().setCurrentHP(0);
            LolPlugin.getInstance().getHUDManager().triggerDeath(c, killer != null && killer.isOnline() ? killer : null);
            dying = false;
        });
        return true;
    }

    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (dying) { Kit.msg(c, "💥 Cours vers l'ennemi !", NamedTextColor.RED); return; }
        super.tryUseAbility(c, slot, target);
    }

    @Override public void onDeath(Player c, Player killer) { dying = false; endBarrage(); }

    private void endBarrage() {
        if (barrage == null) return;
        barrage.cancel(); barrage = null;
        Fx.clear(barrageMark);
        setAutoAttackRange(getAutoAttackRange() - barrageRange);
    }

    /** Fait avancer un modèle en ligne droite, au même rythme que le projectile. */
    private static void fly(Fx.Model m, Location from, Vector dir, double speed, int ticks) {
        Vector d = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, ticks, i -> m.move(from.clone().add(d.clone().multiply(i + 1))));
    }
    /** Fait tomber un modèle de {@code height} blocs jusqu'à l'impact, puis le retire. */
    private static void fall(Fx.Model m, Location at, double height, int ticks) {
        Kit.repeat(0, 1, ticks, i -> {
            m.move(at.clone().add(0, height * (1 - (i + 1.0) / ticks), 0));
            if (i == ticks - 1) m.remove();
        });
    }
    /** Crachat acide : masse gluante et traînée. */
    private static Fx.Model spit(Location at, double yaw, double scale, int ticks) {
        Material s = Material.SLIME_BLOCK, l = Material.LIME_CONCRETE, p = Material.PURPLE_CONCRETE;
        return Fx.model(at, yaw, scale, ticks, List.of(
                new Fx.Part(s, 0, 0, 0, 1, 1, 1), new Fx.Part(l, 0, 0, 0, 0.6, 0.6, 0.6), new Fx.Part(p, 0.35, 0.3, 0.2, 0.3, 0.3, 0.3), new Fx.Part(p, -0.35, -0.2, 0.1, 0.25, 0.25, 0.25),
                new Fx.Part(s, 0.1, 0.05, -0.8, 0.6, 0.6, 0.7), new Fx.Part(s, -0.1, 0, -1.35, 0.35, 0.35, 0.5), new Fx.Part(l, 0, 0.1, -1.8, 0.2, 0.2, 0.35)));
    }

    class AA extends BasicAttackAbility {
        AA() { super("kogmaw", Material.SLIME_BALL, 6.3, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (barrage == null) return;
            double bonus = (barragePct + 0.015 * s.getFinalAP() / 100) * Kit.maxHp(t);
            Kit.magic(c, t, Kit.isChampion(t) ? bonus : Math.min(100, bonus));
            Kit.impact(t, Material.LIME_STAINED_GLASS);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_kogmaw", "Bave caustique", Material.SLIME_BALL, AbilitySlot.Q,
                    new double[]{7, 7, 7, 7, 7}, 12, 0, DamageType.MAGICAL);
            resourceCost = 40;
            previewLine(12, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 125, 170, 215, 260) + 0.90 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), shred = Kit.at(getLevel(), 0.16, 0.20, 0.24, 0.28, 0.32);
            Location eye = c.getEyeLocation();
            Fx.Model gob = spit(eye, eye.getYaw(), 0.9, 17);
            gob.pose(eye.getYaw(), eye.getPitch(), 0.9, 1);
            fly(gob, eye, eye.getDirection(), 16.5, 16);
            Kit.shotFrom(c, eye, eye.getDirection(), 12, 0.7, 16.5, false, null, null, e -> {
                Fx.scatter(e.getLocation().add(0, 0.8, 0), 1.3, Material.SLIME_BLOCK, 9);
                Fx.icon(e, Material.SLIME_BALL, 80); // rongé par l'acide : résistances réduites
                Kit.magic(c, e, dmg);
                Kit.shredArmor(e, shred, 80);
                Kit.shredMR(e, shred, 80);
            }, (hits, at) -> gob.remove());
            Kit.sound(c, Sound.ENTITY_LLAMA_SPIT, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : +%.0f%% de vitesse d'attaque. Actif : %.0f dégâts magiques au premier ennemi, qui perd %.0f%% d'armure et de résistance magique (4 s).",
                    Kit.at(getLevel(), 5, 10, 15, 20, 25), dmg(s), Kit.at(getLevel(), 16, 20, 24, 28, 32));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_kogmaw", "Barrage bio-arcanique", Material.FERMENTED_SPIDER_EYE, AbilitySlot.W,
                    new double[]{17, 17, 17, 17, 17}, 0, 0, DamageType.MAGICAL);
            resourceCost = 40;
        }
        private double pct() { return Kit.at(getLevel(), 0.03, 0.0375, 0.045, 0.0525, 0.06); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endBarrage();
            barrageRange = Kit.at(getLevel(), 1.3, 1.5, 1.7, 1.9, 2.1);
            barragePct = pct();
            setAutoAttackRange(getAutoAttackRange() + barrageRange);
            barrage = Kit.later(160, KogMaw.this::endBarrage);
            barrageMark.addAll(Fx.itemOn(c, Material.FERMENTED_SPIDER_EYE, 2.6, 0.7, 160));
            Fx.rise(c, Material.LIME_STAINED_GLASS, 8);
            Fx.wave(c.getLocation(), 1.6, Material.PURPLE_STAINED_GLASS, 8);
            Kit.msg(c, "🧪 Barrage bio-arcanique (8 s)", NamedTextColor.GREEN);
            Kit.sound(c, Sound.ENTITY_SLIME_SQUISH, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 8 s : +%.1f blocs de portée et les attaques infligent %.1f%% des PV max de la cible en dégâts magiques bonus (100 au plus contre sbires et monstres).",
                    Kit.at(getLevel(), 1.3, 1.5, 1.7, 1.9, 2.1), (pct() + 0.015 * s.getFinalAP() / 100) * 100);
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_kogmaw", "Limon du Néant", Material.SLIME_BLOCK, AbilitySlot.E,
                    new double[]{12, 12, 12, 12, 12}, 13.6, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 55, 70, 85, 100};
            previewLine(13.6, 2.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 110, 150, 190, 230) + 0.65 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            double[] length = {13.6}; // raccourcie si un mur arrête la bave
            Location eye = c.getEyeLocation();
            Fx.Model gob = spit(eye, eye.getYaw(), 1.7, 22);
            gob.pose(eye.getYaw(), eye.getPitch(), 1.7, 1);
            fly(gob, eye, eye.getDirection(), 14, 21);
            Kit.shotFrom(c, eye, eye.getDirection(), 13.6, 1.2, 14, true, null, null, e -> Kit.magic(c, e, dmg),
                    (hit, end) -> { length[0] = Math.min(13.6, Kit.flatDistance(from, end)); gob.remove(); });
            // La flaque suit la bave ; chaque portion reste 3 s
            Kit.repeat(5, 5, 16, i -> {
                double head = Math.min(length[0], 3.5 * (i + 1)), tail = Math.max(0, 3.5 * (i - 11));
                if (head - tail < 0.5 || !Kit.hasChampion(c)) return;
                if (i < 4) for (double x = 3.5 * i + 0.9; x < head; x += 1.75)
                    Fx.disc(from.clone().add(dir.clone().multiply(x)), 1.2, ((int) (x * 2)) % 3 == 0 ? Material.GREEN_STAINED_GLASS : Material.LIME_STAINED_GLASS, 60);
                for (LivingEntity e : Kit.inLine(c, from.clone().add(dir.clone().multiply(tail)), dir, head - tail, 1.2)) Kit.slow(e, slow, 7);
            });
            Kit.sound(c, Sound.ENTITY_SLIME_JUMP, 1f, 0.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bave en ligne : %.0f dégâts magiques, puis une flaque de 3 s qui ralentit de %.0f%%.",
                    dmg(s), Kit.at(getLevel(), 40, 45, 50, 55, 60));
        }
    }

    class R extends BaseAbility {
        private int stacks = 0;
        private long stacksUntil = 0;
        R() {
            super("r_kogmaw", "Artillerie vivante", Material.FIRE_CHARGE, AbilitySlot.R,
                    new double[]{2, 1.5, 1}, 18, 2.4, DamageType.MAGICAL);
            previewCircle(13, 2.4);
        }
        private double reach() { return Kit.at(getLevel(), 13, 15.5, 18); }
        @Override public double getPreviewRange() { return reach(); }
        /** 40 de mana, +40 par tir des 8 dernières secondes (400 au plus). */
        @Override public double getResourceCost() {
            return 40 * (1 + (System.currentTimeMillis() < stacksUntil ? stacks : 0));
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 100, 140, 180) + 0.75 * s.getBonusAD() + Kit.at(getLevel(), 0.35, 0.40, 0.45) * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location at = Kit.ground(c, reach());
            Fx.pillar(c.getLocation().add(0, 1.6, 0), 0.5, 8, Material.LIME_STAINED_GLASS, 9); // il crache vers le ciel
            Fx.Model gob = spit(at.clone().add(0, 14, 0), 0, 1.4, 14);
            gob.pose(0, 90, 1.4, 1); // tête vers le sol
            fall(gob, at, 14, 12);
            Kit.blast(c, at, 2.4, 12, Material.LIME_STAINED_GLASS, hit -> {
                Fx.sphere(at.clone().add(0, 0.5, 0), 1.4, Material.LIME_STAINED_GLASS, 9);
                Fx.scatter(at, 2.4, Material.SLIME_BLOCK, 8);
                Fx.disc(at, 1.6, Material.GREEN_STAINED_GLASS, 25); // acide au sol
                Kit.reveal(c, at, 2.4, 40);
                for (LivingEntity e : hit) {
                    double ratio = Kit.hpRatio(e);
                    Kit.magic(c, e, dmg * (ratio < 0.40 ? 2 : 1 + 0.5 * (1 - ratio) / 0.60));
                }
                c.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.3f);
            });
            stacks = Math.min(9, (System.currentTimeMillis() < stacksUntil ? stacks : 0) + 1);
            stacksUntil = System.currentTimeMillis() + 8000;
            Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Obus à longue portée : %.0f dégâts magiques, jusqu'à +50%% selon les PV manquants et doublés sous 40%% des PV. Chaque tir en moins de 8 s coûte 40 de mana de plus (400 au plus).", dmg(s));
        }
    }
}
