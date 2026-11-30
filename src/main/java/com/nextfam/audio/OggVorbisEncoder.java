package com.nextfam.audio;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Encoder OGG Vorbis (mono) murni Java, tanpa dependency.
 * Desain sederhana: satu ukuran blok (2048), floor tipe 1 datar (2 titik, berfungsi sebagai gain per blok),
 * residue tipe 1 dengan kuantisasi seragam 64 level + kode Huffman. Cocok untuk efek suara (hit sound).
 */
public final class OggVorbisEncoder {
    private OggVorbisEncoder() {}

    private static final int N = 2048, HALF = N / 2, PART = 16, LEVELS = 64, MAXQ = 31;
    private static final double SCALE = 0.001953125;     // dikalibrasi terhadap decoder (lihat tes)

    // ---------- bit writer (LSB-first) ----------
    private static final class Bits {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        long acc; int n;
        void w(long v, int bits) {
            acc |= (v & ((1L << bits) - 1)) << n; n += bits;
            while (n >= 8) { out.write((int) (acc & 0xFF)); acc >>>= 8; n -= 8; }
        }
        byte[] bytes() { if (n > 0) { out.write((int) (acc & 0xFF)); acc = 0; n = 0; } return out.toByteArray(); }
    }

    // ---------- tabel dB floor1 ----------
    private static final double[] DB = new double[256];
    static {
        double first = 1.0649863e-07, r = Math.pow(1.0 / first, 1.0 / 255.0);
        for (int i = 0; i < 256; i++) DB[i] = first * Math.pow(r, i);
        DB[255] = 1.0;
    }

    // ---------- Huffman ----------
    private static int[] huffLengths(long[] w) {
        int n = w.length;
        PriorityQueue<long[]> pq = new PriorityQueue<>((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]));
        int[] parent = new int[2 * n]; Arrays.fill(parent, -1);
        for (int i = 0; i < n; i++) pq.add(new long[]{w[i], i});
        int next = n;
        while (pq.size() > 1) {
            long[] a = pq.poll(), b = pq.poll();
            parent[(int) a[1]] = next; parent[(int) b[1]] = next;
            pq.add(new long[]{a[0] + b[0], next}); next++;
        }
        int[] len = new int[n];
        for (int i = 0; i < n; i++) { int d = 0, c = i; while (parent[c] != -1) { c = parent[c]; d++; } len[i] = Math.max(1, d); }
        return len;
    }

    /** Pemberian kode sesuai aturan Vorbis: tiap entry (urut indeks) mendapat simpul bebas paling kiri di kedalamannya. */
    private static final class Node { Node[] c = new Node[2]; boolean leaf, used; }
    private static boolean assign(Node n, int depth, int target, int[] path) {
        if (n.leaf) return false;
        if (depth == target) { if (n.used) return false; n.leaf = true; n.used = true; return true; }
        for (int b = 0; b < 2; b++) {
            if (n.c[b] == null) n.c[b] = new Node();
            path[depth] = b;
            if (assign(n.c[b], depth + 1, target, path)) { n.used = true; return true; }
        }
        return false;
    }
    private static int[] makeCodes(int[] len) {
        Node root = new Node(); int[] codes = new int[len.length]; int[] path = new int[40];
        for (int i = 0; i < len.length; i++) {
            if (!assign(root, 0, len[i], path)) throw new IllegalStateException("bad huffman");
            int c = 0; for (int d = 0; d < len[i]; d++) c = (c << 1) | path[d];
            codes[i] = c;
        }
        return codes;
    }
    private static void putCode(Bits b, int code, int len) {
        int rev = 0; for (int i = 0; i < len; i++) rev |= ((code >> i) & 1) << (len - 1 - i);
        b.w(rev, len);
    }

    private static long packFloat(double v) {
        long sign = 0; if (v < 0) { sign = 0x80000000L; v = -v; }
        int exp = (int) Math.floor(Math.log(v) / Math.log(2.0) + 0.001);
        long mant = Math.round(Math.scalb(v, 20 - exp));
        return sign | ((long) (exp + 768) << 21) | mant;
    }

    // ---------- konfigurasi codebook nilai ----------
    private static final int[] VAL_LEN = new int[LEVELS], VAL_CODE, ENTRY_OF_Q = new int[LEVELS], MULT_OF_ENTRY = new int[LEVELS];
    static {
        // prior Laplace: q = -32..31
        long[] w = new long[LEVELS];
        for (int q = -32; q < 32; q++) w[q + 32] = Math.max(2, Math.round(1_000_000 * Math.exp(-Math.abs(q + 0.0) / 2.2)));
        int[] lenByValue = huffLengths(w);
        // urutkan entry menurut panjang kode (kanonik) -> pemberian kode selalu valid
        Integer[] order = new Integer[LEVELS]; for (int i = 0; i < LEVELS; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> lenByValue[a] != lenByValue[b] ? Integer.compare(lenByValue[a], lenByValue[b]) : Integer.compare(a, b));
        for (int e = 0; e < LEVELS; e++) { MULT_OF_ENTRY[e] = order[e]; ENTRY_OF_Q[order[e]] = e; VAL_LEN[e] = lenByValue[order[e]]; }
        VAL_CODE = makeCodes(VAL_LEN);
    }

    // ---------- header ----------
    private static byte[] identHeader(int rate) {
        Bits b = new Bits();
        b.w(1, 8); for (char c : "vorbis".toCharArray()) b.w(c, 8);
        b.w(0, 32); b.w(1, 8); b.w(rate, 32); b.w(0, 32); b.w(0, 32); b.w(0, 32);
        b.w(11, 4); b.w(11, 4); b.w(1, 1);
        return b.bytes();
    }
    private static byte[] commentHeader() {
        Bits b = new Bits();
        b.w(3, 8); for (char c : "vorbis".toCharArray()) b.w(c, 8);
        byte[] v = "NextFam".getBytes(StandardCharsets.UTF_8);
        b.w(v.length, 32); for (byte x : v) b.w(x & 0xFF, 8);
        b.w(0, 32); b.w(1, 1);
        return b.bytes();
    }
    private static byte[] setupHeader() {
        Bits b = new Bits();
        b.w(5, 8); for (char c : "vorbis".toCharArray()) b.w(c, 8);
        b.w(1, 8);                                   // 2 codebook
        // codebook 0: class book (2 entry, panjang 1)
        b.w(0x564342, 24); b.w(1, 16); b.w(2, 24); b.w(0, 1); b.w(0, 1); b.w(0, 5); b.w(0, 5); b.w(0, 4);
        // codebook 1: nilai (64 entry, lookup tipe 1)
        b.w(0x564342, 24); b.w(1, 16); b.w(LEVELS, 24); b.w(0, 1); b.w(0, 1);
        for (int e = 0; e < LEVELS; e++) b.w(VAL_LEN[e] - 1, 5);
        b.w(1, 4); b.w(packFloat(-32.0), 32); b.w(packFloat(1.0), 32); b.w(6 - 1, 4); b.w(0, 1);
        for (int e = 0; e < LEVELS; e++) b.w(MULT_OF_ENTRY[e], 6);
        // time
        b.w(0, 6); b.w(0, 16);
        // floor: 1 floor tipe 1, tanpa partisi
        b.w(0, 6); b.w(1, 16); b.w(0, 5); b.w(0, 2); b.w(10, 4);
        // residue: 1 residue tipe 1
        b.w(0, 6); b.w(1, 16); b.w(0, 24); b.w(HALF, 24); b.w(PART - 1, 24); b.w(2 - 1, 6); b.w(0, 8);
        b.w(0, 3); b.w(0, 1);                        // kelas 0: tanpa buku
        b.w(1, 3); b.w(0, 1);                        // kelas 1: cascade pass 0
        b.w(1, 8);                                   // buku untuk kelas 1 pass 0 = codebook 1
        // mapping
        b.w(0, 6); b.w(0, 16); b.w(0, 1); b.w(0, 1); b.w(0, 2); b.w(0, 8); b.w(0, 8); b.w(0, 8);
        // mode
        b.w(0, 6); b.w(0, 1); b.w(0, 16); b.w(0, 16); b.w(0, 8);
        b.w(1, 1);
        return b.bytes();
    }

    // ---------- Ogg ----------
    private static final int[] CRC = new int[256];
    static {
        for (int i = 0; i < 256; i++) { int r = i << 24; for (int j = 0; j < 8; j++) r = (r & 0x80000000) != 0 ? (r << 1) ^ 0x04C11DB7 : r << 1; CRC[i] = r; }
    }
    private static final class OggOut {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final int serial = 0x4E46564B; int seq = 0;
        void page(List<byte[]> packets, long granule, int flags) {
            ByteArrayOutputStream seg = new ByteArrayOutputStream(), data = new ByteArrayOutputStream();
            for (byte[] p : packets) {
                int len = p.length;
                while (len >= 255) { seg.write(255); len -= 255; }
                seg.write(len); data.write(p, 0, p.length);
            }
            byte[] sg = seg.toByteArray(), dt = data.toByteArray();
            byte[] pg = new byte[27 + sg.length + dt.length];
            pg[0] = 'O'; pg[1] = 'g'; pg[2] = 'g'; pg[3] = 'S'; pg[4] = 0; pg[5] = (byte) flags;
            for (int i = 0; i < 8; i++) pg[6 + i] = (byte) (granule >>> (8 * i));
            for (int i = 0; i < 4; i++) pg[14 + i] = (byte) (serial >>> (8 * i));
            for (int i = 0; i < 4; i++) pg[18 + i] = (byte) (seq >>> (8 * i));
            pg[26] = (byte) sg.length;
            System.arraycopy(sg, 0, pg, 27, sg.length); System.arraycopy(dt, 0, pg, 27 + sg.length, dt.length);
            int crc = 0;
            for (byte x : pg) crc = (crc << 8) ^ CRC[((crc >>> 24) ^ (x & 0xFF)) & 0xFF];
            for (int i = 0; i < 4; i++) pg[22 + i] = (byte) (crc >>> (8 * i));
            out.write(pg, 0, pg.length); seq++;
        }
    }

    // ---------- MDCT ----------
    private static final double[] WIN = new double[N];
    private static float[] COS;     // [m][n] datar, dihitung malas
    static {
        for (int n = 0; n < N; n++) { double s = Math.sin(Math.PI * (n + 0.5) / N); WIN[n] = Math.sin(Math.PI / 2 * s * s); }
    }
    private static synchronized float[] cosTable() {
        if (COS == null) {
            float[] t = new float[HALF * N];
            for (int m = 0; m < HALF; m++) for (int n = 0; n < N; n++)
                t[m * N + n] = (float) Math.cos(2 * Math.PI / N * (n + 0.5 + N / 4.0) * (m + 0.5));
            COS = t;
        }
        return COS;
    }

    /** PCM 16-bit mono -> bytes file OGG Vorbis. */
    public static byte[] encode(short[] pcm, int rate) {
        float[] cos = cosTable();
        int s = pcm.length;
        int packets = (int) Math.ceil(s / (double) HALF) + 1;
        OggOut ogg = new OggOut();
        ogg.page(List.of(identHeader(rate)), 0, 0x02);
        ogg.page(List.of(commentHeader(), setupHeader()), 0, 0);

        List<byte[]> pending = new ArrayList<>(); int pendSeg = 0; long lastGran = 0;
        double[] xw = new double[N]; double[] X = new double[HALF];
        for (int k = 0; k < packets; k++) {
            int start = (k - 1) * HALF;
            for (int n = 0; n < N; n++) { int i = start + n; xw[n] = (i >= 0 && i < s ? pcm[i] / 32768.0 : 0.0) * WIN[n]; }
            double max = 0;
            for (int m = 0; m < HALF; m++) {
                double acc = 0; int base = m * N;
                for (int n = 0; n < N; n++) acc += xw[n] * cos[base + n];
                X[m] = acc * SCALE; max = Math.max(max, Math.abs(X[m]));
            }
            pending.add(blockPacket(X, max));
            pendSeg += pending.get(pending.size() - 1).length / 255 + 1;
            long gran = k == 0 ? 0 : (long) k * HALF;
            boolean last = k == packets - 1;
            if (last) gran = s;
            if (last || pendSeg > 200) {
                ogg.page(pending, gran, last ? 0x04 : 0);
                pending = new ArrayList<>(); pendSeg = 0;
            }
            lastGran = gran;
        }
        return ogg.out.toByteArray();
    }

    private static byte[] blockPacket(double[] X, double max) {
        Bits b = new Bits();
        b.w(0, 1);                                    // paket audio (mode 0, tanpa bit mode)
        int y = -1;
        if (max > DB[1] * 0.6) {
            for (int i = 1; i < 256; i++) if (DB[i] * MAXQ >= max) { y = i; break; }
            if (y < 0) y = 255;
        }
        if (y < 0) { b.w(0, 1); return b.bytes(); } // floor tak terpakai = blok senyap
        b.w(1, 1); b.w(y, 8); b.w(y, 8);
        double g = DB[y];
        int[] q = new int[HALF];
        for (int m = 0; m < HALF; m++) q[m] = (int) Math.max(-32, Math.min(31, Math.round(X[m] / g)));
        for (int p = 0; p < HALF / PART; p++) {
            boolean nz = false; for (int i = 0; i < PART; i++) if (q[p * PART + i] != 0) { nz = true; break; }
            b.w(nz ? 1 : 0, 1);                       // classbook: entry 0 / 1, kode 1 bit
            if (!nz) continue;
            for (int i = 0; i < PART; i++) { int e = ENTRY_OF_Q[q[p * PART + i] + 32]; putCode(b, VAL_CODE[e], VAL_LEN[e]); }
        }
        return b.bytes();
    }
}
