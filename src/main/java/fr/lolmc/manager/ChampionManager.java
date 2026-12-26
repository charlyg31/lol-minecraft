package fr.lolmc.manager;

import fr.lolmc.LolPlugin;
import fr.lolmc.champion.base.BaseChampion;
import org.bukkit.entity.Player;

import java.util.*;

public class ChampionManager {

    // Champion actif par joueur
    private final Map<UUID, BaseChampion> activeChampions = new HashMap<>();

    // Registre de tous les champions disponibles
    private final Map<String, BaseChampion> registry = new LinkedHashMap<>();

    public ChampionManager() {
        registerAll();
    }

    private void registerAll() {
        for (var entry : fr.lolmc.champion.ChampionCatalog.all()) register(entry.create().get());
    }

    private void register(BaseChampion champion) {
        registry.put(champion.getId(), champion);
    }

    // ── Assigner un champion à un joueur ──
    public void assignChampion(Player player, String championId) {
        BaseChampion champ = registry.get(championId.toLowerCase());
        if (champ == null) {
            player.sendMessage("§cChampion introuvable : " + championId);
            return;
        }
        // Créer une nouvelle instance pour ce joueur
        BaseChampion instance = newInstance(championId);
        if (instance == null) return;

        // Hors de l'arène (/lola give…) : ses vrais objets sont mis de côté avant d'être effacés
        var world = player.getWorld();
        if (!PlayerStateKeeper.isArena(world) && !fr.lolmc.util.WorldContext.isGameWorld(world))
            LolPlugin.getInstance().getPlayerStateKeeper().save(player, player.getLocation());
        else if (player.getGameMode() == org.bukkit.GameMode.SURVIVAL)
            player.setGameMode(org.bukkit.GameMode.ADVENTURE); // l'arène ne se casse pas
        activeChampions.put(player.getUniqueId(), instance);
        // Vider l'inventaire puis poser la hotbar complète (sorts + Flash + actifs + bouton page 2)
        player.getInventory().clear();
        LolPlugin.getInstance().getHotbarManager().initPlayer(player, instance);
        player.sendMessage("§a✓ Champion assigné : §e" + instance.getDisplayName());
    }

    public BaseChampion getChampion(Player player) {
        return activeChampions.get(player.getUniqueId());
    }

    public void removeChampion(Player player) {
        activeChampions.remove(player.getUniqueId());
    }

    public boolean hasChampion(Player player) {
        return activeChampions.containsKey(player.getUniqueId());
    }

    public BaseChampion getPrototype(String id) { return registry.get(id.toLowerCase()); }

    public Collection<BaseChampion> getAllChampions() {
        return registry.values();
    }

    public List<BaseChampion> getChampionsByRole(BaseChampion.ChampionRole role) {
        List<BaseChampion> result = new ArrayList<>();
        for (BaseChampion c : registry.values()) {
            if (c.getRole() == role) result.add(c);
        }
        return result;
    }

    /** Nouvelle instance d'un champion (null si inconnu) : joueur, ou sorts volés par Sylas et Viego. */
    public BaseChampion newInstance(String id) {
        var entry = fr.lolmc.champion.ChampionCatalog.get(id);
        return entry == null ? null : entry.create().get();
    }
}
