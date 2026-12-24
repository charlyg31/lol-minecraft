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
import java.util.List;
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

    private static final Material MIST = Material.CYAN_STAINED_GLASS, DARK = Material.BLACK_STAINED_GLASS;
    /** Spectre : capuche, yeux et traîne de brume. */
    private static final List<Part> GHOST = List.of(
            new Part(MIST, 0, 1.6, 0, 0.6, 0.6, 0.6), new Part(DARK, 0, 1.55, 0.2, 0.42, 0.42, 0.3), new Part(Material.SEA_LANTERN, 0.12, 1.62, 0.36, 0.1, 0.08, 0.04),
            new Part(Material.SEA_LANTERN, -0.12, 1.62, 0.36, 0.1, 0.08, 0.04), new Part(MIST, 0, 0.95, -0.1, 0.8, 0.8, 0.45), new Part(MIST, 0, 0.4, -0.35, 0.5, 0.5, 0.7, 0.4),
            new Part(MIST, 0.55, 1.0, 0.3, 0.16, 0.16, 0.8), new Part(MIST, -0.55, 1.0, 0.3, 0.16, 0.16, 0.8));
    /** Gueule de brume (Gueule spectrale), ouverte vers l'avant. */
    private static final List<Part> MAW = List.of(
            new Part(MIST, 0, 0.3, 0, 1.0, 0.3, 1.1, -0.3), new Part(MIST, 0, -0.3, 0, 0.9, 0.25, 1.0, 0.3), new Part(DARK, 0, 0, -0.3, 0.8, 0.5, 0.6),
            new Part(Material.BONE_BLOCK, 0.3, 0.2, 0.5, 0.12, 0.3, 0.12), new Part(Material.BONE_BLOCK, -0.3, 0.2, 0.5, 0.12, 0.3, 0.12), new Part(Material.BONE_BLOCK, 0, -0.15, 0.5, 0.12, 0.3, 0.12),
            new Part(Material.SEA_LANTERN, 0.3, 0.52, 0.1, 0.16, 0.1, 0.16), new Part(Material.SEA_LANTERN, -0.3, 0.52, 0.1, 0.16, 0.1, 0.16), new Part(MIST, 0, 0, -1.0, 0.5, 0.4, 1.0));
    /** Lame du roi déchu, pointe en bas à y = 0. */
    private static final List<Part> BLADE = List.of(
            new Part(Material.DARK_PRISMARINE, 0, 0.35, 0, 0.35, 0.7, 0.14), new Part(Material.DARK_PRISMARINE, 0, 2.1, 0, 0.7, 2.9, 0.18), new Part(Material.SEA_LANTERN, 0, 2.1, 0, 0.16, 2.6, 0.24),
            new Part(Material.BLACK_CONCRETE, 0, 3.65, 0, 2.2, 0.3, 0.35), new Part(Material.BLACK_CONCRETE, 1.05, 3.4, 0, 0.25, 0.6, 0.3), new Part(Material.BLACK_CONCRETE, -1.05, 3.4, 0, 0.25, 0.6, 0.3),
            new Part(Material.BLACK_CONCRETE, 0, 4.4, 0, 0.22, 1.2, 0.22), new Part(MIST, 0, 2.1, 0, 1.2, 3.4, 0.5));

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
    /** Modèle qui vole comme un projectile, à la même vitesse ; à retirer quand le projectile s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double range, double speed, double scale, double spin, List<Part> parts) {
        Vector d = dir.clone().normalize();
        Location start = from.clone().setDirection(d);
        int ticks = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(start, start.getYaw(), scale, ticks + 2, parts);
        m.pose(start.getYaw(), start.getPitch(), scale, 1);
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            m.move(start.clone().add(d.clone().multiply(Math.min(range, speed / 20 * (i + 1)))));
            if (spin != 0) m.pose(start.getYaw() + spin * (i + 1), start.getPitch(), scale, 1);
        });
        return m;
    }
    /** Bande au sol de la longueur et de la largeur exactes du sort, pendant {@code ticks}. */
    private static void strip(Location from, Vector dir, double length, double width, Material fill, Material edge, int ticks) {
        double yaw = from.clone().setDirection(dir).getYaw(), w = width / 2;
        Fx.Model m = Fx.model(from, yaw, 0.05, ticks, List.of(
                new Part(fill, 0, 0.06, length / 2, width, 0.03, length),
                new Part(edge, w, 0.1, length / 2, 0.1, 0.1, length), new Part(edge, -w, 0.1, length / 2, 0.1, 0.1, length)));
        Kit.later(1, () -> m.pose(yaw, 0, 1, 4));
    }

    // ── Possession ──

    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (hurt.getOrDefault(victim.getUniqueId(), 0L) < System.currentTimeMillis() || !Kit.hasChampion(victim)) return;
        String id = Kit.champ(victim).getId();
        double hp = Kit.maxHp(victim);
        Location at = victim.getLocation();
        Fx.Model soul = Fx.model(at, at.getYaw(), 1, 166, GHOST);
        Kit.msg(self, "👻 Spectre : approche-toi et accroupis-toi pour le posséder", NamedTextColor.AQUA);
        boolean[] done = {false};
        Kit.repeat(0, 5, 33, i -> {
            if (done[0]) return;
            if (i == 32 || !self.isOnline() || !self.getWorld().equals(at.getWorld())) { done[0] = true; soul.remove(); return; }
            soul.move(at.clone().add(0, 0.25 + 0.2 * Math.sin(i * 0.8), 0)); // flotte sur place
            if (i % 4 == 0) Kit.ring(at, 1, MIST, 22);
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
        Fx.tornado(at, 1.3, 2.6, MIST, 20);
        Fx.rise(self, MIST, 8);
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
            Fx.explode(self.getLocation(), 1.8, MIST, Material.DARK_PRISMARINE);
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
            Fx.cut(t, MIST, 2);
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
            Vector dir = Kit.facing(c); // direction fixée au lancer, comme l'annonce au sol
            Kit.slow(c, 0.99, windup);
            strip(c.getLocation(), dir, 6, 1.25, Material.GRAY_STAINED_GLASS, MIST, windup + 3);
            Kit.later(windup, () -> {
                if (!Kit.alive(c)) return;
                for (var e : Kit.inLine(c, c.getLocation(), dir, 6, 0.625)) { Kit.phys(c, e, dmg); markQ(e); }
                Fx.thrust(c.getLocation().add(0, 1, 0), dir, 6, 1.25, MIST);
                Fx.thrust(c.getLocation().add(0, 1.1, 0), dir, 6, 0.45, Material.DARK_PRISMARINE);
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
        private Fx.Model charging; // gueule qui grossit pendant la charge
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
            charging = Fx.model(c.getLocation(), c.getLocation().getYaw(), 0.3, 64, MAW);
            Fx.Model maw = charging;
            Kit.repeat(0, 1, 60, i -> {
                if (!maw.alive()) return;
                if (!Kit.alive(c) || Stealth.is(c)) { maw.remove(); return; }
                Location l = c.getLocation();
                maw.move(l.clone().add(Kit.facing(c).multiply(0.9)).add(0, 1.1, 0));
                if (i % 2 == 0) maw.pose(l.getYaw(), 0, 0.3 + 0.5 * Math.min(1, i / 20.0), 2);
            });
            recast.open(60, () -> { // charge jamais relâchée : recharge complète
                charging.remove();
                triggerCooldown(c, s); refreshSlot(c, 2);
            });
            Kit.repeat(2, 2, 29, i -> { // un étourdissement ou la mort interrompt la charge
                if (!recast.active() || run != chargedFrom) return;
                if (!Kit.alive(c) || !LolPlugin.getInstance().getCCManager().canCastAbility(c.getUniqueId())) {
                    recast.close(); interrupted(c, s);
                    return;
                }
                Kit.slow(c, 0.10, 3); // seulement tant que la charge dure
                if (i == 9) Fx.wave(c.getLocation(), 1.3, MIST, 8); // charge pleine
            });
            Kit.msg(c, "Relance pour bondir (charge complète en 1 s)", NamedTextColor.AQUA);
        }
        private void interrupted(Player c, ChampionStats s) {
            charging.remove();
            triggerCooldown(c, s);
            reduceCooldown(c, Math.max(0, getRemainingCooldown(c) - 3));
            refreshSlot(c, 2);
        }
        private void release(Player c, ChampionStats s) {
            double charge = Math.min(1, (System.currentTimeMillis() - chargedFrom) / 1000.0), dmg = dmg(s);
            Vector dir = c.getEyeLocation().getDirection();
            double range = 5 + 4 * charge, speed = 10 + 3 * charge;
            charging.remove();
            Fx.trail(c, MIST, 6);
            Fx.Model maw = fly(c.getEyeLocation(), dir, range, speed, 1, 0, MAW);
            Kit.dashForward(c, 3, 13, null);
            Kit.shotFrom(c, c.getEyeLocation(), dir, range, 0.6, speed, false, null, null, e -> {
                Kit.magic(c, e, dmg);
                Kit.stun(e, (int) Math.round(5 + 20 * charge));
                Fx.sphere(e.getLocation().add(0, 1, 0), 1, MIST, (int) Math.round(5 + 20 * charge) + 4);
                markQ(e);
            }, (hits, at) -> maw.remove());
            Kit.sound(c, Sound.ENTITY_VEX_CHARGE, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge puis relance : bond et brume qui inflige %.0f dégâts magiques et étourdit le premier ennemi de 0,25 à 1,25 s selon la charge (3 s au plus ; interrompue, recharge de 3 s).", dmg(s));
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
            // Le spectre file devant et la brume s'étale derrière lui, sur toute la zone
            fly(from.clone().add(0, 0.2, 0), dir, 7.75, 16, 1.4, 0, GHOST);
            for (int k = 0; k < 3; k++) {
                Location at = from.clone().add(dir.clone().multiply(1.5 + 2.4 * k));
                int late = 1 + 3 * k;
                Kit.later(late, () -> { Fx.disc(at, 2.5, Material.GRAY_STAINED_GLASS, 160 - late); Kit.ring(at, 2.5, MIST, 160 - late); });
            }
            Kit.repeat(0, 5, 33, i -> {
                if (!c.isOnline() || !c.getWorld().equals(from.getWorld())) return;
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
        private static Vector dir(double deg) { return new Vector(Math.cos(Math.toRadians(deg)), 0, Math.sin(Math.toRadians(deg))); }
        private double area(ChampionStats s) { return 1.20 * s.getFinalAD() * (1 + 0.70 * Math.min(1, s.getFinalCritChance())); }
        private double missing(ChampionStats s) { return Kit.at(getLevel(), 0.12, 0.16, 0.20) + 0.05 * s.getBonusAD() / 100; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location to = Kit.ground(c, 5);
            double area = area(s), missing = missing(s);
            if (free) endPossession(c);
            Kit.slow(c, 0.99, 10);
            Kit.ring(to, 3, MIST, 10);
            Fx.disc(to, 3, DARK, 10);
            // La lame géante tombe du ciel et se plante à l'instant de l'impact
            double yaw = c.getLocation().getYaw();
            Fx.Model blade = Fx.model(to.clone().add(0, 9, 0), yaw, 1.2, 30, BLADE);
            Kit.repeat(1, 1, 10, i -> blade.move(to.clone().add(0, Math.max(-0.4, 9 - 0.094 * (i + 1) * (i + 1)), 0)));
            Kit.later(24, () -> blade.pose(yaw, 0, 0.05, 4));
            Kit.later(10, () -> {
                if (!Kit.alive(c)) { blade.remove(); return; }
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
                Fx.wave(to, 3, MIST, 9);
                Fx.scatter(to, 3, Material.DARK_PRISMARINE, 10);
                for (int k = 0; k < 4; k++) Fx.crack(to, dir(k * 90 + 45), 3, MIST, 12);
                if (weakest != null) Fx.cut(weakest, Material.RED_STAINED_GLASS, 3); // le cœur brisé
                Kit.sound(c, Sound.ENTITY_WITHER_BREAK_BLOCK, 0.7f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se téléporte au point visé : %.0f dégâts physiques et repousse les ennemis. Le champion le plus affaibli subit en plus %.0f%% de ses PV manquants et est ralenti de 99%%.", area(s), 100 * missing(s));
        }
    }
}
