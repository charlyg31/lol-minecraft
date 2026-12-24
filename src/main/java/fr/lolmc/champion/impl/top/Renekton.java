package fr.lolmc.champion.impl.top;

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
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Recast;
import org.bukkit.entity.Display;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;

/** Renekton, valeurs du wiki LoL. */
public final class Renekton extends BaseChampion {

    private long lastCombat = 0;
    private long noFuryUntil = 0;      // un sort enragé ne rend pas de fureur
    private double domHp = 0;          // PV donnés par Dominus
    private BukkitTask domAura, domEnd;
    private boolean predator = false;  // Prédateur armé : portée +0,5
    private int predatorCast = 0;
    private final List<Display> predatorMark = new ArrayList<>();

    public Renekton() {
        super("renekton", "Renekton", ChampionRole.TOP,
                new ChampionStats(660, 69, 0, 35, 28, 0.665, 0, 345, 1.25, 8));
        getStats().setGrowthStats(111, 4.15, 5.2, 2.05, 0.0275, 0.75);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.FURY, 100, 0, 0, 0);
    }

    // ── Passif : Règne de la colère ──

    private void fury(Player c, double amount) {
        lastCombat = System.currentTimeMillis();
        if (lastCombat < noFuryUntil) return;
        Kit.resource(c, Kit.hpRatio(c) < 0.5 ? amount * 1.5 : amount);
    }
    /** Dépense 50 de fureur si possible : le sort est alors renforcé. */
    private boolean spendFury(Player c) {
        if (getResourceSystem().getCurrent() < 50) return false;
        Kit.resource(c, -50);
        Kit.msg(c, "🐊 Fureur !", NamedTextColor.RED);
        return true;
    }
    @Override public void onTick(Player c) {
        if (domHp <= 0 && System.currentTimeMillis() - lastCombat > 12000) Kit.resource(c, -1); // 1 toutes les 0,25 s
    }
    @Override public void onDamageDealt(Player c, LivingEntity t, double dealt, boolean ability) { lastCombat = System.currentTimeMillis(); }
    @Override public void onDamageTaken(Player c, Player by, double taken, boolean ability) { lastCombat = System.currentTimeMillis(); }
    @Override public void onDeath(Player c, Player killer) { endDominus(); endPredator(); }

    private void endPredator() {
        if (!predator) return;
        predator = false;
        setAutoAttackRange(getAutoAttackRange() - 0.5);
        Fx.clear(predatorMark);
    }

    /** Gueule de crocodile qui s'ouvre puis claque ; suit {@code on} si elle est donnée. */
    private static void jaws(Location at, LivingEntity on, double up, double yaw, double scale, int open, int ticks) {
        Material g = Material.GREEN_TERRACOTTA, w = Material.WHITE_CONCRETE, y = Material.YELLOW_CONCRETE;
        Fx.Model top = Fx.model(at.clone().add(0, up, 0), yaw, scale, ticks, List.of(
                new Fx.Part(g, 0, 0.25, -0.2, 0.9, 0.5, 0.8), new Fx.Part(g, 0, 0.18, 0.75, 0.68, 0.26, 1.3),
                new Fx.Part(y, 0.32, 0.55, 0, 0.18, 0.18, 0.2), new Fx.Part(y, -0.32, 0.55, 0, 0.18, 0.18, 0.2),
                new Fx.Part(w, 0.28, -0.02, 0.6, 0.09, 0.2, 0.09), new Fx.Part(w, -0.28, -0.02, 0.6, 0.09, 0.2, 0.09),
                new Fx.Part(w, 0.22, -0.02, 1.25, 0.09, 0.24, 0.09), new Fx.Part(w, -0.22, -0.02, 1.25, 0.09, 0.24, 0.09)));
        Fx.Model low = Fx.model(at.clone().add(0, up, 0), yaw, scale, ticks, List.of(
                new Fx.Part(g, 0, -0.18, 0.55, 0.62, 0.18, 1.5), new Fx.Part(w, 0.25, -0.03, 0.9, 0.09, 0.2, 0.09),
                new Fx.Part(w, -0.25, -0.03, 0.9, 0.09, 0.2, 0.09), new Fx.Part(w, 0.18, -0.03, 1.2, 0.09, 0.2, 0.09), new Fx.Part(w, -0.18, -0.03, 1.2, 0.09, 0.2, 0.09)));
        Kit.repeat(1, 1, ticks, i -> {
            if (i == 0) { top.pose(yaw, -32, scale, 2); low.pose(yaw, 28, scale, 2); }
            if (i == open) { top.pose(yaw, 0, scale, 2); low.pose(yaw, 0, scale, 2); }
            if (on == null) return;
            if (!Kit.alive(on)) { top.remove(); low.remove(); return; }
            Location l = on.getLocation().add(0, up, 0);
            top.move(l); low.move(l);
        });
    }

    private void endDominus() {
        if (domAura != null) domAura.cancel();
        if (domEnd != null) domEnd.cancel();
        domAura = domEnd = null;
        if (domHp > 0) {
            getStats().addBonusHP(-domHp);
            setAutoAttackRange(getAutoAttackRange() - 0.25);
        }
        domHp = 0;
    }

    class AA extends BasicAttackAbility {
        AA() { super("renekton", Material.IRON_AXE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { fury(c, 5); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_renekton", "Destruction des faibles", Material.STONE_AXE, AbilitySlot.Q,
                    new double[]{7, 7, 7, 7, 7}, 0, 4, DamageType.PHYSICAL);
        }
        private double dmg(ChampionStats s, boolean rage) {
            return rage ? Kit.at(getLevel(), 90, 135, 180, 225, 270) + 1.40 * s.getBonusAD()
                    : Kit.at(getLevel(), 60, 90, 120, 150, 180) + s.getBonusAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean rage = spendFury(c);
            double r = domHp > 0 ? 4.8 : 4, dmg = dmg(s, rage), heal = 0, gain = 0;
            double small = Kit.at(getLevel(), 2, 3, 4, 5, 6) + 0.02 * s.getBonusAD();
            double champ = Kit.at(getLevel(), 12, 20, 28, 36, 44) + 0.17 * s.getBonusAD();
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), r)) {
                boolean ch = Kit.isChampion(e);
                Kit.phys(c, e, dmg);
                heal += (ch ? champ : small) * (rage ? 3 : 1);
                gain += ch ? 10 : 2.5;
            }
            Kit.heal(c, c, Math.min(heal, Kit.at(getLevel(), 50, 75, 100, 125, 150) * (rage ? 4 : 1)));
            if (!rage && gain > 0) fury(c, Math.min(30, gain));
            Fx.slash(c, r, 360, rage ? Material.RED_CONCRETE : Material.ORANGE_STAINED_GLASS);
            Fx.scatter(c.getLocation(), r, rage ? Material.REDSTONE_BLOCK : Material.SANDSTONE, 10);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tournoie : %.0f dégâts physiques autour de lui et soin par ennemi touché. 50 de fureur : %.0f dégâts, soin triplé.",
                    dmg(s, false), dmg(s, true));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_renekton", "Prédateur impitoyable", Material.BONE, AbilitySlot.W,
                    new double[]{16, 14, 12, 10, 8}, 0, 0, DamageType.PHYSICAL);
        }
        private double hit(ChampionStats s) { return Kit.at(getLevel(), 5, 20, 35, 50, 65) + 0.75 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 0.6f, 1.4f);
            endPredator();
            predator = true;
            setAutoAttackRange(getAutoAttackRange() + 0.5);
            int cast = ++predatorCast;
            Kit.later(140, () -> { if (cast == predatorCast) endPredator(); });
            predatorMark.addAll(Fx.itemOn(c, Material.BONE, 2.6, 0.7, 140));
            Fx.rise(c, Material.ORANGE_STAINED_GLASS, 6);
            EmpoweredAttack.arm(c, 7000, (a, e, n) -> {
                if (cast == predatorCast) endPredator();
                boolean rage = spendFury(c);
                double dmg = hit(s);
                if (rage) {
                    noFuryUntil = System.currentTimeMillis() + 600;
                    if (e instanceof Player p && Kit.hasChampion(p)) Kit.stats(p).clearShields();
                } else if (Kit.isChampion(e)) fury(c, 10);
                Kit.stun(e, rage ? 30 : 15);
                Fx.cut(e, rage ? Material.RED_CONCRETE : Material.ORANGE_STAINED_GLASS, 2);
                if (rage) jaws(e.getLocation().subtract(Kit.toward(c.getLocation(), e.getLocation()).multiply(0.7)), null, 1.1, c.getLocation().getYaw(), 1, 4, 12);
                Kit.phys(c, e, dmg); // les effets à l'impact du 1er coup suivent l'attaque
                for (int i = 1; i < (rage ? 3 : 2); i++) Kit.later(i * 3, () -> {
                    if (!Kit.alive(c) || !Kit.alive(e)) return;
                    Kit.phys(c, e, dmg);
                    Kit.onHitEffects(c, e);
                    Fx.cut(e, rage ? Material.RED_CONCRETE : Material.ORANGE_STAINED_GLASS, 2);
                });
                return true;
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque (7 s, portée accrue) : 2 coups de %.0f dégâts physiques et étourdissement de 0,75 s. 50 de fureur : 3 coups, 1,5 s et bouclier de la cible détruit.", hit(s));
        }
    }

    class E extends BaseAbility {
        private final Recast recast = new Recast();
        E() {
            super("e_renekton", "Tranche et coupe", Material.GOLDEN_AXE, AbilitySlot.E,
                    new double[]{16, 14.5, 13, 11.5, 10}, 4.5, 0, DamageType.PHYSICAL);
            previewLine(4.5, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 70, 100, 130, 160) + 0.90 * s.getBonusAD(); }
        private double rageDmg(ChampionStats s) { return Kit.at(getLevel(), 70, 115, 160, 205, 250) + 1.35 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean dice = recast.active();
            recast.close();
            boolean rage = dice && spendFury(c);
            double dmg = rage ? rageDmg(s) : dmg(s), shred = Kit.at(getLevel(), 0.25, 0.275, 0.30, 0.325, 0.35);
            double[] gain = {0};
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, dice ? 0.6f : 0.9f);
            double speed = 7.6 + s.getFinalMovementSpeed() / 100;
            Material blade = rage ? Material.RED_CONCRETE : dice ? Material.ORANGE_CONCRETE : Material.SANDSTONE;
            Fx.trail(c, blade, (int) Math.ceil(90 / speed));
            Fx.slash(c, 1.8, 140, blade);
            Kit.dashThrough(c, Kit.facing(c), 4.5, speed, 0.8, e -> {
                Fx.cut(e, blade, rage ? 2 : 1);
                if (rage) Fx.icon(e, Material.IRON_CHESTPLATE, 80); // armure réduite
                if (rage) Kit.shredArmor(e, shred, 80);
                gain[0] += Kit.isChampion(e) ? 10 : 2;
                Kit.phys(c, e, dmg);
                return false;
            }, () -> {
                Fx.slash(c, 1.8, 180, blade);
                if (gain[0] <= 0) return;
                if (!rage) fury(c, Math.min(30, gain[0]));
                if (dice) return;
                // Un ennemi touché : relance possible pendant 4 s, sinon la recharge reprend
                resetCooldown(c);
                recast.open(80, () -> { triggerCooldown(c, s); reduceCooldown(c, 4); });
                Kit.msg(c, "Coupe disponible !", NamedTextColor.GOLD);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée : %.0f dégâts physiques. Toucher permet une 2e ruée (4 s) ; avec 50 de fureur elle inflige %.0f et réduit l'armure (4 s).", dmg(s), rageDmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_renekton", "Dominus", Material.DRAGON_HEAD, AbilitySlot.R,
                    new double[]{120, 100, 80}, 0, 3.75, DamageType.MAGICAL);
        }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 30, 75, 120) + 0.05 * s.getBonusAD() + 0.05 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endDominus();
            domHp = Kit.at(getLevel(), 300, 500, 700);
            s.addBonusHP(domHp);
            getHPSystem().getMaxHP(); // les PV actuels montent d'autant
            setAutoAttackRange(getAutoAttackRange() + 0.25);
            Kit.resource(c, 20);
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8f, 1.2f);
            // Tête de crocodile géante qui rugit au-dessus de lui, puis tempête de sable
            jaws(c.getLocation(), c, 3.6, c.getLocation().getYaw(), 1.7, 14, 24);
            Fx.explode(c.getLocation(), 3.75, Material.YELLOW_STAINED_GLASS, Material.SANDSTONE);
            int[] beat = {0};
            domAura = Kit.aura(c, 3.75, 300, 10, Material.YELLOW_STAINED_GLASS, l -> {
                fury(c, 2.5);
                if (beat[0]++ % 2 == 0) Fx.tornado(c.getLocation(), 3.5, 1.1, Material.SAND, 20);
                double d = tick(s);
                for (LivingEntity e : l) Kit.magic(c, e, d);
            });
            domEnd = Kit.later(300, Renekton.this::endDominus);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 15 s : +%.0f PV, portée accrue, 5 de fureur par seconde et %.0f dégâts magiques toutes les 0,5 s autour de lui.",
                    Kit.at(getLevel(), 300, 500, 700), tick(s));
        }
    }
}
