package fr.lolmc.champion.kit;

import fr.lolmc.LolPlugin;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sorts dessinés sur mesure pour un skin, lus dans {@code skins/art/<champion>.yml}. Chaque sort a
 * ses matières, son projectile, ses modèles de blocs et ses animations. Purement esthétique : rien
 * ici ne touche aux dégâts, aux portées ni aux délais. Format décrit dans {@code docs/skins-sur-mesure.md}.
 */
public final class SkinArt {

    /** Moment du sort où une animation se joue. */
    enum When { LANCER, ZONE, IMPACT, TOUCHE, RUEE, BOUCLIER, COUP }
    /** Façon dont un modèle apparaît, voir {@link SkinAnim}. */
    enum Anim { TOMBE, JAILLIT, TOURNE, ECLATE, COURONNE, RONDE, PLUIE, ENVOLE, PORTE, DOS, FONCE, TRAINE }

    record Effect(When when, Anim anim, List<Fx.Part> model, int n, double size, int ticks) {}
    record Shot(List<Fx.Part> model, double size, boolean spin) {}
    /** Un sort : 0 = passif et attaques, 1 à 4 = Q, W, E, R. */
    record Slot(SkinFx.Theme theme, Shot shot, Map<String, List<Fx.Part>> swaps, List<Effect> effects, boolean clear) {}

    enum Style { BALAYE, ABAT, PIQUE, CROISE, VOLE, ROULE }
    /** Attaque de base : l'objet tenu ou lancé, son mouvement et l'éclat à l'impact. Les deux modèles sont centrés, plus grande dimension = 1. */
    record Attack(List<Fx.Part> model, Style style, List<Fx.Part> burst) {}

    private static final String[] KEYS = {"p", "q", "w", "e", "r"};
    private static final Map<String, java.util.Optional<SkinArt>> CACHE = new HashMap<>();

    private final Slot[] slots = new Slot[KEYS.length];
    private final Attack attack;
    /** Attaque de base de ce skin, ou null. */
    Attack attack() { return attack; }
    /** Sort qui remplace le modèle {@code key}, ou null. */
    Slot owner(String key) { for (Slot s : slots) if (s.swaps().containsKey(key)) return s; return null; }
    Slot slot(int i) { return slots[Math.clamp(i, 0, slots.length - 1)]; }

    /** Dessins de ce skin, ou null s'il n'en a pas (il garde alors le thème de sa saison). */
    static SkinArt of(String champion, String skin, SkinFx.Theme season) {
        return CACHE.computeIfAbsent(champion + "/" + skin, _ -> java.util.Optional.ofNullable(load(champion, skin, season))).orElse(null);
    }

    private static SkinArt load(String champion, String skin, SkinFx.Theme season) {
        try (var in = LolPlugin.class.getResourceAsStream("/skins/art/" + champion + ".yml")) {
            if (in == null) return null;
            var s = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8)).getConfigurationSection(skin);
            return s == null ? null : new SkinArt(s, season);
        } catch (java.io.IOException | RuntimeException e) {
            LolPlugin.getInstance().getLogger().warning("[Skins] " + champion + "/" + skin + " : " + e.getMessage());
            return null;
        }
    }

    private SkinArt(ConfigurationSection s, SkinFx.Theme fallback) {
        Map<String, List<Fx.Part>> models = new HashMap<>();
        var ms = s.getConfigurationSection("modeles");
        if (ms != null) for (String k : ms.getKeys(false)) models.put(k, parts(ms.getStringList(k)));
        SkinFx.Theme base = theme(s.getConfigurationSection("base"), fallback);
        var hit = s.getConfigurationSection("attaque");
        attack = hit == null ? null : new Attack(unit(forward(model(models, hit.getString("modele")))),
                Style.valueOf(hit.getString("style", "balaye").toUpperCase(java.util.Locale.ROOT)), unit(model(models, hit.getString("eclat"))));
        for (int i = 0; i < KEYS.length; i++) {
            var c = s.getConfigurationSection(KEYS[i]);
            if (c == null) { slots[i] = new Slot(theme(null, base), null, Map.of(), List.of(), false); continue; }
            var p = c.getConfigurationSection("projectile");
            Shot shot = p == null ? null : new Shot(model(models, p.getString("modele")), p.getDouble("taille", 1), p.getBoolean("roule"));
            Map<String, List<Fx.Part>> swaps = new HashMap<>();
            var r = c.getConfigurationSection("remplace");
            if (r != null) for (String k : r.getKeys(false)) swaps.put(k, model(models, r.getString(k)));
            List<Effect> effects = new ArrayList<>();
            for (Map<?, ?> e : c.getMapList("effets")) effects.add(new Effect(When.valueOf(text(e, "quand", "")), Anim.valueOf(text(e, "anim", "")),
                    model(models, text(e, "modele", "")), (int) number(e, "n", 1), number(e, "taille", 1), (int) number(e, "duree", 0)));
            slots[i] = new Slot(theme(c, base), shot, swaps, effects, c.getBoolean("voir"));
        }
    }

    private static List<Fx.Part> model(Map<String, List<Fx.Part>> models, String name) {
        var m = models.get(name == null ? null : name.toLowerCase());
        if (m == null) throw new IllegalArgumentException("modèle inconnu : " + name);
        return m;
    }
    private static String text(Map<?, ?> m, String k, String def) { var v = m.get(k); return v == null ? def : k.equals("modele") ? v.toString() : v.toString().toUpperCase(java.util.Locale.ROOT); }
    private static double number(Map<?, ?> m, String k, double def) { return m.get(k) instanceof Number n ? n.doubleValue() : def; }
    private static Material material(String n) {
        Material m = Material.matchMaterial(n.trim());
        if (m == null) throw new IllegalArgumentException("matière inconnue : " + n);
        return m;
    }
    /** Pièces d'un modèle, chacune un rien plus grande que la précédente : deux faces au même endroit clignoteraient. */
    private static List<Fx.Part> parts(List<String> lines) {
        List<Fx.Part> out = new ArrayList<>();
        for (String line : lines) {
            Fx.Part p = part(line); double more = out.size() * 0.006;
            out.add(new Fx.Part(p.block(), p.x(), p.y(), p.z(), p.sx() + more, p.sy() + more, p.sz() + more, p.tilt()));
        }
        return out;
    }
    /** « MATIERE x y z largeur hauteur profondeur [inclinaison en degrés] ». */
    private static Fx.Part part(String line) {
        String[] a = line.trim().split("\\s+");
        double[] v = new double[7];
        for (int i = 1; i < a.length && i <= 7; i++) v[i - 1] = Double.parseDouble(a[i]);
        return new Fx.Part(material(a[0]), v[0], v[1], v[2], v[3], v[4], v[5], Math.toRadians(v[6]));
    }

    private static Material[] list(ConfigurationSection c, String k, Material[] def) {
        if (c == null || !c.contains(k)) return def;
        Object v = c.get(k);
        List<String> l = v instanceof List<?> x ? x.stream().map(Object::toString).toList() : List.of(v.toString().split(","));
        return l.stream().map(SkinArt::material).toArray(Material[]::new);
    }
    @SuppressWarnings("removal")
    private static SkinFx.Theme theme(ConfigurationSection c, SkinFx.Theme d) {
        Map<Material, Material> exact = new HashMap<>();
        var x = c == null ? null : c.getConfigurationSection("matieres");
        if (x != null) for (String k : x.getKeys(false)) exact.put(material(k), material(x.getString(k)));
        Sound cast = d.cast(); float pitch = d.pitch();
        String s = c == null ? null : c.getString("son");
        if (s != null) {
            String[] a = s.trim().split("\\s+");
            Sound found = Registry.SOUNDS.get(NamespacedKey.minecraft(a[0]));
            if (found != null) cast = found;
            pitch = a.length > 1 ? Float.parseFloat(a[1]) : 1f;
        }
        String tier = c != null && c.contains("arme") ? c.getString("arme") : d.tier();
        return new SkinFx.Theme(d.id(), list(c, "verre", d.glass()), list(c, "blocs", d.solid()), list(c, "lumiere", new Material[]{d.glow()})[0],
                list(c, "debris", d.decor()), list(c, "objets", d.items()), tier, cast, pitch, exact);
    }

    // ══ Remplacement d'un modèle d'origine ════════════════════════

    /** Clé d'un modèle d'origine : sa première matière, son nombre de pièces et la suite de ses matières. */
    static String key(List<Fx.Part> parts) {
        int h = 7;
        for (var p : parts) h = h * 31 + p.block().name().hashCode();
        return parts.getFirst().block().name() + "x" + parts.size() + "-" + Integer.toHexString(h & 0xffff);
    }
    /** Encombrement : centre (x, y, z) puis taille (x, y, z). */
    static double[] bounds(List<Fx.Part> parts) {
        double[] lo = {1e9, 1e9, 1e9}, hi = {-1e9, -1e9, -1e9};
        for (var p : parts) {
            double c = Math.abs(Math.cos(p.tilt())), s = Math.abs(Math.sin(p.tilt()));
            double[] at = {p.x(), p.y(), p.z()}, half = {p.sx() / 2, (p.sy() * c + p.sz() * s) / 2, (p.sz() * c + p.sy() * s) / 2};
            for (int i = 0; i < 3; i++) { lo[i] = Math.min(lo[i], at[i] - half[i]); hi[i] = Math.max(hi[i], at[i] + half[i]); }
        }
        return new double[]{(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2, hi[0] - lo[0], hi[1] - lo[1], hi[2] - lo[2]};
    }
    /**
     * Met {@code model} à la place et à la taille de {@code original} : même centre, même plus grande dimension.
     * Un mur ne dépasse pas la hauteur d'origine et reste transparent s'il l'était : un skin ne cache jamais un adversaire de plus.
     * {@code see} : grandes pièces en verre teinté, pour un modèle qui reste longtemps sur un joueur.
     */
    static List<Fx.Part> fit(List<Fx.Part> model, List<Fx.Part> original, boolean see) {
        double[] m = bounds(model), o = bounds(original);
        double k = Math.max(o[3], Math.max(o[4], o[5])) / Math.max(0.05, Math.max(m[3], Math.max(m[4], m[5])));
        boolean wall = o[3] >= 4 && o[4] >= 1.7 && o[5] < o[3] * 0.6;
        double ky = wall ? Math.min(k, o[4] / Math.max(0.05, m[4])) : k;
        boolean clear = see || wall && front(original, true) > front(original, false);
        return model.stream().map(p -> new Fx.Part(clear && Math.max(p.sx(), p.sz()) * k * p.sy() * ky > (see ? 0.2 : 0.35) ? glass(p.block()) : p.block(),
                (p.x() - m[0]) * k + o[0], (p.y() - m[1]) * ky + o[1], (p.z() - m[2]) * k + o[2], p.sx() * k, p.sy() * ky, p.sz() * k, p.tilt())).toList();
    }
    /** Surface vue de face des pièces transparentes, ou des autres. */
    private static double front(List<Fx.Part> parts, boolean clear) {
        return parts.stream().filter(p -> p.block().name().endsWith("GLASS") == clear).mapToDouble(p -> p.sx() * p.sy()).sum();
    }
    /** Verre teinté de la couleur la plus proche. */
    private static Material glass(Material m) {
        if (m.name().endsWith("GLASS")) return m;
        var c = m.createBlockData().getMapColor();
        Material best = Material.WHITE_STAINED_GLASS; double near = 1e9;
        for (var dye : org.bukkit.DyeColor.values()) {
            Material g = Material.matchMaterial(dye.name() + "_STAINED_GLASS");
            if (g == null) continue;
            var d = g.createBlockData().getMapColor();
            double gap = Math.pow(c.getRed() - d.getRed(), 2) + Math.pow(c.getGreen() - d.getGreen(), 2) + Math.pow(c.getBlue() - d.getBlue(), 2);
            if (gap < near) { near = gap; best = g; }
        }
        return best;
    }
    /** Couche vers l'avant un modèle dessiné debout (plume, carotte, marteau) : son sommet part le premier. */
    private static List<Fx.Part> forward(List<Fx.Part> model) {
        double[] b = bounds(model);
        if (b[4] < 1.7 * Math.max(b[3], b[5])) return model;
        return model.stream().map(p -> new Fx.Part(p.block(), p.x(), -p.z(), p.y(), p.sx(), p.sy(), p.sz(), p.tilt() + Math.PI / 2)).toList();
    }
    private static List<Fx.Part> unit(List<Fx.Part> model) {
        double[] b = bounds(model); double k = 1 / Math.max(0.05, Math.max(b[3], Math.max(b[4], b[5])));
        return centered(model).stream().map(p -> new Fx.Part(p.block(), p.x() * k, p.y() * k, p.z() * k, p.sx() * k, p.sy() * k, p.sz() * k, p.tilt())).toList();
    }
    /** Recentre un modèle sur son milieu (projectile). */
    static List<Fx.Part> centered(List<Fx.Part> model) {
        double[] m = bounds(model);
        return model.stream().map(p -> new Fx.Part(p.block(), p.x() - m[0], p.y() - m[1], p.z() - m[2], p.sx(), p.sy(), p.sz(), p.tilt())).toList();
    }
}
