package fr.lolmc.champion.impl.jungle;

import java.util.List;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stealth;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Kha'Zix, valeurs du wiki LoL. */
public final class KhaZix extends BaseChampion {

    private static final String[] EVOLUTIONS = {"", "Griffes de faucheur", "Batterie de piques", "Ailes", "Occultation adaptative"};

    // Passif Menace invisible : prête dès qu'aucun champion ennemi ne le voit
    private boolean threat = true;
    // Évolutions choisies (1=Q … 4=R) : une par rang d'ultime
    private final boolean[] evolved = new boolean[5];
    private int holding = 0, hint = 0;

    /** Grappe de piques du Néant. */
    private static final List<Fx.Part> SPIKES = List.of(new Fx.Part(Material.PURPLE_CONCRETE, 0, 0, 0.3, 0.2, 0.2, 1.5),
            new Fx.Part(Material.AMETHYST_BLOCK, 0.32, 0.1, 0, 0.16, 0.16, 1.1), new Fx.Part(Material.AMETHYST_BLOCK, -0.32, 0.1, 0, 0.16, 0.16, 1.1),
            new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, 0.32, 0, 0.14, 0.14, 0.9), new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0, -0.3, 0, 0.14, 0.14, 0.9));
    /** Ailes d'insecte déployées pendant le bond. */
    private static final List<Fx.Part> WINGS = List.of(new Fx.Part(Material.PURPLE_STAINED_GLASS, 0.9, 1.5, -0.4, 1.4, 0.06, 0.7, 0.3), new Fx.Part(Material.PURPLE_STAINED_GLASS, -0.9, 1.5, -0.4, 1.4, 0.06, 0.7, 0.3),
            new Fx.Part(Material.MAGENTA_STAINED_GLASS, 0.7, 1.1, -0.6, 1, 0.06, 0.5, -0.3), new Fx.Part(Material.MAGENTA_STAINED_GLASS, -0.7, 1.1, -0.6, 1, 0.06, 0.5, -0.3));

    /** Modèle qui vole en ligne droite avec son projectile, jusqu'à la portée ou jusqu'à {@code done[0]}. */
    private static void fly(Location from, Vector dir, double speed, double range, boolean[] done, List<Fx.Part> parts) {
        if (dir.lengthSquared() < 1e-9) return;
        Vector d = dir.clone().normalize();
        Location at = from.clone().setDirection(d);
        double step = speed / 20;
        int n = (int) Math.ceil(range / step);
        Fx.Model m = Fx.model(from, at.getYaw(), 1, n + 5, parts);
        m.pose(at.getYaw(), at.getPitch(), 1, 1);
        Kit.repeat(0, 1, n + 1, i -> {
            if (done[0] || i >= n) { m.remove(); return; }
            m.move(from.clone().add(d.clone().multiply(Math.min(range, (i + 1) * step))));
        });
    }

    public KhaZix() {
        super("khazix", "Kha'Zix", ChampionRole.JUNGLE,
                new ChampionStats(643, 60, 0, 32, 32, 0.668, 0, 345, 1.25, 7.5));
        getStats().setGrowthStats(99, 3.1, 4.2, 2.05, 0.027, 0.75);
        setLolAttackRange(125);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7.5, ResourceSystem.ResourceType.MANA, 327, 40, 7.59, 0.5);
    }

    /** Isolée : aucun allié de la cible à proximité. */
    private boolean isolated(Player c, LivingEntity t) {
        for (var e : Kit.enemies(c, t.getLocation(), 3.75))
            if (!e.equals(t) && Kit.isMonster(e) == Kit.isMonster(t)) return false;
        return true;
    }

    @Override public void onTick(Player self) {
        if (!threat && Kit.allEnemies(self).stream().noneMatch(p -> p.canSee(self))) threat = true;
        evolve(self);
    }

    /** S'accroupir 1 s en tenant un sort le fait évoluer, s'il reste une évolution. */
    private void evolve(Player c) {
        int used = 0;
        for (boolean b : evolved) if (b) used++;
        if (Kit.rank(c, 4) <= used) { holding = 0; return; }
        int slot = c.getInventory().getHeldItemSlot();
        if (!c.isSneaking() || slot < 1 || slot > 4 || evolved[slot] || Kit.rank(c, slot) == 0) {
            holding = 0;
            if (hint++ % 16 == 0) Kit.msg(c, "🧬 Évolution disponible : tiens un sort et reste accroupi 1 s", NamedTextColor.LIGHT_PURPLE);
            return;
        }
        if (++holding < 4) return;
        holding = 0; hint = 1;
        evolved[slot] = true;
        if (slot == 1) setAutoAttackRange(getAutoAttackRange() + 0.5);
        refreshSlot(c, slot);
        Fx.explode(c.getLocation(), 1.6, Material.PURPLE_STAINED_GLASS, Material.AMETHYST_BLOCK);
        Fx.rise(c, Material.MAGENTA_STAINED_GLASS, 10);
        Kit.sound(c, Sound.ENTITY_WARDEN_EMERGE, 1f, 1.6f);
        Kit.msg(c, "🧬 " + EVOLUTIONS[slot] + " !", NamedTextColor.LIGHT_PURPLE);
    }

    @Override public void onTakedown(Player self, Player victim, boolean kill) {
        if (evolved[3]) getAbility(3).resetCooldown(self);
    }

    class AA extends BasicAttackAbility {
        AA() { super("khazix", Material.NETHERITE_HOE, 2.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            if (!threat || !Kit.isChampion(t)) return;
            threat = false;
            Kit.magic(c, t, Kit.byLevel(c, 22, 141) + 0.50 * s.getBonusAD());
            Kit.slow(t, 0.25, 40);
            Fx.cut(t, Material.PURPLE_STAINED_GLASS, 3);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_khazix", "Goût de la peur", Material.AMETHYST_SHARD, AbilitySlot.Q,
                    new double[]{4, 4, 4, 4, 4}, 3.25, 0, DamageType.PHYSICAL);
            resourceCost = 20;
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 80, 105, 130, 155, 180) + 1.05 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            LivingEntity target = Kit.aimed(c, evolved[1] ? 4.4 : 3.9);
            if (target == null) { cancelCast(); Kit.msg(c, "Aucune cible à portée", NamedTextColor.GRAY); return; }
            boolean alone = isolated(c, target);
            Kit.phys(c, target, alone ? dmg(s) * 2.1 : dmg(s));
            Fx.slash(c, evolved[1] ? 3.75 : 3.25, 70, Material.PURPLE_STAINED_GLASS);
            Fx.cut(target, alone ? Material.MAGENTA_CONCRETE : Material.PURPLE_CONCRETE, alone ? 4 : 2);
            if (alone) Fx.scatter(target.getLocation(), 1.2, Material.MAGENTA_CONCRETE, 8); // proie isolée
            Kit.sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, alone ? 0.6f : 1f);
            if (alone && evolved[1]) Kit.later(1, () -> reduceCooldown(c, getRemainingCooldown(c) * 0.45));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("%.0f dégâts physiques, %.0f si la cible est isolée.%s", dmg(s), dmg(s) * 2.1,
                    evolved[1] ? " Évolué : +0,5 bloc de portée (attaques aussi), recharge réduite de 45% sur une cible isolée." : "");
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_khazix", "Pique du Néant", Material.PRISMARINE_SHARD, AbilitySlot.W,
                    new double[]{9, 9, 9, 9, 9}, 10.25, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{55, 60, 65, 70, 75};
            previewLine(10.25, 1.4);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 75, 105, 135, 165, 195) + s.getBonusAD(); }
        private double heal(ChampionStats s) { return Kit.at(getLevel(), 55, 75, 95, 115, 135) + 0.50 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), heal = heal(s);
            boolean evo = evolved[2];
            Set<UUID> hit = new HashSet<>();
            boolean[] healed = {false};
            for (int a : evo ? new int[]{-22, 0, 22} : new int[]{0}) {
                Vector dir = c.getEyeLocation().getDirection().rotateAroundY(Math.toRadians(a));
                boolean[] done = {false};
                fly(c.getEyeLocation(), dir, 17, 10.25, done, SPIKES);
                Kit.shotFrom(c, c.getEyeLocation(), dir, 10.25, 0.7, 17, false, null, null, null, (l, at) -> {
                    done[0] = true;
                    if (!Kit.hasChampion(c)) return;
                    Location ground = at.clone().subtract(0, 1.3, 0);
                    Fx.spikes(ground, 2.5, evo ? 7 : 12, Material.PURPLE_CONCRETE, 5);
                    if (evo) Fx.scatter(ground, 2.75, Material.AMETHYST_BLOCK, 5);
                    else Fx.wave(ground, 2.75, Material.PURPLE_STAINED_GLASS, 8);
                    at.getWorld().playSound(at, Sound.BLOCK_AMETHYST_BLOCK_BREAK, 1f, 0.6f);
                    for (var e : Kit.enemies(c, at, 2.75)) {
                        if (!hit.add(e.getUniqueId())) continue;
                        double slow = isolated(c, e) ? 0.60 : 0.40;
                        Kit.phys(c, e, dmg);
                        if (evo) { Kit.slow(e, slow, 40); Kit.reveal(c, e, 45); }
                    }
                    if (!healed[0] && c.getWorld().equals(at.getWorld()) && c.getLocation().add(0, 1, 0).distance(at) <= 2.75) {
                        healed[0] = true;
                        Kit.heal(c, c, heal);
                        Fx.rise(c, Material.LIME_STAINED_GLASS, 6);
                    }
                });
            }
            Kit.sound(c, Sound.ENTITY_SHULKER_SHOOT, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Pique explosive : %.0f dégâts physiques ; soigne Kha'Zix de %.0f s'il est dans l'explosion.%s", dmg(s), heal(s),
                    evolved[2] ? " Évolué : trois piques, ralentissement de 40% (60% si isolé) et cible révélée." : "");
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_khazix", "Bond", Material.PHANTOM_MEMBRANE, AbilitySlot.E,
                    new double[]{20, 18, 16, 14, 12}, 7, 3, DamageType.PHYSICAL);
            resourceCost = 50;
            previewCircle(7, 3);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 65, 100, 135, 170, 205) + 0.40 * s.getBonusAD(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double range = evolved[3] ? 10 : 7, dmg = dmg(s);
            Location from = c.getLocation(), dest = Kit.ground(c, range);
            if (Kit.wallAhead(dest, Kit.facing(c), 1.2)) { // vise un mur : bondit par-dessus s'il y a la place
                Location over = behindWall(from, Kit.facing(c), range);
                if (over != null) dest = over;
            }
            for (int i = 0; i < 4 && !Kit.free(dest); i++) dest.add(0, 1, 0);
            if (Kit.immobilized(c) || !Kit.free(dest)) { cancelCast(); Kit.msg(c, "Bond impossible", NamedTextColor.GRAY); return; }
            Location end = dest;
            Vector path = end.toVector().subtract(from.toVector());
            int n = Math.max(6, (int) (path.length() * 1.2));
            Kit.sound(c, Sound.ENTITY_ENDER_DRAGON_FLAP, 1f, 1.4f);
            Kit.ring(end, 3, Material.PURPLE_STAINED_GLASS, n); // point de chute visible dès le départ
            if (n >= 6) Fx.disc(end, 3, Material.PURPLE_STAINED_GLASS, n);
            Fx.Model wings = Fx.model(from, from.getYaw(), 1, n + 2, WINGS);
            wings.ride(c, 1, n);
            Kit.repeat(0, 1, n, i -> {
                if (!Kit.alive(c)) return;
                if (Stealth.is(c)) wings.remove(); // devenu invisible en vol : rien ne le trahit
                else Fx.trail(c, Material.PURPLE_STAINED_GLASS, 1);
                if (i == n - 1) {
                    Kit.blinkTo(c, end);
                    c.setFallDistance(0);
                    Fx.explode(end, 3, Material.PURPLE_STAINED_GLASS, Material.PURPLE_CONCRETE);
                    Kit.sound(c, Sound.ENTITY_RAVAGER_STEP, 1f, 0.6f);
                    Kit.enemies(c, end, 3).forEach(e -> Kit.phys(c, e, dmg));
                    return;
                }
                double p = (i + 1) / (double) n;
                Location l = from.clone().add(path.clone().multiply(p)).add(0, Math.sin(Math.PI * p) * 3, 0);
                l.setYaw(c.getLocation().getYaw()); l.setPitch(c.getLocation().getPitch());
                c.teleport(l);
            });
        }
        private Location behindWall(Location from, Vector dir, double max) {
            boolean wall = false;
            for (double x = 0.5; x <= max; x += 0.5) {
                Location l = from.clone().add(dir.clone().multiply(x));
                if (!Kit.free(l.clone().add(0, 1, 0))) { wall = true; continue; }
                if (wall && Kit.free(l) && l.clone().subtract(0, 1, 0).getBlock().getType().isSolid()) return l;
            }
            return null;
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bondit au point visé : %.0f dégâts physiques autour de l'arrivée.%s", dmg(s),
                    evolved[3] ? " Évolué : portée de 10 blocs, recharge remise à zéro sur une élimination." : "");
        }
    }

    class R extends BaseAbility {
        private final Recast recast = new Recast();
        private long hiddenUntil;
        R() {
            super("r_khazix", "Assaut du Néant", Material.ENDER_EYE, AbilitySlot.R,
                    new double[]{100, 85, 70}, 0, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            long left = (hiddenUntil - System.currentTimeMillis()) / 50;
            if (recast.active() && left > 0) { cancelCast(); Stealth.invisible(c, (int) left); return; } // déjà invisible
            if (recast.active() && left > -40) { // relance possible 2 s après la fin de l'invisibilité
                cancelCast(); Kit.msg(c, "Assaut du Néant pas encore prêt", NamedTextColor.GRAY); return;
            }
            int ticks = evolved[4] ? 40 : 25, max = evolved[4] ? 3 : 2;
            hiddenUntil = System.currentTimeMillis() + ticks * 50L;
            Location spot = c.getLocation(); // il se dissout ici ; rien ne le suit ensuite
            Fx.sphere(spot.clone().add(0, 1, 0), 1.3, Material.PURPLE_STAINED_GLASS, 14);
            Fx.scatter(spot, 2, Material.BLACK_CONCRETE, 12);
            Fx.wave(spot, 2.2, Material.MAGENTA_STAINED_GLASS, 10);
            Stealth.invisible(c, ticks);
            Kit.speed(c, 0.40, ticks);
            threat = true;
            Kit.sound(c, Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 0.8f, 0.7f);
            if (recast.step() + 1 >= max) { recast.close(); clearCostOverride(); return; } // la recharge part ici
            deferCooldown(); overrideCost(0);
            recast.open(ticks + 240, () -> { clearCostOverride(); triggerCooldown(c, s); });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Invisible %s s avec +40%% de vitesse ; relançable %d fois, de 2 à 12 s après la fin de l'invisibilité. Chaque rang fait évoluer un sort : "
                    + "tiens-le et reste accroupi 1 s.", evolved[4] ? "2" : "1,25", evolved[4] ? 2 : 1);
        }
    }

    @Override public void onDeath(Player self, Player killer) { Stealth.end(self); threat = true; }
}
