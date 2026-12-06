package com.nextfam.music;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parser format LRC (lirik bertimestamp). Tidak mengarang timestamp: baris tanpa timestamp diabaikan. */
public final class Lrc {
    private Lrc() {}
    public record Line(long ms, String text) {}

    private static final Pattern TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
    private static final Pattern OFFSET = Pattern.compile("\\[offset:\\s*([+-]?\\d+)\\s*]", Pattern.CASE_INSENSITIVE);

    public static List<Line> parse(String lrc) {
        List<Line> out = new ArrayList<>();
        if (lrc == null) return out;
        long offset = 0;
        Matcher om = OFFSET.matcher(lrc);
        if (om.find()) { try { offset = Long.parseLong(om.group(1)); } catch (NumberFormatException ignored) {} }
        for (String raw : lrc.split("\\r?\\n")) {
            Matcher m = TIME.matcher(raw);
            List<Long> times = new ArrayList<>(); int end = 0;
            while (m.find() && m.start() == end) {
                long min = Long.parseLong(m.group(1)), sec = Long.parseLong(m.group(2));
                String f = m.group(3); long ms = 0;
                if (f != null) { ms = Long.parseLong(f); if (f.length() == 1) ms *= 100; else if (f.length() == 2) ms *= 10; }
                if (sec >= 60) { times.clear(); break; }                      // timestamp tidak valid
                times.add(min * 60_000 + sec * 1000 + ms - offset); end = m.end();
            }
            if (times.isEmpty()) continue;
            String text = raw.substring(end).trim();
            for (long t : times) out.add(new Line(Math.max(0, t), text));
        }
        out.sort(Comparator.comparingLong(Line::ms));
        return out;
    }

    /** Indeks baris aktif pada posisi ms, atau -1 jika belum ada baris yang dimulai. */
    public static int indexAt(List<Line> lines, long ms) {
        int lo = 0, hi = lines.size() - 1, ans = -1;
        while (lo <= hi) { int mid = (lo + hi) >>> 1; if (lines.get(mid).ms() <= ms) { ans = mid; lo = mid + 1; } else hi = mid - 1; }
        return ans;
    }
}
