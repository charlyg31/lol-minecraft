package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Spider;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Elise, valeurs du wiki LoL : forme humaine à distance, forme araignée au corps à corps. */
public final class Elise extends BaseChampion {

    private static final String BROOD = "Jeune araignée";

    private BaseAbility[] humanSet, spiderSet;
    private boolean spider;
    private int stored;                 // araignées en réserve (passif)
    private final List<Summon> brood = new ArrayList<>();
    private double frenzy;              // vitesse d'attaque de la Frénésie déjà appliquée
    private BukkitTask frenzyEnd;
    private boolean hanging;            // en Suspension
    private long empoweredUntil;        // effets d'araignée renforcés après la Suspension
    private double empower;

    public Elise() {
        super("elise", "Elise", ChampionRole.JUNGLE,
                new ChampionStats(620, 55, 0, 30, 30, 0.625, 0, 330, 5.5, 5.5));
        getStats().setGrowthStats(109, 3, 4.5, 1.3, 0.0175, 0.6);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 324, 50, 6, 0.8);
    }

    // ── Reine araignée (passif) et formes ──

    /** Rang des effets de forme : 1 au départ, puis niveaux 6, 11 et 16. */
    private double byForm(double... v) {
        int l = getLevelSystem().getLevel();
        return v[l >= 16 ? 3 : l >= 11 ? 2 : l >= 6 ? 1 : 0];
    }
    private double biteDamage(ChampionStats s) { return byForm(14, 24, 34, 44) + 0.15 * s.getFinalAP(); }
    private double biteHeal(ChampionStats s) { return byForm(6, 8, 10, 12) + 0.08 * s.getFinalAP(); }
    private double rappelBoost() { return System.currentTimeMillis() < empoweredUntil ? 1 + empower : 1; }

    @Override public void onTick(Player c) {
        // La transformation est disponible dès le niveau 1
        if (getLevelSystem().getAbilityRank(4) == 0) {
            getLevelSystem().getAbilityRanks()[4] = 1;
            refreshSlot(c, 4);
        }
        brood.removeIf(b -> !b.alive());
    }
    /** Chaque sort humain qui touche met une araignée en réserve. */
    private void store(Player c) {
        int max = (int) byForm(2, 3, 4, 5);
        if (stored >= max) return;
        stored++;
        if (!spider) Kit.msg(c, "🕷 Araignées : " + stored + "/" + max, NamedTextColor.LIGHT_PURPLE);
    }
    private void useForm(Player c, boolean toSpider) {
        if (humanSet == null) {
            humanSet = getAbilities().clone();
            spiderSet = new BaseAbility[]{new SpiderAA(), new SpiderQ(), new SpiderW(), new SpiderE(), new SpiderR()};
        }
        spider = toSpider;
        BaseAbility[] set = toSpider ? spiderSet : humanSet;
        for (int i = 0; i < 5; i++) {
            if (i > 0) set[i].setLevel(getLevelSystem().getAbilityRank(i));
            setAbility(i, set[i]);
        }
        set[4].triggerCooldown(c, getStats());
        for (int i = 0; i < 5; i++) refreshSlot(c, i);
        getStats().addBonusMoveSpeed(toSpider ? 25 : -25);
        setLolAttackRange(toSpider ? 125 : 550);
        setFrenzy(0);
        if (toSpider) { while (stored > 0) { stored--; hatch(c); } }
        else recallBrood();
        Fx.explode(c.getLocation(), 1.5, toSpider ? Material.BLACK_STAINED_GLASS : Material.PURPLE_STAINED_GLASS, toSpider ? Material.BLACK_WOOL : Material.PURPLE_WOOL);
        if (toSpider && !Stealth.is(c)) Fx.model(c.getLocation(), c.getLocation().getYaw(), 2, 22, SPIDER).ride(c, 2, 20); // elle devient araignée
        else if (!toSpider) Fx.rise(c, Material.PURPLE_STAINED_GLASS, 8);
        Kit.sound(c, toSpider ? Sound.ENTITY_SPIDER_AMBIENT : Sound.ENTITY_EVOKER_CAST_SPELL, 1f, 0.8f);
    }
    /** Araignée au ventre gonflé de venin. */
    private static final List<Part> SPIDER = List.of(
            new Part(Material.BLACK_WOOL, 0, 0.4, -0.35, 0.55, 0.45, 0.6), new Part(Material.LIME_STAINED_GLASS, 0, 0.48, -0.4, 0.68, 0.5, 0.45),
            new Part(Material.BLACK_CONCRETE, 0, 0.35, 0.15, 0.35, 0.28, 0.4), new Part(Material.RED_CONCRETE, 0, 0.4, 0.36, 0.26, 0.08, 0.04),
            new Part(Material.BLACK_CONCRETE, 0, 0.3, -0.25, 1.6, 0.06, 0.07), new Part(Material.BLACK_CONCRETE, 0, 0.32, -0.05, 1.8, 0.06, 0.07),
            new Part(Material.BLACK_CONCRETE, 0, 0.32, 0.15, 1.8, 0.06, 0.07), new Part(Material.BLACK_CONCRETE, 0, 0.3, 0.32, 1.5, 0.06, 0.07));

    private void hatch(Player c) {
        ChampionStats s = getStats();
        int lvl = getLevelSystem().getLevel(), w = getLevelSystem().getAbilityRank(2);
        double as = w == 0 ? 0 : Kit.at(w, 0.05, 0.10, 0.15, 0.20, 0.25), dmg = byForm(10, 20, 30, 40) + 0.15 * s.getFinalAP();
        double[] extra = {0};
        Location at = c.getLocation().add(Math.random() * 1.6 - 0.8, 0.1, Math.random() * 1.6 - 0.8);
        brood.add(Summon.of(c, Kit.free(at) ? at : c.getLocation(), Spider.class, BROOD)
                .hp(85 + 300 * (lvl - 1) / 17.0).resist(byForm(30, 50, 70, 90), byForm(50, 70, 90, 110))
                .attack(dmg, 0.665 * (1 + as), 1.6, DmgType.MAGICAL).aggro(8).scale(0.45).speed(1.5).life(72000)
                .onHit((pet, t) -> { // Frénésie : la vitesse d'attaque bonus devient des morsures en plus
                    for (extra[0] += frenzy; extra[0] >= 1 && Kit.alive(t); extra[0]--) Kit.magic(c, t, dmg);
                }).spawn());
    }
    private void recallBrood() {
        for (Summon b : brood) if (b.alive()) { stored++; b.end(); }
        brood.clear();
        stored = Math.min(stored, (int) byForm(2, 3, 4, 5));
    }
    private void setFrenzy(double v) {
        getStats().addBonusAttackSpeed(v - frenzy);
        frenzy = v;
        if (frenzyEnd != null) { frenzyEnd.cancel(); frenzyEnd = null; }
    }
    @Override public void onDeath(Player c, Player killer) { recallBrood(); setFrenzy(0); hanging = false; }

    // ══ Forme humaine ═════════════════════════════════════════════

    class AA extends BasicAttackAbility {
        AA() { super("elise", Material.SPIDER_EYE, 6.8, DamageType.MAGICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_elise", "Neurotoxine", Material.FERMENTED_SPIDER_EYE, AbilitySlot.Q, new double[]{6}, 6.4, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{80, 85, 90, 95, 100};
        }
        private double base() { return Kit.at(getLevel(), 40, 70, 100, 130, 160); }
        private double pct(ChampionStats s) { return 0.04 + 0.0003 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 6.4);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            Kit.sound(c, Sound.ENTITY_LLAMA_SPIT, 1f, 0.8f);
            Kit.homing(c, e, 22, Material.SLIME_BALL, () -> {
                if (!Kit.alive(e)) return;
                double part = pct(s) * Kit.hp(e);
                if (Kit.isMonster(e)) part = Math.min(part, monsterCap(getLevel(), s));
                Kit.magic(c, e, base() + part);
                Fx.rise(e, Material.LIME_STAINED_GLASS, 8); // le poison agit
                Fx.wave(e.getLocation(), 1, Material.LIME_STAINED_GLASS, 7);
                store(c);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Poison ciblé : %.0f + %.1f%% des PV actuels en dégâts magiques.", base(), pct(s) * 100);
        }
    }
    private double monsterCap(int rank, ChampionStats s) { return Kit.at(rank, 65, 85, 105, 125, 145) + 0.90 * s.getFinalAP(); }

    class W extends BaseAbility {
        W() {
            super("w_elise", "Araignée explosive", Material.CAVE_SPIDER_SPAWN_EGG, AbilitySlot.W, new double[]{12}, 9.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
            previewCircle(9.5, 2.75);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 100, 140, 180, 220) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location goal = Kit.ground(c, 9.5), pos = c.getLocation().add(Kit.facing(c).multiply(0.6));
            Fx.Model body = Fx.model(pos, pos.getYaw(), 1, 62, SPIDER);
            BukkitTask[] task = new BukkitTask[1];
            boolean[] arrived = {false};
            Kit.sound(c, Sound.ENTITY_SPIDER_STEP, 1f, 1.3f);
            // Elle court vers le point visé, puis chasse l'ennemi le plus proche (champions d'abord)
            task[0] = Kit.repeat(0, 1, 60, i -> {
                LivingEntity prey = i < 15 ? null : prey(c, pos);
                Location to = prey != null ? prey.getLocation() : goal;
                double d = Kit.flatDistance(pos, to);
                if (!arrived[0] && d < 0.5) arrived[0] = true;
                if (prey != null || !arrived[0]) {
                    Location next = pos.clone().add(Kit.toward(pos, to).multiply(Math.min(d, prey != null ? 0.35 : 0.6)));
                    if (!Kit.free(next)) next.add(0, 1, 0);
                    else if (Kit.free(next.clone().subtract(0, 1, 0)) && next.getY() > to.getY()) next.subtract(0, 1, 0);
                    if (Kit.free(next)) { pos.setX(next.getX()); pos.setY(next.getY()); pos.setZ(next.getZ()); }
                    body.move(pos);
                    if (i % 3 == 0 && d > 0.3) body.pose(pos.clone().setDirection(Kit.toward(pos, to)).getYaw(), 0, prey != null ? 1.2 : 1, 3); // elle gonfle en chassant
                }
                boolean touch = !Kit.enemies(c, pos, 0.9).isEmpty();
                if (!touch && i < 59) return;
                task[0].cancel();
                body.remove();
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Fx.explode(pos, 2.75, Material.LIME_STAINED_GLASS, Material.SLIME_BLOCK);
                pos.getWorld().playSound(pos, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.5f);
                var l = Kit.enemies(c, pos, 2.75);
                for (var e : l) Kit.magic(c, e, dmg);
                if (!l.isEmpty()) store(c);
            });
        }
        private LivingEntity prey(Player c, Location pos) {
            LivingEntity best = null; double bestD = 1e9;
            for (var e : Kit.enemies(c, pos, 5.5)) {
                double d = Kit.flatDistance(e.getLocation(), pos) + (Kit.isChampion(e) ? 0 : 100);
                if (d < bestD) { bestD = d; best = e; }
            }
            return best;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Araignée qui poursuit l'ennemi le plus proche et explose : %.0f dégâts magiques en zone.", dmg(s));
        }
    }

    /** Toile tendue, face à sa trajectoire. */
    private static final List<Part> WEB = List.of(
            new Part(Material.COBWEB, 0, 0, 0, 1, 1, 1), new Part(Material.WHITE_WOOL, 0, 0, 0, 1.3, 0.06, 0.06),
            new Part(Material.WHITE_WOOL, 0, 0, 0, 0.06, 1.3, 0.06), new Part(Material.WHITE_WOOL, 0, 0, -0.9, 0.07, 0.07, 1.8));

    class E extends BaseAbility {
        E() {
            super("e_elise", "Cocon", Material.COBWEB, AbilitySlot.E, new double[]{12, 11.5, 11, 10.5, 10}, 11, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewLine(11, 1.1);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int ticks = (int) Kit.at(getLevel(), 32, 36, 40, 44, 48);
            Kit.sound(c, Sound.ENTITY_SPIDER_HURT, 1f, 1.5f);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location eye = c.getEyeLocation();
                Fx.Model web = fly(eye, eye.getDirection(), 16, 11, 1, WEB);
                Kit.shotFrom(c, eye, eye.getDirection(), 11, 0.55, 16, false, null, null, e -> {
                    Kit.stun(e, ticks);
                    Kit.reveal(c, e, ticks);
                    wrap(e, ticks);
                    store(c);
                }, (l, at) -> web.remove());
            });
        }
        /** Cocon de soie autour de la cible, tant qu'elle est étourdie. */
        private void wrap(LivingEntity e, int ticks) {
            if (!Kit.immobilized(e)) return;
            Fx.Model m = Fx.model(e.getLocation(), e.getLocation().getYaw(), 1, ticks + 2, List.of(
                    new Part(Material.WHITE_STAINED_GLASS, 0, 1, 0, 0.95, 2, 0.95), new Part(Material.WHITE_WOOL, 0, 0.3, 0, 1.05, 0.25, 1.05, 0.12),
                    new Part(Material.WHITE_WOOL, 0, 0.85, 0, 1.1, 0.25, 1.1, -0.15), new Part(Material.WHITE_WOOL, 0, 1.4, 0, 1.05, 0.25, 1.05, 0.15),
                    new Part(Material.COBWEB, 0, 0.5, 0, 1.6, 1, 1.6)));
            Kit.repeat(1, 1, ticks, i -> { if (Kit.alive(e) && Kit.immobilized(e)) m.move(e.getLocation()); else m.remove(); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Toile : étourdit et révèle le premier ennemi touché pendant %.1f s.", Kit.at(getLevel(), 1.6, 1.8, 2, 2.2, 2.4));
        }
    }

    class R extends BaseAbility {
        R() { super("r_elise", "Forme arachnéenne", Material.SPIDER_SPAWN_EGG, AbilitySlot.R, new double[]{3}, 0, 0, DamageType.MAGICAL); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown(); // la recharge passe sur le sort de l'autre forme
            useForm(c, true);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Devient araignée : corps à corps, +25 vitesse, attaques +%.0f dégâts magiques et +%.0f PV. Libère les araignées en réserve.",
                    biteDamage(s), biteHeal(s));
        }
    }

    // ══ Forme araignée ════════════════════════════════════════════

    class SpiderAA extends BasicAttackAbility {
        SpiderAA() { super("elise", Material.STRING, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            double b = rappelBoost();
            Kit.magic(c, t, biteDamage(s) * b);
            Kit.heal(c, c, biteHeal(s) * b);
            for (Summon p : brood) if (p.alive()) p.focus(t);
        }
    }

    class SpiderQ extends BaseAbility {
        SpiderQ() {
            super("q2_elise", "Morsure venimeuse", Material.SPIDER_EYE, AbilitySlot.Q, new double[]{6}, 5.4, 0, DamageType.MAGICAL);
        }
        private double base() { return Kit.at(getLevel(), 50, 80, 110, 140, 170); }
        private double pct(ChampionStats s) { return 0.08 + 0.0003 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = hanging ? null : Kit.aimed(c, 5.4);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return; }
            for (Summon p : brood) if (p.alive()) p.focus(e);
            Runnable bite = () -> {
                if (!Kit.alive(e)) return;
                double part = pct(s) * Kit.missingHp(e);
                if (Kit.isMonster(e)) part = Math.min(part, monsterCap(getLevel(), s));
                Kit.magic(c, e, base() + part);
                Fx.cut(e, Material.LIME_CONCRETE, 2); // deux crocs
                Fx.rise(e, Material.LIME_STAINED_GLASS, 6);
                Kit.sound(c, Sound.ENTITY_SPIDER_HURT, 1f, 0.7f);
            };
            if (c.getLocation().distance(e.getLocation()) <= getAutoAttackRange()) bite.run();
            else { Fx.trail(c, Material.BLACK_WOOL, 9); Kit.dashTo(c, e, 11.5, bite); }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur la cible : %.0f + %.1f%% des PV manquants en dégâts magiques.", base(), pct(s) * 100);
        }
    }

    class SpiderW extends BaseAbility {
        SpiderW() {
            super("w2_elise", "Frénésie symbiotique", Material.SUGAR, AbilitySlot.W, new double[]{6}, 0, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            setFrenzy(Kit.at(getLevel(), 0.70, 0.85, 1.00, 1.15, 1.30));
            frenzyEnd = Kit.later(60, () -> { frenzyEnd = null; setFrenzy(0); });
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.sound(c, Sound.ENTITY_SPIDER_AMBIENT, 1f, 1.6f);
            Fx.rise(c, Material.RED_STAINED_GLASS, 10);
            Fx.wave(c.getLocation(), 1.4, Material.RED_STAINED_GLASS, 8);
            for (Summon p : brood) if (p.alive()) Fx.rise(p.mob(), Material.RED_STAINED_GLASS, 4);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Elise et ses araignées : +%.0f%% de vitesse d'attaque pendant 3 s. Passif : araignées +%.0f%%.",
                    Kit.at(getLevel(), 70, 85, 100, 115, 130), Kit.at(getLevel(), 5, 10, 15, 20, 25));
        }
    }

    class SpiderE extends BaseAbility {
        private final Recast recast = new Recast();
        private BukkitTask thread;
        private long since;
        SpiderE() {
            super("e2_elise", "Suspension", Material.LEAD, AbilitySlot.E, new double[]{22, 21, 20, 19, 18}, 8.9, 0, DamageType.MAGICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            // Elle met 0,6 s à monter, et ne se relance plus pendant la descente
            if (hanging && (!recast.active() || System.currentTimeMillis() - since < 600)) { cancelCast(); return; }
            LivingEntity e = Kit.aimed(c, 8.9);
            deferCooldown();
            if (recast.active()) { recast.close(); land(c, s, e, 8); return; } // descente : 0,4 s
            hanging = true;
            since = System.currentTimeMillis();
            Location from = c.getLocation();
            silk(from, 12);
            Fx.wave(from, 1.3, Material.WHITE_STAINED_GLASS, 8);
            Kit.sound(c, Sound.ENTITY_SPIDER_STEP, 1f, 0.6f);
            Kit.later(12, () -> { if (hanging) Stealth.set(c, 50, 0, false); }); // disparaît une fois en haut
            if (thread != null) thread.cancel();
            thread = Kit.channel(c, 80, 1, true, i -> { // intouchable et sans attaque tant qu'elle est suspendue
                Kit.untargetable(c, 3);
                LolPlugin.getInstance().getAutoAttackManager().triggerCooldown(c);
            }, done -> { if (hanging) { recast.close(); release(c, s); } });
            if (e != null) land(c, s, e, 20); // cible visée : descend sur elle après la montée
            else recast.open(51, () -> land(c, s, null, 8));
        }
        /** Fil de soie vertical, avec une araignée au bout. */
        private Fx.Model silk(Location at, int ticks) {
            return Fx.model(at, at.getYaw(), 1, ticks, List.of(new Part(Material.WHITE_WOOL, 0, 6, 0, 0.09, 9, 0.09),
                    new Part(Material.WHITE_WOOL, 0, 2.2, 0, 0.7, 0.07, 0.07), new Part(Material.WHITE_WOOL, 0, 2.2, 0, 0.07, 0.07, 0.7)));
        }
        private void land(Player c, ChampionStats s, LivingEntity e, int delay) {
            // Le fil descend 0,4 s avant l'arrivée et suit la cible
            Kit.later(Math.max(1, delay - 8), () -> {
                if (!hanging || !Kit.alive(c)) return;
                LivingEntity on = Kit.alive(e) && e.getWorld().equals(c.getWorld()) ? e : c;
                Fx.Model m = silk(on.getLocation(), 9);
                Kit.repeat(0, 1, 7, i -> { if (Kit.alive(on)) m.move(on.getLocation()); });
            });
            Kit.later(delay, () -> {
                if (!hanging || !Kit.alive(c)) return;
                if (Kit.alive(e) && e.getWorld().equals(c.getWorld()) && Kit.flatDistance(e.getLocation(), c.getLocation()) <= 12) {
                    thread.cancel(); // avant la téléportation : la canalisation retient sur place
                    Vector behind = Kit.flat(e.getLocation().getDirection()).multiply(-1.3);
                    if (!Kit.blinkTo(c, e.getLocation().add(behind))) Kit.blinkTo(c, e.getLocation());
                    LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
                }
                Fx.wave(c.getLocation(), 1.5, Material.BLACK_STAINED_GLASS, 8);
                release(c, s);
            });
        }
        private void release(Player c, ChampionStats s) {
            hanging = false;
            if (thread != null) { thread.cancel(); thread = null; }
            Stealth.end(c);
            empower = Kit.at(getLevel(), 0.40, 0.55, 0.70, 0.85, 1.00);
            empoweredUntil = System.currentTimeMillis() + 5000;
            triggerCooldown(c, s);
            if (spider) refreshSlot(c, 3);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Monte au bout d'un fil : intouchable. Vise un ennemi pour descendre sur lui, ou relance dans les 2 s. Effets des morsures +%.0f%% pendant 5 s.",
                    Kit.at(getLevel(), 40, 55, 70, 85, 100));
        }
    }

    class SpiderR extends BaseAbility {
        SpiderR() { super("r2_elise", "Forme humaine", Material.PLAYER_HEAD, AbilitySlot.R, new double[]{3}, 0, 0, DamageType.MAGICAL); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (hanging) { cancelCast(); return; }
            deferCooldown();
            useForm(c, false);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Redevient humaine : attaques à distance. Les araignées retournent en réserve.";
        }
    }

    /** Modèle qui file droit avec un projectile ; à retirer quand le projectile s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double speed, double range, double scale, List<Part> parts) {
        Location p = from.clone().setDirection(dir);
        Vector step = dir.clone().normalize().multiply(speed / 20);
        int n = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(p, p.getYaw(), scale, n + 2, parts);
        m.pose(p.getYaw(), p.getPitch(), scale, 0);
        Kit.repeat(0, 1, n, i -> m.move(p.add(step)));
        return m;
    }
}
