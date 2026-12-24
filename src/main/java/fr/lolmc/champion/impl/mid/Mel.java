package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.ProjectileBlock;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.MobCombat;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Mel, valeurs du wiki LoL. */
public final class Mel extends BaseChampion {

    // Passif Submersion : chaque coup empile des dégâts en réserve, qui partent dès qu'ils peuvent tuer
    private final Stacks overwhelm = new Stacks(999, 5000);
    private final Set<UUID> marked = new HashSet<>();
    // Luminescence incandescente : 3 traits par sort (9 au plus), tirés par la prochaine attaque
    private int bolts;
    private long boltsUntil;

    public Mel() {
        super("mel", "Mel", ChampionRole.MID,
                new ChampionStats(590, 52, 0, 21, 30, 0.625, 0, 330, 5.5, 6));
        getStats().setGrowthStats(107, 3.3, 5.4, 1.3, 0.0275, 0.55);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(6, ResourceSystem.ResourceType.MANA, 455, 38, 9, 0.9);
    }

    @Override public void onAbilityCast(Player c, int slot) {
        if (System.currentTimeMillis() >= boltsUntil) bolts = 0;
        bolts = Math.min(9, bolts + 3);
        boltsUntil = System.currentTimeMillis() + 5000;
    }
    @Override public void onDeath(Player c, Player killer) { bolts = 0; }

    /** Dégâts en réserve pour {@code n} cumuls (le rang du R les augmente). */
    private double storedDamage(LivingEntity t, int n) {
        if (n <= 0) return 0;
        int r = getLevelSystem().getAbilityRank(4) + 1;
        double ap = getStats().getFinalAP();
        double first = Kit.isMinion(t) ? Kit.at(r, 27.5, 33, 38.5, 44) + 0.055 * ap : Kit.at(r, 50, 60, 70, 80) + 0.10 * ap;
        return first + (n - 1) * (Kit.at(r, 2, 3, 4, 5) + 0.0075 * ap);
    }
    private void burn(Player c, LivingEntity t, double dmg) { Kit.magic(c, t, dmg); stack(c, t); }
    private void stack(Player c, LivingEntity t) {
        if (!Kit.alive(t)) return;
        int n = overwhelm.get(t);
        double raw = storedDamage(t, n), shield = 0, real;
        if (t instanceof Player p && Kit.hasChampion(p)) {
            real = getStats().calcMagicalDamage(raw, Kit.stats(p));
            shield = Kit.stats(p).getShield();
        } else real = getStats().calcMagicalDamageVs(raw, MobCombat.getMR(t));
        if (n > 0 && real >= Kit.hp(t) + shield) {
            overwhelm.consume(t);
            marked.remove(t.getUniqueId());
            Kit.magic(c, t, raw);
            Kit.burst(t.getLocation(), Material.GOLD_BLOCK, 1);
            return;
        }
        overwhelm.add(t);
        marked.add(t.getUniqueId());
    }

    class AA extends BasicAttackAbility {
        AA() { super("mel", Material.GLOWSTONE_DUST, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            stack(c, t);
            int n = System.currentTimeMillis() < boltsUntil ? bolts : 0;
            bolts = 0;
            double each = Kit.byLevel(c, 4, 30) + 0.04 * s.getFinalAP();
            if (n > 0) Kit.repeat(1, 1, n, i -> { if (Kit.alive(t) && Kit.isEnemy(c, t)) burn(c, t, each); });
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_mel", "Salve radieuse", Material.SUNFLOWER, AbilitySlot.Q, new double[]{10, 9, 8, 7, 6}, 9.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewCircle(9.5, 2);
        }
        private double first(ChampionStats s) { return 60 + 0.25 * s.getFinalAP(); }
        private double next(ChampionStats s) { return Kit.at(getLevel(), 6, 11, 16, 21, 26) + 0.09 * s.getFinalAP(); }
        private int count() { return (int) Kit.at(getLevel(), 6, 7, 8, 9, 10); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double first = first(s), next = next(s);
            int n = count();
            Location at = Kit.ground(c, 9.5);
            Set<UUID> struck = new HashSet<>();
            boolean[] refunded = {false};
            int travel = 7 + (int) Math.round(at.distance(c.getEyeLocation()) / 32 * 20);
            Kit.ring(at, 2, Material.GOLD_BLOCK, travel + 10);
            Kit.sound(c, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
            Kit.repeat(travel, 1, n, i -> { // n explosions en 0,5 s
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                double a = Math.random() * 2 * Math.PI;
                Location hit = at.clone().add(Math.cos(a) * 0.5, 0, Math.sin(a) * 0.5);
                if (i % 2 == 0) Kit.burst(hit, Material.YELLOW_STAINED_GLASS, 1.2);
                for (var e : Kit.enemies(c, hit, 2)) {
                    burn(c, e, struck.add(e.getUniqueId()) ? first : next);
                    if (!refunded[0] && Kit.isChampion(e)) { refunded[0] = true; reduceCooldown(c, Kit.byLevel(c, 0.5, 1)); }
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%d explosions en 0,5 s : %.0f dégâts magiques puis %.0f par explosion suivante. Toucher un champion réduit la recharge.",
                    count(), first(s), next(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_mel", "Réfutation", Material.SHIELD, AbilitySlot.W, new double[]{30, 28.5, 27, 25.5, 24}, 0, 4, DamageType.MAGICAL);
            resourceCosts = new double[]{100, 75, 50, 25, 0};
        }
        @Override public Location getAoeTargetFor(Player p) { return p.getLocation(); }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 50, 90, 130, 170, 210) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double first = Kit.at(getLevel(), 35, 45, 55, 65, 75) + 0.10 * s.getFinalAP();
            double next = Kit.at(getLevel(), 5, 10, 15, 20, 25) + 0.05 * s.getFinalAP();
            Kit.shield(c, c, shield(s), 20);
            Kit.speed(c, Kit.byLevel(c, 0.10, 0.30) + 0.0004 * s.getFinalAP(), 40);
            Kit.ring(c.getLocation(), 4, Material.GOLD_BLOCK, 15);
            Kit.sound(c, Sound.ITEM_SHIELD_BLOCK, 1f, 1.5f);
            Map<UUID, Integer> caught = new HashMap<>();
            // Chaque projectile détruit (7 au plus par ennemi) est renvoyé à son auteur
            ProjectileBlock.front(c, 4, 360, 15, from -> {
                int n = caught.merge(from.getUniqueId(), 1, Integer::sum);
                if (n > 7) return;
                Kit.later(16 + n, () -> {
                    if (!Kit.alive(c) || !Kit.isEnemy(c, from) || !from.getWorld().equals(c.getWorld())) return;
                    Kit.homing(c, from, 20, Material.GLOWSTONE_DUST, () -> { if (Kit.alive(from)) burn(c, from, n == 1 ? first : next); });
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f et vitesse de déplacement ; pendant 0,75 s, les projectiles ennemis proches sont détruits et renvoyés à leur auteur.", shield(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_mel", "Piège solaire", Material.OCHRE_FROGLIGHT, AbilitySlot.E, new double[]{11, 10.5, 10, 9.5, 9}, 10, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 50, 60, 70, 80};
            previewLine(10, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 60, 105, 150, 195, 240) + 0.70 * s.getFinalAP(); }
        private double field(ChampionStats s) { return Kit.at(getLevel(), 16, 28, 40, 52, 64) + 0.08 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), perHit = field(s) / 4, slow = Kit.at(getLevel(), 0.20, 0.25, 0.30, 0.35, 0.40);
            double min = Kit.at(getLevel(), 16, 17, 18, 19, 20), max = Kit.at(getLevel(), 32, 35, 38, 41, 44);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Location from = c.getEyeLocation();
                Vector dir = from.getDirection();
                Location[] stop = new Location[1];
                Set<UUID> inField = new HashSet<>();
                Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.7f);
                Kit.shot(c, 10, 0.8, 11, true, Material.OCHRE_FROGLIGHT, e -> {
                    burn(c, e, Kit.isMinion(e) ? dmg * 0.5 : dmg);
                    // Immobilisation d'autant plus longue que la cible est loin
                    double far = Math.min(1, Kit.flatDistance(from, e.getLocation()) / 10);
                    Kit.root(e, (int) Math.round(min + (max - min) * far));
                }, (l, at) -> stop[0] = at);
                // Champ autour de l'orbe : dégâts et ralentissement tous les 0,25 s
                Kit.repeat(2, 5, 6, i -> {
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    Location at = stop[0] != null ? stop[0].clone() : from.clone().add(dir.clone().multiply(Math.min(10, 11 * (2 + 5 * i) / 20.0)));
                    Kit.ring(at.clone().subtract(0, 1.4, 0), 2.6, Material.YELLOW_STAINED_GLASS, 6);
                    for (var e : Kit.enemies(c, at, 2.6)) {
                        double d = Kit.isMinion(e) ? perHit * 0.5 : perHit;
                        if (inField.add(e.getUniqueId())) burn(c, e, d); else Kit.magic(c, e, d);
                        Kit.slow(e, slow, 10);
                    }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Orbe : %.0f dégâts magiques et immobilisation (%.2f à %.2f s selon la distance). Autour : %.0f dégâts/s et ralentissement.",
                    dmg(s), Kit.at(getLevel(), 0.8, 0.85, 0.9, 0.95, 1), Kit.at(getLevel(), 1.6, 1.75, 1.9, 2.05, 2.2), field(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_mel", "Éclipse dorée", Material.GOLD_BLOCK, AbilitySlot.R, new double[]{120, 90, 60}, 0, 0, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double flat(ChampionStats s) { return Kit.at(getLevel(), 125, 200, 275) + 0.30 * s.getFinalAP(); }
        private double each(ChampionStats s) { return Kit.at(getLevel(), 4, 7, 10) + 0.04 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Map<LivingEntity, Integer> targets = new HashMap<>();
            boolean champion = false;
            for (UUID id : new HashSet<>(marked)) {
                int n = overwhelm.get(id);
                if (n == 0 || !(Bukkit.getEntity(id) instanceof LivingEntity e) || !Kit.alive(e) || !e.getWorld().equals(c.getWorld())) {
                    marked.remove(id);
                    continue;
                }
                targets.put(e, n);
                champion |= Kit.isChampion(e);
            }
            if (!champion) { cancelCast(); Kit.msg(c, "Aucun champion submergé", NamedTextColor.GRAY); return; }
            double flat = flat(s), each = each(s);
            Kit.sound(c, Sound.BLOCK_BEACON_POWER_SELECT, 1.5f, 0.7f);
            targets.keySet().forEach(e -> { Kit.reveal(c, e, 20); Kit.ring(e.getLocation(), 1.2, Material.GOLD_BLOCK, 15); });
            Kit.later(15, () -> {
                if (!Kit.alive(c)) return;
                targets.forEach((e, before) -> {
                    if (!Kit.alive(e) || !Kit.isEnemy(c, e)) return;
                    int n = Math.max(before, overwhelm.get(e)); // les cumuls ne se perdent pas pendant l'incantation
                    Kit.burst(e.getLocation(), Material.GOLD_BLOCK, 1.5);
                    Kit.magic(c, e, flat + each * n);
                    if (Kit.alive(e)) { overwhelm.consume(e); overwhelm.add(e.getUniqueId(), n); stack(c, e); }
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Frappe tous les ennemis submergés, où qu'ils soient : %.0f dégâts magiques + %.0f par cumul. Passif : Submersion renforcée.", flat(s), each(s));
        }
    }
}
