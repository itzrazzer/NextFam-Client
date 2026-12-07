package com.nextfam.audio;

/** Audio PCM 16-bit (interleaved). */
public record Pcm(short[] data, int channels, int rate) {
    public double seconds() { return data.length / (double) Math.max(1, channels) / Math.max(1, rate); }

    public Pcm mono() {
        if (channels == 1) return this;
        int n = data.length / channels; short[] m = new short[n];
        for (int i = 0; i < n; i++) { int s = 0; for (int c = 0; c < channels; c++) s += data[i * channels + c]; m[i] = (short) (s / channels); }
        return new Pcm(m, 1, rate);
    }

    public Pcm limit(double maxSeconds) {
        int maxFrames = (int) (maxSeconds * rate);
        if (data.length / channels <= maxFrames) return this;
        return new Pcm(java.util.Arrays.copyOf(data, maxFrames * channels), channels, rate);
    }
}
