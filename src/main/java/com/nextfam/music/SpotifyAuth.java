package com.nextfam.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nextfam.audio.Http;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** OAuth Authorization Code + PKCE (tanpa client secret). Redirect: loopback http://127.0.0.1:PORT/callback */
public final class SpotifyAuth {
    private SpotifyAuth() {}
    public static final String SCOPES = "user-read-playback-state user-read-currently-playing";

    public record Tokens(String access, String refresh, long expiresAtMs) {}

    public static class AuthException extends IOException {
        public final boolean revoked;
        public AuthException(String m, boolean revoked) { super(m); this.revoked = revoked; }
    }

    public static String redirect(int port) { return "http://127.0.0.1:" + port + "/callback"; }

    public static String authUrl(String clientId, int port, String challenge, String state) {
        return "https://accounts.spotify.com/authorize?response_type=code&client_id=" + Http.enc(clientId)
                + "&redirect_uri=" + Http.enc(redirect(port)) + "&code_challenge_method=S256&code_challenge=" + Http.enc(challenge)
                + "&state=" + Http.enc(state) + "&scope=" + Http.enc(SCOPES);
    }

    /** Menunggu browser memanggil redirect URI. Hanya menerima koneksi dari 127.0.0.1. */
    public static String waitForCode(int port, String state, int timeoutSec) throws IOException {
        long deadline = System.currentTimeMillis() + timeoutSec * 1000L;
        try (ServerSocket ss = new ServerSocket(port, 4, InetAddress.getByName("127.0.0.1"))) {
            while (true) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) throw new IOException("Login timed out");
                ss.setSoTimeout((int) Math.min(left, 5000));
                Socket s;
                try { s = ss.accept(); } catch (java.net.SocketTimeoutException t) { continue; }
                try (s) {
                    s.setSoTimeout(5000);
                    BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
                    String line = r.readLine();
                    for (int i = 0; i < 100; i++) { String h = r.readLine(); if (h == null || h.isEmpty()) break; }
                    if (line == null || !line.startsWith("GET /callback")) { respond(s, 404, "Not found"); continue; }
                    String q = line.contains("?") ? line.substring(line.indexOf('?') + 1, line.lastIndexOf(' ')) : "";
                    Map<String, String> p = new LinkedHashMap<>();
                    for (String kv : q.split("&")) { int e = kv.indexOf('='); if (e > 0) p.put(kv.substring(0, e), java.net.URLDecoder.decode(kv.substring(e + 1), StandardCharsets.UTF_8)); }
                    if (!state.equals(p.get("state"))) { respond(s, 400, "Invalid state. Please start the login again from NextFam."); throw new IOException("OAuth state mismatch"); }
                    if (p.containsKey("error")) { respond(s, 200, "Spotify login was cancelled. You can close this window."); throw new IOException("Spotify login denied"); }
                    String code = p.get("code");
                    if (code == null || code.isEmpty()) { respond(s, 400, "Missing code."); throw new IOException("No authorization code"); }
                    respond(s, 200, "NextFam is now connected to Spotify. You can close this window and return to Minecraft.");
                    return code;
                }
            }
        }
    }

    private static void respond(Socket s, int code, String msg) throws IOException {
        String body = "<!doctype html><meta charset=utf-8><title>NextFam</title><body style=\"font-family:sans-serif;background:#111;color:#eee;text-align:center;padding-top:20vh\"><h2>NextFam Client</h2><p>" + msg + "</p>";
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        OutputStream o = s.getOutputStream();
        o.write(("HTTP/1.1 " + code + (code == 200 ? " OK" : " Error") + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        o.write(b); o.flush();
    }

    public static Tokens exchange(String clientId, int port, String code, String verifier) throws IOException {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("grant_type", "authorization_code"); f.put("code", code); f.put("redirect_uri", redirect(port));
        f.put("client_id", clientId); f.put("code_verifier", verifier);
        return parse(Http.postForm("https://accounts.spotify.com/api/token", f), null);
    }

    public static Tokens refresh(String clientId, String refreshToken) throws IOException {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("grant_type", "refresh_token"); f.put("refresh_token", refreshToken); f.put("client_id", clientId);
        return parse(Http.postForm("https://accounts.spotify.com/api/token", f), refreshToken);
    }

    private static Tokens parse(Http.Resp r, String oldRefresh) throws IOException {
        JsonObject o;
        try { o = JsonParser.parseString(r.text()).getAsJsonObject(); } catch (Exception e) { throw new AuthException("Spotify returned an unreadable response (" + r.code() + ")", false); }
        if (r.code() != 200) {
            String err = o.has("error") ? o.get("error").getAsString() : String.valueOf(r.code());
            boolean revoked = err.equals("invalid_grant") || err.equals("invalid_client");
            throw new AuthException("Spotify auth error: " + err, revoked);       // pesan tidak memuat token
        }
        String access = o.get("access_token").getAsString();
        String refresh = o.has("refresh_token") ? o.get("refresh_token").getAsString() : oldRefresh;
        long exp = System.currentTimeMillis() + (o.has("expires_in") ? o.get("expires_in").getAsLong() : 3600) * 1000L;
        return new Tokens(access, refresh, exp);
    }
}
