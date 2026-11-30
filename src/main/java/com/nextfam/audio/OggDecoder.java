package com.nextfam.audio;

import org.lwjgl.stb.STBVorbis;
import org.lwjgl.stb.STBVorbisInfo;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;

/** Decoder OGG Vorbis memakai stb_vorbis yang sudah disertakan Minecraft (LWJGL). Juga dipakai untuk validasi file. */
public final class OggDecoder {
    private OggDecoder() {}

    public static Pcm decode(byte[] ogg, double maxSeconds) throws IOException {
        ByteBuffer data = MemoryUtil.memAlloc(ogg.length);
        try {
            data.put(ogg).flip();
            try (MemoryStack st = MemoryStack.stackPush()) {
                IntBuffer err = st.mallocInt(1);
                long h = STBVorbis.stb_vorbis_open_memory(data, err, null);
                if (h == 0L) throw new IOException("not a valid OGG Vorbis file (error " + err.get(0) + ")");
                try {
                    STBVorbisInfo info = STBVorbisInfo.malloc(st);
                    STBVorbis.stb_vorbis_get_info(h, info);
                    int ch = info.channels(), rate = info.sample_rate();
                    if (ch < 1 || ch > 2 || rate < 4000) throw new IOException("unsupported audio format");
                    long total = STBVorbis.stb_vorbis_stream_length_in_samples(h);
                    long cap = (long) (maxSeconds * rate);
                    int frames = (int) (total > 0 ? Math.min(total, cap) : cap);
                    ShortBuffer buf = MemoryUtil.memAllocShort(frames * ch);
                    try {
                        int got = STBVorbis.stb_vorbis_get_samples_short_interleaved(h, ch, buf);
                        if (got <= 0) throw new IOException("file contains no audio");
                        short[] out = new short[got * ch];
                        buf.rewind(); buf.get(out);
                        return new Pcm(out, ch, rate);
                    } finally { MemoryUtil.memFree(buf); }
                } finally { STBVorbis.stb_vorbis_close(h); }
            }
        } finally { MemoryUtil.memFree(data); }
    }
}
