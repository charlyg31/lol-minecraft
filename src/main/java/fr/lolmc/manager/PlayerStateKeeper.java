package fr.lolmc.manager;

import fr.lolmc.LolPlugin;
import fr.lolmc.instance.InstanceManager;
import fr.lolmc.util.WorldContext;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Permet à LolMC de partager un serveur qui a sa propre map : ce que le joueur possède (inventaire,
 * expérience, vie, position…) est mis de côté quand il entre dans une partie et rendu quand il en sort.
 * <p>
 * La sauvegarde est écrite sur le disque (plugins/LolMC/joueurs) : elle survit à une déconnexion, à un
 * redémarrage ou à un crash pendant la partie. Elle n'est effacée qu'une fois tout rendu.
 */
public final class PlayerStateKeeper implements Listener {

    private final LolPlugin plugin;
    private final File dir;

    public PlayerStateKeeper(LolPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "joueurs");
    }

    /** Monde réservé à LolMC : instance de partie, ou monde de jeu s'il n'est pas la map principale. */
    public static boolean isArena(World w) {
        if (w == null) return false;
        if (w.getName().startsWith(InstanceManager.INSTANCE_PREFIX)) return true;
        return w.getName().equals(WorldContext.getGameWorldName()) && !w.equals(Bukkit.getWorlds().getFirst());
    }

    private File file(UUID id) { return new File(dir, id + ".yml"); }

    public boolean hasSaved(UUID id) { return file(id).isFile(); }

    // ── Entrée ────────────────────────────────────────────────────

    /** Sauvegarde AVANT le départ : l'inventaire et la position sont encore ceux de la map du serveur. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (isArena(e.getTo().getWorld()) && !isArena(e.getFrom().getWorld())) save(e.getPlayer(), e.getFrom());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChangedWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (isArena(p.getWorld())) {
            if (!isArena(e.getFrom()) && hasSaved(p.getUniqueId())) enter(p);
            return;
        }
        if (!isArena(e.getFrom())) return;
        // Court délai : une réapparition passe par la map principale avant de revenir à la fontaine
        Bukkit.getScheduler().runTaskLater(plugin, () -> leave(p), 5L);
    }

    private void enter(Player p) {
        if (!plugin.getChampionManager().hasChampion(p)) p.getInventory().clear();
        for (PotionEffect effect : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(effect.getType());
        p.setFireTicks(0);
        if (plugin.getInstanceManager().getInstanceOf(p) == null) return; // visite d'un admin
        p.setFlying(false);
        p.setGameMode(GameMode.ADVENTURE); // l'arène ne se casse pas
    }

    /** Met l'état du joueur de côté ; sans effet s'il l'est déjà (ne jamais écraser ses vrais objets). */
    public void save(Player p, Location from) {
        if (hasSaved(p.getUniqueId())) return;
        var y = new YamlConfiguration();
        y.set("pseudo", p.getName());
        y.set("position", from);
        y.set("monde", from.getWorld().getName());
        y.set("objets", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(p.getInventory().getContents())));
        y.set("case", p.getInventory().getHeldItemSlot());
        y.set("niveau", p.getLevel());
        y.set("experience", p.getExp());
        y.set("experience-totale", p.getTotalExperience());
        y.set("vie", p.getHealth());
        y.set("absorption", p.getAbsorptionAmount());
        y.set("faim", p.getFoodLevel());
        y.set("saturation", p.getSaturation());
        y.set("epuisement", p.getExhaustion());
        y.set("air", p.getRemainingAir());
        y.set("feu", p.getFireTicks());
        y.set("mode", p.getGameMode().name());
        y.set("peut-voler", p.getAllowFlight());
        y.set("vole", p.isFlying());
        y.set("marche", p.getWalkSpeed());
        y.set("invulnerable", p.isInvulnerable());
        y.set("effets", new ArrayList<>(p.getActivePotionEffects()));
        for (var attribute : Registry.ATTRIBUTE) {
            var a = p.getAttribute(attribute);
            if (a != null) y.set("attributs." + attribute.getKey().getKey(), a.getBaseValue());
        }
        try {
            Files.createDirectories(dir.toPath());
            var tmp = new File(dir, p.getUniqueId() + ".tmp").toPath();
            Files.writeString(tmp, y.saveToString());
            Files.move(tmp, file(p.getUniqueId()).toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "[Joueurs] Sauvegarde impossible pour " + p.getName(), ex);
        }
    }

    // ── Sortie ────────────────────────────────────────────────────

    private void leave(Player p) {
        if (!p.isOnline() || isArena(p.getWorld())) return;
        if (p.isDead()) { Bukkit.getScheduler().runTaskLater(plugin, () -> leave(p), 10L); return; }
        // Sorti d'une partie en cours : sa place l'attend, comme après une déconnexion
        var gm = fr.lolmc.instance.InstanceHelper.gameManager(p);
        if (gm.isRunning() && gm.isParticipant(p.getUniqueId()) && plugin.getChampionManager().hasChampion(p)) {
            gm.pauseRespawn(p.getUniqueId());
            gm.saveSnapshot(p);
            p.sendMessage(Component.text("Ta partie continue : reconnecte-toi au serveur pour y revenir.", NamedTextColor.YELLOW));
        }
        restore(p);
    }

    /** Rend au joueur tout ce qui avait été mis de côté, et le remet là où il était. */
    public void restore(Player p) {
        plugin.getAbilityListener().leaveGame(p);
        clean(p);
        File f = file(p.getUniqueId());
        if (!f.isFile()) return;
        YamlConfiguration y;
        ItemStack[] items;
        try {
            y = new YamlConfiguration();
            y.load(f);
            items = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(y.getString("objets", "")));
        } catch (Exception ex) {
            // Le fichier est gardé : rien n'est perdu, un admin peut encore le récupérer
            plugin.getLogger().log(Level.SEVERE, "[Joueurs] Restauration impossible pour " + p.getName() + " (" + f + ")", ex);
            return;
        }
        for (PotionEffect effect : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(effect.getType());
        for (var attribute : Registry.ATTRIBUTE) {
            var a = p.getAttribute(attribute);
            String path = "attributs." + attribute.getKey().getKey();
            if (a == null) continue;
            String ns = plugin.getName().toLowerCase(java.util.Locale.ROOT);
            for (var m : new ArrayList<>(a.getModifiers())) if (m.getKey().getNamespace().equals(ns)) a.removeModifier(m);
            if (y.isSet(path)) a.setBaseValue(y.getDouble(path));
        }
        p.closeInventory();
        p.getInventory().setContents(items);
        p.getInventory().setHeldItemSlot(Math.clamp(y.getInt("case"), 0, 8));
        p.setTotalExperience(y.getInt("experience-totale"));
        p.setLevel(y.getInt("niveau"));
        p.setExp((float) Math.clamp(y.getDouble("experience"), 0, 1));
        p.setGameMode(GameMode.valueOf(y.getString("mode", "SURVIVAL")));
        p.setAllowFlight(y.getBoolean("peut-voler"));
        if (p.getAllowFlight()) p.setFlying(y.getBoolean("vole"));
        p.setWalkSpeed((float) y.getDouble("marche", 0.2));
        p.setInvulnerable(y.getBoolean("invulnerable"));
        if (y.getList("effets") instanceof List<?> effects)
            for (Object o : effects) if (o instanceof PotionEffect effect) p.addPotionEffect(effect);
        p.setHealth(Math.clamp(y.getDouble("vie", 20), 0.5, fr.lolmc.util.Compat.maxHealthOf(p)));
        p.setAbsorptionAmount(Math.clamp(y.getDouble("absorption"), 0, p.getAttribute(org.bukkit.attribute.Attribute.MAX_ABSORPTION) != null
                ? p.getAttribute(org.bukkit.attribute.Attribute.MAX_ABSORPTION).getValue() : 0));
        p.setFoodLevel(y.getInt("faim", 20));
        p.setSaturation((float) y.getDouble("saturation"));
        p.setExhaustion((float) y.getDouble("epuisement"));
        p.setRemainingAir(y.getInt("air", p.getMaximumAir()));
        p.setFireTicks(y.getInt("feu"));
        p.setFallDistance(0);

        World w = Bukkit.getWorld(y.getString("monde", ""));
        Location back = w != null ? y.getLocation("position") : null;
        p.teleport(back != null ? back : Bukkit.getWorlds().getFirst().getSpawnLocation());
        p.saveData(); // les objets rendus sont sur le disque avant d'effacer la copie
        if (!f.delete()) plugin.getLogger().warning("[Joueurs] Fichier non supprimé : " + f);
    }

    /** Retire ce que LolMC affiche ou change chez le joueur : skin, tableau, visibilité. */
    private void clean(Player p) {
        plugin.getSkinManager().resetSkin(p);
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        var bars = new ArrayList<net.kyori.adventure.bossbar.BossBar>();
        p.activeBossBars().forEach(bars::add);
        for (var bar : bars) if (isOurs(p, bar)) p.hideBossBar(bar);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(p)) continue;
            p.showPlayer(plugin, other);
            if (!isArena(other.getWorld())) other.showPlayer(plugin, p);
        }
        p.setWalkSpeed(0.2f);
        var hp = p.getAttribute(fr.lolmc.util.Compat.maxHealth());
        if (hp != null && hp.getBaseValue() == 40.0) hp.setBaseValue(20.0);
    }

    private boolean isOurs(Player p, net.kyori.adventure.bossbar.BossBar bar) {
        return fr.lolmc.instance.InstanceHelper.gameManager(p).ownsBar(bar);
    }
}
