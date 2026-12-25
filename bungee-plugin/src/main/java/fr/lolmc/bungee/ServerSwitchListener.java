package fr.lolmc.bungee;

import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.event.EventHandler;

/**
 * Écoute les changements de serveur BungeeCord.
 *
 * ServerSwitchEvent : déclenché une fois le joueur arrivé.
 *   → player.getServer() = nouveau serveur
 *   → event.getFrom()    = serveur précédent (null si première connexion)
 * (avant : ServerConnectedEvent, où le serveur précédent n'est plus lisible avec les versions
 * récentes de BungeeCord : l'origine n'était jamais mémorisée)
 */
public class ServerSwitchListener implements Listener {

    private final OriginTracker   tracker;
    private final LolBungeePlugin plugin;

    public ServerSwitchListener(LolBungeePlugin plugin, OriginTracker tracker) {
        this.tracker = tracker;
        this.plugin = plugin;
    }

    @EventHandler
    public void onServerSwitch(ServerSwitchEvent e) {
        String fromServer = e.getFrom() != null ? e.getFrom().getName() : null;
        if (e.getPlayer().getServer() == null) return;
        String toServer = e.getPlayer().getServer().getInfo().getName();

        var queue = plugin.getQueueManager();
        java.util.UUID id = e.getPlayer().getUniqueId();
        String game = plugin.getConfig().getString("game-server", "lolmc-01");
        if (game.equals(toServer)) queue.arrivedInGame(id);
        else {
            if (game.equals(fromServer)) queue.leftGame(id);
            // Partie toujours en cours : le rappeler à chaque arrivée ailleurs (reconnexion comprise)
            if (queue.isAway(id)) plugin.getProxy().getScheduler().schedule(plugin, () -> {
                if (e.getPlayer().isConnected() && queue.isAway(id)) queue.sendRejoinHint(e.getPlayer());
            }, 1, java.util.concurrent.TimeUnit.SECONDS);
        }

        tracker.onServerSwitch(e.getPlayer(), fromServer, toServer);
    }

    @EventHandler
    public void onDisconnect(PlayerDisconnectEvent e) {
        // Nettoyer si le joueur se déconnecte complètement : origine, file et groupe
        // (avant : un chef déconnecté gardait son groupe et les joueurs restaient en file)
        plugin.getQueueManager().leave(e.getPlayer());
        plugin.getQueueManager().leftGame(e.getPlayer().getUniqueId());
        // Partie en cours : garder l'origine, il peut revenir avec /lol rejoin
        if (!plugin.getQueueManager().isAway(e.getPlayer().getUniqueId()))
            tracker.cleanup(e.getPlayer().getUniqueId());
        plugin.getPartyManager().cleanup(e.getPlayer().getUniqueId());
    }
}
