package fr.lolmc.champion;

import fr.lolmc.champion.base.BaseChampion;
import fr.lolmc.champion.impl.adc.*;
import fr.lolmc.champion.impl.jungle.*;
import fr.lolmc.champion.impl.mid.*;
import fr.lolmc.champion.impl.support.*;
import fr.lolmc.champion.impl.top.*;
import org.bukkit.Material;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Liste de tous les champions : création, icône et prix en boutique. Pour en ajouter un, écrire sa
 * classe, l'inscrire ici et ajouter sa permission dans plugin.yml ; les menus, la boutique et la
 * rotation gratuite le prennent en compte tout seuls.
 */
public final class ChampionCatalog {

    /** {@code price} : prix en IP de LoL fin 2016 (6300 pour les champions sortis depuis). */
    public record Entry(String id, Supplier<BaseChampion> create, Material icon, int price) {}

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

    static {
        // TOP
        add("aatrox", Aatrox::new, Material.NETHERITE_SWORD, 4800);
        add("ambessa", Ambessa::new, Material.IRON_CHAIN, 6300);
        add("camille", Camille::new, Material.SHEARS, 6300);
        add("chogath", ChoGath::new, Material.PRISMARINE_CRYSTALS, 1350);
        add("darius", Darius::new, Material.IRON_AXE, 4800);
        add("drmundo", DrMundo::new, Material.IRON_AXE, 1350);
        add("fiora", Fiora::new, Material.GOLDEN_SWORD, 4800);
        add("gangplank", Gangplank::new, Material.ORANGE_DYE, 3150);
        add("garen", Garen::new, Material.IRON_SWORD, 450);
        add("gnar", Gnar::new, Material.BONE, 6300);
        add("gwen", Gwen::new, Material.SHEARS, 6300);
        add("illaoi", Illaoi::new, Material.HEART_OF_THE_SEA, 6300);
        add("irelia", Irelia::new, Material.DIAMOND_SWORD, 4800);
        add("jax", Jax::new, Material.LANTERN, 1350);
        add("jayce", Jayce::new, Material.HEAVY_CORE, 4800);
        add("ksante", KSante::new, Material.STONE_AXE, 6300);
        add("kayle", Kayle::new, Material.GOLDEN_SWORD, 450);
        add("kennen", Kennen::new, Material.HEART_OF_THE_SEA, 4800);
        add("kled", Kled::new, Material.SADDLE, 6300);
        add("malphite", Malphite::new, Material.STONE, 1350);
        add("mordekaiser", Mordekaiser::new, Material.NETHERITE_CHESTPLATE, 1350);
        add("nasus", Nasus::new, Material.GOLD_INGOT, 1350);
        add("olaf", Olaf::new, Material.DIAMOND_AXE, 3150);
        add("ornn", Ornn::new, Material.ANVIL, 6300);
        add("poppy", Poppy::new, Material.MACE, 450);
        add("quinn", Quinn::new, Material.FEATHER, 6300);
        add("renekton", Renekton::new, Material.TURTLE_SCUTE, 4800);
        add("riven", Riven::new, Material.IRON_SWORD, 4800);
        add("rumble", Rumble::new, Material.FURNACE, 4800);
        add("sett", Sett::new, Material.LEATHER_CHESTPLATE, 6300);
        add("shen", Shen::new, Material.IRON_SWORD, 3150);
        add("singed", Singed::new, Material.POISONOUS_POTATO, 450);
        add("sion", Sion::new, Material.NETHERITE_AXE, 1350);
        add("tahmkench", TahmKench::new, Material.SLIME_BALL, 6300);
        add("teemo", Teemo::new, Material.RED_MUSHROOM, 1350);
        add("trundle", Trundle::new, Material.BLUE_ICE, 4800);
        add("tryndamere", Tryndamere::new, Material.IRON_SWORD, 1350);
        add("urgot", Urgot::new, Material.PISTON, 3150);
        add("volibear", Volibear::new, Material.LIGHTNING_ROD, 4800);
        add("yorick", Yorick::new, Material.IRON_SHOVEL, 4800);
        add("zaahen", Zaahen::new, Material.GOLDEN_SWORD, 6300);
        // JUNGLE
        add("amumu", Amumu::new, Material.STRING, 450);
        add("belveth", BelVeth::new, Material.ECHO_SHARD, 6300);
        add("briar", Briar::new, Material.REDSTONE, 6300);
        add("diana", Diana::new, Material.AMETHYST_SHARD, 4800);
        add("ekko", Ekko::new, Material.CLOCK, 6300);
        add("elise", Elise::new, Material.SPIDER_EYE, 4800);
        add("evelynn", Evelynn::new, Material.BLACK_DYE, 1350);
        add("fiddlesticks", Fiddlesticks::new, Material.WHEAT, 1350);
        add("gragas", Gragas::new, Material.BARREL, 3150);
        add("graves", Graves::new, Material.FIREWORK_ROCKET, 4800);
        add("hecarim", Hecarim::new, Material.IRON_HORSE_ARMOR, 4800);
        add("ivern", Ivern::new, Material.OAK_SAPLING, 6300);
        add("jarvaniv", JarvanIV::new, Material.TRIDENT, 4800);
        add("kayn", Kayn::new, Material.NETHERITE_HOE, 6300);
        add("khazix", KhaZix::new, Material.PURPLE_DYE, 4800);
        add("kindred", Kindred::new, Material.BOW, 6300);
        add("leesin", LeeSin::new, Material.LEATHER_BOOTS, 4800);
        add("lillia", Lillia::new, Material.PINK_PETALS, 6300);
        add("masteryi", MasterYi::new, Material.GOLDEN_SWORD, 450);
        add("naafiri", Naafiri::new, Material.WOLF_ARMOR, 6300);
        add("nidalee", Nidalee::new, Material.TRIDENT, 3150);
        add("nocturne", Nocturne::new, Material.COAL, 4800);
        add("nunu", Nunu::new, Material.SNOWBALL, 450);
        add("rammus", Rammus::new, Material.ARMADILLO_SCUTE, 1350);
        add("reksai", RekSai::new, Material.AMETHYST_CLUSTER, 6300);
        add("rengar", Rengar::new, Material.RABBIT_FOOT, 4800);
        add("sejuani", Sejuani::new, Material.ICE, 4800);
        add("shaco", Shaco::new, Material.FIREWORK_STAR, 3150);
        add("shyvana", Shyvana::new, Material.FIRE_CHARGE, 3150);
        add("skarner", Skarner::new, Material.AMETHYST_BLOCK, 4800);
        add("udyr", Udyr::new, Material.BLAZE_ROD, 1350);
        add("vi", Vi::new, Material.IRON_BLOCK, 6300);
        add("viego", Viego::new, Material.GHAST_TEAR, 6300);
        add("warwick", Warwick::new, Material.BONE, 450);
        add("wukong", Wukong::new, Material.STICK, 4800);
        add("xinzhao", XinZhao::new, Material.TRIDENT, 1350);
        add("zac", Zac::new, Material.SLIME_BLOCK, 6300);
        // MID
        add("ahri", Ahri::new, Material.PINK_DYE, 4800);
        add("akali", Akali::new, Material.IRON_HOE, 3150);
        add("akshan", Akshan::new, Material.TRIPWIRE_HOOK, 6300);
        add("anivia", Anivia::new, Material.PACKED_ICE, 3150);
        add("annie", Annie::new, Material.BLAZE_POWDER, 450);
        add("aurelionsol", AurelionSol::new, Material.NETHER_STAR, 6300);
        add("aurora", Aurora::new, Material.LIGHT_BLUE_DYE, 6300);
        add("azir", Azir::new, Material.SAND, 6300);
        add("brand", Brand::new, Material.MAGMA_CREAM, 4800);
        add("cassiopeia", Cassiopeia::new, Material.GREEN_DYE, 4800);
        add("corki", Corki::new, Material.FIREWORK_ROCKET, 3150);
        add("fizz", Fizz::new, Material.TROPICAL_FISH, 4800);
        add("galio", Galio::new, Material.CHISELED_STONE_BRICKS, 3150);
        add("heimerdinger", Heimerdinger::new, Material.REDSTONE_TORCH, 3150);
        add("hwei", Hwei::new, Material.PAINTING, 6300);
        add("karthus", Karthus::new, Material.WITHER_SKELETON_SKULL, 3150);
        add("kassadin", Kassadin::new, Material.ENDER_EYE, 3150);
        add("katarina", Katarina::new, Material.IRON_SWORD, 3150);
        add("leblanc", LeBlanc::new, Material.GOLD_NUGGET, 3150);
        add("lissandra", Lissandra::new, Material.SNOW_BLOCK, 6300);
        add("locke", Locke::new, Material.SOUL_LANTERN, 6300);
        add("lux", Lux::new, Material.END_ROD, 3150);
        add("malzahar", Malzahar::new, Material.PURPLE_CANDLE, 4800);
        add("mel", Mel::new, Material.GOLDEN_HELMET, 6300);
        add("neeko", Neeko::new, Material.LILY_PAD, 6300);
        add("orianna", Orianna::new, Material.CLOCK, 4800);
        add("qiyana", Qiyana::new, Material.EMERALD, 6300);
        add("ryze", Ryze::new, Material.WRITTEN_BOOK, 450);
        add("swain", Swain::new, Material.BLACK_BANNER, 4800);
        add("sylas", Sylas::new, Material.IRON_CHAIN, 6300);
        add("syndra", Syndra::new, Material.MAGENTA_DYE, 4800);
        add("taliyah", Taliyah::new, Material.COBBLESTONE, 6300);
        add("talon", Talon::new, Material.IRON_SWORD, 4800);
        add("twistedfate", TwistedFate::new, Material.PAPER, 1350);
        add("veigar", Veigar::new, Material.DRAGON_BREATH, 1350);
        add("velkoz", VelKoz::new, Material.ENDER_PEARL, 6300);
        add("vex", Vex::new, Material.GRAY_DYE, 6300);
        add("viktor", Viktor::new, Material.COPPER_INGOT, 4800);
        add("vladimir", Vladimir::new, Material.REDSTONE_BLOCK, 4800);
        add("xerath", Xerath::new, Material.LAPIS_LAZULI, 4800);
        add("yasuo", Yasuo::new, Material.FEATHER, 6300);
        add("yone", Yone::new, Material.NETHERITE_SWORD, 6300);
        add("zed", Zed::new, Material.NETHERITE_SWORD, 6300);
        add("ziggs", Ziggs::new, Material.TNT, 4800);
        add("zoe", Zoe::new, Material.CAKE, 6300);
        // SUPPORT
        add("alistar", Alistar::new, Material.LEATHER, 1350);
        add("bard", Bard::new, Material.NOTE_BLOCK, 6300);
        add("blitzcrank", Blitzcrank::new, Material.PISTON, 3150);
        add("braum", Braum::new, Material.SHIELD, 6300);
        add("janna", Janna::new, Material.PHANTOM_MEMBRANE, 1350);
        add("karma", Karma::new, Material.EMERALD, 3150);
        add("leona", Leona::new, Material.SHIELD, 4800);
        add("lulu", Lulu::new, Material.PINK_TULIP, 4800);
        add("maokai", Maokai::new, Material.OAK_LOG, 4800);
        add("milio", Milio::new, Material.CAMPFIRE, 6300);
        add("morgana", Morgana::new, Material.WITHER_ROSE, 1350);
        add("nami", Nami::new, Material.PRISMARINE_SHARD, 6300);
        add("nautilus", Nautilus::new, Material.IRON_CHAIN, 4800);
        add("pantheon", Pantheon::new, Material.IRON_SPEAR, 3150);
        add("pyke", Pyke::new, Material.IRON_SWORD, 6300);
        add("rakan", Rakan::new, Material.RED_DYE, 6300);
        add("rell", Rell::new, Material.IRON_HORSE_ARMOR, 6300);
        add("renata", Renata::new, Material.POTION, 6300);
        add("senna", Senna::new, Material.SOUL_TORCH, 6300);
        add("seraphine", Seraphine::new, Material.AMETHYST_SHARD, 6300);
        add("sona", Sona::new, Material.JUKEBOX, 3150);
        add("soraka", Soraka::new, Material.GLOW_BERRIES, 450);
        add("taric", Taric::new, Material.DIAMOND, 1350);
        add("thresh", Thresh::new, Material.SOUL_LANTERN, 6300);
        add("yuumi", Yuumi::new, Material.BOOK, 6300);
        add("zilean", Zilean::new, Material.CLOCK, 1350);
        add("zyra", Zyra::new, Material.VINE, 4800);
        // ADC
        add("aphelios", Aphelios::new, Material.AMETHYST_SHARD, 6300);
        add("ashe", Ashe::new, Material.BOW, 450);
        add("caitlyn", Caitlyn::new, Material.SPYGLASS, 4800);
        add("draven", Draven::new, Material.IRON_AXE, 4800);
        add("ezreal", Ezreal::new, Material.GLOWSTONE_DUST, 4800);
        add("jhin", Jhin::new, Material.FIREWORK_STAR, 6300);
        add("jinx", Jinx::new, Material.CROSSBOW, 6300);
        add("kaisa", KaiSa::new, Material.PURPLE_CONCRETE, 6300);
        add("kalista", Kalista::new, Material.TRIDENT, 6300);
        add("kogmaw", KogMaw::new, Material.SLIME_BALL, 4800);
        add("lucian", Lucian::new, Material.LIGHT_BLUE_CONCRETE, 6300);
        add("missfortune", MissFortune::new, Material.TIPPED_ARROW, 3150);
        add("nilah", Nilah::new, Material.LIGHT_BLUE_BANNER, 6300);
        add("samira", Samira::new, Material.GUNPOWDER, 6300);
        add("sivir", Sivir::new, Material.GOLDEN_HOE, 450);
        add("smolder", Smolder::new, Material.BLAZE_POWDER, 6300);
        add("tristana", Tristana::new, Material.TNT, 1350);
        add("twitch", Twitch::new, Material.POISONOUS_POTATO, 3150);
        add("varus", Varus::new, Material.SPECTRAL_ARROW, 4800);
        add("vayne", Vayne::new, Material.CROSSBOW, 4800);
        add("xayah", Xayah::new, Material.PURPLE_GLAZED_TERRACOTTA, 6300);
        add("yunara", Yunara::new, Material.WHITE_DYE, 6300);
        add("zeri", Zeri::new, Material.LIGHTNING_ROD, 6300);
    }

    private ChampionCatalog() {}

    private static void add(String id, Supplier<BaseChampion> create, Material icon, int price) {
        ENTRIES.put(id, new Entry(id, create, icon, price));
    }

    public static Collection<Entry> all() { return ENTRIES.values(); }

    /** Fiche d'un champion, ou null s'il est inconnu. */
    public static Entry get(String id) { return id == null ? null : ENTRIES.get(id.toLowerCase(java.util.Locale.ROOT)); }
}
