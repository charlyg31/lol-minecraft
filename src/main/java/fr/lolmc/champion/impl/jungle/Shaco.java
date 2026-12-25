package fr.lolmc.champion.impl.jungle;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.base.EmpoweredAttack;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vex;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.List;

/** Shaco, valeurs du wiki LoL. */
public final class Shaco extends BaseChampion {

    // Fin de l'invisibilité de Tromperie (les boîtes et le double ne la rompent pas)
    private long hiddenUntil = 0;

    private static final Material SMOKE = Material.ORANGE_STAINED_GLASS, MAGIC = Material.PURPLE_STAINED_GLASS;
    /** Boîte fermée. */
    private static final List<Fx.Part> BOX = List.of(
            new Fx.Part(Material.RED_CONCRETE, 0, 0.35, 0, 0.8, 0.7, 0.8), new Fx.Part(Material.YELLOW_CONCRETE, 0, 0.35, 0, 0.84, 0.16, 0.84),
            new Fx.Part(Material.PURPLE_CONCRETE, 0, 0.74, 0, 0.88, 0.1, 0.88));
    /** Boîte ouverte : le pantin a jailli sur son ressort. */
    private static final List<Fx.Part> JACK = List.of(
            new Fx.Part(Material.RED_CONCRETE, 0, 0.35, 0, 0.8, 0.7, 0.8), new Fx.Part(Material.YELLOW_CONCRETE, 0, 0.35, 0, 0.84, 0.16, 0.84),
            new Fx.Part(Material.PURPLE_CONCRETE, 0, 1.05, -0.5, 0.88, 0.1, 0.88, -1.3),
            new Fx.Part(Material.IRON_BLOCK, 0, 0.8, 0, 0.34, 0.07, 0.34), new Fx.Part(Material.IRON_BLOCK, 0, 0.97, 0.03, 0.3, 0.07, 0.3),
            new Fx.Part(Material.IRON_BLOCK, 0, 1.14, 0, 0.26, 0.07, 0.26), new Fx.Part(Material.WHITE_CONCRETE, 0, 1.45, 0, 0.48, 0.48, 0.48),
            new Fx.Part(Material.RED_CONCRETE, 0, 1.44, 0.28, 0.13, 0.13, 0.13), new Fx.Part(Material.BLACK_CONCRETE, 0.13, 1.56, 0.24, 0.09, 0.12, 0.05),
            new Fx.Part(Material.BLACK_CONCRETE, -0.13, 1.56, 0.24, 0.09, 0.12, 0.05), new Fx.Part(Material.BLACK_CONCRETE, 0, 1.3, 0.24, 0.3, 0.05, 0.05),
            new Fx.Part(Material.RED_CONCRETE, 0.2, 1.78, 0, 0.18, 0.35, 0.18), new Fx.Part(Material.PURPLE_CONCRETE, -0.2, 1.78, 0, 0.18, 0.35, 0.18));
    /** Fait jaillir une boîte ouverte. */
    private static Fx.Model pop(Location at, double yaw, double scale, int ticks) {
        Fx.Model m = Fx.model(at, yaw, 0.2 * scale, ticks, JACK);
        Kit.later(2, () -> m.pose(yaw, 0, 1.2 * scale, 2));
        Kit.later(5, () -> m.pose(yaw, 0, scale, 3));
        return m;
    }

    public Shaco() {
        super("shaco", "Shaco", ChampionRole.JUNGLE,
                new ChampionStats(630, 63, 0, 30, 32, 0.694, 0, 345, 1.25, 8.5));
        getStats().setGrowthStats(99, 3, 4, 2.05, 0.03, 0.55);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(8.5, ResourceSystem.ResourceType.MANA, 297, 40, 6, 0.35);
    }

    @Override public void onDeath(Player self, Player killer) { hiddenUntil = 0; Stealth.end(self); }

    private double lvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }

    /** Shaco est-il dans le dos de la cible ? */
    private static boolean behind(Player c, LivingEntity t) {
        return Kit.flat(t.getLocation().getDirection()).dot(Kit.toward(c.getLocation(), t.getLocation())) > 0.3;
    }
    /** Lancer un sort a rompu l'invisibilité : la rendre si elle devait durer. */
    private void stayHidden(Player c) {
        long left = hiddenUntil - System.currentTimeMillis();
        if (left > 50) Stealth.invisible(c, (int) (left / 50));
    }
    /** Peur des boîtes, suivie d'un ralentissement. */
    private static void scare(Location from, List<LivingEntity> l, int championTicks) {
        for (var e : l) {
            int ticks = Kit.isChampion(e) ? championTicks : 44;
            Kit.fear(e, from, ticks);
            Kit.slow(e, Kit.isChampion(e) ? 0.70 : 0.80, ticks + 6);
        }
    }

    class AA extends BasicAttackAbility {
        AA() { super("shaco", Material.IRON_SWORD, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            hiddenUntil = 0;
            if (Kit.rank(c, 3) > 0 && !Shaco.this.getAbility(3).isOnCooldown(c))
                Kit.slow(t, Kit.at(Kit.rank(c, 3), 0.20, 0.225, 0.25, 0.275, 0.30), 40);
            if (!behind(c, t)) return;
            Kit.phys(c, t, lvl(20, 35) + 0.20 * s.getBonusAD()); // Traîtrise
            Fx.cut(t, Material.RED_STAINED_GLASS, 2);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_shaco", "Tromperie", Material.ENDER_PEARL, AbilitySlot.Q,
                    new double[]{13, 12.5, 12, 11.5, 11}, 4, 0, DamageType.PHYSICAL);
            resourceCost = 40;
            previewCircle(4, 0.5);
        }
        private double bonus(ChampionStats s) { return Kit.at(getLevel(), 25, 35, 45, 55, 65) + 0.60 * s.getBonusAD(); }
        private double seconds() { return Kit.at(getLevel(), 2.5, 2.75, 3, 3.25, 3.5); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            int ticks = (int) (20 * seconds());
            double bonus = bonus(s);
            // La fumée reste au point de départ : rien ne signale l'arrivée
            Fx.sphere(c.getLocation().add(0, 1, 0), 1.1, SMOKE, 12);
            Fx.scatter(c.getLocation(), 1.4, Material.GRAY_STAINED_GLASS, 8);
            fr.lolmc.champion.kit.SkinFx.leave(c, 1);
            Location dest = TargetingUtil.getAimedGroundLocation(c, 4, false);
            Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.4f);
            hiddenUntil = System.currentTimeMillis() + ticks * 50L;
            Stealth.invisible(c, ticks);
            Kit.later(3, () -> { if (Kit.alive(c) && c.getWorld().equals(dest.getWorld())) Kit.blinkTo(c, dest); }); // 0,125 s
            EmpoweredAttack.arm(c, ticks * 50L + 250, (a, e, normal) -> {
                double extra = bonus;
                if (behind(a, e)) { // dans le dos : coup critique à 160 %, 200 % si un critique était déjà tiré
                    boolean crit = normal > 1.2 * s.getFinalAD();
                    double mult = 1.60 + 0.60 * s.getBonusCritDamage();
                    extra = crit ? bonus * s.getFinalCritDamage() : bonus * mult + (mult - 1) * s.getFinalAD();
                }
                Kit.phys(a, e, extra);
                Fx.cut(e, extra > bonus ? Material.RED_CONCRETE : SMOKE, 3);
                Kit.sound(a, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1.2f);
                return false;
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Se téléporte et devient invisible %.2f s. La prochaine attaque inflige %.0f dégâts physiques bonus, et un coup critique à 160%% dans le dos.", seconds(), bonus(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_shaco", "Boîte surprise", Material.JACK_O_LANTERN, AbilitySlot.W,
                    new double[]{15, 15, 15, 15, 15}, 5, 3, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 65, 60, 55, 50};
            previewCircle(5, 3);
        }
        private double area(ChampionStats s) { return Kit.at(getLevel(), 10, 15, 20, 25, 30) + 0.10 * s.getFinalAP(); }
        private double single(ChampionStats s) { return Kit.at(getLevel(), 25, 40, 55, 70, 85) + 0.15 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            stayHidden(c);
            Location at = Kit.ground(c, 5);
            double area = area(s), single = single(s), monster = Kit.at(getLevel(), 20, 35, 50, 65, 80);
            int fear = (int) Kit.at(getLevel(), 10, 15, 20, 25, 30);
            int life = (int) (20 * (40 + 0.10 * s.getFinalAP()));
            Fx.model(at, c.getLocation().getYaw(), 0.8, 40, BOX); // visible de tous tant qu'elle n'est pas armée
            Kit.trap(c, at, 3, 40, life, Material.JACK_O_LANTERN, false, _ -> {
                at.getWorld().playSound(at, Sound.ENTITY_WITCH_CELEBRATE, 1f, 1.3f);
                scare(at, Kit.enemies(c, at, 3), fear);
                int[] n = {0};
                Fx.wave(at, 3, MAGIC, 8); // rayon de la peur
                double yaw = c.getWorld().equals(at.getWorld()) ? c.getLocation().getYaw() : 0;
                Fx.Model jack = pop(at, yaw, 1, 106);
                Summon puppet = Summon.of(c, at, Vex.class, "Boîte surprise").hp(150).fixed().life(100).onTick(box -> {
                    if (n[0]++ % 2 != 0) return; // un tir toutes les 0,5 s
                    var l = Kit.enemies(c, at, 3.5);
                    for (var e : l) {
                        double dmg = (l.size() == 1 ? single : area) + (Kit.isMonster(e) ? monster : 0);
                        Kit.homingFrom(c, box.location().add(0, 1.4, 0), e, 18, Material.IRON_SWORD, () -> Kit.magic(c, e, dmg));
                    }
                    if (!l.isEmpty()) { // le pantin se tourne vers sa cible en se penchant
                        var d = Kit.toward(at, l.getFirst().getLocation());
                        jack.pose(Math.toDegrees(Math.atan2(-d.getX(), d.getZ())), n[0] % 4 == 1 ? 10 : -6, 1, 5);
                    }
                }).onEnd(_ -> { jack.remove(); Fx.scatter(at, 1.2, Material.RED_CONCRETE, 8); }).spawn();
                puppet.mob().setInvisible(true); // seul le pantin de la boîte se voit
            }).hidden(c);
            Kit.sound(c, Sound.BLOCK_WOOD_PLACE, 0.8f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pose une boîte qui s'arme en 2 s. À l'approche d'un ennemi, elle effraie (%.2f s) puis tire 5 s, toutes les 0,5 s : %.0f dégâts magiques, %.0f sur une cible seule.",
                    Kit.at(getLevel(), 0.5, 0.75, 1, 1.25, 1.5), area(s), single(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_shaco", "Poison double", Material.IRON_NUGGET, AbilitySlot.E,
                    new double[]{8, 8, 8, 8, 8}, 6, 0, DamageType.MAGICAL);
            resourceCost = 75;
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 70, 95, 120, 145, 170) + 0.80 * s.getBonusAD() + 0.60 * s.getFinalAP();
        }
        private double slow() { return Kit.at(getLevel(), 0.20, 0.225, 0.25, 0.275, 0.30); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity e = Kit.aimed(c, 6.9);
            if (e == null) { cancelCast(); stayHidden(c); Kit.msg(c, "Aucune cible", NamedTextColor.GRAY); return; }
            hiddenUntil = 0;
            double dmg = dmg(s) + (behind(c, e) ? lvl(15, 30) + 0.10 * s.getBonusAD() + 0.10 * s.getFinalAP() : 0);
            double slow = slow();
            Kit.homing(c, e, 15, Material.IRON_SWORD, () -> {
                Kit.magic(c, e, Kit.hpRatio(e) < 0.30 ? 1.5 * dmg : dmg);
                Kit.slow(e, slow, 60);
                Fx.cut(e, Material.LIME_STAINED_GLASS, 2); // poison
            });
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 0.8f, 1.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : quand ce sort est prêt, les attaques ralentissent de %.0f%% (2 s). Actif : dague de %.0f dégâts magiques, +50%% sous 30%% des PV, ralentit 3 s.",
                    100 * slow(), dmg(s));
        }
    }

    class R extends BaseAbility {
        private Summon clone;
        private long castAt;
        private boolean pending;
        R() {
            super("r_shaco", "Hallucination", Material.TOTEM_OF_UNDYING, AbilitySlot.R,
                    new double[]{100, 90, 80}, 0, 2.5, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double boom(ChampionStats s) { return Kit.at(getLevel(), 150, 225, 300) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            stayHidden(c);
            if (pending) { // le double obéit : il attaque l'ennemi visé
                deferCooldown();
                LivingEntity e = Kit.aimed(c, 15);
                if (clone != null && clone.alive() && e != null) { clone.focus(e); Fx.itemOn(e, Material.IRON_SWORD, 2.7, 0.7, 20); Kit.msg(c, "🃏 Le double attaque la cible", NamedTextColor.GOLD); }
                else Kit.msg(c, "Vise un ennemi pour diriger le double", NamedTextColor.GRAY);
                return;
            }
            deferCooldown(); overrideCost(0);
            pending = true; castAt = System.currentTimeMillis();
            double boom = boom(s), area = Kit.at(getLevel(), 10, 20, 30) + 0.10 * s.getFinalAP(),
                    single = Kit.at(getLevel(), 25, 50, 75) + 0.15 * s.getFinalAP();
            Kit.untargetable(c, 10);
            Stealth.invisible(c, 10);
            Fx.sphere(c.getLocation().add(0, 1, 0), 1.6, SMOKE, 14);
            Fx.scatter(c.getLocation(), 2, MAGIC, 12);
            Kit.sound(c, Sound.ENTITY_WITCH_CELEBRATE, 1f, 0.8f);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) { finish(c, s); return; }
                stayHidden(c);
                Location at = c.getLocation();
                Fx.wave(at, 1.8, SMOKE, 7); // même bouffée pour les deux : impossible de deviner le vrai
                Kit.blinkTo(c, at.clone().add(Kit.facing(c).multiply(1.2)));
                // Le double subit 50 % de dégâts en plus : PV divisés par 1,5
                clone = Summon.of(c, at, Zombie.class, c.getName()).hp(s.getFinalMaxHP() / 1.5)
                        .resist(s.getFinalArmor(), s.getFinalMagicResist())
                        .attack(0.60 * s.getFinalAD(), s.getFinalAttackSpeed(), 2.55, DmgType.PHYSICAL)
                        .life(360).speed(1.4).aggro(12)
                        .onEnd(pet -> { explode(c, pet.location(), boom, area, single); finish(c, s); }).spawn();
                disguise(c, (Zombie) clone.mob());
            });
        }
        private void disguise(Player c, Zombie z) {
            z.setShouldBurnInDay(false);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta m) { m.setOwningPlayer(c); head.setItemMeta(m); }
            var eq = z.getEquipment();
            eq.setHelmet(head);
            eq.setChestplate(c.getInventory().getChestplate());
            eq.setLeggings(c.getInventory().getLeggings());
            eq.setBoots(c.getInventory().getBoots());
            eq.setItemInMainHand(new ItemStack(Material.IRON_SWORD));
            eq.setHelmetDropChance(0); eq.setChestplateDropChance(0); eq.setLeggingsDropChance(0);
            eq.setBootsDropChance(0); eq.setItemInMainHandDropChance(0);
        }
        private void explode(Player c, Location at, double boom, double area, double single) {
            if (!c.isOnline() || !Kit.hasChampion(c) || !c.getWorld().equals(at.getWorld())) return;
            Fx.explode(at, 2.5, SMOKE, Material.PURPLE_CONCRETE);
            at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1.3f);
            var hits = Kit.enemies(c, at, 2.5);
            for (var e : hits) Kit.magic(c, e, boom);
            scare(at, hits, 20);
            // Trois mini-boîtes, prêtes 0,15 s plus tard : tirent pendant 5 s
            for (int i = 0; i < 3; i++) {
                double a = Math.toRadians(120 * i);
                pop(at.clone().add(-1.3 * Math.sin(a), 0, 1.3 * Math.cos(a)), 120 * i, 0.6, 103);
            }
            Kit.later(3, () -> Kit.zone(c, at, 3, 100, 10, SMOKE, l -> {
                for (var e : l) Kit.magic(c, e, l.size() == 1 ? single : area);
            }));
        }
        private void finish(Player c, ChampionStats s) {
            pending = false; clone = null;
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - castAt) / 1000.0); // la recharge court depuis le lancer
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Disparaît 0,5 s et crée un double (18 s) qui inflige 60%% des dégâts d'attaque. À sa mort il explose : %.0f dégâts magiques, peur 1 s et mini-boîtes. Relance : désigne sa cible.", boom(s));
        }
    }
}
