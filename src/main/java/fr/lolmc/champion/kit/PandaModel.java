package fr.lolmc.champion.kit;

import fr.lolmc.LolPlugin;
import fr.lolmc.champion.kit.Fx.Part;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Panda géant en blocs qui habille un mob invisible (skin Annie Panda). Le mob garde sa taille, ses
 * PV et son comportement ; ce modèle marche, donne des coups de patte et mâche son bambou.
 */
public final class PandaModel {

    private PandaModel() {}

    private static final Material W = Material.WHITE_WOOL, B = Material.BLACK_WOOL, E = Material.WHITE_CONCRETE, G = Material.BAMBOO_BLOCK;

    private static final List<Part> BODY = List.of(
            new Part(W, 0, 1.55, -0.35, 1.75, 1.45, 1.9), new Part(B, 0, 1.6, 0.62, 1.8, 1.5, 0.6), // corps et bande noire des épaules
            new Part(W, 0, 1.6, -1.35, 1.4, 1.1, 0.25), new Part(W, 0, 1.75, -1.55, 0.45, 0.4, 0.3)); // croupe et queue
    /** Tête, autour du cou. */
    private static final List<Part> HEAD = List.of(
            new Part(W, 0, 0.1, 0.5, 1.45, 1.2, 1.05), new Part(W, 0, -0.2, 1.1, 0.75, 0.5, 0.35), new Part(B, 0, -0.02, 1.3, 0.3, 0.18, 0.06),
            new Part(B, 0.62, 0.8, 0.35, 0.5, 0.48, 0.28), new Part(B, -0.62, 0.8, 0.35, 0.5, 0.48, 0.28), // oreilles
            new Part(B, 0.4, 0.16, 1.03, 0.42, 0.46, 0.06), new Part(B, -0.4, 0.16, 1.03, 0.42, 0.46, 0.06), // taches des yeux
            new Part(E, 0.34, 0.2, 1.07, 0.13, 0.15, 0.04), new Part(E, -0.34, 0.2, 1.07, 0.13, 0.15, 0.04),
            new Part(G, 0.1, -0.38, 1.25, 1.7, 0.14, 0.14), new Part(Material.AZALEA_LEAVES, 0.95, -0.36, 1.25, 0.35, 0.3, 0.3)); // bambou en bouche
    private static final List<Part> LEG = List.of(new Part(B, 0, -0.5, 0, 0.62, 1.05, 0.66), new Part(B, 0, -0.93, 0.12, 0.66, 0.2, 0.75));
    private static final double[][] HIPS = {{0.6, 1.03, 0.65}, {-0.6, 1.03, 0.65}, {0.6, 1.03, -0.95}, {-0.6, 1.03, -0.95}};

    /** Point du modèle (x droite, y haut, z avant) ramené au monde. */
    private static Location at(Location base, double x, double y, double z) {
        double a = Math.toRadians(-base.getYaw());
        Vector v = new Vector(-x, y, z).rotateAroundY(a);
        return base.clone().add(v);
    }

    private static Location here(Mob m) { Location l = m.getLocation(); l.setYaw(m.getBodyYaw()); return l; }

    public static void on(Mob mob, int ticks) {
        Location l = here(mob);
        List<Fx.Model> parts = SkinFx.raw(() -> {
            List<Fx.Model> p = new ArrayList<>();
            p.add(Fx.model(l, l.getYaw(), 1, ticks + 5, BODY));
            p.add(Fx.model(at(l, 0, 2.15, 0.85), l.getYaw(), 1, ticks + 5, HEAD));
            for (double[] h : HIPS) p.add(Fx.model(at(l, h[0], h[1], h[2]), l.getYaw(), 1, ticks + 5, LEG));
            return p;
        });
        TextDisplay name = mob.getWorld().spawn(l, TextDisplay.class, t -> {
            t.setBillboard(Display.Billboard.CENTER); t.setPersistent(false); t.setShadowed(true); t.setViewRange(0.4f); t.setTeleportDuration(1);
            t.setTransformation(new Transformation(new Vector3f(0, 3.5f, 0), new Quaternionf(), new Vector3f(1f), new Quaternionf()));
        });
        new EffectTask() {
            int t = 0, swipe = -1; double phase = 0; Location last = l;
            @Override public void run() {
                if (!mob.isValid() || !parts.getFirst().alive() || t++ >= ticks) {
                    parts.forEach(Fx.Model::remove); name.remove(); cancel(); return;
                }
                Location now = here(mob);
                double moved = last.getWorld() == now.getWorld() ? Math.min(0.6, Math.hypot(now.getX() - last.getX(), now.getZ() - last.getZ())) : 0;
                last = now;
                phase += moved * 2.4;
                double swing = Math.min(1, moved * 9), breathe = Math.sin(t * 0.09) * 0.03, sway = Math.sin(phase) * 0.05 * swing;
                // Coup de patte quand sa cible est à portée (au même rythme que ses attaques, une par seconde)
                LivingEntity target = mob.getTarget();
                if (swipe < 0 && t % 20 == 0 && target != null && target.getWorld() == now.getWorld() && target.getLocation().distanceSquared(now) < 14) swipe = 0;
                double hit = swipe < 0 ? 0 : Math.sin(Math.PI * swipe / 9.0);
                if (swipe >= 0 && ++swipe > 9) swipe = -1;

                parts.get(0).move(now.clone().add(0, breathe + sway, 0));
                parts.get(1).move(at(now, 0, 2.15 + breathe + sway - hit * 0.1, 0.85 + hit * 0.25));
                for (int i = 0; i < 4; i++) parts.get(2 + i).move(at(now, HIPS[i][0], HIPS[i][1] + (i == 0 ? hit * 0.5 : 0), HIPS[i][2] + (i == 0 ? hit * 0.4 : 0)));
                name.teleport(now);
                if (t % 2 != 0) return;
                float yaw = now.getYaw();
                parts.get(0).pose(yaw, 0, 1, 2);
                parts.get(1).pose(yaw, moved < 0.02 && hit == 0 ? Math.sin(t * 0.5) * 3 : hit * 18, 1, 2); // à l'arrêt, il mâche
                for (int i = 0; i < 4; i++) {
                    double leg = Math.sin(phase + (i == 0 || i == 3 ? 0 : Math.PI)) * 32 * swing;
                    parts.get(2 + i).pose(yaw, i == 0 && hit > 0 ? -95 * hit : leg, 1, 2);
                }
                if (t % 4 == 0) {
                    for (var p : parts) p.sightOf(mob);
                    name.text(mob.customName() == null ? Component.empty() : mob.customName());
                    for (var v : mob.getWorld().getPlayers())
                        if (v.canSee(name) != v.canSee(mob)) { if (v.canSee(mob)) v.showEntity(LolPlugin.getInstance(), name); else v.hideEntity(LolPlugin.getInstance(), name); }
                }
            }
        }.runTaskTimer(LolPlugin.getInstance(), 0L, 1L);
    }
}
