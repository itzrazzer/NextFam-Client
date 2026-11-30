package com.nextfam.music;

import com.nextfam.util.Draw;
import com.nextfam.util.Fonts;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

/** Notifikasi kecil dan tidak mengganggu (pojok bawah tengah, 4 detik). */
public final class Notify {
    private Notify() {}
    private static volatile String msg = ""; private static volatile long until, lastShown; private static volatile String lastMsg = "";

    public static void show(String m) {
        long now = System.currentTimeMillis();
        if (m.equals(lastMsg) && now - lastShown < 15000) return;      // jangan mengulang pesan yang sama
        lastMsg = m; lastShown = now; msg = m; until = now + 4000;
    }

    public static void draw(DrawContext ctx, int sw, int sh) {
        long now = System.currentTimeMillis();
        if (now > until || msg.isEmpty()) return;
        float a = Math.min(1f, (until - now) / 500f) * Math.min(1f, (now - (until - 4000)) / 200f);
        var tr = MinecraftClient.getInstance().textRenderer;
        String s = Fonts.trim(tr, msg, sw - 60);
        int w = Fonts.w(tr, s) + 16, x = (sw - w) / 2, y = sh - 76;
        Draw.rrect(ctx, x, y, w, 15, 7, Draw.a(0xDD101010, a));
        Draw.rborder(ctx, x, y, w, 15, 7, 1, Draw.a(0x55FFFFFF, a));
        ctx.drawText(tr, Fonts.m(s), x + 8, y + 3, Draw.a(0xFFFFFFFF, a), false);
    }
}
