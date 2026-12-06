package com.nextfam.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nextfam.audio.Http;
import com.nextfam.config.NfConfig;
import net.minecraft.client.MinecraftClient;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;

/**
 * SATU koneksi Spotify untuk HUD dan Floating Lyrics. Semua jaringan di thread latar; render thread hanya membaca snapshot volatile.
 * Polling: 1 request / beberapa detik (bukan per frame); progres di-interpolasi lokal.
 */
public final class SpotifyManager {
    private SpotifyManager() {}

    public enum Status { OFF, IDLE, NEEDS_SETUP, NEEDS_LOGIN, LOGIN_PENDING, CONNECTING, CONNECTED, NO_PLAYBACK, RATE_LIMITED, RECONNECTING, REVOKED, ERROR }
    public record Track(String id, String title, String artist, String album, String coverUrl, long durationMs) {}

    public static volatile Status status = Status.OFF;
    public static volatile String message = "";
    public static volatile Track track;
    public static volatile boolean playing;
    public static volatile long trackChangeNano, pausedSinceNano, playStartNano;
    private static volatile long progressMs, sampleNano;
    public static volatile int[] cover, prevCover;           // 32x32 ARGB
    private static volatile String coverFor = "";

    private static final TokenStore STORE = new TokenStore(NfConfig.dir());
    private static final Map<String, int[]> COVER_CACHE = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, int[]> e) { return size() > 8; }
    });
    private static ScheduledExecutorService ex;
    private static ExecutorService loginEx;
    private static volatile boolean running, wanted, loginTried, autoLoginOn = true;
    private static volatile int activeSource = -1;                 // 0 = Windows media (tanpa login), 1 = Web API
    private static volatile boolean anySourceOn;
    private static long approxPos, approxNano; private static String approxId = "";
    private static volatile int pollSeconds = 3;
    private static String clientId = ""; private static int port = 48721;
    private static SpotifyAuth.Tokens tokens;
    private static int fails; private static ScheduledFuture<?> next;
    private static long lastNotify;

    // ---------- API untuk render thread ----------
    public static boolean hasTrack() { return track != null; }
    public static long positionMs() {
        Track t = track; if (t == null) return 0;
        long p = progressMs + (playing ? (System.nanoTime() - sampleNano) / 1_000_000L : 0);
        return Math.max(0, Math.min(t.durationMs(), p));
    }
    public static boolean tokensStored() { return STORE.exists(); }
    public static String clientId() { return clientId; }
    public static int port() { return port; }

    public static String statusText() {
        return switch (status) {
            case OFF -> "Off"; case IDLE -> "Ready (turn on Spotify HUD or Lyrics)"; case NEEDS_SETUP -> "Client ID needed"; case NEEDS_LOGIN -> "Login required";
            case LOGIN_PENDING -> "Waiting for browser login..."; case CONNECTING -> "Connecting..."; case CONNECTED -> "Connected";
            case NO_PLAYBACK -> "Connected - nothing playing"; case RATE_LIMITED -> "Rate limited, waiting"; case RECONNECTING -> "Reconnecting...";
            case REVOKED -> "Access revoked - log in again"; case ERROR -> message.isEmpty() ? "Error" : message;
        };
    }

    /** Dipanggil tiap tick: enabled = toggle Spotify Integration, consumers = HUD atau Lyrics aktif. */
    public static void update(boolean enabled, boolean consumers, int pollSec, boolean autoLogin, int src, boolean any) {
        wanted = consumers; autoLoginOn = autoLogin; pollSeconds = Math.max(2, Math.min(15, pollSec));
        if (running && src != activeSource) stop();
        if (enabled && !running) { activeSource = src; anySourceOn = any; start(); }
        else if (!enabled && running) stop();
        if (running && activeSource == 0) {
            if (any != anySourceOn) { anySourceOn = any; LocalMedia.stop(); }
            if (consumers && !LocalMedia.isRunning()) LocalMedia.start(anySourceOn);
            else if (!consumers && LocalMedia.isRunning()) { LocalMedia.stop(); status = Status.IDLE; }
            else if (!consumers && status == Status.CONNECTING) status = Status.IDLE;
        }
    }

    // ---------- siklus hidup ----------
    private static synchronized void start() {
        running = true;
        if (activeSource == 0) { status = Status.CONNECTING; return; }     // mode Windows media: dijalankan oleh update()
        ex = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "NextFam-Spotify"); t.setDaemon(true); return t; });
        ex.execute(SpotifyManager::boot);
    }

    public static synchronized void stop() {                 // token TIDAK dihapus
        running = false; status = Status.OFF; playing = false; track = null;
        LocalMedia.stop();
        if (next != null) next.cancel(false);
        if (ex != null) { ex.shutdownNow(); ex = null; }
        if (loginEx != null) { loginEx.shutdownNow(); loginEx = null; }
    }

    /** Dipanggil saat client ditutup. */
    public static void shutdown() { stop(); }

    private static void loadConfig() {
        var o = NfConfig.read("spotify.json");
        clientId = o.has("clientId") ? o.get("clientId").getAsString().trim() : "";
        port = o.has("port") ? o.get("port").getAsInt() : 48721;
        var w = new JsonObject(); w.addProperty("clientId", clientId); w.addProperty("port", port);
        w.addProperty("note", "Create an app at developer.spotify.com/dashboard, add Redirect URI http://127.0.0.1:" + port + "/callback. The Client ID is public; never put a secret here.");
        NfConfig.write("spotify.json", w);
    }

    public static void setClientId(String id) {
        String c = id == null ? "" : id.trim();
        if (!c.matches("[A-Za-z0-9]{16,64}")) { Notify.show("That does not look like a Spotify Client ID"); return; }
        var w = new JsonObject(); w.addProperty("clientId", c); w.addProperty("port", port);
        NfConfig.write("spotify.json", w);
        clientId = c; loginTried = false;
        if (running) { stop(); start(); }
        Notify.show("Spotify Client ID saved");
    }

    private static void boot() {
        loadConfig();
        if (clientId.isEmpty()) { status = Status.NEEDS_SETUP; return; }
        String rt = STORE.load();
        if (rt != null) { tokens = new SpotifyAuth.Tokens(null, rt, 0); status = Status.CONNECTING; schedule(0); }
        else {
            status = Status.NEEDS_LOGIN;
            if (!loginTried && autoLoginOn) { loginTried = true; login(); }          // pertama kali: buka browser otomatis (sekali per sesi)
        }
    }

    public static void login() {
        if (!running || clientId.isEmpty()) return;
        if (status == Status.LOGIN_PENDING) return;
        status = Status.LOGIN_PENDING;
        loginEx = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "NextFam-SpotifyLogin"); t.setDaemon(true); return t; });
        loginEx.execute(() -> {
            try {
                String verifier = Pkce.verifier(), state = Pkce.state();
                String url = SpotifyAuth.authUrl(clientId, port, Pkce.challenge(verifier), state);
                openBrowser(url);
                String code = SpotifyAuth.waitForCode(port, state, 180);
                tokens = SpotifyAuth.exchange(clientId, port, code, verifier);
                STORE.save(tokens.refresh());
                status = Status.CONNECTING; fails = 0;
                Notify.show("Spotify connected");
                schedule(0);
            } catch (Throwable t) {
                status = Status.NEEDS_LOGIN; message = t.getMessage() == null ? "Login failed" : t.getMessage();
                Notify.show("Spotify login failed: " + message);
            }
        });
    }

    public static void openBrowser(String url) { openUrl(url); }

    public static void openUrl(String url) {
        boolean ok = false;
        try { net.minecraft.util.Util.getOperatingSystem().open(java.net.URI.create(url)); ok = true; } catch (Throwable ignored) {}
        if (!ok) {
            try { java.awt.Desktop.getDesktop().browse(java.net.URI.create(url)); ok = true; } catch (Throwable ignored) {}
        }
        if (!ok) MinecraftClient.getInstance().execute(() -> MinecraftClient.getInstance().keyboard.setClipboard(url));
        Notify.show(ok ? "Spotify login opened in your browser" : "Login link copied to clipboard - paste it in your browser");
    }

    public static void disconnect() {
        STORE.clear(); tokens = null; track = null; playing = false; cover = null; prevCover = null; loginTried = true;
        if (next != null) next.cancel(false);
        if (running) status = clientId.isEmpty() ? Status.NEEDS_SETUP : Status.NEEDS_LOGIN;
        Notify.show("Spotify disconnected");
    }

    // ---------- polling ----------
    private static synchronized void schedule(long delayMs) {
        if (!running || ex == null) return;
        if (next != null) next.cancel(false);
        try { next = ex.schedule(SpotifyManager::poll, delayMs, TimeUnit.MILLISECONDS); } catch (RejectedExecutionException ignored) {}
    }

    private static void ensureToken() throws IOException {
        if (tokens == null) throw new SpotifyAuth.AuthException("not logged in", true);
        if (tokens.access() == null || System.currentTimeMillis() > tokens.expiresAtMs() - 60_000) {
            tokens = SpotifyAuth.refresh(clientId, tokens.refresh());
            if (!tokens.refresh().equals(STORE.load())) { try { STORE.save(tokens.refresh()); } catch (Exception ignored) {} }
        }
    }

    private static void poll() {
        if (!running) return;
        try {
            if (!wanted) { schedule(2000); return; }                 // tidak ada HUD / lirik aktif: jangan memanggil API
            ensureToken();
            var r = Http.get("https://api.spotify.com/v1/me/player?additional_types=episode",
                    Map.of("Authorization", "Bearer " + tokens.access()), 1 << 20);
            switch (r.code()) {
                case 200 -> { fails = 0; apply(JsonParser.parseString(r.text()).getAsJsonObject()); }
                case 204 -> { fails = 0; noPlayback(); }
                case 401 -> { tokens = new SpotifyAuth.Tokens(null, tokens.refresh(), 0); schedule(300); return; }
                case 403 -> { status = Status.ERROR; message = "Spotify refused access (add your account to the app's users in the dashboard)"; schedule(30_000); return; }
                case 429 -> { status = Status.RATE_LIMITED; long d = Math.max(2, r.retryAfter()) * 1000L; if (System.currentTimeMillis() - lastNotify > 60000) { lastNotify = System.currentTimeMillis(); Notify.show("Spotify rate limit - waiting " + (d / 1000) + "s"); } schedule(d); return; }
                default -> { backoff("Spotify error " + r.code()); return; }
            }
            long delay = playing ? pollSeconds * 1000L : (status == Status.NO_PLAYBACK ? 8000 : 5000);
            schedule(delay);
        } catch (SpotifyAuth.AuthException a) {
            if (a.revoked) {
                STORE.clear(); tokens = null; track = null; playing = false; status = Status.REVOKED;
                Notify.show("Spotify access was revoked - open the Spotify settings to log in again");
            } else backoff(a.getMessage());
        } catch (Throwable t) { backoff(t.getClass().getSimpleName()); }
    }

    private static void backoff(String why) {
        fails++; status = Status.RECONNECTING; message = why;
        long d = Math.min(60_000L, 2000L << Math.min(5, fails));
        if (fails == 3) Notify.show("Spotify connection problem - retrying");
        schedule(d);
    }

    private static void noPlayback() {
        if (playing) pausedSinceNano = System.nanoTime();
        playing = false; status = Status.NO_PLAYBACK;
        track = null;
    }

    private static void apply(JsonObject o) {
        JsonElement it = o.get("item");
        if (it == null || it.isJsonNull()) { noPlayback(); return; }
        JsonObject item = it.getAsJsonObject();
        boolean isPlaying = o.has("is_playing") && o.get("is_playing").getAsBoolean();
        long prog = o.has("progress_ms") && !o.get("progress_ms").isJsonNull() ? o.get("progress_ms").getAsLong() : 0;
        String id = item.has("id") && !item.get("id").isJsonNull() ? item.get("id").getAsString() : item.get("name").getAsString();
        String title = item.get("name").getAsString();
        long dur = item.has("duration_ms") ? item.get("duration_ms").getAsLong() : 0;
        String artist = "", album = ""; JsonArray imgs = null;
        if (item.has("artists")) { List<String> n = new ArrayList<>(); for (JsonElement a : item.getAsJsonArray("artists")) n.add(a.getAsJsonObject().get("name").getAsString()); artist = String.join(", ", n); }
        if (item.has("album") && item.get("album").isJsonObject()) { JsonObject al = item.getAsJsonObject("album"); album = al.get("name").getAsString(); if (al.has("images")) imgs = al.getAsJsonArray("images"); }
        if (item.has("show") && item.get("show").isJsonObject()) { JsonObject sh = item.getAsJsonObject("show"); artist = sh.get("name").getAsString(); if (imgs == null && item.has("images")) imgs = item.getAsJsonArray("images"); }
        String cover = pickCover(imgs);
        commit(new Track(id, title, artist, album, cover, dur), isPlaying, prog, null);
    }

    /** Dipakai mode Web API dan mode Windows media: satu tempat untuk mengganti lagu / status. */
    private static void commit(Track nt, boolean isPlaying, long prog, int[] px) {
        Track old = track;
        boolean changed = old == null || !old.id().equals(nt.id());
        long now = System.nanoTime();
        if (isPlaying && !playing) playStartNano = now;
        if (!isPlaying && playing) pausedSinceNano = now;
        progressMs = prog; sampleNano = now; playing = isPlaying; status = Status.CONNECTED; message = "";
        if (changed) {
            prevCover = cover; cover = px; trackChangeNano = now; track = nt;
            if (isAd(nt)) LyricsManager.skip(nt); else LyricsManager.request(nt);
            if (px == null && !nt.coverUrl().isEmpty() && !"local".equals(nt.coverUrl())) loadCover(nt.coverUrl());
        } else { track = nt; if (px != null) cover = px; }
    }

    private static boolean isAd(Track t) { return t.title().equalsIgnoreCase("Advertisement") || (t.artist().equals("Spotify") && t.album().isEmpty()); }

    // ---------- mode Windows media (tanpa login / Premium) ----------
    public static void localError(String msg) { status = Status.ERROR; message = msg; }
    public static void localNone() { noPlayback(); message = ""; }
    public static void localPausedNoTrack() { if (playing) pausedSinceNano = System.nanoTime(); playing = false; if (track != null) status = Status.CONNECTED; else status = Status.NO_PLAYBACK; }

    public static void localUpdate(String title, String artist, String album, boolean isPlaying, long posMs, long durMs, int[] px) {
        String id = (artist + "|" + title + "|" + album).toLowerCase(Locale.ROOT);
        long now = System.nanoTime();
        if (durMs <= 0 && posMs <= 0) {                     // sumber tidak memberi posisi: perkirakan dari waktu pemutaran
            if (!id.equals(approxId)) { approxId = id; approxPos = 0; approxNano = now; }
            else { if (isPlaying) approxPos += (now - approxNano) / 1_000_000L; approxNano = now; }
            posMs = approxPos;
        } else { approxId = id; approxPos = posMs; approxNano = now; }
        commit(new Track(id, title, artist, album, "local", durMs), isPlaying, posMs, px);
    }

    public static int[] toCover(BufferedImage im) {
        int[] px = new int[32 * 32]; int w = im.getWidth(), h = im.getHeight();
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
            int x0 = x * w / 32, x1 = Math.max(x0 + 1, (x + 1) * w / 32), y0 = y * h / 32, y1 = Math.max(y0 + 1, (y + 1) * h / 32);
            long rr = 0, gg = 0, bb = 0; int n = 0;
            for (int yy = y0; yy < y1 && yy < h; yy++) for (int xx = x0; xx < x1 && xx < w; xx++) { int p = im.getRGB(xx, yy); rr += (p >> 16) & 255; gg += (p >> 8) & 255; bb += p & 255; n++; }
            n = Math.max(1, n);
            px[y * 32 + x] = 0xFF000000 | ((int) (rr / n) << 16) | ((int) (gg / n) << 8) | (int) (bb / n);
        }
        return px;
    }

    private static String pickCover(JsonArray imgs) {
        if (imgs == null || imgs.size() == 0) return "";
        String best = ""; int bw = Integer.MAX_VALUE;
        for (JsonElement e : imgs) {
            JsonObject i = e.getAsJsonObject(); int w = i.has("width") && !i.get("width").isJsonNull() ? i.get("width").getAsInt() : 300;
            if (w >= 64 && w < bw) { bw = w; best = i.get("url").getAsString(); }
        }
        return best.isEmpty() ? imgs.get(imgs.size() - 1).getAsJsonObject().get("url").getAsString() : best;
    }

    private static void loadCover(String url) {
        coverFor = url;
        if (url.isEmpty()) return;
        int[] c = COVER_CACHE.get(url);
        if (c != null) { cover = c; return; }
        ExecutorService e = ex; if (e == null) return;
        try {
            e.execute(() -> {
                try {
                    var r = Http.get(url, null, 2 << 20);
                    if (r.code() != 200) return;
                    BufferedImage im = ImageIO.read(new ByteArrayInputStream(r.body()));
                    if (im == null) return;
                    int[] px = toCover(im);
                    COVER_CACHE.put(url, px);
                    if (url.equals(coverFor)) cover = px;
                } catch (Throwable ignored) {}
            });
        } catch (RejectedExecutionException ignored) {}
    }
}
