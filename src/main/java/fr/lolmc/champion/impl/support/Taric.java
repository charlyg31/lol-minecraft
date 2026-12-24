package fr.lolmc.champion.impl.support;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Taric, valeurs du wiki LoL. */
public final class Taric extends BaseChampion {

    // Passif Plastronneur : deux attaques renforcées après chaque sort
    private int bravado = 0;
    private long bravadoUntil = 0;
    private boolean hasted = false;
    // Charges de Bénédiction stellaire
    private int stars = 1;
    private long nextStar = 0;
    // Allié lié par Bastion, et armure que le lien donne en ce moment à Taric
    private Player bound;
    private double ownArmor = 0;
    private int tick = 0;

    private static final Material GEM = Material.PINK_STAINED_GLASS;
    /** Étoile de gemmes qui descend du ciel. */
    private static final List<Fx.Part> STAR = List.of(
            new Fx.Part(Material.SEA_LANTERN, 0, 0, 0, 0.7, 0.7, 0.7), new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0, 0, 1.1, 1.1, 1.1),
            new Fx.Part(Material.AMETHYST_BLOCK, 0, 1.1, 0, 0.4, 1.3, 0.4), new Fx.Part(Material.AMETHYST_BLOCK, 0, -1.3, 0, 0.35, 1.7, 0.35),
            new Fx.Part(Material.AMETHYST_BLOCK, 1.0, 0, 0, 1.1, 0.35, 0.35), new Fx.Part(Material.AMETHYST_BLOCK, -1.0, 0, 0, 1.1, 0.35, 0.35),
            new Fx.Part(Material.AMETHYST_BLOCK, 0, 0, 1.0, 0.35, 0.35, 1.1), new Fx.Part(Material.AMETHYST_BLOCK, 0, 0, -1.0, 0.35, 0.35, 1.1),
            new Fx.Part(GEM, 0, 1.9, 0, 0.2, 0.9, 0.2), new Fx.Part(GEM, 0, 2.8, 0, 0.12, 1.2, 0.12));
    /** Bande au sol de la largeur exacte du rayon (1,4 bloc) sur sa longueur. */
    private static final List<Fx.Part> LANE = List.of(
            new Fx.Part(GEM, 0, 0.06, 2.88, 1.4, 0.05, 5.75), new Fx.Part(Material.PINK_CONCRETE, 0.7, 0.09, 2.88, 0.08, 0.1, 5.75),
            new Fx.Part(Material.PINK_CONCRETE, -0.7, 0.09, 2.88, 0.08, 0.1, 5.75), new Fx.Part(Material.AMETHYST_BLOCK, 0, 0.1, 5.7, 1.4, 0.1, 0.1),
            new Fx.Part(Material.SEA_LANTERN, 0, 1.5, 0.6, 0.35, 0.35, 0.35), new Fx.Part(GEM, 0, 1.5, 0.6, 0.6, 0.6, 0.6));

    public Taric() {
        super("taric", "Taric", ChampionRole.SUPPORT,
                new ChampionStats(645, 55, 0, 40, 28, 0.625, 0, 340, 1.5, 6));
        getStats().setGrowthStats(99, 3.5, 4.3, 2.05, 0.02, 0.5);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 300, 60, 8.5, 0.8);
    }

    private static boolean hidden(Player p) { return fr.lolmc.champion.kit.Stealth.is(p); }
    private void syncBravado() {
        if (bravadoUntil < System.currentTimeMillis()) bravado = 0;
        boolean on = bravado > 0;
        if (on == hasted) return;
        hasted = on;
        getStats().multiplyAS(on ? 2 : 0.5); // +100 % de vitesse d'attaque totale
    }
    /** Allié lié, s'il est vivant et à portée du lien (13 blocs). */
    private Player partner(Player c) {
        if (bound == null || !bound.isOnline() || !Kit.hasChampion(bound) || !Kit.alive(bound)
                || !bound.getWorld().equals(c.getWorld()) || Kit.isEnemy(c, bound)
                || bound.getLocation().distance(c.getLocation()) > 13) return null;
        return bound;
    }
    /** Taric, et l'allié lié d'où ses sorts partent aussi. */
    private List<Player> sources(Player c) {
        List<Player> l = new ArrayList<>();
        if (Kit.alive(c)) l.add(c);
        Player p = partner(c);
        if (p != null) l.add(p);
        return l;
    }

    @Override public void onAbilityCast(Player self, int slot) {
        bravado = Math.min(2, bravado + 2);
        bravadoUntil = System.currentTimeMillis() + 5000;
        syncBravado();
    }

    @Override public void onTick(Player self) {
        syncBravado();
        long now = System.currentTimeMillis();
        int max = Kit.rank(self, 1);
        if (max > 0) {
            if (stars >= max) nextStar = 0;
            else if (nextStar == 0) nextStar = now + (long) (15000 * getStats().getCooldownMultiplier());
            else if (now >= nextStar) { stars++; nextStar = 0; }
        }
        // Passif de Bastion : armure renouvelée chaque seconde pour Taric et son allié
        int rank = Kit.rank(self, 2);
        if (rank == 0 || ++tick % 4 != 0) return;
        double armor = Kit.at(rank, 0.06, 0.07, 0.08, 0.09, 0.10) * (getStats().getFinalArmor() - ownArmor);
        Kit.buff(20, () -> { getStats().addBonusArmor(armor); ownArmor += armor; },
                () -> { getStats().addBonusArmor(-armor); ownArmor -= armor; });
        Player p = partner(self);
        if (p == null) return;
        Kit.resist(p, armor, 0, 20);
        if (!hidden(self) && !hidden(p)) Fx.link(self, p, GEM, 0.08, 20); // lien visible tant qu'il tient
    }

    class AA extends BasicAttackAbility {
        AA() { super("taric", Material.MACE, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            syncBravado();
            if (bravado <= 0) return;
            bravado--;
            bravadoUntil = System.currentTimeMillis() + 5000;
            Kit.magic(c, t, Kit.byLevel(c, 25, 93) + 0.15 * s.getBonusArmor());
            Fx.cut(t, GEM, 2);
            double cut = 1 + Math.min(1, s.getFinalAbilityHaste() / 100); // 1 à 2 s selon la hâte
            for (int i = 1; i <= 3; i++) Taric.this.getAbility(i).reduceCooldown(c, cut);
            stars = Math.min(Math.max(1, Kit.rank(c, 1)), stars + 1);
            syncBravado();
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_taric", "Bénédiction stellaire", Material.AMETHYST_SHARD, AbilitySlot.Q,
                    new double[]{3, 3, 3, 3, 3}, 0, 3.25, DamageType.MAGICAL);
            resourceCost = 60;
        }
        private double perStar(ChampionStats s) { return 25 + 0.15 * s.getFinalAP() + 0.01 * s.getFinalMaxHP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (stars <= 0) { cancelCast(); Kit.msg(c, "Aucune charge", NamedTextColor.GRAY); return; }
            double heal = stars * perStar(s);
            Kit.msg(c, "✨ " + stars + " charge(s) : " + (int) heal + " PV", NamedTextColor.LIGHT_PURPLE);
            stars = 0;
            Set<Player> healed = new LinkedHashSet<>();
            for (Player p : sources(c)) {
                healed.addAll(Kit.allies(c, p.getLocation(), 3.25, true));
                if (hidden(p)) continue;
                Fx.wave(p.getLocation(), 3.25, GEM, 10);
                Fx.disc(p.getLocation(), 3.25, GEM, 12);
            }
            for (Player p : healed) { Kit.heal(c, p, heal); if (!hidden(p)) Fx.rise(p, Material.AMETHYST_BLOCK, 9); }
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Consomme toutes les charges (%d au plus) pour soigner Taric et les alliés proches de %.0f PV par charge. Une charge toutes les 15 s, et une par attaque de Plastronneur.",
                    Math.min(5, getLevel()), perStar(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_taric", "Bastion", Material.PINK_STAINED_GLASS, AbilitySlot.W,
                    new double[]{15, 15, 15, 15, 15}, 8, 0, DamageType.MAGICAL);
            resourceCost = 60;
        }
        private double pct() { return Kit.at(getLevel(), 0.07, 0.08, 0.09, 0.10, 0.11); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAlly(c, 8.65);
            if (ally != null) bound = ally;
            else if (partner(c) == null) { // sur soi sans lien : l'allié le plus proche est lié
                bound = Kit.allies(c, c.getLocation(), 13, false).stream()
                        .min(java.util.Comparator.comparingDouble(p -> p.getLocation().distanceSquared(c.getLocation()))).orElse(null);
            }
            Kit.shield(c, c, pct() * Kit.maxHp(c), 50);
            Player p = partner(c);
            if (p != null) {
                Kit.shield(c, p, pct() * Kit.maxHp(p), 50);
                Kit.msg(p, "🛡 Lié à Taric", NamedTextColor.LIGHT_PURPLE);
                Kit.msg(c, "🛡 Lié à " + p.getName(), NamedTextColor.LIGHT_PURPLE);
                Fx.shield(p, GEM, 50);
                if (!hidden(p)) Fx.link(c, p, Material.AMETHYST_BLOCK, 0.16, 20);
            }
            Fx.shield(c, GEM, 50);
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lie Taric à un allié et les protège 2,5 s d'un bouclier de %.0f%% de leurs PV max. Tant que le lien tient, l'allié gagne %.0f armure et les sorts de Taric partent aussi de lui.",
                    100 * pct(), Kit.at(getLevel(), 0.06, 0.07, 0.08, 0.09, 0.10) * s.getFinalArmor());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_taric", "Éblouissement", Material.GLOWSTONE_DUST, AbilitySlot.E,
                    new double[]{16, 15, 14, 13, 12}, 5.75, 0, DamageType.MAGICAL);
            resourceCost = 40;
            previewLine(5.75, 1.4);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 90, 130, 170, 210, 250) + 0.50 * s.getFinalAP() + 0.50 * s.getBonusArmor();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            var dir = Kit.facing(c); // la direction est fixée au lancer, le départ suit Taric et son allié
            double yaw = Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
            for (Player p : sources(c)) { // l'annonce suit chaque source jusqu'au tir
                if (hidden(p)) continue;
                Fx.Model lane = Fx.model(p.getLocation(), yaw, 1, 20, LANE);
                Kit.repeat(0, 1, 20, _ -> {
                    if (!lane.alive()) return;
                    if (hidden(p) || !sources(c).contains(p)) lane.remove(); else lane.move(p.getLocation());
                });
            }
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.5f);
            Kit.later(20, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Set<LivingEntity> hits = new LinkedHashSet<>();
                for (Player p : sources(c)) {
                    Fx.beam(p.getLocation().add(0, 1, 0), dir, 5.75, 1.3, Material.WHITE_STAINED_GLASS, GEM, 10);
                    Fx.scatter(p.getLocation().add(dir.clone().multiply(5.2)), 1.2, Material.AMETHYST_BLOCK, 8);
                    hits.addAll(Kit.inLine(c, p.getLocation(), dir, 5.75, 0.7));
                }
                for (var e : hits) { Kit.magic(c, e, dmg); Kit.stun(e, 30); Fx.itemOn(e, Material.AMETHYST_SHARD, 2.7, 0.7, 30); }
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1.2f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 1 s, un rayon part de Taric et de l'allié lié : %.0f dégâts magiques et étourdissement de 1,5 s.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_taric", "Lumière cosmique", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{180, 150, 120}, 0, 4, DamageType.MAGICAL);
            resourceCost = 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            for (Player p : sources(c)) { // cercle collé à chaque source, étoile qui touche le sol à 2,5 s
                if (hidden(p)) continue;
                Fx.ringOn(p, 4, Material.PURPLE_STAINED_GLASS, 50);
                Fx.Model star = Fx.model(p.getLocation().add(0, 16, 0), 0, 0.6, 52, STAR);
                Kit.repeat(0, 1, 50, i -> {
                    if (!star.alive()) return;
                    if (hidden(p) || !sources(c).contains(p)) { star.remove(); return; }
                    double x = (i + 1) / 50.0;
                    star.move(p.getLocation().add(0, 2.2 + 13.8 * (1 - x * x), 0));
                    if (i % 5 == 0) star.pose(9 * i, 0, 0.6 + 0.6 * x, 5);
                });
            }
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1.5f, 0.8f);
            Kit.later(50, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Set<Player> saved = new LinkedHashSet<>();
                for (Player p : sources(c)) {
                    saved.addAll(Kit.allies(c, p.getLocation(), 4, true));
                    if (hidden(p)) continue;
                    Fx.wave(p.getLocation(), 4, Material.PURPLE_STAINED_GLASS, 10);
                    Fx.pillar(p.getLocation(), 1.6, 9, GEM, 14);
                    Fx.scatter(p.getLocation(), 4, Material.AMETHYST_BLOCK, 14);
                }
                for (Player p : saved) {
                    Kit.untargetable(p, 50);
                    Kit.msg(p, "🌟 Invulnérable !", NamedTextColor.LIGHT_PURPLE);
                    Fx.shield(p, Material.MAGENTA_STAINED_GLASS, 50); // cristal pendant toute l'invulnérabilité
                    Fx.ringOn(p, 0.8, Material.AMETHYST_BLOCK, 50);
                }
                Kit.sound(c, Sound.BLOCK_END_PORTAL_SPAWN, 0.4f, 1.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Après 2,5 s, Taric et les alliés autour de lui (et de l'allié lié) deviennent invulnérables pendant 2,5 s.";
        }
    }
}
