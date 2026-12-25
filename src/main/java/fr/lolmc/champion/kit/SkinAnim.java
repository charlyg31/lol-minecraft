package fr.lolmc.champion.kit;

import fr.lolmc.LolPlugin;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Animations des modèles d'un skin sur mesure ({@link SkinArt}). Décor seulement, sans collision ni effet de jeu. */
final class SkinAnim {

    private SkinAnim() {}

    private static final int MAX_BLOCKS = 72; // par animation, copies comprises

    private static double rnd(double a, double b) { return ThreadLocalRandom.current().nextDouble(a, b); }
    private static double ease(double k) { k = Math.clamp(k, 0, 1); return 1 - (1 - k) * (1 - k); }

    /** Une copie du modèle : sa place, son orientation et sa taille à chaque instant (null : pas encore ou plus visible). */
    private interface Path { double[] at(int copy, int t); } // x, y, z, lacet, tangage, taille
    /** Joue {@code life} ticks ; {@code on} (peut être null) : le décor suit cette unité. */
    private static void play(List<Fx.Part> model, int n, Location where, Entity on, int life, Path path) { play(model, n, where, on, life, 2, on, path); }
    /** {@code step} : ticks entre deux images ; {@code seen} : seuls ceux qui voient cette unité voient le décor. */
    private static void play(List<Fx.Part> model, int n, Location where, Entity on, int life, int step, Entity seen, Path path) {
        List<Fx.Model> copies = new ArrayList<>();
        SkinFx.raw(() -> { for (int i = 0; i < n; i++) copies.add(Fx.model(where, 0, 0.01, life + 4, model)); return null; });
        if (seen != null) copies.forEach(m -> m.sightOf(seen));
        new EffectTask() { int t = 0; @Override public void run() {
            boolean gone = on != null && (!on.isValid() || on.getWorld() != where.getWorld() || on instanceof LivingEntity l && !Kit.alive(l)
                    || on instanceof org.bukkit.entity.Player p && Stealth.is(p));
            if (gone || t > life || !copies.getFirst().alive()) { copies.forEach(Fx.Model::remove); cancel(); return; }
            Location base = on == null ? where : on.getLocation();
            for (int i = 0; i < copies.size(); i++) {
                double[] a = path.at(i, t);
                if (a == null) continue;
                copies.get(i).move(base.clone().add(a[0], a[1], a[2]));
                copies.get(i).pose(a[3], a[4], Math.max(0.01, a[5]), step);
            }
            if (on != null && t % 6 == 4) copies.forEach(m -> m.sightOf(on));
            t += step;
        }}.runTaskTimer(LolPlugin.getInstance(), 1L, step);
    }

    /** Taille d'un modèle qui naît, tient puis s'efface. */
    private static double life(double size, int t, int in, int total, int out) {
        return t < in ? size * ease((t + 1) / (double) in) : t > total - out ? size * Math.max(0, (total - t) / (double) out) : size;
    }

    /**
     * Un décor qui dure ne doit cacher personne : en grand pendant une demi-seconde, il rapetisse ensuite
     * jusqu'à {@code most} blocs de haut. Les objets minces restent entiers.
     */
    private static double calm(double[] box, double size, double most, int t) {
        double high = box[4] * size, wide = Math.min(1, Math.max(box[3], box[5]) * size);
        if (t <= 9 || wide < 0.5 || high <= most) return 1;
        return 1 - (1 - most / high) * ease((t - 9) / 6.0);
    }

    static void run(SkinArt.Effect e, Location where, double radius, int ticks, Entity on) {
        Location at = where.clone();
        double yaw = where.getYaw(), s = e.size(), r = Math.max(0.6, radius);
        int n = Math.clamp(e.n(), 1, Math.max(1, MAX_BLOCKS / e.model().size()));
        int hold = Math.clamp(e.ticks() > 0 ? e.ticks() : ticks, 12, 240);
        double turn = rnd(0, 360);
        double[] box = SkinArt.bounds(e.model());
        switch (e.anim()) {
            case TOMBE -> play(e.model(), n, at, null, Math.min(hold, 60) + 8, (i, t) -> {
                double a = Math.toRadians(turn + 360.0 * i / n), d = n == 1 ? 0 : r * 0.55, k = Math.min(1, t / 6.0);
                return new double[]{Math.cos(a) * d, 7 * (1 - k * k), Math.sin(a) * d, yaw + 360.0 * i / n, 0, life(s, t, 2, Math.min(hold, 60) + 8, 5) * calm(box, s, 0.8, t)};
            });
            case JAILLIT -> play(e.model(), n, at, null, Math.min(hold, 100) + 6, (i, t) -> {
                double a = Math.toRadians(turn + 360.0 * i / n), d = n == 1 ? 0 : r * 0.55; int total = Math.min(hold, 100) + 6;
                double up = t < 6 ? ease(t / 5.0) : t > total - 6 ? (total - t) / 6.0 : 1;
                return new double[]{Math.cos(a) * d, -1.6 * s * (1 - up), Math.sin(a) * d, yaw + 360.0 * i / n, 0, s * (0.4 + 0.6 * up) * calm(box, s, 0.8, t)};
            });
            case TOURNE -> play(e.model(), n, at, on, hold, (i, t) -> {
                double a = Math.toRadians(turn + 360.0 * i / n), d = n == 1 ? 0 : r * 0.5;
                return new double[]{Math.cos(a) * d, 0.05, Math.sin(a) * d, yaw + t * 9, 0, life(s, t, 5, hold, 6) * calm(box, s, 0.8, t)};
            });
            case ECLATE -> play(e.model(), n, at, null, 14, (i, t) -> {
                double a = Math.toRadians(turn + 360.0 * i / n), d = n == 1 ? 0 : r * 0.5;
                return new double[]{Math.cos(a) * d, 0.1, Math.sin(a) * d, yaw + t * 6, 0, t < 6 ? s * 1.25 * ease((t + 2) / 7.0) : s * 1.25 * Math.max(0, (14 - t) / 8.0)};
            });
            case COURONNE -> play(e.model(), n, at, on, hold, (i, t) -> {
                int late = t - i; // les copies sortent l'une après l'autre
                if (late < 0) return null;
                double a = Math.toRadians(turn + 360.0 * i / n), d = r * 0.88;
                return new double[]{Math.cos(a) * d, 0, Math.sin(a) * d, Math.toDegrees(a) - 90, 0, life(s, late, 5, hold - i, 5) * (r < 4 ? calm(box, s, 0.8, late) : 1)};
            });
            case RONDE -> play(e.model(), n, at, on, hold, (i, t) -> {
                double a = Math.toRadians(turn + 360.0 * i / n) + t * 0.11, d = Math.clamp(r * 0.7, 0.9, 4);
                return new double[]{Math.cos(a) * d, 0.7 + 0.15 * Math.sin(t * 0.2 + i), Math.sin(a) * d, Math.toDegrees(a), 0, life(s, t, 5, hold, 5) * calm(box, s, 0.55, t)};
            });
            case PLUIE -> {
                double[][] spot = new double[n][];
                for (int i = 0; i < n; i++) { double a = rnd(0, 6.283), d = r * Math.sqrt(rnd(0, 0.9)); spot[i] = new double[]{Math.cos(a) * d, Math.sin(a) * d, rnd(0, 360)}; }
                int total = Math.max(26, Math.min(hold, 120));
                play(e.model(), n, at, null, total, (i, t) -> {
                    int late = t - (total - 20) * i / n;
                    if (late < 0 || late > 20) return late < 0 ? null : new double[]{spot[i][0], 0, spot[i][1], 0, 0, 0};
                    double k = Math.min(1, late / 8.0);
                    return new double[]{spot[i][0], 7 * (1 - k * k), spot[i][1], spot[i][2] + late * 4, 0, late > 13 ? s * (20 - late) / 7.0 : s};
                });
            }
            case ENVOLE -> play(e.model(), n, at, on, 26, (i, t) -> {
                double a = Math.toRadians(turn + 360.0 * i / n), d = n == 1 ? 0 : 0.8 + t * 0.02;
                return new double[]{Math.cos(a) * d, 0.6 + t * 0.11, Math.sin(a) * d, yaw + t * 8, 0, life(s, t, 5, 26, 10)};
            });
            case PORTE -> play(e.model(), 1, at, on, Math.min(hold, 120), (i, t) ->
                    new double[]{0, 2.45 + 0.08 * Math.sin(t * 0.25), 0, yaw + t * 4, 0, life(s, t, 5, Math.min(hold, 120), 5)});
            case DOS -> {
                if (on == null) { play(e.model(), 1, at, null, hold, (i, t) -> new double[]{0, 0, 0, yaw, 0, life(s, t, 5, hold, 5)}); return; }
                play(e.model(), 1, at, on, hold, (i, t) -> new double[]{0, 0, 0, on.getLocation().getYaw(), 0, life(s, t, 4, hold, 5)});
            }
            case FONCE -> play(e.model(), n, at, null, 16, (i, t) -> {
                double a = Math.toRadians(turn + 360.0 * i / n), d = r * ease(t / 12.0);
                return new double[]{Math.cos(a) * d, 0.3 + 0.8 * Math.sin(Math.PI * Math.min(1, t / 14.0)), Math.sin(a) * d, Math.toDegrees(a) - 90, 0, life(s, t, 3, 16, 5)};
            });
            case TRAINE -> {
                if (on == null) return;
                int drops = Math.min(n, 8), every = Math.max(2, Math.min(hold, 24) / Math.max(1, drops));
                for (int i = 0; i < drops; i++) Kit.later(1 + i * every, () -> {
                    if (!on.isValid() || on instanceof org.bukkit.entity.Player p && Stealth.is(p)) return;
                    Location here = on.getLocation(); double face = here.getYaw();
                    play(e.model(), 1, here, null, 16, (c, t) -> new double[]{0, 0, 0, face, 0, life(s, t, 4, 16, 9)});
                });
            }
        }
    }

    /** Un coup sur deux part de l'autre côté. */
    private static final java.util.Set<java.util.UUID> LEFT = new java.util.HashSet<>();

    /** Coup de mêlée : l'objet du skin balaie, s'abat, pique ou frappe des deux côtés, en un tiers de seconde. */
    static void swing(SkinArt.Attack a, org.bukkit.entity.Player p, Location target, boolean crit) {
        Location chest = p.getLocation().add(0, 1.05, 0);
        var to = target.toVector().subtract(chest.toVector()); to.setY(0);
        if (to.lengthSquared() < 0.01) to = p.getLocation().getDirection().setY(0);
        if (to.lengthSquared() < 1e-6) to = new org.bukkit.util.Vector(0, 0, 1);
        double reach = Math.clamp(to.length() - 0.55, 0.9, 1.9), yaw = Math.toDegrees(Math.atan2(-to.getX(), to.getZ())), size = crit ? 1.25 : 0.95;
        int side = LEFT.remove(p.getUniqueId()) || !LEFT.add(p.getUniqueId()) ? -1 : 1;
        double drop = Math.clamp(target.getY() - chest.getY(), -1.2, 1.5);
        int life = 8;
        play(a.model(), a.style() == SkinArt.Style.CROISE ? 2 : 1, chest, null, life, 1, p, (i, t) -> {
            double k = ease(t / 5.0), turn = 0, pitch = 0, far = reach, up = drop * k, s = t > 5 ? size * (life - t) / 3.0 : size;
            switch (a.style()) {
                case ABAT -> { pitch = -85 + 110 * k; up += 1.15 * (1 - k); far = reach * (0.45 + 0.55 * k); }
                case PIQUE -> far = reach * (0.35 + 0.65 * k);
                case CROISE -> { turn = (i == 0 ? 1 : -1) * 70 * (1 - k) + (i == 0 ? 9 : -9); s *= 0.8; }
                default -> turn = side * (75 - 150 * k);
            }
            double w = Math.toRadians(yaw + turn);
            return new double[]{-Math.sin(w) * far, up, Math.cos(w) * far, yaw + turn, pitch, s};
        });
    }
    /** Petit éclat devant la cible, côté attaquant ; trois éclats qui s'envolent pour un coup critique. */
    static void burst(SkinArt.Attack a, org.bukkit.entity.Player p, LivingEntity target, boolean crit) {
        Location at = target.getLocation().add(0, 1.15, 0);
        var back = p.getLocation().toVector().subtract(target.getLocation().toVector()).setY(0);
        if (back.lengthSquared() > 1e-4) at.add(back.normalize().multiply(0.5));
        double yaw = Math.toDegrees(Math.atan2(-back.getX(), back.getZ())), size = crit ? 0.5 : 0.42;
        int n = crit ? 3 : 1, life = crit ? 12 : 9;
        play(a.burst(), n, at, null, life, 1, target, (i, t) -> {
            double d = n == 1 ? 0 : (i - 1) * 0.09 * t, s = t < 3 ? size * (t + 1) / 3.0 : size * (life - t) / (life - 3.0);
            return new double[]{Math.cos(Math.toRadians(yaw)) * d, 0.05 * t + (i == 1 ? 0.04 * t : 0), Math.sin(Math.toRadians(yaw)) * d, yaw, 0, s};
        });
    }

    /** Modèle qui voyage à la place d'un projectile ; {@code carrier} est l'objet d'origine, rendu invisible. */
    static void ride(org.bukkit.entity.ItemDisplay carrier, SkinArt.Shot shot, double size) {
        double[] b = SkinArt.bounds(shot.model());
        double k = shot.size() * size / Math.max(0.05, Math.max(b[3], Math.max(b[4], b[5])));
        var model = SkinFx.raw(() -> Fx.model(carrier.getLocation(), carrier.getLocation().getYaw(), k * 0.5, 240, SkinArt.centered(shot.model())));
        new EffectTask() { int t = 0; Location last = carrier.getLocation(); double yaw = last.getYaw(), pitch = last.getPitch(); @Override public void run() {
            if (!carrier.isValid() || t++ > 236) { model.remove(); cancel(); return; }
            Location now = carrier.getLocation();
            var v = now.toVector().subtract(last.toVector());
            if (v.lengthSquared() > 1e-4) {
                yaw = Math.toDegrees(Math.atan2(-v.getX(), v.getZ()));
                pitch = Math.toDegrees(-Math.asin(Math.clamp(v.getY() / v.length(), -1, 1)));
            }
            model.move(now);
            model.pose(yaw, shot.spin() ? t * 28 : pitch, k, 1);
            if (t % 3 == 0 && size > 0.6) Fx.crumb(last, 0.16);
            last = now;
        }}.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }
}
