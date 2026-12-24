package fr.lolmc.champion.impl.support;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.ProjectileBlock;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Braum, valeurs du wiki LoL. */
public final class Braum extends BaseChampion {

    // Passif Coups étourdissants
    private final Stacks blows = new Stacks(4, 4000);
    private final Map<UUID, Long> immune = new HashMap<>();
    private final Map<UUID, Long> allyDamage = new HashMap<>(); // dégâts des alliés au dernier relevé
    // Incassable
    private long guardUntil = 0;
    private double guard = 0;
    private boolean firstHit = false;

    private final Map<UUID, List<Display>> marks = new HashMap<>(); // glaçon qui grossit à chaque coup
    private Fx.Model door; // bouclier levé

    private static final Material ICE = Material.LIGHT_BLUE_STAINED_GLASS, FROST = Material.PACKED_ICE;
    /** Éclat de glace en pointe de flèche. */
    private static final List<Fx.Part> SHARD = List.of(
            new Fx.Part(Material.BLUE_ICE, 0, 0, 0.5, 0.35, 0.35, 0.9), new Fx.Part(FROST, 0, 0, 0, 0.75, 0.5, 0.7), new Fx.Part(FROST, 0, 0.25, -0.4, 0.3, 0.3, 0.8, 0.5),
            new Fx.Part(FROST, 0.45, 0, -0.4, 0.3, 0.25, 0.8), new Fx.Part(FROST, -0.45, 0, -0.4, 0.3, 0.25, 0.8), new Fx.Part(ICE, 0, 0, -1.1, 0.5, 0.35, 0.9));
    /** Porte-bouclier : cadre de fer et vitre de glace, pour voir à travers. */
    private static final List<Fx.Part> DOOR = List.of(
            new Fx.Part(ICE, 0, 1.1, 1.2, 1.7, 2.0, 0.08), new Fx.Part(Material.IRON_BLOCK, 0.95, 1.1, 1.2, 0.2, 2.3, 0.2), new Fx.Part(Material.IRON_BLOCK, -0.95, 1.1, 1.2, 0.2, 2.3, 0.2),
            new Fx.Part(Material.IRON_BLOCK, 0, 2.2, 1.2, 1.9, 0.2, 0.2), new Fx.Part(Material.IRON_BLOCK, 0, 0.05, 1.2, 1.9, 0.2, 0.2),
            new Fx.Part(Material.GOLD_BLOCK, 0, 0.65, 1.28, 0.45, 0.45, 0.12), new Fx.Part(ICE, 1.35, 1.1, 1.0, 0.6, 1.8, 0.08), new Fx.Part(ICE, -1.35, 1.1, 1.0, 0.6, 1.8, 0.08));
    /** Tronçon du champ de glace : dalle à la vraie largeur et pointes. */
    private static final List<Fx.Part> FISSURE = List.of(
            new Fx.Part(FROST, 0, 0.05, 0, 2.3, 0.08, 1.4), new Fx.Part(Material.BLUE_ICE, 0.65, 0.45, 0.1, 0.35, 1.1, 0.35, 0.4), new Fx.Part(Material.BLUE_ICE, -0.6, 0.35, -0.3, 0.35, 0.9, 0.35, -0.4),
            new Fx.Part(ICE, 0, 0.6, 0.3, 0.4, 1.4, 0.4, 0.25));

    /** Modèle qui avance avec le projectile ; à retirer quand celui-ci s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double speed, double range, List<Fx.Part> parts) {
        Location l = from.clone().setDirection(dir);
        int ticks = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(from, l.getYaw(), 1, ticks + 3, parts);
        m.pose(l.getYaw(), l.getPitch(), 1, 1);
        Vector step = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, ticks, i -> m.move(from.clone().add(step.clone().multiply(i + 1))));
        return m;
    }

    private void mark(LivingEntity t, int n) {
        var old = marks.remove(t.getUniqueId());
        if (old != null) Fx.clear(old);
        if (n > 0) marks.put(t.getUniqueId(), Fx.itemOn(t, FROST, 2.6, 0.2 + 0.17 * n, 80));
    }

    public Braum() {
        super("braum", "Braum", ChampionRole.SUPPORT,
                new ChampionStats(610, 55, 0, 35, 32, 0.644, 0, 335, 1.25, 8.5));
        getStats().setGrowthStats(112, 3.2, 5, 2.05, 0.035, 1);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 311, 45, 7, 0.8);
    }

    private double blow(Player c) { return Kit.byLevel(c, 26, 196); }

    private boolean isImmune(LivingEntity t) { return immune.getOrDefault(t.getUniqueId(), 0L) > System.currentTimeMillis(); }

    /** Un coup de plus ; le quatrième étourdit. */
    private void stack(Player c, LivingEntity t) {
        if (isImmune(t) || !Kit.alive(t)) return;
        int n = blows.add(t);
        mark(t, n < 4 ? n : 0);
        if (n < 4) return;
        blows.consume(t);
        immune.put(t.getUniqueId(), System.currentTimeMillis() + (long) Kit.byStep(c, new int[]{7, 13}, 8000, 6000, 4000));
        Kit.magic(c, t, blow(c));
        Kit.stun(t, (int) Kit.byLevel(c, 25, 35));
        Fx.explode(t.getLocation(), 1.3, ICE, FROST);
        Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 0.7f, 1.4f);
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        immune.values().removeIf(v -> v < now);
        // Les attaques des alliés comptent aussi : allié verrouillé sur la cible qui vient d'attaquer
        // et dont les dégâts aux champions ont augmenté
        var board = LolPlugin.getInstance().getMatchScoreboard();
        var attacks = LolPlugin.getInstance().getAutoAttackManager();
        if (board == null || attacks == null) return;
        for (Player a : Kit.allies(c, c.getLocation(), 20, false)) {
            long total = board.getCurrent(a).damageDealt;
            Long before = allyDamage.put(a.getUniqueId(), total);
            if (before == null || total <= before || attacks.canAutoAttack(a)) continue;
            for (Player e : Kit.enemyChampions(c, a.getLocation(), Kit.champ(a).getAutoAttackRange() + 1))
                if (blows.get(e) > 0 && attacks.isLockedOn(a, e)) { stack(c, e); break; }
        }
    }

    private boolean inFront(Player c, Location from) {
        return Kit.toward(c.getLocation(), from).dot(Kit.facing(c)) >= 0;
    }

    @Override public double incomingMultiplier(Player c, Player attacker, DamageUtil.Type type, boolean ability) {
        if (attacker == null || System.currentTimeMillis() >= guardUntil || !inFront(c, attacker.getLocation())) return 1;
        if (firstHit) { firstHit = false; Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 0.8f); return 0; }
        return 1 - guard;
    }

    @Override public void onDeath(Player c, Player killer) { guardUntil = 0; ProjectileBlock.remove(c); if (door != null) door.remove(); }

    class AA extends BasicAttackAbility {
        AA() { super("braum", Material.IRON_DOOR, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (isImmune(t)) { Kit.magic(c, t, 0.40 * blow(c)); Fx.cut(t, ICE, 1); }
            else stack(c, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_braum", "Morsure de l'hiver", Material.PACKED_ICE, AbilitySlot.Q,
                    new double[]{8, 7.5, 7, 6.5, 6}, 10.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{45, 50, 55, 60, 65};
            previewLine(10.5, 1.2);
        }
        private double dmg() { return Kit.at(getLevel(), 75, 120, 165, 210, 255) + 0.025 * getHPSystem().getMaxHP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg();
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.sound(c, Sound.ENTITY_SNOW_GOLEM_SHOOT, 1f, 0.7f);
                Fx.Model shard = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 17, 10.5, SHARD);
                Kit.shot(c, 10.5, 0.6, 17, false, null, e -> {
                    Kit.magic(c, e, dmg);
                    Kit.slowDecaying(e, 0.70, 40);
                    stack(c, e);
                    Fx.scatter(e.getLocation().add(0, 0.6, 0), 1.2, FROST, 9);
                    Fx.ringOn(e, 0.8, ICE, 40); // ralenti
                }, (hit, end) -> shard.remove());
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Éclat de glace : %.0f dégâts magiques au premier ennemi, ralenti de 70%% (décroît sur 2 s), "
                    + "et applique Coups étourdissants.", dmg());
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_braum", "Bouclier humain", Material.IRON_CHESTPLATE, AbilitySlot.W,
                    new double[]{12, 11, 10, 9, 8}, 6.5, 0, DamageType.PHYSICAL);
            resourceCost = 40;
        }
        private void protect(Player p, double ratio) {
            ChampionStats st = Kit.stats(p);
            double flat = Kit.at(getLevel(), 20, 25, 30, 35, 40);
            Kit.resist(p, flat + ratio * Math.max(0, st.getBonusArmor()), flat + ratio * Math.max(0, st.getBonusMagicResistValue()), 60);
            Fx.rise(p, FROST, 8);
            Fx.ringOn(p, 0.8, Material.IRON_BLOCK, 60);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = Kit.aimedAlly(c, 7.15);
            if (ally == null) { protect(c, 0.36); return; }
            Fx.trail(c, ICE, 10);
            Kit.dashTo(c, ally, 15, () -> {
                protect(c, 0.36);
                if (Kit.hasChampion(ally)) protect(ally, 0.12);
                Fx.wave(c.getLocation(), 1.6, ICE, 8);
                Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit vers un allié ; Braum et lui gagnent %.0f armure et RM (plus un %% des leurs) 3 s. "
                    + "Sans allié visé : sur lui-même.", Kit.at(getLevel(), 20, 25, 30, 35, 40));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_braum", "Incassable", Material.SHIELD, AbilitySlot.E,
                    new double[]{16, 14, 12, 10, 8}, 0, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{30, 35, 40, 45, 50};
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int ticks = (int) Kit.at(getLevel(), 60, 65, 70, 75, 80);
            guard = Kit.at(getLevel(), 0.35, 0.40, 0.45, 0.50, 0.55);
            guardUntil = System.currentTimeMillis() + ticks * 50L;
            firstHit = true;
            ProjectileBlock.front(c, 2, 180, ticks, caster -> { firstHit = false; Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 1f); });
            Kit.speed(c, 0.10, ticks);
            if (door != null) door.remove();
            door = Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.3, ticks + 2, DOOR);
            door.ride(c, 1, ticks);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_NETHERITE, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lève son bouclier %.2f s : arrête les projectiles venant de face, annule le premier coup d'un champion, "
                    + "puis -%.0f%% de dégâts de face. +10%% de vitesse.", Kit.at(getLevel(), 3, 3.25, 3.5, 3.75, 4), Kit.at(getLevel(), 35, 40, 45, 50, 55));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_braum", "Fissure glaciale", Material.BLUE_ICE, AbilitySlot.R,
                    new double[]{130, 115, 100}, 12, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(12, 2.3);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), longest = Kit.at(getLevel(), 20, 30, 40), slow = Kit.at(getLevel(), 0.40, 0.50, 0.60);
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, 10);
            // Annonce : cercle du coup de bouclier et ligne de la fissure
            Kit.ring(c.getLocation(), 3, ICE, 10);
            Fx.crack(c.getLocation(), dir, 12, ICE, 8);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getLocation().add(0, 1.1, 0);
                Kit.sound(c, Sound.BLOCK_GLASS_BREAK, 1.5f, 0.5f);
                boolean[] first = {true};
                java.util.Set<UUID> hit = new java.util.HashSet<>();
                java.util.function.Consumer<LivingEntity> strike = e -> {
                    if (!hit.add(e.getUniqueId())) return;
                    double far = Math.min(1, Kit.flatDistance(from, e.getLocation()) / 6); // plus long s'il est loin
                    int air = first[0] ? (int) (12 + (longest - 12) * far) : 12;
                    first[0] = false;
                    Kit.magic(c, e, dmg);
                    Kit.knockup(e, air);
                };
                Location ground = from.clone().subtract(0, 1.1, 0).setDirection(dir);
                Fx.wave(ground, 3, ICE, 8);
                Fx.scatter(ground, 3, FROST, 10);
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 3)) strike.accept(e);
                double[] limit = {12};
                Kit.shotFrom(c, from, dir, 12, 1.15, 14, true, null, null, strike, (l, end) -> limit[0] = Math.max(1, Kit.flatDistance(from, end)));
                int[] placed = {0};
                Kit.repeat(0, 1, 98, i -> { // la glace avance avec la fissure, puis tient 4 s
                    int left = (int) (limit[0] / 0.7) + 80 - i;
                    if (left <= 0 || !c.isOnline() || !Kit.hasChampion(c)) return;
                    double reach = Math.min(limit[0], 0.7 * (i + 1));
                    while ((placed[0] + 0.5) * 1.4 <= reach) {
                        Fx.Model piece = Fx.model(ground.clone().add(dir.clone().multiply((placed[0]++ + 0.5) * 1.4)), ground.getYaw(), 0.2, left, FISSURE);
                        Kit.later(1, () -> piece.pose(ground.getYaw(), 0, 1, 3));
                    }
                    if (i % 5 == 0) for (LivingEntity e : Kit.inLine(c, ground, dir, reach, 1.15)) Kit.slow(e, slow, 6);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fissure : %.0f dégâts magiques et projection (jusqu'à %.1f s pour le premier touché), "
                    + "puis champ de glace qui ralentit de %.0f%% pendant 4 s.", dmg(s), Kit.at(getLevel(), 1, 1.5, 2), Kit.at(getLevel(), 40, 50, 60));
        }
    }
}
