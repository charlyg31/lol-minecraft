package fr.lolmc.store;

import net.luckperms.api.LuckPerms;
import net.luckperms.api.node.types.PermissionNode;
import org.bukkit.Bukkit;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Don de permissions par LuckPerms. À ne charger que si {@link StoreManager#hasLuckPerms()}. */
final class LuckPermsHook {

    private LuckPermsHook() {}

    /** Donne la permission au joueur, sans durée ni contexte, et prévient les autres serveurs du réseau. */
    static CompletableFuture<Void> grant(UUID player, String permission) {
        var provider = Bukkit.getServicesManager().getRegistration(LuckPerms.class);
        if (provider == null) return CompletableFuture.failedFuture(new IllegalStateException("LuckPerms n'est pas chargé"));
        LuckPerms lp = provider.getProvider();
        return lp.getUserManager()
                .modifyUser(player, user -> user.data().add(PermissionNode.builder(permission).value(true).build()))
                .thenRun(() -> lp.getMessagingService().ifPresent(m ->
                        lp.getUserManager().loadUser(player).thenAccept(m::pushUserUpdate)));
    }
}
