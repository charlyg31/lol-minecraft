package fr.lolmc.champion.impl.top;

import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.SkinFx;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Kled et Skaarl, valeurs du wiki LoL. */
public final class Kled extends BaseChampion {

    // Passif Skaarl : en selle, la barre de vie réunit les PV de Kled et ceux de Skaarl. Quand ceux de
    // Skaarl sont épuisés, Kled continue à pied avec ses propres PV et regagne sa monture à 100 de courage.
    private boolean mounted = true;
    private double kledRatio = 1;          // part des PV propres à Kled qui lui reste
    private double skaarlApplied;          // PV de Skaarl ajoutés à la barre
    private double msApplied, resistApplied;
    private BaseAbility bearTrap, pistol;

    // W : attaques de la frénésie en cours (0 : inactive)
    private int frenzy = 0;
    private long frenzyUntil;

    // E : cible marquée par le premier passage
    private LivingEntity marked;
    private final Recast joust = new Recast();
    private boolean charging = false;
    private final List<Display> joustMark = new ArrayList<>(); // marque affichée sur la cible du E

    /** Skaarl : corps, tête, mâchoire, queue et pattes. */
    private static final List<Fx.Part> SKAARL = List.of(
            new Fx.Part(Material.ORANGE_TERRACOTTA, 0, 0.55, 0, 0.8, 0.6, 1.5), new Fx.Part(Material.YELLOW_TERRACOTTA, 0, 0.3, 0, 0.6, 0.2, 1.3),
            new Fx.Part(Material.ORANGE_TERRACOTTA, 0, 0.85, 1.15, 0.65, 0.4, 0.8, -0.2), new Fx.Part(Material.RED_TERRACOTTA, 0, 0.55, 1.15, 0.55, 0.12, 0.7, 0.25),
            new Fx.Part(Material.ORANGE_TERRACOTTA, 0, 0.65, -1.2, 0.3, 0.3, 1.1, 0.3),
            new Fx.Part(Material.BROWN_TERRACOTTA, 0.45, 0.25, 0.45, 0.22, 0.5, 0.3), new Fx.Part(Material.BROWN_TERRACOTTA, -0.45, 0.25, 0.45, 0.22, 0.5, 0.3),
            new Fx.Part(Material.BROWN_TERRACOTTA, 0.45, 0.25, -0.5, 0.22, 0.5, 0.3), new Fx.Part(Material.BROWN_TERRACOTTA, -0.45, 0.25, -0.5, 0.22, 0.5, 0.3));
    /** Piège à ours : deux mâchoires dentées ouvertes et leur corde. */
    private static final List<Fx.Part> BEAR_TRAP = List.of(
            new Fx.Part(Material.IRON_BLOCK, 0, 0.3, 0.1, 0.9, 0.1, 0.5, -0.6), new Fx.Part(Material.IRON_BLOCK, 0, -0.3, 0.1, 0.9, 0.1, 0.5, 0.6),
            new Fx.Part(Material.POLISHED_BLACKSTONE, 0, 0, -0.2, 0.5, 0.35, 0.25),
            new Fx.Part(Material.WHITE_CONCRETE, 0.3, 0.3, 0.4, 0.1, 0.25, 0.1), new Fx.Part(Material.WHITE_CONCRETE, -0.3, 0.3, 0.4, 0.1, 0.25, 0.1),
            new Fx.Part(Material.WHITE_CONCRETE, 0, -0.3, 0.4, 0.1, 0.25, 0.1), new Fx.Part(Material.BROWN_TERRACOTTA, 0, 0, -0.9, 0.1, 0.1, 1.2));
    private static final List<Fx.Part> LANCE = List.of(new Fx.Part(Material.STRIPPED_DARK_OAK_LOG, 0.5, 1.1, 1, 0.14, 0.14, 2.2),
            new Fx.Part(Material.GOLD_BLOCK, 0.5, 1.1, 2.3, 0.24, 0.24, 0.5), new Fx.Part(Material.RED_WOOL, 0.5, 1.1, 1.8, 0.3, 0.3, 0.12));

    /** Modèle qui vole en ligne droite avec son projectile, jusqu'à la portée ou jusqu'à {@code done[0]}. */
    private static void fly(Location from, Vector dir, double speed, double range, boolean[] done, List<Fx.Part> parts) {
        if (dir.lengthSquared() < 1e-9) return;
        Vector d = dir.clone().normalize();
        Location at = from.clone().setDirection(d);
        double step = speed / 20;
        int n = (int) Math.ceil(range / step);
        Fx.Model m = Fx.model(from, at.getYaw(), 1, n + 5, parts);
        m.pose(at.getYaw(), at.getPitch(), 1, 1);
        Kit.repeat(0, 1, n + 1, i -> {
            if (done[0] || i >= n) { m.remove(); return; }
            m.move(from.clone().add(d.clone().multiply(Math.min(range, (i + 1) * step))));
        });
    }

    public Kled() {
        super("kled", "Kled", ChampionRole.TOP,
                new ChampionStats(410, 65, 0, 35, 28, 0.625, 0, 345, 1.25, 6));
        getStats().setGrowthStats(84, 3.5, 5.2, 2.05, 0.035, 0.75);
        setLolAttackRange(125);
        skaarlApplied = 400;
        getHPSystem().addBonusHP(skaarlApplied);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.FURY, 100, 0, 0, 0); // courage
    }

    private double skaarlMax() { return 400 + getStats().growthAt(67.65); }

    // ── Monture ──

    private void swapQ(Player c) {
        if (bearTrap == null) { bearTrap = getAbility(1); pistol = new Q2(); }
        BaseAbility q = mounted ? bearTrap : pistol;
        q.setLevel(getLevelSystem().getAbilityRank(1));
        setAbility(1, q);
        refreshSlot(c, 1);
    }

    private void setSkaarlHp(double v) {
        if (Math.abs(v - skaarlApplied) < 0.01) return;
        getHPSystem().addBonusHP(v - skaarlApplied);
        skaarlApplied = v;
    }

    private void dismount(Player c) {
        if (!mounted) return;
        mounted = false;
        setSkaarlHp(0);
        getHPSystem().setCurrentHP(Math.max(1, kledRatio * getHPSystem().getMaxHP()));
        getResourceSystem().setCurrent(0);
        setLolAttackRange(250);
        endFrenzy(c);
        swapQ(c);
        pistol.resetCooldown(c);
        Kit.ccImmune(c, 10);
        Kit.untargetable(c, 10);
        // Skaarl détale devant pendant que Kled saute en arrière (2 blocs en 0,5 s)
        Location flee = c.getLocation();
        Vector away = Kit.facing(c);
        Fx.Model skaarl = Fx.model(flee, flee.getYaw(), 1, 26, SKAARL);
        Kit.repeat(0, 1, 25, i -> skaarl.move(flee.clone().add(away.clone().multiply(i * 0.4)).add(0, Math.abs(Math.sin(i * 0.8)) * 0.25, 0)));
        Fx.scatter(flee, 1.5, Material.ORANGE_TERRACOTTA, 10);
        Kit.dash(c, c.getLocation().subtract(away.clone().multiply(2)), 4, null);
        Kit.sound(c, Sound.ENTITY_RAVAGER_HURT, 1f, 1.5f);
        Kit.msg(c, "🦎 Skaarl s'enfuit ! Combats pour regagner son courage", NamedTextColor.GOLD);
    }

    private void remount(Player c) {
        if (mounted) return;
        kledRatio = Kit.hpRatio(c);
        double own = getHPSystem().getCurrentHP(), share = Kit.byStep(c, new int[]{6, 11, 16}, 0.40, 0.50, 0.60, 0.70);
        mounted = true;
        setSkaarlHp(skaarlMax());
        getHPSystem().setCurrentHP(own + share * skaarlApplied);
        getResourceSystem().setCurrent(0);
        setLolAttackRange(125);
        swapQ(c);
        Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 22, SKAARL).ride(c, 1, 20);
        Fx.rise(c, Material.LIME_STAINED_GLASS, 10);
        Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 1.5f);
        Kit.msg(c, "🦎 Skaarl est de retour !", NamedTextColor.GREEN);
    }

    private void courage(Player c, double amount) {
        if (mounted) return;
        Kit.resource(c, amount);
        if (getResourceSystem().getCurrent() >= 100) remount(c);
    }

    @Override public boolean preventDeath(Player self, Player killer) {
        if (!mounted) return false;
        dismount(self);
        return true;
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        checkSkaarl(self);
    }
    private void checkSkaarl(Player c) {
        if (mounted && getHPSystem().getCurrentHP() <= kledRatio * (getHPSystem().getMaxHP() - skaarlApplied)) dismount(c);
    }
    @Override public void onUnitKill(Player self, LivingEntity victim) { if (Kit.isMinion(victim)) courage(self, 5); }
    @Override public void onTakedown(Player self, Player victim, boolean kill) { courage(self, 20); }

    @Override public void onDeath(Player self, Player killer) { // réapparaît en selle
        endFrenzy(self);
        marked = null;
        Fx.clear(joustMark);
        kledRatio = 1;
        getResourceSystem().setCurrent(0);
        if (!mounted) {
            mounted = true;
            setLolAttackRange(125);
            swapQ(self);
        }
        setSkaarlHp(skaarlMax());
        onFoot(0, 0);
    }

    private void onFoot(double ms, double resist) {
        if (ms != msApplied) { getStats().addBonusMoveSpeed(ms - msApplied); msApplied = ms; }
        if (resist != resistApplied) {
            getStats().addBonusArmor(resist - resistApplied); getStats().addBonusMR(resist - resistApplied);
            resistApplied = resist;
        }
    }

    @Override public void onTick(Player self) {
        if (mounted) { setSkaarlHp(skaarlMax()); onFoot(0, 0); checkSkaarl(self); }
        else onFoot(-40 + (Kit.enemyChampions(self, self.getLocation(), 10).isEmpty() ? 0 : Kit.byLevel(self, 70, 155)),
                Kit.byLevel(self, 4, 10) + Kit.byLevel(self, 0.01, 0.025) * getStats().getBonusHP());
        if (frenzy > 0 && System.currentTimeMillis() > frenzyUntil) endFrenzy(self);
    }

    /** À pied, les attaques sur les champions sont réduites. */
    @Override public double basicAttackDamage(Player attacker, LivingEntity target, double ad, boolean crit) {
        double dmg = super.basicAttackDamage(attacker, target, ad, crit);
        return !mounted && Kit.isChampion(target) ? dmg * Kit.byStep(attacker, new int[]{6, 11, 16}, 0.85, 0.90, 0.95, 1) : dmg;
    }

    private void endFrenzy(Player c) {
        if (frenzy == 0) return;
        frenzy = 0;
        getStats().addBonusAttackSpeed(-1.50);
        getAbility(2).triggerCooldown(c, getStats());
    }

    class AA extends BasicAttackAbility {
        AA() { super("kled", Material.IRON_AXE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (Kit.isChampion(t)) courage(c, 15);
            else if (Kit.isEpic(t)) courage(c, 5);
            int rank = Kit.rank(c, 2);
            if (rank == 0) return;
            if (frenzy == 0) {
                if (getAbility(2).isOnCooldown(c)) { getAbility(2).reduceCooldown(c, Kit.isChampion(t) ? 1.5 : 0.5); return; }
                Fx.rise(c, Material.RED_STAINED_GLASS, 10);
                SkinFx.flourish(c, 2);
                s.addBonusAttackSpeed(1.50);
                frenzyUntil = System.currentTimeMillis() + 4000;
                Kit.sound(c, Sound.ENTITY_RAVAGER_ATTACK, 0.7f, 1.6f);
            }
            if (++frenzy < 4) { Fx.cut(t, Material.RED_STAINED_GLASS, 1); return; }
            endFrenzy(c);
            SkinFx.proc(c, 2, t);
            double pct = Kit.at(rank, 0.045, 0.05, 0.055, 0.06, 0.065) + 0.0002 * s.getBonusAD() + 0.00004 * s.getBonusHP();
            double part = pct * Kit.maxHp(t);
            Kit.phys(c, t, Kit.at(rank, 20, 30, 40, 50, 60) + (Kit.isMonster(t) ? Math.min(200, part) : part));
            Fx.cut(t, Material.RED_CONCRETE, 3);
            Fx.slash(c, 2.8, 120, Material.RED_STAINED_GLASS);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.7f);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_kled", "Piège à ours en laisse", Material.LEAD, AbilitySlot.Q,
                    new double[]{11, 10, 9, 8, 7}, 8, 0, DamageType.PHYSICAL);
            previewLine(8, 0.9);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 55, 80, 105, 130) + 0.60 * s.getBonusAD(); }
        private double pull(ChampionStats s) { return Kit.at(getLevel(), 60, 110, 160, 210, 260) + 1.20 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), pull = pull(s), slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            boolean[] caught = {false}, done = {false};
            fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 16, 8, done, BEAR_TRAP);
            Kit.sound(c, Sound.ENTITY_FISHING_BOBBER_THROW, 1f, 0.7f);
            Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 8, 0.45, 16, true, null,
                    e -> !caught[0], e -> {
                boolean big = Kit.isChampion(e) || Kit.isEpic(e);
                Kit.phys(c, e, big ? dmg : dmg * 1.5);
                if (!big && !Kit.isMonster(e)) return; // traverse les sbires
                caught[0] = true;
                done[0] = true; // le piège s'est refermé sur la cible
                Fx.cut(e, Material.IRON_BLOCK, 2);
                Kit.reveal(c, e, 50);
                if (Kit.alive(e)) tether(c, e, pull, slow);
            }, (l, at) -> done[0] = true);
        }
        /** Laisse de 1,75 s : tirée si la cible n'est pas sortie du rayon, qui rétrécit. */
        private void tether(Player c, LivingEntity e, double pull, double slow) {
            boolean[] broken = {false};
            List<Display> jaws = Fx.itemOn(e, Material.IRON_TRAPDOOR, 1, 0.9, 36);
            Fx.link(c, e, Material.BROWN_TERRACOTTA, 0.12, 6);
            Kit.repeat(5, 5, 7, i -> {
                if (broken[0]) return;
                if (!Kit.alive(c) || !Kit.alive(e) || !c.getWorld().equals(e.getWorld())
                        || Kit.flatDistance(c.getLocation(), e.getLocation()) > 8.65 - 0.25 * i) { broken[0] = true; Fx.clear(jaws); return; }
                if (i < 6) { Fx.link(c, e, Material.BROWN_TERRACOTTA, 0.12, 6); return; } // corde retendue tant qu'elle tient
                Fx.clear(jaws);
                Fx.cut(e, Material.IRON_BLOCK, 3);
                Kit.phys(c, e, pull);
                if (!Kit.alive(e)) return;
                Kit.pull(e, c.getLocation(), 1.5, 10);
                Kit.slow(e, slow, 50);
                Kit.sound(c, Sound.BLOCK_ANVIL_LAND, 0.5f, 1.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance un piège : %.0f dégâts physiques et laisse accrochée au champion ou monstre. Si elle tient 1,75 s : "
                    + "%.0f dégâts, cible tirée et ralentie. À pied : Pistolet de poche.", dmg(s), pull(s));
        }
    }

    class Q2 extends BaseAbility {
        Q2() {
            super("q2_kled", "Pistolet de poche", Material.FIREWORK_ROCKET, AbilitySlot.Q,
                    new double[]{18, 16, 14, 12, 10}, 7, 0, DamageType.PHYSICAL);
            maxCharges = 2; chargeLockout = 3;
            previewLine(7, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 35, 50, 65, 80, 95) + 0.65 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Set<UUID> hit = new HashSet<>();
            for (int a = -10; a <= 10; a += 5)
                Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection().rotateAroundY(Math.toRadians(a)),
                        7, 0.4, 30, false, Material.IRON_NUGGET, null, e -> {
                    boolean champ = Kit.isChampion(e), epic = Kit.isEpic(e);
                    Kit.phys(c, e, hit.add(e.getUniqueId()) ? dmg : dmg * 0.20);
                    if (champ) courage(c, 5); else if (epic) courage(c, 2.5);
                }, null);
            Location muzzle = c.getLocation().add(Kit.facing(c).multiply(0.9)).add(0, 0.9, 0);
            Fx.scatter(muzzle, 1, Material.ORANGE_CONCRETE, 8);
            Fx.trail(c, Material.LIGHT_GRAY_STAINED_GLASS, 6);
            Kit.dash(c, c.getLocation().subtract(Kit.facing(c).multiply(3)), 10.25, null);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cinq plombs en cône : %.0f dégâts physiques, puis 20%% par plomb de plus sur la même cible. "
                    + "Kled recule et gagne 5 de courage par plomb sur un champion. 2 charges.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_kled", "Penchant pour la violence", Material.BLAZE_POWDER, AbilitySlot.W,
                    new double[]{13, 12, 11, 10, 9}, 0, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            cancelCast();
            Kit.msg(c, "Passif : se déclenche en attaquant", NamedTextColor.GRAY);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : attaquer donne 150%% de vitesse d'attaque pendant 4 attaques (4 s). La 4e inflige %.0f dégâts "
                    + "physiques + %.1f%% des PV max.", Kit.at(getLevel(), 20, 30, 40, 50, 60),
                    Kit.at(getLevel(), 4.5, 5, 5.5, 6, 6.5) + 0.02 * s.getBonusAD() + 0.004 * s.getBonusHP());
        }
    }

    class E extends BaseAbility {
        private long readyAt;
        E() {
            super("e_kled", "Joute", Material.GOLDEN_SPEAR, AbilitySlot.E,
                    new double[]{13, 12, 11, 10, 9}, 5.5, 0, DamageType.PHYSICAL);
            previewLine(5.5, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 35, 60, 85, 110, 135) + 0.55 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!mounted) { cancelCast(); Kit.msg(c, "Impossible sans Skaarl", NamedTextColor.GRAY); return; }
            if (Kit.immobilized(c)) { cancelCast(); return; }
            double dmg = dmg(s), speed = 6 + s.getFinalMovementSpeed() / 100;
            if (joust.active()) { // second passage à travers la cible marquée
                LivingEntity m = marked;
                if (System.currentTimeMillis() < readyAt) { cancelCast(); return; }
                if (!Kit.alive(m) || Kit.flatDistance(c.getLocation(), m.getLocation()) > 7.65) {
                    cancelCast(); Kit.msg(c, "Cible marquée hors de portée", NamedTextColor.GRAY); return;
                }
                joust.close(); marked = null; Fx.clear(joustMark);
                double dist = Kit.flatDistance(c.getLocation(), m.getLocation()) + 2;
                pass(c, Kit.toward(c.getLocation(), m.getLocation()), dist, speed, dmg, null);
                return;
            }
            deferCooldown();
            marked = null;
            triggerCooldown(c, s); // rendue si une cible est marquée
            pass(c, Kit.facing(c), 5.5, speed, dmg, () -> {
                if (!Kit.alive(marked)) { triggerCooldown(c, s); return; } // la recharge part à la fin de la ruée
                resetCooldown(c);
                readyAt = System.currentTimeMillis() + 500;
                joust.open(60, () -> { marked = null; Fx.clear(joustMark); triggerCooldown(c, s); });
                Kit.msg(c, "🐎 Relance Joute pour repasser à travers la cible", NamedTextColor.GOLD);
            });
        }
        private void pass(Player c, Vector dir, double dist, double speed, double dmg, Runnable end) {
            Kit.sound(c, Sound.ENTITY_HORSE_GALLOP, 1f, 0.8f);
            int ticks = (int) Math.ceil(dist / speed * 20) + 1;
            Fx.trail(c, Material.ORANGE_STAINED_GLASS, ticks);
            Fx.Model lance = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, ticks + 4, LANCE);
            lance.ride(c, 1, ticks);
            Kit.dashThrough(c, dir, dist, speed, 0.9, e -> {
                Kit.phys(c, e, dmg);
                Fx.cut(e, Material.YELLOW_CONCRETE, 2);
                if (end != null && marked == null && Kit.alive(e) && (Kit.isChampion(e) || Kit.isMonster(e))) {
                    marked = e;
                    Kit.reveal(c, e, 60);
                    Fx.clear(joustMark);
                    joustMark.addAll(Fx.itemOn(e, Material.GOLDEN_SPEAR, 2.7, 0.8, 80));
                }
                return false;
            }, () -> { lance.remove(); Kit.speed(c, 0.50, 20); if (end != null) end.run(); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée : %.0f dégâts physiques aux ennemis traversés et +50%% de vitesse (1 s). Si un champion ou un monstre est touché, "
                    + "relance dans les 3 s pour repasser à travers lui (mêmes dégâts).", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_kled", "Chaaaaaaaargez !!!", Material.GOAT_HORN, AbilitySlot.R,
                    new double[]{140, 125, 110}, 35, 0, DamageType.PHYSICAL);
        }
        private double pct(ChampionStats s) { return Kit.at(getLevel(), 0.04, 0.06, 0.08) + 0.0003 * s.getBonusAD(); }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 20, 30, 40) + 0.30 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!mounted) { cancelCast(); Kit.msg(c, "Impossible sans Skaarl", NamedTextColor.GRAY); return; }
            if (charging || Kit.immobilized(c)) { cancelCast(); return; }
            charging = true;
            double pct = pct(s), part = shield(s), range = Kit.at(getLevel(), 35, 40, 45);
            List<Double> shields = new ArrayList<>();
            List<Location> trail = new ArrayList<>();
            List<Long> dropped = new ArrayList<>();
            double[] done = {0};
            int[] stuck = {0};
            BukkitTask[] task = new BukkitTask[1];
            Fx.Model skaarl = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1.15, 305, SKAARL);
            skaarl.ride(c, 1.15, 300);
            Runnable end = () -> {
                task[0].cancel();
                skaarl.remove();
                charging = false;
                Kit.later(40, () -> shields.forEach(v -> s.addShield(-v)));
            };
            Kit.sound(c, Sound.ITEM_GOAT_HORN_SOUND_0, 1.5f, 1f);
            Kit.msg(c, "🐎 Chaaargez ! Dirige Skaarl au regard", NamedTextColor.GOLD);
            task[0] = Kit.repeat(0, 1, 300, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || !mounted || Kit.immobilized(c) || done[0] >= range || stuck[0] > 10 || i == 299) {
                    end.run(); return;
                }
                if (i % 5 == 0) Kit.ccImmune(c, 8); // la charge ne peut pas être arrêtée
                if (i % 5 == 0 && shields.size() < 10) { s.addShield(part); shields.add(part); }
                if (i % 8 == 0) {
                    trail.add(c.getLocation()); dropped.add(System.currentTimeMillis());
                    Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 180, List.of( // flèche au sol, dans le sens de la charge
                            new Fx.Part(Material.ORANGE_STAINED_GLASS, 0, 0.05, -0.2, 0.5, 0.05, 1.6), new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0.06, 0.6, 1.3, 0.05, 0.4)));
                    Kit.sound(c, Sound.ENTITY_HORSE_GALLOP, 0.8f, 0.7f);
                }
                // Un champion proche attire la charge ; sinon Kled suit son regard
                Player target = null; double best = 8;
                for (Player p : Kit.enemyChampions(c, c.getLocation(), 8)) {
                    double d = Kit.flatDistance(c.getLocation(), p.getLocation());
                    if (c.canSee(p) && d < best) { best = d; target = p; }
                }
                if (target != null && best <= 1.8) {
                    double power = 1 + 2 * Math.min(1, i / 60.0);
                    end.run();
                    Kit.phys(c, target, pct * power * Kit.maxHp(target));
                    if (Kit.alive(target)) Kit.knockback(target, c.getLocation(), 1.5, 10);
                    Fx.explode(target.getLocation(), 2, Material.ORANGE_STAINED_GLASS, Material.ORANGE_TERRACOTTA);
                    Fx.crack(c.getLocation(), dirTo(c, target), 4, Material.BROWN_TERRACOTTA, 12);
                    Kit.sound(c, Sound.ENTITY_RAVAGER_ATTACK, 1.5f, 0.8f);
                    return;
                }
                double step = Math.min(9.5, s.getFinalMovementSpeed() / 100 + 6.0 * Math.clamp((i - 10) / 50.0, 0, 1)) / 20; // élan de 0,5 à 3 s
                Vector dir = target != null ? Kit.toward(c.getLocation(), target.getLocation()) : Kit.facing(c);
                if (advance(c, dir, step)) { done[0] += step; stuck[0] = 0; } else stuck[0]++;
            });
            // Traînée : les alliés qui la suivent accélèrent (9 s par point)
            Kit.repeat(10, 10, 48, i -> {
                long now = System.currentTimeMillis();
                while (!dropped.isEmpty() && dropped.get(0) < now - 9000) { dropped.remove(0); trail.remove(0); }
                if (trail.isEmpty() || !c.isOnline() || !Kit.hasChampion(c)) return;
                for (Player a : Kit.allies(c, c.getLocation(), 60, false))
                    if (trail.stream().anyMatch(l -> l.getWorld().equals(a.getWorld()) && Kit.flatDistance(l, a.getLocation()) < 2))
                        Kit.speed(a, 0.40, 12);
            });
        }
        private Vector dirTo(Player c, Player t) { return Kit.toward(c.getLocation(), t.getLocation()); }
        /** Un pas de la charge : monte les marches, suit les descentes, s'arrête aux murs. */
        private boolean advance(Player c, Vector dir, double dist) {
            Location next = c.getLocation().add(dir.clone().multiply(dist));
            if (!Kit.free(next)) { next.add(0, 1, 0); if (!Kit.free(next)) return false; }
            else if (!next.clone().subtract(0, 0.5, 0).getBlock().getType().isSolid()) next.subtract(0, 0.4, 0);
            return c.teleport(next);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Skaarl charge là où tu regardes, de plus en plus vite, avec un bouclier grandissant (jusqu'à %.0f). Le premier champion proche est "
                    + "percuté : %.1f%% à %.1f%% des PV max en dégâts physiques et projeté. Les alliés dans la traînée accélèrent.",
                    shield(s) * 10, pct(s) * 100, pct(s) * 300);
        }
    }
}
