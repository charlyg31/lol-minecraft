package fr.lolmc.bridge;

import fr.lolmc.LolPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.jspecify.annotations.NonNull;

import java.io.*;
import java.util.*;
import java.util.logging.Logger;

/**
 * BridgeManager — communication cross-serveur via BungeeCord PluginMessage.
 * Canal entrant "lolmc:bridge" : messages JSON du lobby vers le serveur de jeu.
 * Canal sortant "BungeeCord"   : connexion d'un joueur sur un autre serveur.
 * Format des messages (JSON simple, sans dépendance externe) :
 *   LOBBY → GAME:
 *     {"type":"QUEUE_JOIN","uuid":"...","name":"...","party":["uuid1","uuid2"],
 *      "runes":{"keystone":"conqueror","minors":["triumph",...]},
 *      "spell1":"FLASH","spell2":"IGNITE","elo":1200}
 *     {"type":"QUEUE_LEAVE","uuid":"..."}
 *   GAME → LOBBY:
 *     {"type":"QUEUE_STATUS","uuid":"...","status":"WAITING|FOUND|LEFT","queueSize":3}
 *     {"type":"GAME_START","players":["uuid1",...],"server":"lolmc-01"}
 *     {"type":"GAME_END","winner":"BLUE","duration":1847,"players":[
 *       {"uuid":"...","kills":5,"deaths":2,"assists":8}]}
 *   GAME → PROXY (canal "lolmc:bridge", traité par LolMC-Bungee) :
 *     {"type":"GAME_END","players":"uuid1,uuid2,..."} → renvoi des joueurs vers leur serveur d'origine
 * Activation dans config.yml :
 *   bridge:
 *     enabled: true
 *     lobby-server: "lobby"    # nom du serveur BungeeCord du lobby
 *     game-server: "lolmc-01"  # nom de CE serveur dans BungeeCord
 */
public final class BridgeManager implements PluginMessageListener {

    public static final String CHANNEL_IN  = "lolmc:bridge";
    public static final String CHANNEL_OUT = "BungeeCord";

    private final LolPlugin plugin;
    private final Logger log;
    private boolean enabled;
    private String lobbyServer;
    private String gameServer;

    // Données reçues du lobby en attente de connexion du joueur
    // uuid → données JSON brutes
    private final Map<UUID, Map<String, String>> pendingPlayerData = new java.util.concurrent.ConcurrentHashMap<>();
    // Boutique demandée depuis un autre serveur, en attente d'arrivée du joueur
    private final Map<UUID, Boolean> pendingStore = new java.util.concurrent.ConcurrentHashMap<>();
    // Serveur BungeeCord d'origine de chaque joueur (pour le retour après partie)
    private final Map<UUID, String> originServers = new java.util.concurrent.ConcurrentHashMap<>();

    public BridgeManager(LolPlugin plugin) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
        reload();
    }

    public void reload() {
        var cfg = plugin.getConfig();
        this.enabled     = cfg.getBoolean("bridge.enabled", false);
        this.lobbyServer = cfg.getString("bridge.lobby-server", "lobby");
        this.gameServer  = cfg.getString("bridge.game-server", "lolmc-01");

        if (enabled) {
            // Enregistrer les canaux PluginMessage
            plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, CHANNEL_IN, this);
            plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL_OUT);
            plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, CHANNEL_IN);
            log.info("[Bridge] Activé — lobby=" + lobbyServer + " game=" + gameServer);
        }
    }

    public boolean isEnabled() { return enabled; }

    // ════════════════════════════════════════════════════════
    // RÉCEPTION (Lobby → Game)
    // ════════════════════════════════════════════════════════

    @Override
    public void onPluginMessageReceived(String channel, @NonNull Player unused, byte @NonNull [] message) {
        if (!channel.equals(CHANNEL_IN)) return;
        String json = new String(message, java.nio.charset.StandardCharsets.UTF_8);
        Map<String, String> data = parseJson(json);
        String type = data.getOrDefault("type", "");

        switch (type) {
            case "QUEUE_JOIN"       -> handleQueueJoin(data);
            case "QUEUE_LEAVE"      -> handleQueueLeave(data);
            case "PLAYER_DATA"      -> handlePlayerData(data);
            case "GAME_READY"       -> handleGameReady(data);
            case "OPEN_STORE"       -> handleOpenStore(data);
            case "REJOIN_INSTANCE"  -> handleRejoinInstance(data);
            default -> log.warning("[Bridge] Message inconnu: " + type);
        }
    }

    /** UUID du message, ou null (message ignoré) s'il est absent/invalide. */
    private UUID uuidOf(Map<String, String> data) {
        try {
            return UUID.fromString(data.getOrDefault("uuid", ""));
        } catch (IllegalArgumentException e) {
            log.warning("[Bridge] UUID invalide dans le message " + data.getOrDefault("type", "?"));
            return null;
        }
    }

    private void handleQueueJoin(Map<String, String> data) {
        UUID uuid = uuidOf(data);
        if (uuid == null) return;
        // Stocker les données pour quand le joueur se connecte
        pendingPlayerData.put(uuid, data);
        // Chercher si le joueur est déjà connecté (il peut arriver avant le message)
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && player.isOnline()) {
            Bukkit.getScheduler().runTask(plugin, () -> applyPlayerData(player, data));
        }
        log.info("[Bridge] Queue join reçu pour " + data.getOrDefault("name", uuid.toString()));
    }

    /**
     * Demande du proxy : le joueur est déjà sur ce serveur mais peut-être pas dans le bon monde.
     * Téléporte-le dans son instance de jeu en cours.
     */
    private void handleRejoinInstance(Map<String, String> data) {
        UUID uuid = uuidOf(data);
        if (uuid == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) return;

            // Chercher son instance
            var im = plugin.getInstanceManager();
            fr.lolmc.instance.GameInstance target = null;
            if (im != null) {
                for (var gi : im.getAllInstances()) {
                    if (gi.getState() != fr.lolmc.instance.GameInstance.State.RUNNING) continue;
                    if (gi.getParticipants().contains(uuid)) { target = gi; break; }
                }
            }

            if (target != null) {
                var team = target.getTeam(uuid);
                var spawn = target.getMapManager().getBaseSpawn(team);
                if (spawn != null) {
                    player.teleport(spawn);
                    player.setGameMode(org.bukkit.GameMode.ADVENTURE);
                    player.sendMessage(net.kyori.adventure.text.Component.text(
                            "✔ Téléporté dans ta partie.", net.kyori.adventure.text.format.NamedTextColor.GREEN));
                    return;
                }
            }

            // Partie globale (sans instances)
            var gm = plugin.getGameManager();
            if (gm != null && gm.isRunning() && gm.isParticipant(uuid)) {
                var team = plugin.getTeamManager().getTeam(player);
                var spawn = plugin.getMapManager().getBaseSpawn(team);
                if (spawn != null) {
                    player.teleport(spawn);
                    player.setGameMode(org.bukkit.GameMode.ADVENTURE);
                    player.sendMessage(net.kyori.adventure.text.Component.text(
                            "✔ Téléporté dans ta partie.", net.kyori.adventure.text.format.NamedTextColor.GREEN));
                    return;
                }
            }

            // Aucune partie trouvée : prévenir le proxy
            notifyNoGame(player);
        });
    }

    /** /lol boutique tapé sur le proxy. Le joueur peut arriver juste après le message. */
    private void handleOpenStore(Map<String, String> data) {
        UUID uuid = uuidOf(data);
        if (uuid == null) return;
        boolean visitor = "true".equals(data.get("visitor"));
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) plugin.getStoreGUI().open(player, visitor);
        else pendingStore.put(uuid, visitor);
    }

    /** Arrivée d'un joueur : ouvrir la boutique qu'il a demandée depuis un autre serveur. */
    public void openPendingStore(Player player) {
        Boolean visitor = pendingStore.remove(player.getUniqueId());
        if (visitor == null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) plugin.getStoreGUI().open(player, visitor);
        }, 20L);
    }

    /** Boutique fermée par un joueur venu d'un autre serveur : le proxy l'y renvoie. */
    public void notifyStoreClosed(Player player) {
        if (!enabled) return;
        player.sendPluginMessage(plugin, CHANNEL_IN, ("{\"type\":\"STORE_CLOSED\",\"uuid\":\"" + player.getUniqueId() + "\"}")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private void handleQueueLeave(Map<String, String> data) {
        UUID uuid = uuidOf(data);
        if (uuid == null) return;
        pendingPlayerData.remove(uuid);
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
            plugin.getMatchmakingManager().leaveQueue(player);
        }
    }

    private void handleGameReady(Map<String, String> data) {
        boolean ranked = "true".equalsIgnoreCase(data.getOrDefault("ranked", "false"));
        String playersStr = data.getOrDefault("players", "");
        if (playersStr.isEmpty()) { log.warning("[Bridge] GAME_READY sans joueurs"); return; }

        List<UUID> expected = parseUuids(playersStr);
        // Équipes calculées par le proxy (groupes jamais séparés) ; absentes avec un ancien proxy
        final List<UUID> proxyBlue = parseUuids(data.getOrDefault("blue", ""));
        final List<UUID> proxyRed  = parseUuids(data.getOrDefault("red", ""));
        // Poste de chaque joueur dans son équipe : "uuid=TOP,uuid=MID,…"
        var rqm = plugin.getRoleQueueManager();
        for (String pair : data.getOrDefault("roles", "").split(",")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            try {
                rqm.setAssignedRole(UUID.fromString(pair.substring(0, eq).trim()),
                        fr.lolmc.game.RoleQueueManager.Role.valueOf(pair.substring(eq + 1).trim()));
            } catch (IllegalArgumentException ignored) {}
        }

        log.info("[Bridge] GAME_READY reçu — " + expected.size() + " joueurs, ranked=" + ranked);

        // Attendre que tous les joueurs soient connectés (max 30s, vérification toutes les 2s)
        final long deadline = System.currentTimeMillis() + 30_000L;
        new org.bukkit.scheduler.BukkitRunnable() {
            @Override public void run() {
                long now = System.currentTimeMillis();
                // Compter les joueurs connectés parmi ceux attendus
                List<UUID> connected = expected.stream()
                    .filter(id -> Bukkit.getPlayer(id) != null)
                    .toList();

                if (connected.size() >= expected.size() || now >= deadline) {
                    cancel();
                    if (connected.isEmpty()) { log.warning("[Bridge] Aucun joueur connecté à GAME_READY"); return; }
                    log.info("[Bridge] Lancement pick/ban — " + connected.size() + "/" + expected.size() + " joueurs");
                    // Lancer la sélection sur le thread principal
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        var csm = plugin.getChampSelectManager();
                        // Sans instances, une seule partie à la fois : refuser plutôt que lancer
                        // une sélection par-dessus la partie (ou la sélection) en cours
                        if (!plugin.getConfig().getBoolean("world.use-instances", false)
                                && (plugin.getGameManager().isGameRunning() || csm.isSelecting())) {
                            notifyGameOver(expected);
                            log.warning("[Bridge] GAME_READY refusé : une partie est déjà en cours (world.use-instances=false)");
                            for (UUID id : connected) {
                                Player pl = Bukkit.getPlayer(id);
                                if (pl == null) continue;
                                pl.sendMessage(Component.text("❌ Une partie est déjà en cours sur ce serveur — relance la recherche dans un instant.",
                                        NamedTextColor.RED));
                                sendPlayerToLobby(pl);
                            }
                            return;
                        }
                        csm.freeze(connected);
                        // Équipes : celles du proxy, sinon par groupes (avant : un joueur sur deux,
                        // ce qui séparait les membres d'un même groupe)
                        List<UUID> blue = new java.util.ArrayList<>();
                        List<UUID> red  = new java.util.ArrayList<>();
                        buildTeams(connected, proxyBlue, proxyRed, blue, red);
                        if (!plugin.getConfig().getBoolean("world.use-instances", false)) {
                            var tm = plugin.getTeamManager();
                            for (UUID id : blue) { Player pl = Bukkit.getPlayer(id); if (pl != null) tm.setTeam(pl, fr.lolmc.team.TeamManager.Team.BLUE); }
                            for (UUID id : red)  { Player pl = Bukkit.getPlayer(id); if (pl != null) tm.setTeam(pl, fr.lolmc.team.TeamManager.Team.RED); }
                            csm.startSelection(connected, ranked);
                            return;
                        }
                        // Mode instances : copie du monde template → monde de partie dédié
                        for (UUID id : connected) {
                            Player pl = Bukkit.getPlayer(id);
                            if (pl != null) pl.sendMessage(net.kyori.adventure.text.Component.text(
                                    "⏳ Création de la partie...", net.kyori.adventure.text.format.NamedTextColor.YELLOW));
                        }
                        plugin.getInstanceManager().createInstance(blue, red, instance -> {
                            if (instance == null) {
                                csm.unfreeze(connected);
                                notifyGameOver(expected);
                                for (UUID id : connected) {
                                    Player pl = Bukkit.getPlayer(id);
                                    if (pl == null) continue;
                                    pl.sendMessage(net.kyori.adventure.text.Component.text(
                                            "❌ Impossible de créer la partie.", net.kyori.adventure.text.format.NamedTextColor.RED));
                                    sendPlayerToLobby(pl); // avant : bloqué sur le serveur de jeu, sans partie
                                }
                                return;
                            }
                            var mapMgr = instance.getMapManager();
                            for (UUID id : connected) {
                                Player pl = Bukkit.getPlayer(id);
                                if (pl == null) continue;
                                var team = blue.contains(id) ? fr.lolmc.team.TeamManager.Team.BLUE
                                                             : fr.lolmc.team.TeamManager.Team.RED;
                                var spawn = mapMgr.getBaseSpawn(team);
                                if (spawn == null) spawn = mapMgr.getBaseSpawn(team);
                                if (spawn != null) pl.teleport(spawn);
                                else pl.teleport(instance.getWorld().getSpawnLocation());
                                plugin.getMinimapManager().giveMinimap(pl);
                            }
                            Bukkit.getScheduler().runTaskLater(plugin,
                                    () -> csm.startSelection(connected, ranked), 40L);
                        });
                    });
                }
            }
        }.runTaskTimerAsynchronously(plugin, 40L, 40L); // vérifie toutes les 2s, commence après 2s
    }

    private static List<UUID> parseUuids(String csv) {
        List<UUID> list = new java.util.ArrayList<>();
        if (csv == null || csv.isBlank()) return list;
        for (String s : csv.split(",")) {
            try { list.add(UUID.fromString(s.trim())); } catch (IllegalArgumentException ignored) {}
        }
        return list;
    }

    /**
     * Répartit les joueurs connectés : équipes du proxy si fournies ; sinon groupes du serveur
     * gardés entiers, chaque groupe allant dans l'équipe la moins remplie (plus gros d'abord).
     * Les joueurs non prévus par le proxy complètent l'équipe la moins remplie.
     */
    private void buildTeams(List<UUID> connected, List<UUID> proxyBlue, List<UUID> proxyRed,
                            List<UUID> blue, List<UUID> red) {
        Set<UUID> placed = new HashSet<>();
        if (!proxyBlue.isEmpty() || !proxyRed.isEmpty()) {
            for (UUID id : proxyBlue) if (connected.contains(id)) { blue.add(id); placed.add(id); }
            for (UUID id : proxyRed)  if (connected.contains(id)) { red.add(id);  placed.add(id); }
        }
        // Groupes restants (repli) : unités indivisibles
        List<List<UUID>> units = new java.util.ArrayList<>();
        var pm = plugin.getPartyManager();
        for (UUID id : connected) {
            if (placed.contains(id)) continue;
            Player p = Bukkit.getPlayer(id);
            List<UUID> unit = new java.util.ArrayList<>();
            for (UUID m : (p != null ? pm.getMembers(p) : List.of(id)))
                if (connected.contains(m) && !placed.contains(m)) unit.add(m);
            if (unit.isEmpty()) unit.add(id);
            placed.addAll(unit);
            units.add(unit);
        }
        units.sort((a, b) -> b.size() - a.size());
        for (List<UUID> unit : units) (blue.size() <= red.size() ? blue : red).addAll(unit);
    }

    private void handlePlayerData(Map<String, String> data) {
        UUID uuid = uuidOf(data);
        if (uuid == null) return;
        pendingPlayerData.put(uuid, data);
    }

    /**
     * Appelé quand un joueur rejoint ce serveur.
     * Applique les données reçues du lobby (runes, party, queue).
     */
    public void onPlayerJoin(Player player) {
        if (!enabled) return;
        Map<String, String> data = pendingPlayerData.remove(player.getUniqueId());
        if (data == null) return;
        // Délai pour laisser le joueur charger complètement
        Bukkit.getScheduler().runTaskLater(plugin, () -> applyPlayerData(player, data), 20L);
    }

    private void applyPlayerData(Player player, Map<String, String> data) {
        // ── Serveur d'origine ──
        String originServer = data.getOrDefault("origin_server", null);
        if (originServer != null && !originServer.isEmpty()) {
            originServers.put(player.getUniqueId(), originServer);
        }

        // ── Runes ──
        String keystone = data.getOrDefault("keystone", "");
        if (!keystone.isEmpty()) {
            var rm = plugin.getRuneManager();
            if (rm != null) rm.applyKeystoneFromBridge(player, keystone, data);
        }

        // ── Sorts d'invocateur ──
        String spell1 = data.getOrDefault("spell1", "FLASH");
        String spell2 = data.getOrDefault("spell2", "IGNITE");
        var sm = plugin.getSummonerSpellManager();
        if (sm != null) sm.setSpells(player, spell1, spell2);

        // ── Party ──
        String partyStr = data.getOrDefault("party", "");
        if (!partyStr.isEmpty()) {
            var pm = plugin.getPartyManager();
            for (String uuidStr : partyStr.split(",")) {
                try {
                    UUID memberUuid = UUID.fromString(uuidStr.trim());
                    // Reconstituer le groupe si les membres sont aussi connectés
                    Player member = Bukkit.getPlayer(memberUuid);
                    if (member != null && !member.equals(player)) {
                        pm.addToParty(player, member);
                    }
                } catch (IllegalArgumentException ignored) {}
            }
        }

        // ── Auto-queue si le joueur était en file ──
        String wasQueued = data.getOrDefault("queued", "false");
        if ("true".equals(wasQueued)) {
            var mm = plugin.getMatchmakingManager();
            if (mm != null) {
                Bukkit.getScheduler().runTaskLater(plugin, () -> mm.joinQueue(player), 40L);
            }
        }

        player.sendMessage(Component.text(
            "✔ Données synchronisées depuis le lobby!", NamedTextColor.GREEN));
        log.info("[Bridge] Données appliquées pour " + player.getName());
    }

    // ════════════════════════════════════════════════════════
    // ENVOI (Game → Lobby)
    // ════════════════════════════════════════════════════════

    /**
     * Envoie un message au lobby via BungeeCord.
     * Nécessite qu'au moins un joueur soit connecté pour servir de porteur.
     */
    public void sendToLobby(String jsonPayload) {
        if (!enabled) return;
        // Trouver un joueur porteur (n'importe lequel)
        Player carrier = Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
        if (carrier == null) {
            log.warning("[Bridge] Impossible d'envoyer au lobby: aucun joueur connecté");
            return;
        }
        sendPluginMessage(carrier, "Forward", lobbyServer, CHANNEL_IN, jsonPayload);
    }

    /** Notifie le lobby du statut de la file d'un joueur. */
    public void notifyQueueStatus(UUID uuid, String status, int queueSize) {
        sendToLobby("{\"type\":\"QUEUE_STATUS\",\"uuid\":\"" + uuid
                  + "\",\"status\":\"" + status
                  + "\",\"queueSize\":" + queueSize + "}");
    }

    /** Notifie le lobby du démarrage d'une partie (pour envoyer les joueurs sur ce serveur). */
    public void notifyGameStart(java.util.List<UUID> players) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"GAME_START\",\"server\":\"").append(gameServer).append("\",\"players\":[");
        for (int i = 0; i < players.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(players.get(i)).append("\"");
        }
        sb.append("]}");
        sendToLobby(sb.toString());
    }

    /** Notifie le lobby de la fin de partie (stats, résultat). */
    public void notifyGameEnd(String winner, long durationSeconds,
                              java.util.List<fr.lolmc.game.MatchScoreboard.MatchStats> stats) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"GAME_END\",\"winner\":\"").append(winner)
          .append("\",\"duration\":").append(durationSeconds)
          .append(",\"server\":\"").append(gameServer)
          .append("\",\"players\":[");
        boolean first = true;
        for (var st : stats) {
            if (!first) sb.append(",");
            sb.append("{\"uuid\":\"").append(st.uuid)
              .append("\",\"kills\":").append(st.kills)
              .append(",\"deaths\":").append(st.deaths)
              .append(",\"assists\":").append(st.assists).append("}");
            first = false;
        }
        sb.append("]}");
        sendToLobby(sb.toString());
    }

    /**
     * Demande au proxy (LolMC-Bungee) de renvoyer ces joueurs vers leur serveur d'origine.
     * Le message part sur le canal lolmc:bridge vers le proxy, qui l'intercepte.
     * @return false si aucun joueur ne peut porter le message
     */
    public boolean requestReturnToOrigin(java.util.Collection<UUID> players) {
        if (!enabled || players.isEmpty()) return false;
        Player carrier = null;
        StringBuilder ids = new StringBuilder();
        for (UUID id : players) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            if (carrier == null) carrier = p;
            if (!ids.isEmpty()) ids.append(",");
            ids.append(id);
        }
        if (carrier == null) return false;
        String json = "{\"type\":\"GAME_END\",\"server\":\"" + gameServer + "\",\"players\":\"" + ids + "\"}";
        carrier.sendPluginMessage(plugin, CHANNEL_IN, json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return true;
    }

    /**
     * Partie finie ou annulée : le proxy arrête de proposer {@code /lol rejoin} à ces joueurs, absents
     * compris. Sans joueur en ligne pour porter le message, le proxy l'apprend au premier retour
     * ({@link #notifyNoGame}).
     */
    public void notifyGameOver(java.util.Collection<UUID> players) {
        if (!enabled || !plugin.isEnabled() || players.isEmpty()) return;
        Player carrier = Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
        if (carrier == null) return;
        String ids = String.join(",", players.stream().map(UUID::toString).toList());
        carrier.sendPluginMessage(plugin, CHANNEL_IN, ("{\"type\":\"GAME_OVER\",\"players\":\"" + ids + "\"}")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** Joueur arrivé sans partie en cours : s'il venait d'un {@code /lol rejoin}, le proxy le renvoie. */
    public void notifyNoGame(Player player) {
        if (!enabled) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) player.sendPluginMessage(plugin, CHANNEL_IN,
                    ("{\"type\":\"NO_GAME\",\"uuid\":\"" + player.getUniqueId() + "\"}")
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }, 20L);
    }

    /**
     * Prévient le proxy que ce serveur s'arrête : il ramène les joueurs au lobby au lieu de les laisser
     * éjectés du réseau. Un message par joueur, sur sa propre connexion, pour qu'il arrive avant son
     * expulsion. À appeler tant que le plugin est actif (PluginDisableEvent, pas onDisable).
     */
    public void notifyServerStop() {
        if (!enabled) return;
        byte[] json = ("{\"type\":\"SERVER_STOP\",\"server\":\"" + gameServer + "\"}")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (Player p : Bukkit.getOnlinePlayers()) {
            try { p.sendPluginMessage(plugin, CHANNEL_IN, json); }
            catch (Exception e) { log.warning("[Bridge] Arrêt non signalé pour " + p.getName() + " : " + e.getMessage()); }
        }
    }

    /**
     * Envoie un joueur vers le serveur lobby.
     * Utilisé après la fin de partie.
     */
    public void sendPlayerToLobby(Player player) {
        if (!enabled) return;
        sendPluginMessage(player, "Connect", lobbyServer, null, null);
    }

    // ════════════════════════════════════════════════════════
    // HELPERS
    // ════════════════════════════════════════════════════════

    private void sendPluginMessage(Player carrier, String subChannel,
                                    String target, String forwardChannel, String payload) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(baos)) {

            out.writeUTF(subChannel);
            if ("Forward".equals(subChannel) && target != null) {
                out.writeUTF(target);
                out.writeUTF(forwardChannel != null ? forwardChannel : CHANNEL_IN);
                byte[] data = payload != null
                    ? payload.getBytes(java.nio.charset.StandardCharsets.UTF_8)
                    : new byte[0];
                out.writeShort(data.length);
                out.write(data);
            } else if ("Connect".equals(subChannel)) {
                out.writeUTF(target);
            }

            carrier.sendPluginMessage(plugin, CHANNEL_OUT, baos.toByteArray());
        } catch (IOException e) {
            log.warning("[Bridge] Erreur envoi message: " + e.getMessage());
        }
    }

    /**
     * Parseur JSON minimal (ne nécessite pas de dépendance externe).
     * Supporte les objets plats {"key":"value",...} et les arrays comme strings.
     */
    static Map<String, String> parseJson(String json) {
        Map<String, String> result = new LinkedHashMap<>();
        json = json.trim();
        if (json.startsWith("{")) json = json.substring(1);
        if (json.endsWith("}")) json = json.substring(0, json.length() - 1);

        for (String pair : splitTopLevelPairs(json)) {
            int colon = pair.indexOf(':');
            if (colon < 0) continue;
            String key = pair.substring(0, colon).trim().replace("\"", "");
            String val = pair.substring(colon + 1).trim();
            if (val.startsWith("\"") && val.endsWith("\""))
                val = val.substring(1, val.length() - 1);
            result.put(key, val);
        }
        return result;
    }

    /**
     * Découpe un objet JSON aplati par ses virgules de premier niveau
     * (en ignorant celles à l'intérieur d'un tableau/objet imbriqué ou d'une string),
     * pour obtenir la liste brute des segments "clé":"valeur".
     */
    private static List<String> splitTopLevelPairs(String json) {
        List<String> pairs = new ArrayList<>();
        int depth = 0; boolean inStr = false; StringBuilder cur = new StringBuilder();
        for (char c : json.toCharArray()) {
            if (c == '"' && depth == 0) inStr = !inStr;
            else if (!inStr && (c == '[' || c == '{')) depth++;
            else if (!inStr && (c == ']' || c == '}')) depth--;
            else if (c == ',' && !inStr && depth == 0) {
                pairs.add(cur.toString().trim()); cur.setLength(0); continue;
            }
            cur.append(c);
        }
        if (!cur.isEmpty()) pairs.add(cur.toString().trim());
        return pairs;
    }

    public void disable() {
        if (!enabled) return;
        try {
            plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, CHANNEL_IN);
            plugin.getServer().getMessenger().unregisterOutgoingPluginChannel(plugin);
        } catch (Exception ex) { fr.lolmc.LolPlugin.getInstance().getLogger().log(java.util.logging.Level.WARNING, "[BridgeManager] erreur ignorée (ligne 397)", ex); }
    }


    /**
     * Retourne le serveur BungeeCord d'origine d'un joueur.
     * Null si le joueur n'est pas passé par le lobby ou si pas de BungeeCord.
     */
    public String getOriginServer(UUID uuid) {
        return originServers.get(uuid);
    }

    /**
     * Renvoie un joueur vers son serveur d'origine (après la partie).
     * Si pas de serveur connu, ne fait rien (le retour de position locale suffit).
     */
    public void sendPlayerToOrigin(org.bukkit.entity.Player player) {
        if (!enabled) return;
        String server = getOriginServer(player.getUniqueId());
        if (server == null || server.isEmpty()) return;
        originServers.remove(player.getUniqueId());
        sendPluginMessage(player, "Connect", server, null, null);
        log.info("[Bridge] " + player.getName() + " → retour sur " + server);
    }

    public void cleanupPlayer(UUID uuid) {
        pendingPlayerData.remove(uuid);
        originServers.remove(uuid);
    }
}
