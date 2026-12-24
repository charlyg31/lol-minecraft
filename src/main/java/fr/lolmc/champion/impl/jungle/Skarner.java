package fr.lolmc.champion.impl.jungle;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Stacks;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Skarner, valeurs du wiki LoL. */
public final class Skarner extends BaseChampion {

    private static final double ATTACK_RANGE = 2.8;

    // Passif Échos des vibrations : à 3 cumuls, la cible subit des dégâts selon ses PV max
    private final Stacks quake = new Stacks(3, 4000);
    private final Map<UUID, LivingEntity> quaking = new HashMap<>();
    private int tick = 0;

    public Skarner() {
        super("skarner", "Skarner", ChampionRole.JUNGLE,
                new ChampionStats(630, 63, 0, 33, 32, 0.625, 0, 335, 1.5, 7.5));
        getStats().setGrowthStats(110, 5, 4.5, 2.05, 0.02, 0.75);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.MANA, 320, 40, 7.2, 0.75);
    }

    /** Fait avancer un modèle au même pas que le projectile (à retirer à l'impact). */
    private static void fly(Fx.Model m, Location from, Vector dir, double scale, double range, double speed) {
        Vector d = dir.clone().normalize();
        Location look = from.clone().setDirection(d);
        m.pose(look.getYaw(), look.getPitch(), scale, 1);
        Kit.repeat(0, 1, (int) Math.ceil(range / speed * 20) + 1, i -> {
            if (m.alive()) m.move(from.clone().add(d.clone().multiply(Math.min(range, (i + 1) * speed / 20))));
        });
    }

    /** Rocher d'ixtal arraché au sol. */
    private static Fx.Model boulder(Location at, float yaw, double scale, int maxTicks) {
        Material rock = Material.DEEPSLATE, gem = Material.AMETHYST_BLOCK;
        return Fx.model(at, yaw, scale, maxTicks, List.of(new Fx.Part(rock, 0, 0, 0, 1.2, 1, 1.2), new Fx.Part(rock, 0, 0.1, 0, 1, 1.1, 1, 0.78),
                new Fx.Part(rock, 0.45, -0.2, 0.2, 0.7, 0.6, 0.8, 0.4), new Fx.Part(gem, -0.35, 0.55, 0.1, 0.3, 0.7, 0.3, 0.4),
                new Fx.Part(gem, 0.3, 0.6, -0.25, 0.25, 0.6, 0.25, -0.5), new Fx.Part(gem, 0, 0, 0.65, 0.4, 0.4, 0.35, 0.78)));
    }

    /** PV bonus, objets compris. */
    private double bonusHp() { return Math.max(0, getHPSystem().getMaxHP() - 630 - getStats().growthAt(110)); }

    private void addQuake(LivingEntity t) {
        if (!Kit.alive(t)) return;
        quake.add(t);
        quaking.put(t.getUniqueId(), t);
    }

    @Override public void onTick(Player self) {
        if (++tick % 2 != 0) return; // toutes les 0,5 s
        double pct = Kit.byLevel(self, 0.05, 0.09) / 8;
        for (LivingEntity e : new ArrayList<>(quaking.values())) {
            int n = quake.get(e);
            if (n == 0 || !Kit.alive(e)) { quaking.remove(e.getUniqueId()); continue; }
            if (n < 3 || !Kit.isEnemy(self, e)) continue;
            double dmg = pct * Kit.maxHp(e);
            Kit.magic(self, e, Kit.isMonster(e) ? Math.min(dmg, Kit.byLevel(self, 12.5, 37.5)) : dmg);
        }
    }

    @Override public void onDeath(Player self, Player killer) {
        quake.clear(); quaking.clear();
        if (getAbility(1) instanceof Q q) q.end(self);
    }

    /** Neutralisation : la ténacité ne la raccourcit pas. */
    private static void suppress(LivingEntity t, int ticks) {
        double ten = Kit.isChampion(t) ? Kit.stats((Player) t).getFinalTenacity() : 0;
        Kit.stun(t, (int) Math.ceil(ticks / (1 - ten)));
    }

    private static boolean ccImmune(LivingEntity t) { return LolPlugin.getInstance().getCCManager().isCcImmune(t); }

    /** Avance d'un pas (monte les marches) ; faux si un mur bloque. */
    private static boolean step(LivingEntity e, Vector dir, double dist) {
        Location next = e.getLocation().add(dir.clone().multiply(dist));
        if (!Kit.free(next)) { next.add(0, 1, 0); if (!Kit.free(next)) return false; }
        return e.teleport(next);
    }

    class AA extends BasicAttackAbility {
        AA() { super("skarner", Material.AMETHYST_SHARD, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            addQuake(t);
            if (Skarner.this.getAbility(1) instanceof Q q) q.empoweredHit(c, t);
        }
    }

    class Q extends BaseAbility {
        private int hits = 0;         // attaques renforcées restantes
        private double haste = 0;
        private long since;
        private int left;             // ticks avant la fin du sort
        private boolean lifting = false;
        private BukkitTask expiry;
        private Fx.Model rock;
        Q() {
            super("q_skarner", "Terre brisée", Material.AMETHYST_BLOCK, AbilitySlot.Q,
                    new double[]{8, 6.75, 5.5, 4.25, 3}, 10.5, 0, DamageType.PHYSICAL);
            resourceCost = 30;
            previewLine(10.5, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 10, 20, 30, 40, 50) + 0.90 * s.getBonusAD() + 0.03 * bonusHp(); }

        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (hits > 0) {
                if (System.currentTimeMillis() - since < 500) { cancelCast(); return; }
                deferCooldown();
                hurl(c);
                return;
            }
            if (lifting) { cancelCast(); return; }
            deferCooldown(); overrideCost(0);
            lifting = true; since = System.currentTimeMillis();
            Kit.slow(c, 0.95, 7); // il arrache le rocher pendant 0,35 s
            rock = boulder(c.getLocation().subtract(0, 0.6, 0), c.getLocation().getYaw(), 0.9, 1200);
            Fx.Model lifted = rock;
            Kit.repeat(0, 1, 7, i -> lifted.move(c.getLocation().add(0, -0.6 + 0.58 * (i + 1), 0)));
            Fx.crack(c.getLocation(), Kit.facing(c), 2, Material.AMETHYST_BLOCK, 14);
            Kit.sound(c, Sound.BLOCK_DEEPSLATE_BREAK, 1f, 0.6f);
            Kit.later(7, () -> {
                lifting = false;
                if (!Kit.alive(c) || !Kit.hasChampion(c)) { dropRock(); clearCostOverride(); triggerCooldown(c, getStats()); return; }
                arm(c);
            });
        }
        private void arm(Player c) {
            hits = 3; left = 100;
            haste = Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40);
            getStats().addBonusAttackSpeed(haste);
            setAutoAttackRange(ATTACK_RANGE + 0.25);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Fx.scatter(c.getLocation(), 1.5, Material.DEEPSLATE, 8);
            if (expiry != null) expiry.cancel();
            expiry = Kit.repeat(1, 1, 1100, i -> {
                if (--left <= 0 || i >= 1099 || !c.isOnline()) { end(c); return; }
                if (rock != null) rock.move(c.getLocation().add(0, 3.4, 0));
            });
        }
        /** L'Impact d'Ixtal suspend la durée (il reste toujours au moins 1,5 s). */
        void hold() { if (hits > 0) left = Math.max(30, left + 1); }
        private void dropRock() { if (rock != null) { rock.remove(); rock = null; } }
        /** Fin du sort, une seule fois : bonus retirés et recharge lancée. */
        void end(Player c) {
            if (hits <= 0) return;
            hits = 0;
            dropRock();
            if (expiry != null) { expiry.cancel(); expiry = null; }
            getStats().addBonusAttackSpeed(-haste);
            setAutoAttackRange(ATTACK_RANGE);
            clearCostOverride();
            triggerCooldown(c, getStats());
        }
        void empoweredHit(Player c, LivingEntity t) {
            if (hits <= 0) return;
            boolean last = hits == 1;
            double dmg = dmg(getStats());
            var around = Kit.enemies(c, t.getLocation(), 3);
            if (!around.contains(t) && Kit.isEnemy(c, t)) around.add(t);
            double extra = last ? healthPart(t, 150, 200, 250, 300, 350) : 0;
            for (var e : around) Kit.phys(c, e, dmg + (e.equals(t) ? extra : 0));
            Fx.explode(t.getLocation(), last ? 3 : 2.2, Material.PURPLE_STAINED_GLASS, Material.AMETHYST_BLOCK);
            if (last) { Kit.slow(t, 0.40, 20); end(c); } else { hits--; left = 100; }
        }
        /** 11 % des PV max, plafonnés contre les monstres. */
        private double healthPart(LivingEntity e, double... cap) {
            double v = 0.11 * Kit.maxHp(e);
            return Kit.isMonster(e) ? Math.min(v, Kit.at(getLevel(), cap)) : v;
        }
        boolean ready() { return hits > 0; }
        /** Soulèvement : lance le rocher. */
        void hurl(Player c) {
            double dmg = dmg(getStats());
            end(c);
            Fx.Model thrown = boulder(c.getEyeLocation(), 0, 1.1, 20);
            fly(thrown, c.getEyeLocation(), c.getEyeLocation().getDirection(), 1.1, 10.5, 16);
            Kit.shot(c, 10.5, 0.9, 16, false, null, null, (touched, at) -> {
                thrown.remove();
                if (touched.isEmpty()) { Fx.scatter(at, 1.2, Material.DEEPSLATE, 8); return; }
                Location center = touched.get(0).getLocation();
                Fx.explode(center, 3, Material.PURPLE_STAINED_GLASS, Material.AMETHYST_BLOCK);
                var in = Kit.enemies(c, center, 3);
                for (var e : in) {
                    Kit.phys(c, e, dmg + healthPart(e, 160, 220, 280, 340, 400));
                    Kit.slow(e, 0.40, 20);
                    addQuake(e);
                }
            });
            Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Arrache un rocher : 3 attaques plus rapides infligent %.0f dégâts physiques en zone ; la dernière ajoute 11%% des PV max et ralentit de 40%%. Relancer jette le rocher : %.0f + 11%% des PV max.", dmg(s), dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_skarner", "Bastion sismique", Material.AMETHYST_CLUSTER, AbilitySlot.W,
                    new double[]{10, 9, 8, 7, 6}, 0, 6, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 70, 90, 110, 130) + 0.80 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.shield(c, c, 0.08 * Kit.maxHp(c), 50);
            Fx.shield(c, Material.PURPLE_STAINED_GLASS, 50);
            Kit.later(6, () -> {
                if (!Kit.alive(c)) return;
                Location at = c.getLocation();
                Vector dir = Kit.facing(c);
                Fx.wave(at, 6, Material.PURPLE_STAINED_GLASS, 8);
                Fx.spikes(at, 5.5, 14, Material.AMETHYST_BLOCK, 4);
                for (int k = 0; k < 3; k++) Fx.crack(at, dir.clone().rotateAroundY(k * 2 * Math.PI / 3), 5, Material.AMETHYST_BLOCK, 6);
                Kit.sound(c, Sound.ENTITY_WARDEN_ATTACK_IMPACT, 1f, 0.7f);
                Set<UUID> hit = new HashSet<>(); // l'onde avance à 16,5 blocs/s
                Kit.repeat(0, 1, 8, i -> {
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    for (var e : Kit.enemies(c, at, Math.min(6, 0.825 * (i + 1)))) if (hit.add(e.getUniqueId())) { Kit.magic(c, e, dmg); Kit.slow(e, 0.20, 20); }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f (8%% des PV max) pendant 2,5 s, et une onde inflige aussitôt %.0f dégâts magiques et ralentit de 20%%.", 0.08 * getHPSystem().getMaxHP(), dmg(s));
        }
    }

    class E extends BaseAbility {
        private BukkitTask charge;
        private LivingEntity held;
        private int age, endAt;
        private Fx.Model claws;
        E() {
            super("e_skarner", "Impact d'Ixtal", Material.LODESTONE, AbilitySlot.E,
                    new double[]{22, 21, 20, 19, 18}, 0, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 60, 90, 120, 150) + 1.20 * s.getBonusAD(); }
        private boolean grabbable(LivingEntity e) {
            if (Kit.isEpic(e) || ccImmune(e)) return false;
            return Kit.isChampion(e) || Kit.isMonster(e) && Kit.maxHp(e) >= 1000;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (charge != null) {
                if (age < 20) { cancelCast(); return; }
                deferCooldown();
                stop(c, false);
                return;
            }
            deferCooldown(); overrideCost(0);
            age = 0; endAt = 55; held = null;
            Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 0.8f, 0.8f);
            Material shell = Material.PURPLE_TERRACOTTA, gem = Material.AMETHYST_BLOCK;
            claws = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 82, List.of( // deux pinces tendues
                    new Fx.Part(shell, 0.95, 0.9, 0.5, 0.35, 0.35, 1.2), new Fx.Part(shell, -0.95, 0.9, 0.5, 0.35, 0.35, 1.2),
                    new Fx.Part(shell, 1.1, 0.95, 1.4, 0.5, 0.6, 0.8), new Fx.Part(shell, -1.1, 0.95, 1.4, 0.5, 0.6, 0.8),
                    new Fx.Part(gem, 1.2, 0.95, 2.1, 0.2, 0.35, 0.8), new Fx.Part(gem, -1.2, 0.95, 2.1, 0.2, 0.35, 0.8),
                    new Fx.Part(gem, 0.75, 0.95, 2, 0.15, 0.3, 0.6), new Fx.Part(gem, -0.75, 0.95, 2, 0.15, 0.3, 0.6)));
            claws.ride(c, 1, 80);
            Fx.trail(c, Material.PURPLE_STAINED_GLASS, 10);
            charge = Kit.repeat(0, 1, 80, i -> advance(c));
        }
        private void advance(Player c) {
            var cc = LolPlugin.getInstance().getCCManager();
            if (!Kit.alive(c) || !Kit.hasChampion(c) || cc.isStunned(c.getUniqueId()) || cc.isRooted(c.getUniqueId()) || age++ >= endAt) { stop(c, false); return; }
            cc.clearSlows(c.getUniqueId());
            if (Skarner.this.getAbility(1) instanceof Q q) q.hold();
            if (age % 10 == 0) Fx.trail(c, Material.PURPLE_STAINED_GLASS, 10);
            if (held != null && (!Kit.alive(held) || !held.getWorld().equals(c.getWorld()) || !cc.isStunned(held.getUniqueId()))) { stop(c, false); return; }
            double speed = Math.min(9.5, 1.5 + (int) (age / 5.28));
            if (held != null) speed = Math.clamp(speed + 3, 6.5, 11.5);
            Vector dir = Kit.facing(c);
            if (!step(c, dir, speed / 20)) {
                if (held != null) { crash(c); return; }
                for (double d = 1; d <= 3; d += 0.5) { // sans prise, il traverse les murs fins
                    Location beyond = c.getLocation().add(dir.clone().multiply(d));
                    if (Kit.free(beyond)) { c.teleport(beyond); break; }
                }
            }
            if (held != null) {
                Location front = c.getLocation().add(dir.clone().multiply(1.3));
                if (!Kit.free(front) && !Kit.free(front.add(0, 1, 0))) { crash(c); return; }
                front.setYaw(held.getLocation().getYaw()); front.setPitch(held.getLocation().getPitch());
                held.teleport(front);
                return;
            }
            for (var e : Kit.enemies(c, c.getLocation(), 1.9)) {
                if (!grabbable(e)) continue;
                held = e;
                endAt = age + (age < 35 ? 20 : 10);
                suppress(e, endAt - age + 2);
                Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.7f);
                return;
            }
        }
        private void crash(Player c) {
            LivingEntity e = held;
            stop(c, true);
            Kit.phys(c, e, dmg(getStats()) + 0.06 * Kit.maxHp(e));
            if (Kit.alive(e)) Kit.stun(e, 22);
            Fx.explode(e.getLocation(), 2, Material.PURPLE_STAINED_GLASS, Material.CRACKED_STONE_BRICKS);
            Fx.icon(e, Material.AMETHYST_SHARD, 22);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.2f);
        }
        private void stop(Player c, boolean wall) {
            if (charge == null) return;
            charge.cancel(); charge = null;
            if (claws != null) { claws.remove(); claws = null; }
            LivingEntity e = held; held = null;
            if (e != null && Kit.alive(e)) Kit.cleanse(e);
            clearCostOverride();
            triggerCooldown(c, getStats());
            if (wall) reduceCooldown(c, 0.35 * getRemainingCooldown(c));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Charge de plus en plus vite (2,75 s, dirigée au regard) et emporte le premier champion ou grand monstre. L'écraser contre un mur : %.0f dégâts physiques + 6%% de ses PV max et étourdissement de 1,1 s. Relancer pour s'arrêter.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_skarner", "Empalement", Material.TRIPWIRE_HOOK, AbilitySlot.R,
                    new double[]{120, 105, 90}, 6.25, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(6.25, 2.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            if (Skarner.this.getAbility(1) instanceof Q q && q.ready()) q.hurl(c);
            Kit.slow(c, 0.95, 15);
            tail(c, dir);
            Kit.sound(c, Sound.ENTITY_WARDEN_SONIC_CHARGE, 1f, 1.2f);
            Kit.later(15, () -> {
                if (!Kit.alive(c)) return;
                List<LivingEntity> hits = Kit.inLine(c, c.getLocation(), dir, 6.25, 1.75);
                hits.removeIf(e -> outside(c.getLocation(), dir, e.getLocation()));
                hits.sort(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(c.getLocation())));
                List<LivingEntity> impaled = new ArrayList<>();
                for (var e : hits) {
                    Kit.magic(c, e, dmg);
                    addQuake(e);
                    if (impaled.size() < 3 && Kit.isChampion(e) && Kit.alive(e) && !ccImmune(e)) impaled.add(e);
                }
                Kit.sound(c, Sound.ITEM_TRIDENT_HIT, 1f, 0.6f);
                if (impaled.isEmpty()) return;
                Kit.speed(c, 0.40, 30);
                for (var e : impaled) { suppress(e, 30); Kit.reveal(c, e, 30); Fx.link(c, e, Material.AMETHYST_BLOCK, 0.22, 30); }
                Kit.repeat(0, 1, 30, i -> drag(c, impaled));
            });
        }
        /** Zone en trapèze : 2 blocs de large près de lui, 3,5 au bout. */
        private boolean outside(Location from, Vector dir, Location at) {
            Vector to = at.toVector().subtract(from.toVector()).setY(0);
            double along = Math.clamp(to.dot(dir), 0, 6.25);
            return to.subtract(dir.clone().multiply(along)).length() > 1 + 0.75 * along / 6.25 + 0.5;
        }
        /** Annonce au sol de la zone exacte et dard levé, qui s'abat à l'impact. */
        private void tail(Player c, Vector dir) {
            float yaw = c.getLocation().setDirection(dir).getYaw();
            List<Fx.Part> floor = new ArrayList<>();
            for (int i = 0; i < 6; i++) floor.add(new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0.05, 1.04 * (i + 0.5), 2 + 1.5 * (i + 0.5) / 6, 0.05, 1.02));
            Fx.model(c.getLocation(), yaw, 1, 16, floor);
            Material shell = Material.PURPLE_TERRACOTTA, gem = Material.AMETHYST_BLOCK;
            Fx.Model sting = Fx.model(c.getLocation().add(0, 0.8, 0), yaw, 1, 24, List.of(
                    new Fx.Part(shell, 0, 0, 0.6, 0.7, 0.6, 1.2), new Fx.Part(shell, 0, 0.1, 1.7, 0.65, 0.55, 1.1), new Fx.Part(shell, 0, 0.15, 2.7, 0.6, 0.5, 1),
                    new Fx.Part(shell, 0, 0.1, 3.7, 0.5, 0.45, 1), new Fx.Part(gem, 0, 0, 4.6, 0.6, 0.6, 0.9), new Fx.Part(gem, 0, -0.1, 5.5, 0.35, 0.35, 1.1),
                    new Fx.Part(gem, 0.7, 0, 4.7, 0.2, 0.2, 1.4), new Fx.Part(gem, -0.7, 0, 4.7, 0.2, 0.2, 1.4)));
            sting.pose(yaw, -100, 0.8, 1);
            Kit.later(12, () -> sting.pose(yaw, 5, 1, 3));
            Kit.repeat(1, 1, 22, i -> { if (Kit.alive(c)) sting.move(c.getLocation().add(0, 0.8, 0)); else sting.remove(); });
        }
        private void drag(Player c, List<LivingEntity> impaled) {
            if (!Kit.alive(c)) return;
            Vector front = Kit.facing(c).multiply(3); // tenus à 3 blocs devant lui
            for (int k = 0; k < impaled.size(); k++) {
                LivingEntity e = impaled.get(k);
                if (!Kit.alive(e) || !e.getWorld().equals(c.getWorld())
                        || !LolPlugin.getInstance().getCCManager().isStunned(e.getUniqueId())) continue;
                Location at = c.getLocation().add(front.clone().rotateAroundY(Math.toRadians(new double[]{0, 25, -25}[k])));
                if (!Kit.free(at) || Kit.wallAhead(c.getLocation(), at.toVector().subtract(c.getLocation().toVector()), 3)) at = c.getLocation();
                at.setYaw(e.getLocation().getYaw()); at.setPitch(e.getLocation().getPitch());
                e.teleport(at);
            }
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 0,75 s, frappe devant lui : %.0f dégâts magiques. Jusqu'à 3 champions sont empalés et traînés pendant 1,5 s ; Skarner gagne 40%% de vitesse.", dmg(s));
        }
    }
}
