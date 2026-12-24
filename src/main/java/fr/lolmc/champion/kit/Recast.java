package fr.lolmc.champion.kit;

import org.bukkit.scheduler.BukkitTask;

/**
 * Fenêtre de relance d'un sort en plusieurs temps. Un champ par sort (instance propre au joueur) :
 * <pre>
 *   if (recast.active()) { recast.close(); ...deuxième temps... return; } // la recharge part ici
 *   ...premier temps...
 *   deferCooldown(); overrideCost(0);
 *   recast.open(80, () -&gt; { clearCostOverride(); triggerCooldown(c, s); }); // fenêtre expirée
 * </pre>
 * Au deuxième temps, appeler aussi clearCostOverride() pour rendre son coût au sort.
 */
public final class Recast {

    private int step;
    private BukkitTask expiry;

    /** Ouvre (ou prolonge) la fenêtre et passe à l'étape suivante ; {@code onExpire} si rien n'est relancé. */
    public void open(int ticks, Runnable onExpire) {
        cancelTask();
        step++;
        expiry = Kit.later(ticks, () -> { step = 0; expiry = null; if (onExpire != null) onExpire.run(); });
    }

    public boolean active() { return step > 0; }

    /** Nombre de lancers déjà faits dans cette série (0 : aucune fenêtre ouverte). */
    public int step() { return step; }

    /** Ferme la fenêtre sans appeler onExpire. */
    public void close() { cancelTask(); step = 0; }

    private void cancelTask() { if (expiry != null) { expiry.cancel(); expiry = null; } }
}
