package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.ProjectileBlock;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Gwen, valeurs du wiki LoL. */
public final class Gwen extends BaseChampion {

    // Coupes accumulées par les attaques : 4 au plus, perdues après 6 s
    private int snips = 0;
    private long snipsUntil = 0;
    // Brume sacrée
    private Location mist;
    private long mistUntil = 0;
    private boolean mistMoved = false;
    private double mistResist = 0;
    private double appliedResist = 0;
    // Élan incisif
    private long skipUntil = 0;
    private double skipSpeed = 0;
    private boolean skipRefund = false;
    private BukkitTask skipTask;
    // Visuels : nappe de brume, ciseaux prêts
    private Fx.Model fog;
    private double fogYaw = 0;
    private List<Display> ready;

    public Gwen() {
        super("gwen", "Gwen", ChampionRole.TOP,
                new ChampionStats(620, 63, 0, 39, 32, 0.69, 0, 340, 1.5, 9));
        getStats().setGrowthStats(115, 3, 4.9, 2.05, 0.0225, 0.9);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 330, 40, 7.5, 0.7);
    }

    private double byLvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }

    /** Mille coupures : dégâts selon les PV max de la cible, soin contre les champions. */
    private void thousandCuts(Player c, LivingEntity t) {
        if (!Kit.alive(t)) return;
        double ap = getStats().getFinalAP();
        double dmg = Kit.maxHp(t) * (0.01 + 0.006 * ap / 100);
        if (Kit.isMonster(t)) dmg = Math.min(dmg, 3 + 0.05 * ap);
        else if (Kit.isMinion(t) && Kit.hpRatio(t) < 0.40) dmg += byLvl(8, 30);
        double before = Kit.hp(t);
        Kit.magic(c, t, dmg);
        if (Kit.isChampion(t)) Kit.heal(c, c, Math.min(byLvl(12, 40) + 0.07 * ap, 0.67 * Math.max(0, before - Kit.hp(t))));
    }

    private int snipCount() { return System.currentTimeMillis() < snipsUntil ? snips : 0; }

    private boolean mistActive() { return mist != null && System.currentTimeMillis() < mistUntil; }
    private boolean inMist(Player p) { return p.getWorld().equals(mist.getWorld()) && Kit.flatDistance(p.getLocation(), mist) <= 4.8; }

    private void setResist(double v) {
        getStats().addBonusArmor(v - appliedResist);
        getStats().addBonusMR(v - appliedResist);
        appliedResist = v;
    }

    private void moveMist(Player c) {
        mist = c.getLocation().clone();
        mistMoved = true;
        if (fog != null) fog.move(mist);
        Kit.burst(mist, Material.WHITE_STAINED_GLASS, 1.4);
    }

    /** Orientation Minecraft d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Modèle qui accompagne un projectile à la même vitesse, jusqu'à ce que {@code over[0]} soit vrai. */
    private static void fly(Fx.Model m, Location from, Vector dir, double range, double speed, double scale, double spin, boolean[] over) {
        Vector d = dir.clone().normalize();
        double yaw = Math.toDegrees(Math.atan2(-d.getX(), d.getZ())), pitch = -Math.toDegrees(Math.asin(d.getY()));
        m.pose(yaw, pitch, scale, 0);
        Kit.repeat(0, 1, (int) Math.ceil(range / speed * 20) + 3, i -> {
            if (over[0] || !m.alive()) { m.remove(); return; }
            m.move(from.clone().add(d.clone().multiply(Math.min(range, speed / 20 * (i + 1)))));
            if (spin != 0) m.pose(yaw + spin * (i + 1), pitch, scale, 1);
        });
    }
    /** Nappe de brume au rayon exact de la zone, avec des volutes sur le bord. */
    private void spawnFog() {
        if (fog != null) fog.remove();
        List<Fx.Part> l = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            double z = -4.4 + 0.8 * i;
            l.add(new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0.05, z, 2 * Math.sqrt(4.8 * 4.8 - z * z), 0.03, 0.8));
        }
        for (int i = 0; i < 18; i++) {
            double a = 2 * Math.PI * i / 18, size = i % 2 == 0 ? 0.8 : 0.5;
            l.add(new Fx.Part(i % 2 == 0 ? Material.WHITE_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS,
                    4.8 * Math.cos(a), 0.35, 4.8 * Math.sin(a), size, size * 0.8, size));
        }
        fog = Fx.model(mist, 0, 0.2, 80, l);
        Fx.Model m = fog;
        fogYaw = 0;
        Kit.later(1, () -> m.pose(0, 0, 1, 4));
    }
    /** Grands ciseaux dans les mains de Gwen, ouverts à la largeur du cône. */
    private static final class Scissors {
        private final Fx.Model a, b;
        private final double yaw;
        private Scissors(Location at, double yaw) {
            this.yaw = yaw;
            List<Fx.Part> blade = List.of(new Fx.Part(Material.SMOOTH_QUARTZ, 0, 0, 2.5, 0.42, 0.08, 4.2), new Fx.Part(Material.LIGHT_BLUE_CONCRETE, 0, 0, 4.85, 0.2, 0.08, 0.6),
                    new Fx.Part(Material.LIGHT_BLUE_CONCRETE, 0, 0, -0.1, 0.22, 0.14, 1.1), new Fx.Part(Material.YELLOW_CONCRETE, 0, 0, -0.8, 0.5, 0.16, 0.4));
            a = Fx.model(at, yaw - 33, 1, 18, blade);
            b = Fx.model(at, yaw + 33, 1, 18, blade);
        }
        private void angle(double open, double scale, int ticks) { a.pose(yaw - open, 0, scale, ticks); b.pose(yaw + open, 0, scale, ticks); }
        private void move(Location at) { a.move(at); b.move(at); }
        private void remove() { a.remove(); b.remove(); }
    }

    private void endSkip() {
        if (ready != null) { Fx.clear(ready); ready = null; }
        if (skipTask != null) { skipTask.cancel(); skipTask = null; }
        if (skipSpeed == 0) return;
        getStats().addBonusAttackSpeed(-skipSpeed);
        setAutoAttackRange(getAutoAttackRange() - 0.75);
        skipSpeed = 0; skipUntil = 0; skipRefund = false;
    }

    @Override public void onTick(Player self) {
        if (!mistActive()) { if (appliedResist != 0) setResist(0); return; }
        // La brume la suit une fois si elle essaie d'en sortir
        if (!inMist(self) && !mistMoved) moveMist(self);
        boolean inside = inMist(self);
        setResist(inside ? mistResist : 0);
        if (fog != null) fog.pose(fogYaw += 6, 0, 1, 5); // la brume tournoie lentement
        // Projectiles venus de l'extérieur détruits (tant qu'aucun champion ennemi n'est dans la brume)
        if (inside && Kit.enemyChampions(self, mist, 4.8).isEmpty()) ProjectileBlock.around(self, 1.6, 6);
        else ProjectileBlock.remove(self);
    }

    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        return attacker != null && !attacker.equals(self) && mistActive() && inMist(self) && !inMist(attacker) ? 0 : 1;
    }

    @Override public void onDeath(Player self, Player killer) { mistUntil = 0; if (fog != null) fog.remove(); setResist(0); endSkip(); snips = 0; }

    class AA extends BasicAttackAbility {
        AA() { super("gwen", Material.SHEARS, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            snips = Math.min(4, snipCount() + 1);
            snipsUntil = System.currentTimeMillis() + 6000;
            thousandCuts(c, t);
            if (System.currentTimeMillis() < skipUntil) {
                Fx.cut(t, Material.LIGHT_BLUE_STAINED_GLASS, 2);
                Kit.magic(c, t, 15 + 0.20 * s.getFinalAP());
                if (skipRefund) {
                    skipRefund = false;
                    BaseAbility e = getAbility(3);
                    e.reduceCooldown(c, e.getCurrentCooldown(s) * Kit.at(Kit.rank(c, 3), 0.25, 0.35, 0.45, 0.55, 0.65));
                }
            }
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_gwen", "Tchac, tchac !", Material.SHEARS, AbilitySlot.Q,
                    new double[]{6.5, 5.75, 5, 4.25, 3.5}, 5.15, 0, DamageType.MIXED);
            resourceCost = 40;
            previewLine(5.15, 0.8);
        }
        private double small(ChampionStats s) { return Kit.at(getLevel(), 10, 14, 18, 22, 26) + 0.05 * s.getFinalAP(); }
        private double last(ChampionStats s) { return Kit.at(getLevel(), 60, 85, 110, 135, 160) + 0.35 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double small = small(s), last = last(s);
            int extra = snipCount();
            snips = 0;
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, 10); // lancement de 0,5 s
            Scissors tool = new Scissors(c.getLocation().add(0, 1, 0), yaw(dir));
            Kit.repeat(0, 1, 16, i -> { if (Kit.alive(c) && i < 15) tool.move(c.getLocation().add(0, 1, 0)); else tool.remove(); });
            // Premier coup à 0,13 s, puis un par cumul (0,45, 0,40, 0,35 et 0,23 s), et le grand coup final à 0,5 s
            Kit.later(3, () -> snip(c, dir, small, true, false, tool));
            int[] times = {9, 8, 7, 5};
            for (int i = 0; i < Math.min(4, extra); i++) Kit.later(times[i], () -> snip(c, dir, small, false, false, tool));
            Kit.later(10, () -> snip(c, dir, last, false, true, tool));
        }
        private void snip(Player c, Vector dir, double dmg, boolean first, boolean last, Scissors tool) {
            if (!Kit.alive(c)) return;
            var center = Kit.inLine(c, c.getLocation(), dir, 5.15, 0.4);
            for (var e : Kit.enemies(c, c.getLocation(), 5.15)) {
                boolean mid = center.contains(e);
                if (!mid && Kit.toward(c.getLocation(), e.getLocation()).dot(dir) < 0.82) continue;
                if (first && Kit.isMinion(e) && Kit.hpRatio(e) < 0.20) { Kit.pure(c, e, Kit.hp(e) + 1); continue; }
                double d = Kit.isMinion(e) ? dmg * 0.8 : dmg;
                Kit.magic(c, e, mid ? d / 2 : d);
                if (mid) { Kit.pure(c, e, d / 2); thousandCuts(c, e); }
            }
            tool.angle(4, last ? 1.1 : 1, 1);
            if (last) {
                Fx.slash(c.getLocation().add(0, 1, 0), dir, 5.15, 70, Material.LIGHT_BLUE_STAINED_GLASS);
                Fx.beam(c.getLocation().add(0, 1, 0), dir, 5.15, 0.8, Material.WHITE_CONCRETE, null, 7);
            } else Kit.later(1, () -> tool.angle(30, 1, 1));
            Kit.sound(c, Sound.ENTITY_SHEEP_SHEAR, 0.9f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Coups de ciseaux : %.0f dégâts magiques, +1 coup par attaque récente (4 max), puis %.0f. Au centre : moitié en dégâts bruts et Mille coupures.",
                    small(s), last(s));
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private long start;
        W() {
            super("w_gwen", "Brume sacrée", Material.LIGHT_BLUE_WOOL, AbilitySlot.W,
                    new double[]{22, 21, 20, 19, 18}, 0, 4.8, DamageType.MAGICAL);
            resourceCost = 60;
        }
        private double resist(ChampionStats s) { return Kit.at(getLevel(), 22, 24, 26, 28, 30) + 0.07 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (System.currentTimeMillis() - start < 500 || mistMoved || !mistActive()) { cancelCast(); return; }
                moveMist(c);
                recast.close();
                deferCooldown();
                finish(c, s);
                return;
            }
            mist = c.getLocation().clone();
            start = System.currentTimeMillis();
            mistUntil = start + 4000;
            mistMoved = false;
            mistResist = resist(s);
            spawnFog();
            onTick(c);
            deferCooldown(); overrideCost(0);
            recast.open(80, () -> finish(c, s));
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.6f);
        }
        // La recharge compte depuis le premier lancer
        private void finish(Player c, ChampionStats s) {
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - start) / 1000.0);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Brume de 4 s : +%.0f armure et RM ; les ennemis hors de la brume ne peuvent pas blesser Gwen. Relance : déplace la brume une fois.", resist(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_gwen", "Élan incisif", Material.FEATHER, AbilitySlot.E,
                    new double[]{13, 12.5, 12, 11.5, 11}, 4.5, 0, DamageType.MAGICAL);
            resourceCost = 35;
            previewLine(4.5, 0.8);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endSkip();
            skipSpeed = Kit.at(getLevel(), 0.30, 0.425, 0.55, 0.675, 0.80);
            s.addBonusAttackSpeed(skipSpeed);
            setAutoAttackRange(getAutoAttackRange() + 0.75);
            skipUntil = System.currentTimeMillis() + 4000;
            skipRefund = true;
            skipTask = Kit.later(80, Gwen.this::endSkip);
            Kit.dashForward(c, 4.5, 14, null);
            Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, 8);
            ready = Fx.itemOn(c, Material.SHEARS, 2.7, 0.7, 80);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.sound(c, Sound.ENTITY_BREEZE_JUMP, 0.8f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée. Pendant 4 s : +%.0f%% vitesse d'attaque, portée accrue et %.0f dégâts magiques à l'impact. La première attaque rend une partie de la recharge.",
                    100 * Kit.at(getLevel(), 0.30, 0.425, 0.55, 0.675, 0.80), 15 + 0.20 * s.getFinalAP());
        }
    }

    class R extends BaseAbility {
        private final Recast recast = new Recast();
        private long firstCast, lastCast;
        R() {
            super("r_gwen", "Piqûre", Material.TRIDENT, AbilitySlot.R,
                    new double[]{120, 100, 80}, 13.5, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(13.5, 0.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 50, 70) + 0.10 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int step = recast.step();
            if (step > 0 && System.currentTimeMillis() - lastCast < 1000) { cancelCast(); return; }
            lastCast = System.currentTimeMillis();
            double dmg = dmg(s);
            double firstSlow = Kit.at(getLevel(), 0.40, 0.50, 0.60), nextSlow = Kit.at(getLevel(), 0.15, 0.20, 0.25);
            if (step == 0) firstCast = lastCast;
            else Kit.slow(c, 0.95, 10); // lancement de 0,5 s aux 2e et 3e temps
            // Départ des aiguilles : 0,26 s, puis 0,13 et 0,10 s (2e temps) ou 0,066 s (3e temps) d'écart
            int[] times = step == 0 ? new int[]{5} : step == 1 ? new int[]{5, 8, 10} : new int[]{5, 7, 8, 9, 11};
            Vector dir = c.getEyeLocation().getDirection();
            for (int i = 0; i < times.length; i++) {
                double slow = i == 0 ? firstSlow : nextSlow;
                Kit.later(times[i], () -> needle(c, dir, dmg, slow));
            }
            if (step >= 2) { recast.close(); clearCostOverride(); return; } // la recharge part ici
            deferCooldown(); overrideCost(0);
            int left = (int) Math.max(1, 160 - (lastCast - firstCast) / 50); // 8 s depuis le premier lancer
            recast.open(left, () -> { clearCostOverride(); triggerCooldown(c, s); });
            Kit.msg(c, "🪡 Encore " + (2 - step) + " lancer(s) pendant " + left / 20 + " s", NamedTextColor.AQUA);
        }
        /** Aiguille géante et son fil. */
        private void needle(Player c, Vector dir, double dmg, double slow) {
            if (!Kit.alive(c)) return;
            Location from = c.getEyeLocation();
            boolean[] over = {false};
            fly(Fx.model(from, 0, 1.2, 30, List.of(new Fx.Part(Material.SMOOTH_QUARTZ, 0, 0, 0, 0.16, 0.16, 1.8), new Fx.Part(Material.IRON_BLOCK, 0, 0, 1.15, 0.08, 0.08, 0.5),
                    new Fx.Part(Material.YELLOW_CONCRETE, 0, 0, -0.95, 0.3, 0.12, 0.35), new Fx.Part(Material.LIGHT_BLUE_CONCRETE, 0, 0, -2.2, 0.06, 0.06, 2.2))),
                    from, dir, 13.5, 18, 1.2, 0, over);
            Kit.shotFrom(c, from, dir, 13.5, 0.5, 18, true, null, null, e -> {
                Kit.magic(c, e, dmg);
                thousandCuts(c, e);
                Kit.slow(e, slow, 30);
                Kit.impact(e, Material.LIGHT_BLUE_STAINED_GLASS);
            }, (l, at) -> over[0] = true);
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 0.7f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance 1, puis 3, puis 5 aiguilles (relance dans les 8 s) : %.0f dégâts magiques chacune, ralentissement et Mille coupures.", dmg(s));
        }
    }
}
