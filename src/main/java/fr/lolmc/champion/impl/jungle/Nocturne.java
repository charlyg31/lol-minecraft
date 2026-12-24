package fr.lolmc.champion.impl.jungle;

import org.bukkit.entity.Display;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.item.ItemEffects;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Nocturne, valeurs du wiki LoL. */
public final class Nocturne extends BaseChampion {

    private long bladesReadyAt = 0; // Lames d'ombre

    private static final List<Fx.Part> SHADOW_BLADE = List.of( // lame d'ombre qui file au ras du sol
            new Fx.Part(Material.BLACK_CONCRETE, 0, 0, 0.3, 0.9, 0.1, 0.9), new Fx.Part(Material.PURPLE_CONCRETE, 0, 0, 0.95, 0.5, 0.08, 0.5),
            new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0, 1.35, 0.2, 0.07, 0.4), new Fx.Part(Material.BLACK_CONCRETE, 0.55, 0, -0.2, 0.3, 0.09, 0.9),
            new Fx.Part(Material.BLACK_CONCRETE, -0.55, 0, -0.2, 0.3, 0.09, 0.9), new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0, -0.6, 0.8, 0.06, 0.9));
    private static final List<Fx.Part> SPECTRE = List.of( // silhouette de cauchemar aux deux lames courbes
            new Fx.Part(Material.BLACK_CONCRETE, 0, 1.9, 0, 0.8, 1.2, 0.5), new Fx.Part(Material.BLACK_STAINED_GLASS, 0, 0.7, -0.2, 0.6, 1.4, 0.4, 0.3),
            new Fx.Part(Material.BLACK_CONCRETE, 0, 2.8, 0.1, 0.5, 0.5, 0.5), new Fx.Part(Material.REDSTONE_BLOCK, 0.13, 2.85, 0.36, 0.12, 0.08, 0.05),
            new Fx.Part(Material.REDSTONE_BLOCK, -0.13, 2.85, 0.36, 0.12, 0.08, 0.05), new Fx.Part(Material.BLACK_CONCRETE, 0.7, 2.1, 0.3, 0.3, 0.3, 0.9),
            new Fx.Part(Material.BLACK_CONCRETE, -0.7, 2.1, 0.3, 0.3, 0.3, 0.9), new Fx.Part(Material.PURPLE_CONCRETE, 0.8, 2.3, 1.2, 0.08, 0.35, 1.3, -0.4),
            new Fx.Part(Material.PURPLE_CONCRETE, -0.8, 2.3, 1.2, 0.08, 0.35, 1.3, -0.4), new Fx.Part(Material.PURPLE_STAINED_GLASS, 0.8, 2.35, 2.1, 0.07, 0.22, 0.9, 0.4),
            new Fx.Part(Material.PURPLE_STAINED_GLASS, -0.8, 2.35, 2.1, 0.07, 0.22, 0.9, 0.4));

    // Crépuscule : points de la traînée, et bonus en cours
    private record Dusk(Location at, long until) {}
    private final List<Dusk> trail = new ArrayList<>();
    private double duskAD = 0, duskMS = 1;

    // Linceul des ténèbres : vitesse d'attaque passive, doublée 5 s après un sort bloqué
    private double shroudAS = 0;
    private long shroudUntil = 0;

    public Nocturne() {
        super("nocturne", "Nocturne", ChampionRole.JUNGLE,
                new ChampionStats(640, 62, 0, 36, 32, 0.721, 0, 345, 1.25, 7));
        getStats().setGrowthStats(109, 3, 4.6, 2.05, 0.027, 0.75);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.MANA, 275, 35, 7, 0.45);
    }

    @Override public void onTick(Player c) {
        long now = System.currentTimeMillis();
        trail.removeIf(d -> d.until() < now);
        boolean on = false;
        for (Dusk d : trail)
            if (d.at().getWorld().equals(c.getWorld()) && Kit.flatDistance(d.at(), c.getLocation()) < 1.5) { on = true; break; }
        int q = Kit.rank(c, 1);
        setDusk(on ? Kit.at(q, 15, 25, 35, 45, 55) : 0, on ? 1 + Kit.at(q, 0.20, 0.25, 0.30, 0.35, 0.40) : 1);

        int w = Kit.rank(c, 2);
        double as = w > 0 ? Kit.at(w, 0.30, 0.35, 0.40, 0.45, 0.50) * (now < shroudUntil ? 2 : 1) : 0;
        if (as != shroudAS) { getStats().addBonusAttackSpeed(as - shroudAS); shroudAS = as; }
    }

    private void setDusk(double ad, double ms) {
        if (ad == duskAD && ms == duskMS) return;
        getStats().addBonusAD(ad - duskAD);
        getStats().multiplyMS(ms / duskMS);
        duskAD = ad; duskMS = ms;
    }

    @Override public void onSpellShieldBlock(Player c) {
        shroudUntil = System.currentTimeMillis() + 5000;
        Fx.explode(c.getLocation(), 1.6, Material.PURPLE_STAINED_GLASS, Material.BLACK_CONCRETE);
        Fx.orbit(c, Material.NETHERITE_SWORD, 2, 1.0, 100); // vitesse d'attaque doublée
        Kit.msg(c, "🌑 Sort bloqué : vitesse d'attaque doublée !", NamedTextColor.DARK_PURPLE);
    }

    @Override public void onDeath(Player c, Player killer) { trail.clear(); setDusk(0, 1); }

    class AA extends BasicAttackAbility {
        AA() { super("nocturne", Material.NETHERITE_SWORD, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            long now = System.currentTimeMillis();
            if (now < bladesReadyAt) {
                bladesReadyAt -= Kit.isChampion(t) || Kit.isMonster(t) ? 3000 : 1000;
                return;
            }
            bladesReadyAt = now + 12_000;
            double ad = s.getFinalAD(), heal = Kit.byLevel(c, 13, 30) + 0.30 * s.getFinalAP(), total = 0;
            double around = ItemEffects.lastAttackCrit ? 1.10 * s.getFinalCritDamage() : 1.20;
            Fx.slash(c, 3.6, 360, Material.PURPLE_STAINED_GLASS);
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.6f);
            for (LivingEntity e : Kit.enemies(c, c.getLocation(), 3.6)) {
                double mult = Kit.isMinion(e) ? 0.5 : 1;
                if (!e.equals(t)) Kit.phys(c, e, around * ad * mult);
                total += heal * mult;
            }
            if (Kit.alive(t)) Kit.phys(c, t, 0.20 * ad); // la cible a déjà reçu 100 % de l'attaque
            Kit.heal(c, c, Math.max(total, heal * (Kit.isMinion(t) ? 0.5 : 1)));
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_nocturne", "Crépuscule", Material.NETHERITE_SCRAP, AbilitySlot.Q,
                    new double[]{8, 8, 8, 8, 8}, 12, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewLine(12, 1.2);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 65, 105, 145, 185, 225) + 0.85 * (s.getBonusAD() - duskAD);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s);
            Vector dir = Kit.facing(c);
            Location from = c.getLocation();
            double len = 0;
            while (len < 12 && !Kit.wallAhead(from, dir, len + 1)) len++;
            long until = System.currentTimeMillis() + 5000;
            // La traînée se dépose derrière la lame, au rythme du projectile, large comme la zone de bonus
            for (double d = 0; d <= len; d += 2) {
                Location at = from.clone().add(dir.clone().multiply(d));
                boolean both = d + 1 <= len;
                int delay = (int) Math.round(d / 0.8);
                Kit.later(delay, () -> {
                    if (!Kit.alive(c)) return;
                    trail.add(new Dusk(at, until));
                    if (both) trail.add(new Dusk(at.clone().add(dir), until));
                    Fx.model(at, from.getYaw(), 1, 100 - delay, duskPatch(2));
                });
            }
            Fx.Model blade = launch(SHADOW_BLADE, c.getEyeLocation(), c.getEyeLocation().getDirection(), 1, 16, 17);
            Kit.shot(c, 12, 0.6, 16, true, null, e -> {
                Kit.phys(c, e, dmg);
                Fx.cut(e, Material.PURPLE_CONCRETE, 1);
                if (!Kit.isChampion(e) && !Kit.isMonster(e)) return;
                // La cible laisse sa propre traînée pendant 5 s
                Location[] last = {null};
                Kit.repeat(0, 10, 10, i -> {
                    if (!Kit.alive(e)) return;
                    Location at = e.getLocation();
                    if (last[0] != null && last[0].getWorld().equals(at.getWorld()) && last[0].distance(at) < 0.8) return;
                    int left = (int) ((until - System.currentTimeMillis()) / 50);
                    if (left <= 0) return;
                    last[0] = at;
                    trail.add(new Dusk(at, until));
                    Fx.model(at, at.getYaw(), 1, left, duskPatch(2));
                });
            }, (hit, end) -> blade.remove());
            Kit.sound(c, Sound.ENTITY_PHANTOM_FLAP, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lame d'ombre : %.0f dégâts physiques en ligne. Laisse une traînée de 5 s (les champions et monstres touchés aussi) : dessus, Nocturne gagne %.0f d'AD et %.0f%% de vitesse.",
                    dmg(s), Kit.at(getLevel(), 15, 25, 35, 45, 55), Kit.at(getLevel(), 20, 25, 30, 35, 40));
        }
    }

    /** Plaque d'ombre au sol, large de 3 blocs. */
    private static List<Fx.Part> duskPatch(double length) {
        return List.of(new Fx.Part(Material.PURPLE_STAINED_GLASS, 0, 0.04, 0, 3, 0.03, length), new Fx.Part(Material.BLACK_STAINED_GLASS, 0, 0.07, 0, 1.4, 0.03, length));
    }

    class W extends BaseAbility {
        W() {
            super("w_nocturne", "Linceul des ténèbres", Material.BLACK_DYE, AbilitySlot.W,
                    new double[]{20, 18, 16, 14, 12}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 50;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            s.grantSpellShield(1500);
            Fx.shield(c, Material.BLACK_STAINED_GLASS, 30);
            Fx.orbit(c, Material.BLACK_DYE, 4, 1.1, 30);
            Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 0.5f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            double as = Kit.at(getLevel(), 30, 35, 40, 45, 50);
            return String.format("Passif : +%.0f%% de vitesse d'attaque. Actif : bouclier anti-sort de 1,5 s ; s'il bloque un sort, le bonus passe à %.0f%% pendant 5 s.", as, as * 2);
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_nocturne", "Horreur indicible", Material.WITHER_SKELETON_SKULL, AbilitySlot.E,
                    new double[]{15, 14, 13, 12, 11}, 4.9, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 125, 170, 215, 260) + s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, 4.9);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucun ennemi visé", NamedTextColor.GRAY); return; }
            double tick = dmg(s) / 4;
            int fear = (int) Kit.at(getLevel(), 25, 30, 35, 40, 45);
            boolean[] broken = {false};
            Kit.sound(c, Sound.ENTITY_GHAST_SCREAM, 0.7f, 0.6f);
            Fx.link(c, target, Material.BLACK_CONCRETE, 0.16, 6);
            Fx.link(c, target, Material.PURPLE_STAINED_GLASS, 0.34, 6);
            List<Display> dread = Fx.itemOn(target, Material.WITHER_SKELETON_SKULL, 2.75, 0.8, 42); // retiré si le lien casse
            Kit.repeat(5, 5, 8, i -> {
                if (broken[0]) return;
                if (!Kit.alive(c) || !Kit.isEnemy(c, target) || !c.getWorld().equals(target.getWorld())
                        || c.getLocation().distance(target.getLocation()) > 5.3) { broken[0] = true; Fx.clear(dread); return; }
                if (i < 7) {
                    Fx.link(c, target, Material.BLACK_CONCRETE, 0.16 + 0.02 * i, 6);
                    Fx.link(c, target, Material.PURPLE_STAINED_GLASS, 0.34 + 0.03 * i, 6);
                }
                if (i % 2 == 1) Kit.magic(c, target, tick);
                if (i < 7 || !Kit.alive(target)) return;
                Kit.fear(target, c.getLocation(), fear);
                Fx.clear(dread);
                Fx.icon(target, Material.WITHER_SKELETON_SKULL, fear);
                Fx.explode(target.getLocation(), 1.6, Material.BLACK_STAINED_GLASS, Material.PURPLE_CONCRETE);
                // Vers une cible effrayée, Nocturne accélère de 90 %
                Kit.repeat(0, 5, fear / 5, n -> {
                    if (Kit.alive(c) && Kit.alive(target) && c.getWorld().equals(target.getWorld())
                            && Kit.facing(c).dot(Kit.toward(c.getLocation(), target.getLocation())) > 0) Kit.speed(c, 0.90, 5);
                });
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lien de 2 s avec l'ennemi visé : %.0f dégâts magiques. S'il ne s'éloigne pas, il est effrayé %.2f s.",
                    dmg(s), Kit.at(getLevel(), 1.25, 1.5, 1.75, 2, 2.25));
        }
    }

    class R extends BaseAbility {
        private final Recast recast = new Recast();
        private long castAt;
        R() {
            super("r_nocturne", "Paranoïa", Material.ECHO_SHARD, AbilitySlot.R,
                    new double[]{160, 130, 100}, 40, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 150, 275, 400) + 1.20 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            if (recast.active()) {
                if (System.currentTimeMillis() - castAt < 250) { cancelCast(); return; }
                Player target = Kit.aimedChampion(c, Kit.at(getLevel(), 25, 32.5, 40));
                if (target == null) { cancelCast(); Kit.msg(c, "Aucun champion visé", NamedTextColor.GRAY); return; }
                recast.close();
                clearCostOverride();
                double dmg = dmg(s);
                Kit.msg(target, "🌑 Nocturne fond sur toi !", NamedTextColor.DARK_RED);
                Fx.icon(target, Material.REDSTONE_BLOCK, 20);
                Fx.trail(c, Material.BLACK_CONCRETE, (int) (Kit.flatDistance(c.getLocation(), target.getLocation()) / 0.9) + 2);
                Fx.Model shade = Fx.model(c.getLocation(), c.getLocation().getYaw(), 1.1, 205, SPECTRE);
                shade.ride(c, 1.1, 204);
                fly(c, target, 18, shade, () -> {
                    Kit.phys(c, target, dmg);
                    Fx.slash(target.getLocation().add(0, 1, 0), Kit.facing(c), 2.6, 360, Material.PURPLE_STAINED_GLASS);
                    Fx.cut(target, Material.BLACK_CONCRETE, 4);
                    Fx.scatter(target.getLocation(), 2.4, Material.BLACK_CONCRETE, 12);
                    Kit.sound(c, Sound.ENTITY_WITHER_HURT, 1f, 0.6f);
                });
                return;
            }
            // Le spectre se dresse derrière lui et la nuit déferle
            Location at = c.getLocation();
            Fx.Model shade = Fx.model(at.clone().subtract(0, 3, 0), at.getYaw(), 1.6, 34, SPECTRE);
            Kit.repeat(0, 1, 30, i -> {
                shade.move(at.clone().add(0, i < 8 ? -3 + 3.4 * i / 8.0 : 0.4, 0));
                if (i == 24) shade.pose(at.getYaw(), 0, 3, 6);
            });
            Fx.wave(at, 6, Material.BLACK_STAINED_GLASS, 14);
            Fx.scatter(at, 4, Material.BLACK_CONCRETE, 14);
            castAt = System.currentTimeMillis();
            for (Player p : Kit.allEnemies(c)) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 120, 0, false, false));
                Kit.msg(p, "🌑 PARANOÏA", NamedTextColor.DARK_RED);
                p.playSound(p.getLocation(), Sound.AMBIENT_CAVE, 1f, 0.6f);
            }
            Kit.msg(c, "🌑 Relance sur un champion pour fondre sur lui (6 s)", NamedTextColor.DARK_PURPLE);
            deferCooldown();
            overrideCost(0);
            recast.open(120, () -> { clearCostOverride(); triggerCooldown(c, s); reduceCooldown(c, 6); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Plonge tous les champions ennemis dans le noir pendant 6 s. Relance : vole jusqu'à un champion visé (%.0f blocs) et lui inflige %.0f dégâts physiques.",
                    Kit.at(getLevel(), 25, 32.5, 40), dmg(s));
        }
    }

    /** Vol au-dessus des murs jusqu'à la cible, à {@code speed} blocs/s. */
    private static void fly(Player c, LivingEntity t, double speed, Fx.Model shade, Runnable onArrive) {
        new BukkitRunnable() { int n = 0; @Override public void run() {
            if (!Kit.alive(c) || !Kit.hasChampion(c) || !c.getWorld().equals(t.getWorld()) || n++ > 200) { cancel(); shade.remove(); return; }
            c.setFallDistance(0);
            if (Kit.immobilized(c) || !Kit.alive(t)) { cancel(); shade.remove(); land(c, c.getLocation()); return; }
            Location at = c.getLocation();
            double left = Kit.flatDistance(at, t.getLocation());
            if (left <= 1.6) {
                cancel();
                shade.remove();
                land(c, t.getLocation().subtract(Kit.toward(at, t.getLocation()).multiply(1.2)));
                onArrive.run();
                return;
            }
            Location next = at.clone().add(Kit.toward(at, t.getLocation()).multiply(Math.min(speed / 20, left - 1.4)));
            next.setY(at.getY() + Math.clamp(t.getLocation().getY() + (left > 5 ? 4 : 0.5) - at.getY(), -0.8, 0.8));
            c.teleport(next);
        }}.runTaskTimer(fr.lolmc.LolPlugin.getInstance(), 0L, 1L);
    }
    /** Pose le joueur au plus près de {@code at}, hors des murs. */
    private static void land(Player c, Location at) {
        if (Kit.blinkTo(c, at)) return;
        for (int r = 1; r <= 4; r++) for (int a = 0; a < 8; a++)
            if (Kit.blinkTo(c, at.clone().add(Math.cos(a * Math.PI / 4) * r, 0, Math.sin(a * Math.PI / 4) * r))) return;
    }

    /** Modèle qui avance avec son projectile (mêmes départ, direction et vitesse) ; à retirer à l'impact. */
    private static Fx.Model launch(List<Fx.Part> parts, Location from, Vector dir, double scale, double speed, int ticks) {
        Location aim = from.clone().setDirection(dir);
        Fx.Model m = Fx.model(from, aim.getYaw(), scale, ticks, parts);
        m.pose(aim.getYaw(), aim.getPitch(), scale, 1);
        Vector v = dir.clone().normalize().multiply(speed / 20);
        Kit.repeat(0, 1, ticks, i -> { if (m.alive()) m.move(from.clone().add(v.clone().multiply(i + 1))); });
        return m;
    }
}
