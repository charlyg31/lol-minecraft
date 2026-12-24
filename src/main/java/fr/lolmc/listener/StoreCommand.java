package fr.lolmc.listener;

import fr.lolmc.LolPlugin;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/** /lol boutique sur le serveur de jeu. Avec le proxy, /lol lui appartient et il transmet la demande. */
public final class StoreCommand implements TabExecutor {

    private final LolPlugin plugin;

    public StoreCommand(LolPlugin plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String @NotNull [] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("§cJoueur uniquement."); return true; }
        if (args.length > 0 && args[0].equalsIgnoreCase("boutique")) plugin.getStoreGUI().open(p, false);
        else p.sendMessage("§e/lol boutique §7— Acheter des champions et des skins avec tes points");
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String @NotNull [] args) {
        return args.length == 1 && "boutique".startsWith(args[0].toLowerCase()) ? List.of("boutique") : List.of();
    }
}
