package com.nextfam.gui;

import com.nextfam.audio.CustomSounds;
import com.nextfam.music.HitSounds;
import com.nextfam.util.Draw;
import com.nextfam.util.Fonts;
import com.nextfam.util.Logo;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import java.util.*;

/** Sound Selector: tab Built-in / My Custom Sounds, pilihan untuk Regular dan Critical, Preview per suara. */
public class SoundSelectorScreen extends Screen {
    private final Screen parent;
    private int tab = 0; private boolean crit = false; private float scroll;
    private int pad = 10, listTop, listBot;
    private static final int WHITE = 0xFFFFFFFF, DIM = 0xFF9A9A9A, PANEL = 0xF0121212;

    private record Row(boolean header, String id, String name, String info) {}

    public SoundSelectorScreen(Screen parent) { super(Text.literal("Hit Sound Selector")); this.parent = parent; }

    @Override protected void init() { CustomSounds.rescan(); }

    private boolean in(double mx, double my, int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    private void t(DrawContext c, String s, int x, int y, int col) { c.drawText(textRenderer, Fonts.m(s), x, y, col, false); }
    private void tb(DrawContext c, String s, int x, int y, int col) { c.drawText(textRenderer, Fonts.b(s), x, y, col, false); }
    private void tc(DrawContext c, String s, int cx, int y, int col) { c.drawText(textRenderer, Fonts.m(s), cx - Fonts.w(textRenderer, s) / 2, y, col, false); }

    private List<Row> rows() {
        List<Row> r = new ArrayList<>();
        if (tab == 0) {
            String last = "";
            for (var s : HitSounds.LIBRARY) {
                if (!s.cat().equals(last)) { r.add(new Row(true, "", s.cat().toUpperCase(Locale.ROOT), "")); last = s.cat(); }
                r.add(new Row(false, "b:" + s.id(), s.name(), ""));
            }
        } else {
            for (var e : CustomSounds.list()) {
                String info = switch (e.state) {
                    case READY -> e.mp3 ? "MP3 > OGG ready" : "OGG ready";
                    case CONVERTING, QUEUED -> "converting...";
                    case FAILED -> "failed: " + e.error;
                };
                r.add(new Row(false, "c:" + e.name, e.name, info));
            }
        }
        return r;
    }

    private void geo() { listTop = pad + 64; listBot = height - pad - 44; }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        geo();
        ctx.fill(0, 0, width, height, 0xF2060606);
        Draw.rrect(ctx, pad, pad, width - 2 * pad, 24, 6, PANEL);
        Logo.draw(ctx, pad + 4, pad - 1, 26, 1f);
        tb(ctx, "HIT SOUND SELECTOR", pad + 34, pad + 8, WHITE);
        // tab
        String[] tabs = {"BUILT-IN SOUNDS", "MY CUSTOM SOUNDS"};
        for (int i = 0; i < 2; i++) {
            int x = pad + i * 128, y = pad + 32;
            Draw.rrect(ctx, x, y, 124, 18, 5, i == tab ? 0xFFEDEDED : in(mx, my, x, y, 124, 18) ? 0xFF3A3A3A : 0xFF262626);
            tc(ctx, tabs[i], x + 62, y + 4, i == tab ? 0xFF000000 : WHITE);
        }
        String[] slots = {"REGULAR HIT", "CRITICAL HIT"};
        for (int i = 0; i < 2; i++) {
            int x = width - pad - 2 * 104 + i * 104, y = pad + 32;
            boolean sel = (i == 1) == crit;
            Draw.rrect(ctx, x, y, 100, 18, 5, sel ? 0xFFEDEDED : in(mx, my, x, y, 100, 18) ? 0xFF3A3A3A : 0xFF262626);
            tc(ctx, slots[i], x + 50, y + 4, sel ? 0xFF000000 : WHITE);
        }
        // daftar
        Draw.rrect(ctx, pad, listTop - 4, width - 2 * pad, listBot - listTop + 8, 6, PANEL);
        List<Row> rows = rows();
        float max = Math.max(0, rows.size() * 18 - (listBot - listTop)); scroll = Math.max(0, Math.min(max, scroll));
        ctx.enableScissor(pad, listTop, width - pad, listBot);
        if (rows.isEmpty()) tc(ctx, "Put .mp3 / .ogg files in config/nextfam/sounds/ and press RELOAD", width / 2, listTop + 20, DIM);
        List<String> pool = HitSounds.pool(crit);
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i); int y = listTop + i * 18 - (int) scroll;
            if (y + 18 < listTop || y > listBot) continue;
            if (r.header()) { tb(ctx, r.name(), pad + 10, y + 5, DIM); ctx.fill(pad + 80, y + 9, width - pad - 10, y + 10, 0x22FFFFFF); continue; }
            boolean sel = pool.contains(r.id()), hov = in(mx, my, pad + 4, y, width - 2 * pad - 8, 17);
            if (hov) Draw.rrect(ctx, pad + 4, y, width - 2 * pad - 8, 17, 4, 0xFF1E1E1E);
            t(ctx, Fonts.trim(textRenderer, r.name(), width / 2 - 40), pad + 12, y + 3, sel ? WHITE : 0xFFC8C8C8);
            if (!r.info().isEmpty()) t(ctx, Fonts.trim(textRenderer, r.info(), width / 2 - 100), width / 2 - 20, y + 3, r.info().startsWith("failed") ? 0xFFFB923C : DIM);
            int px = width - pad - 140, sx = width - pad - 72;
            boolean ph = in(mx, my, px, y + 1, 62, 15), sh = in(mx, my, sx, y + 1, 64, 15);
            Draw.rrect(ctx, px, y + 1, 62, 15, 4, ph ? 0xFF3C3C3C : 0xFF262626); tc(ctx, "PREVIEW", px + 31, y + 4, WHITE);
            Draw.rrect(ctx, sx, y + 1, 64, 15, 4, sel ? 0xFFEDEDED : sh ? 0xFF3C3C3C : 0xFF262626); tc(ctx, sel ? "SELECTED" : "SELECT", sx + 32, y + 4, sel ? 0xFF000000 : WHITE);
        }
        ctx.disableScissor();
        // footer
        int fy = height - pad - 36; String[] f = {"STOP PREVIEW", "RELOAD SOUNDS", "CLEAR CACHE", "DONE"};
        for (int i = 0; i < 4; i++) {
            int x = pad + i * 106;
            boolean h = in(mx, my, x, fy, 100, 18);
            Draw.rrect(ctx, x, fy, 100, 18, 5, i == 3 ? (h ? WHITE : 0xFFE0E0E0) : (h ? 0xFF3C3C3C : 0xFF262626));
            tc(ctx, f[i], x + 50, fy + 4, i == 3 ? 0xFF000000 : WHITE);
        }
        t(ctx, (crit ? "Critical" : "Regular") + " pool: " + pool.size() + " selected" + (pool.size() > 1 ? " (random if Random Sound is ON)" : ""), pad + 4 * 106 + 8, fy + 4, DIM);
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        geo(); double mx = click.x(), my = click.y();
        if (click.button() != 0) return false;
        for (int i = 0; i < 2; i++) {
            if (in(mx, my, pad + i * 128, pad + 32, 124, 18)) { tab = i; scroll = 0; return true; }
            if (in(mx, my, width - pad - 2 * 104 + i * 104, pad + 32, 100, 18)) { crit = i == 1; return true; }
        }
        int fy = height - pad - 36;
        for (int i = 0; i < 4; i++) if (in(mx, my, pad + i * 106, fy, 100, 18)) {
            switch (i) { case 0 -> HitSounds.stopPreview(); case 1 -> CustomSounds.rescan(); case 2 -> CustomSounds.clearCache(); default -> close(); }
            return true;
        }
        if (in(mx, my, pad, listTop, width - 2 * pad, listBot - listTop)) {
            List<Row> rows = rows(); int idx = (int) ((my - listTop + scroll) / 18);
            if (idx >= 0 && idx < rows.size() && !rows.get(idx).header()) {
                Row r = rows.get(idx); int y = listTop + idx * 18 - (int) scroll;
                if (in(mx, my, width - pad - 140, y + 1, 62, 15)) HitSounds.preview(r.id());
                else if (in(mx, my, width - pad - 72, y + 1, 64, 15)) HitSounds.toggle(crit, r.id());
            }
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override public boolean mouseScrolled(double mx, double my, double h, double v) { scroll -= (float) v * 30f; return true; }
    @Override public void removed() { HitSounds.stopPreview(); }
    @Override public void close() { client.setScreen(parent); }
}
