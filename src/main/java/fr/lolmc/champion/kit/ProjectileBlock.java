package fr.lolmc.champion.kit;

import fr.lolmc.LolPlugin;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Protection mobile contre les projectiles ennemis autour d'un champion (Inébranlable de Braum,
 * Tourbillon de lames de Samira). Les projectiles la consultent comme le Mur du Vent de Yasuo.
 */
public final class ProjectileBlock {

    private ProjectileBlock() {}

    /** @param minDot cosinus du demi-angle protégé devant le porteur ; -1 = tout autour */
    private record Shield(UUID owner, long until, double radius, double minDot, Consumer<Player> onBlock) {}

    private static final CopyOnWriteArrayList<Shield> SHIELDS = new CopyOnWriteArrayList<>();

    /** Détruit tous les projectiles ennemis à moins de {@code radius} blocs. */
    public static void around(Player owner, double radius, int ticks) { add(owner, radius, ticks, -1, null); }

    /** Bloque les projectiles venant de face (arc de {@code angleDeg} degrés). */
    public static void front(Player owner, double radius, double angleDeg, int ticks, Consumer<Player> onBlock) {
        add(owner, radius, ticks, Math.cos(Math.toRadians(angleDeg / 2)), onBlock);
    }

    private static void add(Player owner, double radius, int ticks, double minDot, Consumer<Player> onBlock) {
        remove(owner);
        SHIELDS.add(new Shield(owner.getUniqueId(), System.currentTimeMillis() + ticks * 50L, radius, minDot, onBlock));
    }

    public static void remove(Player owner) { SHIELDS.removeIf(s -> s.owner().equals(owner.getUniqueId())); }

    /** Appelé par les projectiles : vrai si celui de {@code caster} est détruit en arrivant en {@code to}. */
    public static boolean blocks(Player caster, Location to) {
        if (SHIELDS.isEmpty()) return false;
        long now = System.currentTimeMillis();
        SHIELDS.removeIf(s -> s.until() < now);
        var teams = LolPlugin.getInstance().getTeamManager();
        for (Shield s : SHIELDS) {
            Player o = org.bukkit.Bukkit.getPlayer(s.owner());
            if (o == null || o.equals(caster) || !o.getWorld().equals(to.getWorld()) || teams.areAllies(o, caster)) continue;
            var d = to.toVector().subtract(o.getLocation().add(0, 1, 0).toVector());
            if (d.length() > s.radius()) continue;
            if (s.minDot() > -1) {
                var flat = d.clone().setY(0);
                var look = o.getLocation().getDirection().setY(0);
                if (flat.lengthSquared() > 1e-6 && look.lengthSquared() > 1e-6
                        && flat.normalize().dot(look.normalize()) < s.minDot()) continue;
            }
            if (s.onBlock() != null) s.onBlock().accept(caster);
            return true;
        }
        return false;
    }

    public static void clearAll() { SHIELDS.clear(); }
}
