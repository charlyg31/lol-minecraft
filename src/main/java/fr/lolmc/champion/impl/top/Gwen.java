package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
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
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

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
        Kit.burst(mist, Material.LIGHT_BLUE_STAINED_GLASS, 2);
    }

    private void endSkip() {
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
        Kit.ring(mist, 4.8, Material.LIGHT_BLUE_STAINED_GLASS, 7);
        // Projectiles venus de l'extérieur détruits (tant qu'aucun champion ennemi n'est dans la brume)
        if (inside && Kit.enemyChampions(self, mist, 4.8).isEmpty()) ProjectileBlock.around(self, 1.6, 6);
        else ProjectileBlock.remove(self);
    }

    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        return attacker != null && !attacker.equals(self) && mistActive() && inMist(self) && !inMist(attacker) ? 0 : 1;
    }

    @Override public void onDeath(Player self, Player killer) { mistUntil = 0; setResist(0); endSkip(); snips = 0; }

    class AA extends BasicAttackAbility {
        AA() { super("gwen", Material.SHEARS, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            snips = Math.min(4, snipCount() + 1);
            snipsUntil = System.currentTimeMillis() + 6000;
            thousandCuts(c, t);
            if (System.currentTimeMillis() < skipUntil) {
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
            int n = 1 + snipCount();
            snips = 0;
            Vector dir = Kit.facing(c);
            boolean[] first = {true};
            for (int i = 0; i < n; i++) Kit.later(2 + i * 7 / n, () -> { snip(c, dir, small, first[0]); first[0] = false; });
            Kit.later(10, () -> snip(c, dir, last, false));
        }
        private void snip(Player c, Vector dir, double dmg, boolean first) {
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
            Kit.beam(c.getLocation().add(0, 1, 0), dir, 4.6, Material.WHITE_STAINED_GLASS, 4);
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
        private long lastCast;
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
            int needles = 1 + 2 * step;
            Vector dir = c.getEyeLocation().getDirection();
            Kit.repeat(5, 2, needles, i -> {
                if (!Kit.alive(c)) return;
                Kit.shotFrom(c, c.getEyeLocation(), dir, 13.5, 0.5, 18, true, Material.TRIDENT, null, e -> {
                    Kit.magic(c, e, dmg);
                    thousandCuts(c, e);
                    Kit.slow(e, i == 0 ? firstSlow : nextSlow, 30);
                }, null);
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 0.7f, 1.6f);
            });
            if (step >= 2) { recast.close(); clearCostOverride(); return; } // la recharge part ici
            deferCooldown(); overrideCost(0);
            recast.open(160, () -> { clearCostOverride(); triggerCooldown(c, s); });
            Kit.msg(c, "🪡 Encore " + (2 - step) + " lancer(s) pendant 8 s", NamedTextColor.AQUA);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance 1, puis 3, puis 5 aiguilles (relance dans les 8 s) : %.0f dégâts magiques chacune, ralentissement et Mille coupures.", dmg(s));
        }
    }
}
