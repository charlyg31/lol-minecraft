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

        // Départ du serveur de jeu : le joueur n'est plus en partie
        if (fromServer != null && fromServer.equals(plugin.getConfig().getString("game-server", "lolmc-01"))
                && !fromServer.equals(toServer))
            plugin.getQueueManager().leftGame(e.getPlayer().getUniqueId());

        tracker.onServerSwitch(e.getPlayer(), fromServer, toServer);
    }

    @EventHandler
    public void onDisconnect(PlayerDisconnectEvent e) {
        // Nettoyer si le joueur se déconnecte complètement : origine, file et groupe
        // (avant : un chef déconnecté gardait son groupe et les joueurs restaient en file)
        tracker.cleanup(e.getPlayer().getUniqueId());
        plugin.getQueueManager().leave(e.getPlayer());
        plugin.getQueueManager().leftGame(e.getPlayer().getUniqueId());
        plugin.getPartyManager().cleanup(e.getPlayer().getUniqueId());
    }
}
