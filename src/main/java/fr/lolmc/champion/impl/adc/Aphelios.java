package fr.lolmc.champion.impl.adc;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.item.ItemEffects;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Aphelios et ses cinq armes, valeurs du wiki LoL. */
public final class Aphelios extends BaseChampion {

    private enum Weapon {
        CALIBRUM("Calibrum"), SEVERUM("Severum"), GRAVITUM("Gravitum"), INFERNUM("Infernum"), CRESCENDUM("Crescendum");
        final String label;
        Weapon(String label) { this.label = label; }
    }
    private static final int AMMO = 50;

    private Weapon main = Weapon.CALIBRUM, off = Weapon.SEVERUM;
    private final Deque<Weapon> queue = new ArrayDeque<>(List.of(Weapon.GRAVITUM, Weapon.INFERNUM, Weapon.CRESCENDUM));
    private final Map<Weapon, Integer> ammo = new EnumMap<>(Weapon.class);
    private final Map<Weapon, BaseAbility> weaponSpells = new EnumMap<>(Map.of(Weapon.CALIBRUM, getAbility(1)));
    private boolean assembling = false, striking = false;
    private long onslaughtUntil = 0;
    // Marques de Calibrum, ralentissements de Gravitum (vrai : renforcé par l'ultime), chakrams
    private final Stacks calibrum = new Stacks(10, 4500);
    private final Map<UUID, Double> calibrumBonus = new HashMap<>();
    private record Gravity(long until, boolean strong) {}
    private final Map<UUID, Gravity> gravity = new HashMap<>();
    private int chakrams = 0;
    private long chakramsUntil = 0;
    private double overShield = 0;
    // Bonus achetés avec les points de compétence
    private int adRank = 0, asRank = 0, lethalityRank = 0;

    public Aphelios() {
        super("aphelios", "Aphelios", ChampionRole.ADC,
                new ChampionStats(600, 55, 0, 26, 33, 0.665, 0, 325, 5.5, 3.25));
        getStats().setGrowthStats(102, 2.3, 4.2, 1.1, 0.021, 0.55);
        setLolAttackRange(650); // commence avec Calibrum
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Moonshot());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(3.25, ResourceSystem.ResourceType.MANA, 348, 42, 6.5, 0.4);
    }

    /** Valeur selon le niveau du champion, maximale au niveau 13. */
    private double lv(double first, double last) {
        return first + (last - first) * (Math.min(13, getLevelSystem().getLevel()) - 1) / 12.0;
    }

    /** Les points de compétence donnent des statistiques : Q AD, W vitesse d'attaque, E létalité. */
    @Override public void onAbilityRanksChanged() {
        int q = getLevelSystem().getAbilityRank(1), w = getLevelSystem().getAbilityRank(2), e = getLevelSystem().getAbilityRank(3);
        getStats().addBonusAD(4 * (q - adRank)); adRank = q;
        getStats().addBonusAttackSpeed(0.09 * (w - asRank)); asRank = w;
        getStats().addBonusLethality(4.5 * (e - lethalityRank)); lethalityRank = e;
    }

    // ── Armes ──

    private int ammo(Weapon w) { return ammo.getOrDefault(w, AMMO); }

    private void equip(Player c) {
        BaseAbility q = weaponSpells.computeIfAbsent(main, w -> switch (w) {
            case CALIBRUM -> new Moonshot();
            case SEVERUM -> new Onslaught();
            case GRAVITUM -> new BindingEclipse();
            case INFERNUM -> new Duskwave();
            case CRESCENDUM -> new Sentry();
        });
        q.setLevel(getLevelSystem().getAbilityRank(1));
        setAbility(1, q);
        setLolAttackRange(main == Weapon.CALIBRUM ? 650 : 550);
        if (c.isOnline()) { refreshSlot(c, 1); showWeapons(c); }
    }
    private void showWeapons(Player c) {
        StringBuilder next = new StringBuilder();
        for (Weapon w : queue) next.append(next.isEmpty() ? "" : ", ").append(w.label);
        Kit.msg(c, String.format("🌙 %s (%d) | %s (%d) | ensuite : %s", main.label, ammo(main), off.label, ammo(off), next), NamedTextColor.AQUA);
    }
    private void spend(Player c, int n) {
        if (assembling) return;
        int left = Math.max(0, ammo(main) - n);
        ammo.put(main, left);
        if (left > 0) { if (left <= 10) Kit.msg(c, "🌙 " + main.label + " : " + left, NamedTextColor.YELLOW); return; }
        // Arme vide : Alune en assemble une autre en 1 s
        assembling = true;
        Kit.disarm(c, 20);
        Kit.later(20, () -> {
            ammo.put(main, AMMO);
            queue.addLast(main);
            main = queue.pollFirst();
            assembling = false;
            equip(c);
            BaseAbility q = getAbility(1);
            if (q.getRemainingCooldown(c) < 1.5) {
                q.triggerCooldown(c, getStats());
                q.reduceCooldown(c, Math.max(0, q.getRemainingCooldown(c) - 1.5));
            }
        });
    }

    private double chakramBonus() {
        if (System.currentTimeMillis() > chakramsUntil) chakrams = 0;
        return 1.46 * chakrams / 20.0;
    }
    private void addChakrams(int n) {
        chakramBonus(); // oublie les chakrams expirés
        chakrams = Math.min(20, chakrams + n);
        chakramsUntil = System.currentTimeMillis() + 5000;
    }

    /** Effet propre à l'arme après un coup ; {@code ability} : coup porté par une compétence. */
    private void weaponEffect(Player c, LivingEntity t, Weapon w, double dmg, boolean ability) {
        switch (w) {
            case CALIBRUM -> { if (ability) { calibrum.add(t); Kit.reveal(c, t, 90); } }
            case SEVERUM -> { } // soin : voir onDamageDealt et strike
            case GRAVITUM -> {
                Kit.slow(t, 0.30, 14);
                Kit.slow(t, 0.15, 50);
                gravity(t, false);
            }
            case INFERNUM -> {
                for (var e : Kit.inLine(c, t.getLocation(), Kit.toward(c.getLocation(), t.getLocation()), 4.5, 1.5))
                    if (!e.equals(t)) Kit.phys(c, e, dmg * (Kit.isMinion(e) ? lv(0.23, 0.30) : lv(0.75, 1.0)));
                Kit.impact(t, Material.BLUE_STAINED_GLASS);
            }
            case CRESCENDUM -> {
                if (ability) addChakrams(1);
                else if (Kit.isChampion(t) && chakrams > 0) chakramsUntil = System.currentTimeMillis() + 5000;
            }
        }
    }
    private void gravity(LivingEntity t, boolean strong) {
        long now = System.currentTimeMillis();
        gravity.compute(t.getUniqueId(), (_, g) -> new Gravity(now + 2500, strong || g != null && g.strong() && g.until() > now));
    }
    /** Coup d'arme porté par une compétence, avec l'effet de l'arme. */
    private void strike(Player c, LivingEntity t, Weapon w, double dmg) {
        if (!Kit.alive(t) || !Kit.isEnemy(c, t)) return;
        if (w == Weapon.INFERNUM) dmg *= 1.10;
        if (w == Weapon.CRESCENDUM) dmg *= 1 + chakramBonus();
        double before = Kit.hp(t);
        striking = true;
        try { Kit.phys(c, t, dmg); } finally { striking = false; }
        if (w == Weapon.SEVERUM) drain(c, Math.max(0, before - Kit.hp(t)) * lv(0.05, 0.20));
        weaponEffect(c, t, w, dmg, true);
    }
    /** Soin de Severum : l'excédent devient un bouclier. */
    private void drain(Player c, double amount) {
        double missing = Kit.missingHp(c);
        Kit.heal(c, c, amount);
        double room = lv(10, 140) + 0.06 * Kit.maxHp(c) - overShield, extra = Math.min(room, amount - missing);
        if (extra < 1) return;
        overShield += extra;
        Kit.shield(c, c, extra, 600);
        Kit.later(600, () -> overShield -= extra);
    }

    @Override public void onDamageDealt(Player self, LivingEntity t, double dealt, boolean ability) {
        if (!ability && !striking && main == Weapon.SEVERUM) drain(self, dealt * lv(0.02, 0.08));
    }

    @Override public double basicAttackDamage(Player attacker, LivingEntity target, double ad, boolean crit) {
        double d = super.basicAttackDamage(attacker, target, ad, crit);
        return main == Weapon.INFERNUM ? d * 1.10 : main == Weapon.CRESCENDUM ? d * (1 + chakramBonus()) : d;
    }

    /** Marque de Calibrum : viser la cible tire à très longue portée avec l'arme secondaire. */
    @Override public void onTick(Player self) {
        if (assembling || System.currentTimeMillis() < onslaughtUntil) return;
        LivingEntity t = Kit.aimed(self, 18);
        if (t == null || calibrum.get(t) == 0) return;
        var aam = LolPlugin.getInstance().getAutoAttackManager();
        if (!aam.canAutoAttack(self)) return;
        aam.triggerCooldown(self);
        int n = calibrum.consume(t);
        Double extra = calibrumBonus.remove(t.getUniqueId());
        double bonus = n * (15 + 0.15 * getStats().getBonusAD()) + (extra == null ? 0 : extra);
        Weapon with = off == Weapon.CALIBRUM ? main : off; // jamais Calibrum : elle reposerait une marque
        Kit.homing(self, t, 30, Material.SPECTRAL_ARROW, () -> {
            strike(self, t, with, getStats().getFinalAD());
            if (Kit.alive(t)) Kit.phys(self, t, bonus);
        });
        Kit.sound(self, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 1.5f);
    }

    @Override public void onDeath(Player self, Player killer) { chakrams = 0; onslaughtUntil = 0; }

    class AA extends BasicAttackAbility {
        AA() { super("aphelios", Material.BOW, 6.8, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            weaponEffect(c, t, main, dmg, false);
            if (main == Weapon.CRESCENDUM) { // attaque de nouveau dès que le chakram revient
                double back = 0.2 + c.getLocation().distance(t.getLocation()) / (6 + 7.5 * s.getBonusAttackSpeedRatio());
                Kit.later((int) Math.ceil(back * 20), () -> {
                    if (Kit.alive(c) && main == Weapon.CRESCENDUM) LolPlugin.getInstance().getAutoAttackManager().resetAttackTimer(c);
                });
            }
            spend(c, 1);
        }
    }

    // ── Compétences des armes ──

    abstract class WeaponSpell extends BaseAbility {
        private final double cdFirst, cdLast;
        WeaponSpell(String id, String name, Material icon, double cdFirst, double cdLast, double range, DamageType type) {
            super(id, name, icon, AbilitySlot.Q, new double[]{cdFirst}, range, 0, type);
            this.cdFirst = cdFirst; this.cdLast = cdLast;
            resourceCost = 60;
        }
        @Override public double getCurrentCooldown(ChampionStats s) { return lv(cdFirst, cdLast) * (s == null ? 1 : s.getCooldownMultiplier()); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (assembling || !fire(c, s)) { cancelCast(); return; }
            spend(c, 10);
        }
        /** @return faux si la compétence ne part pas */
        abstract boolean fire(Player c, ChampionStats s);
    }

    class Moonshot extends WeaponSpell {
        Moonshot() { super("q_aphelios", "Calibrum : Tir lunaire", Material.SPYGLASS, 10, 8, 14.5, DamageType.PHYSICAL); previewLine(14.5, 1.2); }
        private double dmg(ChampionStats s) { return lv(80, 170) + lv(0.42, 0.60) * s.getBonusAD() + s.getFinalAP(); }
        @Override boolean fire(Player c, ChampionStats s) {
            double dmg = dmg(s);
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                Kit.shot(c, 14.5, 0.6, 18.5, false, Material.SPECTRAL_ARROW, e -> strike(c, e, Weapon.CALIBRUM, dmg), null);
                Kit.sound(c, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 1.4f);
            });
            return true;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tir lointain : %.0f dégâts physiques et une marque. Viser la cible marquée (18 blocs) tire avec l'arme secondaire.", dmg(s));
        }
    }

    class Onslaught extends WeaponSpell {
        Onslaught() { super("q2_aphelios", "Severum : Carnage", Material.REDSTONE_TORCH, 10, 8, 5.5, DamageType.PHYSICAL); }
        private int hits(ChampionStats s) { return Math.min(35, 6 + (int) (2 * s.getBonusAttackSpeedRatio())); }
        @Override boolean fire(Player c, ChampionStats s) {
            int n = hits(s), period = Math.max(1, 35 / n);
            Weapon second = off;
            onslaughtUntil = System.currentTimeMillis() + 1750;
            Kit.disarm(c, 35);
            Kit.speed(c, 0.25 + 0.10 * s.getFinalAP() / 100, 35);
            Kit.repeat(1, period, n, i -> {
                if (!Kit.alive(c) || !LolPlugin.getInstance().getCCManager().canAutoAttack(c.getUniqueId())) return;
                LivingEntity best = null;
                for (var e : Kit.enemies(c, c.getLocation(), 6.15)) {
                    if (!c.canSee(e)) continue;
                    if (best == null || Kit.isChampion(e) && !Kit.isChampion(best) || Kit.isChampion(e) == Kit.isChampion(best)
                            && e.getLocation().distance(c.getLocation()) < best.getLocation().distance(c.getLocation())) best = e;
                }
                if (best == null) return;
                double dmg = lv(0.20, 0.41) * s.getFinalAD();
                strike(c, best, i % 2 == 0 ? Weapon.SEVERUM : second, dmg);
                if (Kit.alive(best)) ItemEffects.applyOnHit(c, best, dmg, 0.25);
                Kit.impact(best, Material.RED_STAINED_GLASS);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.5f, 1.7f);
            });
            return true;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pendant 1,75 s : plus rapide, %d coups automatiques de %.0f dégâts physiques sur l'ennemi proche, en alternant les deux armes.", hits(s), lv(0.20, 0.41) * s.getFinalAD());
        }
    }

    class BindingEclipse extends WeaponSpell {
        BindingEclipse() { super("q3_aphelios", "Gravitum : Éclipse entravante", Material.CRYING_OBSIDIAN, 12, 10, 0, DamageType.MAGICAL); }
        private double dmg(ChampionStats s) { return lv(50, 140) + lv(0.32, 0.50) * s.getBonusAD() + 0.70 * s.getFinalAP(); }
        @Override boolean fire(Player c, ChampionStats s) {
            long now = System.currentTimeMillis();
            gravity.values().removeIf(g -> g.until() < now);
            Map<LivingEntity, Boolean> targets = new HashMap<>();
            for (var g : gravity.entrySet())
                if (org.bukkit.Bukkit.getEntity(g.getKey()) instanceof LivingEntity e && Kit.alive(e) && e.getWorld().equals(c.getWorld()))
                    targets.put(e, g.getValue().strong());
            if (targets.isEmpty()) { Kit.msg(c, "Aucun ennemi ralenti par Gravitum", NamedTextColor.GRAY); return false; }
            gravity.clear();
            double dmg = dmg(s);
            Kit.later(6, () -> {
                if (!Kit.alive(c)) return;
                targets.forEach((e, strong) -> {
                    if (!Kit.alive(e)) return;
                    Kit.magic(c, e, dmg);
                    Kit.root(e, strong ? 27 : 20);
                    Kit.burst(e.getLocation(), Material.PURPLE_STAINED_GLASS, 1);
                });
                Kit.sound(c, Sound.BLOCK_RESPAWN_ANCHOR_DEPLETE, 1f, 0.7f);
            });
            return true;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Tous les ennemis ralentis par Gravitum, où qu'ils soient : %.0f dégâts magiques et immobilisation de 1 s.", dmg(s));
        }
    }

    class Duskwave extends WeaponSpell {
        Duskwave() { super("q4_aphelios", "Infernum : Vague crépusculaire", Material.SOUL_CAMPFIRE, 8, 5, 6.5, DamageType.PHYSICAL); previewLine(6.5, 4); }
        private double dmg(ChampionStats s) { return lv(20, 110) + lv(0.15, 0.21) * s.getBonusAD() + 0.70 * s.getFinalAP(); }
        @Override boolean fire(Player c, ChampionStats s) {
            double dmg = dmg(s);
            Weapon second = off;
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                List<LivingEntity> hit = Kit.cone(c, 7.15, 40);
                for (var e : hit) { Kit.phys(c, e, dmg); Kit.impact(e, Material.BLUE_STAINED_GLASS); }
                Kit.beam(c.getLocation().add(0, 1, 0), Kit.facing(c), 6.5, Material.BLUE_STAINED_GLASS, 6);
                Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 0.7f);
                Kit.later(5, () -> {
                    if (!Kit.alive(c)) return;
                    for (var e : hit) if (Kit.alive(e)) Kit.homing(c, e, 22, Material.SPECTRAL_ARROW, () -> strike(c, e, second, s.getFinalAD()));
                });
            });
            return true;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Cône de feu : %.0f dégâts physiques, puis chaque ennemi touché subit un tir de l'arme secondaire (%.0f).", dmg(s), s.getFinalAD());
        }
    }

    class Sentry extends WeaponSpell {
        Sentry() { super("q5_aphelios", "Crescendum : Sentinelle", Material.END_ROD, 9, 6, 4.75, DamageType.PHYSICAL); previewCircle(4.75, 5); }
        private double dmg(ChampionStats s) { return lv(35, 125) + lv(0.34, 0.52) * s.getBonusAD() + 0.50 * s.getFinalAP(); }
        @Override boolean fire(Player c, ChampionStats s) {
            Weapon second = off;
            double dmg = dmg(s);
            Location at = Kit.ground(c, 4.75);
            boolean[] awake = {false};
            Summon.of(c, at, Shulker.class, "Sentinelle").hp(400).scale(0.6).fixed().life(400)
                    .attack(dmg, 1 + s.getBonusAttackSpeedRatio(), 5, DmgType.PHYSICAL).ranged(Material.SPECTRAL_ARROW)
                    .onHit((pet, t) -> {
                        weaponEffect(c, t, second, dmg, true);
                        addChakrams(1);
                        if (awake[0]) return;
                        awake[0] = true;
                        Kit.later(80, pet::end); // 4 s à partir du premier ennemi
                    }).spawn();
            Kit.sound(c, Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 1.5f);
            return true;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pose une sentinelle (20 s, 4 s dès qu'un ennemi approche) qui tire avec l'arme secondaire : %.0f dégâts physiques par tir.", dmg(s));
        }
    }

    // ── Phase, file d'armes, ultime ──

    class W extends BaseAbility {
        W() {
            super("w_aphelios", "Phase", Material.CLOCK, AbilitySlot.W, new double[]{0.8}, 0, 0, DamageType.PHYSICAL);
        }
        @Override public double getCurrentCooldown(ChampionStats s) { return 0.8; }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (assembling || System.currentTimeMillis() < onslaughtUntil) { cancelCast(); return; }
            Weapon w = main; main = off; off = w;
            equip(c);
            Kit.sound(c, Sound.ITEM_ARMOR_EQUIP_CHAIN, 1f, 1.4f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Échange l'arme principale et l'arme secondaire. Chaque point donne 9%% de vitesse d'attaque (%.0f%% au rang %d).", 9.0 * getLevel(), getLevel());
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_aphelios", "Système de file d'armes", Material.BUNDLE, AbilitySlot.E, new double[]{0}, 0, 0, DamageType.PHYSICAL);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) { cancelCast(); showWeapons(c); }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Affiche les munitions et les prochaines armes. Chaque point donne 4,5 de létalité (%.1f au rang %d).", 4.5 * getLevel(), getLevel());
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_aphelios", "Veille au clair de lune", Material.SEA_LANTERN, AbilitySlot.R,
                    new double[]{120, 110, 100}, 13, 0, DamageType.PHYSICAL);
            resourceCost = 100;
            previewLine(13, 1.2);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 125, 175, 225) + 0.20 * s.getBonusAD() + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (System.currentTimeMillis() < onslaughtUntil) { cancelCast(); return; }
            Weapon w = main;
            double dmg = dmg(s) + (w == Weapon.INFERNUM ? Kit.at(getLevel(), 50, 100, 150) + 0.25 * s.getBonusAD() : 0);
            Kit.later(12, () -> {
                if (!Kit.alive(c)) return;
                Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 13, 0.6, 10, false, Material.SEA_LANTERN, Kit::isChampion, null,
                        (hits, at) -> { if (!hits.isEmpty()) smite(c, s, w, hits.get(0).getLocation(), dmg); });
                Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 0.8f);
            });
        }
        private void smite(Player c, ChampionStats s, Weapon w, Location at, double dmg) {
            List<Player> targets = Kit.enemyChampions(c, at, 3);
            targets.removeIf(p -> !Kit.alive(p));
            Kit.burst(at, Material.WHITE_STAINED_GLASS, 3);
            Kit.reveal(c, at, 3, 40);
            for (Player p : targets) Kit.phys(c, p, dmg);
            if (w == Weapon.SEVERUM && !targets.isEmpty()) drain(c, Kit.at(getLevel(), 250, 350, 450));
            Kit.later(6, () -> {
                if (!Kit.hasChampion(c)) return;
                if (w == Weapon.CRESCENDUM && !targets.isEmpty()) addChakrams(5);
                for (Player p : targets) {
                    if (!Kit.alive(p)) continue;
                    double hit = s.getFinalAD() * (Math.random() < s.getFinalCritChance() ? s.getFinalCritDamage() : 1);
                    strike(c, p, w, hit);
                    if (Kit.alive(p)) ItemEffects.applyOnHit(c, p, hit, 1);
                    switch (w) {
                        case CALIBRUM -> calibrumBonus.put(p.getUniqueId(), Kit.at(getLevel(), 50, 80, 110));
                        case GRAVITUM -> { Kit.slow(p, 0.99, 14); gravity(p, true); }
                        case INFERNUM -> { // explosion en cercle autour de chaque champion
                            for (var e : Kit.enemies(c, p.getLocation(), 4)) if (!e.equals(p)) Kit.phys(c, e, 0.90 * hit);
                        }
                        default -> { }
                    }
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Orbe lunaire qui explose sur un champion : %.0f dégâts physiques, puis chaque champion touché subit une attaque de l'arme principale avec un effet renforcé.", dmg(s));
        }
    }
}
