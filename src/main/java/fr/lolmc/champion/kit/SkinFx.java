package fr.lolmc.champion.kit;

import fr.lolmc.LolPlugin;
import fr.lolmc.champion.skin.ChampionSkin;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Apparence des sorts selon le skin porté. Purement esthétique : seuls les blocs, les objets
 * affichés et quelques sons changent ; dégâts, portées, tailles et délais sont ceux du sort.
 * Chaque skin a un thème ; les effets créés pendant un sort (et par ses {@link EffectTask})
 * passent par {@link #block} et {@link #item}, qui remplacent la matière d'origine.
 */
public final class SkinFx {

    private SkinFx() {}

    /**
     * Matières d'un thème, du plus sombre au plus clair.
     * @param glass trois verres teintés (zones, rayons, boucliers)
     * @param solid trois blocs pleins (modèles, piques, débris)
     * @param glow  remplace les blocs lumineux
     * @param decor débris propres au thème
     * @param items remplace les objets « magiques » (boule de feu, étoile, perle…)
     * @param tier  matière des armes affichées, ou null pour garder celle d'origine
     */
    public record Theme(String id, Material[] glass, Material[] solid, Material glow, Material[] decor, Material[] items,
                        String tier, Sound cast, float pitch, Map<Material, Material> cache) {}

    private static Material[] m(Material... l) { return l; }
    private static final Map<String, Theme> THEMES = new HashMap<>();
    private static void theme(String id, Material[] glass, Material[] solid, Material glow, Material[] decor, Material[] items,
                              String tier, Sound cast, double pitch) {
        THEMES.put(id, new Theme(id, glass, solid, glow, decor, items, tier, cast, (float) pitch, new HashMap<>()));
    }
    static {
        theme("hiver", m(Material.BLUE_STAINED_GLASS, Material.LIGHT_BLUE_STAINED_GLASS, Material.WHITE_STAINED_GLASS),
                m(Material.BLUE_ICE, Material.PACKED_ICE, Material.SNOW_BLOCK), Material.SEA_LANTERN,
                m(Material.SNOW_BLOCK, Material.ICE), m(Material.SNOWBALL, Material.PRISMARINE_CRYSTALS), "DIAMOND", Sound.BLOCK_POWDER_SNOW_BREAK, 1.3);
        theme("braise", m(Material.RED_STAINED_GLASS, Material.ORANGE_STAINED_GLASS, Material.YELLOW_STAINED_GLASS),
                m(Material.POLISHED_BLACKSTONE, Material.MAGMA_BLOCK, Material.ORANGE_CONCRETE), Material.SHROOMLIGHT,
                m(Material.MAGMA_BLOCK, Material.NETHERRACK), m(Material.FIRE_CHARGE, Material.BLAZE_POWDER), "NETHERITE", Sound.ITEM_FIRECHARGE_USE, 1.5);
        theme("nuit", m(Material.BLUE_STAINED_GLASS, Material.PURPLE_STAINED_GLASS, Material.WHITE_STAINED_GLASS),
                m(Material.OBSIDIAN, Material.LAPIS_BLOCK, Material.QUARTZ_BLOCK), Material.PEARLESCENT_FROGLIGHT,
                m(Material.LAPIS_BLOCK, Material.SEA_LANTERN), m(Material.NETHER_STAR, Material.ENDER_PEARL), "NETHERITE", Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7);
        theme("printemps", m(Material.LIME_STAINED_GLASS, Material.PINK_STAINED_GLASS, Material.WHITE_STAINED_GLASS),
                m(Material.MOSS_BLOCK, Material.CHERRY_LEAVES, Material.CHERRY_PLANKS), Material.VERDANT_FROGLIGHT,
                m(Material.CHERRY_LEAVES, Material.FLOWERING_AZALEA_LEAVES), m(Material.PINK_TULIP, Material.PINK_PETALS), "COPPER", Sound.BLOCK_CHERRY_LEAVES_BREAK, 1.2);
        theme("royal", m(Material.PURPLE_STAINED_GLASS, Material.YELLOW_STAINED_GLASS, Material.WHITE_STAINED_GLASS),
                m(Material.PURPLE_CONCRETE, Material.GOLD_BLOCK, Material.QUARTZ_BLOCK), Material.OCHRE_FROGLIGHT,
                m(Material.GOLD_BLOCK, Material.RAW_GOLD_BLOCK), m(Material.GOLD_INGOT, Material.GLOWSTONE_DUST), "GOLDEN", Sound.BLOCK_BELL_USE, 1.8);
        theme("corail", m(Material.CYAN_STAINED_GLASS, Material.PINK_STAINED_GLASS, Material.LIGHT_BLUE_STAINED_GLASS),
                m(Material.TUBE_CORAL_BLOCK, Material.BRAIN_CORAL_BLOCK, Material.HORN_CORAL_BLOCK), Material.SEA_LANTERN,
                m(Material.FIRE_CORAL_BLOCK, Material.BUBBLE_CORAL_BLOCK, Material.HORN_CORAL_BLOCK), m(Material.TROPICAL_FISH, Material.NAUTILUS_SHELL), "DIAMOND", Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 1.7);
        theme("automne", m(Material.BROWN_STAINED_GLASS, Material.ORANGE_STAINED_GLASS, Material.YELLOW_STAINED_GLASS),
                m(Material.DARK_OAK_PLANKS, Material.PUMPKIN, Material.HAY_BLOCK), Material.SHROOMLIGHT,
                m(Material.PUMPKIN, Material.HAY_BLOCK), m(Material.HONEYCOMB, Material.SWEET_BERRIES), "COPPER", Sound.BLOCK_AZALEA_LEAVES_BREAK, 0.7);
        theme("tempete", m(Material.GRAY_STAINED_GLASS, Material.LIGHT_BLUE_STAINED_GLASS, Material.YELLOW_STAINED_GLASS),
                m(Material.POLISHED_DEEPSLATE, Material.LIGHT_GRAY_CONCRETE, Material.YELLOW_CONCRETE), Material.OCHRE_FROGLIGHT,
                m(Material.LIGHT_GRAY_CONCRETE, Material.YELLOW_CONCRETE), m(Material.WIND_CHARGE, Material.LIGHTNING_ROD), "IRON", Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.9);
        theme("cristal", m(Material.PURPLE_STAINED_GLASS, Material.MAGENTA_STAINED_GLASS, Material.PINK_STAINED_GLASS),
                m(Material.CRYING_OBSIDIAN, Material.AMETHYST_BLOCK, Material.CALCITE), Material.PEARLESCENT_FROGLIGHT,
                m(Material.AMETHYST_BLOCK, Material.CALCITE), m(Material.AMETHYST_SHARD, Material.AMETHYST_CLUSTER), "DIAMOND", Sound.BLOCK_AMETHYST_CLUSTER_BREAK, 1.2);
        theme("panda", m(Material.GREEN_STAINED_GLASS, Material.LIME_STAINED_GLASS, Material.WHITE_STAINED_GLASS),
                m(Material.MOSS_BLOCK, Material.BAMBOO_BLOCK, Material.BAMBOO_MOSAIC), Material.FLOWERING_AZALEA_LEAVES,
                m(Material.AZALEA_LEAVES, Material.BAMBOO_BLOCK), m(Material.BAMBOO, Material.FERN), "COPPER", Sound.BLOCK_BAMBOO_BREAK, 0.9);
    }

    // ══ Skin porté ════════════════════════════════════════════════

    private record Worn(String champion, Theme theme) {}
    private static final Map<UUID, Worn> WORN = new HashMap<>();

    /** Thème d'un skin (null : apparence d'origine). Les 20 premiers champions se lisent sur le nom du skin. */
    static Theme themeOf(ChampionSkin skin) {
        if (skin == null || skin.skinNumber() == 0) return null;
        if (skin.championId().equals("annie") && skin.id().equals("panda")) return THEMES.get("panda");
        String n = skin.displayName();
        String id = n.endsWith("d'hiver") ? "hiver" : n.endsWith("de braise") ? "braise" : n.endsWith("de la nuit étoilée") ? "nuit"
                : n.endsWith("du printemps") ? "printemps" : n.endsWith("royal") || n.endsWith("royale") ? "royal" : n.endsWith("des coraux") ? "corail"
                : n.endsWith("d'automne") ? "automne" : n.endsWith("de la tempête") ? "tempete" : n.endsWith("de cristal") ? "cristal" : skin.id();
        return THEMES.get(id);
    }
    /** Le joueur porte ce skin : ses sorts prennent son thème. */
    public static void wear(UUID player, String championId, String skinId) {
        Theme t = skinId == null ? null : fr.lolmc.champion.skin.SkinRegistry.getAll(championId).stream()
                .filter(s -> s.id().equals(skinId)).findFirst().map(SkinFx::themeOf).orElse(null);
        if (t == null) { WORN.remove(player); return; }
        if (COLOR_MATTERS.contains(championId)) // même thème, matières d'origine
            t = new Theme(t.id(), null, null, null, t.decor(), t.items(), t.tier(), t.cast(), t.pitch(), new HashMap<>());
        WORN.put(player, new Worn(championId, t));
    }
    public static void remove(UUID player) { WORN.remove(player); }
    private static Theme worn(Player p) {
        Worn w = WORN.get(p.getUniqueId());
        if (w == null) return null;
        var cm = LolPlugin.getInstance().getChampionManager();
        return cm.hasChampion(p) && cm.getChampion(p).getId().equals(w.champion()) ? w.theme() : null;
    }

    // ══ Contexte ══════════════════════════════════════════════════

    private static Theme current;
    static Theme current() { return current; }
    static void in(Theme theme, Runnable r) {
        Theme before = current; current = theme;
        try { r.run(); } finally { current = before; }
    }
    /** Exécute {@code r} avec l'apparence du skin porté par {@code p}. */
    public static void as(Player p, Runnable r) { in(worn(p), r); }
    /** Exécute {@code s} sans changer les matières (modèle dessiné exprès pour un thème). */
    static <T> T raw(Supplier<T> s) {
        Theme before = current; current = null;
        try { return s.get(); } finally { current = before; }
    }
    /** Le sort en cours est-il lancé avec ce thème ? */
    public static boolean is(String id) { return current != null && current.id().equals(id); }
    public static boolean themed() { return current != null; }

    // ══ Matières ══════════════════════════════════════════════════

    /** Champions dont les couleurs informent (carte, élément, arme, posture) : seuls les débris et les sons changent. */
    private static final Set<String> COLOR_MATTERS = Set.of("twistedfate", "qiyana", "aphelios", "udyr", "hwei", "kayn");

    private static final Set<Material> GLOW = Set.of(Material.SEA_LANTERN, Material.SHROOMLIGHT, Material.GLOWSTONE, Material.MAGMA_BLOCK,
            Material.REDSTONE_BLOCK, Material.PEARLESCENT_FROGLIGHT, Material.OCHRE_FROGLIGHT, Material.VERDANT_FROGLIGHT);
    private static final Set<Material> CLEAR = Set.of(Material.GLASS, Material.TINTED_GLASS, Material.ICE, Material.SLIME_BLOCK, Material.HONEY_BLOCK);
    /** Objets reconnaissables, gardés tels quels. */
    private static final Set<Material> KEEP = Set.of(Material.TNT, Material.BARREL, Material.NOTE_BLOCK, Material.JUKEBOX, Material.TARGET,
            Material.CARVED_PUMPKIN, Material.JACK_O_LANTERN, Material.DRAGON_EGG, Material.DISPENSER, Material.PISTON, Material.LODESTONE,
            Material.CHAIN_COMMAND_BLOCK, Material.BARRIER, Material.PLAYER_HEAD);
    private static final Set<Material> MAGIC = Set.of(Material.FIRE_CHARGE, Material.BLAZE_POWDER, Material.NETHER_STAR, Material.ENDER_PEARL,
            Material.ENDER_EYE, Material.AMETHYST_SHARD, Material.AMETHYST_CLUSTER, Material.SNOWBALL, Material.SLIME_BALL, Material.MAGMA_CREAM,
            Material.GLOWSTONE_DUST, Material.REDSTONE, Material.HEART_OF_THE_SEA, Material.PRISMARINE_SHARD, Material.PRISMARINE_CRYSTALS,
            Material.ECHO_SHARD, Material.WIND_CHARGE, Material.DRAGON_BREATH, Material.IRON_NUGGET, Material.GOLD_NUGGET, Material.SUGAR,
            Material.GUNPOWDER, Material.FIREWORK_STAR, Material.LAPIS_LAZULI, Material.EMERALD, Material.DIAMOND, Material.GHAST_TEAR,
            Material.INK_SAC, Material.FERMENTED_SPIDER_EYE, Material.SPIDER_EYE, Material.COAL, Material.PINK_PETALS, Material.PINK_TULIP,
            Material.PURPLE_DYE, Material.PINK_DYE, Material.GRAY_DYE, Material.LIME_DYE, Material.RED_DYE, Material.LIGHT_BLUE_DYE, Material.BLACK_DYE);

    private static int shade(Material m) {
        try {
            var c = m.createBlockData().getMapColor();
            double l = 0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue();
            return l < 85 ? 0 : l < 170 ? 1 : 2;
        } catch (RuntimeException e) { return 1; }
    }
    /** Bloc à afficher à la place de {@code m} avec le skin du lanceur. */
    public static Material block(Material m) {
        Theme t = current;
        if (t == null || t.glass() == null || !m.isBlock()) return m;
        return t.cache().computeIfAbsent(m, x -> {
            if (KEEP.contains(x) || x.isAir()) return x;
            if (GLOW.contains(x)) return t.glow();
            if (x.name().endsWith("STAINED_GLASS") || CLEAR.contains(x)) return t.glass()[shade(x)];
            return x.isOccluding() || x.name().endsWith("LEAVES") ? t.solid()[shade(x)] : x; // chaînes, lanternes, fleurs : forme gardée
        });
    }
    /** Objet à afficher à la place de {@code m} avec le skin du lanceur. */
    public static Material item(Material m) {
        Theme t = current;
        if (t == null) return m;
        if (t.glass() != null && MAGIC.contains(m)) return t.items()[Math.floorMod(m.name().hashCode(), t.items().length)];
        if (t.tier() != null) for (String tool : new String[]{"_SWORD", "_AXE", "_HOE", "_SPEAR", "_SHOVEL", "_PICKAXE"})
            if (m.name().endsWith(tool)) {
                Material r = Material.matchMaterial(t.tier() + tool);
                return r != null ? r : m;
            }
        if (!m.isBlock()) return m;
        Material b = block(m);
        return b.isItem() ? b : m;
    }
    /** Un débris sur deux prend un bloc propre au thème. */
    static Material debris(Material m, int i) {
        Theme t = current;
        return t == null || i % 2 == 1 ? m : t.decor()[(i / 2) % t.decor().length];
    }
    /** Vrai bloc d'un mur de sort : remplacé seulement si la vue et le sol restent identiques. */
    static Material wall(Material m) {
        Theme t = current;
        if (t == null) return m;
        Material b = t.glass() != null && t.id().equals("corail") && m.isOccluding() ? Material.PRISMARINE : block(m); // le corail meurt hors de l'eau
        boolean same = b.isSolid() == m.isSolid() && b.isOccluding() == m.isOccluding() && b.getSlipperiness() == m.getSlipperiness();
        return same && !b.hasGravity() && b != Material.MAGMA_BLOCK ? b : m;
    }

    // ══ Touche finale ═════════════════════════════════════════════

    /** Son du thème, joué doucement avec chaque sort ; petit bouquet autour du lanceur pour l'ultime. */
    public static void flourish(Player c, int slot) {
        Theme t = worn(c);
        if (t == null || slot < 1 || Stealth.is(c)) return;
        fr.lolmc.util.VisualEffectUtil.soundOf(c, c.getLocation(), t.cast(), 0.6f, t.pitch());
        if (slot != 4) return;
        in(t, () -> {
            Location at = c.getLocation();
            switch (t.id()) {
                case "hiver" -> { Fx.orbit(c, Material.SNOWBALL, 5, 1.1, 24); Fx.rise(c, Material.WHITE_STAINED_GLASS, 8); }
                case "braise" -> { Fx.orbit(c, Material.BLAZE_POWDER, 4, 1.1, 24); Fx.rise(c, Material.ORANGE_STAINED_GLASS, 8); }
                case "nuit" -> { Fx.orbit(c, Material.NETHER_STAR, 6, 1.2, 28); Fx.rise(c, Material.WHITE_STAINED_GLASS, 6); }
                case "printemps", "panda" -> { Fx.orbit(c, Material.PINK_TULIP, 5, 1.1, 24); Fx.scatter(at, 1.4, Material.OAK_LEAVES, 10); }
                case "royal" -> { Fx.icon(c, Material.GOLDEN_HELMET, 26); Fx.rise(c, Material.GOLD_BLOCK, 8); }
                case "corail" -> { Fx.orbit(c, Material.SLIME_BALL, 4, 1.2, 24); Fx.rise(c, Material.LIGHT_BLUE_STAINED_GLASS, 10); }
                case "automne" -> { Fx.tornado(at, 1.1, 2.4, Material.ORANGE_CONCRETE, 20); Fx.scatter(at, 1.4, Material.OAK_LEAVES, 8); }
                case "tempete" -> Fx.tornado(at, 1.1, 2.4, Material.LIGHT_BLUE_STAINED_GLASS, 20);
                case "cristal" -> { Fx.orbit(c, Material.AMETHYST_SHARD, 5, 1.2, 24); Fx.rise(c, Material.AMETHYST_BLOCK, 8); }
                default -> { }
            }
        });
    }
    /** Remplace un son de feu par celui du thème (Annie). */
    public static Sound fire(Sound s) { return current == null || current.id().equals("braise") ? s : current.cast(); }
}
