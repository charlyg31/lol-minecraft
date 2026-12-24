package fr.lolmc.champion.impl.top;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.game.JungleManager;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

/** Aatrox, valeurs du wiki LoL. */
public final class Aatrox extends BaseChampion {

    private long stanceReadyAt = 0; // Posture du massacreur
    // Fossoyeur des mondes
    private long rUntil = 0;
    private double rAD = 0, rHeal = 0, rSpeed = 0;

    public Aatrox() {
        super("aatrox", "Aatrox", ChampionRole.TOP,
                new ChampionStats(650, 60, 0, 38, 32, 0.651, 0, 345, 1.75, 3));
        getStats().setGrowthStats(114, 5, 4.8, 2.05, 0.025, 0.5);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
    }

    private static boolean largeMonster(LivingEntity e) {
        if (!Kit.isMonster(e)) return false;
        var type = JungleManager.getMonsterType(e);
        return type == null || type.groupCount == 1 || Kit.isEpic(e) || e.getPersistentDataContainer()
                .has(new NamespacedKey(LolPlugin.getInstance(), "camp_large"), PersistentDataType.BYTE);
    }
    private static boolean important(LivingEntity e) { return Kit.isChampion(e) || largeMonster(e); }
    private void hastenStance(double seconds) { stanceReadyAt -= (long) (seconds * 1000); }

    @Override public void onTick(Player self) {
        setAutoAttackRange(System.currentTimeMillis() >= stanceReadyAt ? 3.55 : 3.05);
        if (rUntil == 0) return;
        if (System.currentTimeMillis() >= rUntil) { endR(); return; }
        Kit.speed(self, rSpeed, 5);
        rSpeed *= 0.90; // perd 10 % de sa valeur toutes les 0,25 s
    }
    private void endR() {
        if (rUntil == 0) return;
        rUntil = 0;
        getStats().addBonusAD(-rAD); getStats().addRuneHealAmp(-rHeal);
        rAD = 0; rHeal = 0; rSpeed = 0;
    }
    @Override public void onDeath(Player self, Player killer) { endR(); }
    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (rUntil > 0) rUntil = Math.min(rUntil + 5000, System.currentTimeMillis() + 10000);
    }
    /** Passif de Ruée obscure : soin sur les dégâts infligés aux champions. */
    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (getLevelSystem().getAbilityRank(3) > 0 && Kit.isChampion(target))
            Kit.heal(self, self, dealt * (0.16 + 0.013 * getStats().getBonusHP() / 100));
    }

    class AA extends BasicAttackAbility {
        AA() { super("aatrox", Material.NETHERITE_SWORD, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (System.currentTimeMillis() < stanceReadyAt) {
                if (important(t)) hastenStance(2);
                return;
            }
            stanceReadyAt = System.currentTimeMillis() + (long) (Kit.byLevel(c, 22, 10) * 1000);
            double bonus = Kit.maxHp(t) * Kit.byLevel(c, 0.04, 0.10);
            if (Kit.isMonster(t)) bonus = Math.min(bonus, Kit.byLevel(c, 100, 320));
            double before = Kit.hp(t);
            Kit.magic(c, t, bonus);
            double dealt = Math.max(0, before - (t.isDead() ? 0 : Kit.hp(t)));
            Kit.heal(c, c, Kit.isMinion(t) ? dealt * 0.25 : dealt);
            Kit.impact(t, Material.REDSTONE_BLOCK);
            Kit.sound(c, Sound.ENTITY_WITHER_HURT, 0.5f, 0.7f);
        }
    }

    class Q extends BaseAbility {
        private static final double[] BASE = {10, 25, 40, 55, 70}, AD = {0.60, 0.675, 0.75, 0.825, 0.90};
        private final Recast recast = new Recast();
        private long lastCast = 0;
        Q() {
            super("q_aatrox", "Épée des Darkin", Material.NETHERITE_SWORD, AbilitySlot.Q,
                    new double[]{14, 12, 10, 8, 6}, 6.25, 0, DamageType.PHYSICAL);
            previewLine(6.25, 1.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), BASE) + Kit.at(getLevel(), AD) * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int n = recast.step();
            long now = System.currentTimeMillis();
            if (n > 0 && now - lastCast < 1000) { cancelCast(); return; } // 1 s entre deux coups
            lastCast = now;
            if (n < 2) { deferCooldown(); recast.open(80, () -> triggerCooldown(c, s)); }
            else recast.close();
            double dmg = dmg(s) * (1 + 0.25 * n);
            Vector dir = Kit.facing(c);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.5f);
            Kit.later(12, () -> { if (Kit.alive(c)) strike(c, dir, n, dmg); }); // suit Ruée obscure
        }
        private void strike(Player c, Vector dir, int n, double dmg) {
            Location from = c.getLocation();
            if (n == 2) {
                Location mid = from.clone().add(dir.clone().multiply(2));
                Kit.ring(mid, 3, Material.RED_STAINED_GLASS, 8);
                Kit.burst(mid, Material.REDSTONE_BLOCK, 1.8);
            } else {
                double end = n == 0 ? 6.25 : 4.75, half = n == 0 ? 0.9 : 2.5;
                Vector side = new Vector(-dir.getZ(), 0, dir.getX());
                Kit.beam(from.clone().add(0, 0.6, 0), dir, end, Material.RED_STAINED_GLASS, 6);
                Kit.beam(from.clone().add(dir.clone().multiply(end)).add(side.clone().multiply(-half)).add(0, 0.6, 0),
                        side, half * 2, Material.REDSTONE_BLOCK, 8);
            }
            boolean any = false, sweetAny = false;
            for (LivingEntity e : Kit.enemies(c, from, 8)) {
                Vector to = e.getLocation().toVector().subtract(from.toVector()).setY(0);
                double along = to.dot(dir), lat = to.clone().subtract(dir.clone().multiply(along)).length();
                boolean hit, sweet;
                if (n == 0) { hit = along > -0.3 && along < 6.75 && lat < 1.4; sweet = along > 4.5; }
                else if (n == 1) {
                    double half = 1.5 + Math.max(0, Math.min(1, (along + 1) / 5.75));
                    hit = along > -1.3 && along < 5.25 && lat < half + 0.5; sweet = along > 3.0;
                } else {
                    double d = Math.hypot(along - 2, lat);
                    hit = d < 3.5; sweet = d < 2.1;
                }
                if (!hit) continue;
                double v = dmg * (sweet ? 1.75 : 1);
                if (Kit.isMinion(e)) v *= Kit.byStep(c, new int[]{6, 11, 16}, 0.55, 0.60, 0.65, 0.70);
                if (Kit.isMonster(e) && n == 0) v += 25;
                if (important(e)) { any = true; sweetAny |= sweet; }
                Kit.phys(c, e, v);
                if (sweet) { Kit.knockup(e, Kit.isMonster(e) ? 10 : 5); Kit.impact(e, Material.REDSTONE_BLOCK); }
            }
            if (any) hastenStance(sweetAny ? 4 : 2);
            Kit.sound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.2f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            double d = dmg(s);
            return String.format("Trois coups d'épée : %.0f, %.0f puis %.0f dégâts physiques. Le bout de la lame (ou le centre du 3e coup) fait 75%% de dégâts en plus et projette en l'air.",
                    d, d * 1.25, d * 1.5);
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_aatrox", "Chaînes infernales", Material.IRON_CHAIN, AbilitySlot.W,
                    new double[]{18, 16.5, 15, 13.5, 12}, 8.25, 0, DamageType.PHYSICAL);
            previewLine(8.25, 1.6);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 30, 40, 50, 60, 70) + 0.40 * s.getFinalAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), slow = Kit.at(getLevel(), 0.25, 0.275, 0.30, 0.325, 0.35);
            Kit.sound(c, Sound.BLOCK_CHAIN_BREAK, 1f, 0.6f);
            Kit.shot(c, 8.25, 0.8, 18, false, Material.IRON_CHAIN, e -> {
                Location at = e.getLocation();
                Kit.phys(c, e, Kit.isMinion(e) ? dmg * 2 : dmg);
                Kit.slow(e, slow, 30);
                if (!important(e)) return;
                hastenStance(2);
                Kit.reveal(c, e, 30);
                Kit.ring(at, 3.5, Material.RED_STAINED_GLASS, 30);
                Kit.later(30, () -> {
                    if (!Kit.alive(c) || !Kit.alive(e) || !e.getWorld().equals(at.getWorld())
                            || Kit.flatDistance(e.getLocation(), at) > 3.5) return; // chaîne brisée
                    Kit.phys(c, e, dmg);
                    double d = Kit.flatDistance(e.getLocation(), at);
                    if (d > 0.4) Kit.push(e, Kit.toward(e.getLocation(), at), d, 14, null);
                    hastenStance(2);
                });
            }, null);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Chaîne : %.0f dégâts physiques et ralentissement au premier ennemi. S'il reste dans la zone 1,5 s, il subit à nouveau ces dégâts et est ramené au centre.", dmg(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_aatrox", "Ruée obscure", Material.WITHER_SKELETON_SKULL, AbilitySlot.E,
                    new double[]{9, 8, 7, 6, 5}, 3, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Kit.dashForward(c, 3, 8, null);
            LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : soigne de %.1f%% des dégâts infligés aux champions. Actif : ruée, possible pendant les autres sorts.",
                    16 + 1.3 * s.getBonusHP() / 100);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_aatrox", "Fossoyeur des mondes", Material.NETHER_STAR, AbilitySlot.R,
                    new double[]{120, 100, 80}, 0, 6, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            endR();
            rAD = s.getFinalAD() * Kit.at(getLevel(), 0.20, 0.30, 0.40);
            rHeal = Kit.at(getLevel(), 0.50, 0.75, 1.00);
            rSpeed = Kit.at(getLevel(), 0.60, 0.80, 1.00);
            s.addBonusAD(rAD); s.addRuneHealAmp(rHeal);
            rUntil = System.currentTimeMillis() + 10000;
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 6)) {
                if (Kit.isChampion(e) || Kit.isEpic(e)) continue;
                Kit.fear(e, c.getLocation(), 60);
                Kit.slowDecaying(e, 0.99, 60);
            }
            Kit.ring(c.getLocation(), 6, Material.REDSTONE_BLOCK, 15);
            Kit.sound(c, Sound.ENTITY_WITHER_SPAWN, 0.8f, 1.1f);
            Kit.msg(c, "🩸 Fossoyeur des mondes !", NamedTextColor.DARK_RED);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("10 s : +%.0f%% de dégâts d'attaque, +%.0f%% de soins et vitesse accrue qui décroît. Effraie les sbires et monstres. Une élimination prolonge l'effet de 5 s.",
                    Kit.at(getLevel(), 20, 30, 40), Kit.at(getLevel(), 50, 75, 100));
        }
    }
}
