package fr.lolmc.bungee;

import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.event.ServerKickEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.event.EventHandler;

/**
 * Ramène les joueurs au lobby quand le serveur de jeu s'arrête. Sans cela, un arrêt normal
 * (« Server closed ») les éjectait de tout le réseau. Une expulsion voulue (modération) n'est pas
 * concernée ; après un plantage, BungeeCord renvoie déjà les joueurs vers son serveur de repli.
 */
public class GameServerGuard implements Listener {

    /** Durée pendant laquelle les expulsions sont attribuées à l'arrêt signalé. */
    private static final long STOP_WINDOW_MS = 30_000L;

    private final String gameServer;
    private final String lobbyServer;
    private volatile long stoppingUntil = 0;

    public GameServerGuard(LolBungeePlugin plugin) {
        this.gameServer  = plugin.getConfig().getString("game-server", "lolmc-01");
        this.lobbyServer = plugin.getConfig().getString("lobby-server", "lobby");
    }

    /** Le serveur de jeu a signalé son arrêt. */
    public void stopping() { stoppingUntil = System.currentTimeMillis() + STOP_WINDOW_MS; }

    @EventHandler
    public void onServerKick(ServerKickEvent e) {
        if (e.getKickedFrom() == null || !gameServer.equals(e.getKickedFrom().getName())) return;
        // Refus à la connexion : le joueur est encore sur son serveur, rien à faire
        if (e.getState() != ServerKickEvent.State.CONNECTED) return;
        if (System.currentTimeMillis() >= stoppingUntil) return;
        ServerInfo lobby = ProxyServer.getInstance().getServerInfo(lobbyServer);
        if (lobby == null || lobby.equals(e.getKickedFrom())) return;
        e.setCancelled(true);
        e.setCancelServer(lobby);
        e.getPlayer().sendMessage(new TextComponent(
                "§c⚠ Le serveur de jeu redémarre : la partie est annulée. §7Tu es de retour au lobby."));
    }
}
