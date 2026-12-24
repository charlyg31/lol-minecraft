package fr.lolmc.champion.impl.top;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.entity.Zombie;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Yorick, valeurs du wiki LoL. */
public final class Yorick extends BaseChampion {

    private static final String WALKER = "Goule de Brume", MAIDEN = "Vierge de la Brume";
    private static final double GRAVE_RANGE = 10;

    /** Tombe : 4 au plus, disparaît si Yorick s'éloigne. */
    private static final class Grave {
        final Location at; final BlockDisplay display;
        Grave(Location at) { this.at = at.clone(); display = Kit.display(at, Material.CHISELED_DEEPSLATE, 0.6f, 0.9f); }
    }

    private final List<Grave> graves = new ArrayList<>();
    private final Map<UUID, LivingEntity> near = new HashMap<>(); // ennemis proches, pour voir leur mort
    private final Map<UUID, Long> touched = new HashMap<>();      // cibles marquées par la Vierge
    private int deaths = 0;
    private Summon maiden;
    private long longReachUntil = 0;
    private boolean longReach = false;

    public Yorick() {
        super("yorick", "Yorick", ChampionRole.TOP,
                new ChampionStats(650, 62, 0, 36, 32, 0.625, 0, 340, 1.75, 8));
        getStats().setGrowthStats(114, 5, 4.5, 2.05, 0.02, 0.8);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8, ResourceSystem.ResourceType.MANA, 300, 60, 7.5, 0.75);
    }

    // ── Passif Berger des âmes : tombes et goules ──

    @Override public void onTick(Player c) {
        if (longReach && System.currentTimeMillis() > longReachUntil) setLongReach(false);
        int need = (int) Math.round(Kit.byLevel(c, 8, 2)); // une tombe toutes les 8 à 2 morts
        for (var it = near.values().iterator(); it.hasNext(); ) {
            LivingEntity e = it.next();
            if (!e.isDead()) continue;
            it.remove();
            if (++deaths >= need) { deaths = 0; addGrave(c, e.getLocation()); }
            // La Vierge relève une goule sur les morts proches d'elle
            if (maidenAlive() && maiden.location().distance(e.getLocation()) < 10) raise(c, e.getLocation());
        }
        near.clear();
        for (var e : c.getWorld().getNearbyLivingEntities(c.getLocation(), 12))
            if (!(e instanceof Player) && Summon.get(e) == null && Kit.isEnemy(c, e)) near.put(e.getUniqueId(), e);
        graves.removeIf(g -> {
            boolean gone = !g.at.getWorld().equals(c.getWorld()) || g.at.distance(c.getLocation()) > 25;
            if (gone) g.display.remove();
            return gone;
        });
    }

    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        if (victim.getWorld().equals(c.getWorld()) && victim.getLocation().distance(c.getLocation()) < 20) addGrave(c, victim.getLocation());
    }

    @Override public void onDeath(Player c, Player killer) {
        clearGraves();
        near.clear();
        Kit.later(60, () -> { for (Summon s : Summon.of(c, null)) s.end(); });
    }

    private void clearGraves() { graves.forEach(g -> g.display.remove()); graves.clear(); }

    private void addGrave(Player c, Location at) {
        while (graves.size() >= 4) graves.remove(0).display.remove();
        Grave g = new Grave(at);
        graves.add(g);
        Kit.repeat(20, 20, 180, i -> { // disparaît avec la partie, ou après 3 minutes
            if (g.display.isValid() && (i == 179 || !c.isOnline() || Kit.champ(c) != this)) { g.display.remove(); graves.remove(g); }
        });
        Kit.msg(c, "⚰ Tombe (" + graves.size() + "/4)", NamedTextColor.DARK_AQUA);
    }

    private int nearbyGraves(Player c) {
        int n = 0;
        for (Grave g : graves) if (g.at.getWorld().equals(c.getWorld()) && g.at.distance(c.getLocation()) <= GRAVE_RANGE) n++;
        return n;
    }

    /** Relève une goule par tombe proche (4 goules au plus). */
    private int awaken(Player c, Location around) {
        int n = 0;
        for (Grave g : new ArrayList<>(graves)) {
            if (!g.at.getWorld().equals(around.getWorld()) || g.at.distance(around) > GRAVE_RANGE || !raise(c, g.at)) continue;
            g.display.remove(); graves.remove(g); n++;
        }
        return n;
    }

    private boolean raise(Player c, Location at) {
        if (Summon.of(c, WALKER).size() >= 4) return false;
        ChampionStats s = getStats();
        Summon.of(c, at, Zombie.class, WALKER)
                .hp(Kit.byLevel(c, 100, 300) + 0.15 * s.getBonusHP())
                .attack(0, Kit.byLevel(c, 0.54, 0.9), 1.9, DmgType.PHYSICAL).aggro(9).scale(0.8).speed(1.3).life(20 * 180)
                .onHit((pet, t) -> Kit.phys(c, t, walkerDamage(c, t))).spawn();
        Kit.burst(at, Material.CYAN_STAINED_GLASS, 0.8);
        return true;
    }
    private double walkerDamage(Player c, LivingEntity t) {
        return (Kit.byLevel(c, 15, 100) + 0.20 * getStats().getBonusAD()) * (Kit.isMonster(t) ? 0.60 : 1);
    }

    private boolean maidenAlive() { return maiden != null && maiden.alive(); }

    /** Marque de la Vierge : la prochaine attaque (ou Brume endeuillée) de Yorick inflige un % des PV max. */
    private void consumeTouch(Player c, LivingEntity t) {
        Long until = touched.remove(t.getUniqueId());
        int r = getLevelSystem().getAbilityRank(4);
        if (until == null || until < System.currentTimeMillis() || r <= 0 || !maidenAlive()) return;
        Kit.magic(c, t, Kit.at(r, 0.02, 0.025, 0.03) * Kit.maxHp(t));
        Kit.impact(t, Material.LIGHT_BLUE_STAINED_GLASS);
    }

    private void setLongReach(boolean on) {
        if (on == longReach) return;
        longReach = on;
        setAutoAttackRange(getAutoAttackRange() + (on ? 0.5 : -0.5));
    }

    class AA extends BasicAttackAbility {
        AA() { super("yorick", Material.IRON_SHOVEL, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) { consumeTouch(c, t); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_yorick", "Derniers sacrements / Réveil", Material.NETHERITE_SHOVEL, AbilitySlot.Q,
                    new double[]{6, 5.5, 5, 4.5, 4}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 20;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 50, 70, 90, 110) + 0.50 * s.getFinalAD(); }

        // Pendant la recharge, 3 tombes proches ouvrent le Réveil (gratuit)
        private boolean canAwaken(Player c) {
            return super.isOnCooldown(c) && nearbyGraves(c) >= 3 && Summon.of(c, WALKER).size() < 4;
        }
        @Override public boolean isOnCooldown(Player c) {
            boolean awaken = canAwaken(c);
            if (awaken) overrideCost(0); else clearCostOverride();
            return !awaken && super.isOnCooldown(c);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (super.isOnCooldown(c)) {
                deferCooldown(); // la recharge de Derniers sacrements continue
                int n = awaken(c, c.getLocation());
                Kit.msg(c, "⚰ Réveil : " + n + " goule(s)", NamedTextColor.DARK_AQUA);
                Kit.sound(c, Sound.ENTITY_ZOMBIE_VILLAGER_CONVERTED, 0.7f, 0.7f);
                return;
            }
            double dmg = dmg(s), missing = Kit.at(getLevel(), 0.06, 0.07, 0.08, 0.09, 0.10);
            setLongReach(true);
            longReachUntil = System.currentTimeMillis() + 5000;
            EmpoweredAttack.arm(c, 5000, (a, target, normal) -> {
                setLongReach(false);
                Kit.phys(a, target, dmg);
                Kit.heal(a, a, (Kit.byLevel(a, 10, 68) + missing * Kit.missingHp(a)) * (Kit.isChampion(target) ? 1 : 0.5));
                Kit.sound(a, Sound.BLOCK_ANVIL_LAND, 0.5f, 0.7f);
                Location at = target.getLocation();
                if (Kit.isChampion(target) || Kit.isMonster(target)) addGrave(a, at);
                else Kit.later(1, () -> { // sbire achevé : tombe garantie
                    if (Kit.alive(target) || Kit.champ(a) != Yorick.this) return;
                    near.remove(target.getUniqueId());
                    addGrave(a, at);
                });
                return false;
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Prochaine attaque : +%.0f dégâts physiques et soin selon les PV manquants ; crée une tombe si elle tue ou touche un champion. "
                    + "Réveil : pendant la recharge, avec 3 tombes proches, relance pour relever des goules.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_yorick", "Sombre cortège", Material.COBBLED_DEEPSLATE_WALL, AbilitySlot.W,
                    new double[]{20, 18, 16, 14, 12}, 6, 2.25, DamageType.PHYSICAL);
            resourceCost = 70;
            previewCircle(6, 2.25);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 6);
            Kit.ring(at, 2.25, Material.CYAN_STAINED_GLASS, 20);
            Kit.sound(c, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 0.5f, 1.4f);
            Kit.later(15, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                for (var e : Kit.enemies(c, at, 3.25)) { // écartés du mur : dedans s'ils étaient à l'intérieur, sinon dehors
                    double d = Kit.flatDistance(e.getLocation(), at);
                    if (d <= 2.1) { if (d > 1.2) Kit.push(e, Kit.toward(e.getLocation(), at), d - 0.8, 5, null); }
                    else Kit.push(e, Kit.toward(at, e.getLocation()), 3.4 - d + 0.2, 5, null);
                }
                Kit.later(5, () -> Kit.circleWall(at, 2.25, 2, Material.COBBLED_DEEPSLATE, 80));
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Après 0,75 s, un cercle de spectres forme un mur infranchissable pendant 4 s et enferme les ennemis à l'intérieur.";
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_yorick", "Brume endeuillée", Material.SOUL_LANTERN, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 7, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(7, 1.6);
        }
        private double pct(ChampionStats s) { return Kit.at(getLevel(), 0.06, 0.065, 0.07, 0.075, 0.08) + 0.03 * s.getFinalAP() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double pct = pct(s), min = Kit.at(getLevel(), 70, 105, 140, 175, 210) + s.getFinalAP();
            double cap = Kit.at(getLevel(), 50, 75, 100, 125, 150) + s.getFinalAP();
            double shred = Kit.at(getLevel(), 0.13, 0.16, 0.19, 0.22, 0.25), ms = Kit.at(getLevel(), 0.18, 0.21, 0.24, 0.27, 0.30);
            Kit.sound(c, Sound.ENTITY_WITHER_SHOOT, 0.7f, 0.7f);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Kit.shot(c, 7, 0.8, 18, true, Material.CYAN_STAINED_GLASS, e -> {
                    double hp = pct * Kit.maxHp(e);
                    Kit.magic(c, e, Kit.isChampion(e) ? hp : Kit.isMonster(e) ? Math.min(hp, cap) : Math.max(hp, min));
                    consumeTouch(c, e);
                    Kit.slow(e, 0.30, 30);
                    if (Kit.isMinion(e) || !Kit.alive(e)) return;
                    Kit.shredArmor(e, shred, 80);
                    curse(c, e, ms);
                }, null);
            });
        }
        /** Cible maudite 4 s : les goules bondissent sur elle et Yorick court plus vite dans sa direction. */
        private void curse(Player c, LivingEntity e, double ms) {
            awaken(c, c.getLocation());
            for (Summon w : Summon.of(c, WALKER)) {
                w.focus(e);
                if (w.location().distance(e.getLocation()) > 15) continue;
                Location to = e.getLocation().add(new Vector(Math.random() - 0.5, 0, Math.random() - 0.5).multiply(2));
                w.mob().teleport(Kit.free(to) ? to : e.getLocation());
                Kit.phys(c, e, walkerDamage(c, e));
            }
            Kit.repeat(0, 5, 16, i -> {
                if (!Kit.alive(c) || !Kit.alive(e) || !c.getWorld().equals(e.getWorld())) return;
                if (Kit.toward(c.getLocation(), e.getLocation()).dot(Kit.facing(c)) > 0.5) Kit.speed(c, ms, 5);
                if (i % 2 == 0) Kit.ring(e.getLocation(), 0.8, Material.CYAN_STAINED_GLASS, 10);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Brume : %.1f%% des PV max en dégâts magiques, ralentit de 30%% (1,5 s) et maudit 4 s (armure -%.0f%%) : les goules bondissent sur la cible.",
                    pct(s) * 100, Kit.at(getLevel(), 13, 16, 19, 22, 25));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_yorick", "Élégie des Îles", Material.WITHER_SKELETON_SKULL, AbilitySlot.R,
                    new double[]{160, 130, 100}, 6, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 75, 100) + 0.30 * s.getBonusAD(); }

        // Tant que la Vierge vit, le sort sert à lui désigner une cible (gratuit)
        @Override public boolean isOnCooldown(Player c) {
            if (maidenAlive()) { overrideCost(0); return false; }
            clearCostOverride();
            return super.isOnCooldown(c);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (maidenAlive()) {
                LivingEntity target = Kit.aimed(c, 20);
                if (target == null) { cancelCast(); Kit.msg(c, "Vise la cible de la Vierge", NamedTextColor.GRAY); return; }
                deferCooldown();
                for (Summon m : Summon.of(c, null)) m.focus(target);
                Kit.impact(target, Material.LIGHT_BLUE_STAINED_GLASS);
                return;
            }
            Location at = Kit.ground(c, 6);
            double dmg = dmg(s);
            int walkers = (int) Kit.at(getLevel(), 2, 3, 4);
            Kit.ring(at, 2.5, Material.LIGHT_BLUE_STAINED_GLASS, 40);
            Kit.sound(c, Sound.ENTITY_WITHER_AMBIENT, 0.8f, 1.4f);
            Kit.later(40, () -> {
                if (!Kit.alive(c) || Kit.champ(c) != Yorick.this) return;
                double res = Kit.byLevel(c, 30, 90);
                maiden = Summon.of(c, at, WitherSkeleton.class, MAIDEN)
                        .hp(Kit.byLevel(c, 1050, 3200) + 0.60 * s.getBonusHP()).resist(res, res)
                        .attack(dmg, 1.0, 6, DmgType.MAGICAL).ranged(Material.SOUL_LANTERN).aggro(10).speed(1.2).life(20 * 3600)
                        .onHit((pet, e) -> touched.put(e.getUniqueId(), System.currentTimeMillis() + 5000))
                        .onEnd(m -> { if (c.isOnline()) Kit.msg(c, "La Vierge de la Brume s'est évanouie", NamedTextColor.GRAY); })
                        .spawn();
                for (int i = 0; i < walkers; i++) {
                    double a = 2 * Math.PI * i / walkers;
                    Location l = at.clone().add(Math.cos(a) * 2.5, 0, Math.sin(a) * 2.5);
                    raise(c, Kit.free(l) ? l : at);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Invoque la Vierge (%.0f dégâts magiques par coup) et %.0f goules. Yorick inflige +%.1f%% des PV max aux cibles qu'elle touche. "
                    + "Relance : lui désigne une cible.", dmg(s), Kit.at(getLevel(), 2, 3, 4), Kit.at(getLevel(), 2, 2.5, 3));
        }
    }
}
