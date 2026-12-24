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

/** Cho'Gath, valeurs du wiki LoL. */
public final class ChoGath extends BaseChampion {

    private int feast = 0, smallFeast = 0;  // cumuls de Festin (6 au plus sur sbires et petits monstres)
    private double feastHp = 0;             // PV bonus déjà accordés par Festin
    private int spikes = 0;                 // attaques à piques restantes
    private long spikesUntil = 0;

    public ChoGath() {
        super("chogath", "Cho'Gath", ChampionRole.TOP,
                new ChampionStats(644, 69, 0, 38, 32, 0.658, 0, 345, 1.25, 9));
        getStats().setGrowthStats(94, 4.2, 4.5, 2.05, 0.0144, 0.85);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(9, ResourceSystem.ResourceType.MANA, 270, 60, 7.2, 0.45);
    }

    // Passif Carnivore
    private void devour(Player c) {
        Kit.heal(c, c, Kit.byLevel(c, 18, 52));
        Kit.resource(c, Kit.byLevel(c, 4.72, 9.48));
    }
    @Override public void onUnitKill(Player self, LivingEntity victim) { devour(self); }
    @Override public void onTakedown(Player self, Player victim, boolean kill) { if (kill) devour(self); }

    private boolean spikesReady() { return spikes > 0 && System.currentTimeMillis() < spikesUntil; }
    private double feastRange() { return Math.min(75, feast * Kit.at(getLevelSystem().getAbilityRank(4), 4.7, 6.2, 7.7)); }
    private void updateRange() { setLolAttackRange(125 + feastRange() + (spikesReady() ? 50 : 0)); }

    /** Met les PV bonus de Festin à jour (cumuls ou rang changés). */
    private void updateFeast() {
        double want = feast * Kit.at(getLevelSystem().getAbilityRank(4), 80, 120, 160), gain = want - feastHp;
        if (gain == 0) return;
        feastHp = want;
        getStats().addBonusHP(gain);
        if (gain > 0) getHPSystem().setCurrentHP(getHPSystem().getCurrentHP() + gain);
    }
    @Override public void onAbilityRanksChanged() { updateFeast(); updateRange(); }
    @Override public void onTick(Player self) { updateRange(); }

    class AA extends BasicAttackAbility {
        AA() { super("chogath", Material.BONE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!spikesReady()) return;
            spikes--;
            ((E) getAbility(3)).fire(c, s, t);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_chogath", "Rupture", Material.POINTED_DRIPSTONE, AbilitySlot.Q,
                    new double[]{6}, 9.5, 2.5, DamageType.MAGICAL);
            resourceCost = 50;
            previewCircle(9.5, 2.5);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 135, 190, 245, 300) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Kit.blast(c, Kit.ground(c, 9.5), 2.5, 23, Material.DRIPSTONE_BLOCK, hit -> { // 0,5 s de lancer + 0,627 s
                for (var e : hit) {
                    Kit.magic(c, e, dmg);
                    if (!Kit.alive(e)) continue;
                    Kit.knockup(e, 20);
                    Kit.later(20, () -> { if (Kit.alive(e)) Kit.slow(e, 0.60, 30); });
                }
            });
            Kit.sound(c, Sound.BLOCK_ROOTED_DIRT_BREAK, 1f, 0.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Le sol éclate après un délai : %.0f dégâts magiques, projection en l'air 1 s puis ralentissement de 60%% (1,5 s).", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_chogath", "Cri sauvage", Material.GOAT_HORN, AbilitySlot.W,
                    new double[]{11, 10.5, 10, 9.5, 9}, 6.5, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 75, 80, 85, 90};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 130, 180, 230, 280) + 0.70 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            int silence = (int) Kit.at(getLevel(), 32, 34, 36, 38, 40);
            Kit.slow(c, 0.95, 10); // immobile pendant le lancer
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                for (var e : Kit.cone(c, 6.5, 60)) {
                    Kit.magic(c, e, dmg);
                    if (Kit.isChampion(e)) Kit.silence(e, silence);
                    Kit.impact(e, Material.PURPLE_STAINED_GLASS);
                }
                for (int a = -30; a <= 30; a += 15)
                    Kit.beam(c.getEyeLocation(), Kit.facing(c).rotateAroundY(Math.toRadians(a)), 6.5, Material.PURPLE_STAINED_GLASS, 6);
                Kit.sound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 0.7f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cri en cône : %.0f dégâts magiques ; les champions sont réduits au silence %.1f s.",
                    dmg(s), Kit.at(getLevel(), 1.6, 1.7, 1.8, 1.9, 2));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_chogath", "Piques vorpales", Material.PRISMARINE_SHARD, AbilitySlot.E,
                    new double[]{8, 7, 6, 5, 4}, 6.5, 0, DamageType.MAGICAL);
            resourceCost = 30;
        }
        private double pct() { return Kit.at(getLevel(), 0.025, 0.0285, 0.032, 0.0355, 0.039) + 0.005 * feast; }
        private double flat(ChampionStats s) { return Kit.at(getLevel(), 30, 50, 70, 90, 110) + 0.30 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            spikes = 3;
            spikesUntil = System.currentTimeMillis() + 6000;
            updateRange();
            fr.lolmc.LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 0.6f);
        }
        void fire(Player c, ChampionStats s, LivingEntity target) {
            double half = 1.7 + 0.8 * Math.min(1, feastRange() / 75); // s'élargit avec la taille
            var dir = Kit.toward(c.getLocation(), target.getLocation());
            var hit = Kit.inLine(c, c.getLocation(), dir, 6.5, half);
            if (!hit.contains(target)) hit.add(target);
            for (var e : hit) {
                if (!Kit.alive(e)) continue;
                double hp = pct() * Kit.maxHp(e), base = flat(s);
                if (Kit.isMonster(e)) { hp = Math.min(200, hp); base = Kit.at(getLevel(), 110, 160, 210, 260, 310) + 0.30 * s.getFinalAP(); }
                Kit.magic(c, e, base + hp);
                Kit.slowDecaying(e, Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50), 30);
            }
            Kit.beam(c.getLocation().add(0, 0.6, 0), dir, 6.5, Material.POINTED_DRIPSTONE, 5);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Les 3 prochaines attaques (6 s) lancent des piques : %.0f + %.1f%% des PV max en dégâts magiques et ralentissement.",
                    flat(s), pct() * 100);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_chogath", "Festin", Material.COOKED_BEEF, AbilitySlot.R,
                    new double[]{80, 70, 60}, 1.75, 0, DamageType.TRUE);
            resourceCost = 100;
        }
        private double common(ChampionStats s) { return 0.50 * s.getFinalAP() + 0.10 * s.getBonusHP(); }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 300, 475, 650) + common(s); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 2.4 + Math.min(0.25, feast * 0.025));
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible à dévorer", NamedTextColor.GRAY); return; }
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                if (!Kit.alive(target) || fr.lolmc.util.Untargetable.is(target)) { // cible perdue : sort rendu
                    resetCooldown(c); Kit.resource(c, getResourceCost()); return;
                }
                boolean champion = Kit.isChampion(target), big = champion || Kit.isEpic(target);
                Kit.pure(c, target, champion ? dmg(s) : 1200 + common(s));
                Kit.impact(target, Material.REDSTONE_BLOCK);
                Kit.sound(c, Sound.ENTITY_GENERIC_EAT, 1f, 0.5f);
                if (Kit.alive(target) && Kit.hp(target) > 0 || !big && smallFeast >= 6) return;
                if (!big) smallFeast++;
                feast++;
                updateFeast();
                updateRange();
                Kit.msg(c, "🍖 Festin : " + feast + " cumul(s)", NamedTextColor.DARK_PURPLE);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Dévore : %.0f dégâts bruts (%.0f aux sbires et monstres). Tuer donne un cumul permanent (%d) : +%.0f PV et de la portée.",
                    dmg(s), 1200 + common(s), feast, Kit.at(getLevel(), 80, 120, 160));
        }
    }
}
