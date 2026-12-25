package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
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

/** Tryndamere, valeurs du wiki LoL. */
public final class Tryndamere extends BaseChampion {

    // Passif Vague de violence : la fureur donne jusqu'à 50 % de chances de critique
    private double critApplied = 0;
    private double bloodAD = 0;      // AD du passif de Soif de sang, selon les PV manquants
    private long lastFight = 0;
    private long rageUntil = 0;      // Rage inépuisable
    private double rageMinHp = 30;

    // Grande épée qui tournoie (rayon 2,25) et spectre de rage au-dessus des épaules
    private static final List<Part> SWORD = List.of(
            new Part(Material.DARK_OAK_PLANKS, 0, 0, 0.55, 0.12, 0.12, 0.6), new Part(Material.GOLD_BLOCK, 0, 0, 0.9, 0.7, 0.14, 0.14),
            new Part(Material.IRON_BLOCK, 0, 0, 1.5, 0.36, 0.07, 1.1), new Part(Material.IRON_BLOCK, 0, 0, 2.12, 0.2, 0.07, 0.26),
            new Part(Material.RED_STAINED_GLASS, -0.7, 0, 1.35, 1.0, 0.04, 1.1), new Part(Material.RED_STAINED_GLASS, -1.45, 0, 0.7, 0.8, 0.04, 1.1),
            new Part(Material.WHITE_STAINED_GLASS, -1.8, 0, -0.2, 0.5, 0.03, 0.9));
    private static final List<Part> FURY = List.of(
            new Part(Material.RED_STAINED_GLASS, 0, 2.9, -0.5, 0.8, 0.75, 0.7), new Part(Material.BLACK_CONCRETE, 0.62, 3.35, -0.5, 0.5, 0.16, 0.16),
            new Part(Material.BLACK_CONCRETE, -0.62, 3.35, -0.5, 0.5, 0.16, 0.16), new Part(Material.BLACK_CONCRETE, 0.8, 3.6, -0.5, 0.14, 0.45, 0.14),
            new Part(Material.BLACK_CONCRETE, -0.8, 3.6, -0.5, 0.14, 0.45, 0.14), new Part(Material.SHROOMLIGHT, 0.2, 3.0, -0.13, 0.18, 0.1, 0.06),
            new Part(Material.SHROOMLIGHT, -0.2, 3.0, -0.13, 0.18, 0.1, 0.06), new Part(Material.RED_STAINED_GLASS, 0, 2.15, -0.6, 1.9, 0.6, 0.5),
            new Part(Material.RED_STAINED_GLASS, 1.05, 1.5, -0.4, 0.4, 1.2, 0.4, -0.3), new Part(Material.RED_STAINED_GLASS, -1.05, 1.5, -0.4, 0.4, 1.2, 0.4, -0.3));

    public Tryndamere() {
        super("tryndamere", "Tryndamere", ChampionRole.TOP,
                new ChampionStats(696, 66, 0, 33, 32, 0.67, 0, 345, 1.75, 8.5));
        getStats().setGrowthStats(108, 4.5, 4.8, 2.05, 0.034, 0.9);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.FURY, 100, 0, 0, 0);
    }

    /** Modèle accroché à une unité ({@code spin} : degrés par tick, 0 = tourné comme elle) ; disparaît si elle meurt ou devient invisible. */
    private static Fx.Model attach(LivingEntity e, double height, double scale, double spin, int ticks, List<Part> parts) {
        Fx.Model m = Fx.model(e.getLocation().add(0, height, 0), e.getLocation().getYaw(), scale, ticks + 1, parts);
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            if (!Kit.alive(e) || e instanceof Player p && Stealth.is(p)) { m.remove(); return; }
            Location at = e.getLocation().add(0, height, 0);
            m.move(at);
            if (spin != 0) m.pose(spin * (i + 1), 0, scale, 1);
            else if (i % 2 == 0) m.pose(at.getYaw(), 0, scale, 2);
        });
        return m;
    }

    private void fury(double v) {
        getResourceSystem().addCurrent(v);
        syncCrit();
    }
    private void syncCrit() {
        double want = 0.50 * getResourceSystem().getRatio();
        getStats().addBonusCritChance(want - critApplied);
        critApplied = want;
    }
    private void syncBloodAD() {
        int r = getLevelSystem().getAbilityRank(1);
        double missing = 100 * (1 - getHPSystem().getHPRatio());
        double want = r <= 0 ? 0 : Kit.at(r, 0.222, 0.389, 0.556, 0.722, 0.889) * Math.min(90, missing);
        getStats().addBonusAD(want - bloodAD);
        bloodAD = want;
    }

    @Override public void onTick(Player self) {
        if (System.currentTimeMillis() - lastFight > 8000 && getResourceSystem().getCurrent() > 0) fury(-1.25);
        else syncCrit();
        syncBloodAD();
    }
    @Override public void onDamageDealt(Player self, LivingEntity t, double dealt, boolean ability) { lastFight = System.currentTimeMillis(); }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        lastFight = System.currentTimeMillis();
        if (raging() && getHPSystem().getCurrentHP() < rageMinHp) getHPSystem().setCurrentHP(rageMinHp);
    }
    @Override public void onUnitKill(Player self, LivingEntity victim) { fury(10); }
    @Override public void onTakedown(Player self, Player victim, boolean kill) { if (kill) fury(10); }
    @Override public void onDeath(Player self, Player killer) { getResourceSystem().setCurrent(0); rageUntil = 0; syncCrit(); }

    private boolean raging() { return System.currentTimeMillis() < rageUntil; }

    @Override public boolean preventDeath(Player self, Player killer) {
        if (!raging()) return false;
        getHPSystem().setCurrentHP(rageMinHp);
        return true;
    }

    /** Rage inépuisable se lance même étourdi ou réduit au silence. */
    @Override public void tryUseAbility(Player c, int slot, Player target) {
        BaseAbility r = getAbility(4);
        if (slot == 4 && Kit.alive(c) && getLevelSystem().isAbilityUnlocked(4) && !r.isOnCooldown(c)
                && !LolPlugin.getInstance().getCCManager().canCastAbility(c.getUniqueId())) {
            r.setLevel(getLevelSystem().getAbilityRank(4));
            fr.lolmc.champion.kit.SkinFx.as(c, 4, () -> r.cast(c, getStats(), target));
            fr.lolmc.champion.kit.SkinFx.flourish(c, 4);
            r.triggerCooldown(c, getStats());
            ItemEffects.onCast(c, 4, 0);
            refreshSlot(c, 4);
            return;
        }
        super.tryUseAbility(c, slot, target);
    }

    class AA extends BasicAttackAbility {
        AA() { super("tryndamere", Material.IRON_SWORD, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            boolean crit = ItemEffects.lastAttackCrit;
            fury(crit ? 10 : 5);
            if (crit) {
                Tryndamere.this.getAbility(3).reduceCooldown(c, Kit.isChampion(t) ? 1.5 : 0.75);
                refreshSlot(c, 3);
            }
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_tryndamere", "Soif de sang", Material.REDSTONE, AbilitySlot.Q,
                    new double[]{12, 12, 12, 12, 12}, 0, 0, DamageType.PHYSICAL);
        }
        private double flat(ChampionStats s) { return Kit.at(getLevel(), 30, 40, 50, 60, 70) + 0.30 * s.getFinalAP(); }
        private double perFury(ChampionStats s) { return Kit.at(getLevel(), 0.5, 0.95, 1.4, 1.85, 2.3) + 0.012 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double f = getResourceSystem().getCurrent();
            getResourceSystem().setCurrent(0);
            syncCrit();
            Kit.heal(c, c, flat(s) + perFury(s) * f);
            Fx.rise(c, Material.RED_STAINED_GLASS, 5 + (int) (f / 10)); // d'autant plus que la fureur était haute
            Fx.wave(c.getLocation(), 1.2, Material.REDSTONE_BLOCK, 8);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 0.6f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : jusqu'à %.0f AD selon les PV manquants. Actif : consomme toute la fureur et rend %.0f PV, +%.1f par point de fureur.",
                    Kit.at(getLevel(), 20, 35, 50, 65, 80), flat(s), perFury(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_tryndamere", "Moquerie", Material.GOAT_HORN, AbilitySlot.W,
                    new double[]{14, 14, 14, 14, 14}, 8.5, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            List<Player> near = Kit.enemyChampions(c, c.getLocation(), 8.5);
            near.removeIf(p -> !Kit.alive(p));
            if (near.isEmpty()) { cancelCast(); Kit.msg(c, "Aucun champion ennemi proche", NamedTextColor.GRAY); return; }
            double ad = Kit.at(getLevel(), 20, 35, 50, 65, 80), slow = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            Fx.wave(c.getLocation(), 8.5, Material.ORANGE_STAINED_GLASS, 12);
            Fx.wave(c.getLocation(), 2.5, Material.RED_STAINED_GLASS, 8);
            for (Player p : near) {
                Kit.bonusAD(p, -ad, 80);
                Fx.itemOn(p, Material.FEATHER, 2.7, 0.8, 65);
                // Ralenti tant qu'il tourne le dos, pendant 3,25 s
                Kit.repeat(0, 5, 13, i -> {
                    if (Kit.alive(p) && Kit.hasChampion(p) && c.isOnline() && p.getWorld().equals(c.getWorld())
                            && Kit.facing(p).dot(Kit.toward(p.getLocation(), c.getLocation())) < 0) Kit.slow(p, slow, 6);
                });
                Kit.msg(p, "🐔 Moqué par Tryndamere !", NamedTextColor.RED);
            }
            Kit.sound(c, Sound.ENTITY_CHICKEN_HURT, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Les champions ennemis proches perdent %.0f AD (4 s) ; ceux qui tournent le dos sont ralentis de %.0f%% (3,25 s).",
                    Kit.at(getLevel(), 20, 35, 50, 65, 80), 100 * Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_tryndamere", "Balafre", Material.NETHERITE_SWORD, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 6.6, 0, DamageType.PHYSICAL);
            previewLine(6.6, 4.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + s.getBonusAD() + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Location to = Kit.ground(c, 6.6);
            Vector dir = to.toVector().subtract(c.getLocation().toVector()).setY(0);
            double dist = Math.max(1, Math.min(6.6, dir.length()));
            int spin = (int) Math.ceil(dist / 9 * 20) + 1;
            Fx.Model sword = attach(c, 1, 1, 55, spin, SWORD);
            Fx.trail(c, Material.RED_STAINED_GLASS, spin);
            Kit.dashThrough(c, dir.lengthSquared() < 0.01 ? Kit.facing(c) : dir, dist, 9, 1.75, e -> {
                Kit.phys(c, e, dmg);
                Fx.cut(e, Material.RED_STAINED_GLASS, 2);
                fury(Kit.isChampion(e) ? 5 : 2);
                return false;
            }, sword::remove);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tournoie jusqu'au point visé : %.0f dégâts physiques aux ennemis traversés. Les attaques critiques réduisent la recharge.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_tryndamere", "Rage inépuisable", Material.TOTEM_OF_UNDYING, AbilitySlot.R,
                    new double[]{120, 100, 80}, 0, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            rageMinHp = Kit.at(getLevel(), 30, 50, 70);
            rageUntil = System.currentTimeMillis() + 5000;
            fury(Kit.at(getLevel(), 50, 75, 100));
            Fx.explode(c.getLocation(), 2.5, Material.RED_STAINED_GLASS, Material.REDSTONE_BLOCK);
            Fx.pillar(c.getLocation(), 1.4, 5, Material.RED_STAINED_GLASS, 16);
            attach(c, 0, 1, 0, 100, FURY); // reste visible tant qu'il ne peut pas mourir
            Fx.ringOn(c, 1.2, Material.REDSTONE_BLOCK, 100);
            Kit.msg(c, "🔥 Rage inépuisable !", NamedTextColor.RED);
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7f, 1.3f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 5 s, Tryndamere ne peut pas mourir (minimum %.0f PV). Donne %.0f points de fureur. Utilisable même sous contrôle.",
                    Kit.at(getLevel(), 30, 50, 70), Kit.at(getLevel(), 50, 75, 100));
        }
    }
}
