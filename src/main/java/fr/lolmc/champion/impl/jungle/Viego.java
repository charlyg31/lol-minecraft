package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Viego, valeurs du wiki LoL. */
public final class Viego extends BaseChampion {

    private static final double RANGE = 3.3;

    private final Map<UUID, Long> hurt = new HashMap<>();    // champions blessés (3 s) : spectre à leur mort
    private final Map<UUID, Long> qMarks = new HashMap<>();  // cible touchée par un sort : l'attaque suivante frappe deux fois
    // Passif Assujettissement : sorts du champion possédé
    private BaseChampion host;
    private final BaseAbility[] own = new BaseAbility[5];
    private long hostUntil = 0;
    // Brume du Chemin tourmenté
    private double mistAS = 0;
    private long lastAction = 0;

    public Viego() {
        super("viego", "Viego", ChampionRole.JUNGLE,
                new ChampionStats(630, 57, 0, 34, 32, 0.658, 0, 345, 2, 7));
        getStats().setGrowthStats(109, 4, 4.6, 2.05, 0.0275, 0.7);
        setLolAttackRange(200);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R(false));
        initSystems(7, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
    }

    // ── Possession ──

    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (hurt.getOrDefault(victim.getUniqueId(), 0L) < System.currentTimeMillis() || !Kit.hasChampion(victim)) return;
        String id = Kit.champ(victim).getId();
        double hp = Kit.maxHp(victim);
        Location at = victim.getLocation();
        var soul = Kit.display(at, Material.SOUL_LANTERN, 0.8f, 0.8f);
        Kit.msg(self, "👻 Spectre : approche-toi et accroupis-toi pour le posséder", NamedTextColor.AQUA);
        boolean[] done = {false};
        Kit.repeat(0, 5, 33, i -> {
            if (done[0]) return;
            if (i == 32 || !self.isOnline() || !self.getWorld().equals(at.getWorld())) { done[0] = true; soul.remove(); return; }
            if (i % 4 == 0) Kit.ring(at, 1, Material.CYAN_STAINED_GLASS, 22);
            if (!Kit.alive(self) || !self.isSneaking() || self.getLocation().distance(at) > RANGE || Kit.immobilized(self)) return;
            done[0] = true; soul.remove();
            possess(self, id, hp, at);
        });
    }

    private void possess(Player self, String id, double victimHp, Location at) {
        endPossession(self);
        BaseChampion inst = LolPlugin.getInstance().getChampionManager().newInstance(id);
        if (inst == null) return;
        ChampionStats s = getStats(), hs = inst.getStats();
        Kit.untargetable(self, 20);
        Kit.stun(self, 20);
        Kit.blinkTo(self, at);
        Kit.heal(self, self, victimHp * (0.02 + 0.025 * s.getBonusAD() / 100 + 0.02 * s.getFinalAP() / 100 + 0.05 * s.getBonusAttackSpeedRatio()));
        Kit.sound(self, Sound.ENTITY_WITHER_AMBIENT, 0.8f, 1.4f);
        // L'instance possédée reprend le niveau, les rangs et les bonus de Viego
        inst.getLevelSystem().setLevel(getLevelSystem().getLevel());
        inst.onLevelChanged(getLevelSystem().getLevel());
        for (int slot = 1; slot <= 4; slot++)
            for (int r = 0; r < getLevelSystem().getAbilityRank(slot); r++) inst.getLevelSystem().levelUpAbility(slot);
        inst.onAbilityRanksChanged();
        hs.addBonusAD(s.getBonusAD()); hs.addBonusAP(s.getBonusAP());
        hs.addBonusAbilityHaste(s.getFinalAbilityHaste()); hs.addBonusCritChance(s.getFinalCritChance());
        Kit.later(20, () -> {
            if (!Kit.alive(self)) return;
            host = inst;
            hostUntil = System.currentTimeMillis() + 10_000;
            System.arraycopy(abilities, 0, own, 0, 5);
            R free = new R(true);
            free.triggerCooldown(self);
            setAbility(4, free);
            setAutoAttackRange(inst.getAutoAttackRange());
            syncHost(self);
            for (int i = 1; i <= 4; i++) refreshSlot(self, i);
            Kit.msg(self, "👻 Tu possèdes " + inst.getDisplayName() + " (10 s)", NamedTextColor.AQUA);
        });
    }

    /** Suit les échanges de sorts du champion possédé (transformations). */
    private void syncHost(Player self) {
        for (int i = 1; i <= 3; i++) {
            BaseAbility a = host.getAbility(i);
            if (a == null || a == abilities[i]) continue;
            a.setLevel(getLevelSystem().getAbilityRank(i));
            setAbility(i, a);
            refreshSlot(self, i);
        }
        setAutoAttackRange(host.getAutoAttackRange());
    }

    private void endPossession(Player self) {
        if (host == null) return;
        host = null;
        for (int i = 0; i < 5; i++) {
            own[i].setLevel(getLevelSystem().getAbilityRank(i));
            setAbility(i, own[i]);
        }
        setAutoAttackRange(RANGE);
        for (int i = 1; i <= 4; i++) refreshSlot(self, i);
    }

    /** Certains sorts exigent leur propre champion : la possession s'arrête alors proprement. */
    private void guarded(Player self, Runnable r) {
        try { r.run(); } catch (ClassCastException e) {
            endPossession(self);
            Kit.msg(self, "Ce spectre refuse d'obéir", NamedTextColor.GRAY);
        }
    }

    private double hostValue(java.util.function.DoubleSupplier v) {
        if (host == null) return 1;
        try { return v.getAsDouble(); } catch (ClassCastException e) { return 1; }
    }

    @Override public void tryUseAbility(Player c, int slot, Player target) {
        if (host == null) super.tryUseAbility(c, slot, target);
        else guarded(c, () -> super.tryUseAbility(c, slot, target));
    }

    @Override public void onTick(Player self) {
        if (host == null) return;
        if (System.currentTimeMillis() >= hostUntil) { endPossession(self); return; }
        syncHost(self);
        if (!Kit.enemyChampions(self, self.getLocation(), 12).isEmpty()) Kit.speed(self, 0.10, 5);
    }
    @Override public void onAbilityCast(Player self, int slot) {
        lastAction = System.currentTimeMillis();
        if (host != null && slot != 4) guarded(self, () -> { host.onAbilityCast(self, slot); if (host != null) syncHost(self); });
    }
    @Override public double outgoingMultiplier(Player self, LivingEntity t, DamageUtil.Type type, boolean ability) {
        return hostValue(() -> host.outgoingMultiplier(self, t, type, ability));
    }
    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        return hostValue(() -> host.incomingMultiplier(self, attacker, type, ability));
    }
    @Override public void onDamageDealt(Player self, LivingEntity t, double dealt, boolean ability) {
        lastAction = System.currentTimeMillis();
        if (Kit.isChampion(t)) hurt.put(t.getUniqueId(), System.currentTimeMillis() + 3000);
        if (host != null) guarded(self, () -> host.onDamageDealt(self, t, dealt, ability));
    }
    @Override public void onDeath(Player self, Player killer) { endPossession(self); setMistAS(0); }

    private void setMistAS(double v) {
        if (v != mistAS) { getStats().addBonusAttackSpeed(v - mistAS); mistAS = v; }
    }
    private void markQ(LivingEntity t) { qMarks.put(t.getUniqueId(), System.currentTimeMillis() + 4000); }

    // ── Sorts ──

    class AA extends BasicAttackAbility {
        AA() { super("viego", Material.NETHERITE_SWORD, RANGE, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (host != null) {
                if (host.getAbility(0) instanceof BasicAttackAbility baa) guarded(c, () -> baa.applyOnHit(c, s, t, dmg));
                return;
            }
            int r = getLevelSystem().getAbilityRank(1);
            if (r <= 0) return;
            double bonus = Math.max(Kit.at(r, 10, 15, 20, 25, 30), Kit.at(r, 0.02, 0.03, 0.04, 0.05, 0.06) * Kit.hp(t));
            Kit.phys(c, t, Kit.isMonster(t) ? Math.min(80, bonus) : bonus);
            Long until = qMarks.remove(t.getUniqueId());
            if (until == null || until < System.currentTimeMillis() || !Kit.alive(t)) return;
            double before = Kit.hp(t), heal = Kit.isMinion(t) ? 1.0 : Kit.isMonster(t) ? 1.25 : 1.5;
            Kit.phys(c, t, 0.20 * s.getFinalAD() + 0.15 * s.getFinalAP()); // seconde frappe
            Kit.heal(c, c, heal * Math.max(0, before - Kit.hp(t)));
            Kit.impact(t, Material.CYAN_STAINED_GLASS);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_viego", "Lame du roi déchu", Material.DIAMOND_SWORD, AbilitySlot.Q,
                    new double[]{5, 4.5, 4, 3.5, 3}, 6, 0, DamageType.PHYSICAL);
            previewLine(6, 1.25);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 25, 40, 55, 70, 85) + 0.70 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int windup = (int) Math.max(3, Math.round(7 / (1 + s.getBonusAttackSpeedRatio())));
            Kit.later(windup, () -> {
                if (!Kit.alive(c)) return;
                Vector dir = Kit.facing(c);
                for (var e : Kit.inLine(c, c.getLocation(), dir, 6, 0.625)) { Kit.phys(c, e, dmg); markQ(e); }
                Kit.beam(c.getLocation().add(0, 1, 0), dir, 6, Material.CYAN_STAINED_GLASS, 5);
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 0.8f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : les attaques infligent %.0f%% des PV actuels, et frappent deux fois (avec soin) une cible touchée par un sort. Actif : estoc de %.0f dégâts physiques en ligne.",
                    Kit.at(getLevel(), 2, 3, 4, 5, 6), dmg(s));
        }
    }

    class W extends BaseAbility {
        private final Recast recast = new Recast();
        private long chargedFrom;
        W() {
            super("w_viego", "Gueule spectrale", Material.SOUL_TORCH, AbilitySlot.W,
                    new double[]{8, 8, 8, 8, 8}, 9, 0, DamageType.MAGICAL);
            previewLine(9, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 135, 190, 245, 300) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) { recast.close(); release(c, s); return; }
            chargedFrom = System.currentTimeMillis();
            long run = chargedFrom;
            deferCooldown();
            Kit.slow(c, 0.10, 60);
            recast.open(60, () -> interrupted(c, s));
            Kit.repeat(2, 2, 29, i -> { // un étourdissement ou la mort interrompt la charge
                if (!recast.active() || run != chargedFrom) return;
                if (!Kit.alive(c) || !LolPlugin.getInstance().getCCManager().canCastAbility(c.getUniqueId())) {
                    recast.close(); interrupted(c, s);
                } else if (i % 5 == 0) Kit.ring(c.getLocation(), 0.5 + Math.min(1, i / 10.0), Material.CYAN_STAINED_GLASS, 10);
            });
            Kit.msg(c, "Relance pour bondir (charge complète en 1 s)", NamedTextColor.AQUA);
        }
        private void interrupted(Player c, ChampionStats s) {
            triggerCooldown(c, s);
            reduceCooldown(c, Math.max(0, getRemainingCooldown(c) - 3));
            refreshSlot(c, 2);
        }
        private void release(Player c, ChampionStats s) {
            double charge = Math.min(1, (System.currentTimeMillis() - chargedFrom) / 1000.0), dmg = dmg(s);
            Vector dir = c.getEyeLocation().getDirection();
            Kit.dashForward(c, 3, 13, null);
            Kit.shotFrom(c, c.getEyeLocation(), dir, 5 + 4 * charge, 0.6, 13, false, Material.SOUL_LANTERN, null, e -> {
                Kit.magic(c, e, dmg);
                Kit.stun(e, (int) Math.round(5 + 20 * charge));
                markQ(e);
            }, null);
            Kit.sound(c, Sound.ENTITY_VEX_CHARGE, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge puis relance : bond et brume qui inflige %.0f dégâts magiques et étourdit le premier ennemi de 0,25 à 1,25 s selon la charge.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_viego", "Chemin tourmenté", Material.SCULK, AbilitySlot.E,
                    new double[]{14, 12, 10, 8, 6}, 7.75, 0, DamageType.MAGICAL);
            previewLine(7.75, 5);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location from = c.getLocation();
            Vector dir = Kit.facing(c);
            double as = Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50);
            double ms = Kit.at(getLevel(), 0.25, 0.275, 0.30, 0.325, 0.35) + 0.04 * s.getFinalAP() / 100;
            Kit.repeat(0, 5, 33, i -> {
                if (!c.isOnline() || !c.getWorld().equals(from.getWorld())) return;
                if (i % 4 == 0 && i < 32) for (double d = 1; d <= 7.75; d += 2.25)
                    Kit.ring(from.clone().add(dir.clone().multiply(d)), 2.5, Material.GRAY_STAINED_GLASS, 22);
                Vector to = c.getLocation().toVector().subtract(from.toVector()).setY(0);
                double along = to.dot(dir), side = to.subtract(dir.clone().multiply(along)).length();
                boolean in = i < 32 && Kit.alive(c) && along >= -1 && along <= 8.75 && side <= 2.5;
                setMistAS(in ? as : 0);
                if (!in || System.currentTimeMillis() - lastAction < 1000) return; // visible 1 s après une action
                Stealth.camouflage(c, 7, 5);
                Kit.speed(c, ms, 5);
            });
            Kit.sound(c, Sound.PARTICLE_SOUL_ESCAPE, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Brume de 8 s devant Viego : à l'intérieur, camouflage, +%.0f%% de vitesse et +%.0f%% de vitesse d'attaque.",
                    100 * Kit.at(getLevel(), 0.25, 0.275, 0.30, 0.325, 0.35) + 0.04 * s.getFinalAP(), 100 * Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50));
        }
    }

    class R extends BaseAbility {
        private final boolean free; // version offerte par la possession : la lancer y met fin
        R(boolean free) {
            super("r_viego", "Cœur brisé", Material.HEART_OF_THE_SEA, AbilitySlot.R,
                    free ? new double[]{1.5} : new double[]{120, 100, 80}, 5, 3, DamageType.PHYSICAL);
            this.free = free;
            previewCircle(5, 3);
        }
        private double area(ChampionStats s) { return 1.20 * s.getFinalAD() * (1 + 0.70 * Math.min(1, s.getFinalCritChance())); }
        private double missing(ChampionStats s) { return Kit.at(getLevel(), 0.12, 0.16, 0.20) + 0.05 * s.getBonusAD() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location to = Kit.ground(c, 5);
            double area = area(s), missing = missing(s);
            if (free) endPossession(c);
            Kit.ring(to, 3, Material.CYAN_STAINED_GLASS, 10);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                Kit.blinkTo(c, to);
                Player weakest = null;
                for (Player p : Kit.enemyChampions(c, to, 3))
                    if (Kit.alive(p) && (weakest == null || Kit.hpRatio(p) < Kit.hpRatio(weakest))) weakest = p;
                for (var e : Kit.enemies(c, to, 3)) {
                    boolean main = e.equals(weakest);
                    Kit.phys(c, e, area + (main ? missing * Kit.missingHp(e) : 0));
                    if (!Kit.alive(e)) continue;
                    if (main) Kit.slow(e, 0.99, 5);
                    else Kit.knockback(e, to, Math.max(1, 4 - Kit.flatDistance(e.getLocation(), to)), 10);
                    markQ(e);
                }
                Kit.burst(to, Material.CYAN_STAINED_GLASS, 3);
                Kit.sound(c, Sound.ENTITY_WITHER_BREAK_BLOCK, 0.7f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se téléporte au point visé : %.0f dégâts physiques et repousse les ennemis. Le champion le plus affaibli subit en plus %.0f%% de ses PV manquants et est ralenti de 99%%.", area(s), 100 * missing(s));
        }
    }
}
