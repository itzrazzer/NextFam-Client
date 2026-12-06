package com.nextfam.audio;

import javax.sound.sampled.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Pemutar untuk sound custom (PCM hasil decode OGG) lewat Java Sound. Dijalankan di thread terpisah agar tidak menunda main thread. */
public final class SoundPlayer {
    private SoundPlayer() {}
    private static final ExecutorService EX = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "NextFam-Audio"); t.setDaemon(true); return t; });
    private static final AtomicInteger ACTIVE = new AtomicInteger();
    private static volatile Clip previewClip;
    private static volatile boolean warmed;

    public static byte[] toBytes(short[] s) {
        byte[] b = new byte[s.length * 2];
        for (int i = 0; i < s.length; i++) { b[2 * i] = (byte) s[i]; b[2 * i + 1] = (byte) (s[i] >> 8); }
        return b;
    }

    /** Menyiapkan mixer lebih awal supaya hit pertama tidak tertunda. */
    public static void warmUp() {
        if (warmed) return; warmed = true;
        EX.execute(() -> { try { Clip c = AudioSystem.getClip(); c.close(); } catch (Throwable ignored) {} });
    }

    public static void play(byte[] bytes, int channels, int rate, float volume, float pitch, boolean preview) {
        if (ACTIVE.get() >= 8) return;                       // jangan menumpuk terlalu banyak
        EX.execute(() -> {
            try {
                AudioFormat fmt = new AudioFormat(Math.max(8000f, Math.min(96000f, rate * pitch)), 16, channels, true, false);
                Clip clip = AudioSystem.getClip();
                clip.open(fmt, bytes, 0, bytes.length);
                if (clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) {
                    FloatControl g = (FloatControl) clip.getControl(FloatControl.Type.MASTER_GAIN);
                    float db = (float) (20.0 * Math.log10(Math.max(0.0001, volume)));
                    g.setValue(Math.max(g.getMinimum(), Math.min(g.getMaximum(), db)));
                }
                ACTIVE.incrementAndGet();
                clip.addLineListener(ev -> { if (ev.getType() == LineEvent.Type.STOP) { clip.close(); ACTIVE.decrementAndGet(); } });
                if (preview) { stopPreview(); previewClip = clip; }
                clip.start();
            } catch (Throwable ignored) {}
        });
    }

    public static void stopPreview() {
        Clip c = previewClip; previewClip = null;
        if (c != null) { try { c.stop(); } catch (Throwable ignored) {} }
    }

    public static void shutdown() { stopPreview(); EX.shutdownNow(); }
}
