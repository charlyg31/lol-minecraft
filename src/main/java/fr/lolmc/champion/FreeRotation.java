package fr.lolmc.champion;

import fr.lolmc.LolPlugin;
import fr.lolmc.champion.base.BaseChampion;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Rotation gratuite de la semaine ({@code champions.auto-rotation} dans config.yml) : quelques
 * champions par rôle, renouvelés chaque mardi par défaut.
 *
 * Le tirage ne dépend que de la date et de la liste des champions : rien à enregistrer, un
 * redémarrage ne le change pas, et plusieurs serveurs de jeu ont la même rotation. Chaque champion
 * passe une fois avant qu'un autre du même rôle revienne, et un rôle ne garde jamais la même
 * sélection deux semaines de suite.
 */
public final class FreeRotation {

    /** Point de départ du tirage (un lundi). */
    private static final LocalDate EPOCH = LocalDate.of(2026, 1, 5);

    private record Key(LocalDate start, int perRole, int roster) {}
    private static volatile Key cachedKey;
    private static volatile Set<String> cached = Set.of();

    private FreeRotation() {}

    public static boolean contains(String championId) {
        return championId != null && current().contains(championId.toLowerCase(Locale.ROOT));
    }

    /** Champions gratuits cette semaine (vide si la rotation automatique est désactivée). */
    public static Set<String> current() {
        FileConfiguration cfg = LolPlugin.getInstance().getConfig();
        if (!cfg.getBoolean("champions.auto-rotation.enabled")) return Set.of();
        int perRole = Math.max(0, cfg.getInt("champions.auto-rotation.per-role"));
        var champions = LolPlugin.getInstance().getChampionManager();
        LocalDate start = weekStart(LocalDate.now(), changeDay());
        Key key = new Key(start, perRole, champions.getAllChampions().size());
        if (key.equals(cachedKey)) return cached;

        Set<String> result = new HashSet<>();
        for (BaseChampion.ChampionRole role : BaseChampion.ChampionRole.values()) {
            List<String> ids = new ArrayList<>();
            for (BaseChampion c : champions.getChampionsByRole(role)) ids.add(c.getId().toLowerCase(Locale.ROOT));
            result.addAll(pick(ids, perRole, weekIndex(start), role.ordinal()));
        }
        cached = Set.copyOf(result);
        cachedKey = key;
        return cached;
    }

    /** Date du prochain changement, ou null si la rotation automatique est désactivée. */
    public static LocalDate nextChange() {
        if (!LolPlugin.getInstance().getConfig().getBoolean("champions.auto-rotation.enabled")) return null;
        return weekStart(LocalDate.now(), changeDay()).plusWeeks(1);
    }

    private static DayOfWeek changeDay() {
        String day = LolPlugin.getInstance().getConfig().getString("champions.auto-rotation.day", "TUESDAY");
        try { return DayOfWeek.valueOf(day.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException e) { return DayOfWeek.TUESDAY; }
    }

    static LocalDate weekStart(LocalDate date, DayOfWeek day) {
        return date.with(TemporalAdjusters.previousOrSame(day));
    }

    static int weekIndex(LocalDate start) {
        return (int) Math.max(0, ChronoUnit.WEEKS.between(EPOCH, start));
    }

    /** Sélection d'un rôle pour la semaine {@code week}, en rejouant les tirages depuis le départ. */
    static Set<String> pick(List<String> champions, int count, int week, int seed) {
        List<String> all = new ArrayList<>(champions);
        Collections.sort(all);
        if (count <= 0 || all.isEmpty()) return Set.of();
        if (count >= all.size()) return new HashSet<>(all);

        Random random = new Random(seed * 1_000_003L + 17);
        List<String> bag = new ArrayList<>();
        Set<String> previous = Set.of();
        for (int w = 0; ; w++) {
            Set<String> selection = new HashSet<>(bag);           // fin du tour précédent
            if (bag.size() >= count) selection = new HashSet<>(bag.subList(0, count));
            bag.removeAll(selection);
            if (selection.size() < count) {
                List<String> next;
                Set<String> candidate;
                do {
                    next = new ArrayList<>(all);
                    next.removeAll(selection);
                    Collections.shuffle(next, random);
                    candidate = new HashSet<>(selection);
                    candidate.addAll(next.subList(0, count - selection.size()));
                } while (candidate.equals(previous));
                next.removeAll(candidate);
                // Ceux de la fin du tour précédent ont encore leur passage à faire dans ce tour
                next.addAll(selection);
                bag = next;
                selection = candidate;
            }
            if (w == week) return selection;
            previous = selection;
        }
    }
}
