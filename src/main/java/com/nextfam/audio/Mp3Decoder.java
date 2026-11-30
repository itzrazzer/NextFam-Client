package com.nextfam.audio;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Arrays;

/** Decoder MP3 lewat JLayer (dimuat via refleksi agar build tidak bergantung pada library ini). */
public final class Mp3Decoder {
    private Mp3Decoder() {}

    public static boolean available() {
        try { Class.forName("javazoom.jl.decoder.Bitstream"); return true; } catch (Throwable t) { return false; }
    }

    public static Pcm decode(byte[] mp3, double maxSeconds) throws Exception {
        Class<?> bsC = Class.forName("javazoom.jl.decoder.Bitstream"), decC = Class.forName("javazoom.jl.decoder.Decoder"),
                hdrC = Class.forName("javazoom.jl.decoder.Header"), sbC = Class.forName("javazoom.jl.decoder.SampleBuffer");
        Object bs = bsC.getConstructor(InputStream.class).newInstance(new ByteArrayInputStream(mp3));
        Object dec = decC.getConstructor().newInstance();
        Method readFrame = bsC.getMethod("readFrame"), closeFrame = bsC.getMethod("closeFrame"), decodeFrame = decC.getMethod("decodeFrame", hdrC, bsC),
                getBuf = sbC.getMethod("getBuffer"), getLen = sbC.getMethod("getBufferLength"), getCh = sbC.getMethod("getChannelCount"), getFreq = sbC.getMethod("getSampleFrequency");
        short[] out = new short[1 << 16]; int n = 0, ch = 0, rate = 0;
        try {
            while (true) {
                Object h = readFrame.invoke(bs);
                if (h == null) break;
                Object sb = decodeFrame.invoke(dec, h, bs);
                ch = (Integer) getCh.invoke(sb); rate = (Integer) getFreq.invoke(sb);
                short[] buf = (short[]) getBuf.invoke(sb); int len = (Integer) getLen.invoke(sb);
                if (n + len > out.length) out = Arrays.copyOf(out, Math.max(out.length * 2, n + len));
                System.arraycopy(buf, 0, out, n, len); n += len;
                closeFrame.invoke(bs);
                if (rate > 0 && ch > 0 && n / ch >= maxSeconds * rate) break;
            }
        } catch (Exception e) { if (n == 0) throw e; }       // file rusak di tengah: pakai bagian yang berhasil didecode
        if (n == 0 || ch == 0 || rate == 0) throw new IllegalStateException("no audio frames found");
        return new Pcm(Arrays.copyOf(out, n), ch, rate);
    }
}
