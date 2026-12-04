package com.nextfam.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nextfam.audio.Http;
import com.nextfam.config.NfConfig;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Lirik dari LRCLIB (https://lrclib.net) - database lirik komunitas dengan API terbuka tanpa kunci.
 * Hanya judul/artis/durasi yang dikirim (TIDAK ADA token Spotify). Timestamp berasal dari data asli, tidak dikarang.
 * Hasil disimpan di cache disk agar tidak mengambil ulang.
 */
public final class LyricsManager {
    private LyricsManager() {}
    public enum Status { NONE, LOADING, SYNCED, PLAIN, NOT_FOUND, ERROR }
    public record Result(String trackId, Status status, List<Lrc.Line> lines, String plain) {}

    private static volatile Result current = new Result("", Status.NONE, List.of(), "");
    private static final ExecutorService EX = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "NextFam-Lyrics"); t.setDaemon(true); return t; });
    private static final Pattern SUFFIX = Pattern.compile("\\s*[-\\u2013]\\s*(remaster(ed)?|live|mono|stereo|single version|radio edit|\\d{4}).*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FEAT = Pattern.compile("\\s*[(\\[]\\s*(feat|ft|with)\\b.*?[)\\]]", Pattern.CASE_INSENSITIVE);

    public static Result current() { return current; }

    /** Pastikan lirik untuk lagu ini sedang dimuat / sudah ada. */
    public static void ensure(SpotifyManager.Track t) { if (t != null && !current.trackId().equals(t.id())) request(t); }

    public static void skip(SpotifyManager.Track t) { current = new Result(t.id(), Status.NOT_FOUND, List.of(), ""); }

    public static void request(SpotifyManager.Track t) {
        if (t == null) return;
        current = new Result(t.id(), Status.LOADING, List.of(), "");
        EX.execute(() -> {
            Result r;
            try { r = load(t); } catch (Throwable e) { r = new Result(t.id(), Status.ERROR, List.of(), ""); }
            if (SpotifyManager.track != null && SpotifyManager.track.id().equals(t.id())) current = r;      // abaikan jika lagu sudah ganti
        });
    }

    private static String hash(String s) {
        try { byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8)); StringBuilder sb = new StringBuilder(); for (int i = 0; i < 10; i++) sb.append(String.format("%02x", d[i])); return sb.toString(); }
        catch (Exception e) { return Integer.toHexString(s.hashCode()); }
    }

    private static Result load(SpotifyManager.Track t) throws Exception {
        String key = hash((t.artist() + "|" + t.title() + "|" + t.durationMs() / 1000).toLowerCase(Locale.ROOT));
        Path dir = NfConfig.dir().resolve("lyrics_cache"), f = dir.resolve(key + ".json");
        if (Files.exists(f)) {
            JsonObject c = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            long age = System.currentTimeMillis() - c.get("t").getAsLong();
            String st = c.get("s").getAsString();
            if (!st.equals("NOT_FOUND") || age < 24L * 3600 * 1000) return fromCache(t.id(), c);
        }
        String title = FEAT.matcher(SUFFIX.matcher(t.title()).replaceAll("")).replaceAll("").trim();
        String artist = t.artist().contains(",") ? t.artist().substring(0, t.artist().indexOf(',')).trim() : t.artist();
        long sec = Math.round(t.durationMs() / 1000.0);
        JsonObject hit = null;
        Http.Resp r = null;
        if (sec > 0) r = Http.get("https://lrclib.net/api/get?track_name=" + Http.enc(title) + "&artist_name=" + Http.enc(artist)
                + "&album_name=" + Http.enc(t.album()) + "&duration=" + sec, null, 2 << 20);
        if (r != null && r.code() == 200) hit = JsonParser.parseString(r.text()).getAsJsonObject();
        else if (r == null || r.code() == 404) {
            var s = Http.get("https://lrclib.net/api/search?track_name=" + Http.enc(title) + "&artist_name=" + Http.enc(artist), null, 4 << 20);
            if (s.code() == 200) {
                JsonArray arr = JsonParser.parseString(s.text()).getAsJsonArray(); JsonObject best = null;
                for (JsonElement e : arr) {
                    JsonObject o = e.getAsJsonObject();
                    boolean synced = has(o, "syncedLyrics"); double d = o.has("duration") && !o.get("duration").isJsonNull() ? o.get("duration").getAsDouble() : -99;
                    if (sec > 0 && Math.abs(d - sec) > 5) continue;
                    if (best == null || (synced && !has(best, "syncedLyrics"))) best = o;
                }
                hit = best;
            }
        } else if (r.code() == 429 || r.code() >= 500) return new Result(t.id(), Status.ERROR, List.of(), "");
        String synced = hit != null && has(hit, "syncedLyrics") ? hit.get("syncedLyrics").getAsString() : "";
        String plain = hit != null && has(hit, "plainLyrics") ? hit.get("plainLyrics").getAsString() : "";
        List<Lrc.Line> lines = Lrc.parse(synced);
        Status st = lines.size() >= 2 ? Status.SYNCED : !plain.isEmpty() ? Status.PLAIN : Status.NOT_FOUND;
        if (st != Status.SYNCED) lines = List.of();
        Files.createDirectories(dir);
        JsonObject c = new JsonObject(); c.addProperty("t", System.currentTimeMillis()); c.addProperty("s", st.name()); c.addProperty("lrc", st == Status.SYNCED ? synced : ""); c.addProperty("plain", plain);
        Files.writeString(f, c.toString());
        return new Result(t.id(), st, lines, plain);
    }

    private static boolean has(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() && !o.get(k).getAsString().isBlank(); }

    private static Result fromCache(String id, JsonObject c) {
        Status st = Status.valueOf(c.get("s").getAsString());
        List<Lrc.Line> l = st == Status.SYNCED ? Lrc.parse(c.get("lrc").getAsString()) : List.of();
        return new Result(id, st, l, c.has("plain") ? c.get("plain").getAsString() : "");
    }

    public static void shutdown() { EX.shutdownNow(); }
}
