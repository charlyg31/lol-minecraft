package fr.lolmc.champion.impl.mid;

import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import fr.lolmc.champion.kit.Stealth;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Yone, valeurs du wiki LoL. */
public final class Yone extends BaseChampion {

    // Passif Voie du chasseur : une attaque sur deux (lame Azakana) est moitié magique
    private boolean azakana = false, swinging = false;
    private double excessAD = 0; // AD tirée des critiques au-delà de 100 %
    private int storm = 0;       // cumuls d'Acier mortel
    private long stormUntil = 0;

    public Yone() {
        super("yone", "Yone", ChampionRole.MID,
                new ChampionStats(620, 62, 0, 33, 32, 0.625, 0, 345, 1.75, 7.5));
        getStats().setGrowthStats(105, 2, 4.6, 2.05, 0.035, 0.75);
        setLolAttackRange(175);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.NONE, 0, 0, 0, 0);
        getStats().setCritChanceMultiplier(2.0);
        getStats().setCritDamageScale(0.95);
    }

    private E e() { return (E) getAbility(3); }

    @Override public void onTick(Player self) {
        double want = Math.max(0, getStats().getUncappedCritChance() - 1) * 50;
        if (want != excessAD) { getStats().addBonusAD(want - excessAD); excessAD = want; }
        e().tick();
    }
    @Override public void onDamageDealt(Player self, LivingEntity target, double dealt, boolean ability) {
        if (e().body != null && target instanceof Player p && Kit.isChampion(p)) {
            if (!e().marks.containsKey(p)) e().icons.addAll(Fx.itemOn(p, Material.REDSTONE, 2.7, 0.7, 100)); // marque à refermer
            e().marks.merge(p, dealt, Double::sum);
        }
    }
    @Override public void onDeath(Player self, Player killer) { e().clear(self); }

    /** Lame Azakana : moitié physique ici, moitié magique à l'impact. */
    @Override public double basicAttackDamage(Player attacker, LivingEntity target, double ad, boolean crit) {
        swinging = true;
        double dmg = super.basicAttackDamage(attacker, target, ad, crit);
        return azakana ? dmg / 2 : dmg;
    }

    /** Incantation raccourcie par la vitesse d'attaque bonus. */
    private double castScale() { return Math.min(1, getStats().getBonusAttackSpeedRatio() / 1.111); }

    class AA extends BasicAttackAbility {
        AA() { super("yone", Material.IRON_SWORD, 3.05, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!swinging) return; // effets à l'impact d'un sort : pas une vraie attaque
            swinging = false;
            if (azakana) { Kit.magic(c, t, dmg); Fx.cut(t, Material.RED_STAINED_GLASS, 1); }
            azakana = !azakana;
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_yone", "Acier mortel", Material.IRON_SWORD, AbilitySlot.Q,
                    new double[]{4, 4, 4, 4, 4}, 4.5, 0, DamageType.PHYSICAL);
            previewLine(4.5, 0.8);
        }
        /** Recharge réduite par la vitesse d'attaque (1 % par 1,67 % bonus), pas par la hâte. */
        @Override public double getCurrentCooldown(ChampionStats s) {
            return 4 * (1 - Math.min(0.667, (s == null ? 0 : s.getBonusAttackSpeedRatio()) / 1.67));
        }
        private double base() { return Kit.at(getLevel(), 25, 50, 75, 100, 125); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            boolean crit = Math.random() < s.getFinalCritChance();
            double dmg = base() + 1.05 * s.getFinalAD() * (crit ? s.getFinalCritDamage() : 1);
            boolean dash = storm >= 2 && System.currentTimeMillis() < stormUntil;
            Vector dir = Kit.facing(c);
            Kit.later((int) Math.round(7 - 3.5 * castScale()), () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Location from = c.getLocation().clone();
                if (!dash) { hit(c, Kit.inLine(c, from, dir, 4.5, 0.4), dmg, false); }
                else {
                    storm = 0;
                    hit(c, Kit.inLine(c, from, dir, 4.5, 0.8), dmg, true);
                    Location over = from.clone().add(dir.clone().multiply(4.5));
                    if (!(Kit.wallAhead(from, dir, 4.5) && Kit.blinkTo(c, over))) Kit.dash(c, over, 15, null);
                    Kit.sound(c, Sound.ENTITY_BREEZE_WIND_BURST, 1f, 1f);
                }
                Fx.thrust(from.clone().add(0, 1.1, 0), dir, 4.5, dash ? 1.6 : 0.8, dash ? Material.LIGHT_BLUE_STAINED_GLASS : Material.WHITE_STAINED_GLASS);
                Fx.thrust(from.clone().add(0, 1.1, 0), dir, 4.5, 0.3, Material.IRON_BLOCK);
                if (dash) { // bourrasque sur toute la ruée
                    Fx.trail(c, Material.WHITE_STAINED_GLASS, 7);
                    for (double d = 1.2; d < 4.5; d += 1.8) Fx.tornado(from.clone().add(dir.clone().multiply(d)), 0.9, 2.6, Material.WHITE_STAINED_GLASS, 14);
                }
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 1.3f);
            });
        }
        private void hit(Player c, List<LivingEntity> targets, double dmg, boolean knockup) {
            boolean first = true;
            for (var e : targets) {
                Kit.phys(c, e, dmg);
                if (first) { swinging = false; Kit.onHitEffects(c, e); }
                first = false;
                if (knockup) Kit.knockup(e, 15);
            }
            if (knockup || targets.isEmpty()) return;
            storm = System.currentTimeMillis() < stormUntil ? Math.min(2, storm + 1) : 1;
            stormUntil = System.currentTimeMillis() + 6000;
            if (storm == 2) Kit.repeat(0, 20, 6, i -> {
                if (storm == 2 && System.currentTimeMillis() < stormUntil && Kit.alive(c) && !Stealth.is(c)) Fx.orbit(c, Material.WIND_CHARGE, 2, 0.9, 20);
            });
            if (storm == 2) Kit.msg(c, "🌪 Tempête prête : le prochain Acier mortel projette", NamedTextColor.AQUA);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Estoc : %.0f dégâts physiques, peut être critique. Après 2 coups réussis (6 s), le suivant est une ruée qui projette 0,75 s.", base() + 1.05 * s.getFinalAD());
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_yone", "Fendoir spirituel", Material.NETHERITE_SWORD, AbilitySlot.W,
                    new double[]{14, 14, 14, 14, 14}, 6, 0, DamageType.MIXED);
        }
        @Override public double getCurrentCooldown(ChampionStats s) {
            double as = s == null ? 0 : s.getBonusAttackSpeedRatio();
            return Math.max(6, 14 * (1 - 0.625 * Math.min(1, as / 0.946)));
        }
        private double base() { return Kit.at(getLevel(), 10, 20, 30, 40, 50); }
        private double pct() { return Kit.at(getLevel(), 0.08, 0.09, 0.10, 0.11, 0.12); }
        private double shield(ChampionStats s) { return 40 + 50 * (getLevelSystem().getLevel() - 1) / 17.0 + 0.65 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double base = base(), pct = pct(), shield = shield(s);
            Kit.later((int) Math.round(10 - 6 * castScale()), () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                var hit = Kit.cone(c, 6, 80);
                int champions = 0;
                for (var e : hit) {
                    double dmg = base + pct * Kit.maxHp(e);
                    if (Kit.isChampion(e)) champions++;
                    else if (Kit.isMinion(e)) dmg = Math.max(dmg, Kit.byLevel(c, 40, 410));
                    else dmg = Math.min(dmg, Kit.byLevel(c, 150, 320));
                    Kit.phys(c, e, dmg / 2);
                    if (Kit.alive(e)) Kit.magic(c, e, dmg / 2);
                }
                if (!hit.isEmpty()) Fx.shield(c, Material.RED_STAINED_GLASS, 30);
                if (!hit.isEmpty()) Kit.shield(c, c, shield * (champions == 0 ? 1 : 2 + 0.5 * (champions - 1)), 30);
                for (double r = 2; r <= 6; r += 2) Fx.slash(c, r, 80, r == 4 ? Material.PURPLE_STAINED_GLASS : Material.RED_STAINED_GLASS);
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.6f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Large arc : %.0f + %.0f%% des PV max en dégâts moitié physiques, moitié magiques. S'il touche : bouclier de %.0f (1,5 s), doublé contre un champion.",
                    base(), pct() * 100, shield(s));
        }
    }

    class E extends BaseAbility {
        private final Recast recast = new Recast();
        private final Map<Player, Double> marks = new HashMap<>();
        private Location body;
        private Fx.Model shape; // corps laissé sur place
        private final List<Display> icons = new ArrayList<>();
        private double speed = 0; // vitesse accordée en ce moment
        private long startedAt = 0;
        E() {
            super("e_yone", "Libération spirituelle", Material.SOUL_LANTERN, AbilitySlot.E,
                    new double[]{22, 19, 16, 13, 10}, 3, 0, DamageType.TRUE);
        }
        private double pct() { return Kit.at(getLevel(), 0.25, 0.275, 0.30, 0.325, 0.35); }
        private void setSpeed(double v) { getStats().addBonusMoveSpeed(v - speed); speed = v; }
        /** Vitesse de la forme spirituelle : 10 % puis 30 % à la fin des 5 s. */
        void tick() {
            if (body != null) setSpeed(345 * (0.10 + 0.20 * Math.min(1, (System.currentTimeMillis() - startedAt) / 5000.0)));
        }
        /** Fin de la forme spirituelle sans retour (mort) ; la recharge part. */
        void clear(Player c) {
            if (body == null) return;
            recast.close();
            body = null;
            if (shape != null) { shape.remove(); shape = null; }
            Fx.clear(icons);
            setSpeed(0);
            marks.clear();
            triggerCooldown(c, getStats());
        }
        private void comeBack(Player c) {
            if (body == null) return;
            Location at = body;
            Map<Player, Double> stored = new HashMap<>(marks);
            double pct = pct();
            clear(c);
            if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
            if (at.getWorld().equals(c.getWorld())) {
                Vector way = at.toVector().subtract(c.getLocation().toVector());
                if (way.length() > 0.5) Fx.beam(c.getLocation().add(0, 1, 0), way, way.length(), 0.6, Material.RED_STAINED_GLASS, Material.LIGHT_BLUE_STAINED_GLASS, 10);
                Kit.blinkTo(c, at);
            }
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1f, 0.8f);
            stored.forEach((p, dealt) -> {
                if (!Kit.alive(p) || !Kit.isChampion(p)) return;
                Kit.pure(c, p, dealt * pct);
                Fx.cut(p, Material.RED_STAINED_GLASS, 4);
                Fx.scatter(p.getLocation(), 1.4, Material.REDSTONE_BLOCK, 8);
            });
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            deferCooldown();
            if (body != null) {
                if (System.currentTimeMillis() < startedAt + 500) { cancelCast(); return; }
                comeBack(c);
                return;
            }
            body = c.getLocation().clone();
            Material robe = Material.BLUE_TERRACOTTA, skin = Material.WHITE_TERRACOTTA;
            shape = Fx.model(body, body.getYaw(), 1, 103, List.of(new Fx.Part(skin, 0, 1.6, 0, 0.45, 0.45, 0.45), new Fx.Part(Material.BLACK_CONCRETE, 0, 1.75, -0.1, 0.5, 0.3, 0.4),
                    new Fx.Part(Material.RED_CONCRETE, 0.1, 1.6, 0.24, 0.24, 0.3, 0.05), new Fx.Part(skin, 0, 1.05, 0, 0.5, 0.6, 0.25),
                    new Fx.Part(robe, 0, 0.7, 0, 0.56, 0.2, 0.32), new Fx.Part(robe, 0.14, 0.33, 0, 0.22, 0.66, 0.24), new Fx.Part(robe, -0.14, 0.33, 0, 0.22, 0.66, 0.24),
                    new Fx.Part(Material.IRON_BLOCK, 0.42, 0.75, 0.35, 0.06, 0.1, 1.2, 0.5), new Fx.Part(Material.RED_CONCRETE, -0.42, 0.75, 0.35, 0.06, 0.12, 1.2, 0.5)));
            Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, 7);
            Fx.rise(c, Material.RED_STAINED_GLASS, 6);
            startedAt = System.currentTimeMillis();
            marks.clear();
            recast.open(100, () -> comeBack(c));
            Kit.dashForward(c, 3, 12, null);
            Kit.sound(c, Sound.PARTICLE_SOUL_ESCAPE, 1.5f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Quitte son corps 5 s : ruée et 10 à 30%% de vitesse. À la fin ou à la relance, il y revient et %.1f%% des dégâts infligés aux champions sont répétés en dégâts bruts.", pct() * 100);
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_yone", "Destin scellé", Material.REDSTONE, AbilitySlot.R,
                    new double[]{120, 100, 80}, 10, 0, DamageType.MIXED);
            previewLine(10, 2.25);
        }
        private double half(ChampionStats s) { return Kit.at(getLevel(), 100, 200, 300) + 0.40 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Vector dir = Kit.facing(c);
            double half = half(s);
            Kit.slow(c, 0.99, 15);
            Location mark = c.getLocation().clone();
            float yaw = mark.clone().setDirection(dir).getYaw();
            // Bande exacte de la frappe (10 x 2,25) pendant toute l'incantation
            Fx.model(mark, yaw, 1, 15, List.of(new Fx.Part(Material.RED_STAINED_GLASS, 0, 0.05, 5, 2.25, 0.03, 10),
                    new Fx.Part(Material.RED_CONCRETE, 1.12, 0.08, 5, 0.1, 0.1, 10), new Fx.Part(Material.RED_CONCRETE, -1.12, 0.08, 5, 0.1, 0.1, 10)));
            Fx.rise(c, Material.RED_STAINED_GLASS, 8);
            Kit.sound(c, Sound.ITEM_TRIDENT_THUNDER, 0.7f, 1.4f);
            Kit.later(15, () -> {
                if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                Location from = c.getLocation().clone();
                var hit = Kit.inLine(c, from, dir, 10, 1.125);
                blade(from, dir, yaw, 0.6, Material.IRON_BLOCK, Material.LIGHT_BLUE_STAINED_GLASS);
                blade(from, dir, yaw, -0.6, Material.RED_CONCRETE, Material.PURPLE_STAINED_GLASS);
                Fx.crack(from, dir, 10, Material.REDSTONE_BLOCK, 10);
                double far = -1;
                for (var e : hit) {
                    Kit.stun(e, 20);
                    if (Kit.isChampion(e)) far = Math.max(far, e.getLocation().toVector().subtract(from.toVector()).dot(dir));
                }
                // Deux blocs derrière le dernier champion touché, sinon au bout ; recule si l'endroit est bouché
                for (double d = far < 0 ? 10 : far + 2; d > 0.5; d -= 0.5)
                    if (Kit.blinkTo(c, from.clone().add(dir.clone().multiply(d)))) break;
                Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.5f);
                Kit.later(6, () -> {
                    if (!Kit.alive(c) || !Kit.hasChampion(c)) return;
                    Fx.slash(c.getLocation().add(0, 1, 0), dir, 2.6, 340, Material.RED_STAINED_GLASS);
                    Fx.wave(c.getLocation(), 2.6, Material.LIGHT_BLUE_STAINED_GLASS, 9);
                    for (var e : hit) {
                        if (!Kit.isEnemy(c, e) || !e.getWorld().equals(c.getWorld())) continue;
                        Fx.cut(e, Material.RED_STAINED_GLASS, 3);
                        Kit.phys(c, e, half);
                        if (Kit.alive(e)) Kit.magic(c, e, half);
                        if (!Kit.alive(e)) continue;
                        Kit.pull(e, c.getLocation(), 12, 30);
                        Kit.knockup(e, 15);
                    }
                });
            });
        }
        /** Lame géante qui fend toute la ligne en 0,3 s. */
        private void blade(Location from, Vector dir, float yaw, double side, Material edge, Material glow) {
            Fx.Model m = Fx.model(from, yaw, 1, 8, List.of(new Fx.Part(edge, side, 1.2, 0.2, 0.14, 0.5, 2.6), new Fx.Part(edge, side, 1.2, 1.7, 0.12, 0.3, 0.5),
                    new Fx.Part(glow, side, 1.2, 0.1, 0.35, 0.8, 2.2), new Fx.Part(Material.BLACK_CONCRETE, side, 1.2, -1.2, 0.3, 0.8, 0.14),
                    new Fx.Part(Material.BLACK_CONCRETE, side, 1.2, -1.6, 0.14, 0.14, 0.7)));
            Kit.repeat(0, 1, 6, i -> m.move(from.clone().add(dir.clone().multiply(8.0 * (i + 1) / 6))));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Après 0,75 s, frappe en ligne : étourdit, passe derrière le dernier champion touché, puis %.0f dégâts physiques et %.0f magiques ; les ennemis sont attirés et projetés.", half(s), half(s));
        }
    }
}
