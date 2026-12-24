package fr.lolmc.champion.impl.adc;

import org.bukkit.entity.Display;
import java.util.List;
import fr.lolmc.champion.kit.Fx;
import fr.lolmc.LolPlugin;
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
import fr.lolmc.champion.kit.Recast;
import fr.lolmc.champion.kit.Stacks;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Kalista, valeurs du wiki LoL. */
public final class Kalista extends BaseChampion {

    private final Stacks spears = new Stacks(254, 4000); // lances plantées (Extirpation)
    private UUID oathsworn;                              // allié lié
    private int bindTicks = 0;
    private final Map<UUID, Long> soulMark = new HashMap<>();
    private final Map<UUID, List<Display>> stuck = new HashMap<>(); // lances affichées au-dessus des cibles

    private static final List<Fx.Part> SPEAR = List.of( // lance spectrale
            new Fx.Part(Material.DARK_PRISMARINE, 0, 0, -0.5, 0.1, 0.1, 2.2), new Fx.Part(Material.LIGHT_BLUE_CONCRETE, 0, 0, 0.75, 0.32, 0.08, 0.5),
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, 1.15, 0.16, 0.07, 0.5), new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0, 0.1, 0.3, 0.3, 0.9));
    private static final List<Fx.Part> SENTINEL = List.of( // âme encapuchonnée portant une lanterne
            new Fx.Part(Material.LIGHT_BLUE_STAINED_GLASS, 0, 0.9, 0, 0.7, 1.0, 0.5), new Fx.Part(Material.CYAN_STAINED_GLASS, 0, 0.25, -0.15, 0.5, 0.6, 0.35, 0.4),
            new Fx.Part(Material.DARK_PRISMARINE, 0, 1.65, 0, 0.55, 0.5, 0.5), new Fx.Part(Material.BLACK_CONCRETE, 0, 1.6, 0.24, 0.36, 0.32, 0.06),
            new Fx.Part(Material.SEA_LANTERN, 0.09, 1.64, 0.28, 0.07, 0.07, 0.04), new Fx.Part(Material.SEA_LANTERN, -0.09, 1.64, 0.28, 0.07, 0.07, 0.04),
            new Fx.Part(Material.CYAN_STAINED_GLASS, 0.42, 1.15, 0.3, 0.16, 0.16, 0.7), new Fx.Part(Material.SOUL_LANTERN, 0.15, 0.95, 0.4, 0.9, 0.9, 0.9));
    private void showSpears(LivingEntity t, int n) {
        List<Display> old = stuck.remove(t.getUniqueId());
        if (old != null) Fx.clear(old);
        stuck.keySet().removeIf(id -> spears.get(id) == 0);
        if (n > 0) stuck.put(t.getUniqueId(), Fx.itemOn(t, Material.TRIDENT, 2.8, 0.45 + 0.07 * Math.min(n, 10), 80));
    }

    public Kalista() {
        super("kalista", "Kalista", ChampionRole.ADC,
                new ChampionStats(560, 57, 0, 24, 33, 0.694, 0, 330, 5.25, 4));
        getStats().setGrowthStats(114, 4.75, 5.2, 1.1, 0.045, 0.75);
        setLolAttackRange(525);
    }

    @Override protected void registerAbilities() {
        setAbility(0, new AA()); setAbility(1, new Q());
        setAbility(2, new W()); setAbility(3, new E()); setAbility(4, new R());
        initSystems(4, ResourceSystem.ResourceType.MANA, 300, 45, 6.3, 0.8);
    }

    // ── Passif Maintien martial ──

    /** Direction des touches de déplacement, ou null si le joueur ne se déplace pas. */
    private static Vector steering(Player c) {
        var in = c.getCurrentInput();
        int ahead = (in.isForward() ? 1 : 0) - (in.isBackward() ? 1 : 0), side = (in.isRight() ? 1 : 0) - (in.isLeft() ? 1 : 0);
        if (ahead == 0 && side == 0) return null;
        Vector f = Kit.facing(c), right = new Vector(-f.getZ(), 0, f.getX());
        return f.multiply(ahead).add(right.multiply(side)).normalize();
    }
    private int boots(Player c) {
        var inv = LolPlugin.getInstance().getShopListener().getOrCreate(c);
        return !inv.hasBoots() ? 0 : inv.hasItem("boots_speed") ? 1 : 2;
    }
    /** Petit bond après une attaque ou Perforation, dans la direction des touches. */
    private void hop(Player c, Vector aim, boolean pierce) {
        Vector dir = steering(c);
        if (dir == null || Kit.immobilized(c) || !Kit.alive(c)) return;
        int b = boots(c);
        double cos = dir.dot(aim), dist;
        if (pierce) dist = 3 - 1.5 * Math.max(0, -cos);
        else {
            double max = new double[]{2.40, 2.63, 2.80}[b], min = new double[]{1.40, 1.53, 1.66}[b];
            dist = cos > 0 ? max - (max - min) * cos : max - (max - 2.25) * -cos;
        }
        Fx.trail(c, Material.LIGHT_BLUE_STAINED_GLASS, 6);
        Kit.dash(c, c.getLocation().add(dir.multiply(dist)), new double[]{10.25, 11, 11.6}[b], null);
    }

    // ── Allié lié ──

    private Player partner() {
        Player p = oathsworn == null ? null : Bukkit.getPlayer(oathsworn);
        return p != null && Kit.hasChampion(p) ? p : null;
    }
    /** Lance noire : rester accroupi 1 s en visant un allié le lie jusqu'à la fin de la partie. */
    @Override public void onTick(Player self) {
        if (partner() != null) return;
        Player ally = self.isSneaking() ? Kit.aimedAlly(self, 11) : null;
        if (ally == null) { bindTicks = 0; return; }
        Kit.msg(self, "🔗 Serment avec " + ally.getName() + "…", NamedTextColor.AQUA);
        if ((bindTicks += 5) < 20) return;
        oathsworn = ally.getUniqueId();
        Fx.link(self, ally, Material.LIGHT_BLUE_CONCRETE, 0.2, 30);
        Fx.rise(ally, Material.LIGHT_BLUE_STAINED_GLASS, 10);
        Kit.msg(self, "🔗 " + ally.getName() + " est ton allié lié", NamedTextColor.AQUA);
        Kit.msg(ally, "🔗 Kalista t'a choisi comme allié lié", NamedTextColor.AQUA);
        Kit.sound(self, Sound.BLOCK_BELL_RESONATE, 1f, 1.2f);
    }

    /** Sentinelle (passif) : bonus quand Kalista et son allié lié combattent la même cible. */
    private void soulStrike(Player c, LivingEntity t) {
        int r = Kit.rank(c, 2);
        Player ally = partner();
        if (r == 0 || ally == null || !Kit.alive(ally) || !Kit.alive(t) || !ally.getWorld().equals(c.getWorld())) return;
        if (ally.getLocation().distance(c.getLocation()) > 11
                || ally.getLocation().distance(t.getLocation()) > Kit.champ(ally).getAutoAttackRange() + 1) return;
        long now = System.currentTimeMillis();
        if (soulMark.getOrDefault(t.getUniqueId(), 0L) > now) return;
        soulMark.put(t.getUniqueId(), now + 10_000);
        double d = Kit.at(r, 0.10, 0.12, 0.14, 0.16, 0.18) * Kit.maxHp(t);
        Kit.magic(c, t, Kit.isChampion(t) ? d : Math.min(d, Kit.at(r, 100, 125, 150, 175, 200)));
        Fx.explode(t.getLocation(), 1.4, Material.LIGHT_BLUE_STAINED_GLASS, Material.SOUL_SAND);
    }

    class AA extends BasicAttackAbility {
        AA() { super("kalista", Material.TRIDENT, 6.55, DamageType.PHYSICAL); }
        @Override protected void onHit(Player c, ChampionStats s, LivingEntity t, double dmg) {
            showSpears(t, spears.add(t));
            soulStrike(c, t);
            hop(c, Kit.toward(c.getLocation(), t.getLocation()), false);
        }
    }

    class Q extends BaseAbility {
        Q() {
            super("q_kalista", "Perforation", Material.TRIDENT, AbilitySlot.Q, new double[]{9}, 12, 0, DamageType.PHYSICAL);
            resourceCosts = new double[]{60, 65, 70, 75, 80};
            previewLine(12, 0.8);
        }
        private double dmg(ChampionStats s) { return Kit.at(getLevel(), 10, 75, 140, 205, 270) + 1.05 * s.getFinalAD(); }
        /** Une cible tuée laisse passer la lance, qui transmet ses cumuls à l'ennemi suivant. */
        private void fire(Player c, Location from, Vector dir, double range, double dmg, int carried, LivingEntity skip) {
            Fx.Model lance = launch(SPEAR, from, dir, 1, 24, 13);
            Kit.shotFrom(c, from, dir, range, 0.4, 24, false, null, e -> !e.equals(skip), e -> {
                int n = spears.add(e.getUniqueId(), 1 + carried);
                Kit.phys(c, e, dmg);
                Fx.cut(e, Material.LIGHT_BLUE_CONCRETE, 1);
                Fx.scatter(e.getLocation().add(0, 0.9, 0), 1, Material.LIGHT_BLUE_STAINED_GLASS, 6);
                showSpears(e, n);
                if (Kit.alive(e) && Kit.hp(e) > 0) { soulStrike(c, e); return; }
                Location at = e.getLocation().add(0, 1, 0);
                double left = range - from.distance(at);
                if (left > 0.5) fire(c, at, dir, left, dmg, n, e);
            }, (hit, end) -> lance.remove());
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            fire(c, c.getEyeLocation(), c.getEyeLocation().getDirection(), 12, dmg(s), 0, null);
            Kit.sound(c, Sound.ITEM_TRIDENT_THROW, 1f, 1.2f);
            Kit.later(5, () -> hop(c, Kit.facing(c), true));
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Lance : %.0f dégâts physiques. Si elle tue, elle continue et transmet ses lances plantées. Kalista peut bondir ensuite.", dmg(s));
        }
    }

    class W extends BaseAbility {
        W() {
            super("w_kalista", "Sentinelle", Material.SOUL_LANTERN, AbilitySlot.W,
                    new double[]{90, 80, 70, 60, 50}, 50, 0, DamageType.MAGICAL);
            maxCharges = 2; chargeLockout = 30;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            // 0,5 s d'incantation avant l'envoi de l'âme
            Kit.slow(c, 0.95, 10);
            Fx.rise(c, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            Fx.orbit(c, Material.SOUL_LANTERN, 2, 0.9, 10);
            Kit.sound(c, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.7f, 1.6f);
            Kit.later(10, () -> { if (Kit.alive(c) && Kit.hasChampion(c)) send(c); });
        }
        private void send(Player c) {
            Location a = c.getLocation().add(0, 0.5, 0);
            double len = Math.max(14, Math.min(50, Kit.flatDistance(a, Kit.ground(c, 50))));
            Vector dir = Kit.facing(c);
            double total = 6 * len; // trois allers-retours
            int times = (int) Math.ceil(total / 1.4) + 1;
            double[] walked = {0};
            Player[] seen = {null};
            int[] chase = {0};
            Location at = a.clone(), shown = a.clone();
            float[] yaw = {a.clone().setDirection(dir).getYaw()};
            Fx.Model ghost = Fx.model(a, yaw[0], 1, (times + 8) * 10 + 5, SENTINEL);
            Kit.repeat(0, 1, (times + 8) * 10, k -> { // glisse en douceur vers le point calculé toutes les 0,5 s
                if (!ghost.alive()) return;
                shown.add(at.toVector().subtract(shown.toVector()).multiply(1.0 / (10 - k % 10)));
                ghost.move(shown);
            });
            Kit.repeat(0, 10, times + 8, i -> {
                if (!ghost.alive()) return;
                if (!c.isOnline() || !Kit.hasChampion(c) || walked[0] >= total || chase[0] >= 8) { ghost.remove(); return; }
                if (seen[0] == null) {
                    walked[0] += 1.4 + Math.max(0, 1 - i * 0.05); // départ rapide
                    double x = walked[0] % (2 * len);
                    Location next = a.clone().add(dir.clone().multiply(x <= len ? x : 2 * len - x));
                    at.set(next.getX(), next.getY(), next.getZ());
                    for (Player e : Kit.enemyChampions(c, at, 4.5)) if (Kit.alive(e)) { seen[0] = e; break; }
                    if (seen[0] != null) Fx.icon(seen[0], Material.ENDER_EYE, 80);
                    if (seen[0] != null) Kit.msg(c, "👁 Sentinelle : " + seen[0].getName() + " repéré", NamedTextColor.AQUA);
                } else { // le poursuit et le révèle 4 s
                    chase[0]++;
                    if (!Kit.alive(seen[0]) || !seen[0].getWorld().equals(at.getWorld())) { ghost.remove(); return; }
                    Location e = seen[0].getLocation();
                    at.set(e.getX(), e.getY() + 2.2, e.getZ());
                    Kit.reveal(c, seen[0], 15);
                }
                Vector way = at.toVector().subtract(shown.toVector()).setY(0);
                if (way.lengthSquared() > 0.05) {
                    yaw[0] = a.clone().setDirection(way).getYaw();
                    ghost.pose(yaw[0], 0, 1, 6);
                }
                if (i % 3 == 0 && seen[0] == null) Kit.ring(at.clone().subtract(0, 0.4, 0), 4.5, Material.LIGHT_BLUE_STAINED_GLASS, 14); // champ de vision
            });
            Kit.sound(c, Sound.PARTICLE_SOUL_ESCAPE, 1f, 0.8f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Passif : attaquer la même cible que l'allié lié inflige %.0f%% de ses PV max en dégâts magiques. Actif : une sentinelle fait 3 allers-retours et révèle le premier champion vu.",
                    Kit.at(getLevel(), 10, 12, 14, 16, 18));
        }
    }

    class E extends BaseAbility {
        E() {
            super("e_kalista", "Extirpation", Material.SPECTRAL_ARROW, AbilitySlot.E,
                    new double[]{10, 9.5, 9, 8.5, 8}, 11, 0, DamageType.PHYSICAL);
            resourceCost = 30;
        }
        /** Les lances s'arrachent de la cible vers Kalista : une par cumul, 8 au plus. */
        private void rip(Player c, LivingEntity e, int n) {
            Location body = e.getLocation().add(0, 1.1, 0);
            Vector back = Kit.toward(e.getLocation(), c.getLocation());
            for (int i = 0; i < Math.min(8, n); i++) {
                double a = (i % 2 == 0 ? 1 : -1) * 0.25 * ((i + 1) / 2);
                Vector d = back.clone().rotateAroundY(a).setY(0.35 + 0.15 * (i % 3));
                Fx.thrust(body, d, 2.4 + 0.2 * (i % 3), 0.18, i % 2 == 0 ? Material.LIGHT_BLUE_CONCRETE : Material.DARK_PRISMARINE);
            }
            Fx.link(e, c, Material.LIGHT_BLUE_STAINED_GLASS, 0.12, 5);
            Fx.cut(e, Material.LIGHT_BLUE_CONCRETE, Math.min(3, 1 + n / 3));
        }
        private double base(ChampionStats s) { return Kit.at(getLevel(), 5, 15, 25, 35, 45) + 0.70 * s.getFinalAD() + 0.65 * s.getFinalAP(); }
        private double extra(ChampionStats s) {
            return Kit.at(getLevel(), 7, 14, 21, 28, 35) + Kit.at(getLevel(), 0.20, 0.275, 0.35, 0.425, 0.50) * s.getFinalAD() + 0.50 * s.getFinalAP();
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            double slow = Kit.at(getLevel(), 0.10, 0.18, 0.26, 0.34, 0.42) + 0.05 * s.getFinalAP() / 100;
            boolean any = false;
            int kills = 0, victims = 0;
            for (var e : Kit.enemies(c, c.getLocation(), 11)) {
                if (spears.get(e) == 0 || fr.lolmc.util.Untargetable.is(e)) continue;
                any = true;
                int n = spears.consume(e);
                showSpears(e, 0);
                if (victims++ < 6) rip(c, e, n);
                Kit.phys(c, e, (base(s) + (n - 1) * extra(s)) * (Kit.isEpic(e) ? 0.5 : 1));
                if (Kit.alive(e) && Kit.hp(e) > 0) Kit.slow(e, slow, 40); else kills++;
            }
            if (!any) { cancelCast(); Kit.msg(c, "Aucune lance plantée à portée", NamedTextColor.GRAY); return; }
            if (kills > 0) { // un mort : sort rendu et mana
                deferCooldown();
                Kit.resource(c, Kit.at(getLevel(), 10, 15, 20, 25, 30));
            }
            Kit.sound(c, Sound.ITEM_TRIDENT_RETURN, 1f, 0.7f);
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Arrache les lances plantées (attaques et Perforation) : %.0f dégâts physiques + %.0f par lance supplémentaire, et ralentit 2 s. Un ennemi tué rend le sort.",
                    base(s), extra(s));
        }
    }

    class R extends BaseAbility {
        private final Recast held = new Recast();
        R() {
            super("r_kalista", "Appel du destin", Material.ECHO_SHARD, AbilitySlot.R,
                    new double[]{160, 140, 120}, 11, 0, DamageType.PHYSICAL);
            resourceCost = 100;
        }
        @Override public void cast(Player c, ChampionStats s, Player t) {
            Player ally = partner();
            if (held.active()) { cancelCast(); return; }
            if (ally == null || !Kit.alive(ally) || !ally.getWorld().equals(c.getWorld())
                    || ally.getLocation().distance(c.getLocation()) > 11) {
                cancelCast();
                Kit.msg(c, ally == null ? "Lie d'abord un allié : accroupis-toi 1 s en le visant" : "Allié lié trop loin", NamedTextColor.GRAY);
                return;
            }
            int up = (int) Kit.at(getLevel(), 20, 30, 40);
            held.open(110, null);
            Kit.cleanse(ally);
            Kit.sound(c, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 1f, 1.4f);
            Location from = ally.getLocation();
            Fx.rise(ally, Material.LIGHT_BLUE_STAINED_GLASS, 10);
            Fx.link(c, ally, Material.LIGHT_BLUE_CONCRETE, 0.25, 20); // attiré pendant 1 s
            List<Display> soul = Fx.itemOn(c, Material.SOUL_LANTERN, 2.7, 0.9, 82); // l'allié est retenu
            boolean[] done = {false}, released = {!ally.isSneaking()};
            Kit.repeat(0, 1, 81, i -> {
                if (done[0]) return;
                if (!Kit.alive(ally) || !Kit.hasChampion(ally) || !Kit.alive(c) || !Kit.hasChampion(c)) { done[0] = true; held.close(); Fx.clear(soul); return; }
                if (i % 10 == 0) Fx.orbit(c, Material.TRIDENT, 4, 1.1, 10);
                if (i % 5 == 0) { // par petites tranches : tout s'arrête dès qu'il s'élance
                    Kit.untargetable(ally, 7); Kit.disarm(ally, 6); Kit.silence(ally, 6);
                    Kit.msg(ally, "🔱 Vise puis accroupis-toi pour t'élancer !", NamedTextColor.AQUA);
                }
                if (!ally.isSneaking()) released[0] = true;
                if (i >= 20 && released[0] && ally.isSneaking() || i >= 80) {
                    done[0] = true;
                    held.close();
                    Fx.clear(soul);
                    // Sans choix de l'allié : direction du regard de Kalista
                    launch(ally, i >= 80 ? Kit.facing(c) : Kit.facing(ally), up);
                    return;
                }
                Location to = c.getLocation().add(Kit.facing(c).multiply(-0.8));
                Location l = i >= 20 ? to : from.clone().add(to.toVector().subtract(from.toVector()).multiply(i / 20.0));
                if (!Kit.free(l)) l = c.getLocation();
                l.setYaw(ally.getLocation().getYaw()); l.setPitch(ally.getLocation().getPitch());
                ally.setFallDistance(0);
                ally.teleport(l);
            });
        }
        private void launch(Player ally, Vector dir, int up) {
            // L'allié devient la pointe d'une lance spectrale géante
            double yaw = ally.getLocation().setDirection(dir).getYaw();
            Fx.Model lance = Fx.model(ally.getLocation().add(0, 1, 0), yaw, 2.2, 16, SPEAR);
            Kit.repeat(0, 1, 15, i -> { if (lance.alive()) lance.move(ally.getLocation().add(0, 1, 0)); });
            Fx.trail(ally, Material.LIGHT_BLUE_STAINED_GLASS, 12);
            Kit.sound(ally, Sound.ITEM_TRIDENT_RIPTIDE_3, 1f, 0.8f);
            Kit.dashThrough(ally, dir, 12, 20, 1, Kit::isChampion, () -> {
                lance.remove();
                for (var e : Kit.enemies(ally, ally.getLocation(), 2.5)) {
                    Kit.knockback(e, ally.getLocation(), 1.5, 8);
                    Kit.knockup(e, up);
                }
                Fx.explode(ally.getLocation(), 2.5, Material.LIGHT_BLUE_STAINED_GLASS, Material.LIGHT_BLUE_CONCRETE);
                Fx.spikes(ally.getLocation(), 2.3, 12, Material.DARK_PRISMARINE, 12);
                Kit.sound(ally, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.4f);
            });
        }
        @Override public String getDynamicDescription(ChampionStats s) {
            return String.format("Attire l'allié lié et le rend intouchable (4 s au plus). Il s'élance en s'accroupissant et projette les ennemis à l'arrivée pendant %.1f s.",
                    Kit.at(getLevel(), 1, 1.5, 2));
        }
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
