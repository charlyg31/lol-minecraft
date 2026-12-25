package fr.lolmc.manager;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.lolmc.LolPlugin;
import fr.lolmc.champion.skin.SkinRegistry;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * {@code /lola skins import} : installe d'un coup les skins du dossier plugins/LolMC/skins.
 *
 * Minecraft n'accepte qu'un skin signé par Mojang : chaque image est envoyée à mineskin.org, qui
 * renvoie la valeur et la signature, écrites dans skins.yml. La tête du champion dans les menus
 * vient du même skin. Une image déjà installée et inchangée n'est pas renvoyée.
 *
 * Noms des fichiers : {@code <champion>.png} (skin de base) ou {@code <champion>_<skin>.png}. Les
 * images fournies avec le plugin sont copiées dans le dossier si elles n'y sont pas ; remplacer un
 * fichier suffit pour changer un skin.
 */
public final class SkinImporter {

    private static final int MAX_ATTEMPTS = 4;

    private final LolPlugin plugin;
    private final AtomicBoolean running = new AtomicBoolean();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    /** Attente demandée par mineskin.org avant le prochain envoi. */
    private long nextRequestAt = 0;

    public SkinImporter(LolPlugin plugin) { this.plugin = plugin; }

    public File folder() { return new File(plugin.getDataFolder(), "skins"); }

    public boolean isRunning() { return running.get(); }

    /** Clés de skins connues : {@code garen}, {@code garen_commando}… */
    public List<String> knownKeys() {
        List<String> keys = new ArrayList<>();
        for (var c : plugin.getChampionManager().getAllChampions())
            for (var s : SkinRegistry.getAll(c.getId()))
                keys.add(s.skinNumber() == 0 ? c.getId() : c.getId() + "_" + s.id());
        return keys;
    }

    private static final java.util.regex.Pattern KEY = java.util.regex.Pattern.compile("[A-Za-z0-9_.-]{20,}");

    /** Clé de config.yml, sinon celle d'un fichier Api.txt à la racine du serveur ou dans plugins/LolMC. Jamais affichée. */
    private String apiKey() {
        String key = plugin.getConfig().getString("skins.mineskin-api-key", "");
        if (key != null && !key.isBlank()) return key;
        for (File dir : new File[]{plugin.getDataFolder(), Bukkit.getWorldContainer(), new File(".")}) {
            File f = new File(dir, "Api.txt");
            if (!f.isFile() || f.length() > 4096) continue;
            try {
                var m = KEY.matcher(Files.readString(f.toPath(), StandardCharsets.UTF_8));
                if (m.find()) return m.group();
            } catch (IOException e) { plugin.getLogger().warning("Api.txt illisible : " + e.getClass().getSimpleName()); }
        }
        return "";
    }

    /** Copie les images fournies avec le plugin, sans toucher à celles déjà présentes. */
    public void extractDefaults() {
        for (String key : knownKeys()) {
            File out = new File(folder(), key + ".png");
            if (out.exists() || plugin.getResource("skins/" + key + ".png") == null) continue;
            plugin.saveResource("skins/" + key + ".png", false);
        }
    }

    /**
     * Installe les skins (tous, ou ceux dont la clé commence par {@code filter}) en arrière-plan.
     * {@code say} est rappelé sur le thread principal.
     */
    public void importAll(String filter, Consumer<String> say) {
        if (!running.compareAndSet(false, true)) { say.accept("§e⏳ Une installation de skins est déjà en cours."); return; }
        extractDefaults();
        List<String> keys = new ArrayList<>();
        for (String k : knownKeys())
            if ((filter == null || k.equals(filter) || k.startsWith(filter + "_")) && new File(folder(), k + ".png").isFile()) keys.add(k);
        String apiKey = apiKey();
        String api = plugin.getConfig().getString("skins.mineskin-url", "https://api.mineskin.org");
        say.accept("§7Vérification de " + keys.size() + " image(s) de plugins/LolMC/skins (" + (apiKey.isBlank() ? "sans clé" : "avec clé") + ")…");
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try { run(keys, filter, api, apiKey, m -> Bukkit.getScheduler().runTask(plugin, () -> say.accept(m))); }
            finally { running.set(false); }
        });
    }

    private void run(List<String> keys, String filter, String api, String apiKey, Consumer<String> say) {
        File file = new File(plugin.getDataFolder(), "skins.yml");
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        int done = 0, same = 0, failed = 0;
        for (String key : keys) {
            if (!plugin.isEnabled()) return;
            try {
                byte[] png = Files.readAllBytes(folder().toPath().resolve(key + ".png"));
                String error = check(png);
                if (error != null) { say.accept("§c✖ " + key + ".png : " + error); failed++; continue; }
                String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(png));
                String path = "skins." + key;
                String known = cfg.getString(path + ".image");
                if (cfg.getString(path + ".value", "").isEmpty() && hash.equals(plugin.getSkinManager().bundledImage(key))) { same++; continue; }
                // Sans empreinte, le skin a été collé à la main : ne le remplacer que s'il est demandé nommément
                if (!cfg.getString(path + ".value", "").isEmpty()
                        && (hash.equals(known) || (known == null && !key.equals(filter)))) { same++; continue; }
                String[] signed = sign(key, png, api, apiKey, say);
                cfg.set(path + ".value", signed[0]);
                cfg.set(path + ".signature", signed[1]);
                cfg.set(path + ".image", hash);
                save(cfg, file); // après chaque skin : une coupure ne fait rien perdre
                done++;
                if (done % 10 == 0) say.accept("§7… " + (done + same + failed) + "/" + keys.size());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (FatalException e) {
                say.accept("§c❌ Installation arrêtée : " + e.getMessage());
                failed++;
                break;
            } catch (Exception e) {
                say.accept("§c✖ " + key + " : " + (e.getMessage() == null ? e.toString() : e.getMessage()));
                failed++;
            }
        }
        final String end = (failed == 0 ? "§a✔ " : "§e⚠ ") + "Skins : " + done + " installé(s), " + same + " déjà à jour"
                + (failed > 0 ? ", " + failed + " en échec (relance /lola skins import pour réessayer)." : ".");
        if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> plugin.getSkinManager().reload());
        say.accept(end);
    }

    /** Erreur à corriger par l'admin (clé refusée, pas d'Internet) : inutile de tenter les suivants. */
    private static final class FatalException extends IOException {
        FatalException(String m) { super(m); }
    }

    /** Génération refusée par Mojang ou file pleine chez mineskin.org : à retenter. */
    private static final class BusyException extends IOException {
        BusyException(String m) { super(m); }
    }

    private static String check(byte[] png) throws IOException {
        var img = ImageIO.read(new ByteArrayInputStream(png));
        if (img == null) return "ce n'est pas une image PNG.";
        if (img.getWidth() != 64 || (img.getHeight() != 64 && img.getHeight() != 32))
            return "taille " + img.getWidth() + "×" + img.getHeight() + ", il faut 64×64.";
        return null;
    }

    /** Envoie l'image et attend le résultat : {valeur, signature}. */
    private String[] sign(String key, byte[] png, String api, String apiKey, Consumer<String> say) throws IOException, InterruptedException {
        for (int attempt = 1; ; attempt++) {
            long wait = nextRequestAt - System.currentTimeMillis();
            if (wait > 120_000L) say.accept("§e⏳ Limite horaire de mineskin.org atteinte (60 skins sans clé) : reprise dans "
                    + (wait / 60_000L + 1) + " min. Ce qui est fait est gardé.");
            if (wait > 0) Thread.sleep(Math.min(wait, 3_660_000L));
            String boundary = "lolmc" + UUID.randomUUID().toString().replace("-", "");
            HttpResponse<String> r = send(request(api + "/v2/queue", apiKey)
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(form(boundary, key, png))).build());
            JsonObject body = json(r);
            nextRequestAt = Math.max(System.currentTimeMillis() + Math.max(500L, delay(body)), limitReset(body));
            if (r.statusCode() == 401 || r.statusCode() == 403)
                throw new FatalException("mineskin.org refuse la clé (skins.mineskin-api-key dans config.yml).");
            if (r.statusCode() == 429 || r.statusCode() >= 500) {
                if (attempt >= MAX_ATTEMPTS) throw new IOException("mineskin.org ne répond pas (" + r.statusCode() + ")");
                nextRequestAt = Math.max(nextRequestAt, System.currentTimeMillis() + 10_000L * attempt);
                continue;
            }
            if (r.statusCode() >= 400) throw new IOException("refusé par mineskin.org : " + error(body, r.statusCode()));
            try { return awaitSkin(body, api, apiKey); }
            catch (BusyException e) { // Mojang limite les changements de skin : réessayer plus tard
                if (attempt >= MAX_ATTEMPTS) throw e;
                nextRequestAt = Math.max(nextRequestAt, System.currentTimeMillis() + 10_000L * attempt);
            }
        }
    }

    private String[] awaitSkin(JsonObject body, String api, String apiKey) throws IOException, InterruptedException {
        long limit = System.currentTimeMillis() + 120_000L;
        String id = string(body, "job", "id");
        while (true) {
            String[] skin = skin(body);
            if (skin != null) return skin;
            String status = string(body, "job", "status");
            if ("failed".equalsIgnoreCase(status)) throw new BusyException("la génération a échoué : " + error(body, 200));
            String result = string(body, "job", "result");
            if ("completed".equalsIgnoreCase(status) && result != null) {
                skin = skin(json(send(request(api + "/v2/skins/" + result, apiKey).GET().build())));
                if (skin != null) return skin;
            }
            if (id == null || System.currentTimeMillis() > limit) throw new IOException("pas de réponse de mineskin.org");
            Thread.sleep(1500L);
            HttpResponse<String> r = send(request(api + "/v2/queue/" + id, apiKey).GET().build());
            if (r.statusCode() == 200) body = json(r);
        }
    }

    private HttpRequest.Builder request(String url, String apiKey) {
        var b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
                .header("User-Agent", "LolMC/" + plugin.getPluginMeta().getVersion()).header("Accept", "application/json");
        if (apiKey != null && !apiKey.isBlank()) b.header("Authorization", "Bearer " + apiKey.trim());
        return b;
    }

    private HttpResponse<String> send(HttpRequest r) throws IOException, InterruptedException {
        try { return http.send(r, HttpResponse.BodyHandlers.ofString()); }
        catch (java.net.http.HttpTimeoutException e) { throw new IOException("mineskin.org met trop de temps à répondre"); }
        catch (java.net.ConnectException | java.nio.channels.UnresolvedAddressException e) {
            throw new FatalException("impossible de joindre mineskin.org (le serveur a-t-il accès à Internet ?).");
        }
    }

    private static byte[] form(String boundary, String name, byte[] png) throws IOException {
        var out = new ByteArrayOutputStream();
        for (String[] f : new String[][]{{"name", name.length() > 20 ? name.substring(0, 20) : name}, {"variant", "classic"}, {"visibility", "unlisted"}})
            out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + f[0] + "\"\r\n\r\n" + f[1] + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + ".png\"\r\nContent-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(png);
        out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    private static JsonObject json(HttpResponse<String> r) {
        try {
            JsonElement e = JsonParser.parseString(r.body());
            return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException e) { return new JsonObject(); }
    }

    private static JsonElement at(JsonObject o, String... path) {
        JsonElement e = o;
        for (String p : path) {
            if (e == null || !e.isJsonObject()) return null;
            e = e.getAsJsonObject().get(p);
        }
        return e == null || e.isJsonNull() ? null : e;
    }

    private static String string(JsonObject o, String... path) {
        JsonElement e = at(o, path);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
    }

    private static String[] skin(JsonObject o) {
        String v = string(o, "skin", "texture", "data", "value"), s = string(o, "skin", "texture", "data", "signature");
        return v == null || s == null || v.isEmpty() || s.isEmpty() ? null : new String[]{v, s};
    }

    private static long delay(JsonObject o) {
        for (String[] p : new String[][]{{"rateLimit", "next", "relative"}, {"rateLimit", "delay", "millis"}}) {
            JsonElement e = at(o, p);
            if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) return e.getAsLong();
        }
        return 0;
    }

    /** Heure de reprise quand le quota de la minute ou de l'heure est épuisé, sinon 0. */
    private static long limitReset(JsonObject o) {
        long reset = 0;
        for (String period : new String[]{"minute", "hour"}) {
            JsonElement left = at(o, "rateLimit", "limit", period, "remaining"), at = at(o, "rateLimit", "limit", period, "reset");
            if (left != null && at != null && left.getAsLong() <= 0) reset = Math.max(reset, at.getAsLong() * 1000L + 1_000L);
        }
        return reset;
    }

    private static String error(JsonObject o, int status) {
        JsonElement e = at(o, "errors");
        if (e != null && e.isJsonArray() && !e.getAsJsonArray().isEmpty() && e.getAsJsonArray().get(0).isJsonObject()) {
            String m = string(e.getAsJsonArray().get(0).getAsJsonObject(), "message");
            if (m != null) return m;
        }
        return "code " + status;
    }

    private static void save(YamlConfiguration cfg, File file) throws IOException {
        Path tmp = file.toPath().resolveSibling("skins.yml.tmp");
        Files.writeString(tmp, cfg.saveToString(), StandardCharsets.UTF_8);
        Files.move(tmp, file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
}
