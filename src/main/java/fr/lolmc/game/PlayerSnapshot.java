package fr.lolmc.game;

import fr.lolmc.LolPlugin;
import fr.lolmc.item.LolItem;
import org.bukkit.entity.Player;

import java.util.*;

/**
 * Snapshot de l'état d'un joueur en cours de partie.
 * Sauvegardé à la déconnexion, restauré à la reconnexion.
 */
public class PlayerSnapshot {

    public final UUID uuid;
    public final String championId;
    public final double currentHP;
    public final double currentResource;
    public final int level;
    public final int[] abilityRanks;   // Q W E R + passif
    public final double currentXP;
    public final int skillPoints;
    public final int gold;
    public final List<String> itemIds;
    public final String spell1;
    public final String spell2;
    /** Joueur qui n'a encore jamais joué cette partie (déconnecté au lancement). */
    private final boolean fresh;

    public PlayerSnapshot(Player player) {
        this.uuid = player.getUniqueId();
        var cm = LolPlugin.getInstance().getChampionManager();
        var champ = cm.hasChampion(player) ? cm.getChampion(player) : null;

        this.championId    = champ != null ? champ.getId() : null;
        this.currentHP     = champ != null ? champ.getHPSystem().getCurrentHP()   : 0;
        this.currentResource = champ != null && champ.getResourceSystem() != null
                             ? champ.getResourceSystem().getCurrent() : 0;
        this.level         = champ != null ? champ.getLevelSystem().getLevel() : 1;
        this.abilityRanks  = champ != null ? champ.getLevelSystem().getAbilityRanks().clone() : new int[5];
        this.currentXP     = champ != null ? champ.getLevelSystem().getCurrentXP() : 0;
        this.skillPoints   = champ != null ? champ.getLevelSystem().getSkillPoints() : 0;
        this.gold          = LolPlugin.getInstance().getGoldManager().getGold(uuid);

        // Items équipés, par emplacement (null = slot vide) : la position est conservée
        var inv = LolPlugin.getInstance().getShopListener().getOrCreate(player);
        this.itemIds = new ArrayList<>();
        for (LolItem item : inv.getEquippedItems()) {
            itemIds.add(item != null ? item.getId() : null);
        }

        // Sorts
        var ssm = LolPlugin.getInstance().getSummonerSpellManager();
        var spells = ssm.getSpells(player);
        this.spell1 = spells != null && spells.length > 0 ? spells[0].name() : "FLASH";
        this.spell2 = spells != null && spells.length > 1 ? spells[1].name() : "FLASH"; // FLASH = aucun sort supplémentaire
        this.fresh = false;
    }

    /** Départ de partie pour un joueur déconnecté au lancement : champion niveau 1, 500 PO, relique. */
    public PlayerSnapshot(UUID uuid, String championId, String spell1, String spell2) {
        this.uuid = uuid;
        this.championId = championId;
        this.currentHP = Double.MAX_VALUE;       // plafonné aux PV max
        this.currentResource = Double.MAX_VALUE; // plafonné à la ressource max
        this.level = 1;
        this.abilityRanks = new int[5];
        this.currentXP = 0;
        this.skillPoints = 1;
        this.gold = 500;
        this.itemIds = new ArrayList<>();
        this.spell1 = spell1;
        this.spell2 = spell2;
        this.fresh = true;
    }

    /** Restaure l'état du joueur après reconnexion. */
    public void restore(Player player) {
        if (championId == null) return;
        var cm = LolPlugin.getInstance().getChampionManager();

        // Remettre le champion
        cm.assignChampion(player, championId);
        var champ = cm.getChampion(player);
        if (champ == null) return;

        // Niveaux + XP
        champ.getLevelSystem().setLevel(level);
        champ.getLevelSystem().setAbilityRanks(abilityRanks); champ.onAbilityRanksChanged();
        champ.getLevelSystem().setCurrentXP(currentXP);
        // setLevel ajoute (niveau - 1) points : sans ça, chaque reconnexion offrait des points gratuits
        champ.getLevelSystem().setSkillPoints(skillPoints);
        champ.onLevelChanged(level);

        // HP
        champ.getHPSystem().setCurrentHP(currentHP);
        if (champ.getResourceSystem() != null)
            champ.getResourceSystem().setCurrent(currentResource);

        // Or
        LolPlugin.getInstance().getGoldManager().setGold(uuid, gold);

        // Items
        var shopListener = LolPlugin.getInstance().getShopListener();
        var inv = shopListener.getOrCreate(player);
        inv.clear();
        for (int slot = 0; slot < itemIds.size(); slot++) {
            String itemId = itemIds.get(slot);
            var item = itemId != null ? fr.lolmc.item.ItemRegistry.get(itemId) : null;
            if (item != null) inv.equipItemAt(champ, slot, item);
        }

        // Sorts
        LolPlugin.getInstance().getSummonerSpellManager().setSpells(player, spell1, spell2);

        if (fresh) {
            LolPlugin.getInstance().getGoldManager().initPlayer(uuid);
            var hotbar = LolPlugin.getInstance().getHotbarManager();
            hotbar.cleanup(uuid);
            hotbar.addConsumable(player, "stealth_ward");
            var consumables = LolPlugin.getInstance().getConsumableManager();
            if (consumables != null) consumables.giveTrinket(player, "stealth_ward");
            LolPlugin.getInstance().getRuneManager().applyRuneStats(player);
        }

        // Hotbar
        LolPlugin.getInstance().getHotbarManager().initPlayer(player, champ);

        player.sendMessage(net.kyori.adventure.text.Component.text(
            "✔ Champion " + championId + " niveau " + level + " restauré.",
            net.kyori.adventure.text.format.NamedTextColor.GREEN));
    }
}
