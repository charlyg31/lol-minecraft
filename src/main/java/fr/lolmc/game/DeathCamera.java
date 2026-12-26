package fr.lolmc.game;

import fr.lolmc.LolPlugin;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Vue d'un champion mort : il voit la partie par les yeux d'un allié vivant et ne peut pas voler
 * librement (il espionnerait l'équipe adverse). S'accroupir passe à l'allié suivant. Sans allié
 * vivant, il attend immobile à sa base (voir FreezeListener).
 */
public final class DeathCamera implements Listener {

    /** Au-delà, l'allié n'est pas encore chargé chez le mort : on se rapproche avant de prendre sa vue. */
    private static final double FAR = 24;

    private final Map<UUID, UUID> watched = new HashMap<>();
    private final Map<UUID, Location> lastSeen = new HashMap<>();
    /** Changement de vue fait par le plugin : ne pas le prendre pour un joueur qui s'accroupit. */
    private boolean switching = false;
    private final Map<UUID, Long> lastSwitch = new HashMap<>();

    private static boolean isDead(Player p) {
        return p.getGameMode() == GameMode.SPECTATOR
                && LolPlugin.getInstance().getChampionManager().hasChampion(p)
                && fr.lolmc.instance.InstanceHelper.gameManager(p).isDead(p);
    }

    /** Allié que ce mort a le droit de regarder : vivant, même équipe, même partie. */
    private static boolean canWatch(Player dead, Entity target) {
        return target instanceof Player ally && !ally.equals(dead) && ally.isOnline() && !ally.isDead()
                && ally.getGameMode() != GameMode.SPECTATOR && ally.getWorld().equals(dead.getWorld())
                && LolPlugin.getInstance().getChampionManager().hasChampion(ally)
                && LolPlugin.getInstance().getTeamManager().areAllies(dead, ally);
    }

    private static List<Player> allies(Player dead) {
        var list = new ArrayList<Player>();
        for (Player p : dead.getWorld().getPlayers()) if (canWatch(dead, p)) list.add(p);
        list.sort(Comparator.comparing(Player::getName));
        return list;
    }

    /** Appelé régulièrement pendant la mort. Renvoie l'allié regardé, ou null s'il n'y en a pas. */
    public Player update(Player dead) {
        UUID id = dead.getUniqueId();
        Player ally = watched.get(id) != null ? Bukkit.getPlayer(watched.get(id)) : null;
        if (ally == null || !canWatch(dead, ally)) {
            var list = allies(dead);
            if (list.isEmpty()) {
                if (watched.remove(id) != null) backToBase(dead);
                lastSeen.remove(id);
                return null;
            }
            // Le plus proche du lieu de la mort (ou de l'allié regardé juste avant)
            Location from = dead.getLocation();
            ally = list.stream().min(Comparator.comparingDouble(a -> a.getLocation().distanceSquared(from))).orElseThrow();
            watched.put(id, ally.getUniqueId());
        }
        follow(dead, ally);
        return ally;
    }

    private void follow(Player dead, Player ally) {
        Location at = ally.getLocation(), before = lastSeen.put(dead.getUniqueId(), at);
        // L'allié vient de se téléporter (rappel…) : le client a perdu sa vue, il faut la redonner
        boolean jumped = before != null && (!before.getWorld().equals(at.getWorld()) || before.distanceSquared(at) > FAR * FAR);
        if (!jumped && ally.equals(dead.getSpectatorTarget())) return;
        release(dead);
        if (jumped || dead.getLocation().distanceSquared(at) > FAR * FAR) {
            dead.teleport(at);
            Bukkit.getScheduler().runTaskLater(LolPlugin.getInstance(), () -> {
                if (dead.isOnline() && isDead(dead) && canWatch(dead, ally)
                        && ally.getUniqueId().equals(watched.get(dead.getUniqueId()))) dead.setSpectatorTarget(ally);
            }, 5L);
        } else dead.setSpectatorTarget(ally);
    }

    private void next(Player dead) {
        var list = allies(dead);
        if (list.size() < 2) return;
        int i = 0;
        for (int k = 0; k < list.size(); k++) if (list.get(k).getUniqueId().equals(watched.get(dead.getUniqueId()))) i = k;
        watched.put(dead.getUniqueId(), list.get((i + 1) % list.size()).getUniqueId());
        lastSeen.remove(dead.getUniqueId());
        update(dead);
    }

    private void backToBase(Player dead) {
        release(dead);
        var team = LolPlugin.getInstance().getTeamManager().getTeam(dead);
        Location base = team != null ? fr.lolmc.instance.InstanceHelper.mapManager(dead).getBaseSpawn(team) : null;
        if (base != null) dead.teleport(base);
    }

    /** Fin de la mort : rend sa propre vue au joueur. */
    public void stop(Player p) {
        watched.remove(p.getUniqueId());
        lastSeen.remove(p.getUniqueId());
        release(p);
    }

    private void release(Player p) {
        if (p.getGameMode() != GameMode.SPECTATOR || p.getSpectatorTarget() == null) return;
        switching = true;
        try { p.setSpectatorTarget(null); } finally { switching = false; }
    }

    // ── Rien d'autre qu'un allié ne peut être regardé ─────────────

    @EventHandler
    public void onStart(com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent e) {
        Player p = e.getPlayer();
        if (!isDead(p)) return;
        if (!canWatch(p, e.getNewSpectatorTarget())) { e.setCancelled(true); return; }
        watched.put(p.getUniqueId(), e.getNewSpectatorTarget().getUniqueId()); // clic sur un allié
    }

    /** S'accroupir quitte normalement la vue : ici, on passe à l'allié suivant. */
    @EventHandler
    public void onStop(com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent e) {
        Player p = e.getPlayer();
        if (switching || !p.isSneaking() || !isDead(p) || !canWatch(p, e.getSpectatorTarget())) return;
        e.setCancelled(true);
        // Touche maintenue : l'événement revient à chaque tick, un seul changement suffit
        long now = System.currentTimeMillis();
        if (now - lastSwitch.getOrDefault(p.getUniqueId(), 0L) < 400) { lastSwitch.put(p.getUniqueId(), now); return; }
        lastSwitch.put(p.getUniqueId(), now);
        Bukkit.getScheduler().runTaskLater(LolPlugin.getInstance(), () -> { if (p.isOnline() && isDead(p)) next(p); }, 1L);
    }

    /** Menu des spectateurs (touches 1 à 9) : il permettait de se téléporter sur un ennemi. */
    @EventHandler(priority = EventPriority.LOW)
    public void onSpectatorTeleport(PlayerTeleportEvent e) {
        if (e.getCause() != PlayerTeleportEvent.TeleportCause.SPECTATE || !isDead(e.getPlayer())) return;
        for (Player ally : allies(e.getPlayer()))
            if (ally.getWorld().equals(e.getTo().getWorld()) && ally.getLocation().distanceSquared(e.getTo()) < 9) return;
        e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        watched.remove(e.getPlayer().getUniqueId());
        lastSeen.remove(e.getPlayer().getUniqueId());
        lastSwitch.remove(e.getPlayer().getUniqueId());
    }
}
