package fr.lolmc.champion.skin;

import org.bukkit.Material;

import java.util.*;

/**
 * Registre de tous les skins disponibles. Les images fournies (ressources skins/) sont des
 * personnages originaux ; l'identifiant sert de nom de fichier et de permission.
 * Ajouter un skin :
 *   register(new ChampionSkin("steel_legion", "garen", "Gardien d'hiver",
 *       1, Material.IRON_CHESTPLATE, "lolmc.skin.garen.steel_legion"));
 * Le skin de base (skinNumber=0, permission=null) est toujours enregistré
 * automatiquement pour chaque champion.
 */
public class SkinRegistry {

    // championId → liste ordonnée de skins (base en premier)
    private static final Map<String, List<ChampionSkin>> registry = new LinkedHashMap<>();

    static {
        // ── TOP ──────────────────────────────────────────────────
        base("garen",       "Garen",        Material.IRON_SWORD);
        register("commando",     "garen", "Gardien d'automne",         1, Material.IRON_SWORD,       null);
        register("steel_legion", "garen", "Gardien d'hiver",   2, Material.IRON_CHESTPLATE,  "lolmc.skin.garen.steel_legion");
        register("demacia_vice", "garen", "Gardien des coraux",     3, Material.PINK_DYE,          "lolmc.skin.garen.demacia_vice");

        base("darius",      "Darius",       Material.IRON_AXE);
        register("god_king",     "darius","Forgeron royal",          1, Material.GOLDEN_AXE,        "lolmc.skin.darius.god_king");
        register("academy",      "darius","Forgeron de la tempête",          2, Material.LEATHER_HELMET,    null);

        base("malphite",    "Malphite",     Material.STONE);
        register("obsidian",     "malphite","Scaphandrier de la nuit étoilée",         1, Material.OBSIDIAN,          "lolmc.skin.malphite.obsidian");
        register("mecha",        "malphite","Scaphandrier des coraux",            2, Material.IRON_BLOCK,        "lolmc.skin.malphite.mecha");

        base("nasus",       "Nasus",        Material.GOLD_INGOT);
        register("infernal",     "nasus", "Horloger de braise",          1, Material.MAGMA_CREAM,        "lolmc.skin.nasus.infernal");
        register("dreadknight",  "nasus", "Horloger de cristal",2, Material.NETHERITE_HELMET,   "lolmc.skin.nasus.dreadknight");

        // ── JUNGLE ───────────────────────────────────────────────
        base("warwick",     "Warwick",      Material.BONE);
        register("firefang",     "warwick","Chasseur de braise",           1, Material.BLAZE_ROD,          "lolmc.skin.warwick.firefang");
        register("blood_moon",   "warwick","Chasseur de la nuit étoilée",      2, Material.SPIDER_EYE,         "lolmc.skin.warwick.blood_moon");

        base("amumu",       "Amumu",        Material.STRING);
        register("sad_robot",    "amumu", "Enfant de la tempête",      1, Material.COMPARATOR,          null);
        register("infernal",     "amumu", "Enfant des coraux",          2, Material.MAGMA_BLOCK,         "lolmc.skin.amumu.infernal");

        base("masteryi",    "Master Yi",    Material.GOLDEN_SWORD);
        register("project",      "masteryi","Danseur de cristal",          1, Material.CYAN_DYE,            "lolmc.skin.masteryi.project");
        register("blood_moon",   "masteryi","Danseur du printemps",     2, Material.RED_DYE,             "lolmc.skin.masteryi.blood_moon");

        base("leesin",      "Lee Sin",      Material.LEATHER_BOOTS);
        register("god_fist",     "leesin", "Boxeur royal",    1, Material.GOLDEN_BOOTS,        "lolmc.skin.leesin.god_fist");
        register("muay_thai",    "leesin", "Boxeur de braise",        2, Material.LEATHER_BOOTS,        null);

        // ── MID ──────────────────────────────────────────────────
        base("annie",       "Annie",        Material.BLAZE_POWDER);
        register("panda",        "annie",  "Dompteuse du printemps",            1, Material.BAMBOO,               null);
        register("hextech",      "annie",  "Dompteuse de cristal",          2, Material.CYAN_STAINED_GLASS,   "lolmc.skin.annie.hextech");
        register("frostfire",    "annie",  "Dompteuse d'hiver",         3, Material.PACKED_ICE,           "lolmc.skin.annie.frostfire");

        base("veigar",      "Veigar",       Material.DRAGON_BREATH);
        register("bad_santa",    "veigar", "Bibliothécaire d'hiver",1, Material.RED_DYE,              null);
        register("omega_squad",  "veigar", "Bibliothécaire de la nuit étoilée",  2, Material.NETHERITE_BLOCK,       "lolmc.skin.veigar.omega_squad");

        base("zed",         "Zed",          Material.NETHERITE_SWORD);
        register("project",      "zed",    "Marionnettiste de cristal",          1, Material.GRAY_DYE,             "lolmc.skin.zed.project");
        register("death_sworn",  "zed",    "Marionnettiste de braise",  2, Material.WITHER_ROSE,          "lolmc.skin.zed.death_sworn");

        base("yasuo",       "Yasuo",        Material.FEATHER);
        register("true_damage",  "yasuo",  "Cerf-voliste de la tempête",      1, Material.MUSIC_DISC_CAT,       "lolmc.skin.yasuo.true_damage");
        register("blood_moon",   "yasuo",  "Cerf-voliste de la nuit étoilée",     2, Material.RED_STAINED_GLASS,    "lolmc.skin.yasuo.blood_moon");

        // ── SUPPORT ──────────────────────────────────────────────
        base("morgana",     "Morgana",      Material.WITHER_ROSE);
        register("bewitching",   "morgana","Jardinière d'automne",      1, Material.ORANGE_DYE,           null);
        register("lunar_goddess","morgana","Jardinière de la nuit étoilée",    2, Material.LIGHT_BLUE_DYE,       "lolmc.skin.morgana.lunar_goddess");

        base("leona",       "Leona",        Material.SHIELD);
        register("solar_eclipse","leona",  "Gardienne de la nuit étoilée",  1, Material.GLOWSTONE_DUST,       "lolmc.skin.leona.solar_eclipse");
        register("pool_party",   "leona",  "Gardienne des coraux",       2, Material.SPONGE,               null);

        base("blitzcrank",  "Blitzcrank",   Material.PISTON);
        register("goalkeeper",   "blitzcrank","Pêcheur de la tempête", 1, Material.YELLOW_DYE,           null);
        register("witch_craft",  "blitzcrank","Pêcheur de braise",    2, Material.CAULDRON,             "lolmc.skin.blitzcrank.witch_craft");

        base("janna",       "Janna",        Material.PHANTOM_MEMBRANE);
        register("hextech",      "janna",  "Aéronaute de cristal",          1, Material.CYAN_DYE,             "lolmc.skin.janna.hextech");
        register("medieval",     "janna",  "Aéronaute royale",        2, Material.WHITE_DYE,            null);

        // ── ADC ──────────────────────────────────────────────────
        base("ashe",        "Ashe",         Material.BOW);
        register("queen",        "ashe",   "Éclaireuse royale",            1, Material.GOLD_NUGGET,          null);
        register("project",      "ashe",   "Éclaireuse des coraux",          2, Material.CYAN_STAINED_GLASS,   "lolmc.skin.ashe.project");
        register("cosmic",       "ashe",   "Éclaireuse de la nuit étoilée",         3, Material.NETHER_STAR,          "lolmc.skin.ashe.cosmic");

        base("sivir",       "Sivir",        Material.GOLDEN_HOE);
        register("huntress",     "sivir",  "Lanceuse d'automne",      1, Material.GOLDEN_HOE,           null);
        register("snow_day",     "sivir",  "Lanceuse d'hiver",    2, Material.SNOWBALL,             "lolmc.skin.sivir.snow_day");

        base("jinx",        "Jinx",         Material.CROSSBOW);
        register("star_guardian","jinx",   "Artificière de la nuit étoilée", 1, Material.PINK_DYE,        "lolmc.skin.jinx.star_guardian");
        register("arcane",       "jinx",   "Artificière du printemps",           2, Material.NETHER_BRICK,         "lolmc.skin.jinx.arcane");
        register("crime_city",   "jinx",   "Artificière royale",    3, Material.PURPLE_DYE,           "lolmc.skin.jinx.crime_city");

        base("missfortune", "Miss Fortune", Material.TIPPED_ARROW);
        register("cowgirl",      "missfortune","Postière d'automne",      1, Material.SADDLE,               null);
        register("pool_party",   "missfortune","Postière des coraux",    2, Material.TROPICAL_FISH,        "lolmc.skin.missfortune.pool_party");
        register("bullet_angel", "missfortune","Postière d'hiver",   3, Material.FEATHER,              "lolmc.skin.missfortune.bullet_angel");
    }

    static {
        // Skin de base des autres champions, puis leurs variantes
        for (var c : fr.lolmc.champion.ChampionCatalog.all())
            if (!registry.containsKey(c.id())) base(c.id(), c.create().get().getDisplayName(), c.icon());
        for (var s : SkinVariants.all()) registry.get(s.championId()).add(s);
    }

    // ── API ───────────────────────────────────────────────────────

    private static void base(String champId, String champName, Material icon) {
        register("base", champId, champName + " (Base)", 0, icon, null);
    }

    private static void register(String id, String champId, String name,
                                  int num, Material icon, String perm) {
        registry.computeIfAbsent(champId, _ -> new ArrayList<>())
            .add(new ChampionSkin(id, champId, name, num, icon, perm));
    }

    /** Tous les skins d'un champion accessibles à ce joueur. */
    public static List<ChampionSkin> getAccessible(String champId,
                                                    org.bukkit.entity.Player player) {
        return registry.getOrDefault(champId, List.of()).stream()
            .filter(s -> s.hasAccess(player))
            .toList();
    }

    /** Tous les skins d'un champion (pour affichage admin). */
    public static List<ChampionSkin> getAll(String champId) {
        return registry.getOrDefault(champId, List.of());
    }

    /** Skin de base d'un champion. */
    public static ChampionSkin getBase(String champId) {
        return registry.getOrDefault(champId, List.of()).stream()
            .filter(ChampionSkin::isBase).findFirst().orElse(null);
    }

    /** Récupère un skin par son ID. */
    public static ChampionSkin get(String champId, String skinId) {
        return registry.getOrDefault(champId, List.of()).stream()
            .filter(s -> s.id().equals(skinId)).findFirst().orElse(null);
    }

    /** True si ce champion a des skins au-delà du skin de base. */
    public static boolean hasSkins(String champId) {
        return registry.getOrDefault(champId, List.of()).size() > 1;
    }

    /** Toutes les permissions de skins (pour plugin.yml). */
    public static List<String> getAllPermissions() {
        return registry.values().stream()
            .flatMap(Collection::stream)
            .filter(s -> !s.isBase())
            .map(ChampionSkin::getPermission)
            .distinct().toList();
    }
}
