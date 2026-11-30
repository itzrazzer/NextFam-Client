package com.nextfam.audio;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** HTTP sederhana berbasis HttpURLConnection (java.base). Selalu dipanggil dari thread latar. */
public final class Http {
    private Http() {}
    public static final String UA = "NextFamClient/6.0 (Minecraft Fabric mod)";

    public record Resp(int code, byte[] body, Map<String, String> headers) {
        public String text() { return new String(body, StandardCharsets.UTF_8); }
        public int retryAfter() { try { return Integer.parseInt(headers.getOrDefault("retry-after", "5").trim()); } catch (Exception e) { return 5; } }
    }

    public static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

    public static String form(Map<String, String> m) {
        StringBuilder sb = new StringBuilder();
        for (var e : m.entrySet()) { if (sb.length() > 0) sb.append('&'); sb.append(enc(e.getKey())).append('=').append(enc(e.getValue())); }
        return sb.toString();
    }

    public static Resp get(String url, Map<String, String> headers, int maxBytes) throws IOException { return send("GET", url, headers, null, maxBytes); }
    public static Resp postForm(String url, Map<String, String> fields) throws IOException {
        Map<String, String> h = new LinkedHashMap<>(); h.put("Content-Type", "application/x-www-form-urlencoded");
        return send("POST", url, h, form(fields).getBytes(StandardCharsets.UTF_8), 1 << 20);
    }

    private static Resp send(String method, String url, Map<String, String> headers, byte[] body, int maxBytes) throws IOException {
        URI u = URI.create(url);
        if (!"https".equals(u.getScheme()) && !"http".equals(u.getScheme())) throw new IOException("bad scheme");
        HttpURLConnection c = (HttpURLConnection) u.toURL().openConnection();
        try {
            c.setRequestMethod(method); c.setConnectTimeout(8000); c.setReadTimeout(12000); c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", UA);
            if (headers != null) for (var e : headers.entrySet()) c.setRequestProperty(e.getKey(), e.getValue());
            if (body != null) { c.setDoOutput(true); try (OutputStream o = c.getOutputStream()) { o.write(body); } }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            byte[] data = in == null ? new byte[0] : readLimited(in, maxBytes);
            Map<String, String> h = new LinkedHashMap<>();
            for (var e : c.getHeaderFields().entrySet()) if (e.getKey() != null && !e.getValue().isEmpty()) h.put(e.getKey().toLowerCase(), e.getValue().get(0));
            return new Resp(code, data, h);
        } finally { c.disconnect(); }
    }

    private static byte[] readLimited(InputStream in, int max) throws IOException {
        try (in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) { bo.write(buf, 0, n); if (bo.size() > max) throw new IOException("response too large"); }
            return bo.toByteArray();
        }
    }
}
