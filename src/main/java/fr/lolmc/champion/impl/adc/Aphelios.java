package fr.lolmc.champion.impl.adc;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx.Part;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Stacks;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.item.ItemEffects;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Aphelios et ses cinq armes, valeurs du wiki LoL. */
public final class Aphelios extends BaseChampion {

    private enum Weapon {
        CALIBRUM("Calibrum", Material.LIME_STAINED_GLASS, Material.SPYGLASS), SEVERUM("Severum", Material.RED_STAINED_GLASS, Material.REDSTONE_TORCH),
        GRAVITUM("Gravitum", Material.PURPLE_STAINED_GLASS, Material.CRYING_OBSIDIAN), INFERNUM("Infernum", Material.BLUE_STAINED_GLASS, Material.SOUL_CAMPFIRE),
        CRESCENDUM("Crescendum", Material.WHITE_STAINED_GLASS, Material.END_ROD);
        final String label;
        final Material color, item; // couleur de ses effets, objet montré au changement d'arme
        Weapon(String label, Material color, Material item) { this.label = label; this.color = color; this.item = item; }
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
    // Effets : marques de Calibrum affichées, chakrams en orbite, dernier affichage de la file
    private final Map<UUID, List<Display>> markIcons = new HashMap<>();
    private Fx.Model ring;
    private long shownAt = 0;

    private static final List<Part> BOLT = List.of(
            new Part(Material.SEA_LANTERN, 0, 0, 0, 0.22, 0.22, 2.4), new Part(Material.LIME_STAINED_GLASS, 0, 0, -0.2, 0.5, 0.5, 2.6, 0),
            new Part(Material.SEA_LANTERN, 0, 0, 1.3, 0.45, 0.12, 0.5), new Part(Material.LIME_STAINED_GLASS, 0, 0, -1.9, 0.25, 0.25, 1.2));
    /** Pleine lune faite de couches, avec son halo. */
    private static final List<Part> MOON = List.of(
            new Part(Material.SEA_LANTERN, 0, 0, 0, 0.8, 0.8, 0.8), new Part(Material.WHITE_CONCRETE, 0, 0, 0, 1.0, 0.6, 0.6), new Part(Material.WHITE_CONCRETE, 0, 0, 0, 0.6, 1.0, 0.6),
            new Part(Material.WHITE_CONCRETE, 0, 0, 0, 0.6, 0.6, 1.0), new Part(Material.LIGHT_GRAY_CONCRETE, 0.2, 0.25, 0, 0.35, 0.35, 0.85), new Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, 0, 1.35, 1.35, 1.35, 0.78));
    private static final List<Part> TURRET = List.of(
            new Part(Material.QUARTZ_BLOCK, 0, -0.75, 0, 0.7, 0.2, 0.7), new Part(Material.QUARTZ_BLOCK, 0, -0.1, 0, 0.18, 1.2, 0.18), new Part(Material.SEA_LANTERN, 0, 0.75, 0, 0.36, 0.36, 0.36, 0.78),
            new Part(Material.WHITE_STAINED_GLASS, 0.6, 0.75, 0, 0.45, 0.1, 0.25), new Part(Material.WHITE_STAINED_GLASS, -0.6, 0.75, 0, 0.45, 0.1, 0.25),
            new Part(Material.WHITE_STAINED_GLASS, 0, 0.75, 0.6, 0.25, 0.1, 0.45), new Part(Material.WHITE_STAINED_GLASS, 0, 0.75, -0.6, 0.25, 0.1, 0.45));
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

    /** Modèle accroché à une unité ({@code spin} : degrés par tick, 0 = tourné comme elle) ; disparaît si elle meurt ou devient invisible. */
    private static Fx.Model attach(LivingEntity e, double height, double scale, double spin, int ticks, List<Part> parts) {
        Fx.Model m = Fx.model(e.getLocation().add(0, height, 0), e.getLocation().getYaw(), scale, ticks + 1, parts);
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            if (!Kit.alive(e) || e instanceof Player p && Stealth.is(p)) { m.remove(); return; }
            Location at = e.getLocation().add(0, height, 0);
            m.move(at);
            if (spin != 0) m.pose(spin * (i + 1), 0, scale, 1);
            else if (i % 2 == 0) m.pose(at.getYaw(), 0, scale, 2);
        });
        return m;
    }
    /** Modèle qui vole comme un projectile, à la même vitesse ; à retirer quand le projectile s'arrête. */
    private static Fx.Model fly(Location from, Vector dir, double range, double speed, double scale, double spin, List<Part> parts) {
        Vector d = dir.clone().normalize();
        Location start = from.clone().setDirection(d);
        int ticks = (int) Math.ceil(range / speed * 20) + 1;
        Fx.Model m = Fx.model(start, start.getYaw(), scale, ticks + 2, parts);
        m.pose(start.getYaw(), start.getPitch(), scale, 1);
        Kit.repeat(0, 1, ticks, i -> {
            if (!m.alive()) return;
            m.move(start.clone().add(d.clone().multiply(Math.min(range, speed / 20 * (i + 1)))));
            if (spin != 0) m.pose(start.getYaw() + spin * (i + 1), start.getPitch(), scale, 1);
        });
        return m;
    }
    /** Cercle de {@code n} cubes, rayon {@code r} (pièces d'un modèle). */
    private static List<Part> circle(Material m, int n, double r, double y, double size) {
        List<Part> l = new ArrayList<>();
        for (int i = 0; i < n; i++) l.add(new Part(m, r * Math.cos(2 * Math.PI * i / n), y, r * Math.sin(2 * Math.PI * i / n), size, size, size));
        return l;
    }
    /** Chakrams accumulés, en orbite pendant leurs 5 s. */
    private void showChakrams(Player c) {
        if (ring != null) ring.remove();
        ring = chakrams == 0 ? null : attach(c, 0.9, 1, 14, 100, circle(Material.WHITE_STAINED_GLASS, Math.min(10, chakrams), 1.1, 0, 0.26));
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
        if (c.isOnline()) {
            refreshSlot(c, 1); showWeapons(c);
            Fx.rise(c, main.color, 6);
            Fx.itemOn(c, main.item, 2.7, 0.8, 16);
        }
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
        attach(c, 1.2, 0.5, 18, 20, MOON); // Alune à l'ouvrage
        Kit.later(20, () -> {
            ammo.put(main, AMMO);
            queue.addLast(main);
            main = queue.pollFirst();
            assembling = false;
            equip(c);
            BaseAbility q = getAbility(1); // recharge de 1,5 s comptée depuis le début de l'assemblage
            if (q.getRemainingCooldown(c) < 0.5) {
                q.triggerCooldown(c, getStats());
                q.reduceCooldown(c, Math.max(0, q.getRemainingCooldown(c) - 0.5));
            }
        });
    }

    private double chakramBonus() {
        if (System.currentTimeMillis() > chakramsUntil) chakrams = 0;
        return 1.46 * chakrams / 20.0;
    }
    private void addChakrams(Player c, int n) {
        chakramBonus(); // oublie les chakrams expirés
        chakrams = Math.min(20, chakrams + n);
        chakramsUntil = System.currentTimeMillis() + 5000;
        showChakrams(c);
    }

    /** Effet propre à l'arme après un coup ; {@code ability} : coup porté par une compétence. */
    private void weaponEffect(Player c, LivingEntity t, Weapon w, double dmg, boolean ability) {
        switch (w) {
            case CALIBRUM -> { if (ability) {
                calibrum.add(t); Kit.reveal(c, t, 90);
                var old = markIcons.put(t.getUniqueId(), Fx.itemOn(t, Material.SPYGLASS, 2.7, 0.9, 90));
                if (old != null) Fx.clear(old);
            } }
            case SEVERUM -> { } // soin : voir onDamageDealt et strike
            case GRAVITUM -> {
                Kit.slow(t, 0.30, 14);
                Kit.slow(t, 0.15, 50);
                Fx.wave(t.getLocation(), 0.9, w.color, 8);
                gravity(t, false);
            }
            case INFERNUM -> {
                for (var e : Kit.inLine(c, t.getLocation(), Kit.toward(c.getLocation(), t.getLocation()), 4.5, 1.5))
                    if (!e.equals(t)) Kit.phys(c, e, dmg * (Kit.isMinion(e) ? lv(0.23, 0.30) : lv(0.75, 1.0)));
                Vector back = Kit.toward(c.getLocation(), t.getLocation()); // gerbe de flammes derrière la cible
                Fx.thrust(t.getLocation().add(0, 0.9, 0), back, 4.5, 1.5, w.color);
                Fx.thrust(t.getLocation().add(0, 1, 0), back, 4, 0.5, Material.LIGHT_BLUE_STAINED_GLASS);
            }
            case CRESCENDUM -> {
                if (ability) addChakrams(c, 1);
                else if (Kit.isChampion(t) && chakramBonus() > 0) { chakramsUntil = System.currentTimeMillis() + 5000; showChakrams(c); }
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
        var icon = markIcons.remove(t.getUniqueId());
        if (icon != null) Fx.clear(icon);
        Double extra = calibrumBonus.remove(t.getUniqueId());
        double bonus = n * (15 + 0.15 * getStats().getBonusAD()) + (extra == null ? 0 : extra);
        Weapon with = off == Weapon.CALIBRUM ? main : off; // jamais Calibrum : elle reposerait une marque
        Kit.homing(self, t, 30, Material.SPECTRAL_ARROW, () -> {
            strike(self, t, with, getStats().getFinalAD());
            Fx.cut(t, with.color, 2);
            if (Kit.alive(t)) Kit.phys(self, t, bonus);
        });
        Kit.sound(self, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 1.5f);
    }

    @Override public void onDeath(Player self, Player killer) { chakrams = 0; onslaughtUntil = 0; markIcons.values().forEach(Fx::clear); markIcons.clear(); }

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
            Kit.slow(c, 0.99, 8); // 0,4 s de lancement
            attach(c, 1.5, 0.9, 40, 8, circle(Material.LIME_STAINED_GLASS, 6, 0.7, 0, 0.2));
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                Fx.Model bolt = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 14.5, 18.5, 1, 0, BOLT);
                Kit.shot(c, 14.5, 0.6, 18.5, false, null, e -> { strike(c, e, Weapon.CALIBRUM, dmg); Fx.explode(e.getLocation(), 1, Material.LIME_STAINED_GLASS, Material.SEA_LANTERN); }, (hits, at) -> bolt.remove());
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
            int n = hits(s);
            Weapon second = off;
            onslaughtUntil = System.currentTimeMillis() + 1750;
            Kit.disarm(c, 35);
            Kit.speed(c, 0.25 + 0.10 * s.getFinalAP() / 100, 35);
            attach(c, 0.9, 1, 38, 35, List.of( // les deux lames tournent autour de lui
                    new Part(Material.RED_STAINED_GLASS, 1.2, 0, 0.1, 0.14, 0.1, 1.1), new Part(Material.REDSTONE_BLOCK, 1.05, 0, -0.5, 0.14, 0.12, 0.5),
                    new Part(second.color, -1.2, 0.2, -0.1, 0.14, 0.1, 1.1), new Part(Material.IRON_BLOCK, -1.05, 0.2, 0.5, 0.14, 0.12, 0.5)));
            // Coups répartis régulièrement sur toute la durée
            for (int k = 0; k < n; k++) { int i = k; Kit.later(1 + 35 * k / n, () -> {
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
                Material tint = i % 2 == 0 ? Weapon.SEVERUM.color : second.color;
                Fx.link(c, best, tint, 0.12, 3);
                Fx.cut(best, tint, 1);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.5f, 1.7f);
            }); }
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
            for (var e : targets.keySet()) Fx.ringOn(e, 1.2, Material.PURPLE_STAINED_GLASS, 6);
            Kit.later(6, () -> {
                if (!Kit.alive(c)) return;
                targets.forEach((e, strong) -> {
                    if (!Kit.alive(e)) return;
                    Kit.magic(c, e, dmg);
                    Kit.root(e, strong ? 27 : 20);
                    if (!Kit.alive(e)) return;
                    // Sphère d'ombre qui l'enferme aussi longtemps que l'immobilisation
                    Fx.sphere(e.getLocation().add(0, 1, 0), 1.2, Material.PURPLE_STAINED_GLASS, strong ? 27 : 20);
                    Fx.spikes(e.getLocation(), 1, 5, Material.CRYING_OBSIDIAN, strong ? 21 : 14);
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
            Kit.slow(c, 0.99, 8); // 0,4 s de lancement
            Fx.orbit(c, Material.SOUL_LANTERN, 3, 0.9, 8);
            Kit.later(8, () -> {
                if (!Kit.alive(c)) return;
                List<LivingEntity> hit = Kit.cone(c, 7.15, 40);
                for (var e : hit) { Kit.phys(c, e, dmg); Kit.impact(e, Material.BLUE_STAINED_GLASS); }
                // Vague de flammes en éventail, au même angle que les dégâts
                for (int k = 0; k < 3; k++) Fx.slash(c.getLocation().add(0, 0.4 + 0.4 * k, 0), Kit.facing(c), 3 + 1.9 * k, 40, k == 1 ? Material.LIGHT_BLUE_STAINED_GLASS : Material.BLUE_STAINED_GLASS);
                Location flame = c.getLocation();
                for (int k = 1; k <= 3; k++) Fx.scatter(flame.clone().add(Kit.facing(c).multiply(1.9 * k)), 0.4 + 0.45 * k, Material.SOUL_SAND, 4);
                Kit.sound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 0.7f);
                Kit.later(5, () -> {
                    if (!Kit.alive(c)) return;
                    for (var e : hit) if (Kit.alive(e)) Kit.homing(c, e, 22, Material.SPECTRAL_ARROW, () -> { strike(c, e, second, s.getFinalAD()); Fx.cut(e, second.color, 1); });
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
            Fx.wave(at, 1.5, Material.WHITE_STAINED_GLASS, 8);
            Kit.ring(at, 5, second.color, 30); // portée de la sentinelle
            Summon pod = Summon.of(c, at, Shulker.class, "Sentinelle").hp(400).scale(0.6).fixed().life(400)
                    .attack(dmg, 0.64 * (1 + s.getBonusAttackSpeedRatio()), 5, DmgType.PHYSICAL).ranged(Material.SPECTRAL_ARROW)
                    .onHit((pet, t) -> {
                        weaponEffect(c, t, second, dmg, true);
                        addChakrams(c, 1);
                        if (awake[0]) return;
                        awake[0] = true;
                        Kit.later(80, pet::end); // 4 s à partir du premier ennemi
                    }).spawn();
            attach(pod.mob(), 1.4, 1, 6, 400, TURRET);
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
        @Override public void cast(Player c, ChampionStats s, Player t) {
            cancelCast(); showWeapons(c);
            if (System.currentTimeMillis() - shownAt < 2000) return;
            shownAt = System.currentTimeMillis();
            fr.lolmc.champion.kit.SkinFx.flourish(c, 3);
            List<Part> next = new ArrayList<>(); // les prochaines armes tournent autour de lui, à leurs couleurs
            int k = 0;
            for (Weapon w : queue) {
                double a = 2 * Math.PI * k++ / queue.size();
                next.add(new Part(w.color, 1.1 * Math.cos(a), 0, 1.1 * Math.sin(a), 0.4, 0.4, 0.4, 0.78));
                next.add(new Part(Material.SEA_LANTERN, 1.1 * Math.cos(a), 0, 1.1 * Math.sin(a), 0.16, 0.16, 0.16));
            }
            attach(c, 1.3, 1, 5, 40, next);
        }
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
            Kit.slow(c, 0.99, 12); // 0,6 s de lancement
            Fx.Model rising = attach(c, 3.2, 0.7, 10, 12, MOON); // la lune se lève au-dessus de lui
            Kit.later(12, () -> {
                rising.remove();
                if (!Kit.alive(c)) return;
                Fx.Model moon = fly(c.getEyeLocation(), c.getEyeLocation().getDirection(), 13, 10, 1.1, 12, MOON);
                Kit.shotFrom(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 13, 0.6, 10, false, null, Kit::isChampion, null,
                        (hits, at) -> { moon.remove(); if (!hits.isEmpty()) smite(c, s, w, hits.get(0).getLocation(), dmg); });
                Kit.sound(c, Sound.ENTITY_ILLUSIONER_CAST_SPELL, 1f, 0.8f);
            });
        }
        private void smite(Player c, ChampionStats s, Weapon w, Location at, double dmg) {
            List<Player> targets = Kit.enemyChampions(c, at, 3);
            targets.removeIf(p -> !Kit.alive(p));
            // Pleine lune au-dessus de la zone : elle éclaire 0,3 s, puis tire sur chaque champion
            Fx.explode(at, 3, Material.WHITE_STAINED_GLASS, Material.SEA_LANTERN);
            Fx.disc(at, 3, w.color, 22);
            Fx.Model full = Fx.model(at.clone().add(0, 6, 0), at.getYaw(), 0.4, 36, MOON);
            Kit.later(1, () -> full.pose(at.getYaw(), 0, 2.4, 5));
            Kit.later(26, () -> full.pose(at.getYaw() + 60, 0, 0.05, 8));
            Kit.reveal(c, at, 3, 40);
            for (Player p : targets) Kit.phys(c, p, dmg);
            if (w == Weapon.SEVERUM && !targets.isEmpty()) drain(c, Kit.at(getLevel(), 250, 350, 450));
            Kit.later(6, () -> {
                if (!Kit.hasChampion(c)) return;
                if (w == Weapon.CRESCENDUM && !targets.isEmpty()) addChakrams(c, 5);
                for (Player p : targets) {
                    if (!Kit.alive(p)) continue;
                    double hit = s.getFinalAD() * (Math.random() < s.getFinalCritChance() ? s.getFinalCritDamage() : 1);
                    strike(c, p, w, hit);
                    Vector ray = p.getLocation().toVector().subtract(at.clone().add(0, 6, 0).toVector());
                    Fx.beam(at.clone().add(0, 6, 0), ray, ray.length(), 0.6, Material.SEA_LANTERN, w.color, 12);
                    if (Kit.alive(p)) ItemEffects.applyOnHit(c, p, hit, 1);
                    switch (w) {
                        case CALIBRUM -> calibrumBonus.put(p.getUniqueId(), Kit.at(getLevel(), 50, 80, 110));
                        case GRAVITUM -> { Kit.slow(p, 0.99, 14); Fx.sphere(p.getLocation().add(0, 1, 0), 1, w.color, 14); gravity(p, true); }
                        case INFERNUM -> { // explosion en cercle autour de chaque champion
                            Fx.wave(p.getLocation(), 4, w.color, 10);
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
