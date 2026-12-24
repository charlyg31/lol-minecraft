package fr.lolmc.champion.impl.support;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.game.MinionManager;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.Balance;
import fr.lolmc.util.DamageUtil;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Morgana, valeurs du wiki LoL. */
public final class Morgana extends BaseChampion {

    private static final Material SHADOW = Material.PURPLE_STAINED_GLASS, DARK = Material.BLACK_STAINED_GLASS;
    /** Sphère d'ombre : noyau noir, gaine violette et traîne. */
    private static final List<Fx.Part> SPHERE = List.of(
            new Fx.Part(Material.CRYING_OBSIDIAN, 0, 0, 0, 0.6, 0.6, 0.6, 0.78), new Fx.Part(SHADOW, 0, 0, 0, 1.1, 1.1, 1.1, 0.4),
            new Fx.Part(DARK, 0, 0, -0.9, 0.7, 0.7, 0.9), new Fx.Part(SHADOW, 0, 0, -1.6, 0.4, 0.4, 0.8));
    /** Ailes déchues, dans le dos. */
    private static final List<Fx.Part> WINGS = List.of(
            new Fx.Part(Material.BLACK_CONCRETE, 0.8, 1.9, -0.45, 1.3, 0.15, 0.12), new Fx.Part(Material.BLACK_CONCRETE, -0.8, 1.9, -0.45, 1.3, 0.15, 0.12),
            new Fx.Part(SHADOW, 0.5, 1.35, -0.5, 0.45, 1.1, 0.06, 0.2), new Fx.Part(SHADOW, -0.5, 1.35, -0.5, 0.45, 1.1, 0.06, 0.2),
            new Fx.Part(SHADOW, 0.95, 1.45, -0.5, 0.4, 0.9, 0.06, 0.2), new Fx.Part(SHADOW, -0.95, 1.45, -0.5, 0.4, 0.9, 0.06, 0.2),
            new Fx.Part(DARK, 1.4, 1.6, -0.5, 0.4, 0.65, 0.06, 0.2), new Fx.Part(DARK, -1.4, 1.6, -0.5, 0.4, 0.65, 0.06, 0.2));

    private Fx.Model wings;

    public Morgana() {
        super("morgana", "Morgana", ChampionRole.SUPPORT,
                new ChampionStats(630, 56, 0, 25, 30, 0.625, 0, 335, 4.5, 5.5));
        getStats().setGrowthStats(104, 3.5, 4.2, 1.3, 0.0153, 0.4);
        setLolAttackRange(450);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(5.5, ResourceSystem.ResourceType.MANA, 340, 60, 11, 0.4);
    }

    @Override public void onTick(Player c) { if (wings != null && Stealth.is(c)) dropWings(); }
    @Override public void onDeath(Player c, Player killer) { dropWings(); }
    private void dropWings() { if (wings != null) { wings.remove(); wings = null; } }

    /**
     * Passif Siphon d'âme : les dégâts des sorts sur les champions, gros sbires et monstres soignent
     * de 18 % ; chaque déclenchement retire 5 % de la recharge totale du W.
     */
    private void siphon(Player c, LivingEntity t, double dmg) {
        String type = MinionManager.getMinionTypeTag(t);
        if (!(t instanceof Player) && !Kit.isMonster(t) && !"cannon".equals(type) && !"super".equals(type)) return;
        if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
        getHPSystem().heal(dmg * 0.18);
        BaseAbility w = getAbility(2);
        w.reduceCooldown(c, 0.05 * w.getCurrentCooldown(getStats()));
    }

    class AA extends BasicAttackAbility {
        AA() { super("morgana", Material.PURPLE_DYE, 5.5f, DamageType.MAGICAL); }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_morgana", "Filet des Ombres", Material.LEAD, AbilitySlot.Q,
                    new double[]{10, 10, 10, 10, 10}, 13, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{50, 55, 60, 65, 70};
            previewLine(13, 1.4);
        }
        private double dmg(ChampionStats s) {
            return Balance.base("q_morgana", new double[]{80, 135, 190, 245, 300})[getLevel() - 1] + s.getFinalAP() * Balance.ratio("q_morgana", "ap", 0.9);
        }
        private double seconds() { return Kit.at(getLevel(), 2, 2.25, 2.5, 2.75, 3); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location from = c.getEyeLocation();
            Vector dir = from.getDirection();
            double dmg = dmg(s);
            int ticks = (int) (seconds() * 20);
            Kit.sound(c, Sound.ENTITY_WITHER_SHOOT, 0.6f, 0.7f);
            Fx.Model ball = Fx.model(from, from.getYaw(), 1, 26, SPHERE);
            ball.pose(from.getYaw(), from.getPitch(), 1, 1);
            Kit.repeat(0, 1, 23, i -> ball.move(from.clone().add(dir.clone().multiply(0.6 * (i + 1)))));
            Kit.shotFrom(c, from, dir, 13, 0.7, 12, false, null, null, e -> {
                DamageUtil.abilityDamageMagicEntity(c, e, dmg);
                siphon(c, e, dmg);
                Kit.root(e, ticks);
                if (e instanceof Player p) Kit.msg(p, "🕸 Enraciné !", NamedTextColor.DARK_PURPLE);
                Fx.scatter(e.getLocation(), 1.2, Material.CRYING_OBSIDIAN, 8);
                if (!Kit.alive(e)) return;
                Fx.ringOn(e, 0.9, SHADOW, ticks);   // liens d'ombre à ses pieds et autour de lui
                Fx.spikes(e.getLocation(), 0.9, 6, Material.CRYING_OBSIDIAN, ticks - 8);
                e.getWorld().playSound(e.getLocation(), Sound.BLOCK_CHAIN_PLACE, 1f, 0.6f);
            }, (hits, end) -> {
                ball.remove();
                if (hits.isEmpty()) Kit.msg(c, "🕸 Entrave manquée", NamedTextColor.GRAY);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Sphère d'ombre : %.0f dégâts magiques au premier ennemi, immobilisé %.2f s.", dmg(s), seconds());
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_morgana", "Emprisonnement Torturé", Material.NETHERRACK, AbilitySlot.W,
                    new double[]{12, 12, 12, 12, 12}, 9, 2.8, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 80, 90, 100, 110};
            previewCircle(9, 2.8);
        }
        private double tick(ChampionStats s) { return Kit.at(getLevel(), 9, 15.5, 22, 28.5, 35) + 0.10 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 9);
            int[] n = {0};
            at.getWorld().playSound(at, Sound.BLOCK_SOUL_SAND_BREAK, 1.2f, 0.5f);
            Fx.crack(at.clone().subtract(2.6, 0, 0), new Vector(1, 0, 0), 5.2, Material.CRYING_OBSIDIAN, 90); // sol profané
            Fx.crack(at.clone().subtract(0, 0, 2.6), new Vector(0, 0, 1), 5.2, Material.CRYING_OBSIDIAN, 90);
            Kit.zone(c, at, 2.8, 100, 10, SHADOW, l -> { // un coup au lancer puis toutes les 0,5 s
                if (n[0]++ % 2 == 0) Fx.spikes(at, 2.5, 7, DARK, 10); // griffes d'ombre
                for (LivingEntity e : l) {
                    double dmg = tick(s) * (2 - Math.clamp(Kit.hpRatio(e), 0, 1)) * (Kit.isMonster(e) ? 1.70 : 1); // jusqu'à x2 selon les PV manquants
                    Kit.magic(c, e, dmg);
                    siphon(c, e, dmg);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Zone de 5 s : %.0f dégâts magiques toutes les 0,5 s, jusqu'au double selon les PV manquants. "
                    + "Passif : les sorts soignent de 18%% de leurs dégâts et réduisent cette recharge de 5%%.", tick(s));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_morgana", "Bouclier Noir", Material.BLACK_STAINED_GLASS, AbilitySlot.E,
                    new double[]{26, 23.5, 21, 18.5, 16}, 8, 0, DamageType.TRUE);
            resourceCost = 80;
        }
        private double shield(ChampionStats s) { return Kit.at(getLevel(), 100, 155, 210, 265, 320) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player dest = Kit.aimedAllyOrSelf(c, 8.65);
            double shield = shield(s);
            ChampionStats st = Kit.stats(dest);
            st.addMagicShield(shield);
            fr.lolmc.item.ItemEffects.onAllyHealShield(c, dest, 0, shield);
            LolPlugin.getInstance().getCCManager().grantSpellShieldImmunity(dest, 5000L); // tant que le bouclier tient
            Kit.later(100, () -> st.addMagicShield(-shield));
            // La bulle disparaît dès que le bouclier cède
            List<Display> bubble = new ArrayList<>(Fx.itemOn(dest, DARK, 1, 1.9, 100));
            bubble.addAll(Fx.ringOn(dest, 1, SHADOW, 100));
            Fx.rise(dest, Material.CRYING_OBSIDIAN, 8);
            Kit.repeat(2, 2, 49, i -> { if (st.getMagicShield() <= 0) Fx.clear(bubble); });
            Kit.msg(dest, "🛡 Bouclier noir (" + (int) shield + ")", NamedTextColor.DARK_GRAY);
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f contre la magie sur un allié (ou soi) pendant 5 s ; insensible aux contrôles tant qu'il tient.", shield(s));
        }
    }

    class R extends BaseAbility {
        /** Distance de rupture des chaînes (1050 unités + rayons) et portée d'accroche (625 + rayons). */
        private static final double BREAK = 11.8, LATCH = 6.9;
        R() {
            super("r_morgana", "Chaînes de la Corruption", Material.IRON_NUGGET, AbilitySlot.R,
                    new double[]{120, 110, 100}, 0, 6.25, DamageType.MAGICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 275, 350) + s.getFinalAP() * Balance.ratio("r_morgana", "ap", 0.8); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location from = c.getLocation().clone();
            if (Kit.enemyChampions(c, from, 6.4).isEmpty()) {
                cancelCast(); Kit.msg(c, "⛓ Aucun champion ennemi proche", NamedTextColor.GRAY); return;
            }
            double dmg = dmg(s), haste = Kit.at(getLevel(), 0.20, 0.40, 0.60);
            int stun = (int) Kit.at(getLevel(), 30, 35, 40);
            Kit.slow(c, 0.95, 7);
            Kit.ring(from, LATCH, SHADOW, 7);
            dropWings();
            wings = Fx.model(from, from.getYaw(), 0.2, 70, WINGS);
            wings.ride(c, 1.2, 67);
            Kit.sound(c, Sound.ENTITY_WITHER_SPAWN, 0.5f, 1.4f);
            Kit.later(7, () -> { // 0,35 s d'incantation
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                List<Player> chained = new ArrayList<>();
                for (Player e : Kit.enemyChampions(c, from, LATCH)) {
                    if (!Kit.alive(e)) continue;
                    Kit.magic(c, e, dmg);
                    siphon(c, e, dmg);
                    if (!Kit.alive(e)) continue;
                    Kit.slow(e, 0.20, 60);
                    Kit.reveal(c, e, 60);
                    Kit.msg(e, "⛓ Enchaîné ! Éloigne-toi (3 s)", NamedTextColor.DARK_PURPLE);
                    chained.add(e);
                }
                Fx.wave(from, LATCH, SHADOW, 9);
                if (chained.isEmpty()) { dropWings(); return; }
                Kit.speed(c, haste, 60);
                Kit.repeat(0, 5, 13, i -> hold(c, chained, i, dmg, stun));
            });
        }
        /** Toutes les 0,25 s : une chaîne trop étirée se rompt pour de bon ; à 3 s, les autres étourdissent. */
        private void hold(Player c, List<Player> chained, int i, double dmg, int stun) {
            if (chained.isEmpty()) return;
            boolean over = !Kit.alive(c) || !Kit.hasChampion(c);
            chained.removeIf(e -> over || !Kit.alive(e) || !e.getWorld().equals(c.getWorld()) || e.getLocation().distance(c.getLocation()) > BREAK);
            if (chained.isEmpty()) { dropWings(); return; }
            if (i < 12) {
                for (Player e : chained) {
                    Fx.link(c, e, i % 2 == 0 ? SHADOW : Material.CRYING_OBSIDIAN, 0.2, 6);
                    if (i == 8) Fx.itemOn(e, Material.CRYING_OBSIDIAN, 2.6, 0.7, 20); // dernière seconde
                }
                if (i % 4 == 0) Kit.sound(c, Sound.BLOCK_CHAIN_STEP, 1f, 0.6f);
                return;
            }
            for (Player e : chained) {
                Kit.magic(c, e, dmg);
                siphon(c, e, dmg);
                Fx.explode(e.getLocation(), 1.5, SHADOW, Material.CRYING_OBSIDIAN);
                if (!Kit.alive(e)) continue;
                Kit.stun(e, stun);
                Fx.spikes(e.getLocation(), 1, 6, Material.CRYING_OBSIDIAN, stun - 8);
                Kit.msg(e, "⛓ Étourdi !", NamedTextColor.DARK_PURPLE);
            }
            c.getWorld().playSound(c.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.8f, 0.6f);
            dropWings();
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Enchaîne les champions proches : %.0f dégâts magiques et ralentit de 20%% ; après 3 s, ceux qui n'ont pas rompu "
                    + "leur chaîne subissent encore %.0f et sont étourdis %.2f s.", dmg(s), dmg(s), Kit.at(getLevel(), 1.5, 1.75, 2));
        }
    }
}
