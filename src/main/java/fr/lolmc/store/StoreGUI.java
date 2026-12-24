package fr.lolmc.store;

import fr.lolmc.LolPlugin;
import fr.lolmc.champion.ChampionAccess;
import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.skin.ChampionSkin;
import fr.lolmc.champion.skin.SkinRegistry;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Menus de {@code /lol boutique} :
 * accueil → Champions (ceux que le joueur ne possède pas) ou Skins (champions possédés → leurs skins),
 * puis confirmation. Un champion de la rotation gratuite n'est pas possédé : il reste en vente.
 */
public final class StoreGUI implements Listener {

    private static final class Menu implements InventoryHolder {
        final Map<Integer, Runnable> actions = new HashMap<>();
        Inventory inventory;
        @Override public @NotNull Inventory getInventory() { return inventory; }
    }

    private final LolPlugin plugin;
    private final StoreManager store;
    /** Joueurs amenés d'un autre serveur par le proxy : renvoyés à la fermeture. */
    private final Set<UUID> visitors = new HashSet<>();

    public StoreGUI(LolPlugin plugin, StoreManager store) { this.plugin = plugin; this.store = store; }

    /** Ouvre la boutique. {@code visitor} : venu d'un autre serveur, à renvoyer quand il la ferme. */
    public void open(Player p, boolean visitor) {
        if (busy(p)) {
            p.sendMessage(Component.text("❌ Boutique indisponible pendant une partie ou une sélection.", NamedTextColor.RED));
            return;
        }
        if (visitor) visitors.add(p.getUniqueId());
        home(p);
    }

    private boolean busy(Player p) {
        return plugin.getChampSelectManager().isParticipant(p.getUniqueId())
                || (fr.lolmc.instance.InstanceHelper.gameManager(p).isGameRunning() && plugin.getChampionManager().hasChampion(p));
    }

    // ── Écrans ──

    private void home(Player p) {
        withPoints(p, points -> {
            Menu m = menu("Boutique", 3, points);
            put(m, 11, icon(Material.NETHER_STAR, "Champions", NamedTextColor.GOLD,
                    "Les champions que tu n'as pas encore.", missing(p).size() + " à débloquer"), () -> champions(p));
            put(m, 15, icon(Material.LEATHER_CHESTPLATE, "Skins", NamedTextColor.LIGHT_PURPLE,
                    "Des skins pour tes champions."), () -> skinChampions(p));
            p.openInventory(m.inventory);
        });
    }

    private List<BaseChampion> missing(Player p) {
        List<BaseChampion> list = new ArrayList<>();
        for (var c : plugin.getChampionManager().getAllChampions()) if (!ChampionAccess.owns(p, c.getId())) list.add(c);
        return list;
    }

    private static final int PER_PAGE = 45;

    /** Flèches de page de la dernière ligne ; renvoie les éléments de la page demandée. */
    private <T> List<T> page(Menu m, List<T> all, int page, java.util.function.IntConsumer open) {
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE), current = Math.clamp(page, 0, pages - 1);
        int size = m.inventory.getSize();
        if (current > 0) put(m, size - 6, icon(Material.SPECTRAL_ARROW, "◀ Page " + current, NamedTextColor.YELLOW), () -> open.accept(current - 1));
        if (current < pages - 1) put(m, size - 4, icon(Material.SPECTRAL_ARROW, "Page " + (current + 2) + " ▶", NamedTextColor.YELLOW), () -> open.accept(current + 1));
        return all.subList(current * PER_PAGE, Math.min(all.size(), (current + 1) * PER_PAGE));
    }

    private void champions(Player p) { champions(p, 0); }

    private void champions(Player p, int page) {
        withPoints(p, points -> {
            Menu m = menu("Boutique — Champions", 6, points);
            int slot = 0;
            List<BaseChampion> sorted = missing(p);
            // Les moins chers d'abord
            sorted.sort(java.util.Comparator.comparingInt((BaseChampion c) -> store.champion(c).price())
                    .thenComparing(BaseChampion::getDisplayName));
            for (var c : page(m, sorted, page, n -> champions(p, n))) {
                var offer = store.champion(c);
                List<String> lore = new ArrayList<>(List.of("Rôle : " + c.getRole().name(), "Prix : " + offer.price() + " points"));
                if (ChampionAccess.isFreeRotation(c.getId())) lore.add("Gratuit en ce moment, à acheter pour le garder.");
                lore.add(points >= offer.price() ? "▶ Clic pour acheter" : "Il te manque " + (offer.price() - points) + " points");
                put(m, slot++, head(c.getId(), c.getDisplayName(), points >= offer.price() ? NamedTextColor.GREEN : NamedTextColor.RED, lore),
                        () -> confirm(p, offer, head(c.getId(), c.getDisplayName(), NamedTextColor.GOLD, List.of()), () -> champions(p, page)));
            }
            if (slot == 0) put(m, 22, icon(Material.LIME_DYE, "Tu possèdes tous les champions !", NamedTextColor.GREEN), null);
            back(m, () -> home(p));
            p.openInventory(m.inventory);
        });
    }

    private void skinChampions(Player p) { skinChampions(p, 0); }

    private void skinChampions(Player p, int page) {
        withPoints(p, points -> {
            Menu m = menu("Boutique — Skins", 6, points);
            int slot = 0;
            List<BaseChampion> owned = new ArrayList<>();
            for (var c : plugin.getChampionManager().getAllChampions())
                if (ChampionAccess.owns(p, c.getId()) && SkinRegistry.hasSkins(c.getId())) owned.add(c);
            for (var c : page(m, owned, page, n -> skinChampions(p, n))) {
                long left = SkinRegistry.getAll(c.getId()).stream().filter(s -> !s.hasAccess(p)).count();
                put(m, slot++, head(c.getId(), c.getDisplayName(), left > 0 ? NamedTextColor.GOLD : NamedTextColor.GRAY,
                        List.of(left > 0 ? left + " skin(s) à acheter" : "Tous les skins possédés", "▶ Clic pour voir")),
                        () -> skins(p, c));
            }
            if (slot == 0) put(m, 22, icon(Material.BARRIER, "Aucun skin à acheter", NamedTextColor.RED,
                    "Il te faut d'abord un champion qui a des skins.", "La rotation gratuite ne compte pas."), () -> champions(p));
            back(m, () -> home(p));
            p.openInventory(m.inventory);
        });
    }

    private void skins(Player p, BaseChampion c) {
        withPoints(p, points -> {
            Menu m = menu("Boutique — Skins de " + c.getDisplayName(), 3, points);
            int slot = 0;
            for (ChampionSkin s : SkinRegistry.getAll(c.getId())) {
                if (s.skinNumber() == 0) continue;
                if (s.hasAccess(p)) {
                    put(m, slot++, icon(s.icon(), s.displayName(), NamedTextColor.GRAY, "✔ Déjà possédé"),
                            () -> p.sendActionBar(Component.text("Tu possèdes déjà ce skin.", NamedTextColor.YELLOW)));
                    continue;
                }
                var offer = store.skin(s);
                put(m, slot++, icon(s.icon(), s.displayName(), points >= offer.price() ? NamedTextColor.GREEN : NamedTextColor.RED,
                                "Prix : " + offer.price() + " points",
                                points >= offer.price() ? "▶ Clic pour acheter" : "Il te manque " + (offer.price() - points) + " points"),
                        () -> confirm(p, offer, icon(s.icon(), s.displayName(), NamedTextColor.GOLD), () -> skins(p, c)));
            }
            back(m, () -> skinChampions(p));
            p.openInventory(m.inventory);
        });
    }

    private void confirm(Player p, StoreManager.Offer offer, ItemStack shown, Runnable previous) {
        withPoints(p, points -> {
            if (points < offer.price()) {
                p.sendActionBar(Component.text("Il te manque " + (offer.price() - points) + " points.", NamedTextColor.RED));
                return;
            }
            Menu m = menu("Acheter " + offer.name() + " ?", 3, points);
            put(m, 13, shown, null);
            put(m, 11, icon(Material.LIME_CONCRETE, "Acheter", NamedTextColor.GREEN, "Prix : " + offer.price() + " points",
                    "Il te restera " + (points - offer.price()) + " points"), () -> store.buy(p, offer, message -> {
                if (!p.isOnline()) return;
                p.sendMessage(message);
                if (message.startsWith("§a")) p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) previous.run();
            }));
            put(m, 15, icon(Material.RED_CONCRETE, "Annuler", NamedTextColor.RED), previous);
            p.openInventory(m.inventory);
        });
    }

    // ── Outils ──

    private void withPoints(Player p, java.util.function.IntConsumer show) {
        store.points(p.getUniqueId(), points -> {
            if (!p.isOnline() || busy(p)) return;
            if (points == null) {
                p.sendMessage(Component.text("❌ Boutique indisponible : base de données injoignable.", NamedTextColor.RED));
                p.closeInventory();
                return;
            }
            show.accept(points);
        });
    }

    private Menu menu(String title, int rows, int points) {
        Menu m = new Menu();
        m.inventory = Bukkit.createInventory(m, rows * 9, Component.text(title));
        m.inventory.setItem(rows * 9 - 1, icon(Material.GOLD_INGOT, points + " points", NamedTextColor.GOLD, "Gagne des points en jouant des parties."));
        return m;
    }

    private void back(Menu m, Runnable action) {
        put(m, m.inventory.getSize() - 9, icon(Material.ARROW, "Retour", NamedTextColor.YELLOW), action);
    }

    private void put(Menu m, int slot, ItemStack item, Runnable action) {
        m.inventory.setItem(slot, item);
        if (action != null) m.actions.put(slot, action);
    }

    private ItemStack icon(Material material, String name, NamedTextColor color, String... lore) {
        return describe(new ItemStack(material), name, color, List.of(lore));
    }

    private ItemStack head(String championId, String name, NamedTextColor color, List<String> lore) {
        return describe(plugin.getHeadManager().getMenuIcon(championId), name, color, lore);
    }

    private ItemStack describe(ItemStack item, String name, NamedTextColor color, List<String> lore) {
        var meta = item.getItemMeta();
        if (meta == null) return item;
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        List<Component> lines = new ArrayList<>();
        for (String l : lore) lines.add(Component.text(l, l.startsWith("▶") ? NamedTextColor.YELLOW : NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(lines);
        meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    // ── Événements ──

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Menu m)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != m.inventory) return;
        Runnable action = m.actions.get(e.getSlot());
        if (action == null) return;
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, .5f, 1f);
        action.run();
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder(false) instanceof Menu) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder(false) instanceof Menu) || !visitors.contains(e.getPlayer().getUniqueId())) return;
        Player p = (Player) e.getPlayer();
        // Changer d'écran ferme aussi l'inventaire : attendre de voir si un autre s'ouvre
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) return;
            if (!visitors.remove(p.getUniqueId()) || busy(p)) return;
            plugin.getBridgeManager().notifyStoreClosed(p);
        }, 10L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { visitors.remove(e.getPlayer().getUniqueId()); }
}
