package fr.lolmc.champion.impl.top;

import fr.lolmc.champion.kit.Stealth;
import java.util.UUID;
import java.util.Set;
import java.util.HashSet;
import java.util.List;
import org.bukkit.util.Vector;
import org.bukkit.Location;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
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
    private Fx.Model quills;                // piques dressées sur le dos tant que le E est prêt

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

    private static final List<Part> QUILLS = List.of(
            new Part(Material.PURPLE_TERRACOTTA, 0, 1.7, -0.6, 0.14, 0.14, 0.9, 0.7), new Part(Material.PURPLE_TERRACOTTA, 0.3, 1.45, -0.6, 0.12, 0.12, 0.8, 0.45),
            new Part(Material.PURPLE_TERRACOTTA, -0.3, 1.45, -0.6, 0.12, 0.12, 0.8, 0.45), new Part(Material.BONE_BLOCK, 0.18, 1.1, -0.6, 0.1, 0.1, 0.7, 0.2),
            new Part(Material.BONE_BLOCK, -0.18, 1.1, -0.6, 0.1, 0.1, 0.7, 0.2));
    /** Demi-mâchoire : {@code s} = -1 pour celle du haut (dents vers le bas), 1 pour celle du bas. */
    private static List<Part> jaw(int s) {
        Material gum = Material.PURPLE_TERRACOTTA, tooth = Material.BONE_BLOCK;
        return List.of(new Part(gum, 0, 0, 0, 1.7, 0.35, 1.5), new Part(gum, 0, -0.2 * s, 0, 1.2, 0.3, 1.0),
                new Part(tooth, 0.7, 0.4 * s, 0.6, 0.22, 0.6, 0.22), new Part(tooth, -0.7, 0.4 * s, 0.6, 0.22, 0.6, 0.22),
                new Part(tooth, 0.25, 0.35 * s, 0.68, 0.18, 0.45, 0.18), new Part(tooth, -0.25, 0.35 * s, 0.68, 0.18, 0.45, 0.18),
                new Part(tooth, 0.7, 0.35 * s, -0.4, 0.2, 0.45, 0.2), new Part(tooth, -0.7, 0.35 * s, -0.4, 0.2, 0.45, 0.2));
    }
    /** Gueule géante qui se referme sur la cible en 5 ticks. */
    private void chomp(Player c, LivingEntity t) {
        double size = 1 + Math.min(0.6, feast * 0.05), yaw = c.getLocation().getYaw() + 180;
        Fx.Model up = Fx.model(t.getLocation().add(0, 3.4, 0), yaw, size, 14, jaw(-1)), low = Fx.model(t.getLocation().add(0, -1.2, 0), yaw, size, 14, jaw(1));
        Kit.repeat(0, 1, 10, i -> {
            double gap = i >= 4 ? 0.55 : 2.2 - 0.4 * i;
            if (!t.isValid()) { up.remove(); low.remove(); return; }
            Location at = t.getLocation().add(0, 1.1, 0);
            up.move(at.clone().add(0, gap * size, 0)); low.move(at.subtract(0, gap * size, 0));
        });
    }
    private void dropQuills() { if (quills != null) { quills.remove(); quills = null; } }

    // Passif Carnivore
    private void devour(Player c) {
        Fx.rise(c, Material.RED_STAINED_GLASS, 6);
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
    @Override public void onTick(Player self) {
        updateRange();
        if (!spikesReady() || Stealth.is(self)) dropQuills();
    }
    @Override public void onDeath(Player self, Player killer) { spikes = 0; dropQuills(); }

    class AA extends BasicAttackAbility {
        AA() { super("chogath", Material.BONE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!spikesReady()) return;
            if (--spikes == 0) dropQuills();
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
            Location at = Kit.ground(c, 9.5);
            Kit.slow(c, 0.95, 10); // 0,5 s de lancer, immobile
            Kit.sound(c, Sound.BLOCK_ROOTED_DIRT_BREAK, 1f, 0.5f);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                for (int a = 0; a < 360; a += 72) Fx.crack(at, new Vector(1, 0, 0).rotateAroundY(Math.toRadians(a)), 2.4, Material.PURPLE_TERRACOTTA, 5);
                Kit.blast(c, at, 2.5, 13, Material.DRIPSTONE_BLOCK, hit -> { // éclate 0,627 s après le lancer
                    Fx.spikes(at, 2.3, 16, Material.PURPLE_TERRACOTTA, 14);
                    at.getWorld().playSound(at, Sound.BLOCK_POINTED_DRIPSTONE_LAND, 1.2f, 0.5f);
                    for (var e : hit) {
                        Kit.magic(c, e, dmg);
                        if (!Kit.alive(e)) continue;
                        Kit.knockup(e, 20);
                        Kit.later(20, () -> { if (Kit.alive(e)) Kit.slow(e, 0.60, 30); });
                    }
                });
            });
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
            Fx.rise(c, Material.PURPLE_STAINED_GLASS, 8);
            Kit.later(10, () -> {
                if (!Kit.alive(c)) return;
                for (var e : Kit.cone(c, 6.5, 60)) {
                    Kit.magic(c, e, dmg);
                    if (Kit.isChampion(e)) Kit.silence(e, silence);
                    Kit.impact(e, Material.PURPLE_STAINED_GLASS);
                }
                Location mouth = c.getLocation().add(0, 1.2, 0); Vector dir = Kit.facing(c);
                Kit.repeat(0, 2, 4, i -> Fx.slash(mouth, dir, 1.7 + 1.6 * i, 60, i % 2 == 0 ? Material.PURPLE_STAINED_GLASS : Material.MAGENTA_STAINED_GLASS)); // onde sonore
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
            dropQuills();
            quills = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1, 122, QUILLS);
            quills.ride(c, 1, 120);
            fr.lolmc.LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
            Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 0.6f);
        }
        void fire(Player c, ChampionStats s, LivingEntity target) {
            double half = 1.7 + 0.8 * Math.min(1, feastRange() / 75); // s'élargit avec la taille
            Location from = c.getLocation();
            Vector dir = Kit.toward(from, target.getLocation());
            Set<UUID> hit = new HashSet<>();
            Kit.repeat(0, 1, 9, i -> { // la rangée de piques avance à 14,75 blocs/s
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                double front = Math.min(6.5, (i + 1) * 0.7375);
                if (i % 2 == 0) Fx.spikes(from.clone().add(dir.clone().multiply(front - 0.2)), half * 0.9, 5, i % 4 == 0 ? Material.PURPLE_TERRACOTTA : Material.BONE_BLOCK, 2);
                for (var e : Kit.inLine(c, from, dir, front, half)) if (hit.add(e.getUniqueId())) pierce(c, s, e);
                if ((i == 8 || Kit.flatDistance(from, target.getLocation()) <= front) && hit.add(target.getUniqueId())) pierce(c, s, target);
            });
            Kit.sound(c, Sound.BLOCK_POINTED_DRIPSTONE_LAND, 0.9f, 0.8f);
        }
        private void pierce(Player c, ChampionStats s, LivingEntity e) {
            if (!Kit.alive(e)) return;
            double hp = pct() * Kit.maxHp(e), base = flat(s);
            if (Kit.isMonster(e)) { hp = Math.min(200, hp); base = Kit.at(getLevel(), 110, 160, 210, 260, 310) + 0.30 * s.getFinalAP(); }
            Kit.magic(c, e, base + hp);
            Kit.slowDecaying(e, Kit.at(getLevel(), 0.30, 0.35, 0.40, 0.45, 0.50), 30);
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
            chomp(c, target);
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                if (!Kit.alive(target) || fr.lolmc.util.Untargetable.is(target)) { // cible perdue : sort rendu
                    resetCooldown(c); Kit.resource(c, getResourceCost()); return;
                }
                boolean champion = Kit.isChampion(target), big = champion || Kit.isEpic(target);
                Kit.pure(c, target, champion ? dmg(s) : 1200 + common(s));
                Fx.scatter(target.getLocation().add(0, 0.6, 0), 1.6, Material.REDSTONE_BLOCK, 12);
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
