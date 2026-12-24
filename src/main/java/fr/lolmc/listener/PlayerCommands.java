package fr.lolmc.listener;

import fr.lolmc.LolPlugin;
import org.jetbrains.annotations.NotNull;
import fr.lolmc.game.AnnouncementManager.PingType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;

/**
 * Commandes joueur : /recall (retour base) et /ping (alerte équipe).
 */
public class PlayerCommands implements CommandExecutor, TabCompleter {

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String @NotNull [] args) {
        if (!(sender instanceof Player player)) { sender.sendMessage("§cJoueur uniquement."); return true; }

        switch (cmd.getName().toLowerCase()) {
            case "recall" -> {
                if (!LolPlugin.getInstance().getChampionManager().hasChampion(player)) {
                    player.sendMessage(Component.text("❌ Tu n'as pas de champion.", NamedTextColor.RED));
                    return true;
                }
                fr.lolmc.instance.InstanceHelper.baseManager(player).startRecall(player);
            }
            // Le client envoie tout message commençant par « / » comme une commande : /t et /a doivent
            // donc être de vraies commandes (ChatListener ne les recevait jamais)
            case "t", "a" -> {
                if (args.length == 0) { player.sendMessage("§cUsage: /" + cmd.getName() + " <message>"); return true; }
                String text = String.join(" ", args);
                if (cmd.getName().equalsIgnoreCase("t")) LolPlugin.getInstance().getTeamCommand().sendTeamChat(player, text);
                else ChatListener.sendGlobalChat(player, text);
            }
            case "roles", "lobby", "play" -> LolPlugin.getInstance().getPreGameGUI().open(player);
            case "queue" -> LolPlugin.getInstance().getRoleQueueManager().joinQueue(player);
            case "pick" -> {
                if (args.length < 1) {
                    LolPlugin.getInstance().getChampSelectGUI().openChampionMenu(player);
                    return true;
                }
                LolPlugin.getInstance().getChampSelectManager().chooseChampion(player, args[0].toLowerCase());
            }
            case "runes" -> LolPlugin.getInstance().getRuneGUI().open(player);
            case "spell" -> {
                if (args.length < 2) { player.sendMessage("§cUsage: /spell <sort1> <sort2>"); return true; }
                LolPlugin.getInstance().getChampSelectManager().chooseSpells(player, args[0], args[1]);
            }
            case "lock" -> LolPlugin.getInstance().getChampSelectManager().lock(player);
            case "ping" -> {
                // /ping seul = ping générique d'alerte
                if (args.length < 1) {
                    fr.lolmc.instance.InstanceHelper.announcementManager(player).sendPing(player, PingType.DANGER);
                    return true;
                }
                PingType type = switch (args[0].toLowerCase()) {
                    case "danger", "warn" -> PingType.DANGER;
                    case "omw", "onmyway" -> PingType.ON_MY_WAY;
                    case "miss", "missing", "mia" -> PingType.MISSING;
                    case "assist", "help" -> PingType.ASSIST;
                    case "enemy", "here" -> PingType.ENEMY;
                    default -> null;
                };
                if (type == null) {
                    player.sendMessage("§cType: danger, omw, missing, assist, enemy");
                    return true;
                }
                fr.lolmc.instance.InstanceHelper.announcementManager(player).sendPing(player, type);
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String alias, @NotNull String @NotNull [] args) {
        if (cmd.getName().equalsIgnoreCase("ping") && args.length == 1) {
            return Arrays.asList("danger", "omw", "miss", "missing", "assist", "help", "enemy");
        }
        return List.of();
    }
}
