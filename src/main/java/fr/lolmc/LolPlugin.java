package fr.lolmc;

import fr.lolmc.listener.AbilityListener;
import fr.lolmc.item.ItemRegistry;
import fr.lolmc.item.PassiveManager;
import fr.lolmc.item.HotbarManager;
import fr.lolmc.item.FlashManager;
import fr.lolmc.team.TeamManager;
import fr.lolmc.ward.WardManager;
import fr.lolmc.matchmaking.PartyManager;
import fr.lolmc.matchmaking.MatchmakingManager;
import fr.lolmc.listener.LolCommand;
import fr.lolmc.manager.SchematicManager;
import fr.lolmc.game.MapManager;
import fr.lolmc.game.TurretManager;
import fr.lolmc.game.MinionManager;
import fr.lolmc.game.RoadManager;
import fr.lolmc.game.RewardManager;
import fr.lolmc.game.JungleManager;
import fr.lolmc.game.BushManager;
import fr.lolmc.game.MonsterAbilities;
import fr.lolmc.game.FeatManager;
import fr.lolmc.game.DeathRecapManager;
import fr.lolmc.game.TabScoreboardManager;
import fr.lolmc.game.ForfeitManager;
import fr.lolmc.game.GameManager;
import fr.lolmc.game.BaseManager;
import fr.lolmc.game.FogOfWarManager;
import fr.lolmc.game.ShopNpcManager;
import fr.lolmc.game.AutoAttackManager;
import fr.lolmc.game.AnnouncementManager;
import fr.lolmc.game.SummonerSpellManager;
import fr.lolmc.game.ChunkLoaderManager; // AJOUT : Import du gestionnaire de chunks
import fr.lolmc.rune.RuneManager;
import fr.lolmc.game.ChampSelectManager;
import fr.lolmc.game.ChampSelectGUI;
import fr.lolmc.rune.RuneGUI;
import fr.lolmc.game.RoleQueueManager;
import fr.lolmc.game.PreGameGUI;
import fr.lolmc.game.MatchScoreboard;
import fr.lolmc.stats.persistence.DatabaseManager;
import fr.lolmc.stats.persistence.RankedManager;
import fr.lolmc.stats.persistence.ApiServer;
import fr.lolmc.listener.EntityDeathListener;
import fr.lolmc.item.consumable.ConsumableManager;
import fr.lolmc.listener.ShopListener;
import fr.lolmc.shop.GoldManager;
import fr.lolmc.shop.ShopGUI;
import fr.lolmc.listener.HealthListener;
import fr.lolmc.listener.GUIListener;
import fr.lolmc.manager.ChampionGUI;
import fr.lolmc.manager.HUDManager;
import fr.lolmc.manager.ChampionManager;
import fr.lolmc.manager.HeadManager;
import org.bukkit.plugin.java.JavaPlugin;

public class LolPlugin extends JavaPlugin {

    private static LolPlugin instance;
    private fr.lolmc.game.AutoAttackManager autoAttackManager;
    private ChampionManager championManager;
    private HUDManager hudManager;
    private ShopGUI shopGUI;
    private GoldManager goldManager;
    private fr.lolmc.game.CCManager ccManager;
    private ShopListener shopListener;
    private PassiveManager passiveManager;
    private ConsumableManager consumableManager;
    private HotbarManager hotbarManager;
    private FlashManager flashManager;
    private TeamManager teamManager;
    private WardManager wardManager;
    private PartyManager partyManager;
    private MatchmakingManager matchmakingManager;
    private MapManager mapManager;
    private TurretManager turretManager;
    private MinionManager minionManager;
    private RoadManager roadManager;
    private DeathRecapManager deathRecapManager;
    private TabScoreboardManager tabScoreboardManager;
    private ForfeitManager forfeitManager;
    private fr.lolmc.game.AfkManager afkManager;
    private fr.lolmc.game.EndGameRecap endGameRecap;
    private fr.lolmc.game.AggroManager aggroManager;
    private FeatManager featManager;
    private RewardManager rewardManager;
    private JungleManager jungleManager;
    private BushManager bushManager;
    private GameManager gameManager;
    private BaseManager baseManager;
    private FogOfWarManager fogOfWarManager;
    private ShopNpcManager shopNpcManager;
    private fr.lolmc.listener.StructureDamageListener structureDamageListener;
    private AnnouncementManager announcementManager;
    private SummonerSpellManager summonerSpellManager;
    private ChunkLoaderManager chunkLoaderManager; // AJOUT : Variable d'instance
    private RuneManager runeManager;
    private ChampSelectManager champSelectManager;
    private ChampSelectGUI champSelectGUI;
    private RuneGUI runeGUI;
    private RoleQueueManager roleQueueManager;
    private PreGameGUI preGameGUI;
    private MatchScoreboard matchScoreboard;
    private DatabaseManager databaseManager;
    private RankedManager rankedManager;
    private ApiServer apiServer;
    private AbilityListener abilityListener;
    private fr.lolmc.bridge.BridgeManager bridgeManager;
    private fr.lolmc.ability.AbilityPreview abilityPreview;
    private fr.lolmc.instance.InstanceManager instanceManager;
    private ChampionGUI championGUI;
    private fr.lolmc.listener.TeamCommand teamCommand;
    private fr.lolmc.game.PlantManager plantManager;
    private fr.lolmc.game.MinimapManager minimapManager;
    private fr.lolmc.manager.SkinManager skinManager;
    private fr.lolmc.manager.SkinImporter skinImporter;
    private HeadManager headManager;
    private fr.lolmc.store.StoreManager storeManager;
    private fr.lolmc.store.StoreGUI storeGUI;
    private EntityDeathListener entityDeathListener;
    private fr.lolmc.manager.PlayerStateKeeper playerStateKeeper;
    private final fr.lolmc.game.DeathCamera deathCamera = new fr.lolmc.game.DeathCamera();

    @Override
    public void onEnable() {
        instance = this;
        getServer().getPluginManager().registerEvents(new fr.lolmc.listener.OrphanPurgeListener(), this);
        getServer().getPluginManager().registerEvents(new fr.lolmc.listener.FreezeListener(), this);
        getServer().getPluginManager().registerEvents(new fr.lolmc.listener.GameWorldMobListener(), this);
        getServer().getScheduler().runTaskLater(this, fr.lolmc.game.MinionManager::purgeAllWorlds, 100L);
        saveDefaultConfig();
        mergeMissingConfigKeys();
        updateChampionsYml();
        fr.lolmc.util.Balance.load();
        fr.lolmc.util.DebugLogger.init();

        playerStateKeeper = new fr.lolmc.manager.PlayerStateKeeper(this);
        getServer().getPluginManager().registerEvents(playerStateKeeper, this);
        getServer().getPluginManager().registerEvents(deathCamera, this);
        initManagersAndListeners();
        registerCommands();
        if (getServer().getPluginManager().isPluginEnabled("BungeeTabListPlus")) {
            try { fr.lolmc.hook.BtlpHook.register(this); }
            catch (Throwable t) { getLogger().warning("[BTLP] Hook impossible : " + t); }
        }

        this.abilityPreview   = new fr.lolmc.ability.AbilityPreview();
        this.instanceManager  = new fr.lolmc.instance.InstanceManager(this);
        this.plantManager     = new fr.lolmc.game.PlantManager();
        this.minimapManager   = new fr.lolmc.game.MinimapManager();
        this.skinManager      = new fr.lolmc.manager.SkinManager();
        this.skinImporter     = new fr.lolmc.manager.SkinImporter(this);
        // Bridge cross-serveur (BungeeCord)
        this.bridgeManager = new fr.lolmc.bridge.BridgeManager(this);

        getLogger().info("LoL MC activé — " + championManager.getAllChampions().size() + " champions + boutique chargés.");
    }

    /**
     * Bootstrap complet du plugin.
     * Ordre de dépendance strict :
     *   Core → Money → Map/Game → Shop → Queue → Listeners → Commands
     */
    private void initManagersAndListeners() {
        initCoreManagers();
    }

    private void initCoreManagers() {
        // ── Core (sans dépendances) ────────────────────────────────────
        championManager = new ChampionManager();
        flashManager = new FlashManager();
        hotbarManager = new HotbarManager();
        teamManager = new TeamManager();
        wardManager = new WardManager(teamManager);
        partyManager = new PartyManager();
        matchmakingManager = new MatchmakingManager(partyManager, teamManager);

        // ── Money (dépend de rien) ─────────────────────────────────────
        shopGUI   = new ShopGUI();
        goldManager = new GoldManager();
        ccManager = new fr.lolmc.game.CCManager();

        chunkLoaderManager = new ChunkLoaderManager();
        chunkLoaderManager.runTaskTimer(this, 0L, 20L);
        // ── Map/Game (dépend de goldManager) ──────────────────────────
        SchematicManager schematicManager = new SchematicManager(this);
        mapManager = new MapManager(schematicManager);
        minionManager = new MinionManager();
        turretManager = new TurretManager(mapManager, championManager, teamManager);
        roadManager = new RoadManager();
        roadManager.applyToMinionManager();
        deathRecapManager = new DeathRecapManager();
        tabScoreboardManager = new TabScoreboardManager();
        forfeitManager = new ForfeitManager();
        afkManager = new fr.lolmc.game.AfkManager();
        getServer().getPluginManager().registerEvents(afkManager, this);
        aggroManager = new fr.lolmc.game.AggroManager();
        featManager = new FeatManager();
        rewardManager = new RewardManager(championManager, goldManager);
        jungleManager = new JungleManager();
        bushManager = new BushManager(teamManager);
        new MonsterAbilities();
        databaseManager = new DatabaseManager();
        databaseManager.init();
        rankedManager = new RankedManager(databaseManager);
        apiServer = new ApiServer(databaseManager);
        apiServer.start();
        gameManager = new GameManager();
        baseManager = new BaseManager();
        fogOfWarManager = new FogOfWarManager(teamManager);
        shopNpcManager = new ShopNpcManager();
        getServer().getPluginManager().registerEvents(shopNpcManager, this);
        autoAttackManager = new AutoAttackManager();
        announcementManager = new AnnouncementManager();
        summonerSpellManager = new SummonerSpellManager();
        runeManager = new RuneManager();
        champSelectManager = new ChampSelectManager();
        champSelectGUI = new ChampSelectGUI();
        getServer().getPluginManager().registerEvents(champSelectGUI, this);
        runeGUI = new RuneGUI();
        getServer().getPluginManager().registerEvents(runeGUI, this);
        roleQueueManager = new RoleQueueManager();
        preGameGUI = new PreGameGUI();
        getServer().getPluginManager().registerEvents(preGameGUI, this);
        matchScoreboard = new MatchScoreboard();
        endGameRecap = new fr.lolmc.game.EndGameRecap();
        getServer().getPluginManager().registerEvents(endGameRecap, this);
        getServer().getPluginManager().registerEvents(new fr.lolmc.listener.MonsterPassiveListener(), this);
        getServer().getPluginManager().registerEvents(new fr.lolmc.game.HeraldRodeo(), this);
        getServer().getPluginManager().registerEvents(bushManager, this);
        // ── Shop/Passifs (dépend de goldManager + championManager) ────
        hudManager = new HUDManager(championManager);
        shopListener = new ShopListener(shopGUI, championManager, goldManager, hudManager);
        passiveManager = new PassiveManager(championManager, hudManager, shopListener);
        consumableManager = new ConsumableManager(championManager, hudManager);

        ItemRegistry.ensureLoaded();
        this.headManager = new HeadManager(this);
        this.storeManager = new fr.lolmc.store.StoreManager(this);
        this.storeGUI = new fr.lolmc.store.StoreGUI(this, storeManager);
        getServer().getPluginManager().registerEvents(storeGUI, this);
        this.championGUI = new ChampionGUI(championManager, headManager);
        GUIListener guiListener = new GUIListener(championGUI, championManager, headManager, hudManager);

        // ── Listeners (dépend de tout) ─────────────────────────────────
        abilityListener = new AbilityListener(championManager);
        getServer().getPluginManager().registerEvents(abilityListener, this);
        getServer().getPluginManager().registerEvents(new HealthListener(championManager, hudManager), this);
        getServer().getPluginManager().registerEvents(shopListener, this);
        getServer().getPluginManager().registerEvents(guiListener, this);
    }

    /** Associe une commande déclarée dans plugin.yml à son exécuteur (et à son auto-complétion). */
    private void bindCommand(String name, org.bukkit.command.CommandExecutor executor) {
        var command = getCommand(name);
        if (command == null) {
            getLogger().warning("Commande /" + name + " absente de plugin.yml : ignorée.");
            return;
        }
        command.setExecutor(executor);
        if (executor instanceof org.bukkit.command.TabCompleter completer) command.setTabCompleter(completer);
    }

    /** Branche les commandes (/champion, /shop, /lol, ...) et les derniers ecouteurs. */
    private void registerCommands() {
        // Seules deux commandes : /lol (joueurs) et /lola (admins)
        var lolCmd = new LolCommand(mapManager, roadManager);
        var cmdL = getCommand("l");
        if (cmdL != null) {
            cmdL.setExecutor(lolCmd);
            cmdL.setTabCompleter(lolCmd);
        }
        bindCommand("lol", new fr.lolmc.listener.StoreCommand(this));
        var cmdLola = getCommand("lola");
        if (cmdLola != null) {
            cmdLola.setExecutor(lolCmd);
            cmdLola.setTabCompleter(lolCmd);
        }
        getServer().getPluginManager().registerEvents(lolCmd, this);

        // Commandes joueur autonomes (raccourcis de /l). /team est indispensable :
        // ChatListener s'en sert pour acheminer le chat d'équipe.
        var playerCmds = new fr.lolmc.listener.PlayerCommands();
        for (String name : new String[]{"recall", "roles", "pick", "spell", "lock", "ping", "runes", "t", "a"}) { // "lobby" et "play" sont des alias de "roles"
            bindCommand(name, playerCmds);
        }
        var partyCmd = new fr.lolmc.listener.PartyCommand(partyManager, matchmakingManager);
        bindCommand("party", partyCmd);
        bindCommand("queue", partyCmd);
        teamCommand = new fr.lolmc.listener.TeamCommand(teamManager);
        bindCommand("team", teamCommand);
        bindCommand("shop", new fr.lolmc.listener.ShopCommand(shopGUI, championManager, goldManager));
        bindCommand("champion", new fr.lolmc.listener.ChampionCommand(championManager, championGUI));

        structureDamageListener = new fr.lolmc.listener.StructureDamageListener(mapManager, championManager, teamManager);
        getServer().getPluginManager().registerEvents(structureDamageListener, this);
        getServer().getPluginManager().registerEvents(new fr.lolmc.listener.ChatListener(), this);
        entityDeathListener = new EntityDeathListener(championManager);
        getServer().getPluginManager().registerEvents(entityDeathListener, this);
    }

    /**
     * Ajoute à config.yml les clés manquantes (valeurs par défaut du jar) sans toucher
     * aux valeurs déjà présentes. Utile après une mise à jour du plugin.
     */
    private void mergeMissingConfigKeys() {
        try {
            var cfg = getConfig();
            var defaults = cfg.getDefaults();
            if (defaults == null) return;
            int added = 0;
            for (String key : defaults.getKeys(true)) {
                if (!cfg.isSet(key) && !defaults.isConfigurationSection(key)) added++;
            }
            if (added == 0) return;
            cfg.options().copyDefaults(true);
            saveConfig();
            getLogger().info("config.yml : " + added + " clé(s) manquante(s) ajoutée(s) avec la valeur par défaut.");
        } catch (Exception e) {
            getLogger().warning("Fusion de config.yml impossible : " + e.getMessage());
        }
    }

    /**
     * Installe champions.yml, ou le remplace si celui du serveur est d'une version plus ancienne
     * que celui du plugin (l'ancien est sauvegardé). Avant, saveResource(..., false) ne
     * remplaçait jamais un fichier existant : les valeurs corrigées n'arrivaient pas en jeu.
     */
    private void updateChampionsYml() {
        java.io.File file = new java.io.File(getDataFolder(), "champions.yml");
        if (!file.exists()) { saveResource("champions.yml", false); return; }
        try (var in = getResource("champions.yml")) {
            if (in == null) return;
            var bundled = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
            int jarVersion = bundled.getInt("version", 0);
            int current = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file).getInt("version", 0);
            if (current >= jarVersion) return;
            java.io.File backup = new java.io.File(getDataFolder(), "champions.yml.v" + current + ".bak");
            java.nio.file.Files.copy(file.toPath(), backup.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            saveResource("champions.yml", true);
            getLogger().warning("champions.yml mis à jour (version " + current + " → " + jarVersion
                    + "). Ancien fichier sauvegardé : " + backup.getName());
        } catch (Exception e) {
            getLogger().warning("Mise à jour de champions.yml impossible : " + e.getMessage());
        }
    }

    @Override
    public void onDisable() {
        fr.lolmc.game.MinionManager.purgeAllWorlds();
        // ── 1. Arrêt du runtime de partie (si en cours) ─────────────────────
        if (gameManager != null && gameManager.isRunning()) gameManager.stopGame();
        if (minionManager != null) minionManager.stopWaves();
        if (jungleManager != null) jungleManager.stopJungle();
        if (turretManager != null) turretManager.stopTasks();
        if (passiveManager != null) passiveManager.stopTasks();
        if (gameManager != null) gameManager.stopSystems();
        if (afkManager != null) afkManager.stop();
        // ── 2. Nettoyage des états par joueur ────────────────────────────────
        if (passiveManager != null) passiveManager.cleanupAll();
        if (shopListener != null) shopListener.cleanupAll();
        fr.lolmc.util.ChampionStateReset.resetAll();
        // ── 3. Chunks + services externes ───────────────────────────────────
        if (chunkLoaderManager != null) chunkLoaderManager.clearAllForcedChunks();
        // Instances avant la base : leur arrêt peut encore écrire des résultats
        if (instanceManager != null) instanceManager.shutdownAll();
        if (apiServer != null) apiServer.stop();
        if (databaseManager != null) databaseManager.close();
        if (abilityPreview != null) abilityPreview.stopAll();
        if (bridgeManager != null) bridgeManager.disable();
        fr.lolmc.util.DebugLogger.close();
        getLogger().info("LoL MC désactivé.");
    }

    public static LolPlugin getInstance() { return instance; }
    public fr.lolmc.manager.PlayerStateKeeper getPlayerStateKeeper() { return playerStateKeeper; }
    public fr.lolmc.game.DeathCamera getDeathCamera() { return deathCamera; }
    public ChampionManager getChampionManager() { return championManager; }
    public HUDManager getHUDManager()           { return hudManager; }
    public ShopGUI getShopGUI()                 { return shopGUI; }
    public GoldManager getGoldManager()         { return goldManager; }
    public fr.lolmc.game.CCManager getCCManager()   { return ccManager; }
    public ShopListener getShopListener()       { return shopListener; }
    public PassiveManager getPassiveManager()   { return passiveManager; }
    public ConsumableManager getConsumableManager() { return consumableManager; }
    public HotbarManager getHotbarManager()     { return hotbarManager; }
    public FlashManager getFlashManager()       { return flashManager; }
    public TeamManager getTeamManager()         { return teamManager; }
    public fr.lolmc.listener.TeamCommand getTeamCommand() { return teamCommand; }
    public WardManager getWardManager()         { return wardManager; }
    public PartyManager getPartyManager()       { return partyManager; }
    public MatchmakingManager getMatchmakingManager() { return matchmakingManager; }
    public MapManager getMapManager()           { return mapManager; }
    public TurretManager getTurretManager()     { return turretManager; }
    public MinionManager getMinionManager()     { return minionManager; }
    public RoadManager getRoadManager()         { return roadManager; }
    public DeathRecapManager getDeathRecapManager()  { return deathRecapManager; }
    public TabScoreboardManager getTabScoreboard()    { return tabScoreboardManager; }
    public ForfeitManager getForfeitManager()          { return forfeitManager; }
    public fr.lolmc.game.AfkManager getAfkManager()    { return afkManager; }
    public fr.lolmc.game.EndGameRecap getEndGameRecap() { return endGameRecap; }
    public fr.lolmc.game.AggroManager getAggroManager() { return aggroManager; }
    public FeatManager getFeatManager()          { return featManager; }
    public RewardManager getRewardManager()     { return rewardManager; }
    public JungleManager getJungleManager()     { return jungleManager; }
    public BushManager getBushManager()         { return bushManager; }
    public GameManager getGameManager()         { return gameManager; }
    public BaseManager getBaseManager()         { return baseManager; }
    public FogOfWarManager getFogOfWarManager() { return fogOfWarManager; }
    public ShopNpcManager getShopNpcManager()   { return shopNpcManager; }
    public AutoAttackManager getAutoAttackManager() { return autoAttackManager; }
    public fr.lolmc.listener.StructureDamageListener getStructureDamageListener() { return structureDamageListener; }
    public AnnouncementManager getAnnouncementManager() { return announcementManager; }
    public SummonerSpellManager getSummonerSpellManager() { return summonerSpellManager; }
    public RuneManager getRuneManager()         { return runeManager; }
    public ChampSelectManager getChampSelectManager() { return champSelectManager; }
    public ChampSelectGUI getChampSelectGUI()   { return champSelectGUI; }
    public RuneGUI getRuneGUI()                 { return runeGUI; }
    public RoleQueueManager getRoleQueueManager() { return roleQueueManager; }
    public PreGameGUI getPreGameGUI()           { return preGameGUI; }
    public MatchScoreboard getMatchScoreboard() { return matchScoreboard; }
    public DatabaseManager getDatabaseManager() { return databaseManager; }
    public RankedManager getRankedManager()     { return rankedManager; }

    public AbilityListener getAbilityListener() { return abilityListener; }
    public EntityDeathListener getEntityDeathListener() { return entityDeathListener; }

    public fr.lolmc.bridge.BridgeManager getBridgeManager() { return bridgeManager; }

    public fr.lolmc.ability.AbilityPreview getAbilityPreview() { return abilityPreview; }
    public fr.lolmc.instance.InstanceManager getInstanceManager() { return instanceManager; }
    public fr.lolmc.game.PlantManager getPlantManager()           { return plantManager; }
    public fr.lolmc.game.MinimapManager getMinimapManager()       { return minimapManager; }
    public fr.lolmc.manager.SkinManager getSkinManager()          { return skinManager; }
    public fr.lolmc.manager.SkinImporter getSkinImporter()        { return skinImporter; }
    public HeadManager getHeadManager()                           { return headManager; }
    public fr.lolmc.store.StoreManager getStoreManager()          { return storeManager; }
    public fr.lolmc.store.StoreGUI getStoreGUI()                  { return storeGUI; }
}