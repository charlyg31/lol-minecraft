package fr.lolmc.champion.kit;

import fr.lolmc.LolPlugin;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;

import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Effets visuels des sorts, faits de blocs et d'objets affichés (jamais de particules). Tout est
 * animé par le client et disparaît seul. Distances en blocs, durées en ticks.
 */
public final class Fx {

    private Fx() {}

    private static int shown = 0;
    /** Compteur d'effets créés : sert à savoir si un sort a montré quelque chose. */
    public static int count() { return shown; }
    public static void counted() { shown++; }

    // ══ Base ══════════════════════════════════════════════════════

    private static Location flat(Location l) { Location f = l.clone(); f.setYaw(0); f.setPitch(0); return f; }
    private static float rnd(double a, double b) { return (float) ThreadLocalRandom.current().nextDouble(a, b); }
    /** Rotation qui amène l'axe +Z sur {@code dir}. */
    private static Quaternionf along(Vector dir) {
        Vector d = dir.clone();
        if (d.lengthSquared() < 1e-9) d = new Vector(0, 0, 1);
        d.normalize();
        float yaw = (float) Math.atan2(d.getX(), d.getZ()), pitch = (float) -Math.asin(Math.clamp(d.getY(), -1, 1));
        return new Quaternionf().rotateY(yaw).rotateX(pitch);
    }
    /** Boîte de taille (x, y, z) centrée sur {@code at} (décalage depuis l'entité), tournée par {@code rot}. */
    private static Transformation box(Vector3f at, Quaternionf rot, float x, float y, float z) {
        Vector3f t = new Vector3f(-x / 2, -y / 2, -z / 2).rotate(rot).add(at);
        return new Transformation(t, new Quaternionf(rot), new Vector3f(x, y, z), new Quaternionf());
    }
    private static BlockDisplay block(Location at, Material m, Transformation start) {
        shown++;
        return at.getWorld().spawn(flat(at), BlockDisplay.class, d -> {
            d.setBlock(SkinFx.block(m.isBlock() ? m : Material.WHITE_STAINED_GLASS).createBlockData());
            d.setBrightness(new Display.Brightness(15, 15));
            d.setPersistent(false);
            d.setTransformation(start);
        });
    }
    private static void tween(Display d, int delay, int ticks, Transformation to) {
        Kit.later(Math.max(1, delay), () -> {
            if (!d.isValid()) return;
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(ticks);
            d.setTransformation(to);
        });
    }
    private static void removeLater(Entity e, int ticks) { Kit.later(ticks, () -> { if (e.isValid()) e.remove(); }); }
    /** Naît, prend sa forme en {@code in} ticks, tient, s'efface en {@code out} ticks. */
    private static BlockDisplay life(Location at, Material m, Transformation from, Transformation full, Transformation gone,
                                     int delay, int in, int hold, int out) {
        BlockDisplay d = block(at, m, from);
        tween(d, 1 + delay, in, full);
        tween(d, 1 + delay + in + hold, out, gone);
        removeLater(d, 2 + delay + in + hold + out);
        return d;
    }

    // ══ Coups ═════════════════════════════════════════════════════

    /** Grand coup d'arme en arc devant {@code c} : lame qui balaie {@code arcDeg} degrés jusqu'à {@code radius} blocs. */
    public static void slash(LivingEntity c, double radius, double arcDeg, Material m) {
        slash(c.getLocation().add(0, 1, 0), Kit.flat(c.getLocation().getDirection()), radius, arcDeg, m);
    }
    public static void slash(Location center, Vector dir, double radius, double arcDeg, Material m) {
        SkinFx.moment(SkinArt.When.COUP, center.clone().subtract(0, 1, 0).add(dir.clone().multiply(radius * 0.6)), radius * 0.5, 14, null);
        int n = (int) Math.clamp(arcDeg / 14, 4, 26);
        float r = (float) radius, len = (float) (Math.toRadians(arcDeg) * radius / n * 1.15);
        double base = Math.atan2(dir.getX(), dir.getZ());
        for (int i = 0; i < n; i++) {
            double k = (i + 0.5) / n, a = base + Math.toRadians(arcDeg) * (0.5 - k);
            Quaternionf rot = new Quaternionf().rotateY((float) a);
            float width = (float) (r * 0.42 * Math.sin(Math.PI * Math.clamp(k, 0.08, 0.92))) + 0.08f; // pleine au milieu, effilée au bout
            Vector3f p = new Vector3f(0, 0, r - width / 2).rotate(rot);
            life(center, m, box(p, rot, len, 0f, 0f), box(p, rot, len, 0.07f, width),
                    box(new Vector3f(0, 0, r).rotate(rot), rot, len, 0f, 0.02f), (int) (k * 5), 2, 2, 5);
        }
    }
    /** Entailles croisées sur une cible (coup au corps à corps, griffes). */
    public static void cut(LivingEntity t, Material m, int marks) {
        SkinFx.moment(SkinArt.When.COUP, t.getLocation(), 1, 14, null);
        Location at = t.getLocation().add(0, 1.1, 0);
        for (int i = 0; i < marks; i++) {
            Quaternionf rot = new Quaternionf().rotateY(rnd(0, 6.28)).rotateZ((marks == 1 ? 0.8f : i % 2 == 0 ? 0.8f : -0.8f) + rnd(-0.2, 0.2));
            Vector3f p = new Vector3f(0, (i - (marks - 1) / 2f) * 0.25f, 0);
            life(at, m, box(p, rot, 0.1f, 0.05f, 0.05f), box(p, rot, 2.2f, 0.12f, 0.12f), box(p, rot, 2.6f, 0f, 0f), i * 2, 2, 1, 4);
        }
    }
    /** Estoc : lame droite qui jaillit vers l'avant. */
    public static void thrust(Location from, Vector dir, double length, double width, Material m) {
        SkinFx.moment(SkinArt.When.COUP, from.clone().subtract(0, 1, 0).add(dir.clone().multiply(length * 0.6)), 1, 14, null);
        Quaternionf rot = along(dir); float l = (float) length, w = (float) width;
        life(from, m, box(new Vector3f(0, 0, 0.2f).rotate(rot), rot, w, w * 0.4f, 0.2f), box(new Vector3f(0, 0, l / 2).rotate(rot), rot, w, w * 0.4f, l),
                box(new Vector3f(0, 0, l * 0.9f).rotate(rot), rot, 0f, 0f, l * 0.2f), 0, 3, 2, 4);
    }

    // ══ Rayons et liens ═══════════════════════════════════════════

    /** Rayon plein : cœur {@code core} dans une gaine {@code shell} (peut être null). */
    public static void beam(Location from, Vector dir, double length, double width, Material core, Material shell, int ticks) {
        Quaternionf rot = along(dir); float l = (float) length, w = (float) width;
        Vector3f mid = new Vector3f(0, 0, l / 2).rotate(rot);
        life(from, core, box(new Vector3f(), rot, w * 0.3f, w * 0.3f, 0.1f), box(mid, rot, w * 0.5f, w * 0.5f, l), box(mid, rot, 0f, 0f, l), 0, 2, Math.max(1, ticks - 6), 4);
        if (shell != null) life(from, shell, box(new Vector3f(), rot, w, w, 0.1f), box(mid, new Quaternionf(rot).rotateZ(0.78f), w, w, l), box(mid, rot, 0f, 0f, l), 0, 2, Math.max(1, ticks - 7), 5);
    }
    /** Lien tendu entre deux entités (chaîne, laisse, drain), qui les suit pendant {@code ticks}. */
    public static void link(Entity a, Entity b, Material m, double width, int ticks) {
        BlockDisplay d = block(a.getLocation().add(0, 1, 0), m, box(new Vector3f(), new Quaternionf(), 0f, 0f, 0f));
        d.setTeleportDuration(1);
        new EffectTask() { int n = 0; @Override public void run() {
            if (!d.isValid() || !a.isValid() || !b.isValid() || a.getWorld() != b.getWorld() || n++ >= ticks) { d.remove(); cancel(); return; }
            Location p = a.getLocation().add(0, 1, 0); Vector v = b.getLocation().add(0, 1, 0).toVector().subtract(p.toVector());
            float l = (float) v.length(); Quaternionf rot = along(v);
            d.teleport(flat(p)); d.setInterpolationDelay(0); d.setInterpolationDuration(1);
            d.setTransformation(box(new Vector3f(0, 0, l / 2).rotate(rot), rot, (float) width, (float) width, l));
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }
    /** Éclair en zigzag tombant du ciel. */
    public static void bolt(Location at, Material m) {
        SkinFx.moment(SkinArt.When.IMPACT, at, 1.6, 16, null);
        Vector3f p = new Vector3f(rnd(-2, 2), 11, rnd(-2, 2));
        for (int i = 0; i < 5; i++) {
            float y = 11 * (1 - (i + 1) / 5f);
            Vector3f q = i == 4 ? new Vector3f() : new Vector3f(rnd(-1, 1), y, rnd(-1, 1)), v = new Vector3f(q).sub(p);
            Quaternionf rot = along(new Vector(v.x, v.y, v.z)); Vector3f mid = new Vector3f(p).add(q).mul(0.5f);
            life(at, m, box(mid, rot, 0.3f, 0.3f, v.length()), box(mid, rot, 0.16f, 0.16f, v.length()), box(mid, rot, 0f, 0f, v.length()), 0, 2, 2, 4);
            p = q;
        }
        wave(at, 1.6, m, 7);
    }
    /** Fissure en zigzag au sol. */
    public static void crack(Location from, Vector dir, double length, Material m, int ticks) {
        Vector d = Kit.flat(dir), side = new Vector(-d.getZ(), 0, d.getX());
        int n = (int) Math.max(3, length / 1.1);
        for (int i = 0; i < n; i++) {
            Vector v = d.clone().multiply((i + 0.5) * length / n).add(side.clone().multiply(i % 2 == 0 ? 0.25 : -0.25));
            Quaternionf rot = along(d.clone().add(side.clone().multiply(i % 2 == 0 ? 0.5 : -0.5)));
            Vector3f p = new Vector3f((float) v.getX(), 0.05f, (float) v.getZ());
            life(from, m, box(p, rot, 0f, 0.05f, 0f), box(p, rot, 0.55f, 0.22f, (float) (length / n * 1.25)), box(p, rot, 0f, 0f, (float) (length / n)), i, 2, Math.max(1, ticks), 5);
        }
    }

    // ══ Zones ═════════════════════════════════════════════════════

    /** Onde de choc qui s'étend jusqu'à {@code radius}. */
    public static void wave(Location at, double radius, Material m, int ticks) {
        SkinFx.moment(SkinArt.When.IMPACT, at, radius, 16, null);
        int n = (int) Math.clamp(radius * 5, 10, 30); float len = (float) (2 * Math.PI * radius / n * 1.05), h = (float) Math.min(0.9, 0.25 + radius * 0.09);
        for (int i = 0; i < n; i++) {
            Quaternionf rot = new Quaternionf().rotateY((float) (2 * Math.PI * i / n));
            life(at, m, box(new Vector3f(0, 0.1f, (float) radius * 0.15f).rotate(rot), rot, len * 0.2f, h * 0.4f, 0.12f),
                    box(new Vector3f(0, h / 2, (float) radius * 0.8f).rotate(rot), rot, len * 0.85f, h, 0.14f),
                    box(new Vector3f(0, 0.05f, (float) radius).rotate(rot), rot, len, 0f, 0.05f), 0, Math.max(2, ticks / 2), 0, Math.max(2, ticks / 2));
        }
    }
    /** Cercle au sol rempli, à demi transparent avec du verre teinté : annonce ou zone persistante. */
    public static void disc(Location at, double radius, Material m, int ticks) { disc(at, radius, m, ticks, true); }
    static void disc(Location at, double radius, Material m, int ticks, boolean grow) {
        if (grow) SkinFx.moment(SkinArt.When.ZONE, at, radius, ticks, null);
        float s = (float) (radius * Math.sqrt(2));
        int n = radius >= 4.5 ? 2 : 6; // grande zone : moins de couches, le sol et les unités restent lisibles
        for (int i = 0; i < n; i++) {
            Quaternionf rot = new Quaternionf().rotateY((float) (Math.PI / 2 / n * i)); Vector3f p = new Vector3f(0, 0.04f + 0.01f * i, 0);
            Transformation full = box(p, rot, s, 0.02f, s);
            life(at, m, grow ? box(p, rot, 0.1f, 0.02f, 0.1f) : full, full, box(p, rot, s, 0f, s), 0, grow ? 4 : 1, Math.max(1, ticks - (grow ? 7 : 3)), 3);
        }
    }
    /** Bordure de cercle continue. {@code grow} : elle s'ouvre depuis le centre. */
    static void edge(Location at, double radius, Material m, int ticks, boolean grow) {
        if (grow) SkinFx.moment(SkinArt.When.ZONE, at, radius, ticks, null);
        int n = (int) Math.clamp(radius * 5, 10, 32); float len = (float) (2 * Math.PI * radius / n * 1.12);
        for (int i = 0; i < n; i++) {
            Quaternionf rot = new Quaternionf().rotateY((float) (2 * Math.PI * i / n));
            Vector3f p = new Vector3f(0, 0.1f, (float) radius).rotate(rot);
            Transformation full = box(p, rot, len, 0.12f, 0.12f);
            life(at, m, grow ? box(new Vector3f(0, 0.1f, (float) radius * 0.6f).rotate(rot), rot, len * 0.4f, 0.12f, 0.12f) : full,
                    full, box(p, rot, len, 0f, 0f), 0, grow ? 3 : 1, Math.max(1, ticks - (grow ? 6 : 2)), grow ? 3 : 1);
        }
    }
    /** Bulle autour d'un point (bouclier, explosion). */
    public static void sphere(Location at, double radius, Material m, int ticks) {
        float s = (float) (radius * 1.25);
        for (int i = 0; i < 4; i++) {
            Quaternionf rot = new Quaternionf().rotateXYZ(0.6f * i, 0.8f * i, 0.5f * i), spun = new Quaternionf(rot).rotateY(0.9f);
            life(at, m, box(new Vector3f(), rot, s * 0.2f, s * 0.2f, s * 0.2f), box(new Vector3f(), spun, s, s, s), box(new Vector3f(), rot, 0f, 0f, 0f), 0, 4, Math.max(1, ticks - 8), 4);
        }
    }
    /** Explosion complète : flash, onde et débris. */
    public static void explode(Location at, double radius, Material main, Material debris) {
        sphere(at.clone().add(0, 0.6, 0), radius * 0.6, main, 9);
        wave(at, radius, main, 9);
        scatter(at, radius, debris, 12);
    }
    /** Débris projetés vers l'extérieur, qui retombent. */
    public static void scatter(Location at, double radius, Material m, int n) {
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n + rnd(-0.2, 0.2); float r = (float) radius * rnd(0.55, 1), s = rnd(0.16, 0.38), up = rnd(0.8, 1.8);
            Vector3f mid = new Vector3f((float) Math.cos(a) * r * 0.6f, up, (float) Math.sin(a) * r * 0.6f), end = new Vector3f((float) Math.cos(a) * r, 0.1f, (float) Math.sin(a) * r);
            Quaternionf q = new Quaternionf().rotateXYZ(rnd(0, 3), rnd(0, 3), rnd(0, 3));
            life(at, SkinFx.debris(m, i), box(new Vector3f(0, 0.3f, 0), new Quaternionf(), s * 0.4f, s * 0.4f, s * 0.4f), box(mid, q, s, s, s), box(end, new Quaternionf(q).rotateX(2), 0.03f, 0.03f, 0.03f), 0, 4, 0, 6);
        }
    }
    /** Piques qui jaillissent du sol. */
    public static void spikes(Location at, double radius, int n, Material m, int ticks) {
        SkinFx.moment(SkinArt.When.IMPACT, at, radius, ticks, null);
        for (int i = 0; i < n; i++) {
            double a = i * 2.399, r = radius * Math.sqrt((i + 0.5) / n); float h = rnd(0.9, 1.7), w = rnd(0.2, 0.38);
            Quaternionf rot = new Quaternionf().rotateY((float) -a).rotateZ(-0.35f * (float) (r / Math.max(0.1, radius))).rotateY(0.6f);
            Vector3f p = new Vector3f((float) (Math.cos(a) * r), 0, (float) (Math.sin(a) * r));
            life(at, m, box(new Vector3f(p).add(0, -0.4f, 0), rot, w, 0.1f, w), box(new Vector3f(p).add(0, h / 2 - 0.1f, 0), rot, w, h, w), box(new Vector3f(p).add(0, -0.3f, 0), rot, w * 0.5f, 0.1f, w * 0.5f), i % 4, 2, Math.max(1, ticks), 4);
        }
    }
    /** Colonne qui s'élève ou s'abat (lumière, feu, glace). */
    public static void pillar(Location at, double width, double height, Material m, int ticks) {
        SkinFx.moment(SkinArt.When.IMPACT, at, Math.max(1, width), ticks, null);
        float w = (float) width, h = (float) height; Quaternionf q = new Quaternionf(), r = new Quaternionf().rotateY(0.78f);
        life(at, m, box(new Vector3f(0, h, 0), q, w * 0.3f, 0.1f, w * 0.3f), box(new Vector3f(0, h / 2, 0), r, w, h, w), box(new Vector3f(0, h / 2, 0), q, 0f, h, 0f), 0, 3, Math.max(1, ticks - 8), 5);
    }
    /** Miette laissée par un projectile. */
    static void crumb(Location at, double size) {
        float s = (float) size; Quaternionf q = new Quaternionf().rotateXYZ(rnd(0, 3), rnd(0, 3), 0);
        life(at, SkinFx.debris(Material.WHITE_STAINED_GLASS, 0), box(new Vector3f(), q, s, s, s), box(new Vector3f(rnd(-0.2, 0.2), -0.1f, rnd(-0.2, 0.2)), q, s, s, s), box(new Vector3f(0, -0.4f, 0), q, 0f, 0f, 0f), 0, 1, 0, 6);
    }
    /** Projectiles tombant du ciel sur la zone, étalés sur {@code ticks}. */
    public static void rain(Location at, double radius, int n, Material m, int ticks) {
        SkinFx.moment(SkinArt.When.ZONE, at, radius, ticks, null);
        for (int i = 0; i < n; i++) {
            double a = rnd(0, 6.283), r = radius * Math.sqrt(rnd(0, 1)); float x = (float) (Math.cos(a) * r), z = (float) (Math.sin(a) * r), s = rnd(0.25, 0.45);
            Quaternionf q = new Quaternionf().rotateY(rnd(0, 3));
            life(at, m, box(new Vector3f(x + 1.5f, 9, z), q, s, s * 2.4f, s), box(new Vector3f(x, 0.3f, z), q, s, s * 2.4f, s), box(new Vector3f(x, 0, z), q, s * 2.2f, 0f, s * 2.2f), (int) ((long) ticks * i / Math.max(1, n)), 5, 0, 4);
        }
    }
    /** Tourbillon (tornade) sur place. */
    public static void tornado(Location at, double radius, double height, Material m, int ticks) {
        SkinFx.moment(SkinArt.When.ZONE, at, radius, ticks, null);
        int n = 14;
        for (int i = 0; i < n; i++) {
            float k = i / (float) n, r = (float) radius * (0.25f + 0.75f * k), y = (float) height * k; double a = i * 1.3;
            Quaternionf r0 = new Quaternionf().rotateY((float) a);
            BlockDisplay d = block(at, m, box(new Vector3f(0, y, 0), r0, 0.1f, 0.1f, 0.1f));
            for (int s = 0; s * 4 < ticks; s++) {
                Quaternionf q = new Quaternionf().rotateY((float) (a + 1.4 * (s + 1)));
                tween(d, 1 + s * 4, 4, box(new Vector3f(0, y, r).rotate(q), q, r * 0.9f + 0.2f, 0.18f, 0.18f));
            }
            removeLater(d, ticks + 2);
        }
    }

    // ══ Autour d'une unité ════════════════════════════════════════

    /** Éclats qui montent autour de l'unité (bonus, soin). */
    public static void rise(Entity e, Material m, int n) {
        Location at = e.getLocation();
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n; float x = (float) Math.cos(a) * 0.75f, z = (float) Math.sin(a) * 0.75f, s = rnd(0.12, 0.24);
            Quaternionf q = new Quaternionf().rotateY(rnd(0, 3));
            life(at, m, box(new Vector3f(x, 0, z), q, 0.02f, 0.02f, 0.02f), box(new Vector3f(x, 1.2f, z), q, s, s * 1.8f, s), box(new Vector3f(x * 0.6f, 2.5f, z * 0.6f), q, 0f, 0f, 0f), i % 5, 6, 0, 6);
        }
    }
    /** Bouclier : bulle transparente qui suit l'unité. */
    public static void shield(Entity e, Material m, int ticks) {
        SkinFx.moment(SkinArt.When.BOUCLIER, e.getLocation(), 1.1, ticks, e);
        for (int i = 0; i < 3; i++) {
            Quaternionf q = new Quaternionf().rotateY(0.52f * i);
            BlockDisplay d = block(e.getLocation(), m, box(new Vector3f(0, 1, 0), q, 0.3f, 0.3f, 0.3f));
            tween(d, 1, 4, box(new Vector3f(0, 1.05f, 0), q, 1.45f, 2.2f, 1.45f));
            follow(d, e, ticks);
        }
    }
    /** Cercle au sol qui colle à une unité (zone attachée à une cible) ; renvoie les blocs, à retirer avec {@link #clear}. */
    public static List<Display> ringOn(Entity e, double radius, Material m, int ticks) {
        SkinFx.moment(SkinArt.When.ZONE, e.getLocation(), radius, ticks, e);
        List<Display> l = new ArrayList<>();
        int n = (int) Math.clamp(radius * 5, 10, 28); float len = (float) (2 * Math.PI * radius / n * 1.12);
        for (int i = 0; i < n; i++) {
            Quaternionf rot = new Quaternionf().rotateY((float) (2 * Math.PI * i / n));
            Vector3f p = new Vector3f(0, 0.1f, (float) radius).rotate(rot);
            BlockDisplay d = block(e.getLocation(), m, box(new Vector3f(0, 0.1f, 0), rot, 0.05f, 0.05f, 0.05f));
            tween(d, 1, 4, box(p, rot, len, 0.12f, 0.12f));
            follow(d, e, ticks);
            l.add(d);
        }
        return l;
    }
    /** Objet accroché à une unité, à {@code height} blocs du sol (appât, bombe, marque). */
    public static List<Display> itemOn(Entity e, Material m, double height, double size, int ticks) {
        shown++;
        ItemDisplay d = e.getWorld().spawn(flat(e.getLocation()), ItemDisplay.class, x -> {
            x.setItemStack(new ItemStack(SkinFx.item(m.isItem() ? m : Material.WHITE_STAINED_GLASS))); x.setPersistent(false);
            x.setBrightness(new Display.Brightness(15, 15)); x.setBillboard(Display.Billboard.VERTICAL);
            x.setTransformation(new Transformation(new Vector3f(0, (float) height, 0), new Quaternionf(), new Vector3f((float) size), new Quaternionf()));
        });
        follow(d, e, ticks);
        return new ArrayList<>(List.of(d));
    }
    /** Retire des effets accrochés avant leur fin. */
    public static void clear(List<Display> l) { for (Display d : l) if (d.isValid()) d.remove(); try { l.clear(); } catch (UnsupportedOperationException fixe) { /* liste non modifiable */ } }

    /** Objets ou blocs en orbite autour de l'unité pendant {@code ticks}. */
    public static void orbit(Entity e, Material m, int n, double radius, int ticks) {
        for (int i = 0; i < n; i++) {
            shown++;
            double a0 = 2 * Math.PI * i / n;
            ItemDisplay d = e.getWorld().spawn(flat(e.getLocation().add(0, 1, 0)), ItemDisplay.class, x -> {
                x.setItemStack(new ItemStack(SkinFx.item(m.isItem() ? m : Material.WHITE_STAINED_GLASS))); x.setPersistent(false);
                x.setBrightness(new Display.Brightness(15, 15)); x.setTeleportDuration(2);
                x.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.55f), new Quaternionf()));
            });
            new EffectTask() { int t = 0; @Override public void run() {
                if (!d.isValid() || lost(e, d) || t >= ticks) { d.remove(); cancel(); return; }
                double a = a0 + t * 0.16;
                Location p = flat(e.getLocation().add(Math.cos(a) * radius, 1 + 0.15 * Math.sin(t * 0.2 + a0), Math.sin(a) * radius));
                p.setYaw((float) Math.toDegrees(a)); d.teleport(p); t += 2;
            }}.runTaskTimer(LolPlugin.getInstance(), 0L, 2L);
        }
    }
    /** Objet qui apparaît au-dessus de la tête (marque, état, arme prête). */
    public static void icon(Entity e, Material m, int ticks) {
        shown++;
        ItemDisplay d = e.getWorld().spawn(flat(e.getLocation().add(0, 2.75, 0)), ItemDisplay.class, x -> {
            x.setItemStack(new ItemStack(SkinFx.item(m.isItem() ? m : Material.WHITE_STAINED_GLASS))); x.setPersistent(false);
            x.setBrightness(new Display.Brightness(15, 15)); x.setTeleportDuration(1); x.setBillboard(Display.Billboard.CENTER);
            x.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.1f), new Quaternionf()));
        });
        tween(d, 1, 3, new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.75f), new Quaternionf()));
        tween(d, Math.max(5, ticks - 3), 3, new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0f), new Quaternionf()));
        new EffectTask() { int t = 0; @Override public void run() {
            if (!d.isValid() || lost(e, d) || t++ >= ticks) { d.remove(); cancel(); return; }
            d.teleport(flat(e.getLocation().add(0, 2.75, 0)));
        }}.runTaskTimer(LolPlugin.getInstance(), 1L, 1L);
    }
    /** Traînée laissée par une unité en mouvement (ruée, course). */
    public static void trail(Entity e, Material m, int ticks) {
        SkinFx.moment(SkinArt.When.RUEE, e.getLocation(), 1, ticks, e);
        new EffectTask() { int t = 0; Location last = null; @Override public void run() {
            if (lost(e, e) || t++ >= ticks) { cancel(); return; }
            Location at = e.getLocation();
            if (last != null && last.getWorld() == at.getWorld() && last.distanceSquared(at) < 0.09) return;
            last = at.clone();
            Quaternionf q = new Quaternionf().rotateXYZ(rnd(0, 3), rnd(0, 3), 0);
            for (float y : new float[]{0.5f, 1.3f}) {
                Vector3f p = new Vector3f(rnd(-0.2, 0.2), y, rnd(-0.2, 0.2));
                life(at, m, box(p, q, 0.45f, 0.45f, 0.45f), box(p, q, 0.32f, 0.32f, 0.32f), box(p, q, 0f, 0f, 0f), 0, 2, 0, 7);
            }
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }
    /** L'unité ne peut plus porter d'effet : partie, morte, dans un autre monde ou invisible (il la trahirait). */
    private static boolean lost(Entity e, Entity d) {
        return !e.isValid() || e.getWorld() != d.getWorld() || e instanceof LivingEntity le && !Kit.alive(le)
                || e instanceof org.bukkit.entity.Player p && Stealth.is(p);
    }
    /** Un effet porté se cache avec son porteur (buisson, brouillard) : seul celui qui voit l'un voit l'autre. */
    private static void sameSight(List<? extends Entity> l, Entity e) {
        for (var v : e.getWorld().getPlayers()) {
            boolean sees = v.equals(e) || v.canSee(e);
            for (Entity d : l) {
                if (!d.isValid() || v.canSee(d) == sees) continue;
                if (sees) v.showEntity(LolPlugin.getInstance(), d); else v.hideEntity(LolPlugin.getInstance(), d);
            }
        }
    }
    private static void follow(Display d, Entity e, int ticks) {
        d.setTeleportDuration(1);
        new EffectTask() { int t = 0; @Override public void run() {
            if (!d.isValid() || lost(e, d) || t++ >= ticks) { d.remove(); cancel(); return; }
            d.teleport(flat(e.getLocation()));
            if (t % 5 == 1) sameSight(List.of(d), e);
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }

    // ══ Modèles faits de blocs ════════════════════════════════════

    /** Pièce d'un modèle : centre (x droite, y haut, z avant), taille, et inclinaison autour de X (radians). */
    public record Part(Material block, double x, double y, double z, double sx, double sy, double sz, double tilt) {
        public Part(Material block, double x, double y, double z, double sx, double sy, double sz) { this(block, x, y, z, sx, sy, sz, 0); }
    }
    /** Petit modèle de blocs qui se déplace d'un bloc ; à retirer avec remove() (ou expire seul). */
    public static final class Model {
        private final List<BlockDisplay> parts = new ArrayList<>();
        private final List<Part> spec;
        private Model(Location at, double yawDeg, double scale, List<Part> original, int maxTicks) {
            List<Part> drawn = SkinFx.swap(original); // modèle propre au skin, à la même place
            this.spec = drawn == null ? original : drawn;
            for (Part p : spec) {
                BlockDisplay d = drawn == null ? block(at, p.block(), transform(p, yawDeg, 0, scale)) : SkinFx.raw(() -> block(at, p.block(), transform(p, yawDeg, 0, scale)));
                d.setTeleportDuration(1);
                parts.add(d);
            }
            Kit.later(maxTicks, this::remove);
        }
        private static Transformation transform(Part p, double yawDeg, double pitchDeg, double k) {
            Quaternionf q = new Quaternionf().rotateY((float) Math.toRadians(-yawDeg)).rotateX((float) Math.toRadians(pitchDeg));
            return box(new Vector3f((float) (-p.x() * k), (float) (p.y() * k), (float) (p.z() * k)).rotate(q),
                    new Quaternionf(q).rotateX((float) p.tilt()), (float) (p.sx() * k), (float) (p.sy() * k), (float) (p.sz() * k));
        }
        /** Place le modèle en {@code at}. */
        public void move(Location at) { for (var d : parts) if (d.isValid()) d.teleport(flat(at)); }
        /** Oriente et redimensionne en {@code ticks} (pitch positif : nez vers le bas). */
        public void pose(double yawDeg, double pitchDeg, double scale, int ticks) {
            for (int i = 0; i < parts.size(); i++) {
                var d = parts.get(i);
                if (!d.isValid()) continue;
                d.setInterpolationDelay(0); d.setInterpolationDuration(ticks);
                d.setTransformation(transform(spec.get(i), yawDeg, pitchDeg, scale));
            }
        }
        /** Suit une unité pendant {@code ticks}, tourné comme elle. */
        public void ride(Entity e, double scale, int ticks) {
            new EffectTask() { int t = 0; @Override public void run() {
                if (!alive() || lost(e, parts.getFirst()) || t++ >= ticks) { remove(); cancel(); return; }
                move(e.getLocation());
                if (t % 5 == 1) sameSight(parts, e);
                if (t % 2 == 0) pose(e.getLocation().getYaw(), 0, scale, 2);
            }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
        }
        /** Montre le modèle aux seuls joueurs qui voient {@code e}. */
        public void sightOf(Entity e) { sameSight(parts, e); }
        public boolean alive() { return !parts.isEmpty() && parts.getFirst().isValid(); }
        public void remove() { for (var d : parts) if (d.isValid()) d.remove(); }
    }
    /** Crée un modèle ({@code yawDeg} : orientation Minecraft) retiré au plus tard après {@code maxTicks}. */
    public static Model model(Location at, double yawDeg, double scale, int maxTicks, List<Part> parts) {
        return new Model(at, yawDeg, scale, parts, maxTicks);
    }

    /** Requin qui jaillit du sol gueule ouverte, happe la zone et replonge (≈ 1,2 s). */
    public static void shark(Location at, double size) {
        Material b = Material.CYAN_TERRACOTTA, w = Material.WHITE_CONCRETE, k = Material.BLACK_CONCRETE;
        Model m = model(at.clone().subtract(0, 3 * size, 0), 0, size, 40, List.of(
                new Part(b, 0, 0.1, 0, 0.9, 0.8, 2.2), new Part(w, 0, -0.32, 0.1, 0.8, 0.25, 2.0), new Part(b, 0, 0.75, -0.1, 0.12, 0.7, 0.6, -0.4),
                new Part(b, 0.75, -0.1, 0.1, 0.8, 0.1, 0.5), new Part(b, -0.75, -0.1, 0.1, 0.8, 0.1, 0.5), new Part(b, 0, 0.1, -1.5, 0.45, 0.45, 0.9),
                new Part(b, 0, 0.45, -2.1, 0.1, 0.9, 0.4, 0.5), new Part(b, 0, 0.3, 1.45, 0.8, 0.3, 0.9, -0.35), new Part(w, 0, -0.35, 1.35, 0.7, 0.18, 0.8, 0.35),
                new Part(k, 0.46, 0.3, 0.9, 0.05, 0.16, 0.16), new Part(k, -0.46, 0.3, 0.9, 0.05, 0.16, 0.16),
                new Part(w, 0.25, 0.12, 1.6, 0.1, 0.2, 0.1), new Part(w, -0.25, 0.12, 1.6, 0.1, 0.2, 0.1), new Part(w, 0, 0.12, 1.75, 0.1, 0.2, 0.1)));
        m.pose(0, -90, size, 1);
        new EffectTask() { int t = 0; @Override public void run() {
            t++;
            double h = t <= 7 ? -3 + 4.2 * t / 7.0 : t <= 13 ? 1.2 : 1.2 - 4.5 * (t - 13) / 9.0;
            m.move(at.clone().add(0, h * size, 0));
            if (t == 7) m.pose(0, -20, size, 5);
            if (t == 13) m.pose(0, 70, size, 5);
            if (t >= 23) { m.remove(); cancel(); }
        }}.runTaskTimer(LolPlugin.getInstance(), 1L, 1L);
        explode(at, 1.6 * size, Material.LIGHT_BLUE_STAINED_GLASS, Material.BLUE_STAINED_GLASS);
    }
}
