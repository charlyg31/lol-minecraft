package fr.lolmc.champion.impl.top;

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
import fr.lolmc.game.MinionManager;
import fr.lolmc.util.DamageUtil;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Sion, valeurs du wiki LoL. */
public final class Sion extends BaseChampion {

    // Passif Gloire posthume : réanimé, il perd ses PV de plus en plus vite
    private boolean undead = false, decaying = false;
    private int decayTicks = 0;
    private double asMult = 1;
    private Player killer;
    private BaseAbility[] living; // sorts normaux, rendus à la fin du passif

    public Sion() {
        super("sion", "Sion", ChampionRole.TOP,
                new ChampionStats(655, 68, 0, 36, 32, 0.679, 0, 345, 1.75, 9));
        getStats().setGrowthStats(95, 4, 4.2, 2.05, 0.013, 0.8);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 400, 52, 8, 0.6);
    }

    // ── Passif ──

    @Override public boolean preventDeath(Player c, Player by) {
        if (undead) return false;
        undead = true; decaying = false; decayTicks = 0; killer = by;
        getHPSystem().setCurrentHP(1);
        Kit.untargetable(c, 30);
        Kit.cleanse(c);
        Kit.stun(c, 30);
        living = getAbilities().clone();
        Surge surge = new Surge();
        for (int i = 1; i <= 4; i++) { setAbility(i, surge); refreshSlot(c, i); }
        getStats().addBonusLifeSteal(1);
        Kit.msg(c, "💀 Gloire posthume !", NamedTextColor.DARK_RED);
        Kit.sound(c, Sound.ENTITY_WITHER_SPAWN, 0.7f, 0.7f);
        Kit.later(30, () -> {
            if (!undead || !Kit.alive(c)) return;
            getHPSystem().setCurrentHP(getHPSystem().getMaxHP());
            decaying = true;
        });
        return true;
    }

    @Override public void onTick(Player c) {
        if (living == null && getAbility(2) instanceof W w) w.checkBroken(c);
        if (!decaying) return;
        // Vitesse d'attaque fixée à 1,75
        double as = getStats().getFinalAttackSpeed();
        if (Math.abs(as - 1.75) > 0.01) { getStats().multiplyAS(1.75 / as); asMult *= 1.75 / as; }
        double base = Kit.byLevel(c, 2, 19), hp = getHPSystem().getCurrentHP();
        double loss = base * (1 + 0.70 * decayTicks++);
        if (loss < hp && decayTicks < 240) { getHPSystem().setCurrentHP(hp - loss); return; }
        getHPSystem().setCurrentHP(1);
        getStats().clearShields();
        DamageUtil.damage(killer != null && killer.isOnline() ? killer : null, c, 50, false, DamageUtil.Type.TRUE);
    }

    @Override public void onDeath(Player c, Player by) {
        if (!undead) return;
        undead = decaying = false;
        killer = null;
        getStats().multiplyAS(1 / asMult);
        asMult = 1;
        getStats().addBonusLifeSteal(-1);
        for (int i = 1; i <= 4; i++) { setAbility(i, living[i]); refreshSlot(c, i); }
        living = null;
    }

    // ── Feu intérieur : PV permanents ──

    private void gainHP(Player c, double hp) { if (Kit.rank(c, 2) > 0) getStats().addBonusHP(hp); }
    @Override public void onUnitKill(Player c, LivingEntity v) {
        String type = MinionManager.getMinionTypeTag(v);
        boolean large = "cannon".equals(type) || "super".equals(type) || Kit.isMonster(v) && Kit.maxHp(v) >= 1000;
        gainHP(c, large ? 15 : 4);
    }
    @Override public void onTakedown(Player c, Player victim, boolean kill) { gainHP(c, 15); }

    class AA extends BasicAttackAbility {
        AA() { super("sion", Material.NETHERITE_AXE, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!decaying) return;
            double bonus = 0.10 * Kit.maxHp(t);
            Kit.phys(c, t, Kit.isChampion(t) ? bonus : Math.min(75, bonus));
        }
    }

    /** Ruée mortelle : remplace tous les sorts pendant Gloire posthume. */
    class Surge extends BaseAbility {
        Surge() {
            super("q2_sion", "Ruée mortelle", Material.WITHER_SKELETON_SKULL, AbilitySlot.Q,
                    new double[]{100}, 0, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.speedDecaying(c, 0.67, 48);
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return "Gloire posthume : +67% de vitesse de déplacement, qui décroît sur 2,4 s.";
        }
    }

    class Q extends BaseAbility {
        private BukkitTask charge;
        private long start;
        private Location from;
        private Vector dir;
        Q() {
            super("q_sion", "Fracas meurtrier", Material.NETHERITE_AXE, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 8.5, 0, DamageType.PHYSICAL);
            resourceCost = 45;
            previewLine(8.5, 3.4);
        }
        private double min(ChampionStats s) {
            return Kit.at(getLevel(), 30, 45, 60, 75, 90) + Kit.at(getLevel(), 0.4, 0.5, 0.6, 0.7, 0.8) * s.getFinalAD();
        }
        private double max(ChampionStats s) {
            return Kit.at(getLevel(), 90, 155, 220, 285, 350) + Kit.at(getLevel(), 1.2, 1.5, 1.8, 2.1, 2.4) * s.getFinalAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (charge != null) { charge.cancel(); release(c, s); return; }
            start = System.currentTimeMillis();
            from = c.getLocation().clone();
            dir = Kit.facing(c);
            overrideCost(0);
            charge = Kit.channel(c, 40, 5, true, i -> {
                Kit.disarm(c, 6);
                Kit.beam(from.clone().add(0, 0.3, 0), dir, 5 + 3.5 * charged(), Material.RED_STAINED_GLASS, 6);
                Kit.msg(c, String.format("🪓 Charge : %.0f%%", charged() * 100), NamedTextColor.RED);
            }, done -> {
                if (done) { release(c, s); return; }
                end(c, s);
                reduceCooldown(c, getRemainingCooldown(c) - 2); // interrompu : 2 s
            });
        }
        private double charged() { return Math.min(1, (System.currentTimeMillis() - start) / 2000.0); }
        private void end(Player c, ChampionStats s) { charge = null; clearCostOverride(); triggerCooldown(c, s); }
        private void release(Player c, ChampionStats s) {
            double f = charged(), length = 5 + 3.5 * f, dmg = min(s) + (max(s) - min(s)) * f;
            end(c, s);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.7f);
            Kit.burst(from.clone().add(dir.clone().multiply(length * 0.6)), Material.RED_STAINED_GLASS, 2.5);
            for (LivingEntity e : Kit.inLine(c, from, dir, length, 2.3)) {
                // Cône de 16° dont la pointe est 8 blocs derrière Sion
                Vector to = e.getLocation().toVector().subtract(from.toVector()).setY(0);
                double along = to.dot(dir);
                if (to.subtract(dir.clone().multiply(along)).length() > (8 + along) * 0.1405 + 0.5) continue;
                Kit.phys(c, e, dmg * (Kit.isMinion(e) ? 0.60 : Kit.isMonster(e) ? 1.25 : 1));
                if (f < 0.5) { Kit.slow(e, 0.50, 5); continue; }
                double k = (f - 0.5) * 2;
                Kit.knockup(e, (int) (10 + 10 * k));
                Kit.stun(e, (int) (25 + 20 * k));
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge jusqu'à 2 s (relance pour frapper) : %.0f à %.0f dégâts physiques. "
                    + "Après 1 s de charge, projette et étourdit de 1,25 à 2,25 s ; sinon ralentit.", min(s), max(s));
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private long start;
        W() {
            super("w_sion", "Feu intérieur", Material.MAGMA_BLOCK, AbilitySlot.W,
                    new double[]{15, 14, 13, 12, 11}, 0, 5.25, DamageType.MAGICAL);
            resourceCosts = new double[]{75, 80, 85, 90, 95};
        }
        private double shield(ChampionStats s) {
            return Kit.at(getLevel(), 60, 75, 90, 105, 120) + 0.40 * s.getFinalAP()
                    + Kit.at(getLevel(), 0.08, 0.10, 0.12, 0.14, 0.16) * getHPSystem().getMaxHP();
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 65, 90, 115, 140) + 0.40 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (recast.active()) {
                if (System.currentTimeMillis() - start < 3000) {
                    consumeDeferred(); cancelCast();
                    Kit.msg(c, "Explosion possible après 3 s", NamedTextColor.GRAY);
                    return;
                }
                recast.close();
                explode(c, s);
                return;
            }
            start = System.currentTimeMillis();
            overrideCost(0);
            Kit.shield(c, c, shield(s), 120);
            Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 0.7f);
            recast.open(119, () -> explode(c, s));
        }
        private void end(Player c, ChampionStats s) { // la recharge compte depuis le premier lancer
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - start) / 1000.0);
        }
        /** Bouclier brisé : pas d'explosion. */
        void checkBroken(Player c) {
            if (!recast.active() || getStats().getShield() > 0) return;
            recast.close();
            end(c, getStats());
        }
        private void explode(Player c, ChampionStats s) {
            boolean intact = s.getShield() > 0;
            end(c, s);
            if (!intact || !Kit.alive(c)) return;
            Kit.burst(c.getLocation(), Material.ORANGE_STAINED_GLASS, 5.25);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 5.25)) {
                double d = dmg(s) + 0.14 * Kit.maxHp(e);
                Kit.magic(c, e, Kit.isChampion(e) ? d : Math.min(400, d));
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : +4 PV max par ennemi tué (+15 : champion, gros sbire ou monstre). Actif : bouclier de %.0f (6 s) ; "
                    + "s'il tient, relance après 3 s : %.0f dégâts magiques + 14%% des PV max.", shield(s), dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_sion", "Cri du tueur", Material.GOAT_HORN, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 8, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{35, 40, 45, 50, 55};
            previewLine(8, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 100, 135, 170, 205) + 0.55 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.40, 0.45, 0.50, 0.55, 0.60);
            Vector dir = Kit.facing(c);
            Location from = c.getLocation().clone();
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 1f);
            Kit.shot(c, 8, 0.8, 18, false, Material.REDSTONE_BLOCK, e -> {
                roar(c, e, dmg, slow);
                if (Kit.isChampion(e) || Kit.isEpic(e) || !Kit.alive(e)) return;
                // Un sbire ou un monstre est projeté et devient lui-même le projectile
                Kit.stun(e, 15);
                Location at = e.getLocation().clone();
                double dist = Math.max(1, 13.5 - Kit.flatDistance(from, at));
                Kit.push(e, dir, dist, 18, blocked -> {
                    double done = Kit.flatDistance(at, e.getLocation());
                    for (LivingEntity o : Kit.inLine(c, at, dir, done, 0.8)) if (!o.equals(e)) roar(c, o, dmg, slow);
                });
            }, null);
        }
        private void roar(Player c, LivingEntity e, double dmg, double slow) {
            Kit.magic(c, e, dmg);
            Kit.slow(e, slow, 50);
            Kit.shredArmor(e, 0.25, 80);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Onde : %.0f dégâts magiques, ralentit de %.0f%% (2,5 s) et retire 25%% d'armure (4 s). "
                            + "Un sbire touché est projeté sur les ennemis derrière lui.",
                    dmg(s), Kit.at(getLevel(), 40, 45, 50, 55, 60));
        }
    }

    class R extends BaseAbility {
        private BukkitTask run;
        private long start;
        private Vector dir;
        R() {
            super("r_sion", "Assaut inarrêtable", Material.RAVAGER_SPAWN_EGG, AbilitySlot.R,
                    new double[]{140, 100, 60}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double charged() { return Math.min(1, (System.currentTimeMillis() - start) / 8000.0); }
        private double dmg(ChampionStats s, double f) {
            return Kit.at(getLevel(), 150, 300, 450) * (1 + 2 * f) + (0.40 + 0.80 * f) * s.getBonusAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (run != null) { if (!run.isCancelled()) leap(c, s); return; }
            start = System.currentTimeMillis();
            dir = Kit.facing(c);
            overrideCost(0);
            Map<UUID, Long> trampled = new HashMap<>();
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1.5f, 0.6f);
            run = Kit.repeat(0, 1, 160, i -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c) || undead) { stop(c, s); return; }
                Kit.ccImmune(c, 2); // insensible aux contrôles pendant la charge
                if (i % 5 == 0) Kit.disarm(c, 6);
                if (i % 20 == 0) Kit.sound(c, Sound.ENTITY_RAVAGER_STEP, 1f, 0.7f);
                // Il tourne lentement vers le regard
                dir = Kit.flat(dir.clone().add(Kit.facing(c).multiply(0.06)));
                double speed = Math.min(9.5, s.getFinalMovementSpeed() / 100 + 0.2 * i);
                Location next = c.getLocation().add(dir.clone().multiply(speed / 20));
                if (!Kit.free(next)) {
                    next.add(0, 1, 0);
                    if (!Kit.free(next)) { slam(c, s); Kit.stun(c, 10); return; }
                } else if (Kit.free(next.clone().subtract(0, 0.4, 0))) next.subtract(0, 0.4, 0);
                c.teleport(next);
                long now = System.currentTimeMillis();
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 1.6)) {
                    if (Kit.isChampion(e)) { slam(c, s); return; }
                    if (trampled.getOrDefault(e.getUniqueId(), 0L) > now) continue;
                    trampled.put(e.getUniqueId(), now + 1000);
                    Kit.phys(c, e, dmg(s, charged()));
                }
                if (i == 159) slam(c, s);
            });
        }
        private void stop(Player c, ChampionStats s) {
            if (run != null) run.cancel();
            run = null;
            clearCostOverride();
            triggerCooldown(c, s);
        }
        private void leap(Player c, ChampionStats s) {
            run.cancel();
            Kit.dash(c, c.getLocation().add(dir.clone().multiply(3)), 5.5, () -> { if (run != null) slam(c, s); });
            Kit.later(16, () -> { if (run != null && run.isCancelled()) stop(c, s); }); // mort pendant le bond
        }
        private void slam(Player c, ChampionStats s) {
            double f = charged(), dmg = dmg(s, f), slow = Kit.at(getLevel(), 0.40, 0.45, 0.50);
            stop(c, s);
            Location at = c.getLocation().clone();
            Kit.burst(at, Material.RED_STAINED_GLASS, 5);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.6f);
            for (LivingEntity e : Kit.enemies(c, at, 6)) {
                Kit.slow(e, slow, 60);
                if (Kit.flatDistance(e.getLocation(), at) > 3.5) continue;
                Kit.phys(c, e, dmg);
                Kit.pull(e, at, 2, 5);
                Kit.stun(e, (int) (5 + 30 * f));
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge insensible aux contrôles (8 s max), dirigée au regard, jusqu'au premier champion ou mur : "
                    + "%.0f à %.0f dégâts physiques, étourdit de 0,25 à 1,75 s et ralentit. Relance pour bondir.", dmg(s, 0), dmg(s, 1));
        }
    }
}
