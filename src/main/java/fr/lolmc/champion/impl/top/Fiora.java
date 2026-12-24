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
import fr.lolmc.LolPlugin;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.util.DamageUtil;
import fr.lolmc.util.VisualEffectUtil;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Fiora, valeurs du wiki LoL. */
public final class Fiora extends BaseChampion {

    /** Point faible : côté de la cible (angle), moment où il devient frappable, fin. */
    private record Vital(double angle, long ready, long until) {}

    private final Map<UUID, Vital> vitals = new HashMap<>();
    private Player grandTarget;                       // cible du Défi suprême
    private final List<Vital> grandVitals = new ArrayList<>();
    private int grandHits = 0;

    private long stanceUntil = 0;                     // Riposte
    private double stanceHp = 0;
    private boolean parried = false;

    private int blades = 0;                           // attaques restantes de Botte secrète
    private double bladeSpeed = 0, bladeCrit = 1;
    private int bladeCast = 0;
    private boolean attacking = false;                // une attaque de base vient de partir

    public Fiora() {
        super("fiora", "Fiora", ChampionRole.TOP,
                new ChampionStats(620, 66, 0, 33, 32, 0.69, 0, 345, 1.5, 8.5));
        getStats().setGrowthStats(105, 3.3, 4.7, 2.05, 0.032, 0.55);
        setLolAttackRange(150);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 300, 60, 8, 0.7);
    }

    // ── Passif : Danse de la duelliste ──

    private double vitalSpeed(Player c) { return Kit.at(Kit.rank(c, 4) + 1, 0.20, 0.30, 0.40, 0.50); }

    private Vital newVital(Vital old) {
        double a = Math.floor(Math.random() * 4) * Math.PI / 2;
        if (old != null && Math.abs(a - old.angle()) < 0.1) a = (a + Math.PI / 2) % (2 * Math.PI);
        long now = System.currentTimeMillis();
        return new Vital(a, now + 1750, now + 15000);
    }

    /** Fiora se tient-elle du côté de ce point faible (arc de 90°) ? */
    private static boolean faces(Player c, LivingEntity t, Vital v) {
        Vector to = Kit.toward(t.getLocation(), c.getLocation());
        return to.dot(new Vector(Math.cos(v.angle()), 0, Math.sin(v.angle()))) >= Math.cos(Math.PI / 4) - 1e-6;
    }

    private Vital hittable(Player c, LivingEntity t) {
        long now = System.currentTimeMillis();
        if (t.equals(grandTarget)) {
            for (Vital v : grandVitals) if (v.ready() <= now && v.until() > now && faces(c, t, v)) return v;
            return null;
        }
        Vital v = vitals.get(t.getUniqueId());
        return v != null && v.ready() <= now && v.until() > now && faces(c, t, v) ? v : null;
    }

    private void tryVital(Player c, LivingEntity t) {
        if (!Kit.isChampion(t) || !Kit.alive(t)) return;
        Vital v = hittable(c, t);
        if (v == null) return;
        boolean grand = t.equals(grandTarget);
        if (grand) { grandVitals.remove(v); grandHits++; }
        else vitals.put(t.getUniqueId(), newVital(v));
        Location at = t.getLocation();
        Kit.pure(c, t, (0.03 + 0.04 * getStats().getBonusAD() / 100) * Kit.maxHp(t));
        Kit.heal(c, c, Kit.byLevel(c, 35, 100));
        Kit.speedDecaying(c, vitalSpeed(c), 37);
        Kit.impact(t, Material.ORANGE_STAINED_GLASS);
        Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1.4f);
        if (grand && grandHits >= 4) victoryZone(c, at);
    }

    private void draw(LivingEntity t, Vital v) {
        boolean ready = v.ready() <= System.currentTimeMillis();
        VisualEffectUtil.impact(t.getWorld(), t.getLocation().add(Math.cos(v.angle()) * 1.1, 0.8, Math.sin(v.angle()) * 1.1),
                ready ? Material.ORANGE_CONCRETE : Material.LIGHT_GRAY_STAINED_GLASS, ready ? 0.4f : 0.25f, 6L);
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        List<Player> near = Kit.enemyChampions(c, c.getLocation(), 12);
        near.removeIf(p -> !c.canSee(p) || p.equals(grandTarget) || !Kit.alive(p));
        vitals.keySet().removeIf(id -> near.stream().noneMatch(p -> p.getUniqueId().equals(id)));
        for (Player p : near) {
            Vital v = vitals.get(p.getUniqueId());
            if (v == null || v.until() <= now) vitals.put(p.getUniqueId(), v = newVital(v));
            draw(p, v);
        }
    }

    private void victoryZone(Player c, Location at) {
        grandTarget = null; grandVitals.clear(); grandHits = 0;
        double heal = Kit.at(Kit.rank(c, 4), 20, 26.25, 32.5) + 0.175 * getStats().getBonusAD();
        Kit.sound(c, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.4f);
        Kit.repeat(0, 5, 20, i -> {
            if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(at.getWorld())) return;
            if (i % 2 == 0) Kit.ring(at, 5.5, Material.YELLOW_STAINED_GLASS, 12);
            for (Player a : Kit.allies(c, at, 5.5, true)) Kit.heal(c, a, heal);
        });
    }

    // ── Riposte : aucun dégât ni contrôle pendant la parade ──

    private boolean stance() { return System.currentTimeMillis() < stanceUntil; }
    @Override public double incomingMultiplier(Player self, Player attacker, DamageUtil.Type type, boolean ability) {
        return stance() ? 0 : 1;
    }
    @Override public void onDamageTaken(Player self, Player attacker, double taken, boolean ability) {
        if (stance() && getHPSystem().getCurrentHP() < stanceHp) getHPSystem().setCurrentHP(stanceHp); // dégâts bruts
    }
    @Override public boolean preventDeath(Player self, Player killer) {
        if (!stance()) return false;
        getHPSystem().setCurrentHP(Math.max(1, stanceHp));
        return true;
    }

    // ── Botte secrète : 2e attaque toujours critique ──

    @Override public double basicAttackDamage(Player a, LivingEntity t, double ad, boolean crit) {
        attacking = true;
        if (blades == 2) return ad; // la première ne peut pas être critique
        if (blades == 1) return ad * (crit ? Math.max(bladeCrit, getStats().getFinalCritDamage()) : bladeCrit);
        return super.basicAttackDamage(a, t, ad, crit);
    }
    private void endBlades() {
        if (bladeSpeed > 0) {
            getStats().addBonusAttackSpeed(-bladeSpeed);
            setAutoAttackRange(getAutoAttackRange() - 0.25);
        }
        bladeSpeed = 0; blades = 0;
    }

    class AA extends BasicAttackAbility {
        AA() { super("fiora", Material.IRON_SWORD, 2.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            tryVital(c, t);
            if (!attacking) return;
            attacking = false; // vraie attaque de base, pas un effet à l'impact de Fente
            if (blades > 0 && --blades == 0) endBlades();
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_fiora", "Fente", Material.GOLDEN_SWORD, AbilitySlot.Q,
                    new double[]{13, 11.25, 9.5, 7.75, 6}, 4, 0, DamageType.PHYSICAL);
            resourceCost = 20;
            previewLine(4, 1);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 70, 80, 90, 100, 110) + Kit.at(getLevel(), 0.90, 0.95, 1.0, 1.05, 1.10) * s.getBonusAD();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (stance()) { cancelCast(); return; }
            double dmg = dmg(s);
            double speed = Math.clamp(11 + 3.5 * (s.getFinalMovementSpeed() - 345) / 100, 8.5, 16);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.5f);
            Kit.dashForward(c, 4, speed, () -> {
                if (!Kit.alive(c)) return;
                // Priorité : point faible, puis champion, puis le plus proche
                LivingEntity best = null; double score = Double.MAX_VALUE;
                for (LivingEntity e : Kit.enemies(c, c.getLocation(), 2.6)) {
                    double d = Kit.flatDistance(c.getLocation(), e.getLocation())
                            - (Kit.isChampion(e) ? 10 : 0) - (hittable(c, e) != null ? 20 : 0);
                    if (d < score) { score = d; best = e; }
                }
                if (best == null) return;
                Kit.phys(c, best, dmg);
                tryVital(c, best);
                Kit.onHitEffects(c, best);
                Kit.impact(best, Material.WHITE_STAINED_GLASS);
                reduceCooldown(c, getRemainingCooldown(c) * 0.5);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Fente en avant puis estoc sur un ennemi proche : %.0f dégâts physiques et effets à l'impact. Toucher réduit la recharge de 50%%.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_fiora", "Riposte", Material.SHIELD, AbilitySlot.W,
                    new double[]{24, 22, 20, 18, 16}, 9, 0, DamageType.MAGICAL);
            resourceCost = 50;
            previewLine(9, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 110, 150, 190, 230, 270) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = c.getEyeLocation().getDirection();
            stanceHp = getHPSystem().getCurrentHP();
            parried = false;
            stanceUntil = System.currentTimeMillis() + 800;
            Kit.disarm(c, 15);
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 1.3f);
            Kit.repeat(0, 1, 16, i -> {
                if (!Kit.alive(c)) { stanceUntil = 0; return; }
                if (Kit.immobilized(c)) parried = true;
                Kit.cleanse(c);
                stanceHp = Math.max(stanceHp, getHPSystem().getCurrentHP());
                if (i < 15) { Kit.slow(c, 0.95, 2); return; }
                stanceUntil = 0;
                boolean stun = parried;
                boolean[] stopped = {false};
                Kit.shotFrom(c, c.getEyeLocation(), dir, 9, 0.7, 32, true, stun ? Material.GOLDEN_SWORD : Material.IRON_SWORD,
                        e -> !stopped[0], e -> {
                            Kit.magic(c, e, dmg);
                            tryVital(c, e);
                            if (!(e instanceof Player p) || !Kit.isChampion(e)) return;
                            stopped[0] = true;
                            if (stun) Kit.stun(e, 40);
                            else { Kit.slow(e, 0.25, 40); if (Kit.alive(e)) Kit.attackSpeed(p, -0.25, 40); }
                        }, null);
                Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, stun ? 0.7f : 1.3f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pare tous les dégâts et contrôles pendant 0,75 s puis frappe en ligne : %.0f dégâts magiques, ralentit déplacements et attaques de 25%% (2 s). Étourdit à la place si une immobilisation a été parée.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_fiora", "Botte secrète", Material.DIAMOND_SWORD, AbilitySlot.E,
                    new double[]{11, 10, 9, 8, 7}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 40;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endBlades();
            blades = 2;
            bladeSpeed = Kit.at(getLevel(), 0.50, 0.60, 0.70, 0.80, 0.90);
            bladeCrit = Kit.at(getLevel(), 1.60, 1.70, 1.80, 1.90, 2.00);
            s.addBonusAttackSpeed(bladeSpeed);
            setAutoAttackRange(getAutoAttackRange() + 0.25);
            int cast = ++bladeCast;
            arm(c, cast);
            Kit.later(80, () -> { if (cast == bladeCast) endBlades(); });
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_IRON, 1f, 1.6f);
        }
        private void arm(Player c, int cast) {
            EmpoweredAttack.arm(c, 4000, (a, e, n) -> {
                if (cast != bladeCast || blades != 2) return false;
                Kit.slow(e, 0.30, 20);
                return false;
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Les 2 prochaines attaques (4 s) gagnent %.0f%% de vitesse d'attaque. La 1re ralentit de 30%% (1 s), la 2e est critique à %.0f%%.",
                    Kit.at(getLevel(), 50, 60, 70, 80, 90), Kit.at(getLevel(), 160, 170, 180, 190, 200));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_fiora", "Défi suprême", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{110, 90, 70}, 5, 0, DamageType.TRUE);
            resourceCost = 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player target = Kit.aimedChampion(c, 5.65);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
            long now = System.currentTimeMillis();
            grandTarget = target; grandHits = 0; grandVitals.clear();
            vitals.remove(target.getUniqueId());
            for (int i = 0; i < 4; i++) grandVitals.add(new Vital(i * Math.PI / 2, now + 500, now + 8500));
            Kit.reveal(c, target, 170);
            Kit.msg(target, "⚔ Fiora te défie !", NamedTextColor.RED);
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.5f);
            Location[] last = {target.getLocation()};
            BukkitTask[] task = new BukkitTask[1];
            task[0] = Kit.repeat(0, 5, 35, i -> {
                if (!target.equals(grandTarget)) { task[0].cancel(); return; }
                boolean dead = !Kit.alive(target);
                if (!dead) last[0] = target.getLocation();
                if (dead || i == 34 || !Kit.hasChampion(c)) {
                    task[0].cancel();
                    if (dead && grandHits > 0) victoryZone(c, last[0]);
                    else { grandTarget = null; grandVitals.clear(); grandHits = 0; }
                    return;
                }
                for (Vital v : grandVitals) draw(target, v);
                if (Kit.alive(c) && c.getWorld().equals(target.getWorld()) && c.getLocation().distance(target.getLocation()) <= 6)
                    Kit.speed(c, vitalSpeed(c), 5);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Révèle les 4 points faibles d'un champion pendant 8 s. Les frapper tous, ou le tuer après en avoir frappé un, crée une zone qui soigne les alliés de %.0f PV par seconde pendant 5 s.",
                    4 * (Kit.at(getLevel(), 20, 26.25, 32.5) + 0.175 * s.getBonusAD()));
        }
    }
}
