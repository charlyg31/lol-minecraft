package fr.lolmc.champion.impl.adc;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.item.ItemEffects;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;

/** Zeri, valeurs du wiki LoL. */
public final class Zeri extends BaseChampion {

    private static final double BASE_AS = 0.658;

    // Passif Batterie vivante : pleine en début de partie et à la réapparition
    private double charge = 100;
    private Location lastAt;
    // Vitesse d'attaque au-delà du plafond de Rafale : convertie en AD
    private double excessAD = 0;
    // Surcharge (ultime) et cumuls de vitesse
    private long overUntil = 0, hyperUntil = 0, lightningUntil = 0;
    private int hyper = 0;
    private double overAS = 0, overMS = 1;

    public Zeri() {
        super("zeri", "Zeri", ChampionRole.ADC,
                new ChampionStats(600, 56, 0, 24, 33, BASE_AS, 0, 330, 5.5, 3.25));
        getStats().setGrowthStats(110, 2, 4.2, 1.1, 0.02, 0.7);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.25, ResourceSystem.ResourceType.MANA, 250, 45, 6, 0.8);
    }

    private boolean overcharged() { return System.currentTimeMillis() < overUntil; }
    private double burstCap() { return overcharged() ? 1.6875 : 1.5; }

    private void addCharge(Player self, double v) {
        boolean was = charge >= 100;
        charge = Math.min(100, charge + v);
        if (!was && charge >= 100) Kit.msg(self, "⚡ Attaque chargée prête !", NamedTextColor.YELLOW);
    }

    private void sync() {
        long now = System.currentTimeMillis();
        if (now >= hyperUntil) hyper = 0;
        double as = overcharged() ? 0.30 : 0, ms = overcharged() ? 1 + 0.15 + 0.015 * hyper : 1;
        if (as != overAS) { getStats().addBonusAttackSpeed(as - overAS); overAS = as; }
        if (ms != overMS) { getStats().multiplyMS(ms / overMS); overMS = ms; }
        double excess = BASE_AS * (1 + getStats().getBonusAttackSpeedRatio()) - burstCap();
        double ad = excess <= 0 ? 0 : 0.60 * 100 * excess / BASE_AS;
        getStats().addBonusAD(ad - excessAD);
        excessAD = ad;
    }

    @Override public void onTick(Player self) {
        Location at = self.getLocation();
        if (lastAt != null && lastAt.getWorld().equals(at.getWorld())) {
            double d = Kit.flatDistance(lastAt, at);
            if (d < 12 && d > 0.01) addCharge(self, d / 0.4); // 1 charge toutes les 40 unités
        }
        lastAt = at;
        sync();
    }
    @Override public void onDeath(Player self, Player killer) {
        charge = 100; overUntil = 0; hyperUntil = 0; lightningUntil = 0; lastAt = null;
        sync();
    }

    /** Un champion touché prolonge la surcharge et accélère Zeri. */
    private void overHit(LivingEntity t) {
        if (!overcharged() || !Kit.isChampion(t)) return;
        long now = System.currentTimeMillis();
        overUntil = Math.min(now + 5000, overUntil + 2500);
        hyper++; hyperUntil = now + 2500;
        sync();
    }

    /** L'attaque de base est magique et ne peut pas être critique : dégâts dans onHit. */
    @Override public double basicAttackDamage(Player attacker, LivingEntity target, double ad, boolean crit) { return 0; }

    class AA extends BasicAttackAbility {
        AA() { super("zeri", Material.LIGHTNING_ROD, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            double ap = s.getFinalAP();
            if (charge >= 100) {
                charge = 0;
                double hp = Kit.byLevel(c, 0.01, 0.11) * Kit.maxHp(t);
                Kit.magic(c, t, Kit.byLevel(c, 75, 160) + 1.10 * ap + (Kit.isMonster(t) ? Math.min(300, hp) : hp));
                Kit.burst(t.getLocation(), Material.YELLOW_STAINED_GLASS, 1);
                Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.7f, 1.7f);
                Zeri.this.getAbility(3).reduceCooldown(c, 0.5);
                overHit(t);
                return;
            }
            Kit.magic(c, t, Kit.byLevel(c, 10, 25) + 0.03 * ap);
            if (Kit.alive(t) && !Kit.isEpic(t) && Kit.hp(t) < Kit.byLevel(c, 70, 160) + 0.20 * ap) Kit.pure(c, t, Kit.hp(t) + 1);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Décharge magique qui achève les cibles très affaiblies. Batterie pleine (se déplacer, Rafale) : gros dégâts magiques selon les PV max.";
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_zeri", "Rafale", Material.BLAZE_ROD, AbilitySlot.Q,
                    new double[]{1.5}, 7.5, 0, DamageType.PHYSICAL);
            previewLine(7.5, 0.8);
        }
        /** Recharge = une attaque ; l'accélération de compétence ne compte pas. */
        @Override public double getCurrentCooldown(ChampionStats s) {
            return s == null ? 1 / BASE_AS : 1 / Math.max(0.2, Math.min(burstCap(), s.getFinalAttackSpeed()));
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 22, 26, 30, 34, 38) + Kit.at(getLevel(), 1.02, 1.04, 1.06, 1.08, 1.10) * s.getFinalAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean crit = Math.random() < s.getFinalCritChance(), over = overcharged();
            boolean lightning = System.currentTimeMillis() < lightningUntil;
            double dmg = dmg(s) * (crit ? s.getFinalCritDamage() : 1);
            int er = Math.max(1, getLevelSystem().getAbilityRank(3));
            double bolt = Kit.at(er, 22, 24, 26, 28, 30) + 0.20 * s.getFinalAP();
            double next = Kit.at(er, 0.80, 0.85, 0.90, 0.95, 1.0);
            int[] n = {0};
            Kit.shot(c, 7.5, 0.4, over ? 34 : 26, lightning, lightning ? Material.YELLOW_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS, e -> {
                boolean first = n[0]++ == 0;
                Kit.phys(c, e, dmg);
                if (lightning && Kit.alive(e)) Kit.magic(c, e, first ? bolt : bolt * next);
                overHit(e);
                if (!first) return;
                if (Kit.alive(e)) ItemEffects.applyOnHit(c, e, dmg, 1);
                BaseAbility dash = Zeri.this.getAbility(3);
                dash.reduceCooldown(c, crit ? 1.5 : 0.5);
                if (over) chain(c, e, 0.40 * s.getFinalAD() * (crit ? 1.40 : 1));
            }, null);
            addCharge(c, 10);
            Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST_FAR, 0.8f, crit ? 1.3f : 1.8f);
        }
        private void chain(Player c, LivingEntity from, double dmg) {
            List<LivingEntity> near = Kit.enemies(c, from.getLocation(), 6.5);
            near.remove(from);
            near.sort(java.util.Comparator.comparingDouble(e -> e.getLocation().distance(from.getLocation())));
            for (int i = 0; i < Math.min(4, near.size()); i++) {
                Kit.phys(c, near.get(i), dmg);
                Kit.impact(near.get(i), Material.YELLOW_STAINED_GLASS);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Salve en ligne : %.0f dégâts physiques, peut être critique et applique les effets à l'impact. Recharge liée à la vitesse d'attaque (1,5 par seconde au plus).", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_zeri", "Laser électrocuteur", Material.END_ROD, AbilitySlot.W,
                    new double[]{12, 11, 10, 9, 8}, 12, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 60, 70, 80, 90};
            previewLine(12, 0.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 70, 110, 150, 190) + s.getFinalAD() + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            int cast = (int) Math.round(Math.max(6, 11 - 5 * s.getBonusAttackSpeedRatio()));
            Kit.later(cast, () -> {
                if (!Kit.alive(c)) return;
                Vector dir = Kit.facing(c); // à l'horizontale : le sol ne compte pas comme un mur
                Kit.shotFrom(c, c.getEyeLocation().subtract(0, 0.4, 0), dir, 12, 0.4, 25, false, Material.LIGHT_BLUE_STAINED_GLASS, null,
                        e -> { zap(c, e, dmg, slow); overHit(e); }, (hits, at) -> {
                    if (!hits.isEmpty() || !at.clone().add(dir.clone().multiply(0.6)).getBlock().getType().isSolid()) return;
                    // Mur touché : laser de zone qui le traverse après 0,85 s
                    Kit.beam(at, dir, 15.5, Material.WHITE_STAINED_GLASS, 17);
                    Kit.reveal(c, at.clone().add(dir.clone().multiply(7)), 8, 35);
                    Kit.later(17, () -> {
                        if (!c.isOnline() || !Kit.hasChampion(c)) return;
                        for (var e : Kit.inLine(c, at, dir, 15.5, 1.0)) {
                            zap(c, e, Kit.isChampion(e) || Kit.isMonster(e) ? dmg * 1.5 : dmg, slow);
                            overHit(e);
                        }
                        Kit.beam(at, dir, 15.5, Material.YELLOW_STAINED_GLASS, 8);
                        c.getWorld().playSound(at, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1f, 1.2f);
                    });
                });
                Kit.sound(c, Sound.ENTITY_GUARDIAN_ATTACK, 1f, 1.8f);
            });
        }
        private void zap(Player c, LivingEntity e, double dmg, double slow) { Kit.phys(c, e, dmg); Kit.slow(e, slow, 40); }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Impulsion : %.0f dégâts physiques et ralentissement de %.0f%% (2 s). Contre un mur, devient un long laser de zone (%.0f aux champions et monstres).",
                    dmg(s), 100 * Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50), 1.5 * dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_zeri", "Charge ionique", Material.LIGHT_BLUE_DYE, AbilitySlot.E,
                    new double[]{24, 22.5, 21, 19.5, 18}, 3, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{90, 85, 80, 75, 70};
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            lightningUntil = System.currentTimeMillis() + 5000;
            Location over = overWall(c);
            if (over != null) {
                Kit.beam(c.getLocation().add(0, 1, 0), Kit.facing(c), Kit.flatDistance(c.getLocation(), over), Material.YELLOW_STAINED_GLASS, 8);
                Kit.blinkTo(c, over);
            } else Kit.dashForward(c, 3, 6 + s.getFinalMovementSpeed() / 100, null);
            Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.7f, 2f);
        }
        /** Point libre derrière un mur proche (null s'il n'y en a pas) : Zeri passe par-dessus. */
        private Location overWall(Player c) {
            Vector dir = Kit.facing(c);
            Location from = c.getLocation();
            if (!Kit.wallAhead(from, dir, 3)) return null;
            boolean inside = false;
            for (double d = 0.5; d <= 12; d += 0.5) {
                Location l = from.clone().add(dir.clone().multiply(d));
                if (!Kit.free(l)) { inside = true; continue; }
                if (!inside) continue;
                for (int y = 1; y <= 4; y++) if (l.clone().subtract(0, y, 0).getBlock().getType().isSolid()) return l;
            }
            return null;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée, par-dessus les murs aussi. Pendant 5 s, Rafale transperce et inflige %.0f dégâts magiques bonus. Rafale et attaques chargées réduisent la recharge.",
                    Kit.at(getLevel(), 22, 24, 26, 28, 30) + 0.20 * s.getFinalAP());
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_zeri", "Éruption électrique", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{80, 75, 70}, 0, 8.25, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.60 * s.getBonusAD() + 1.10 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                boolean champ = false;
                for (var e : Kit.enemies(c, c.getLocation(), 8.25)) {
                    champ |= Kit.isChampion(e);
                    Kit.magic(c, e, dmg);
                    Kit.impact(e, Material.YELLOW_STAINED_GLASS);
                }
                Kit.ring(c.getLocation(), 8.25, Material.YELLOW_STAINED_GLASS, 12);
                Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.8f, 1.6f);
                if (!champ) return;
                overUntil = System.currentTimeMillis() + 5000;
                sync();
                Kit.msg(c, "⚡ Surcharge !", NamedTextColor.YELLOW);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Décharge autour de Zeri : %.0f dégâts magiques. Si un champion est touché, surcharge de 5 s (prolongée par les coups) : vitesse, vitesse d'attaque et Rafale qui rebondit sur 4 ennemis.", dmg(s));
        }
    }
}
