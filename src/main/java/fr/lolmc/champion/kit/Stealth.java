package fr.lolmc.champion.kit;

import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Invisibilité et camouflage des champions. Le brouillard de guerre et les buissons consultent
 * {@link #hides} : la visibilité n'est jamais changée ailleurs.
 */
public final class Stealth {

    private Stealth() {}

    private record State(long until, double revealRange, boolean breaksOnAction) {}

    private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();

    /** Invisible {@code ticks} ticks ; attaquer ou lancer un sort y met fin. */
    public static void invisible(Player p, int ticks) { set(p, ticks, 0, true); }

    /** Camouflé : visible seulement des champions ennemis à moins de {@code revealRange} blocs. */
    public static void camouflage(Player p, int ticks, double revealRange) { set(p, ticks, revealRange, true); }

    /** @param breaksOnAction faux : attaquer ou lancer un sort ne révèle pas */
    public static void set(Player p, int ticks, double revealRange, boolean breaksOnAction) {
        STATES.put(p.getUniqueId(), new State(System.currentTimeMillis() + ticks * 50L, revealRange, breaksOnAction));
    }

    public static boolean is(Player p) { return state(p) != null; }

    public static void end(Player p) { STATES.remove(p.getUniqueId()); }

    /** Le joueur attaque ou lance un sort : fin de l'invisibilité, sauf si elle résiste aux actions. */
    public static void onAction(Player p) {
        State s = STATES.get(p.getUniqueId());
        if (s != null && s.breaksOnAction()) STATES.remove(p.getUniqueId());
    }

    /** {@code target} est-il caché à {@code viewer} (ennemi) par son invisibilité ? */
    public static boolean hides(Player viewer, Player target) {
        State s = state(target);
        if (s == null) return false;
        if (s.revealRange() <= 0) return true;
        return !viewer.getWorld().equals(target.getWorld())
                || viewer.getLocation().distanceSquared(target.getLocation()) > s.revealRange() * s.revealRange();
    }

    private static State state(Player p) {
        State s = STATES.get(p.getUniqueId());
        if (s == null) return null;
        if (s.until() < System.currentTimeMillis()) { STATES.remove(p.getUniqueId()); return null; }
        return s;
    }

    public static void clear(UUID id) { STATES.remove(id); }
    public static void clearAll() { STATES.clear(); }
}
