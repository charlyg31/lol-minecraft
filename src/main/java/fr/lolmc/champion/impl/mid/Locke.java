package fr.lolmc.champion.impl.mid;

import fr.lolmc.util.TargetingUtil;
import java.util.UUID;
import java.util.Map;
import java.util.HashMap;
import org.bukkit.util.Vector;
import org.bukkit.entity.Display;
import java.util.List;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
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

import java.util.HashSet;
import java.util.Set;

/** Locke, l'Exorciste cendré, valeurs du wiki LoL (sorti en juin 2026). */
public final class Locke extends BaseChampion {

    private final Stacks nails = new Stacks(3, 4000); // Clous rituels plantés dans chaque cible
    private int sealed = 0;                           // champions scellés (permanent)
    private final Map<UUID, List<Display>> planted = new HashMap<>(); // clous affichés au-dessus des cibles

    private static final List<Fx.Part> NAIL = List.of( // clou rituel d'argent
            new Fx.Part(Material.IRON_BLOCK, 0, 0, 0, 0.16, 0.16, 1.1), new Fx.Part(Material.LIGHT_GRAY_CONCRETE, 0, 0, -0.6, 0.42, 0.42, 0.12),
            new Fx.Part(Material.IRON_BLOCK, 0, 0, 0.7, 0.08, 0.08, 0.35), new Fx.Part(Material.CYAN_STAINED_GLASS, 0, 0, 0.1, 0.26, 0.26, 0.5));
    private static final List<Fx.Part> TOTEM = List.of( // cercueil-totem et sa lanterne d'âmes
            new Fx.Part(Material.GRAY_CONCRETE, 0, 0.55, 0, 0.6, 0.9, 0.45), new Fx.Part(Material.GRAY_CONCRETE, 0, 1.35, 0, 1.0, 0.8, 0.5),
            new Fx.Part(Material.GRAY_CONCRETE, 0, 1.95, 0, 0.7, 0.45, 0.45), new Fx.Part(Material.IRON_BLOCK, 0, 1.25, 0.27, 0.14, 1.3, 0.06),
            new Fx.Part(Material.IRON_BLOCK, 0, 1.5, 0.27, 0.65, 0.14, 0.06), new Fx.Part(Material.CYAN_CONCRETE, 0, 1.5, 0.31, 0.18, 0.18, 0.06),
            new Fx.Part(Material.SOUL_LANTERN, 0.25, 2.4, 0.25, 0.8, 0.8, 0.8), new Fx.Part(Material.IRON_BLOCK, 0, 0, 0, 0.12, 0.5, 0.12),
            new Fx.Part(Material.IRON_BLOCK, 0.62, 1.4, 0, 0.3, 0.1, 0.1), new Fx.Part(Material.IRON_BLOCK, -0.62, 1.4, 0, 0.3, 0.1, 0.1));
    private void showNails(LivingEntity t, int n) {
        List<Display> old = planted.remove(t.getUniqueId());
        if (old != null) Fx.clear(old);
        planted.keySet().removeIf(id -> nails.get(id) == 0);
        if (n > 0) planted.put(t.getUniqueId(), Fx.itemOn(t, Material.IRON_NUGGET, 2.7, 0.3 + 0.25 * n, 80));
    }

    public Locke() {
        super("locke", "Locke", ChampionRole.MID,
                new ChampionStats(620, 58, 0, 32, 32, 0.688, 0, 340, 1.25, 9));
        getStats().setGrowthStats(109, 3, 4.2, 2.05, 0.033, 0.9);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 280, 60, 7, 0.8);
    }

    /** L'attaque ou la Traque cendrée arrache les clous de la cible. */
    private void pullNails(Player c, LivingEntity t) {
        int n = nails.consume(t);
        if (n == 0) return;
        int q = Kit.rank(c, 1);
        double ap = getStats().getFinalAP(), ratio = Kit.at(q, 0.25, 0.275, 0.30, 0.325, 0.35);
        double dmg = switch (n) {
            case 1 -> Kit.at(q, 15, 22, 29, 36, 43) + ratio * ap;
            case 2 -> Kit.at(q, 36, 52.8, 69.6, 86.4, 103.2) + 2.4 * ratio * ap;
            default -> Kit.at(q, 63, 92.4, 121.8, 151.2, 180.6) + 4.2 * ratio * ap;
        };
        Kit.magic(c, t, dmg);
        showNails(t, 0);
        Fx.cut(t, Material.LIGHT_GRAY_STAINED_GLASS, n);
        Fx.scatter(t.getLocation().add(0, 0.9, 0), 1.3, Material.IRON_BLOCK, 3 * n); // les clous s'arrachent
        Kit.sound(c, Sound.BLOCK_ANVIL_HIT, 0.6f, 1.6f);
    }

    @Override public void onTakedown(Player c, Player victim, boolean kill) {
        getAbility(3).resetCooldown(c);
    }
    @Override public void onDamageTaken(Player c, Player attacker, double taken, boolean ability) {
        if (attacker != null) ((W) getAbility(2)).store(taken);
    }
    @Override public void onDeath(Player c, Player killer) { ((E) getAbility(3)).endRange(); }

    class AA extends BasicAttackAbility {
        AA() { super("locke", Material.IRON_SWORD, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            // Pieu argenté : jusqu'au double selon les PV manquants
            Kit.magic(c, t, (Kit.byLevel(c, 5, 40) + 0.10 * s.getFinalAP()) * (2 - Kit.hpRatio(t)));
            pullNails(c, t);
        }
    }

    class Q extends BaseAbility {
        private final Recast recast = new Recast();
        private long startedAt, lastThrow;
        Q() {
            super("q_locke", "Clous rituels", Material.IRON_NUGGET, AbilitySlot.Q,
                    new double[]{10, 9, 8, 7, 6}, 9.5, 0, DamageType.MAGICAL);
            resourceCost = 70;
            previewLine(9.5, 1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 48, 56, 64, 72) + 0.20 * s.getFinalAP(); }
        private void nail(Player c, ChampionStats s) {
            lastThrow = System.currentTimeMillis();
            double dmg = dmg(s);
            Fx.Model nail = launch(NAIL, c.getEyeLocation(), c.getEyeLocation().getDirection(), 1, 16.5, 14);
            Kit.shot(c, 9.5, 0.5, 16.5, false, null, e -> {
                Kit.magic(c, e, dmg);
                int n = nails.add(e);
                showNails(e, n);
                Fx.scatter(e.getLocation().add(0, 0.9, 0), 0.8, Material.CYAN_STAINED_GLASS, 5);
                if (n >= 2) Kit.slow(e, 0.60, 40); else Kit.slow(e, 0.25, 20);
            }, (hit, end) -> nail.remove());
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 0.8f, 1.6f);
        }
        /** Fenêtre fermée : une part de la recharge et du mana est rendue par clou non lancé. */
        private void finish(Player c, ChampionStats s, int unused) {
            clearCostOverride();
            double refund = Kit.byLevel(c, 0.10, 0.40) * unused;
            triggerCooldown(c, s);
            reduceCooldown(c, getCurrentCooldown(s) * refund);
            Kit.resource(c, 70 * refund);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            long now = System.currentTimeMillis();
            if (recast.active() && now - lastThrow < 500) { cancelCast(); return; }
            if (!recast.active()) startedAt = now;
            nail(c, s);
            if (recast.step() == 2) { recast.close(); clearCostOverride(); return; } // 3e clou : la recharge part
            deferCooldown();
            overrideCost(0);
            int unused = 2 - recast.step(); // clous encore disponibles après ce lancer
            recast.open((int) Math.max(1, 80 - (now - startedAt) / 50), () -> finish(c, s, unused));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Jusqu'à 3 clous en 4 s : %.0f dégâts magiques chacun, ralentit de 25%% (60%% dès 2 clous). L'attaque suivante arrache les clous plantés : %.0f à %.0f dégâts magiques bonus.",
                    dmg(s), Kit.at(getLevel(), 15, 22, 29, 36, 43) + Kit.at(getLevel(), 0.25, 0.275, 0.30, 0.325, 0.35) * s.getFinalAP(),
                    Kit.at(getLevel(), 63, 92.4, 121.8, 151.2, 180.6) + Kit.at(getLevel(), 1.05, 1.155, 1.26, 1.365, 1.47) * s.getFinalAP());
        }
    }

    class W extends BaseAbility {
        private BukkitTask task;
        private long startedAt;
        private double taken, spent, appliedAS;
        W() {
            super("w_locke", "Brûlure d'âme", Material.SOUL_CAMPFIRE, AbilitySlot.W,
                    new double[]{18, 17, 16, 15, 14}, 0, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
        }
        private double cap(ChampionStats s) { return Kit.at(getLevel(), 40, 60, 80, 100, 120) + s.getFinalAP(); }
        void store(double dmg) { if (task != null) taken += dmg; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (task != null) {
                if (System.currentTimeMillis() - startedAt < 500) { cancelCast(); return; }
                end(c, s); // la recharge part ici
                return;
            }
            deferCooldown();
            overrideCost(0);
            startedAt = System.currentTimeMillis();
            taken = 0; spent = 0;
            appliedAS = Kit.byLevel(c, 0.40, 0.70);
            s.addBonusAttackSpeed(appliedAS);
            double extra = 0.20 + 0.02 * s.getFinalAP() / 100;
            task = Kit.repeat(0, 5, 21, i -> {
                if (i == 20 || !Kit.alive(c) || !Kit.hasChampion(c)) { end(c, s); triggerCooldown(c, s); return; }
                double burn = getHPSystem().getCurrentHP() * 0.005;
                getHPSystem().setCurrentHP(getHPSystem().getCurrentHP() - burn);
                spent += burn;
                // 40 % de vitesse pendant 1,5 s, qui retombe à 20 % en 1 s
                Kit.speed(c, 0.20 + extra * Math.clamp((10 - i) / 4.0, 0, 1), 5);
                if (i % 2 == 0) { // flammes d'âme
                    Fx.orbit(c, Material.SOUL_LANTERN, 4, 0.95, 10);
                    Fx.rise(c, i % 4 == 0 ? Material.CYAN_STAINED_GLASS : Material.LIGHT_BLUE_STAINED_GLASS, 6);
                }
            });
            Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 0.6f);
        }
        private void end(Player c, ChampionStats s) {
            if (task == null) return;
            task.cancel(); task = null;
            clearCostOverride();
            s.addBonusAttackSpeed(-appliedAS);
            if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
            // PV gris : dégâts des champions (plafonnés), PV dépensés, et part selon les PV manquants
            double ap = s.getFinalAP(), max = getHPSystem().getMaxHP(), low = Kit.byLevel(c, 100, 500) + 0.60 * ap;
            double missing = max <= low ? 0 : Math.clamp((max - getHPSystem().getCurrentHP()) / (max - low), 0, 1);
            double elapsed = Math.min(1, (System.currentTimeMillis() - startedAt) / 5000.0);
            Kit.heal(c, c, Math.min(cap(s), taken) + spent + (Kit.byLevel(c, 20, 200) + 0.20 * ap) * missing * elapsed);
            Fx.explode(c.getLocation(), 1.6, Material.CYAN_STAINED_GLASS, Material.GRAY_CONCRETE);
            Fx.pillar(c.getLocation(), 0.9, 3.5, Material.CYAN_STAINED_GLASS, 12);
            Kit.sound(c, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("S'embrase 5 s : vitesse d'attaque (40 à 70%% selon le niveau) et +40%% de vitesse, mais brûle ses PV. Relance ou fin : se soigne des PV brûlés, des dégâts reçus des champions (%.0f au plus) et selon ses PV manquants.", cap(s));
        }
    }

    class E extends BaseAbility {
        private BukkitTask rangeTask;
        private List<Display> ready = new java.util.ArrayList<>(); // lame prête à traverser
        E() {
            super("e_locke", "Traque cendrée", Material.GUNPOWDER, AbilitySlot.E,
                    new double[]{10, 10, 10, 10, 10}, 3.75, 2.5, DamageType.MAGICAL);
            resourceCosts = new double[]{30, 40, 50, 60, 70};
            previewCircle(3.75, 2.5);
        }
        private double blink(ChampionStats s) { return Kit.at(getLevel(), 40, 55, 70, 85, 100) + 0.50 * s.getFinalAP(); }
        private double dash(ChampionStats s) { return Kit.at(getLevel(), 40, 60, 80, 100, 120) + 0.40 * s.getFinalAP(); }
        void endRange() {
            if (rangeTask == null) return;
            rangeTask.cancel(); rangeTask = null;
            Fx.clear(ready);
            setAutoAttackRange(getAutoAttackRange() - 2.75);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double blink = blink(s), dash = dash(s);
            // 0,5 s d'incantation : il se change en cendres, l'arrivée est annoncée au sol
            Location dest = TargetingUtil.getAimedGroundLocation(c, 3.75, false);
            Kit.slow(c, 0.95, 10);
            Fx.rise(c, Material.GRAY_CONCRETE_POWDER, 10);
            Kit.ring(dest, 2.5, Material.GRAY_STAINED_GLASS, 10);
            Fx.disc(dest, 2.5, Material.GRAY_STAINED_GLASS, 10);
            Kit.later(10, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Fx.scatter(c.getLocation(), 1.4, Material.GRAY_CONCRETE_POWDER, 10); // cendres laissées au départ
                Kit.blinkTo(c, dest);
                Location at = c.getLocation();
                Fx.explode(at, 2.5, Material.GRAY_STAINED_GLASS, Material.CYAN_CONCRETE);
                Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.6f);
                for (LivingEntity e : Kit.enemies(c, at, 2.5)) Kit.magic(c, e, blink);
                endRange();
                setAutoAttackRange(getAutoAttackRange() + 2.75);
                rangeTask = Kit.later(80, this::endRange);
                ready = Fx.itemOn(c, Material.IRON_SWORD, 2.65, 0.75, 80);
                EmpoweredAttack.arm(c, 4000, (a, target, normal) -> {
                    endRange();
                    Kit.magic(a, target, dash); // remplace l'attaque ; Pieu argenté et clous s'appliquent ensuite
                    Fx.cut(target, Material.CYAN_STAINED_GLASS, 2);
                    if (Kit.immobilized(a)) return true;
                    Fx.trail(a, Material.GRAY_STAINED_GLASS, 8);
                    double dist = Kit.flatDistance(a.getLocation(), target.getLocation()) + 1.25;
                    Kit.dashThrough(a, Kit.toward(a.getLocation(), target.getLocation()), dist, 20, 1, e -> {
                        if (!e.equals(target)) Kit.magic(a, e, dash);
                        return false;
                    }, null);
                    Kit.sound(a, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.7f);
                    return true;
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se téléporte : %.0f dégâts magiques autour de lui. La prochaine attaque (4 s, +2,75 blocs de portée) traverse la cible : %.0f dégâts magiques aux ennemis sur le passage. Recharge remise à zéro sur une élimination.",
                    blink(s), dash(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_locke", "Purgatoire", Material.SOUL_LANTERN, AbilitySlot.R,
                    new double[]{120, 100, 80}, 9.5, 4, DamageType.MAGICAL);
            resourceCost = 100;
            previewCircle(9.5, 4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 225, 300) + 0.60 * s.getFinalAP(); }
        private double threshold() { return Kit.at(getLevel(), 0.10, 0.11, 0.12) + 0.005 * sealed; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 9.5);
            double dmg = dmg(s), threshold = threshold();
            double total = getCurrentCooldown(s);
            // Annonce jusqu'à la pose du totem
            Kit.ring(at, 4, Material.CYAN_STAINED_GLASS, 25);
            Fx.disc(at, 4, Material.CYAN_STAINED_GLASS, 25);
            Kit.slow(c, 0.95, 10);
            Fx.rise(c, Material.CYAN_STAINED_GLASS, 8);
            Kit.sound(c, Sound.BLOCK_BELL_RESONATE, 1f, 0.6f);
            // 0,5 s de lancer, 0,5 s de trajet, 0,25 s de pose
            Fx.Model[] thrown = {null};
            Kit.later(10, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return; // mort pendant l'incantation : annulé
                Location from = c.getLocation().add(0, 1, 0);
                Fx.Model m = thrown[0] = Fx.model(from, from.getYaw(), 1.1, 6000, TOTEM);
                Vector way = at.toVector().subtract(from.toVector());
                Kit.repeat(0, 1, 10, i -> {
                    double k = (i + 1) / 10.0;
                    m.move(from.clone().add(way.clone().multiply(k)).add(0, 3.5 * Math.sin(Math.PI * k), 0));
                    if (i == 9) {
                        Fx.wave(at, 4, Material.GRAY_STAINED_GLASS, 8);
                        Fx.scatter(at, 2, Material.GRAY_CONCRETE, 10);
                    }
                });
            });
            Kit.later(25, () -> {
                Fx.Model totem = thrown[0];
                if (totem == null) return;
                if (!c.isOnline() || !Kit.hasChampion(c)) { totem.remove(); return; }
                Fx.spikes(at, 3.8, 18, Material.LIGHT_GRAY_CONCRETE, 10); // les clous jaillissent
                Set<Player> marked = new HashSet<>();
                Kit.reveal(c, at, 4, 25);
                for (LivingEntity e : Kit.enemies(c, at, 4)) {
                    if (Kit.isChampion(e)) marked.add((Player) e);
                    Kit.homingFrom(c, at.clone().add(0, 2, 0), e, 20, Material.IRON_NUGGET, () -> {
                        Kit.magic(c, e, dmg);
                        Kit.slowDecaying(e, 0.99, 40);
                        Kit.reveal(c, e, 20);
                    });
                }
                judge(c, at, totem, marked, threshold, total);
            });
        }
        /** Marque de 5 s : exécute les champions sous le seuil ; chaque exécution relance les marques. */
        private void judge(Player c, Location at, Fx.Model totem, Set<Player> marked, double threshold, double total) {
            long[] until = {System.currentTimeMillis() + 5500}; // trajet des clous compris
            int[] souls = {0};
            boolean[] over = {false};
            Kit.repeat(6, 2, 600, i -> {
                if (over[0]) return;
                if (!c.isOnline() || !Kit.hasChampion(c)) { over[0] = true; totem.remove(); return; }
                for (Player p : new HashSet<>(marked)) {
                    if (!Kit.alive(p) || !Kit.hasChampion(p)) { marked.remove(p); continue; }
                    if (i % 10 == 0) Fx.itemOn(p, Material.SOUL_LANTERN, 2.75, 0.7, 21); // marque du jugement
                    if (!Kit.isEnemy(c, p) || Kit.hpRatio(p) >= threshold) continue;
                    marked.remove(p);
                    Kit.pure(c, p, Kit.maxHp(p) * 2 + Kit.stats(p).getShield());
                    if (Kit.alive(p)) continue; // sauvé (résurrection, intouchable…)
                    souls[0]++;
                    until[0] = System.currentTimeMillis() + 5000;
                    Fx.bolt(p.getLocation(), Material.CYAN_STAINED_GLASS);
                    Fx.explode(p.getLocation(), 1.8, Material.CYAN_STAINED_GLASS, Material.GRAY_CONCRETE);
                    Kit.msg(c, "⚰ Âme jugée !", NamedTextColor.AQUA);
                }
                if (!marked.isEmpty() && System.currentTimeMillis() < until[0] && i < 599) return;
                over[0] = true;
                if (souls[0] == 0) { totem.remove(); return; }
                seal(c, at, totem, souls[0], total);
            });
        }
        /** Le totem tombe au sol : le ramasser scelle les âmes et réduit la recharge. */
        private void seal(Player c, Location at, Fx.Model totem, int souls, double total) {
            boolean[] taken = {false};
            int checks = (int) Math.ceil(Math.max(10, getRemainingCooldown(c)) * 4);
            Kit.msg(c, "⚰ Récupère le totem pour sceller les âmes", NamedTextColor.AQUA);
            Kit.repeat(45, 5, checks, i -> {
                if (taken[0]) return;
                if (i == 0) { totem.move(at); totem.pose(0, 0, 0.7, 5); }
                if (i % 4 == 0) Kit.ring(at, 1.5, Material.CYAN_STAINED_GLASS, 21);
                boolean near = Kit.alive(c) && Kit.hasChampion(c) && c.getWorld().equals(at.getWorld())
                        && c.getLocation().distance(at) < 2;
                if (near) {
                    sealed += souls;
                    Fx.rise(c, Material.CYAN_STAINED_GLASS, 12);
                    reduceCooldown(c, 0.20 * total * souls);
                    Kit.msg(c, "⚰ " + sealed + " champion(s) scellé(s)", NamedTextColor.AQUA);
                    Kit.sound(c, Sound.BLOCK_BELL_USE, 1f, 0.6f);
                }
                if (near || i == checks - 1 || !c.isOnline()) { taken[0] = true; totem.remove(); }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Un totem cloue les ennemis de la zone : %.0f dégâts magiques, ralentit de 99%% (dégressif, 2 s) et marque 5 s les champions, exécutés sous %.1f%% des PV max. Après une exécution, ramasser le totem rend 20%% de la recharge par âme et augmente le seuil pour toujours.",
                    dmg(s), threshold() * 100);
        }
    }

    /** Modèle qui avance avec son projectile (mêmes départ, direction et vitesse) ; à retirer à l'impact. */
    private static Fx.Model launch(List<Fx.Part> parts, Location from, Vector dir, double scale, double speed, int ticks) {
        Location aim = from.clone().setDirection(dir);
        Fx.Model m = Fx.model(from, aim.getYaw(), scale, ticks, parts);
        m.pose(aim.getYaw(), aim.getPitch(), scale, 1);
        Vector v = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, ticks, i -> { if (m.alive()) m.move(from.clone().add(v.clone().multiply(i + 1))); });
        return m;
    }
}
