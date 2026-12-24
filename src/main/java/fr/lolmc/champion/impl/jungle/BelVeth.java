package fr.lolmc.champion.impl.jungle;

import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.game.JungleManager;
import fr.lolmc.game.MinionManager;
import fr.lolmc.util.MobCombat;
import fr.lolmc.util.TargetingUtil.DmgType;
import org.bukkit.Location;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Endermite;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Bel'Veth, valeurs du wiki LoL. */
public final class BelVeth extends BaseChampion {

    private static final double BASE_AS = 0.67;
    private record Coral(Location at, BlockDisplay display, boolean enhanced) {}

    private int lavender = 0;
    private long burstUntil = 0;         // +20 % de vitesse d'attaque après un sort
    private double asApplied = 0;
    private final Stacks bites = new Stacks(1000, 5000); // passif de l'ultime
    private final List<Coral> corals = new ArrayList<>();
    // Forme véritable
    private boolean trueForm = false, remoras = false;
    private long formUntil = 0;
    private double formHp = 0, formAs = 0;

    private static final List<Part> TAIL = List.of( // queue de 6,6 blocs, large nageoire au bout
            new Part(Material.PURPLE_TERRACOTTA, 0, 0, 0.8, 0.9, 0.5, 1.6), new Part(Material.PURPLE_TERRACOTTA, 0, 0, 2.2, 0.75, 0.42, 1.4),
            new Part(Material.MAGENTA_TERRACOTTA, 0, 0, 3.5, 0.6, 0.36, 1.4), new Part(Material.PURPLE_TERRACOTTA, 0, 0, 4.7, 0.48, 0.3, 1.2),
            new Part(Material.MAGENTA_CONCRETE, 0, 0.02, 5.9, 2.0, 0.14, 0.9), new Part(Material.PURPLE_STAINED_GLASS, 0, 0, 6.3, 1.4, 0.1, 0.6),
            new Part(Material.AMETHYST_BLOCK, 0, 0.3, 2.2, 0.16, 0.3, 0.5), new Part(Material.AMETHYST_BLOCK, 0, 0.26, 3.6, 0.14, 0.28, 0.45));
    private static final List<Part> MANTA = List.of( // forme véritable : raie du Néant, ailes déployées
            new Part(Material.PURPLE_TERRACOTTA, 0, 0, 0, 1.1, 0.5, 2.0), new Part(Material.MAGENTA_TERRACOTTA, 0, 0.05, 1.2, 0.9, 0.4, 0.6),
            new Part(Material.PURPLE_CONCRETE, 1.2, 0.1, 0.1, 1.4, 0.16, 1.5), new Part(Material.PURPLE_CONCRETE, -1.2, 0.1, 0.1, 1.4, 0.16, 1.5),
            new Part(Material.MAGENTA_STAINED_GLASS, 2.3, 0.2, -0.1, 1.0, 0.1, 0.9), new Part(Material.MAGENTA_STAINED_GLASS, -2.3, 0.2, -0.1, 1.0, 0.1, 0.9),
            new Part(Material.PURPLE_TERRACOTTA, 0, 0, -1.6, 0.35, 0.25, 1.4), new Part(Material.AMETHYST_BLOCK, 0, 0, -2.6, 0.18, 0.15, 0.9),
            new Part(Material.SEA_LANTERN, 0.32, 0.22, 1.35, 0.14, 0.14, 0.14), new Part(Material.SEA_LANTERN, -0.32, 0.22, 1.35, 0.14, 0.14, 0.14));

    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }

    public BelVeth() {
        super("belveth", "Bel'Veth", ChampionRole.JUNGLE,
                new ChampionStats(580, 55, 0, 28, 32, BASE_AS, 0, 340, 1.5, 6));
        getStats().setGrowthStats(105, 1.5, 5, 2.05, 0, 0.6);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
    }

    // ── Passif Mer de lavande ──

    private void updateAttackSpeed(Player c) {
        double want = lavender * Kit.byLevel(c, 0.001, 0.02) + (System.currentTimeMillis() < burstUntil ? 0.20 : 0);
        getStats().addBonusAttackSpeed(want - asApplied);
        asApplied = want;
    }
    @Override public void onAbilityCast(Player self, int slot) {
        burstUntil = System.currentTimeMillis() + 3000;
        updateAttackSpeed(self);
    }
    @Override public void onTick(Player self) {
        updateAttackSpeed(self);
        if (trueForm && System.currentTimeMillis() > formUntil) endForm();
    }
    /** Pas de plafond de vitesse d'attaque : ce qui dépasse 2,5 attaques/s devient des dégâts. */
    @Override public double basicAttackDamage(Player attacker, LivingEntity target, double ad, boolean crit) {
        double uncapped = BASE_AS * (1 + getStats().getBonusAttackSpeedRatio()) * (1 + formAs);
        return super.basicAttackDamage(attacker, target, ad, crit) * Math.max(1, uncapped / 2.5);
    }
    private void gain(Player c, int n) {
        lavender += n;
        Kit.msg(c, "💜 Lavande : " + lavender, NamedTextColor.LIGHT_PURPLE);
    }
    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        gain(self, 2);
        spawnCoral(self, victim.getLocation(), false);
    }
    @Override public void onUnitKill(Player self, LivingEntity victim) {
        if (Kit.isMonster(victim)) {
            if (Kit.isEpic(victim)) {
                gain(self, 2);
                var type = JungleManager.getMonsterType(victim);
                spawnCoral(self, victim.getLocation(), type == JungleManager.MonsterType.BARON
                        || type == JungleManager.MonsterType.HERALD || type == JungleManager.MonsterType.VOIDGRUB);
            } else if (Kit.maxHp(victim) >= 1150) gain(self, 1); // grands monstres
            return;
        }
        String kind = MinionManager.getMinionTypeTag(victim);
        if (kind == null) return;
        boolean cannon = kind.equals("cannon"), sup = kind.equals("super");
        if (cannon || sup) gain(self, 1);
        if (!trueForm || !remoras) return;
        if (sup) { remora(self, victim, false); remora(self, victim, false); remora(self, victim, true); remora(self, victim, true); }
        else {
            if (!kind.equals("caster")) remora(self, victim, false);
            if (kind.equals("caster") || cannon) remora(self, victim, true);
        }
    }

    // ── Forme véritable ──

    private void remora(Player c, LivingEntity from, boolean ranged) {
        Summon r = Summon.of(c, from.getLocation(), Endermite.class, "Rémora du Néant")
                .hp(Kit.maxHp(from) * Kit.at(Kit.rank(c, 4), 0.20, 0.45, 0.70)).scale(1.6).speed(1.5).life(1200)
                .attack(1.10 * MobCombat.getAD(from), ranged ? 0.52 : 1.25, ranged ? 5.5 : 1.6, DmgType.PHYSICAL);
        if (ranged) r.ranged(Material.AMETHYST_SHARD);
        r.spawn();
    }
    private void spawnCoral(Player c, Location at, boolean enhanced) {
        if (Kit.rank(c, 4) == 0) return;
        Coral coral = new Coral(at.clone(), Kit.display(at, enhanced ? Material.CRYING_OBSIDIAN : Material.BUBBLE_CORAL_BLOCK, 0.9f, 0.6f), enhanced);
        corals.add(coral);
        Kit.later(300, () -> { corals.remove(coral); coral.display().remove(); });
    }
    private void startForm(Player c, boolean enhanced) {
        endForm();
        int r = Kit.rank(c, 4);
        ChampionStats s = getStats();
        trueForm = true; remoras = enhanced;
        formUntil = lavender >= 80 ? Long.MAX_VALUE : System.currentTimeMillis() + (lavender >= 40 || enhanced ? 90_000 : 45_000);
        formHp = Kit.at(r, 100, 250, 400) + 1.5 * s.getBonusAD() + 1.5 * s.getFinalAP();
        formAs = Kit.at(r, 0.06, 0.13, 0.20);
        s.addBonusHP(formHp); s.multiplyAS(1 + formAs);
        Kit.heal(c, c, formHp);
        setLolAttackRange(150 + Kit.at(r, 25, 75, 125));
        Fx.rise(c, Material.AMETHYST_BLOCK, 12);
        Kit.msg(c, "🌌 Forme véritable !", NamedTextColor.DARK_PURPLE);
    }
    private void endForm() {
        if (!trueForm) return;
        trueForm = false; remoras = false;
        getStats().addBonusHP(-formHp); getStats().multiplyAS(1 / (1 + formAs));
        formHp = 0; formAs = 0;
        setLolAttackRange(150);
    }
    @Override public void onDeath(Player self, Player killer) { endForm(); }

    @Override public double incomingMultiplier(Player self, Player attacker, fr.lolmc.util.DamageUtil.Type type, boolean ability) {
        return ((E) getAbility(3)).active() ? 1 - ((E) getAbility(3)).reduction() : 1;
    }
    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        E e = (E) getAbility(3);
        if (e.slashing) Kit.heal(self, self, dealt * e.lifeSteal());
    }

    class AA extends BasicAttackAbility {
        AA() { super("belveth", Material.PURPLE_DYE, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            int r = Kit.rank(c, 4);
            if (r == 0) return;
            int n = bites.add(t);
            if (Kit.isMonster(t)) n = Math.min(8, n);
            Kit.pure(c, t, n * (Kit.at(r, 2, 4, 6) + 0.03 * s.getBonusAD()));
        }
    }

    class Q extends BaseAbility {
        private final long[] ready = new long[4]; // une recharge par point cardinal
        Q() {
            super("q_belveth", "Charge du Néant", Material.PRISMARINE_CRYSTALS, AbilitySlot.Q,
                    new double[]{4, 3.25, 2.5, 1.75, 1}, 4, 0, DamageType.PHYSICAL);
            previewLine(4, 2);
        }
        private int side(Vector d) { return Math.abs(d.getX()) > Math.abs(d.getZ()) ? (d.getX() > 0 ? 0 : 1) : (d.getZ() > 0 ? 2 : 3); }
        void refresh(Vector dir) { ready[side(dir)] = 0; }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 12, 14, 16, 18, 20) + 1.05 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Vector dir = Kit.facing(c);
            int side = side(dir);
            long now = System.currentTimeMillis();
            if (ready[side] > now) {
                cancelCast();
                Kit.msg(c, String.format("⏳ Cette direction revient dans %.1fs", (ready[side] - now) / 1000.0), NamedTextColor.GRAY);
                return;
            }
            ((E) getAbility(3)).stop(c);
            double haste = 0.2 * s.getBonusAttackSpeedRatio() * 100;
            ready[side] = now + (long) (1000 * Kit.at(getLevel(), 16, 15, 14, 13, 12) * s.getCooldownMultiplier() * 100 / (100 + haste));
            double dmg = dmg(s);
            boolean[] first = {true};
            java.util.function.Predicate<LivingEntity> hit = e -> {
                double d = dmg + (Kit.isMonster(e) ? 70 : 0);
                if (first[0] && Math.random() < s.getFinalCritChance()) d *= s.getFinalCritDamage();
                Kit.phys(c, e, d);
                Fx.cut(e, Material.MAGENTA_STAINED_GLASS, 1);
                if (first[0]) { first[0] = false; Kit.onHitEffects(c, e); }
                return false;
            };
            Location from = c.getLocation(), dest = from.clone().add(dir.clone().multiply(4));
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.sound(c, Sound.ENTITY_DOLPHIN_JUMP, 1f, 0.7f);
            Fx.trail(c, trueForm ? Material.MAGENTA_STAINED_GLASS : Material.PURPLE_STAINED_GLASS, 9);
            // Forme véritable : la ruée franchit les murs
            if (trueForm && Kit.wallAhead(from, dir, 4) && Kit.blinkTo(c, dest)) {
                Fx.beam(from.clone().add(0, 1, 0), dir, 4, 0.6, Material.MAGENTA_STAINED_GLASS, Material.PURPLE_STAINED_GLASS, 10);
                for (var e : Kit.inLine(c, from, dir, 4, 1)) hit.test(e);
                return;
            }
            Kit.dashThrough(c, dir, 4, 8.5 + s.getFinalMovementSpeed() / 100, 1, hit, null);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée dans une des 4 directions (chacune a sa recharge) : %.0f dégâts physiques aux ennemis traversés ; le premier subit les effets à l'impact.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_belveth", "Projection cinglante", Material.PHANTOM_MEMBRANE, AbilitySlot.W,
                    new double[]{12, 11, 10, 9, 8}, 6.6, 0, DamageType.MAGICAL);
            previewLine(6.6, 2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 140, 200, 260, 320) + 1.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int up = (int) Kit.at(getLevel(), 12, 14, 16, 18, 20);
            Kit.slow(c, 0.95, 10);
            Location from = c.getLocation(); Vector dir = Kit.facing(c); // le coup part de la position du lancer
            double yaw = yaw(dir);
            Vector edge = new Vector(-dir.getZ(), 0, dir.getX());
            for (int k = -1; k <= 1; k += 2) // annonce : les bords du couloir, jusqu'à l'impact
                Fx.beam(from.clone().add(edge.clone().multiply(k)).add(0, 0.1, 0), dir, 6.6, 0.24, Material.PURPLE_STAINED_GLASS, null, 10);
            Fx.Model tail = Fx.model(from.clone().add(0, 0.4, 0), yaw, 1, 18, TAIL);
            tail.pose(yaw, -80, 1, 1);
            Kit.later(6, () -> tail.pose(yaw, 0, 1, 4));
            Kit.later(10, () -> {
                if (!Kit.alive(c)) { tail.remove(); return; }
                for (var e : Kit.inLine(c, from, dir, 6.6, 1)) {
                    Vector to = Kit.toward(c.getLocation(), e.getLocation());
                    Kit.magic(c, e, dmg);
                    if (Kit.isChampion(e)) ((Q) getAbility(1)).refresh(to);
                    if (!Kit.alive(e)) continue;
                    Kit.knockup(e, up);
                    Kit.slow(e, 0.30, 40);
                }
                for (double d = 1.5; d < 6.6; d += 2.2) Fx.scatter(from.clone().add(dir.clone().multiply(d)), 1.1, Material.PURPLE_CONCRETE, 8);
                Kit.sound(c, Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coup de queue : %.0f dégâts magiques, projection en l'air %.1f s et ralentissement de 30%% (2 s). Toucher un champion rend la Charge du Néant dans sa direction.",
                    dmg(s), Kit.at(getLevel(), 0.6, 0.7, 0.8, 0.9, 1));
        }
    }

    class E extends BaseAbility {
        private final Recast window = new Recast();
        private org.bukkit.scheduler.BukkitTask task;
        private long startedAt;
        boolean slashing = false; // les dégâts en cours soignent
        private List<Display> ring = new ArrayList<>(); // cercle collé à Bel'Veth
        E() {
            super("e_belveth", "Maelström impérial", Material.HEART_OF_THE_SEA, AbilitySlot.E,
                    new double[]{24, 21, 18, 15, 12}, 0, 5, DamageType.PHYSICAL);
        }
        boolean active() { return window.active(); }
        double reduction() { return Kit.at(getLevel(), 0.20, 0.30, 0.40, 0.50, 0.60); }
        double lifeSteal() { return Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 10, 12, 14, 16, 18) + 0.12 * s.getFinalAD(); }
        private int slashes(ChampionStats s) { return 6 + (int) (s.getBonusAttackSpeedRatio() / 0.40); }

        void stop(Player c) {
            if (!window.active()) return;
            window.close();
            if (task != null) task.cancel();
            Fx.clear(ring);
            triggerCooldown(c, getStats());
            reduceCooldown(c, (System.currentTimeMillis() - startedAt) / 1000.0); // compte depuis le lancer
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (window.active()) {
                if (System.currentTimeMillis() - startedAt < 750) cancelCast(); else stop(c);
                return;
            }
            startedAt = System.currentTimeMillis();
            window.open(40, null); // marge : la canalisation la ferme à 1,5 s
            ring = Fx.ringOn(c, 5, Material.PURPLE_STAINED_GLASS, 30);
            int total = slashes(s);
            int[] n = {0};
            task = Kit.channel(c, 30, 1, true, i -> {
                while (n[0] < total * (i + 1) / 30) slash(c, s, n[0]++);
            }, done -> stop(c));
        }
        private void slash(Player c, ChampionStats s, int i) {
            LivingEntity low = null;
            for (var e : Kit.enemies(c, c.getLocation(), 5))
                if (Kit.alive(e) && c.canSee(e) && (low == null || Kit.hp(e) < Kit.hp(low))) low = e;
            if (low == null) return;
            double d = dmg(s) * (2 - Kit.hpRatio(low)) * (Kit.isMonster(low) ? 2 : 1);
            slashing = true;
            try {
                Kit.phys(c, low, d);
                if (i % 6 == 0) Kit.onHitEffects(c, low); // effets à l'impact affaiblis : un coup sur six
            } finally { slashing = false; }
            Location center = c.getLocation().add(0, 0.8 + 0.25 * (i % 3), 0);
            Fx.slash(center, Kit.toward(center, low.getLocation()), Math.max(1.5, Kit.flatDistance(center, low.getLocation()) + 0.4), 70,
                    i % 2 == 0 ? Material.MAGENTA_STAINED_GLASS : Material.PURPLE_STAINED_GLASS);
            Fx.cut(low, Material.MAGENTA_CONCRETE, 1);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.6f, 1.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Canalise 1,5 s : %d coups de %.0f à %.0f dégâts physiques sur l'ennemi le plus faible, %.0f%% de dégâts subis en moins et %.0f%% de vol de vie. Relance : arrêt.",
                    slashes(s), dmg(s), 2 * dmg(s), reduction() * 100, lifeSteal() * 100);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_belveth", "Banquet infini", Material.BUBBLE_CORAL, AbilitySlot.R,
                    new double[]{1}, 4.5, 5, DamageType.TRUE);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 200, 250) + 1.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Coral best = null;
            for (Coral k : corals) {
                if (!k.at().getWorld().equals(c.getWorld())) continue;
                double d = Kit.flatDistance(k.at(), c.getLocation());
                if (d <= 5 && (best == null || k.enhanced() && !best.enhanced()
                        || k.enhanced() == best.enhanced() && d < Kit.flatDistance(best.at(), c.getLocation()))) best = k;
            }
            if (best == null) { cancelCast(); Kit.msg(c, "Aucun corail du Néant à portée", NamedTextColor.GRAY); return; }
            Coral coral = best;
            corals.remove(coral);
            coral.display().remove();
            double dmg = dmg(s);
            int began = org.bukkit.Bukkit.getCurrentTick();
            Fx.trail(c, Material.PURPLE_STAINED_GLASS, 10);
            Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_CHARGE, 1f, 1.3f);
            Kit.dash(c, coral.at(), 12, () -> {
                int left = Math.max(6, 20 - (org.bukkit.Bukkit.getCurrentTick() - began)); // 1 s en tout, ruée comprise
                Location at = c.getLocation();
                Kit.ring(at, 5, Material.MAGENTA_STAINED_GLASS, left);
                Fx.disc(at, 5, Material.PURPLE_STAINED_GLASS, left);
                Fx.Model manta = Fx.model(at.clone().subtract(0, 2, 0), at.getYaw(), 0.5, left + 14, MANTA); // elle surgit du corail
                Kit.repeat(1, 1, left, i -> {
                    manta.move(at.clone().add(0, -2 + 5.0 * (i + 1) / left, 0));
                    if (i == 0) manta.pose(at.getYaw(), -35, 1.3, left);
                });
                Kit.channel(c, left, 4, true, i -> {
                    for (var e : Kit.enemies(c, c.getLocation(), 5)) Kit.slow(e, 0.25 + 0.71 * Math.min(1, (20 - left + 4 * i) / 16.0), 6);
                }, done -> {
                    if (!done) { manta.remove(); return; }
                    for (var e : Kit.enemies(c, c.getLocation(), 5)) {
                        double d = dmg + 0.20 * Kit.missingHp(e);
                        Kit.pure(c, e, Kit.isMonster(e) ? Math.min(1500, d) : d);
                    }
                    manta.pose(at.getYaw(), 0, 2.2, 5);
                    Kit.later(7, () -> manta.pose(at.getYaw(), 0, 0, 5));
                    Fx.explode(c.getLocation(), 5, Material.PURPLE_STAINED_GLASS, Material.CRYING_OBSIDIAN);
                    Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_BOOM, 1f, 0.7f);
                    startForm(c, coral.enhanced());
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : les attaques répétées infligent des dégâts bruts croissants. Actif : dévore un corail laissé par un champion ou un monstre épique, %.0f + 20%% des PV manquants en dégâts bruts, puis Forme véritable (PV, portée, vitesse d'attaque, ruée à travers les murs).", dmg(s));
        }
    }
}
