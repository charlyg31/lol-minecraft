package fr.lolmc.champion.impl.mid;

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
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.Set;

/** Locke, l'Exorciste cendré, valeurs du wiki LoL (sorti en juin 2026). */
public final class Locke extends BaseChampion {

    private final Stacks nails = new Stacks(3, 4000); // Clous rituels plantés dans chaque cible
    private int sealed = 0;                           // champions scellés (permanent)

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
        Kit.impact(t, Material.LIGHT_GRAY_STAINED_GLASS);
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
            Kit.shot(c, 9.5, 0.5, 16.5, false, Material.IRON_NUGGET, e -> {
                Kit.magic(c, e, dmg);
                if (nails.add(e) >= 2) Kit.slow(e, 0.60, 40); else Kit.slow(e, 0.25, 20);
            }, null);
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
                if (i % 2 == 0) Kit.ring(c.getLocation(), 1, Material.CYAN_STAINED_GLASS, 11);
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
            Kit.burst(c.getLocation(), Material.CYAN_STAINED_GLASS, 1.2);
            Kit.sound(c, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("S'embrase 5 s : vitesse d'attaque (40 à 70%% selon le niveau) et +40%% de vitesse, mais brûle ses PV. Relance ou fin : se soigne des PV brûlés, des dégâts reçus des champions (%.0f au plus) et selon ses PV manquants.", cap(s));
        }
    }

    class E extends BaseAbility {
        private BukkitTask rangeTask;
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
            setAutoAttackRange(getAutoAttackRange() - 2.75);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double blink = blink(s), dash = dash(s);
            Kit.ring(c.getLocation(), 1, Material.GRAY_STAINED_GLASS, 10);
            Kit.later(10, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Location at = Kit.blink(c, 3.75);
                Kit.burst(at, Material.GRAY_STAINED_GLASS, 2.5);
                Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.6f);
                for (LivingEntity e : Kit.enemies(c, at, 2.5)) Kit.magic(c, e, blink);
                endRange();
                setAutoAttackRange(getAutoAttackRange() + 2.75);
                rangeTask = Kit.later(80, this::endRange);
                EmpoweredAttack.arm(c, 4000, (a, target, normal) -> {
                    endRange();
                    Kit.magic(a, target, dash); // remplace l'attaque ; Pieu argenté et clous s'appliquent ensuite
                    if (Kit.immobilized(a)) return true;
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
            Kit.ring(at, 4, Material.CYAN_STAINED_GLASS, 25);
            Kit.sound(c, Sound.BLOCK_BELL_RESONATE, 1f, 0.6f);
            // 0,5 s de lancer, 0,5 s de trajet, 0,25 s de pose
            Kit.later(25, () -> {
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                BlockDisplay totem = Kit.display(at.clone().add(0, 1.5, 0), Material.SOUL_LANTERN, 1f, 1f);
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
        private void judge(Player c, Location at, BlockDisplay totem, Set<Player> marked, double threshold, double total) {
            long[] until = {System.currentTimeMillis() + 5500}; // trajet des clous compris
            int[] souls = {0};
            boolean[] over = {false};
            Kit.repeat(6, 2, 600, i -> {
                if (over[0]) return;
                if (!c.isOnline() || !Kit.hasChampion(c)) { over[0] = true; totem.remove(); return; }
                for (Player p : new HashSet<>(marked)) {
                    if (!Kit.alive(p) || !Kit.hasChampion(p)) { marked.remove(p); continue; }
                    if (!Kit.isEnemy(c, p) || Kit.hpRatio(p) >= threshold) continue;
                    marked.remove(p);
                    Kit.pure(c, p, Kit.maxHp(p) * 2 + Kit.stats(p).getShield());
                    if (Kit.alive(p)) continue; // sauvé (résurrection, intouchable…)
                    souls[0]++;
                    until[0] = System.currentTimeMillis() + 5000;
                    Kit.burst(p.getLocation(), Material.CYAN_STAINED_GLASS, 1.5);
                    Kit.msg(c, "⚰ Âme jugée !", NamedTextColor.AQUA);
                }
                if (!marked.isEmpty() && System.currentTimeMillis() < until[0] && i < 599) return;
                over[0] = true;
                if (souls[0] == 0) { totem.remove(); return; }
                seal(c, at, totem, souls[0], total);
            });
        }
        /** Le totem tombe au sol : le ramasser scelle les âmes et réduit la recharge. */
        private void seal(Player c, Location at, BlockDisplay totem, int souls, double total) {
            boolean[] taken = {false};
            int checks = (int) Math.ceil(Math.max(10, getRemainingCooldown(c)) * 4);
            Kit.msg(c, "⚰ Récupère le totem pour sceller les âmes", NamedTextColor.AQUA);
            Kit.repeat(45, 5, checks, i -> {
                if (taken[0]) return;
                if (i == 0) totem.teleport(at);
                if (i % 4 == 0) Kit.ring(at, 1.5, Material.CYAN_STAINED_GLASS, 21);
                boolean near = Kit.alive(c) && Kit.hasChampion(c) && c.getWorld().equals(at.getWorld())
                        && c.getLocation().distance(at) < 2;
                if (near) {
                    sealed += souls;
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
}
