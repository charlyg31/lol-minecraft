package fr.lolmc.store;

import fr.lolmc.LolPlugin;
import fr.lolmc.champion.ChampionAccess;
import fr.lolmc.champion.skin.ChampionSkin;
import fr.lolmc.stats.persistence.DatabaseManager.Purchase;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Boutique {@code /lol boutique} : des points gagnés en jouant, dépensés en champions et en skins.
 *
 * Points par partie : barème des points d'influence (IP) que LoL donnait jusqu'en 2017, par minute
 * entière : 18 + 2,312 pour une victoire, 16 + 1,405 pour une défaite (30 min : 87 et 58). Rien sous
 * 15 minutes ({@code boutique.duree-min}).
 *
 * Un achat donne la permission par LuckPerms ; il est aussi enregistré en base, ce qui empêche de
 * payer deux fois le même article, même depuis deux serveurs.
 */
public final class StoreManager {

    /** Prix des champions en essence bleue dans LoL (juin 2026). */
    private static final Map<String, Integer> CHAMPION_PRICES = Map.ofEntries(
            Map.entry("garen", 225), Map.entry("darius", 225), Map.entry("malphite", 225), Map.entry("nasus", 675),
            Map.entry("warwick", 225), Map.entry("amumu", 225), Map.entry("masteryi", 225), Map.entry("leesin", 675),
            Map.entry("annie", 225), Map.entry("veigar", 675), Map.entry("zed", 675), Map.entry("yasuo", 675),
            Map.entry("morgana", 675), Map.entry("leona", 225), Map.entry("blitzcrank", 675), Map.entry("janna", 675),
            Map.entry("ashe", 225), Map.entry("sivir", 225), Map.entry("jinx", 1575), Map.entry("missfortune", 225));

    /** Article en vente. {@code key} = permission donnée. */
    public record Offer(String key, String name, int price) {}

    private final LolPlugin plugin;
    /** Achats en cours : un double-clic ne doit pas partir deux fois. */
    private final Set<UUID> buying = ConcurrentHashMap.newKeySet();

    public StoreManager(LolPlugin plugin) { this.plugin = plugin; }

    // ── Articles ──

    public Offer champion(fr.lolmc.champion.base.BaseChampion c) {
        int price = plugin.getConfig().getInt("boutique.champions." + c.getId(),
                CHAMPION_PRICES.getOrDefault(c.getId(), 675));
        return new Offer(ChampionAccess.permission(c.getId()), c.getDisplayName(), Math.max(0, price));
    }

    public Offer skin(ChampionSkin s) {
        int price = plugin.getConfig().getInt("boutique.skins." + s.championId() + "_" + s.id(),
                plugin.getConfig().getInt("boutique.prix-skin", 975));
        return new Offer(s.getPermission(), s.displayName(), Math.max(0, price));
    }

    // ── Points ──

    public static int pointsFor(boolean won, int seconds, int minMinutes, double multiplier) {
        int minutes = seconds / 60;
        if (minutes < minMinutes) return 0;
        return (int) Math.round((won ? 18 + 2.312 * minutes : 16 + 1.405 * minutes) * Math.max(0, multiplier));
    }

    /** Fin de partie : crédite un joueur et le prévient. À appeler hors du thread principal. */
    public void reward(UUID uuid, boolean won, int seconds, boolean afk) {
        int minMinutes = plugin.getConfig().getInt("boutique.duree-min", 15);
        int points = afk ? 0 : pointsFor(won, seconds, minMinutes, plugin.getConfig().getDouble("boutique.multiplicateur", 1.0));
        Integer total = points > 0 ? plugin.getDatabaseManager().addPoints(uuid, points) : null;
        if (!plugin.isEnabled()) return;
        String message = afk ? "§7Aucun point : tu as été signalé absent."
                : points <= 0 ? "§7Aucun point : la partie a duré moins de " + minMinutes + " minutes."
                : total == null ? "§cPoints non enregistrés : base de données indisponible."
                : "§6✦ +" + points + " points §7(" + (won ? "victoire" : "défaite") + ") — solde : §e" + total + " §7— §f/lol boutique";
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null) p.sendMessage(message);
        });
    }

    /** Solde lu en arrière-plan ; null si la base est indisponible. */
    public void points(UUID uuid, Consumer<Integer> done) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Integer points = plugin.getDatabaseManager().getPoints(uuid);
            Bukkit.getScheduler().runTask(plugin, () -> done.accept(points));
        });
    }

    // ── Achat ──

    public boolean hasLuckPerms() { return Bukkit.getPluginManager().isPluginEnabled("LuckPerms"); }

    /** Achète un article : débit et permission, ou rien. {@code done} reçoit le message pour le joueur. */
    public void buy(Player player, Offer offer, Consumer<String> done) {
        if (player.hasPermission(offer.key())) { done.accept("§eTu possèdes déjà " + offer.name() + "."); return; }
        if (!hasLuckPerms()) { done.accept("§c❌ Boutique indisponible : LuckPerms n'est pas installé."); return; }
        UUID id = player.getUniqueId();
        if (!buying.add(id)) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            var db = plugin.getDatabaseManager();
            Purchase result = db.purchase(id, offer.key(), offer.price());
            if (result != Purchase.BOUGHT && result != Purchase.ALREADY_BOUGHT) {
                finish(id, done, result == Purchase.NOT_ENOUGH
                        ? "§c❌ Pas assez de points pour " + offer.name() + " (" + offer.price() + ")."
                        : "§c❌ Boutique indisponible : base de données injoignable.");
                return;
            }
            // Déjà payé mais permission retirée ou jamais arrivée : la redonner sans refaire payer
            LuckPermsHook.grant(id, offer.key()).whenComplete((_, error) -> {
                if (error == null) {
                    finish(id, done, "§a✔ " + offer.name() + (result == Purchase.BOUGHT
                            ? " acheté pour " + offer.price() + " points !" : " déjà payé : accès rendu gratuitement."));
                    return;
                }
                plugin.getLogger().warning("[Boutique] LuckPerms n'a pas donné " + offer.key() + " à " + id + " : " + error);
                if (result == Purchase.BOUGHT) db.refund(id, offer.key(), offer.price());
                finish(id, done, "§c❌ Achat annulé et points rendus : LuckPerms n'a pas répondu.");
            });
        });
    }

    private void finish(UUID id, Consumer<String> done, String message) {
        buying.remove(id);
        if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> done.accept(message));
    }
}
