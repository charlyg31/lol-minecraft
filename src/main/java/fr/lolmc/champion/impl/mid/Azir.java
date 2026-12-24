package fr.lolmc.champion.impl.mid;

import fr.lolmc.LolPlugin;
import fr.lolmc.ability.base.BaseAbility;
import fr.lolmc.ability.base.BasicAttackAbility;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.champion.kit.Kit;
import fr.lolmc.champion.kit.Summon;
import fr.lolmc.game.GameStructure;
import fr.lolmc.instance.InstanceHelper;
import fr.lolmc.stats.ChampionStats;
import fr.lolmc.stats.ResourceSystem;
import fr.lolmc.util.TargetingUtil.DmgType;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.Husk;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Azir, valeurs du wiki LoL. */
public final class Azir extends BaseChampion {

    private static final String SOLDIER = "Soldat des sables", DISC = "Disque solaire";
    private static final double AA_RANGE = 6.8, COMMAND = 6.6, STAB = 4.25; // portées en blocs

    // Soldats qui portent l'attaque en cours (vide : attaque normale)
    private List<Summon> stabbing = List.of();
    // Passif : Disque solaire sur les ruines d'une tourelle
    private long discReadyAt = 0;
    private int kneeling = 0;

    public Azir() {
        super("azir", "Azir", ChampionRole.MID,
                new ChampionStats(575, 56, 0, 25, 30, 0.625, 0, 330, 5.5, 7));
        getStats().setGrowthStats(108, 3.5, 5, 1.3, 0.06, 0.75);
        setLolAttackRange(550);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(7, ResourceSystem.ResourceType.MANA, 320, 50, 8, 0.8);
    }

    /** Orientation Minecraft d'une direction. */
    private static double yaw(Vector d) { return Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }
    /** Disque solaire doré sur son socle. */
    private static Fx.Model discModel(Location at, int life) {
        Material gold = Material.GOLD_BLOCK, stone = Material.CHISELED_SANDSTONE;
        return Fx.model(at, 0, 1.2, life, List.of(new Fx.Part(stone, 0, 0.3, 0, 2.2, 0.6, 2.2), new Fx.Part(stone, 0, 1.1, -0.6, 0.7, 1.2, 0.5),
                new Fx.Part(gold, 0, 3, -0.6, 2.8, 1.5, 0.25), new Fx.Part(gold, 0, 3, -0.6, 1.5, 2.8, 0.25), new Fx.Part(gold, 0, 3, -0.6, 2.3, 2.3, 0.22),
                new Fx.Part(Material.SHROOMLIGHT, 0, 3, -0.6, 1.1, 1.1, 0.4), new Fx.Part(Material.LAPIS_BLOCK, 0, 4.7, -0.6, 0.35, 0.7, 0.2),
                new Fx.Part(gold, 1.8, 3, -0.6, 0.8, 0.3, 0.2), new Fx.Part(gold, -1.8, 3, -0.6, 0.8, 0.3, 0.2)));
    }

    private double byLvl(double a, double b) { return a + (b - a) * (getLevelSystem().getLevel() - 1) / 17.0; }
    private double soldierDamage(int rank) {
        return byLvl(0, 72) + Kit.at(rank, 50, 65, 80, 95, 110) + Kit.at(rank, 0.35, 0.425, 0.50, 0.575, 0.65) * getStats().getFinalAP();
    }

    /** Soldats à portée d'ordre d'Azir et capables de toucher la cible. */
    private List<Summon> soldiersReaching(Player c, LivingEntity t) {
        List<Summon> l = new ArrayList<>();
        for (Summon s : Summon.of(c, SOLDIER))
            if (s.location().getWorld().equals(t.getWorld()) && s.location().distance(c.getLocation()) <= COMMAND
                    && s.location().distance(t.getLocation()) <= STAB) l.add(s);
        return l;
    }

    @Override public void onTick(Player self) {
        // Portée d'attaque étendue si la cible verrouillée ou visée est à portée d'un soldat
        boolean reach = false;
        var aa = LolPlugin.getInstance().getAutoAttackManager();
        List<Summon> soldiers = Summon.of(self, SOLDIER);
        if (!soldiers.isEmpty()) {
            LivingEntity aimed = Kit.aimed(self, COMMAND + STAB);
            for (Summon s : soldiers) {
                if (!s.location().getWorld().equals(self.getWorld()) || s.location().distance(self.getLocation()) > 20) { s.end(); continue; }
                if (reach || s.location().distance(self.getLocation()) > COMMAND) continue;
                for (var e : Kit.enemies(self, s.location(), STAB))
                    if (e.equals(aimed) || aa.isLockedOn(self, e)) { reach = true; break; }
            }
        }
        setAutoAttackRange(reach ? COMMAND + STAB : AA_RANGE);
        tickDisc(self);
    }

    /** Accroupi 0,5 s près d'une tourelle détruite : le Disque solaire s'y élève. */
    private void tickDisc(Player self) {
        if (!self.isSneaking() || System.currentTimeMillis() < discReadyAt) { kneeling = 0; return; }
        if (++kneeling < 2) return;
        var map = InstanceHelper.mapManager(self);
        if (map == null) return;
        for (GameStructure g : map.getStructures()) {
            Location at = g.getCenter();
            if (g.getType() != GameStructure.Type.TURRET || !g.isDestroyed() || at == null
                    || !self.getWorld().equals(at.getWorld()) || Kit.flatDistance(at, self.getLocation()) > 7) continue;
            discReadyAt = System.currentTimeMillis() + 90000;
            Location spot = at.clone().add(0.5, 1, 0.5);
            Kit.ring(spot, 2, Material.GOLD_BLOCK, 100);
            Kit.msg(self, "☀ Le Disque solaire s'élève…", NamedTextColor.GOLD);
            Fx.Model disc = discModel(spot.clone().subtract(0, 6, 0), 1010); // il sort lentement des ruines
            Kit.repeat(0, 1, 100, i -> disc.move(spot.clone().subtract(0, 6 - 0.06 * (i + 1), 0)));
            Kit.later(101, () -> { if (self.isOnline() && Kit.hasChampion(self)) raiseDisc(self, spot, disc); else disc.remove(); });
            return;
        }
    }
    private void raiseDisc(Player self, Location spot, Fx.Model disc) {
        double res = byLvl(30, 90);
        Summon.of(self, spot, Blaze.class, DISC).hp(1750).resist(res, res).fixed().scale(1.8).life(900)
                .attack(byLvl(230, 410) + 0.40 * getStats().getFinalAP(), 0.833, 7.5, DmgType.MAGICAL)
                .ranged(Material.SUNFLOWER).onEnd(x -> disc.remove()).spawn();
        Fx.explode(spot, 2.5, Material.YELLOW_STAINED_GLASS, Material.GOLD_BLOCK);
        Kit.sound(self, Sound.BLOCK_BEACON_ACTIVATE, 1f, 0.7f);
    }

    /** Avec un soldat à portée, c'est lui qui frappe : l'attaque d'Azir n'inflige rien elle-même. */
    @Override public double basicAttackDamage(Player attacker, LivingEntity target, double ad, boolean crit) {
        stabbing = soldiersReaching(attacker, target);
        return stabbing.isEmpty() ? super.basicAttackDamage(attacker, target, ad, crit) : 0;
    }

    @Override public void onDeath(Player self, Player killer) { for (Summon s : Summon.of(self, SOLDIER)) s.end(); }

    class AA extends BasicAttackAbility {
        AA() { super("azir", Material.GOLD_NUGGET, 6.8, DamageType.MAGICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            List<Summon> group = stabbing;
            stabbing = List.of();
            double full = soldierDamage(Kit.rank(c, 2)), splash = byLvl(0.20, 1);
            Set<UUID> hit = new HashSet<>();
            boolean first = true;
            for (Summon g : group) {
                if (!g.alive()) continue;
                Vector dir = Kit.toward(g.location(), t.getLocation());
                Kit.magic(c, t, first ? full : full * 0.25); // les coups suivants sur la même cible : 25 %
                first = false;
                for (var e : Kit.inLine(c, g.location(), dir, STAB, 0.4))
                    if (!e.equals(t) && hit.add(e.getUniqueId())) Kit.magic(c, e, full * splash);
                g.mob().lookAt(t);
                g.mob().swingMainHand();
                Fx.thrust(g.location().add(0, 1.1, 0), dir, STAB, 0.5, Material.GOLD_BLOCK); // coup de lance
                Fx.cut(t, Material.YELLOW_STAINED_GLASS, 1);
            }
            if (!first) Kit.sound(c, Sound.ITEM_TRIDENT_HIT, 0.8f, 1.1f);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_azir", "Sables conquérants", Material.SAND, AbilitySlot.Q,
                    new double[]{14, 12, 10, 8, 6}, 7.4, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{70, 80, 90, 100, 110};
            previewCircle(7.4, 1.5);
        }
        private double dmg(ChampionStats s) {
            return Kit.at(getLevel(), 75, 95, 115, 135, 155) + Kit.at(getLevel(), 0.35, 0.40, 0.45, 0.50, 0.55) * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            List<Summon> soldiers = Summon.of(c, SOLDIER);
            if (soldiers.isEmpty()) { cancelCast(); Kit.msg(c, "Aucun soldat des sables", NamedTextColor.GRAY); return; }
            double dmg = dmg(s);
            Location dest = Kit.ground(c, 7.4);
            Vector dir = Kit.toward(c.getLocation(), dest), side = new Vector(-dir.getZ(), 0, dir.getX());
            Set<UUID> hit = new HashSet<>(); // un soldat de plus n'inflige rien de plus
            int n = soldiers.size();
            Kit.ring(dest, 1.5, Material.YELLOW_STAINED_GLASS, 20);
            for (int i = 0; i < n; i++) {
                Summon g = soldiers.get(i);
                Location from = g.location(), to = dest.clone().add(side.clone().multiply((i - (n - 1) / 2.0) * 1.3));
                if (!Kit.free(to)) to = dest.clone();
                Vector path = to.toVector().subtract(from.toVector());
                int steps = (int) Math.max(1, Math.ceil(path.length() / 0.8)); // 16 blocs/s
                Location start = from.clone();
                Fx.trail(g.mob(), Material.SAND, 4 + Math.min(60, steps));
                Kit.repeat(3, 1, Math.min(60, steps), k -> {
                    if (!g.alive() || !Kit.alive(c)) return;
                    Location at = start.clone().add(path.clone().multiply((k + 1) / (double) steps));
                    at.setDirection(dir);
                    g.mob().teleport(at);
                    for (var e : Kit.enemies(c, at, 1.5)) if (hit.add(e.getUniqueId())) {
                        Kit.magic(c, e, dmg);
                        Kit.slow(e, 0.25, 20);
                        Kit.impact(e, Material.SAND);
                    }
                });
            }
            Kit.sound(c, Sound.BLOCK_SAND_BREAK, 1f, 0.6f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Envoie tous les soldats vers le point visé : %.0f dégâts magiques aux ennemis traversés et ralentissement de 25%% (1 s).", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_azir", "Dresse-toi !", Material.GOLDEN_SWORD, AbilitySlot.W,
                    new double[]{12, 10.5, 9, 7.5, 6}, 5.25, 0, DamageType.MAGICAL);
            resourceCosts = new double[]{40, 35, 30, 25, 20};
            maxCharges = 2; chargeLockout = 1.5;
            previewCircle(5.25, 0.6);
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Location at = Kit.ground(c, 5.25);
            at.setDirection(Kit.facing(c));
            Kit.later(5, () -> {
                if (!Kit.alive(c)) return;
                Summon g = Summon.of(c, at, Husk.class, SOLDIER).hp(100).fixed().untargetable().life(200).spawn();
                var gear = g.mob().getEquipment();
                if (gear != null) { // garde dorée de Shurima
                    gear.setItemInMainHand(new ItemStack(Material.TRIDENT));
                    gear.setHelmet(new ItemStack(Material.GOLDEN_HELMET));
                    gear.setChestplate(new ItemStack(Material.GOLDEN_CHESTPLATE));
                }
                g.mob().setInvulnerable(true);
                g.mob().setCollidable(false);
                Fx.spikes(at, 0.9, 7, Material.SANDSTONE, 6);
                Fx.wave(at, 1.4, Material.SAND, 8);
            });
            Kit.sound(c, Sound.ENTITY_HUSK_AMBIENT, 0.8f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Soldat des sables (10 s). Quand Azir attaque près de lui, le soldat frappe en ligne : %.0f dégâts magiques, même au-delà de la portée d'Azir.",
                    soldierDamage(getLevel()));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_azir", "Sables mouvants", Material.SANDSTONE, AbilitySlot.E,
                    new double[]{22, 20.5, 19, 17.5, 16}, 11, 0, DamageType.MAGICAL);
            resourceCost = 60;
        }
        private double val(ChampionStats s) { return Kit.at(getLevel(), 70, 110, 150, 190, 230) + 0.60 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Summon best = null;
            double bestDot = -2;
            Vector look = Kit.facing(c);
            for (Summon g : Summon.of(c, SOLDIER)) {
                if (Kit.flatDistance(g.location(), c.getLocation()) > 11) continue;
                double dot = Kit.toward(c.getLocation(), g.location()).dot(look);
                if (dot > bestDot) { bestDot = dot; best = g; }
            }
            if (best == null) { cancelCast(); Kit.msg(c, "Aucun soldat des sables à portée", NamedTextColor.GRAY); return; }
            double val = val(s);
            Kit.shield(c, c, val, 30);
            Fx.shield(c, Material.YELLOW_STAINED_GLASS, 30);
            Fx.trail(c, Material.SAND, 14);
            Kit.dashThrough(c, Kit.toward(c.getLocation(), best.location()), Kit.flatDistance(c.getLocation(), best.location()), 17, 0.8, e -> {
                Kit.magic(c, e, val);
                Kit.impact(e, Material.SANDSTONE);
                if (!Kit.isChampion(e)) return false;
                getAbility(2).reduceCooldown(c, 100); // un champion touché rend une charge de soldat
                return true;
            }, null);
            Kit.sound(c, Sound.ITEM_TRIDENT_RIPTIDE_2, 0.8f, 1f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Bouclier de %.0f (1,5 s) et ruée vers un soldat : %.0f dégâts magiques aux ennemis traversés. S'arrête sur un champion et rend une charge de soldat.", val(s), val(s));
        }
    }

    class R extends BaseAbility {
        R() {
            super("r_azir", "Partition impériale", Material.CHISELED_SANDSTONE, AbilitySlot.R,
                    new double[]{120, 105, 90}, 5.75, 0, DamageType.MAGICAL);
            resourceCost = 100;
            previewLine(5.75, 7);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 200, 400, 600) + 0.75 * s.getFinalAP(); }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double dmg = dmg(s), half = Kit.at(getLevel(), 3.1, 3.6, 4.1), wall = Kit.at(getLevel(), 3.75, 4.25, 4.75);
            Location from = c.getLocation().clone();
            Vector dir = Kit.facing(c);
            Kit.slow(c, 0.95, 10);
            // Annonce : la bande balayée par la charge
            Fx.model(from, yaw(dir), 1, 20, List.of(new Fx.Part(Material.YELLOW_STAINED_GLASS, 0, 0.06, 1.25, 2 * half, 0.04, 9),
                    new Fx.Part(Material.GOLD_BLOCK, half, 0.1, 1.25, 0.14, 0.12, 9), new Fx.Part(Material.GOLD_BLOCK, -half, 0.1, 1.25, 0.14, 0.12, 9)));
            Kit.later(5, () -> { // la charge part même si Azir meurt
                if (!c.isOnline() || !Kit.hasChampion(c)) return;
                Location back = from.clone().subtract(dir.clone().multiply(3.25));
                Fx.Model wallModel = phalanx(back, dir, wall);
                Set<UUID> hit = new HashSet<>();
                Kit.sound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.6f);
                Kit.repeat(0, 1, 13, i -> { // 9 blocs à 14 blocs/s : chacun est touché quand la ligne l'atteint
                    double front = Math.min(9, 0.7 * (i + 1));
                    wallModel.move(back.clone().add(dir.clone().multiply(front)));
                    if (!c.isOnline() || !Kit.hasChampion(c)) return;
                    for (var e : Kit.inLine(c, back, dir, front, half)) {
                        if (!hit.add(e.getUniqueId())) continue;
                        Kit.magic(c, e, dmg);
                        if (!Kit.alive(e)) continue;
                        double along = e.getLocation().toVector().subtract(from.toVector()).setY(0).dot(dir);
                        if (along < 6.5) Kit.push(e, dir, 6.8 - along, 14, null);
                        if (!Kit.isEpic(e)) Kit.stun(e, 20); // projeté pendant 1 s
                        Kit.impact(e, Material.GOLD_BLOCK);
                    }
                });
                Kit.later(14, () -> barrier(c, from.clone().add(dir.clone().multiply(5.75)), dir, wall));
            });
        }
        /** Ligne de soldats géants, boucliers dorés levés et lances pointées : elle charge puis reste en mur. */
        private Fx.Model phalanx(Location at, Vector dir, double half) {
            int n = (int) Math.round(2 * half / 1.2);
            List<Fx.Part> l = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                double x = (i - (n - 1) / 2.0) * 1.2;
                l.add(new Fx.Part(Material.CHISELED_SANDSTONE, x, 0.95, 0, 0.7, 1.9, 0.45));
                l.add(new Fx.Part(Material.SMOOTH_SANDSTONE, x, 2.15, 0, 0.48, 0.5, 0.48));
                l.add(new Fx.Part(Material.GOLD_BLOCK, x, 1.0, 0.38, 1.05, 1.5, 0.14));
                l.add(new Fx.Part(Material.LAPIS_BLOCK, x, 1.1, 0.47, 0.35, 0.35, 0.08));
                l.add(new Fx.Part(Material.GOLD_BLOCK, x + 0.45, 1.95, 0.7, 0.1, 0.1, 2.0, -0.25));
            }
            return Fx.model(at, yaw(dir), 1, 116, l);
        }
        /** Mur de boucliers de 5 s : repousse les ennemis, laisse passer les alliés. */
        private void barrier(Player c, Location mid, Vector dir, double half) {
            Vector side = new Vector(-dir.getZ(), 0, dir.getX());
            Map<UUID, Double> sides = new HashMap<>();
            Kit.repeat(0, 2, 50, i -> {
                if (c.isOnline() && Kit.hasChampion(c)) for (var e : Kit.enemies(c, mid, half + 2)) {
                    Vector to = e.getLocation().toVector().subtract(mid.toVector()).setY(0);
                    double along = to.dot(dir);
                    if (Math.abs(to.dot(side)) > half + 0.3) { sides.remove(e.getUniqueId()); continue; }
                    double sign = sides.computeIfAbsent(e.getUniqueId(), _ -> along >= 0 ? 1.0 : -1.0);
                    if (along * sign >= 0.8 || Kit.isEpic(e)) continue;
                    Location out = e.getLocation().add(dir.clone().multiply(sign * 0.9 - along));
                    if (Kit.free(out)) e.teleport(out);
                }
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Phalange de soldats : %.0f dégâts magiques et repousse les ennemis, puis forme un mur de 5 s que seuls les alliés traversent.", dmg(s));
        }
    }
}
