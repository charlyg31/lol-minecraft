package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** LeBlanc, valeurs du wiki LoL. */
public final class LeBlanc extends BaseChampion {

    private record Mark(double damage, long until) {}
    private final Map<UUID, Mark> marks = new HashMap<>(); // Sceau de malveillance
    private int lastSpell = 1;                             // dernier sort de base, copié par Imitation
    private long mirrorReadyAt = 0;

    public LeBlanc() {
        super("leblanc", "LeBlanc", ChampionRole.MID,
                new ChampionStats(598, 55, 0, 22, 30, 0.658, 0, 340, 6.5, 7.5));
        getStats().setGrowthStats(108, 2.2, 4.2, 1.3, 0.015, 0.55);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.MANA, 400, 25, 8, 0.8);
    }

    @Override public void onAbilityCast(Player c, int slot) { if (slot >= 1 && slot <= 3) lastSpell = slot; }

    /** Image miroir : sous 40 % des PV, invisible 1 s et un double apparaît pendant 8 s. */
    @Override public void onDamageTaken(Player c, Player attacker, double taken, boolean ability) {
        long now = System.currentTimeMillis();
        if (now < mirrorReadyAt || Kit.hp(c) <= 0 || Kit.hpRatio(c) >= 0.40) return;
        mirrorReadyAt = now + 60_000;
        Stealth.invisible(c, 20);
        Vector dir = Kit.facing(c);
        Location goal = c.getLocation().add(dir.multiply(19));
        Summon clone = Summon.of(c, c.getLocation(), Zombie.class, c.getName())
                .hp(Kit.hp(c)).resist(getStats().getFinalArmor(), getStats().getFinalMagicResist()).life(160)
                .onTick(p -> p.mob().getPathfinder().moveTo(goal, 1.3)).spawn();
        if (clone.mob() instanceof Zombie z) z.setShouldBurnInDay(false);
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        if (head.getItemMeta() instanceof SkullMeta m) { m.setOwningPlayer(c); head.setItemMeta(m); }
        if (clone.mob().getEquipment() != null) clone.mob().getEquipment().setHelmet(head);
        Kit.msg(c, "🎭 Image miroir !", NamedTextColor.LIGHT_PURPLE);
    }

    /** Dégâts d'un sort : consomme le Sceau posé par un sort précédent. */
    private void strike(Player c, LivingEntity e, double dmg) {
        Mark m = marks.remove(e.getUniqueId());
        Kit.magic(c, e, dmg);
        if (m == null || m.until() < System.currentTimeMillis() || !Kit.alive(e)) return;
        Kit.magic(c, e, m.damage());
        Kit.impact(e, Material.PURPLE_STAINED_GLASS);
        Kit.sound(c, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1f, 0.8f);
    }

    class AA extends BasicAttackAbility {
        AA() { super("leblanc", Material.AMETHYST_SHARD, 6.55, DamageType.MAGICAL); }
    }

    /** Versions communes aux sorts de base et à Imitation. */
    abstract class Spell extends BaseAbility {
        private final Recast back = new Recast();
        private Location pad;
        private BlockDisplay padBlock;
        private long startedAt;
        private boolean flying = false;
        Spell(String id, String name, Material icon, AbilitySlot slot, double[] cd, double range) {
            super(id, name, icon, slot, cd, range, 0, DamageType.MAGICAL);
        }

        /** Renvoie faux sans cible. */
        protected boolean sigil(Player c, double dmg, double mark, boolean refund) {
            LivingEntity e = Kit.aimed(c, 7.65);
            if (e == null) { cancelCast(); Kit.msg(c, "Aucune cible visée", NamedTextColor.GRAY); return false; }
            double cost = getResourceCost();
            Kit.sound(c, Sound.ENTITY_EVOKER_CAST_SPELL, 0.8f, 1.5f);
            Kit.homing(c, e, 20, Material.AMETHYST_CLUSTER, () -> {
                if (!Kit.isEnemy(c, e)) return;
                double extra = Kit.isMinion(e) ? Kit.byLevel(c, 10, 146) : 0;
                strike(c, e, dmg + extra);
                if (Kit.alive(e)) marks.put(e.getUniqueId(), new Mark(mark, System.currentTimeMillis() + 3500));
                else if (refund) { Kit.resource(c, cost); reduceCooldown(c, getRemainingCooldown(c) * 0.30); }
            });
            return true;
        }

        protected boolean canReturn() { return flying || back.active(); }

        protected void distort(Player c, ChampionStats s, double dmg) {
            if (flying) { cancelCast(); return; }
            if (back.active()) {
                back.close();
                Kit.blinkTo(c, pad);
                Kit.sound(c, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
                deferCooldown();
                closePad(c, s);
                return;
            }
            flying = true; startedAt = System.currentTimeMillis();
            pad = c.getLocation().clone();
            padBlock = Kit.display(pad, Material.PURPLE_STAINED_GLASS, 1.2f, 0.1f);
            deferCooldown(); overrideCost(0);
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1f, 1.3f);
            Kit.dash(c, Kit.ground(c, 6), 14.5, () -> {
                if (!flying) return;
                flying = false;
                Kit.burst(c.getLocation(), Material.PURPLE_STAINED_GLASS, 2.4);
                for (var e : Kit.enemies(c, c.getLocation(), 2.4)) strike(c, e, dmg);
                back.open(80, () -> closePad(c, s));
            });
            Kit.later(30, () -> { if (flying) { flying = false; closePad(c, s); } }); // morte pendant la ruée
        }
        /** La recharge compte depuis le premier lancer. */
        private void closePad(Player c, ChampionStats s) {
            if (padBlock != null) { padBlock.remove(); padBlock = null; }
            clearCostOverride();
            triggerCooldown(c, s);
            reduceCooldown(c, (System.currentTimeMillis() - startedAt) / 1000.0);
        }

        protected void chains(Player c, double dmg, double snap) {
            Kit.sound(c, Sound.BLOCK_CHAIN_PLACE, 1f, 0.8f);
            Kit.shot(c, 9.5, 0.55, 17.5, false, Material.AMETHYST_SHARD, e -> {
                strike(c, e, dmg);
                if (!Kit.alive(e)) return;
                Kit.reveal(c, e, 60);
                boolean[] broken = {false};
                Kit.repeat(2, 2, 15, i -> {
                    if (broken[0]) return;
                    if (!Kit.alive(c) || !Kit.alive(e) || !Kit.isEnemy(c, e) || !c.getWorld().equals(e.getWorld())
                            || Kit.flatDistance(c.getLocation(), e.getLocation()) > 9.3) { broken[0] = true; return; } // 865 + rayon de collision
                    if (i % 3 == 0) {
                        Vector to = e.getLocation().toVector().subtract(c.getLocation().toVector());
                        if (to.lengthSquared() > 0.5) Kit.beam(c.getLocation().add(0, 1, 0), to, to.length(), Material.PURPLE_STAINED_GLASS, 6);
                    }
                    if (i < 14) return;
                    strike(c, e, snap);
                    if (Kit.alive(e)) Kit.root(e, 30);
                });
            }, null);
        }
    }

    class Q extends Spell {
        Q() {
            super("q_leblanc", "Sceau de malveillance", Material.AMETHYST_CLUSTER, AbilitySlot.Q, new double[]{6, 6, 6, 6, 6}, 7);
            resourceCost = 50;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 90, 115, 140, 165) + 0.35 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) { sigil(c, dmg(s), dmg(s), true); }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Orbe : %.0f dégâts magiques et marque la cible 3,5 s. Le prochain sort qui la touche fait exploser la marque : %.0f dégâts. Rembourse le mana si la cible meurt.", dmg(s), dmg(s));
        }
    }

    class W extends Spell {
        W() {
            super("w_leblanc", "Distorsion", Material.ENDER_PEARL, AbilitySlot.W, new double[]{15, 13.75, 12.5, 11.25, 10}, 6);
            resourceCosts = new double[]{60, 70, 80, 90, 100};
            previewCircle(6, 2.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 115, 155, 195, 235) + 0.90 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) { distort(c, s, dmg(s)); }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Ruée : %.0f dégâts magiques autour du point d'arrivée. Relance dans les 4 s : retour au point de départ.", dmg(s));
        }
    }

    class E extends Spell {
        E() {
            super("e_leblanc", "Chaînes éthérées", Material.LEAD, AbilitySlot.E, new double[]{14, 13.25, 12.5, 11.75, 11}, 9.5);
            resourceCost = 50;
            previewLine(9.5, 1.1);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 50, 70, 90, 110, 130) + 0.40 * s.getFinalAP(); }
        private double snap(ChampionStats s) { return Kit.at(getLevel(), 80, 120, 160, 200, 240) + 0.85 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) { chains(c, dmg(s), snap(s)); }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Chaîne : %.0f dégâts magiques au premier ennemi. S'il reste lié 1,5 s : %.0f dégâts et immobilisé 1,5 s.", dmg(s), snap(s));
        }
    }

    class R extends Spell {
        R() { super("r_leblanc", "Imitation", Material.ENDER_EYE, AbilitySlot.R, new double[]{45, 35, 25}, 7); }
        private double low(ChampionStats s) { return Kit.at(getLevel(), 70, 150, 230) + 0.40 * s.getFinalAP(); }
        private double high(ChampionStats s, double ap) { return Kit.at(getLevel(), 140, 300, 460) + ap * s.getFinalAP(); }
        private double jump(ChampionStats s) { return Kit.at(getLevel(), 150, 315, 480) + 0.90 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (canReturn() || lastSpell == 2) distort(c, s, jump(s));
            else if (lastSpell == 3) chains(c, low(s), high(s, 0.85));
            else sigil(c, low(s), high(s, 0.80), false);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Copie le dernier sort de base lancé. Sceau : %.0f puis %.0f. Distorsion : %.0f. Chaînes : %.0f puis %.0f dégâts magiques.",
                    low(s), high(s, 0.80), jump(s), low(s), high(s, 0.85));
        }
    }
}
