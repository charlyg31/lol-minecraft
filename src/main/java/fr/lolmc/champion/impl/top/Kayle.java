package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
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

import java.util.List;

/** Kayle, valeurs du wiki LoL. */
public final class Kayle extends BaseChampion {

    // Passif Ascension divine : Zèle (cumuls de vitesse d'attaque), puis attaques à distance (6),
    // vagues de feu (11) et exaltation permanente (16)
    private int zeal = 0;
    private long zealUntil = 0;
    private double appliedAS = 0, appliedMS = 0;

    public Kayle() {
        super("kayle", "Kayle", ChampionRole.TOP,
                new ChampionStats(670, 50, 0, 26, 22, 0.625, 0, 335, 5, 5));
        getStats().setGrowthStats(92, 2.5, 4.2, 1.3, 0.015, 0.5);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5, ResourceSystem.ResourceType.MANA, 330, 50, 8, 0.8);
    }

    private boolean exalted() { return zeal >= 5; }

    /** Met à jour portée, vitesse d'attaque et vitesse selon le niveau et les cumuls. */
    private void refresh(Player c) {
        int lvl = Kit.level(c);
        if (lvl >= 16) zeal = 5;
        else if (System.currentTimeMillis() > zealUntil) zeal = 0;
        double range = lvl >= 16 ? 625 : lvl >= 6 ? 525 : 175;
        if (EmpoweredAttack.isArmed(c.getUniqueId())) range = Math.max(525, range);
        setLolAttackRange(range);
        double as = 0.06 * zeal, ms = exalted() ? 33.5 : 0;
        if (as != appliedAS) { getStats().addBonusAttackSpeed(as - appliedAS); appliedAS = as; }
        if (ms != appliedMS) { getStats().addBonusMoveSpeed(ms - appliedMS); appliedMS = ms; }
    }

    @Override public void onTick(Player self) { refresh(self); }

    @Override public void onDeath(Player self, Player killer) { zealUntil = 0; refresh(self); }

    class AA extends BasicAttackAbility {
        AA() { super("kayle", Material.GOLDEN_SWORD, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            int e = Kit.rank(c, 3);
            if (e > 0) Kit.magic(c, t, onHitDamage(e, s));
            boolean wave = exalted() && Kit.level(c) >= 11;
            zeal = Math.min(5, zeal + 1);
            zealUntil = System.currentTimeMillis() + 5000;
            refresh(c);
            if (!wave) return;
            double fire = 20 + 21 * Math.max(0, Kit.level(c) - 11) / 7.0 + 0.10 * s.getBonusAD() + 0.25 * s.getFinalAP();
            Vector dir = t.getLocation().add(0, 1, 0).toVector().subtract(c.getEyeLocation().toVector());
            Kit.shotFrom(c, c.getEyeLocation(), dir, 7.55, 1.0, 28, true, Material.BLAZE_POWDER, null,
                    x -> Kit.magic(c, x, fire), null);
        }
    }

    private double onHitDamage(int rank, ChampionStats s) {
        return Kit.at(rank, 15, 20, 25, 30, 35) + 0.10 * s.getBonusAD() + 0.20 * s.getFinalAP();
    }

    class Q extends BaseAbility {
        Q() {
            super("q_kayle", "Incandescence", Material.GOLDEN_SWORD, AbilitySlot.Q,
                    new double[]{10, 9.5, 9, 8.5, 8}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
            previewLine(9, 1.5);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.60 * s.getBonusAD() + 0.50 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.25, 0.30, 0.35, 0.40, 0.45);
            Vector dir = Kit.facing(c);
            Kit.shot(c, 9, 0.75, 16, false, Material.GOLDEN_SWORD, null, (hit, at) -> {
                if (hit.isEmpty()) return;
                // L'épée s'agrandit : petite croix au point d'impact, prolongée de 4 blocs vers l'arrière de la cible
                Location center = at.clone().add(dir.clone().multiply(1)).subtract(0, 1, 0);
                List<LivingEntity> all = Kit.enemies(c, center, 1.5);
                for (var e : Kit.inLine(c, center, dir, 4, 0.9)) if (!all.contains(e)) all.add(e);
                for (var e : hit) if (!all.contains(e)) all.add(e);
                Kit.burst(at, Material.YELLOW_STAINED_GLASS, 1.5);
                Kit.beam(at, dir, 5, Material.YELLOW_STAINED_GLASS, 6);
                for (var e : all) {
                    Kit.magic(c, e, dmg);
                    Kit.slow(e, slow, 40);
                    Kit.shredArmor(e, 0.15, 80);
                    Kit.shredMR(e, 0.15, 80);
                }
            });
            Kit.sound(c, Sound.ENTITY_BLAZE_SHOOT, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Épée céleste : %.0f dégâts magiques au premier ennemi et à ceux derrière lui, ralentis (2 s) et privés de 15%% d'armure et de RM (4 s).", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_kayle", "Bénédiction céleste", Material.FEATHER, AbilitySlot.W,
                    new double[]{15, 15, 15, 15, 15}, 9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
        }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 55, 80, 105, 130, 155) + 0.25 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAlly(c, 9.65);
            if (ally == null) // sans cible : l'allié proche le plus blessé
                for (Player p : Kit.allies(c, c.getLocation(), 9.65, false))
                    if (ally == null || Kit.hpRatio(p) < Kit.hpRatio(ally)) ally = p;
            double ms = Kit.at(getLevel(), 0.24, 0.28, 0.32, 0.36, 0.40) + 0.08 * s.getFinalAP() / 100;
            for (Player p : ally == null ? List.of(c) : List.of(c, ally)) {
                Kit.heal(c, p, heal(s));
                Kit.speed(p, ms, 40);
                Kit.ring(p.getLocation(), 1.2, Material.YELLOW_STAINED_GLASS, 12);
            }
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Soigne Kayle et un allié de %.0f PV et les accélère pendant 2 s.", heal(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_kayle", "Lame de feu stellaire", Material.BLAZE_ROD, AbilitySlot.E,
                    new double[]{8, 7.5, 7, 6.5, 6}, 0, 0, DamageType.MAGICAL);
        }
        private double pct(ChampionStats s) {
            return Kit.at(getLevel(), 0.08, 0.085, 0.09, 0.095, 0.10) + 0.015 * s.getFinalAP() / 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double pct = pct(s);
            EmpoweredAttack.arm(c, 6000, (a, target, normal) -> {
                double dmg = pct * Kit.missingHp(target);
                if (!Kit.isChampion(target)) dmg = Math.min(400, dmg);
                Location at = target.getLocation();
                Kit.magic(a, target, dmg);
                Kit.impact(target, Material.ORANGE_STAINED_GLASS);
                if (Kit.level(a) >= 11) { // niveau 11 : l'attaque explose
                    Kit.burst(at, Material.ORANGE_STAINED_GLASS, 3.5);
                    for (var e : Kit.enemies(a, at, 3.5)) if (!e.equals(target)) Kit.magic(a, e, dmg);
                }
                return false;
            });
            refresh(c);
            Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : attaques +%.0f dégâts magiques. Actif : la prochaine attaque (6 s), à distance, inflige en plus %.1f%% des PV manquants ; elle explose au niveau 11.",
                    onHitDamage(getLevel(), s), pct(s) * 100);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_kayle", "Jugement divin", Material.TOTEM_OF_UNDYING, AbilitySlot.R,
                    new double[]{140, 110, 80}, 9, 6.75, DamageType.MAGICAL);
            resourceCosts = new double[]{100, 50, 0};
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 200, 300, 400) + s.getBonusAD() + 0.70 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAllyOrSelf(c, 9.65);
            double dmg = dmg(s), radius = Kit.at(getLevel(), 6.75, 6.75, 7.75);
            Kit.untargetable(ally, 50);
            Kit.msg(ally, "✨ Invulnérable !", NamedTextColor.GOLD);
            Location[] at = {ally.getLocation()};
            Kit.repeat(0, 5, 10, i -> {
                if (Kit.alive(ally)) at[0] = ally.getLocation();
                Kit.ring(at[0], radius, Material.YELLOW_STAINED_GLASS, 6);
            });
            Kit.later(50, () -> { // les épées tombent à la fin de l'invulnérabilité
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Location center = Kit.alive(ally) ? ally.getLocation() : at[0];
                Kit.burst(center, Material.GOLD_BLOCK, radius);
                for (var e : Kit.enemies(c, center, radius)) Kit.magic(c, e, dmg);
                center.getWorld().playSound(center, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1f, 1.2f);
            });
            Kit.sound(c, Sound.ITEM_TOTEM_USE, 0.8f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Rend Kayle ou l'allié visé invulnérable 2,5 s, puis une pluie d'épées inflige %.0f dégâts magiques autour de lui.", dmg(s));
        }
    }
}
