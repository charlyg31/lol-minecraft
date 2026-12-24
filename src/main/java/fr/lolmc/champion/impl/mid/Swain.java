package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Swain, valeurs du wiki LoL. */
public final class Swain extends BaseChampion {

    /** Fragment d'âme laissé au sol par un champion mort. */
    private record Fragment(Location at, long ready, long until, Fx.Model gem) {}

    private final List<Fragment> fragments = new ArrayList<>();
    private int souls = 0;

    public Swain() {
        super("swain", "Swain", ChampionRole.MID,
                new ChampionStats(595, 58, 0, 23, 34, 0.625, 0, 330, 5.25, 3));
        getStats().setGrowthStats(99, 2.7, 4.7, 1.55, 0.0211, 0.5);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new BasicAttackAbility("swain", Material.COAL, 6.55, BaseAbility.DamageType.MAGICAL));
        setAbility(1, new Q()); setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3, ResourceSystem.ResourceType.MANA, 400, 29, 10, 0.8);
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

    /** Serre démoniaque : paume et quatre griffes. */
    private static Fx.Model claw(Location at, double scale) {
        Material dark = Material.BLACK_CONCRETE, red = Material.RED_CONCRETE;
        return Fx.model(at, 0, scale, 26, List.of(new Fx.Part(dark, 0, 0, 0, 1, 0.3, 0.8), new Fx.Part(Material.RED_STAINED_GLASS, 0, 0, 0, 1.3, 0.5, 1.1),
                new Fx.Part(red, 0.45, 0.05, 0.7, 0.16, 0.2, 0.9, 0.2), new Fx.Part(red, 0.15, 0.1, 0.85, 0.16, 0.2, 1.1, 0.2),
                new Fx.Part(red, -0.15, 0.1, 0.85, 0.16, 0.2, 1.1, 0.2), new Fx.Part(red, -0.45, 0.05, 0.7, 0.16, 0.2, 0.9, 0.2)));
    }

    /** PV bonus, objets et fragments compris. */
    private double bonusHp() { return Math.max(0, getHPSystem().getMaxHP() - 595 - getStats().growthAt(99)); }

    /** Passif Nuée de corbeaux : +15 PV max définitifs et soin de 6 % des PV max par fragment. */
    private void collect(Player c, int n) {
        if (n <= 0 || !Kit.alive(c)) return;
        souls += n;
        getStats().addBonusHP(15 * n);
        Kit.heal(c, c, 0.06 * n * Kit.maxHp(c));
        Fx.rise(c, Material.RED_STAINED_GLASS, 6);
        Kit.msg(c, "Fragments d'âme : " + souls, NamedTextColor.RED);
        Kit.sound(c, Sound.ENTITY_PARROT_IMITATE_PHANTOM, 0.8f, 0.7f);
    }

    /** Ramasse les fragments au sol à moins de {@code radius} blocs de {@code center}. */
    private void gather(Player c, Location center, double radius) {
        long now = System.currentTimeMillis();
        int n = 0;
        for (var it = fragments.iterator(); it.hasNext(); ) {
            Fragment f = it.next();
            if (now >= f.until()) { f.gem().remove(); it.remove(); continue; }
            if (now < f.ready() || !f.at().getWorld().equals(center.getWorld()) || Kit.flatDistance(f.at(), center) > radius) continue;
            f.gem().remove();
            it.remove();
            n++;
        }
        collect(c, n);
    }

    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        long now = System.currentTimeMillis();
        Location at = victim.getLocation();
        Fx.Model gem = Fx.model(at.clone().add(0, 0.7, 0), 0, 1, 320, List.of(new Fx.Part(Material.REDSTONE_BLOCK, 0, 0, 0, 0.25, 0.5, 0.25, 0.4),
                new Fx.Part(Material.RED_STAINED_GLASS, 0, 0, 0, 0.5, 0.75, 0.5, 0.4)));
        fragments.add(new Fragment(at, now + 1000, now + 16000, gem));
        if (getAbility(4) instanceof R r) r.refill();
    }

    @Override public void onTick(Player self) {
        if (!fragments.isEmpty()) gather(self, self.getLocation(), 11);
        if (getAbility(4) instanceof R r) r.tick(self);
    }

    @Override public void onDeath(Player self, Player killer) {
        if (getAbility(4) instanceof R r) r.end(self, false);
    }

    class Q extends BaseAbility {
        Q() {
            super("q_swain", "Poigne mortifère", Material.REDSTONE_TORCH, AbilitySlot.Q,
                    new double[]{7, 6, 5, 4, 3}, 7.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 45, 50, 55, 60};
            previewLine(7.25, 2.5);
        }
        private double first(ChampionStats s) { return Kit.at(getLevel(), 60, 90, 120, 150, 180) + 0.45 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double first = first(s);
            Kit.later(5, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Map<LivingEntity, Integer> bolts = new HashMap<>();
                for (int i = -2; i <= 2; i++) { // cinq éclairs sur un cône de 32°
                    Vector dir = Kit.facing(c).rotateAroundY(Math.toRadians(8 * i));
                    Fx.beam(c.getLocation().add(0, 1.1, 0), dir, 7.25, 0.3, Material.RED_CONCRETE, Material.RED_STAINED_GLASS, 8);
                    for (var e : Kit.inLine(c, c.getLocation(), dir, 7.25, 0.1)) bolts.merge(e, 1, Integer::sum);
                }
                bolts.forEach((e, n) -> { Fx.cut(e, Material.RED_CONCRETE, Math.min(3, n)); Kit.magic(c, e, first * (1 + 0.25 * (n - 1))); });
                Kit.sound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.6f, 1.5f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cinq éclairs en cône : %.0f dégâts magiques, +25%% par éclair supplémentaire sur la même cible (%.0f au maximum).", first(s), 2 * first(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_swain", "Œil de l'empire", Material.ENDER_EYE, AbilitySlot.W,
                    new double[]{20, 19, 18, 17, 16}, 55, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewCircle(55, 3.25);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 70, 115, 160, 205, 250) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, Kit.at(getLevel(), 55, 60, 65, 70, 75));
            double dmg = dmg(s);
            Kit.reveal(c, at, 3.25, 40);
            at.getWorld().playSound(at, Sound.ENTITY_PHANTOM_SWOOP, 1.2f, 0.6f);
            eye(at);
            Kit.blast(c, at, 3.25, 35, Material.RED_STAINED_GLASS, hits -> {
                Fx.pillar(at, 2, 7, Material.RED_STAINED_GLASS, 14);
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.7f);
                int champions = 0;
                for (var e : hits) {
                    if (Kit.isChampion(e)) { champions++; Kit.reveal(c, e, 120); }
                    Kit.magic(c, e, Kit.isMinion(e) ? 0.5 * dmg : dmg);
                    Kit.slow(e, 0.50, 30);
                }
                collect(c, champions);
                if (champions > 0 && Kit.alive(c)) gather(c, at, 3.25);
            });
        }
        /** Œil démoniaque au-dessus de la zone : il s'ouvre, puis plonge au moment de l'explosion. */
        private void eye(Location at) {
            Material red = Material.RED_CONCRETE, dark = Material.BLACK_CONCRETE;
            Fx.Model m = Fx.model(at.clone().add(0, 4, 0), 0, 0.1, 36, List.of(new Fx.Part(red, 0, 0, 0, 1.6, 0.35, 1.6), new Fx.Part(red, 0, 0, 0, 2.6, 0.3, 0.9),
                    new Fx.Part(Material.ORANGE_CONCRETE, 0, 0, 0, 0.95, 0.5, 0.95), new Fx.Part(dark, 0, 0, 0, 0.3, 0.6, 1.1),
                    new Fx.Part(dark, 0, 0.05, 0.95, 3, 0.3, 0.2), new Fx.Part(dark, 0, 0.05, -0.95, 3, 0.3, 0.2)));
            m.pose(0, 0, 1, 8);
            Kit.repeat(29, 1, 6, i -> m.move(at.clone().add(0, 4 - 0.65 * (i + 1), 0)));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Œil à très longue portée qui explose après 1,5 s : %.0f dégâts magiques (moitié aux sbires), ralentissement de 50%%. Les champions touchés sont révélés 6 s et perdent un fragment d'âme.", dmg(s));
        }
    }

    class E extends BaseAbility {
        private boolean flying = false;
        private long castAt, rootedUntil;
        private final List<Player> caught = new ArrayList<>();
        E() {
            super("e_swain", "Capture", Material.NETHERITE_HOE, AbilitySlot.E,
                    new double[]{12, 11.5, 11, 10.5, 10}, 8.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(8.5, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 90, 130, 170, 210, 250) + 0.70 * s.getFinalAP(); }
        /** La recharge compte depuis le lancer, pas depuis la fin du sort. */
        private void finish(Player c) {
            flying = false;
            caught.clear();
            clearCostOverride();
            triggerCooldown(c, getStats());
            reduceCooldown(c, (System.currentTimeMillis() - castAt) / 1000.0);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (!caught.isEmpty()) { deferCooldown(); pull(c); return; }
            if (flying) { cancelCast(); return; }
            deferCooldown(); overrideCost(0);
            flying = true; castAt = System.currentTimeMillis();
            double dmg = dmg(s);
            Fx.Model out = claw(c.getEyeLocation(), 0.8);
            fly(out, c.getEyeLocation(), c.getEyeLocation().getDirection(), 0.8, 8.5, 14.5);
            Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 8.5, 0.9, 14.5, true, null, e -> false, null, (none, far) -> {
                out.remove();
                if (!Kit.alive(c) || !far.getWorld().equals(c.getWorld())) { finish(c); return; }
                Vector back = c.getEyeLocation().toVector().subtract(far.toVector());
                if (back.lengthSquared() < 0.01) { finish(c); return; }
                Fx.Model in = claw(far, 1.2);
                fly(in, far, back, 1.2, Math.max(0.5, back.length()), 21.5);
                Kit.shotFrom(c, far, back, Math.max(0.5, back.length()), 0.9, 21.5, false, null, null, null, (hits, at) -> {
                    in.remove();
                    if (hits.isEmpty()) { finish(c); return; }
                    detonate(c, hits.get(0), dmg);
                });
            });
            Kit.sound(c, Sound.ENTITY_EVOKER_CAST_SPELL, 1f, 0.7f);
        }
        private void detonate(Player c, LivingEntity first, double dmg) {
            var in = Kit.enemies(c, first.getLocation(), 1.5);
            Fx.explode(first.getLocation(), 1.5, Material.RED_STAINED_GLASS, Material.BLACK_CONCRETE);
            for (var e : in) {
                Kit.magic(c, e, dmg);
                if (!Kit.alive(e)) continue;
                Kit.root(e, 30);
                Fx.spikes(e.getLocation(), 0.8, 5, Material.RED_CONCRETE, 24);
                Kit.reveal(c, e, 30);
                if (e instanceof Player p && Kit.isChampion(p)) caught.add(p);
            }
            flying = false;
            if (caught.isEmpty()) { finish(c); return; }
            long mark = rootedUntil = System.currentTimeMillis() + 1500;
            Kit.msg(c, "Relance pour attirer !", NamedTextColor.RED);
            Kit.repeat(0, 5, 6, i -> { // le lien reste tant que la relance est possible
                if (rootedUntil == mark) for (Player p : caught) if (Kit.alive(p)) Fx.link(c, p, Material.RED_STAINED_GLASS, 0.12, 6);
            });
            Kit.later(30, () -> { if (!caught.isEmpty() && rootedUntil == mark) finish(c); });
        }
        private void pull(Player c) {
            int n = 0;
            for (Player p : new ArrayList<>(caught)) {
                if (!Kit.alive(p) || !Kit.isEnemy(c, p) || !Kit.immobilized(p)) continue;
                Kit.push(p, Kit.toward(p.getLocation(), c.getLocation()), 2.9, 15, null);
                Fx.trail(p, Material.RED_STAINED_GLASS, 5);
                n++;
            }
            finish(c);
            collect(c, n);
            Kit.sound(c, Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1f, 0.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Onde qui part puis revient et explose sur le premier ennemi : %.0f dégâts magiques et immobilisation de 1,5 s. Relancer attire les champions immobilisés et leur arrache un fragment d'âme.", dmg(s));
        }
    }

    class R extends BaseAbility {
        private boolean active = false;
        private double energy;
        private long since, flareAt;
        private int ticks;
        private boolean ready = false;              // l'incantation de 0,5 s est finie
        private List<Display> ring = new ArrayList<>();
        private Fx.Model wings;
        R() {
            super("r_swain", "Incarnation démoniaque", Material.WITHER_ROSE, AbilitySlot.R,
                    new double[]{120, 120, 120}, 0, 6.5, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double drain(ChampionStats s) { return Kit.at(getLevel(), 7.5, 12.5, 17.5) + 0.02 * s.getFinalAP(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 7.5, 15, 22.5) + 0.025 * s.getFinalAP() + 0.0075 * bonusHp(); }
        private double flare(ChampionStats s) { return Kit.at(getLevel(), 150, 250, 350) + 0.40 * s.getFinalAP(); }

        @Override public void cast(Player c, ChampionStats s, Player t) {
            long now = System.currentTimeMillis();
            if (active) {
                if (!ready || now < flareAt) { cancelCast(); Kit.msg(c, String.format("Embrasement dans %.1f s", (flareAt - now) / 1000.0), NamedTextColor.GRAY); return; }
                deferCooldown();
                nova(c);
                return;
            }
            deferCooldown(); overrideCost(0);
            active = true; energy = 50; ticks = 0; since = now; flareAt = now + 2500; ready = false;
            Fx.tornado(c.getLocation(), 1.8, 2.6, Material.BLACK_CONCRETE, 12); // les corbeaux l'enveloppent
            Kit.later(10, () -> {
                if (!active || since != now) return;
                if (!Kit.alive(c)) { end(c, false); return; }
                ready = true;
                Fx.explode(c.getLocation(), 2.5, Material.RED_STAINED_GLASS, Material.BLACK_CONCRETE);
                dress(c);
            });
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7f, 1.2f);
        }
        /** Ailes de démon et cercle de drain, tant que dure la transformation. */
        private void dress(Player c) {
            undress();
            ring = Fx.ringOn(c, 6.5, Material.RED_STAINED_GLASS, 1200);
            Material dark = Material.BLACK_CONCRETE, red = Material.RED_CONCRETE;
            wings = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 1200, List.of(
                    new Fx.Part(dark, 0.7, 1.7, -0.4, 1, 0.2, 0.15), new Fx.Part(dark, -0.7, 1.7, -0.4, 1, 0.2, 0.15),
                    new Fx.Part(dark, 1.5, 2.1, -0.5, 0.9, 0.2, 0.15), new Fx.Part(dark, -1.5, 2.1, -0.5, 0.9, 0.2, 0.15),
                    new Fx.Part(red, 0.8, 1.3, -0.45, 0.6, 0.8, 0.08), new Fx.Part(red, -0.8, 1.3, -0.45, 0.6, 0.8, 0.08),
                    new Fx.Part(red, 1.5, 1.5, -0.55, 0.6, 1.2, 0.08), new Fx.Part(red, -1.5, 1.5, -0.55, 0.6, 1.2, 0.08)));
            wings.ride(c, 1, 1200);
        }
        private void undress() {
            Fx.clear(ring);
            if (wings != null) { wings.remove(); wings = null; }
        }
        void refill() { if (active) energy = 50; }
        /** Toutes les 5 ticks ; l'effet agit toutes les 0,5 s et s'arrête quand l'énergie est vide. */
        void tick(Player c) {
            if (!active || !ready || ++ticks % 2 != 0) return;
            if (wings == null || !wings.alive()) dress(c); // très longue transformation
            boolean champion = false;
            double drain = drain(getStats()), heal = heal(getStats()), healed = 0;
            for (var e : Kit.enemies(c, c.getLocation(), 6.5)) {
                boolean ch = Kit.isChampion(e);
                champion |= ch;
                healed += ch ? heal : 0.10 * heal;
                Fx.link(e, c, Material.RED_STAINED_GLASS, 0.1, 9);
                Kit.magic(c, e, drain);
            }
            if (healed > 0) Kit.heal(c, c, healed);
            energy = Math.min(50, energy + (champion ? 10 : 0) - (System.currentTimeMillis() - since < 5500 ? 5 : 7.5));
            if (active && energy <= 0) end(c, true);
        }
        private void nova(Player c) {
            flareAt = System.currentTimeMillis() + 8000;
            double dmg = flare(getStats());
            Fx.explode(c.getLocation(), 6.75, Material.RED_STAINED_GLASS, Material.MAGMA_BLOCK);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
            for (var e : Kit.enemies(c, c.getLocation(), 6.75)) { Kit.magic(c, e, dmg); Kit.slowDecaying(e, 0.50, 30); }
        }
        /** Fin de la transformation, une seule fois ; la recharge compte depuis le lancer. */
        void end(Player c, boolean flare) {
            if (!active) return;
            active = ready = false;
            undress();
            clearCostOverride();
            triggerCooldown(c, getStats());
            reduceCooldown(c, (System.currentTimeMillis() - since) / 1000.0);
            if (flare && System.currentTimeMillis() >= flareAt) nova(c);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se transforme en 0,5 s : chaque demi-seconde, draine %.0f PV aux ennemis proches et se soigne de %.0f par champion. Dure tant qu'il draine un champion. Après 2 s, relancer libère une nova de %.0f dégâts magiques (toutes les 8 s).", drain(s), heal(s), flare(s));
        }
    }
}
