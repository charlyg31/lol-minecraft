package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

/** Quinn et Valor, valeurs du wiki LoL. */
public final class Quinn extends BaseChampion {

    private final Stacks marks = new Stacks(1, 4000); // Busard
    private long valorReadyAt = 0;

    // Œil d'aigle : vitesses gagnées en attaquant une cible marquée (une seule fois à la fois)
    private BukkitTask hasteTask;
    private double hasteAS = 0, hasteMS = 1;

    // En territoire ennemi
    private BukkitTask channel;
    private boolean united = false;
    private long slowedUntil = 0; // les dégâts subis coupent la vitesse 3 s
    private double flightMS = 1;

    public Quinn() {
        super("quinn", "Quinn", ChampionRole.TOP,
                new ChampionStats(565, 59, 0, 28, 33, 0.668, 0, 330, 5.25, 5.5));
        getStats().setGrowthStats(107, 3.2, 4.7, 1.1, 0.031, 0.55);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 269, 35, 7, 0.4);
    }

    // ── Passif ──
    private void mark(Player c, LivingEntity t) {
        marks.add(t);
        Kit.reveal(c, t, 80);
        Kit.impact(t, Material.YELLOW_STAINED_GLASS);
    }

    @Override public void onTick(Player c) {
        var cc = LolPlugin.getInstance().getCCManager();
        if (united && (Kit.immobilized(c) || cc.isSilenced(c.getUniqueId()))) {
            endFlight();
            getAbility(4).triggerCooldown(c, getStats());
        }
        setFlightSpeed(united && System.currentTimeMillis() >= slowedUntil
                ? 1 + Kit.at(Kit.rank(c, 4), 0.70, 1.00, 1.30) : 1);
        if (united || System.currentTimeMillis() < valorReadyAt) return;
        // Valor marque un ennemi proche, un champion de préférence
        LivingEntity best = null; double bestScore = Double.MAX_VALUE;
        for (LivingEntity e : Kit.enemies(c, c.getLocation(), 6.5)) {
            if (!c.canSee(e) || marks.get(e) > 0) continue;
            double score = e.getLocation().distance(c.getLocation()) + (Kit.isChampion(e) ? 0 : 100);
            if (score < bestScore) { bestScore = score; best = e; }
        }
        if (best == null) return;
        mark(c, best);
        valorReadyAt = System.currentTimeMillis() + (long) (1000 * (7 - 4.44 * Math.min(1, getStats().getFinalCritChance())));
    }

    private void haste(Player c) {
        int rank = Kit.rank(c, 2);
        if (rank <= 0) return;
        endHaste();
        hasteAS = Kit.at(rank, 0.28, 0.41, 0.54, 0.67, 0.80);
        hasteMS = 1 + Kit.at(rank, 0.20, 0.25, 0.30, 0.35, 0.40);
        getStats().addBonusAttackSpeed(hasteAS);
        getStats().multiplyMS(hasteMS);
        hasteTask = Kit.later(40, this::endHaste);
    }
    private void endHaste() {
        if (hasteTask == null) return;
        hasteTask.cancel(); hasteTask = null;
        getStats().addBonusAttackSpeed(-hasteAS);
        getStats().multiplyMS(1 / hasteMS);
    }

    // ── Ultime ──
    private void setFlightSpeed(double v) {
        if (v == flightMS) return;
        getStats().multiplyMS(v / flightMS);
        flightMS = v;
    }
    private void endFlight() {
        united = false;
        setFlightSpeed(1);
        ((R) getAbility(4)).reset();
    }
    private void skystrike(Player c) {
        double dmg = ((R) getAbility(4)).dmg(getStats());
        endFlight();
        Kit.burst(c.getLocation(), Material.YELLOW_STAINED_GLASS, 7);
        Kit.ring(c.getLocation(), 7, Material.YELLOW_STAINED_GLASS, 12);
        Kit.sound(c, Sound.ENTITY_ARROW_SHOOT, 1f, 0.6f);
        for (LivingEntity e : Kit.enemies(c, c.getLocation(), 7)) { Kit.phys(c, e, dmg); mark(c, e); }
    }
    /** Attaquer ou lancer un sort offensif rompt l'union (Frappe aérienne) ou sa canalisation. */
    private void breakFlight(Player c) {
        if (channel != null) {
            channel.cancel(); channel = null;
            ((R) getAbility(4)).reset();
            getAbility(4).triggerCooldown(c, getStats());
        } else if (united) {
            skystrike(c);
            getAbility(4).triggerCooldown(c, getStats());
        }
    }

    @Override public void onAbilityCast(Player c, int slot) { if (slot == 1 || slot == 3) breakFlight(c); }
    @Override public void onDamageTaken(Player c, Player attacker, double taken, boolean ability) {
        if (attacker != null) slowedUntil = System.currentTimeMillis() + 3000;
    }
    @Override public void onDeath(Player c, Player killer) {
        if (channel != null) { channel.cancel(); channel = null; }
        endFlight();
    }

    class AA extends BasicAttackAbility {
        AA() { super("quinn", Material.CROSSBOW, 6.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (marks.consume(t) > 0) {
                Kit.phys(c, t, Kit.byLevel(c, 15, 120) + 0.40 * s.getBonusAD() + (Kit.isMonster(t) ? 75 : 0));
                Kit.impact(t, Material.ORANGE_STAINED_GLASS);
                haste(c);
            }
            breakFlight(c);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_quinn", "Assaut aveuglant", Material.FEATHER, AbilitySlot.Q,
                    new double[]{11, 10.5, 10, 9.5, 9}, 10.5, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(10.5, 1.2);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 65, 100, 135, 170, 205)
                    + Kit.at(getLevel(), 0.80, 0.85, 0.90, 0.95, 1.00) * s.getBonusAD() + 0.50 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.shot(c, 10.5, 0.6, 15.5, false, Material.FEATHER, first -> {
                Location at = first.getLocation();
                Kit.burst(at, Material.YELLOW_STAINED_GLASS, 2.1);
                for (LivingEntity e : Kit.enemies(c, at, 2.1)) {
                    Kit.phys(c, e, Kit.isMonster(e) ? dmg * 2 : dmg);
                    mark(c, e);
                    if (e instanceof Player p)
                        p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 35, 0, false, false));
                    else Kit.disarm(e, 35);
                }
            }, null);
            Kit.sound(c, Sound.ENTITY_PARROT_FLY, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Valor fonce sur le premier ennemi : %.0f dégâts physiques autour de lui (doublés contre les monstres), vision réduite 1,75 s et marque du Busard.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_quinn", "Œil d'aigle", Material.ENDER_EYE, AbilitySlot.W,
                    new double[]{50, 45, 40, 35, 30}, 0, 21, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.reveal(c, c.getLocation(), 21, 40);
            Kit.msg(c, "🦅 Valor révèle les environs", NamedTextColor.YELLOW);
            Kit.sound(c, Sound.ENTITY_PARROT_AMBIENT, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : attaquer une cible marquée donne %.0f%% de vitesse d'attaque et %.0f%% de vitesse de déplacement (2 s). Actif : révèle les champions ennemis à 21 blocs pendant 2 s.",
                    Kit.at(getLevel(), 28, 41, 54, 67, 80), Kit.at(getLevel(), 20, 25, 30, 35, 40));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_quinn", "Salto", Material.RABBIT_FOOT, AbilitySlot.E,
                    new double[]{12, 11, 10, 9, 8}, 6.65, 0, DamageType.PHYSICAL);
            resourceCost = 50;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 40, 65, 90, 115, 140) + 0.20 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 6.65);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun ennemi visé", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Kit.dashTo(c, target, 25, () -> {
                if (!Kit.alive(c) || !Kit.alive(target)) return;
                Kit.phys(c, target, dmg);
                mark(c, target);
                Kit.knockback(target, c.getLocation(), 0.75, 10);
                Kit.slowDecaying(target, 0.50, 30);
                var back = Kit.toward(target.getLocation(), c.getLocation());
                Kit.dash(c, c.getLocation().add(back.multiply(5.25)), 8.5, null);
                LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1f, 1.3f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit sur l'ennemi visé : %.0f dégâts physiques, le repousse, le ralentit de 50%% (dégressif, 1,5 s) et le marque, puis saute en arrière.", dmg(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_quinn", "En territoire ennemi", Material.ELYTRA, AbilitySlot.R,
                    new double[]{3, 3, 3}, 0, 7, DamageType.PHYSICAL);
            resourceCosts = new double[]{50, 25, 0};
        }
        double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 90, 120) + 0.35 * s.getBonusAD(); }
        void reset() { clearCostOverride(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (united) { skystrike(c); return; }          // relance : Frappe aérienne
            if (channel != null) {                          // relance pendant la canalisation : annulée
                channel.cancel(); channel = null;
                reset();
                return;
            }
            deferCooldown();
            overrideCost(0);
            Kit.msg(c, "🦅 Appel de Valor…", NamedTextColor.YELLOW);
            channel = Kit.channel(c, 40, 10, false, i -> Kit.ring(c.getLocation(), 1.2, Material.YELLOW_STAINED_GLASS, 12), done -> {
                channel = null;
                if (!done) { reset(); triggerCooldown(c, s); return; }
                united = true;
                slowedUntil = 0;
                Kit.msg(c, "🦅 Unie à Valor : relance pour la Frappe aérienne", NamedTextColor.GOLD);
                Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_ELYTRA, 1f, 1f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 2 s, Valor porte Quinn : +%.0f%% de vitesse (coupée 3 s par les dégâts subis). Relancer, attaquer ou lancer A ou E déclenche la Frappe aérienne : %.0f dégâts physiques à 7 blocs et marque du Busard.",
                    Kit.at(getLevel(), 70, 100, 130), dmg(s));
        }
    }
}
