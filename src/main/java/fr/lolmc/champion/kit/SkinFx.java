package fr.lolmc.champion.kit;

import fr.lolmc.LolPlugin;
import fr.lolmc.champion.skin.ChampionSkin;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Apparence des sorts selon le skin porté. Purement esthétique : seuls les blocs, les objets
 * affichés et quelques sons changent ; dégâts, portées, tailles et délais sont ceux du sort.
 * Chaque skin a un thème ; les effets créés pendant un sort (et par ses {@link EffectTask})
 * passent par {@link #block} et {@link #item}, qui remplacent la matière d'origine. Les skins
 * dessinés sur mesure ({@link SkinArt}) ajoutent leurs modèles et leurs animations à chaque sort.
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

    /** @param art sorts sur mesure, ou null : le skin garde seulement les matières de sa saison */
    private record Worn(String champion, Theme theme, SkinArt art) {}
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
    /** Le joueur porte ce skin : ses sorts prennent son apparence. */
    public static void wear(UUID player, String championId, String skinId) {
        Theme t = skinId == null ? null : fr.lolmc.champion.skin.SkinRegistry.getAll(championId).stream()
                .filter(s -> s.id().equals(skinId)).findFirst().map(SkinFx::themeOf).orElse(null);
        if (t == null) { WORN.remove(player); return; }
        WORN.put(player, new Worn(championId, keepColors(championId, t), SkinArt.of(championId, skinId, t)));
    }
    /** Même thème, mais matières d'origine, pour les champions dont les couleurs informent. */
    private static Theme keepColors(String championId, Theme t) {
        return COLOR_MATTERS.contains(championId)
                ? new Theme(t.id(), null, null, null, t.decor(), t.items(), t.tier(), t.cast(), t.pitch(), new HashMap<>()) : t;
    }
    public static void remove(UUID player) { WORN.remove(player); }
    private static Worn worn(Player p) {
        Worn w = WORN.get(p.getUniqueId());
        if (w == null) return null;
        var cm = LolPlugin.getInstance().getChampionManager();
        return cm.hasChampion(p) && cm.getChampion(p).getId().equals(w.champion()) ? w : null;
    }

    // ══ Contexte ══════════════════════════════════════════════════

    /** Outil de test : reçoit « champion emplacement détail » pour chaque effet affiché. */
    public static java.util.function.Consumer<String> trace;

    /** Apparence d'un sort en cours. Une seule par lancer, partagée avec ses effets différés. */
    static final class Look {
        final Player caster; final int slot; final Theme theme; final SkinArt.Slot art;
        private final Map<SkinArt.When, List<Played>> played = new EnumMap<>(SkinArt.When.class);
        private Look(Player caster, int slot, Theme theme, SkinArt.Slot art) { this.caster = caster; this.slot = slot; this.theme = theme; this.art = art; }
    }
    private record Played(Location at, int tick, UUID on) {}

    private static Look current;
    static Look current() { return current; }
    private static Theme theme() { return current == null ? null : current.theme; }
    static void in(Look look, Runnable r) {
        Look before = current; current = look;
        try { r.run(); } finally { current = before; }
    }
    /** Exécute {@code r} avec l'apparence du skin porté par {@code p} (passif, attaque, réaction). */
    public static void as(Player p, Runnable r) {
        if (current != null && p.equals(current.caster)) r.run(); // conséquence d'un sort : elle garde son apparence
        else as(p, 0, r);
    }
    /** Exécute {@code r}, le sort {@code slot} de {@code p}, avec l'apparence de son skin. */
    public static void as(Player p, int slot, Runnable r) { in(look(p, slot), r); }
    private static Look look(Player p, int slot) {
        Worn w = worn(p);
        if (w == null) return trace == null ? null : new Look(p, slot, null, null);
        var art = w.art() == null ? null : w.art().slot(slot);
        return new Look(p, slot, art == null ? w.theme() : keepColors(w.champion(), art.theme()), art);
    }
    /** Effet armé par un sort et joué par la prochaine attaque : il garde l'apparence de ce sort. */
    public static fr.lolmc.champion.base.EmpoweredAttack.Effect keep(fr.lolmc.champion.base.EmpoweredAttack.Effect effect) {
        Look look = current;
        if (look == null) return effect;
        return (a, t, normal) -> {
            Look before = current; current = look;
            try { return effect.apply(a, t, normal); } finally { current = before; }
        };
    }
    /** Exécute {@code r}, l'attaque de base de {@code p} : un tir prend l'objet du skin. */
    public static void attack(Player p, Runnable r) {
        Look l = look(p, 0); var a = attackOf(p);
        if (a != null && l.art != null) l = new Look(p, 0, l.theme, new SkinArt.Slot(l.art.theme(),
                new SkinArt.Shot(a.model(), 1.35, a.style() == SkinArt.Style.ROULE), l.art.swaps(), l.art.effects(), l.art.clear()));
        in(l, r);
    }
    private static SkinArt.Attack attackOf(Player p) { Worn w = worn(p); return w == null || w.art() == null ? null : w.art().attack(); }
    /** Coup de mêlée de ce skin vers {@code at}. Faux si le skin n'en a pas : l'effet d'origine est alors joué. */
    public static boolean swing(Player p, Location at, boolean crit) {
        var a = attackOf(p);
        if (a == null) return false;
        SkinAnim.swing(a, p, at, crit);
        return true;
    }
    /** Éclat du skin sur le champion touché par une attaque de base. */
    public static void attackHit(Player p, org.bukkit.entity.LivingEntity target, boolean crit) {
        var a = attackOf(p);
        if (a != null && target instanceof Player && target.isValid()) SkinAnim.burst(a, p, target, crit);
    }
    /** Exécute {@code s} sans changer les matières (modèle dessiné exprès pour un skin). */
    static <T> T raw(Supplier<T> s) {
        Look before = current; current = null;
        try { return s.get(); } finally { current = before; }
    }
    /** Le sort en cours est-il lancé avec ce thème ? */
    public static boolean is(String id) { return theme() != null && theme().id().equals(id); }
    public static boolean themed() { return theme() != null; }

    // ══ Sorts sur mesure ══════════════════════════════════════════

    private static void note(String what) {
        if (trace == null || current == null) return;
        var cm = LolPlugin.getInstance().getChampionManager();
        if (cm.hasChampion(current.caster)) trace.accept(cm.getChampion(current.caster).getId() + " " + current.slot + " " + what);
    }
    private static String num(double v) { return String.format(Locale.ROOT, "%.1f", v); }

    /** Modèle à afficher à la place de {@code parts}, ou null pour garder l'original. */
    static List<Fx.Part> swap(List<Fx.Part> parts) {
        if (current == null || parts.isEmpty()) return null;
        if (trace != null) {
            double[] b = SkinArt.bounds(parts);
            note("modele " + SkinArt.key(parts) + " taille=" + num(b[3]) + "x" + num(b[4]) + "x" + num(b[5]) + " centre=" + num(b[0]) + "," + num(b[1]) + "," + num(b[2]));
        }
        if (current.art == null) return null;
        String key = SkinArt.key(parts);
        var from = current.art;
        if (!from.swaps().containsKey(key)) { // modèle d'un autre sort, joué par une attaque renforcée ou un passif
            Worn w = worn(current.caster);
            from = w == null || w.art() == null ? null : w.art().owner(key);
        }
        if (from == null) return null;
        note("dessin modele");
        return SkinArt.fit(from.swaps().get(key), parts, from.clear());
    }
    /** Donne au projectile le modèle prévu pour ce sort. */
    public static void dress(org.bukkit.entity.ItemDisplay d, double size) {
        note("projectile taille=" + num(size));
        if (current == null || current.art == null || current.art.shot() == null) return;
        d.setItemStack(null);
        note("dessin projectile");
        SkinAnim.ride(d, current.art.shot(), Math.max(0.45, size));
    }
    /** Joue les animations prévues pour ce moment du sort, sans en empiler deux au même endroit. */
    static void moment(SkinArt.When when, Location at, double radius, int ticks, org.bukkit.entity.Entity on) {
        Look l = current;
        if (l == null) return;
        note("moment " + when + " rayon=" + num(radius) + " ticks=" + ticks + (on == null ? "" : " suivi"));
        if (l.art == null || l.art.effects().stream().noneMatch(e -> e.when() == when)) return;
        var seen = l.played.computeIfAbsent(when, _ -> new ArrayList<>());
        int now = org.bukkit.Bukkit.getCurrentTick();
        UUID id = on == null ? null : on.getUniqueId();
        if (seen.size() >= 6) return;
        for (Played p : seen) if (now - p.tick() < 16 && (id != null ? id.equals(p.on()) : p.at().getWorld() == at.getWorld() && p.at().distanceSquared(at) < 6.25)) return;
        seen.add(new Played(at.clone(), now, id));
        for (var e : l.art.effects()) if (e.when() == when) { note("dessin " + e.anim()); SkinAnim.run(e, at, radius, ticks, on); }
    }
    /** Le sort passif {@code slot} de {@code p} se déclenche sur {@code target} : ses décors se jouent sur la cible. */
    public static void proc(Player p, int slot, org.bukkit.entity.LivingEntity target) {
        in(look(p, slot), () -> {
            for (var w : new SkinArt.When[]{SkinArt.When.TOUCHE, SkinArt.When.COUP, SkinArt.When.IMPACT}) moment(w, target.getLocation(), 1.2, 16, null);
        });
    }
    /** Décor du lancer laissé sur place : le lanceur devient invisible aussitôt après. */
    public static void leave(Player p, int slot) {
        in(look(p, slot), () -> moment(SkinArt.When.LANCER, p.getLocation(), 1.4, 24, null));
    }
    /** Un sort de ce skin vient de blesser {@code target}. */
    public static void hit(org.bukkit.entity.LivingEntity target) {
        moment(SkinArt.When.TOUCHE, target.getLocation(), 1, 16, null);
    }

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
        Theme t = theme();
        if (trace != null) note("bloc " + m);
        if (t == null || !m.isBlock()) return m;
        if (t.glass() == null) return m;
        Material r = t.cache().computeIfAbsent(m, x -> {
            if (KEEP.contains(x) || x.isAir()) return x;
            if (GLOW.contains(x)) return t.glow();
            if (x.name().endsWith("STAINED_GLASS") || CLEAR.contains(x)) return t.glass()[shade(x)];
            return x.isOccluding() || x.name().endsWith("LEAVES") ? t.solid()[shade(x)] : x; // chaînes, lanternes, fleurs : forme gardée
        });
        return r.isBlock() ? r : m; // un skin peut changer un bloc en objet : il ne vaut alors que pour les objets affichés
    }
    /** Objet à afficher à la place de {@code m} avec le skin du lanceur. */
    public static Material item(Material m) {
        Theme t = theme();
        if (trace != null) note("objet " + m);
        if (t == null) return m;
        if (t.cache().get(m) instanceof Material exact && !m.isBlock()) return exact;
        if (t.glass() != null && MAGIC.contains(m)) return t.items()[Math.floorMod(m.name().hashCode(), t.items().length)];
        if (t.tier() != null) for (String tool : new String[]{"_SWORD", "_AXE", "_HOE", "_SPEAR", "_SHOVEL", "_PICKAXE"})
            if (m.name().endsWith(tool)) {
                Material r = Material.matchMaterial(t.tier() + tool);
                return r != null ? r : m;
            }
        if (!m.isBlock()) return m;
        if (t.cache().get(m) instanceof Material exact && exact.isItem()) return exact;
        Material b = block(m);
        return b.isItem() ? b : m;
    }
    /** Un débris sur deux prend un bloc propre au thème. */
    static Material debris(Material m, int i) {
        Theme t = theme();
        if (t == null || i % 2 == 1) return m;
        Material d = t.decor()[(i / 2) % t.decor().length];
        return d.isBlock() ? d : m;
    }
    /** Vrai bloc d'un mur de sort : remplacé seulement si la vue et le sol restent identiques. */
    static Material wall(Material m) {
        Theme t = theme();
        if (t == null) return m;
        Material b = block(m);
        if (b.name().contains("CORAL")) b = Material.PRISMARINE; // le corail meurt hors de l'eau
        boolean same = b.isSolid() == m.isSolid() && b.isOccluding() == m.isOccluding() && b.getSlipperiness() == m.getSlipperiness();
        return same && !b.hasGravity() && b != Material.MAGMA_BLOCK ? b : m;
    }

    // ══ Touche finale ═════════════════════════════════════════════

    /** Son du skin, joué doucement avec chaque sort, puis sa touche finale autour du lanceur. */
    public static void flourish(Player c, int slot) {
        Look l = look(c, slot);
        if (l == null || slot < 1 || Stealth.is(c)) return;
        Theme t = l.theme;
        if (t != null) fr.lolmc.util.VisualEffectUtil.soundOf(c, c.getLocation(), t.cast(), 0.6f, t.pitch());
        if (l.art != null || t == null) { in(l, () -> moment(SkinArt.When.LANCER, c.getLocation(), 1.4, 24, c)); return; }
        if (slot != 4) return;
        in(l, () -> {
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
    public static Sound fire(Sound s) { return theme() == null || theme().id().equals("braise") ? s : theme().cast(); }
}
