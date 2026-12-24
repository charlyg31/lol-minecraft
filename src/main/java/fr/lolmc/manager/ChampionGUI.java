package fr.lolmc.manager;

import fr.lolmc.champion.ChampionAccess;
import fr.lolmc.champion.base.BaseChampion;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Menu de choix du champion hors partie : un onglet par rôle, 45 champions par page. */
public class ChampionGUI {

    private final ChampionManager championManager;
    private final HeadManager headManager;

    public static final String GUI_TITLE = "§6⚔ Choix du Champion ⚔";

    /** Menu ouvert : champions affichés par case, rôle et page. */
    private static final class Menu implements InventoryHolder {
        final Map<Integer, String> champions = new HashMap<>();
        BaseChampion.ChampionRole role;
        int page;
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private static final int PER_PAGE = 45;

    public ChampionGUI(ChampionManager championManager, HeadManager headManager) {
        this.championManager = championManager;
        this.headManager = headManager;
    }

    public void open(Player player) { open(player, BaseChampion.ChampionRole.TOP, 0); }

    private void open(Player player, BaseChampion.ChampionRole role, int page) {
        List<BaseChampion> all = new ArrayList<>(championManager.getChampionsByRole(role));
        // Champions jouables d'abord, le reste ensuite (ordre alphabétique conservé)
        all.sort(java.util.Comparator.comparing(c -> !ChampionAccess.canPlay(player, c.getId())));
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        Menu m = new Menu();
        m.role = role;
        m.page = Math.clamp(page, 0, pages - 1);
        m.inventory = Bukkit.createInventory(m, 54, Component.text(GUI_TITLE));
        int slot = 0;
        for (var c : all.subList(m.page * PER_PAGE, Math.min(all.size(), (m.page + 1) * PER_PAGE))) {
            m.champions.put(slot, c.getId());
            m.inventory.setItem(slot++, icon(player, c));
        }
        for (var r : BaseChampion.ChampionRole.values()) m.inventory.setItem(45 + r.ordinal(), roleTab(r, r == role, pages));
        player.openInventory(m.inventory);
    }

    /**
     * Clic dans le menu : renvoie le champion choisi, ou null après avoir changé d'onglet.
     * Recliquer l'onglet ouvert passe à la page suivante.
     */
    public String handleClick(Player player, Inventory inventory, int slot) {
        if (!(inventory.getHolder(false) instanceof Menu m)) return null;
        var roles = BaseChampion.ChampionRole.values();
        if (slot >= 45 && slot < 45 + roles.length) {
            var role = roles[slot - 45];
            int count = championManager.getChampionsByRole(role).size();
            int next = role == m.role && (m.page + 1) * PER_PAGE < count ? m.page + 1 : 0;
            open(player, role, next);
            return null;
        }
        return m.champions.get(slot);
    }

    private ItemStack icon(Player player, BaseChampion champ) {
        ItemStack head = headManager.getMenuIcon(champ.getId());
        var meta = head.getItemMeta();
        if (meta == null) return head;
        NamedTextColor color = roleColor(champ.getRole());
        meta.displayName(Component.text(champ.getDisplayName(), color)
                .decoration(TextDecoration.BOLD, true).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        String[] names = {"AA", "Q", "W", "E", "R"};
        NamedTextColor[] colors = {NamedTextColor.WHITE, NamedTextColor.AQUA, NamedTextColor.GREEN, NamedTextColor.YELLOW, NamedTextColor.GOLD};
        for (int i = 1; i < 5; i++) {
            var a = champ.getAbility(i);
            if (a != null) lore.add(Component.text("[" + names[i] + "] " + a.getName(), colors[i]).decoration(TextDecoration.ITALIC, false));
        }
        if (!ChampionAccess.canPlay(player, champ.getId()))
            lore.add(Component.text("🔒 Non possédé", NamedTextColor.RED).decoration(TextDecoration.ITALIC, false));
        else lore.add(Component.text(ChampionAccess.owns(player, champ.getId())
                ? "Clic pour sélectionner" : "Rotation gratuite — clic pour sélectionner", NamedTextColor.GRAY));
        meta.lore(lore);
        meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
        head.setItemMeta(meta);
        return head;
    }

    private ItemStack roleTab(BaseChampion.ChampionRole role, boolean open, int pages) {
        ItemStack item = new ItemStack(switch (role) {
            case TOP     -> Material.RED_WOOL;
            case JUNGLE  -> Material.GREEN_WOOL;
            case MID     -> Material.BLUE_WOOL;
            case SUPPORT -> Material.CYAN_WOOL;
            case ADC     -> Material.YELLOW_WOOL;
        });
        var meta = item.getItemMeta();
        if (meta == null) return item;
        meta.displayName(Component.text((open ? "▶ " : "") + role.name(), roleColor(role))
                .decoration(TextDecoration.BOLD, true).decoration(TextDecoration.ITALIC, false));
        if (open && pages > 1) meta.lore(List.of(Component.text("Clic : page suivante", NamedTextColor.GRAY)));
        if (open) {
            meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true);
            meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ENCHANTS);
        }
        item.setItemMeta(meta);
        return item;
    }

    private NamedTextColor roleColor(BaseChampion.ChampionRole role) {
        return switch (role) {
            case TOP     -> NamedTextColor.RED;
            case JUNGLE  -> NamedTextColor.GREEN;
            case MID     -> NamedTextColor.BLUE;
            case SUPPORT -> NamedTextColor.AQUA;
            case ADC     -> NamedTextColor.YELLOW;
        };
    }
}
