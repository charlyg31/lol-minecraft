package fr.lolmc.champion.kit;

import org.bukkit.entity.LivingEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Cumuls posés sur des cibles par UN champion (chaque joueur a sa propre instance de champion, donc
 * ses propres cumuls). Ils expirent tous ensemble {@code durationMs} après la dernière application.
 */
public final class Stacks {

    private record Entry(int count, long until) {}

    private final int max;
    private final long durationMs;
    private final Map<UUID, Entry> entries = new HashMap<>();

    /** @param durationMs durée sans nouvelle application ; 0 = permanent */
    public Stacks(int max, long durationMs) { this.max = max; this.durationMs = durationMs; }

    /** Ajoute un cumul et renvoie le nouveau total (plafonné). */
    public int add(LivingEntity target) { return add(target.getUniqueId(), 1); }

    public int add(UUID id, int amount) {
        int n = Math.min(max, get(id) + amount);
        entries.put(id, new Entry(n, durationMs <= 0 ? Long.MAX_VALUE : System.currentTimeMillis() + durationMs));
        return n;
    }

    public int get(LivingEntity target) { return get(target.getUniqueId()); }

    public int get(UUID id) {
        Entry e = entries.get(id);
        if (e == null) return 0;
        if (e.until() < System.currentTimeMillis()) { entries.remove(id); return 0; }
        return e.count();
    }

    public boolean isMax(LivingEntity target) { return get(target) >= max; }

    /** Retire les cumuls de la cible et renvoie combien il y en avait. */
    public int consume(LivingEntity target) {
        int n = get(target);
        entries.remove(target.getUniqueId());
        return n;
    }

    public void clear() { entries.clear(); }
}
