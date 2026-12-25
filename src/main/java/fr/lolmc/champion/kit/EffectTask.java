package fr.lolmc.champion.kit;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Tâche d'un sort : comme un BukkitRunnable, mais elle garde le thème du skin porté au moment du
 * lancer, pour que les effets affichés plus tard (impact, zone, retour) aient la même apparence.
 */
public abstract class EffectTask implements Runnable {

    private final SkinFx.Theme theme = SkinFx.current();
    private BukkitTask task;

    private Runnable themed() { return () -> SkinFx.in(theme, this); }

    public BukkitTask runTask(Plugin plugin) { return task = Bukkit.getScheduler().runTask(plugin, themed()); }
    public BukkitTask runTaskLater(Plugin plugin, long delay) { return task = Bukkit.getScheduler().runTaskLater(plugin, themed(), delay); }
    public BukkitTask runTaskTimer(Plugin plugin, long delay, long period) { return task = Bukkit.getScheduler().runTaskTimer(plugin, themed(), delay, period); }

    public void cancel() { if (task != null) task.cancel(); }
    public boolean isCancelled() { return task != null && task.isCancelled(); }
    public int getTaskId() { return task == null ? -1 : task.getTaskId(); }
}
