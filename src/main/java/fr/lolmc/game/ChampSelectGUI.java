package fr.lolmc.game;

import fr.lolmc.champion.skin.ChampionSkin;
import fr.lolmc.champion.skin.SkinRegistry;

import fr.lolmc.LolPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Menus graphiques (GUI) pour la phase de sélection :
 *  - Menu de choix du champion (onglets par rôle, 45 champions par page)
 *  - Menu de choix des runes (voies + keystones)
 *
 * <p>Les clics sont interceptés et routés vers le ChampSelectManager.
 */
public class ChampSelectGUI implements Listener {

    private static final Component CHAMP_TITLE = Component.text("Choisis ton Champion", NamedTextColor.DARK_PURPLE)
            .decoration(TextDecoration.ITALIC, false);
    private static final Component RUNE_TITLE = Component.text("Choisis tes Runes", NamedTextColor.DARK_PURPLE)
            .decoration(TextDecoration.ITALIC, false);

    private static final Component SPELL_TITLE = Component.text("Sorts d'invocateur", NamedTextColor.DARK_PURPLE)
            .decoration(TextDecoration.ITALIC, false);
    /** Sorts proposés (Flash compris), dans l'ordre d'affichage. */
    private static final String[] SPELLS = {
            "FLASH", "IGNITE", "HEAL", "BARRIER", "EXHAUST", "TELEPORT", "SMITE", "CLEANSE", "GHOST"
    };

    private static final Component BAN_TITLE = Component.text("Bannissez un Champion", NamedTextColor.RED).decoration(TextDecoration.ITALIC, false);
    private static final String SKIN_TITLE = "🎨 Choisir un skin";

    // Les bans sont propres à chaque session de sélection (voir ChampSelectSession#getBannedChampions).
    private static java.util.Set<String> bansOf(Player p) {
        return LolPlugin.getInstance().getChampSelectManager().bansFor(p.getUniqueId());
    }

    // ── Grille de champions (sélection et ban) ────────────────────
    // 45 champions par page ; dernière ligne : onglets « Jouables » puis un par rôle, et les boutons.

    private static final int PER_PAGE = 45, TAB_SLOT = 45;
    private static final List<fr.lolmc.champion.base.BaseChampion.ChampionRole> ROLES =
            List.of(fr.lolmc.champion.base.BaseChampion.ChampionRole.values());

    /** Onglet (0 = tous les champions utilisables, puis les rôles) et page affichés par chaque joueur. */
    private record View(int tab, int page) {}
    private final java.util.Map<java.util.UUID, View> views = new java.util.HashMap<>();
    /** Champion dont le menu de skins est ouvert. */
    private final java.util.Map<java.util.UUID, String> skinMenus = new java.util.HashMap<>();

    /** Champions d'un onglet, dans l'ordre du menu. */
    private List<String> championsOf(Player player, int tab, boolean ban) {
        List<String> ids = new java.util.ArrayList<>();
        for (var c : LolPlugin.getInstance().getChampionManager().getAllChampions()) {
            if (tab == 0 ? ban || fr.lolmc.champion.ChampionAccess.canPlay(player, c.getId()) : c.getRole() == ROLES.get(tab - 1))
                ids.add(c.getId());
        }
        if (tab == 0) ids.sort(java.util.Comparator.comparing((String id) -> !ban && !isMyRole(player, id))
                .thenComparing(ChampSelectGUI::nameOf, String.CASE_INSENSITIVE_ORDER)); // son rôle d'abord
        else if (!ban) ids.sort(java.util.Comparator.comparing(id -> !fr.lolmc.champion.ChampionAccess.canPlay(player, id)));
        return ids;
    }

    private List<String> visible(Player player, boolean ban) {
        View v = views.getOrDefault(player.getUniqueId(), new View(0, 0));
        List<String> ids = championsOf(player, v.tab(), ban);
        int from = Math.min(ids.size(), v.page() * PER_PAGE);
        return ids.subList(from, Math.min(ids.size(), from + PER_PAGE));
    }

    private void putTabs(Player player, Inventory inv, boolean ban) {
        View v = views.getOrDefault(player.getUniqueId(), new View(0, 0));
        Material[] wool = {Material.WHITE_WOOL, Material.RED_WOOL, Material.GREEN_WOOL, Material.BLUE_WOOL, Material.CYAN_WOOL, Material.YELLOW_WOOL};
        for (int t = 0; t <= ROLES.size(); t++) {
            int size = championsOf(player, t, ban).size(), pages = Math.max(1, (size + PER_PAGE - 1) / PER_PAGE);
            boolean open = t == v.tab();
            String label = t == 0 ? (ban ? "Tous" : "Jouables") : ROLES.get(t - 1).name();
            ItemStack item = button(wool[t], Component.text((open ? "▶ " : "") + label, open ? NamedTextColor.GOLD : NamedTextColor.YELLOW),
                    open && pages > 1 ? "Page " + (v.page() + 1) + "/" + pages + " — clic : page suivante" : size + " champion(s)");
            if (open) item.editMeta(m -> {
                m.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true);
                m.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ENCHANTS);
            });
            inv.setItem(TAB_SLOT + t, item);
        }
    }

    /** Clic sur un onglet : l'ouvre, ou passe à la page suivante s'il est déjà ouvert. */
    private boolean clickTab(Player player, int slot, boolean ban) {
        int tab = slot - TAB_SLOT;
        if (tab < 0 || tab > ROLES.size()) return false;
        View v = views.getOrDefault(player.getUniqueId(), new View(0, 0));
        int size = championsOf(player, tab, ban).size();
        int page = tab == v.tab() && (v.page() + 1) * PER_PAGE < size ? v.page() + 1 : 0;
        views.put(player.getUniqueId(), new View(tab, page));
        if (ban) showBanMenu(player); else openChampionMenu(player);
        return true;
    }

    private static String nameOf(String champId) {
        var proto = LolPlugin.getInstance().getChampionManager().getPrototype(champId);
        return proto != null ? proto.getDisplayName() : champId;
    }

    // ── Menu Champion ─────────────────────────────────────────────

    public void openChampionMenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, CHAMP_TITLE);
        var csmMenu = LolPlugin.getInstance().getChampSelectManager();
        int slot = 0;
        for (String id : visible(player, false)) {
            if (!fr.lolmc.champion.ChampionAccess.canPlay(player, id)) inv.setItem(slot, unavailableIcon(id, "🔒 Non possédé"));
            else if (csmMenu.isBanned(player.getUniqueId(), id)) inv.setItem(slot, unavailableIcon(id, "⛔ Banni"));
            else if (csmMenu.isTaken(player.getUniqueId(), id)) inv.setItem(slot, unavailableIcon(id, "✖ Déjà pris"));
            else inv.setItem(slot, championIcon(id, isMyRole(player, id)));
            slot++;
        }
        putTabs(player, inv, false);
        // Bouton sorts + bouton runes + bouton lock
        String[] spells = LolPlugin.getInstance().getChampSelectManager().getChosenSpells(player.getUniqueId());
        inv.setItem(51, button(Material.BLAZE_POWDER, Component.text("Sorts d'invocateur", NamedTextColor.GOLD),
                "Actuels : " + spellName(spells[0]) + " + " + spellName(spells[1]) + " — clique pour changer"));
        inv.setItem(52, button(Material.ENCHANTED_BOOK, Component.text("Runes", NamedTextColor.LIGHT_PURPLE),
                "Clique pour configurer tes runes"));
        inv.setItem(53, button(Material.LIME_DYE, Component.text("🔒 Verrouiller", NamedTextColor.GREEN),
                "Confirme tes choix"));
        player.openInventory(inv);
    }

    /** Vrai si le joueur a l'écran de sélection des champions ouvert. */
    public boolean isChampionMenuOpen(Player player) {
        return CHAMP_TITLE.equals(player.getOpenInventory().title());
    }

    private ItemStack unavailableIcon(String champId, String reason) {
        ItemStack item = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        var meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(nameOf(champId) + " — " + reason, NamedTextColor.DARK_GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text("Indisponible", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)));
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Le champion correspond-il au rôle attribué au joueur ? */
    private boolean isMyRole(Player player, String champId) {
        var role = LolPlugin.getInstance().getRoleQueueManager().getAssignedRole(player.getUniqueId());
        var proto = LolPlugin.getInstance().getChampionManager().getPrototype(champId);
        return role != null && proto != null && proto.getRole() != null
                && proto.getRole().name().equals(role.name());
    }

    private ItemStack championIcon(String champId, boolean myRole) {
        ItemStack item = new ItemStack(championMaterial(champId));
        var meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text((myRole ? "★ " : "") + nameOf(champId),
                    myRole ? NamedTextColor.GOLD : NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            var lore = new java.util.ArrayList<Component>();
            if (myRole) lore.add(Component.text("★ Ton rôle", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("Clique pour choisir", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            if (myRole) {
                meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true);
                meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ENCHANTS);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private Material championMaterial(String champId) {
        var entry = fr.lolmc.champion.ChampionCatalog.get(champId);
        return entry != null ? entry.icon() : Material.PLAYER_HEAD;
    }

    // ── Menu Sorts d'invocateur ──────────────────────────────────

    /** Ligne du haut = 1er sort, ligne du bas = 2e sort ; le sort actuel brille. */
    public void openSpellMenu(Player player) {
        String[] chosen = LolPlugin.getInstance().getChampSelectManager().getChosenSpells(player.getUniqueId());
        Inventory inv = Bukkit.createInventory(null, 27, SPELL_TITLE);
        for (int i = 0; i < SPELLS.length; i++) {
            inv.setItem(i, spellIcon(SPELLS[i], 1, SPELLS[i].equals(chosen[0])));
            inv.setItem(9 + i, spellIcon(SPELLS[i], 2, SPELLS[i].equals(chosen[1])));
        }
        inv.setItem(22, button(Material.ARROW, Component.text("◀ Retour aux champions", NamedTextColor.YELLOW), ""));
        player.openInventory(inv);
    }

    private ItemStack spellIcon(String spell, int position, boolean selected) {
        Material mat = switch (spell) {
            case "FLASH"    -> Material.ENDER_PEARL;
            case "IGNITE"   -> Material.BLAZE_POWDER;
            case "HEAL"     -> Material.GLISTERING_MELON_SLICE;
            case "BARRIER"  -> Material.SHIELD;
            case "EXHAUST"  -> Material.FERMENTED_SPIDER_EYE;
            case "TELEPORT" -> Material.ENDER_EYE;
            case "SMITE"    -> Material.GOLDEN_SWORD;
            case "CLEANSE"  -> Material.MILK_BUCKET;
            default         -> Material.FEATHER;
        };
        ItemStack item = new ItemStack(mat);
        var meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text((selected ? "✔ " : "") + spellName(spell),
                    selected ? NamedTextColor.GREEN : NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            var lore = new java.util.ArrayList<Component>();
            var sp = "FLASH".equals(spell) ? null : fr.lolmc.game.SummonerSpellManager.Spell.valueOf(spell);
            lore.add(Component.text(sp != null ? sp.description : "Vous téléporte sur une courte distance.",
                    NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("Délai : " + (sp != null ? sp.cooldownSeconds : 300) + " s",
                    NamedTextColor.DARK_AQUA).decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("Sort " + position + (selected ? " (actuel)" : " — clique pour choisir"),
                    NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            if (selected) {
                meta.addEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true);
                meta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ENCHANTS);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private static String spellName(String spell) {
        if ("FLASH".equals(spell)) return "Saut éclair";
        try {
            return fr.lolmc.game.SummonerSpellManager.Spell.valueOf(spell).displayName;
        } catch (IllegalArgumentException e) {
            return spell;
        }
    }

    // ── Menu Skins ───────────────────────────────────────────────

    /**
     * Ouvre le menu de sélection de skin pour un champion.
     * Seuls les skins accessibles (permission OK) sont affichés.
     * Retourne directement au lock si le champion n'a qu'un skin (base).
     */
    public void openSkinMenu(Player player, String champId) {
        var accessible = SkinRegistry.getAccessible(champId, player);
        var all = SkinRegistry.getAll(champId);

        // Si seulement le skin de base → pas de menu, on passe directement
        if (accessible.size() <= 1 && !SkinRegistry.hasSkins(champId)) {
            // Informer ChampSelectManager que le skin de base est choisi
            LolPlugin.getInstance().getChampSelectManager().onSkinChosen(player, champId, "base");
            player.closeInventory();
            return;
        }

        skinMenus.put(player.getUniqueId(), champId);
        // Construire l'inventaire
        int rows = Math.max(2, (int) Math.ceil(all.size() / 9.0) + 1);
        Inventory inv = Bukkit.createInventory(null, rows * 9,
                Component.text(SKIN_TITLE + " — " + nameOf(champId), NamedTextColor.GOLD));

        // Filler gris
        ItemStack filler = fillerItem();
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, filler);

        // Afficher TOUS les skins — ceux inaccessibles en gris avec cadenas
        for (int i = 0; i < all.size(); i++) {
            ChampionSkin skin = all.get(i);
            boolean hasAccess = skin.hasAccess(player);
            inv.setItem(i, skinIcon(skin, hasAccess));
        }

        // Bouton retour (avant-dernier slot) + lock (dernier)
        int last = inv.getSize() - 1;
        inv.setItem(last - 1, button(Material.ARROW,
                Component.text("◀ Retour aux champions", NamedTextColor.YELLOW), ""));
        var baseSkin = SkinRegistry.getBase(champId);
        String baseLabel = baseSkin != null ? baseSkin.displayName() : "Skin de base";
        inv.setItem(last, button(Material.LIME_DYE,
                Component.text("✔ " + baseLabel, NamedTextColor.GREEN),
                "Utiliser le skin de base"));

        player.openInventory(inv);
    }

    private ItemStack skinIcon(ChampionSkin skin, boolean hasAccess) {
        ItemStack item = new ItemStack(hasAccess ? skin.icon() : Material.GRAY_DYE);
        var meta = item.getItemMeta();
        if (meta == null) return item;

        if (hasAccess) {
            meta.displayName(Component.text("🎨 " + skin.displayName(), NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Component.text("Skin n°" + skin.skinNumber(), NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("▶ Clic pour choisir", NamedTextColor.YELLOW)
                            .decoration(TextDecoration.ITALIC, false)
            ));
        } else {
            meta.displayName(Component.text("🔒 " + skin.displayName(), NamedTextColor.DARK_GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    Component.text("Permission requise:", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text(skin.getPermission(), NamedTextColor.RED)
                            .decoration(TextDecoration.ITALIC, false)
            ));
        }
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack fillerItem() {
        ItemStack f = new ItemStack(Material.GRAY_STAINED_GLASS_PANE);
        var m = f.getItemMeta();
        if (m != null) { m.displayName(Component.text(" ").decoration(TextDecoration.ITALIC, false)); f.setItemMeta(m); }
        return f;
    }

    // ── Gestion des clics ─────────────────────────────────────────

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Component title = e.getView().title();
        String titleStr = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                .plainText().serialize(title);

        // ── Menu de ban (classé) : le clic bannit le champion choisi ──
        if (title.equals(BAN_TITLE)) {
            e.setCancelled(true);
            if (!(e.getWhoClicked() instanceof Player banner)) return;
            if (e.getClickedInventory() == null || !e.getClickedInventory().equals(e.getView().getTopInventory())) return;
            int banSlot = e.getSlot();
            if (clickTab(banner, banSlot, true)) return;
            List<String> shown = visible(banner, true);
            if (banSlot < 0 || banSlot >= shown.size()) return;
            String banId = shown.get(banSlot);
            if (bansOf(banner).contains(banId)) {
                banner.sendMessage(Component.text("❌ " + nameOf(banId) + " est déjà banni.", NamedTextColor.RED));
                return;
            }
            LolPlugin.getInstance().getChampSelectManager().onBanClick(banner, banId); // ferme le menu si accepté
            return;
        }

        if (!title.equals(CHAMP_TITLE) && !title.equals(RUNE_TITLE) && !title.equals(SPELL_TITLE)
                && !titleStr.startsWith("🎨 Choisir un skin")) return;
        e.setCancelled(true);

        if (!(e.getWhoClicked() instanceof Player player)) return;
        ItemStack clicked = e.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;

        var csm = LolPlugin.getInstance().getChampSelectManager();

        if (title.equals(CHAMP_TITLE)) {
            // Clic dans l'inventaire du joueur (en bas) : ignoré (avant, il choisissait un champion)
            if (e.getClickedInventory() == null || !e.getClickedInventory().equals(e.getView().getTopInventory())) return;
            int slot = e.getSlot();
            if (clickTab(player, slot, false)) return;
            if (slot < PER_PAGE) {
                List<String> shown = visible(player, false);
                if (slot >= shown.size()) return;
                // Skin seulement si le choix est accepté (pas banni, pas pris, bon tour)
                if (csm.chooseChampion(player, shown.get(slot))) openSkinMenu(player, shown.get(slot));
            } else if (slot == 51) {
                openSpellMenu(player);
            } else if (slot == 52) {
                player.closeInventory();
                LolPlugin.getInstance().getRuneGUI().open(player);
            } else if (slot == 53) {
                csm.lock(player);
                player.closeInventory();
            }
        } else if (title.equals(SPELL_TITLE)) {
            if (e.getClickedInventory() == null || !e.getClickedInventory().equals(e.getView().getTopInventory())) return;
            int slot = e.getSlot();
            if (slot == 22) { openChampionMenu(player); return; }
            int pos = slot / 9, idx = slot % 9;
            if (pos > 1 || idx >= SPELLS.length) return;
            String[] cur = csm.getChosenSpells(player.getUniqueId());
            String s1 = cur[0], s2 = cur[1];
            String picked = SPELLS[idx];
            if (pos == 0) { if (picked.equals(s2)) s2 = s1; s1 = picked; }   // même sort des 2 côtés → échange
            else          { if (picked.equals(s1)) s1 = s2; s2 = picked; }
            csm.chooseSpells(player, s1, s2);
            openSpellMenu(player); // rafraîchir la sélection
        } else if (titleStr.startsWith("🎨 Choisir un skin")) {
            String champId = skinMenus.get(player.getUniqueId());
            if (champId == null) return;
            int slot = e.getSlot();
            int invSize = e.getView().getTopInventory().getSize();

            // Bouton retour (avant-dernier) ou base (dernier)
            if (slot == invSize - 2) {
                // Retour au menu champion
                openChampionMenu(player);
                return;
            }
            if (slot == invSize - 1) {
                // Skin de base
                csm.onSkinChosen(player, champId, "base");
                return;
            }

            // Clic sur un skin
            var allSkins = fr.lolmc.champion.skin.SkinRegistry.getAll(champId);
            if (slot < allSkins.size()) {
                var skin = allSkins.get(slot);
                if (skin.hasAccess(player)) {
                    csm.onSkinChosen(player, champId, skin.id());
                } else {
                    player.sendActionBar(Component.text(
                            "🔒 Permission requise : " + skin.getPermission(),
                            NamedTextColor.RED));
                }
            }
        } else if (title.equals(RUNE_TITLE)) {
            if (clicked.getType() == Material.ENCHANTED_BOOK) {
                player.sendActionBar(Component.text(
                        "Keystone sélectionnée. Page de base appliquée.", NamedTextColor.GREEN));
                csm.chooseRunes(player, fr.lolmc.rune.RunePage.defaultPage());
                player.closeInventory();
            }
        }
    }

    // ── Helpers ───────────────────────────────────────────────────

    private ItemStack button(Material mat, Component modernName, String lore) {
        ItemStack item = new ItemStack(mat);
        var meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(modernName.decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text(lore, NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)));
            item.setItemMeta(meta);
        }
        return item;
    }

    /** Ouvre le menu de ban pour un joueur. */
    public void openBanMenu(Player player) {
        views.remove(player.getUniqueId());
        showBanMenu(player);
    }

    private void showBanMenu(Player player) {
        Inventory inv = Bukkit.createInventory(null, 54, BAN_TITLE);
        int slot = 0;
        for (String id : visible(player, true)) inv.setItem(slot++, buildChampionIcon(id, bansOf(player)));
        putTabs(player, inv, true);
        player.openInventory(inv);
    }

    private org.bukkit.inventory.ItemStack buildChampionIcon(String championId, java.util.Set<String> bans) {
        org.bukkit.Material mat = championMaterial(championId);
        org.bukkit.inventory.ItemStack is = new org.bukkit.inventory.ItemStack(mat);
        org.bukkit.inventory.meta.ItemMeta meta = is.getItemMeta();
        if (meta != null) {
            boolean banned = bans.contains(championId);
            meta.displayName(net.kyori.adventure.text.Component.text(
                            (banned ? "§c✗ " : "§f") + nameOf(championId),
                            net.kyori.adventure.text.format.NamedTextColor.WHITE)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            if (banned) meta.addEnchant(
                    org.bukkit.enchantments.Enchantment.UNBREAKING, 1, true);
            is.setItemMeta(meta);
        }
        return is;
    }
}