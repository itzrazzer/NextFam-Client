package com.nextfam.hud;

import com.nextfam.audio.CustomSounds;
import com.nextfam.config.Setting;
import com.nextfam.gui.SoundSelectorScreen;
import com.nextfam.music.*;
import com.nextfam.util.Draw;
import com.nextfam.util.Fonts;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import com.nextfam.util.Proj;
import java.util.*;

/** Music & Audio: Spotify Integration, Spotify HUD, Spotify Floating Lyrics, Custom Hit Sound. */
public final class MusicMods {
    private MusicMods() {}

    public static void register(List<HudElement> l) {
        l.add(new SpotifyIntegration());
        l.add(new SpotifyHud());
        l.add(new FloatingLyrics());
        l.add(new HitSoundMod());
    }

    /** Dipanggil tiap tick (juga di menu utama): menjaga SATU koneksi Spotify sesuai toggle modul. */
    public static void tick(MinecraftClient c) {
        HudElement sp = HudManager.get("spotify");
        boolean en = sp != null && sp.enabled;
        boolean consumers = Features.on("spotifyhud") || Features.on("lyrics");
        SpotifyManager.update(en, consumers, en ? Math.round(sp.s("poll").f) : 3, en && sp.s("autoLogin").b, en ? sp.s("source").idx : 0, en && sp.s("anySource").b);
    }

    private static MinecraftClient mc() { return MinecraftClient.getInstance(); }
    private static String clip() { String s = mc().keyboard.getClipboard(); return s == null ? "" : s; }

    // ======================= Spotify Integration =======================
    static class SpotifyIntegration extends Extras.OverlayModule {
        final Setting source = extra(Setting.choice("source", "Source", 0, "Windows media (no login, Free + Premium)", "Spotify Web API (own developer app)"));
        final Setting anySource = extra(Setting.bool("anySource", "Also read other players (browser, etc.)", false));
        final Setting poll = extra(Setting.num("poll", "Web API Update Interval (seconds)", 3f, 2f, 10f).step(1f));
        final Setting autoLogin = extra(Setting.bool("autoLogin", "Open Browser Login Automatically (first time)", true));
        SpotifyIntegration() { super("spotify", "Spotify Integration", "Music", "One shared connection for the HUD and Floating Lyrics. Default: reads the Spotify desktop app on Windows - no login, no developer app, Free and Premium. Turn ON and it connects by itself."); }
        @Override public List<ExtraBtn> extraButtons() {
            List<ExtraBtn> l = new ArrayList<>();
            l.add(new ExtraBtn("Status: " + SpotifyManager.statusText(), false, () -> {}));
            if (source.idx == 0) {
                l.add(new ExtraBtn("Windows media mode: open the Spotify desktop app and play a song. Nothing to log in.", false, () -> {}));
                l.add(new ExtraBtn("Needs the HUD or Floating Lyrics ON. Cover, title, artist and position come from Windows.", false, () -> {}));
                return l;
            }
            if (SpotifyManager.clientId().isEmpty()) {
                l.add(new ExtraBtn("1) Create an app at developer.spotify.com/dashboard", false, () -> SpotifyManager.openUrl("https://developer.spotify.com/dashboard")));
                l.add(new ExtraBtn("2) Add Redirect URI (click to copy): " + SpotifyAuth.redirect(SpotifyManager.port()), false, () -> mc().keyboard.setClipboard(SpotifyAuth.redirect(SpotifyManager.port()))));
                l.add(new ExtraBtn("3) Copy the Client ID, then click here", false, () -> SpotifyManager.setClientId(clip())));
            } else {
                l.add(new ExtraBtn("CONNECT / LOG IN WITH SPOTIFY", false, () -> {
                    if (!Features.on("spotify")) com.nextfam.music.Notify.show("Turn Spotify Integration ON first");
                    else SpotifyManager.login();
                }));
                l.add(new ExtraBtn("DISCONNECT (remove saved login)", false, SpotifyManager::disconnect));
                l.add(new ExtraBtn("Change Client ID (copy new one first, then click)", false, () -> SpotifyManager.setClientId(clip())));
            }
            return l;
        }
    }

    // ======================= Spotify HUD =======================
    static class SpotifyHud extends HudElement {
        final Setting showCover = extra(Setting.bool("showCover", "Show Album Cover", true));
        final Setting showTitle = extra(Setting.bool("showTitle", "Show Song Title", true));
        final Setting showArtist = extra(Setting.bool("showArtist", "Show Artist Name", true));
        final Setting showBar = extra(Setting.bool("showBar", "Show Progress Bar", true));
        final Setting showTime = extra(Setting.bool("showTime", "Show Playback Time", true));
        final Setting showStatus = extra(Setting.bool("showStatus", "Show Connection Status", true));
        final Setting preset = extra(Setting.choice("preset", "HUD Position", 0, "Custom (drag in HUD Editor)", "Top Left", "Top Right", "Bottom Left", "Bottom Right"));
        final Setting hOff = extra(Setting.num("hOff", "Horizontal Offset", 6f, 0f, 300f).step(1f));
        final Setting vOff = extra(Setting.num("vOff", "Vertical Offset", 6f, 0f, 300f).step(1f));
        final Setting width = extra(Setting.num("width", "HUD Width", 200f, 140f, 320f).step(1f));
        final Setting cover = extra(Setting.num("cover", "Cover Size (HUD Height)", 38f, 28f, 64f).step(2f));
        final Setting accent = extra(Setting.color("accent", "Accent Color", 0xFF1DB954));
        final Setting animOn = extra(Setting.bool("anim", "Enable Animation", true));
        final Setting fade = extra(Setting.num("fade", "Fade Duration (s)", 0.35f, 0.1f, 1.5f));
        final Setting autoHide = extra(Setting.bool("autoHide", "Auto Hide HUD", false));
        final Setting showFor = extra(Setting.num("showFor", "HUD Display Duration (s)", 8f, 2f, 60f).step(1f));

        float vis; long lastNano, lastUpd, swapStart; String curId = "", curTitle = "", curArtist = "", prevTitle = "", prevArtist = "";
        final com.nextfam.util.Anim prog = new com.nextfam.util.Anim(0);

        SpotifyHud() {
            super("spotifyhud", "Spotify HUD", "Music", "Now playing: cover, title, artist, progress. Drag it in the HUD Editor or pick a corner.", 6, 300);
            bgColor.defC(0xCC101010); radius.def(6f); shadow.def(true); pad.def(5f);
        }

        @Override public void autoPlace(int sw, int sh) {
            if (preset.idx == 0 || HudManager.editing) return;
            int w = sw(), h = sh(), hx = Math.round(hOff.f), vy = Math.round(vOff.f);
            x = (preset.idx == 1 || preset.idx == 3) ? hx : sw - w - hx;
            y = (preset.idx == 1 || preset.idx == 2) ? vy : sh - h - vy;
        }
        @Override public void onMoved() { preset.idx = 0; }

        private void update() {
            long now = System.nanoTime();
            if (now - lastUpd < 1_000_000L) return;
            lastUpd = now;
            float dt = lastNano == 0 ? 0.016f : Math.min(0.1f, (now - lastNano) / 1e9f); lastNano = now;
            boolean show;
            if (HudManager.editing) show = true;
            else {
                var t = SpotifyManager.track;
                boolean active = t != null && (SpotifyManager.playing || now - SpotifyManager.pausedSinceNano < 5_000_000_000L);
                if (active && autoHide.b) {
                    long since = Math.min(now - SpotifyManager.trackChangeNano, now - SpotifyManager.playStartNano);
                    active = since < (long) (showFor.f * 1e9);
                }
                show = active;
            }
            float target = show ? 1f : 0f;
            if (!animOn.b) vis = target; else { float step = dt / Math.max(0.05f, fade.f); vis += Math.max(-step, Math.min(step, target - vis)); }
        }
        @Override public boolean visible() { update(); return vis > 0.01f; }
        @Override public float extraAlpha() { return vis * vis * (3 - 2 * vis); }

        private int blockH() { return showCover.b ? Math.round(cover.f) : 26; }
        private int statusH() { return showStatus.b ? 11 : 0; }
        @Override protected int cw() { return Math.round(width.f); }
        @Override protected int ch() { return statusH() + blockH() + (showBar.b ? 7 : 0) + (showTime.b ? (showBar.b ? 11 : 12) : 0); }

        private static String fmt(long ms) { long s = ms / 1000; return (s / 60) + ":" + String.format(Locale.ROOT, "%02d", s % 60); }

        private void txt(DrawContext ctx, net.minecraft.text.Text t, int x, int y, int col) { ctx.drawText(tr(), t, x, y, a(col), textShadow.b); }

        private void drawCover(DrawContext ctx, int[] px, int x, int y, int size, float alpha) {
            if (px == null || alpha < 0.02f) return;
            float sc = size / 32f; var m = ctx.getMatrices();
            m.pushMatrix(); m.translate((float) x, (float) y); m.scale(sc, sc);
            int ai = Math.round(255 * alpha * opacity.f * alphaMul) << 24;
            for (int j = 0; j < 32; j++) {
                int i = 0;
                while (i < 32) {
                    int c = px[j * 32 + i], k = i + 1;
                    while (k < 32 && px[j * 32 + k] == c) k++;
                    ctx.fill(i, j, k, j + 1, ai | (c & 0xFFFFFF));
                    i = k;
                }
            }
            m.popMatrix();
        }

        @Override protected void content(DrawContext ctx, int x, int y, int w) {
            var t = SpotifyManager.track; boolean sample = HudManager.editing && t == null;
            String id = sample ? "sample" : t != null ? t.id() : "";
            String title = sample ? "Song Title" : t != null ? t.title() : curTitle, artist = sample ? "Artist Name" : t != null ? t.artist() : curArtist;
            long now = System.nanoTime();
            if (!id.equals(curId) && !id.isEmpty()) { prevTitle = curTitle; prevArtist = curArtist; curId = id; swapStart = now; prog.set(0); }
            curTitle = title; curArtist = artist;
            float sw = animOn.b ? Math.min(1f, (now - swapStart) / (Math.max(0.1f, fade.f) * 1e9f)) : 1f;
            int acc = accent.c, cy = y;

            if (showStatus.b) {
                var st = SpotifyManager.status;
                int dot = sample ? 0xFF4ADE80 : st == SpotifyManager.Status.CONNECTED ? 0xFF4ADE80 : st == SpotifyManager.Status.NO_PLAYBACK ? 0xFF9CA3AF
                        : (st == SpotifyManager.Status.RECONNECTING || st == SpotifyManager.Status.RATE_LIMITED || st == SpotifyManager.Status.CONNECTING) ? 0xFFFB923C : 0xFFF87171;
                Draw.rrect(ctx, x, cy + 2, 5, 5, 2, a(dot));
                txt(ctx, Fonts.m(sample ? "Preview" : SpotifyManager.statusText()), x + 9, cy, 0xFF9A9A9A);
                boolean pl = sample || SpotifyManager.playing;
                if (pl) { ctx.fill(x + w - 7, cy + 1, x + w - 5, cy + 8, a(acc)); ctx.fill(x + w - 3, cy + 1, x + w - 1, cy + 8, a(acc)); }
                else for (int r = 0; r < 4; r++) ctx.fill(x + w - 7, cy + 1 + r, x + w - 7 + 6 - r * 2 + 1, cy + 2 + r, a(0xFF9A9A9A));
                cy += statusH();
            }
            int bh = blockH(), tx = x;
            if (showCover.b) {
                int cs = Math.round(cover.f);
                Draw.rrect(ctx, x, cy, cs, cs, 3, a(0xFF222222));
                int[] cv = SpotifyManager.cover, pv = SpotifyManager.prevCover;
                if (sample) { Draw.rrect(ctx, x + 2, cy + 2, cs - 4, cs - 4, 2, a(Draw.a(acc, 0.5f))); }
                else if (cv == null) { drawCover(ctx, pv, x, cy, cs, animOn.b ? 1f - sw : 0f); }
                else { if (sw < 1f && pv != null) drawCover(ctx, pv, x, cy, cs, 1f - sw); drawCover(ctx, cv, x, cy, cs, pv != null ? sw : 1f); }
                tx = x + cs + 7;
            }
            int tw = w - (tx - x), ty = cy + Math.max(0, (bh - 24) / 2);
            if (showTitle.b) {
                if (sw < 1f && !prevTitle.isEmpty()) txt(ctx, Fonts.b(Fonts.trim(tr(), prevTitle, tw)), tx, ty - Math.round(3 * sw), Draw.a(0xFFFFFFFF, 1f - sw));
                txt(ctx, Fonts.b(Fonts.trim(tr(), title, tw)), tx, ty + Math.round(3 * (1f - sw)), Draw.a(textColor.c, sw));
            }
            if (showArtist.b) txt(ctx, Fonts.m(Fonts.trim(tr(), artist, tw)), tx, ty + 11, 0xFFA8A8A8);
            cy += bh;
            long pos = sample ? 83_000 : SpotifyManager.positionMs(), dur = sample ? 210_000 : t != null ? t.durationMs() : 0;
            float frac = dur > 0 ? Math.min(1f, pos / (float) dur) : 0f;
            prog.to(frac); float pv2 = animOn.b ? prog.get() : frac;
            if (showBar.b) {
                int by = cy + 4;
                Draw.rrect(ctx, x, by, w, 3, 1, a(0x44FFFFFF));
                int fw = Math.max(0, Math.round(w * pv2));
                if (fw > 0) Draw.rrect(ctx, x, by, fw, 3, 1, a(acc));
                Draw.rrect(ctx, x + fw - 2, by - 1, 5, 5, 2, a(0xFFFFFFFF));
                cy += 7;
            }
            if (showTime.b) {
                int ty2 = cy + (showBar.b ? 3 : 4);
                txt(ctx, Fonts.m(fmt(pos)), x, ty2, 0xFF9A9A9A);
                String d = fmt(dur); txt(ctx, Fonts.m(d), x + w - Fonts.w(tr(), d), ty2, 0xFF9A9A9A);
            }
        }
    }

    // ======================= Floating Lyrics =======================
    static class FloatingLyrics extends Extras.OverlayModule {
        final Setting showNext = extra(Setting.bool("showNext", "Show Next Line", true));
        final Setting oneLine = extra(Setting.bool("oneLine", "Show One Line Only", false));
        final Setting hideNo = extra(Setting.bool("hideNo", "Hide When No Music", true));
        final Setting pauseHold = extra(Setting.bool("pauseHold", "Keep Last Line When Paused", true));
        final Setting fallback = extra(Setting.bool("fallback", "Show Song Title If No Synced Lyrics", true));
        final Setting hDist = extra(Setting.num("hDist", "Horizontal Distance", 1.3f, 0.4f, 4f));
        final Setting vOff = extra(Setting.num("vOff", "Vertical Offset", 0.0f, -1f, 2f));
        final Setting fOff = extra(Setting.num("fOff", "Forward Offset (in front of you)", 3.0f, -3f, 10f));
        final Setting bOff = extra(Setting.num("bOff", "Backward Offset", 0f, 0f, 3f));
        final Setting floatH = extra(Setting.num("floatH", "Floating Height", 0.15f, 0f, 2f));
        final Setting renderDist = extra(Setting.num("renderDist", "Render Distance", 24f, 4f, 64f).step(1f));
        final Setting alt = extra(Setting.bool("alt", "Position Alternation (right / left)", true));
        final Setting font = extra(Setting.choice("font", "Font", 0, "Minecraft (pixel)", "Poppins (smooth)"));
        final Setting perSide = extra(Setting.num("perSide", "Lines Per Side (2 = stacked pair, 1 = alternate every line)", 2f, 1f, 3f).step(1f));
        final Setting lineGap = extra(Setting.num("lineGap", "Line Spacing", 0.3f, 0.1f, 1.2f));
        final Setting maxW = extra(Setting.num("maxW", "Max Text Width (blocks, auto-shrink)", 3.2f, 1f, 8f));
        final Setting underline = extra(Setting.bool("underline", "Highlight Underline", false));
        final Setting size = extra(Setting.num("size", "Font Size (blocks tall)", 0.2f, 0.08f, 0.8f));
        final Setting textCol = extra(Setting.color("textCol", "Text Color", 0xFFF2E8D5));
        final Setting hl = extra(Setting.color("hl", "Highlight Color", 0xFFA855F7));
        final Setting bgOp = extra(Setting.num("bgOp", "Background Opacity", 0f, 0f, 0.9f));
        final Setting glow = extra(Setting.bool("glow", "Glow Effect", false));
        final Setting shadowS = extra(Setting.bool("shadowS", "Text Shadow", true));
        final Setting animOn = extra(Setting.bool("anim", "Enable Animation", true));
        final Setting fade = extra(Setting.num("fade", "Fade Duration (s)", 0.35f, 0.1f, 1.5f));
        final Setting fSpeed = extra(Setting.num("fSpeed", "Floating Speed", 1.2f, 0.2f, 4f));
        final Setting fInt = extra(Setting.num("fInt", "Floating Intensity", 0.5f, 0f, 1.5f));
        final Setting trans = extra(Setting.num("trans", "Transition Speed", 6f, 1f, 20f));
        final Setting scaleAnim = extra(Setting.bool("scaleAnim", "Scale Animation", true));
        final Setting sync = extra(Setting.num("sync", "Sync Offset (ms)", 0f, -2000f, 2000f).step(50f));

        static final class Slot { String text; int side, row; float alpha, target = 1f, slide = 0.45f, phase, occ = 1f; boolean dying, next; }
        final List<Slot> slots = new ArrayList<>(); Slot nextSlot;
        int lastIdx = -3, curGroup = -9, scrW = 427, scrH = 240; String lastTrack = ""; float syaw; boolean yawInit; long lastNano;

        FloatingLyrics() { super("lyrics", "Spotify Floating Lyrics", "Music", "Synced lyrics float beside you, alternating right and left (needs Spotify Integration ON)"); }

        @Override public List<ExtraBtn> extraButtons() {
            var r = LyricsManager.current(); var t = SpotifyManager.track;
            String st = t == null ? "No song playing" : switch (r.status()) {
                case LOADING -> "Lyrics: loading..."; case SYNCED -> "Lyrics: synced (" + r.lines().size() + " lines)";
                case PLAIN -> "Lyrics: only unsynced text found - not shown as lines"; case NOT_FOUND -> "Lyrics: not found for this song";
                case ERROR -> "Lyrics: could not be fetched (will retry on next song)"; default -> "Lyrics: -"; };
            return List.of(new ExtraBtn(st + "  [source: LRCLIB]", false, () -> {}));
        }

        private boolean blocked(MinecraftClient m, double[] cam, double x, double y, double z) {
            try {
                var hit = m.world.raycast(new RaycastContext(new Vec3d(cam[0], cam[1], cam[2]), new Vec3d(x, y, z),
                        RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, m.player));
                return hit.getType() != HitResult.Type.MISS;
            } catch (Throwable t) { return false; }
        }

        private static float approach(float v, float t, float step) { return v + Math.max(-step, Math.min(step, t - v)); }

        @Override public void worldRender(DrawContext ctx, int sw, int sh, float tp) {
            var m = MinecraftClient.getInstance(); var p = m.player;
            if (!Proj.readyAny || p == null || m.world == null) return;
            scrW = sw; scrH = sh;
            long now = System.nanoTime();
            float dt = lastNano == 0 ? 0.016f : Math.min(0.1f, (now - lastNano) / 1e9f); lastNano = now;
            float yawT = p.getYaw(tp);
            if (!yawInit) { syaw = yawT; yawInit = true; }
            syaw = MathHelper.lerpAngleDegrees(1f - (float) Math.exp(-dt * trans.f), syaw, yawT);

            var t = SpotifyManager.track;
            boolean music = t != null && (SpotifyManager.status == SpotifyManager.Status.CONNECTED);
            boolean active = music && (SpotifyManager.playing || pauseHold.b);
            if (!active && !hideNo.b && t != null) active = true;
            if (t == null || !t.id().equals(lastTrack)) { clearSlots(); lastTrack = t == null ? "" : t.id(); lastIdx = -3; curGroup = -9; }
            if (active && t != null) {
                LyricsManager.ensure(t);
                var r = LyricsManager.current();
                if (r.trackId().equals(t.id())) {
                    if (r.status() == LyricsManager.Status.SYNCED) {
                        int idx = Lrc.indexAt(r.lines(), SpotifyManager.positionMs() + Math.round(sync.f));
                        if (idx != lastIdx) { lastIdx = idx; newLine(r.lines(), idx); }
                    } else if (fallback.b && (r.status() == LyricsManager.Status.PLAIN || r.status() == LyricsManager.Status.NOT_FOUND || r.status() == LyricsManager.Status.ERROR) && lastIdx != -1) {
                        lastIdx = -1; clearSlots();
                        Slot s = new Slot(); s.text = t.title() + " - " + t.artist(); s.side = 1; slots.add(s);
                    }
                }
            } else for (Slot s : slots) { s.target = 0f; s.dying = true; }
            if (!active && nextSlot != null) nextSlot.target = 0f;

            Vec3d pos = p.getLerpedPos(tp);
            double y0 = pos.y + p.getEyeHeight(p.getPose()) + vOff.f + floatH.f;
            double yaw = Math.toRadians(syaw), fx = -Math.sin(yaw), fz = Math.cos(yaw), rx = -Math.cos(yaw), rz = -Math.sin(yaw);
            double fwd = fOff.f - bOff.f; double[] cam = Proj.camPos(); double secs = now / 1e9;
            float pauseDim = (!SpotifyManager.playing && pauseHold.b) ? 0.6f : 1f;
            if (nextSlot != null) draw(ctx, m, nextSlot, pos, y0, rx, rz, fx, fz, fwd, dt, cam, secs, 0.9f, 0.35f * pauseDim);
            for (Slot s : slots) draw(ctx, m, s, pos, y0, rx, rz, fx, fz, fwd, dt, cam, secs, 1f, pauseDim);
            slots.removeIf(s -> s.dying && s.alpha <= 0.01f);
            if (nextSlot != null && nextSlot.target == 0f && nextSlot.alpha <= 0.01f) nextSlot = null;
        }

        private void clearSlots() { slots.clear(); nextSlot = null; }

        private int groupSize() { return oneLine.b ? 1 : Math.max(1, Math.round(perSide.f)); }
        private int sideOf(int idx) { return alt.b ? ((idx / groupSize()) % 2 == 0 ? 1 : -1) : 1; }

        private Slot makeSlot(List<Lrc.Line> lines, int i, int n) {
            Slot s = new Slot(); s.text = lines.get(i).text(); s.side = sideOf(i); s.row = i % n; s.phase = (i % 7) * 0.9f; s.alpha = animOn.b ? 0f : 1f;
            return s;
        }

        private void newLine(List<Lrc.Line> lines, int idx) {
            int n = groupSize();
            nextSlot = null;
            if (idx < 0 || lines.get(idx).text().isEmpty()) {                 // jeda / instrumental: bersihkan
                for (Slot s : new ArrayList<>(slots)) { if (!animOn.b) slots.remove(s); else { s.dying = true; s.target = 0f; } }
                curGroup = -9; return;
            }
            int group = idx / n, start = group * n;
            if (group != curGroup) {                                          // grup baru: sisi berganti, grup lama menghilang
                for (Slot s : new ArrayList<>(slots)) { if (!animOn.b) slots.remove(s); else { s.dying = true; s.target = 0f; } }
                curGroup = group;
                for (int i = start; i <= idx; i++) if (!lines.get(i).text().isEmpty()) slots.add(makeSlot(lines, i, n));   // setelah seek: tampilkan seluruh tumpukan
            } else slots.add(makeSlot(lines, idx, n));                        // baris berikutnya di sisi yang sama (di bawah)
            if (showNext.b && idx + 1 < lines.size() && !lines.get(idx + 1).text().isEmpty()) {
                Slot nx = makeSlot(lines, idx + 1, n); nx.next = true; nx.alpha = 0f; nextSlot = nx;
            }
        }

        private void draw(DrawContext ctx, MinecraftClient m, Slot s, Vec3d pos, double yBase, double rx, double rz, double fx, double fz,
                          double fwd, float dt, double[] cam, double secs, float scaleMul, float alphaMul) {
            float step = animOn.b ? dt / Math.max(0.05f, fade.f) : 1f;
            s.alpha = approach(s.alpha, s.target, step);
            s.slide += (1f - s.slide) * (1f - (float) Math.exp(-dt * trans.f));
            float side = s.side * (animOn.b ? s.slide : 1f);
            double bob = Math.sin(secs * fSpeed.f * 2.0 + s.phase) * fInt.f * 0.08;
            double x = pos.x + rx * side * hDist.f + fx * fwd, z = pos.z + rz * side * hDist.f + fz * fwd, y = yBase - s.row * lineGap.f + bob;
            double[] c = Proj.cam(x, y, z);
            if (c[2] < 0.4 || c[2] > renderDist.f) return;
            s.occ += ((blocked(m, cam, x, y, z) ? 0f : 1f) - s.occ) * (1f - (float) Math.exp(-dt * 12.0));   // pendekatan depth test
            float alpha = s.alpha * alphaMul * s.occ * (c[2] > renderDist.f - 4 ? (float) ((renderDist.f - c[2]) / 4.0) : 1f);
            if (alpha < 0.03f) return;
            var tr = m.textRenderer; Text txt = font.idx == 0 ? Fonts.v(s.text) : Fonts.b(s.text); int tw = Math.max(1, tr.getWidth(txt));
            float worldPerPx = size.f / 9f;                                        // blok per piksel font (tinggi font = Font Size blok)
            float wWorld = tw * worldPerPx * scaleMul;
            float fit = wWorld > maxW.f ? maxW.f / wWorld : 1f;                    // baris panjang otomatis diperkecil
            float sc = (float) (Proj.ppu(c[2]) * worldPerPx) * scaleMul * fit * (scaleAnim.b ? 0.9f + 0.1f * s.alpha : 1f);
            if (sc < 0.3f) return;
            sc = Math.min(sc, 3.5f);
            float pwid = tw * sc, margin = 8f;
            if (pwid > scrW - 2 * margin) { sc *= (scrW - 2 * margin) / pwid; pwid = scrW - 2 * margin; }   // selalu muat di layar
            boolean right = s.side >= 0;
            float sxp = Proj.sx(c), syp = Proj.sy(c);
            float left = right ? sxp : sxp - pwid;                                  // sisi kanan: rata kiri; sisi kiri: rata kanan (tumbuh ke luar)
            left = Math.max(margin, Math.min(scrW - margin - pwid, left));
            float top = Math.max(6f + 5f * sc, Math.min(scrH - 12f * sc, syp));
            var mat = ctx.getMatrices();
            mat.pushMatrix(); mat.translate(left, top); mat.scale(sc, sc);
            if (bgOp.f > 0.01f) Draw.rrect(ctx, -5, -6, tw + 10, 15, 4, Draw.a(0xFF000000, bgOp.f * alpha));
            if (glow.b) for (int[] d : new int[][]{{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) ctx.drawText(tr, txt, d[0], -4 + d[1], Draw.a(hl.c, 0.25f * alpha), false);
            ctx.drawText(tr, txt, 0, -4, Draw.a(textCol.c, alpha), shadowS.b);
            if (underline.b) ctx.fill(0, 7, tw, 8, Draw.a(hl.c, 0.85f * alpha));
            mat.popMatrix();
        }
    }

    // ======================= Custom Hit Sound =======================
    static class HitSoundMod extends Extras.OverlayModule {
        final Setting volume = extra(Setting.num("volume", "Volume", 1.0f, 0f, 2f));
        final Setting pitch = extra(Setting.num("pitch", "Pitch", 1.0f, 0.5f, 2f));
        final Setting randomSound = extra(Setting.bool("randomSound", "Random Sound (from selected pool)", false));
        final Setting noRepeat = extra(Setting.bool("noRepeat", "No Immediate Repeat", true));
        final Setting randomPitch = extra(Setting.bool("randomPitch", "Random Pitch", false));
        final Setting minPitch = extra(Setting.num("minPitch", "Minimum Pitch", 0.9f, 0.5f, 1.5f));
        final Setting maxPitch = extra(Setting.num("maxPitch", "Maximum Pitch", 1.1f, 0.5f, 1.5f));
        final Setting critSep = extra(Setting.bool("critSep", "Separate Critical Sound", true));
        final Setting critVolume = extra(Setting.num("critVolume", "Critical Volume", 1.0f, 0f, 2f));
        final Setting critPitch = extra(Setting.num("critPitch", "Critical Pitch", 1.0f, 0.5f, 2f));
        final Setting critRandPitch = extra(Setting.bool("critRandPitch", "Random Critical Pitch", false));
        final Setting tPlayers = extra(Setting.bool("tPlayers", "Target: Players", true));
        final Setting tHostile = extra(Setting.bool("tHostile", "Target: Hostile Mobs", true));
        final Setting tPassive = extra(Setting.bool("tPassive", "Target: Passive Mobs", false));
        final Setting tAll = extra(Setting.bool("tAll", "Target: All Living Entities", false));
        final Setting category = extra(Setting.choice("category", "Sound Category", 0, "Master", "Players", "Hostile", "Neutral", "Blocks"));
        final Setting positional = extra(Setting.bool("positional", "Positional Audio (built-in sounds)", false));
        final Setting previewVol = extra(Setting.num("previewVol", "Preview Volume", 1.0f, 0f, 1.5f));
        final Setting verify = extra(Setting.bool("verify", "Verify Damage Before Playing (recommended)", true));

        HitSoundMod() { super("hitsound", "Custom Hit Sound", "Music", "Plays a sound only when your hit really damages the target. 22 built-in sounds + your own MP3/OGG."); }

        @Override public List<ExtraBtn> extraButtons() {
            long ready = CustomSounds.list().stream().filter(e -> e.state == CustomSounds.State.READY).count(), total = CustomSounds.list().size();
            List<ExtraBtn> l = new ArrayList<>();
            l.add(new ExtraBtn("Regular: " + HitSounds.regular.size() + " selected  |  Critical: " + HitSounds.critical.size() + " selected  |  Custom files ready: " + ready + "/" + total, false, () -> {}));
            l.add(new ExtraBtn("OPEN SOUND SELECTOR", true, () -> { var c = MinecraftClient.getInstance(); c.setScreen(new SoundSelectorScreen(c.currentScreen)); }));
            l.add(new ExtraBtn("PREVIEW REGULAR SOUND", false, () -> HitSounds.previewSelected(false)));
            l.add(new ExtraBtn("PREVIEW CRITICAL SOUND", false, () -> HitSounds.previewSelected(true)));
            l.add(new ExtraBtn("STOP PREVIEW", false, HitSounds::stopPreview));
            l.add(new ExtraBtn("RELOAD CUSTOM SOUNDS  (folder: config/nextfam/sounds)", false, CustomSounds::rescan));
            l.add(new ExtraBtn("CLEAR AUDIO CACHE", false, CustomSounds::clearCache));
            return l;
        }
    }
}
