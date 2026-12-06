package com.nextfam.audio;

import com.nextfam.config.NfConfig;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Sound milik pemain: config/nextfam/sounds/*.mp3|*.ogg.
 * MP3 -> decode (JLayer) -> encode OGG Vorbis -> disimpan di sounds/cache/ (dipakai ulang selama file sumber tidak berubah).
 * OGG -> divalidasi dengan decode; tidak dikonversi ulang. Semua pekerjaan berjalan di executor latar (bukan render thread).
 * Panjang dibatasi 10 detik (ini untuk hit sound).
 */
public final class CustomSounds {
    private CustomSounds() {}
    public enum State { QUEUED, CONVERTING, READY, FAILED }

    public static final class Entry {
        public final String name; public final Path path; public final boolean mp3; final String sig;
        public volatile State state = State.QUEUED; public volatile String error = "";
        public volatile Pcm pcm; public volatile byte[] bytes;
        Entry(Path p, String sig) { this.path = p; this.name = p.getFileName().toString(); this.mp3 = name.toLowerCase(Locale.ROOT).endsWith(".mp3"); this.sig = sig; }
    }

    private static final Map<String, Entry> ENTRIES = new ConcurrentSkipListMap<>();
    private static final ExecutorService EX = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "NextFam-AudioConvert"); t.setDaemon(true); return t; });
    private static final double MAX_SECONDS = 10.0;
    private static final long MAX_FILE = 25L * 1024 * 1024;
    public static volatile String lastError = "";

    public static Path dir() { return NfConfig.dir().resolve("sounds"); }
    public static Path cacheDir() { return dir().resolve("cache"); }
    public static List<Entry> list() { return new ArrayList<>(ENTRIES.values()); }
    public static Entry get(String name) { return ENTRIES.get(name); }

    /** Memindai folder, mulai konversi untuk file baru/berubah. */
    public static void rescan() {
        EX.execute(() -> {
            try {
                Files.createDirectories(cacheDir());
                Path readme = dir().resolve("README.txt");
                if (!Files.exists(readme)) Files.writeString(readme, "Put .mp3 or .ogg files here. MP3 files are converted automatically to OGG Vorbis (cache/).\nThen pick them in NextFam > Hit Sound > Sound Selector > My Custom Sounds.\nMax length 10 seconds per sound.\n");
                Set<String> seen = new HashSet<>();
                try (var st = Files.list(dir())) {
                    for (Path p : (Iterable<Path>) st.sorted()::iterator) {
                        String n = p.getFileName().toString(), low = n.toLowerCase(Locale.ROOT);
                        if (!Files.isRegularFile(p) || !(low.endsWith(".mp3") || low.endsWith(".ogg"))) continue;
                        seen.add(n);
                        String sig = Files.size(p) + ":" + Files.getLastModifiedTime(p).toMillis();
                        Entry old = ENTRIES.get(n);
                        if (old != null && old.sig.equals(sig) && old.state != State.FAILED) continue;
                        Entry e = new Entry(p, sig); ENTRIES.put(n, e);
                        EX.execute(() -> process(e));
                    }
                }
                ENTRIES.keySet().removeIf(k -> !seen.contains(k));
            } catch (Throwable t) { lastError = "Scan failed: " + t.getClass().getSimpleName(); }
        });
    }

    private static void process(Entry e) {
        e.state = State.CONVERTING;
        try {
            long size = Files.size(e.path);
            if (size > MAX_FILE) throw new IOException("file is larger than 25 MB");
            Pcm pcm;
            if (!e.mp3) {
                pcm = OggDecoder.decode(Files.readAllBytes(e.path), MAX_SECONDS);            // validasi + decode
            } else {
                String base = e.name.substring(0, e.name.length() - 4);
                Path ogg = cacheDir().resolve(base + ".ogg"), meta = cacheDir().resolve(base + ".ogg.meta");
                if (Files.exists(ogg) && Files.exists(meta) && e.sig.equals(Files.readString(meta).trim())) {
                    try { pcm = OggDecoder.decode(Files.readAllBytes(ogg), MAX_SECONDS); }
                    catch (IOException bad) { pcm = convert(e, ogg, meta); }                  // cache rusak -> konversi ulang
                } else pcm = convert(e, ogg, meta);
            }
            e.pcm = pcm; e.bytes = SoundPlayer.toBytes(pcm.data()); e.state = State.READY; e.error = "";
        } catch (Throwable t) {
            e.state = State.FAILED;
            e.error = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            if (e.error.length() > 70) e.error = e.error.substring(0, 70);
        }
    }

    private static Pcm convert(Entry e, Path ogg, Path meta) throws Exception {
        if (!Mp3Decoder.available()) throw new IOException("MP3 decoder not available (JLayer missing)");
        Pcm raw = Mp3Decoder.decode(Files.readAllBytes(e.path), MAX_SECONDS + 1).mono().limit(MAX_SECONDS);
        byte[] out = OggVorbisEncoder.encode(raw.data(), raw.rate());
        Files.createDirectories(ogg.getParent());
        Path tmp = ogg.resolveSibling(ogg.getFileName() + ".tmp");
        Files.write(tmp, out);
        Pcm back = OggDecoder.decode(out, MAX_SECONDS);                                           // pastikan hasilnya OGG Vorbis valid
        try { Files.move(tmp, ogg, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (Exception ex) { Files.move(tmp, ogg, StandardCopyOption.REPLACE_EXISTING); }
        Files.writeString(meta, e.sig);
        return back;
    }

    public static void clearCache() {
        EX.execute(() -> {
            try (var st = Files.list(cacheDir())) { st.forEach(p -> { try { Files.deleteIfExists(p); } catch (Exception ignored) {} }); }
            catch (Exception ignored) {}
            ENTRIES.clear();
            rescan();
        });
    }

    public static void shutdown() { EX.shutdownNow(); }
}
