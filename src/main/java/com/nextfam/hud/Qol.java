package com.nextfam.hud;

import com.nextfam.config.Setting;
import com.nextfam.music.Notify;
import com.nextfam.util.Draw;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.item.ItemStack;
import java.util.*;

/** Fitur kenyamanan: Low Health Warning, Durability Warning, Death Point, Session Timer, Kill Counter. */
public final class Qol {
    private Qol() {}

    static double dx, dy, dz; static String ddim = ""; static boolean hasDeath, wasDead;
    static int deaths, kills, streak, lastKillId = -1; static long start;

    public static void register(List<HudElement> l) {
        l.add(new LowHealth());
        l.add(new DurabilityWarning());
        l.add(new Modules.TextHud("deathpoint", "Death Point", "HUD", "Where you last died and how far away it is", 6, 440, Qol::deathText));
        l.add(new Modules.TextHud("session", "Session Timer", "HUD", "Time since you joined this world", 6, 460, Qol::sessionText));
        l.add(new Modules.TextHud("kills", "Kill Counter", "Combat", "Kills and current streak (resets when you die)", 6, 480, () -> "Kills: " + kills + "   Streak: " + streak));
    }

    public static void tick(MinecraftClient c) {
        var p = c.player;
        if (c.world == null || p == null) { start = 0; return; }
        if (start == 0) start = System.currentTimeMillis();
        if (com.nextfam.config.NfConfig.ver < 9) {
            Notify.show("NextFam: press " + com.nextfam.config.NfConfig.MENU_NAMES[com.nextfam.config.NfConfig.MENU_KEY.idx] + " for the menu. Try PRESETS for one-click setup.");
            com.nextfam.config.NfConfig.ver = 9; com.nextfam.config.NfConfig.save();
        }
        boolean dead = p.getHealth() <= 0f;
        if (dead && !wasDead) {
            dx = p.getX(); dy = p.getY(); dz = p.getZ(); ddim = c.world.getRegistryKey().getValue().getPath(); hasDeath = true; deaths++; streak = 0;
            Notify.show(String.format(Locale.ROOT, "Death point saved: %d %d %d", (int) dx, (int) dy, (int) dz));
        }
        wasDead = dead;
        var t = CombatTracker.target;
        if (t != null && t.getHealth() <= 0f && t.getId() != lastKillId && System.currentTimeMillis() - CombatTracker.lastHit < 4000) { lastKillId = t.getId(); kills++; streak++; }
    }

    private static String deathText() {
        if (!hasDeath) return "No death yet";
        var c = MinecraftClient.getInstance(); var p = c.player;
        String pos = String.format(Locale.ROOT, "%d %d %d", (int) dx, (int) dy, (int) dz);
        if (p == null || c.world == null) return "Died at " + pos;
        boolean same = c.world.getRegistryKey().getValue().getPath().equals(ddim);
        return "Died at " + pos + (same ? " (" + Math.round(Math.sqrt(p.squaredDistanceTo(dx, dy, dz))) + " m)" : " [" + ddim + "]");
    }

    private static String sessionText() {
        long s = start == 0 ? 0 : (System.currentTimeMillis() - start) / 1000;
        return String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
    }

    static class LowHealth extends Extras.OverlayModule {
        final Setting thr = extra(Setting.num("thr", "Warn Below (hearts)", 4f, 1f, 10f).step(1f));
        final Setting color = extra(Setting.color("color", "Warning Color", 0xFFFF2020));
        final Setting strength = extra(Setting.num("strength", "Strength", 0.6f, 0.1f, 1f));
        final Setting pulse = extra(Setting.bool("pulse", "Pulse", true));
        LowHealth() { super("lowhealth", "Low Health Warning", "Visual", "Red pulsing screen edges when your health is low"); }
        @Override public void worldRender(DrawContext ctx, int sw, int sh, float tp) {
            var p = MinecraftClient.getInstance().player;
            if (p == null) return;
            float hp = p.getHealth(), lim = thr.f * 2f;
            if (hp <= 0f || hp > lim) return;
            float k = 1f - hp / lim, pu = pulse.b ? 0.65f + 0.35f * (float) Math.sin(System.nanoTime() / 1e9 * 5.0) : 1f;
            float a = strength.f * (0.35f + 0.65f * k) * pu;
            int c0 = Draw.a(color.c, a), c1 = Draw.a(color.c, 0f);
            ctx.fillGradient(0, 0, sw, sh / 4, c0, c1);
            ctx.fillGradient(0, sh - sh / 4, sw, sh, c1, c0);
        }
    }

    static class DurabilityWarning extends Extras.OverlayModule {
        final Setting pct = extra(Setting.num("pct", "Warn Below (%)", 15f, 5f, 50f).step(1f));
        final Set<String> warned = new HashSet<>(); long last;
        DurabilityWarning() { super("duraWarn", "Durability Warning", "Inventory", "Shows a notice when armor or your held tool is about to break"); }
        @Override public void worldRender(DrawContext ctx, int sw, int sh, float tp) {
            long now = System.currentTimeMillis();
            if (now - last < 700) return; last = now;
            var p = MinecraftClient.getInstance().player; if (p == null) return;
            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND};
            for (EquipmentSlot sl : slots) {
                ItemStack st = p.getEquippedStack(sl); String key = sl.name();
                if (st.isEmpty() || !st.isDamageable()) { warned.removeIf(k -> k.startsWith(key)); continue; }
                float r = (st.getMaxDamage() - st.getDamage()) / (float) st.getMaxDamage() * 100f;
                if (r < pct.f) { if (warned.add(key + st.getItem())) Notify.show(st.getName().getString() + " is almost broken: " + Math.round(r) + "%"); }
                else if (r > pct.f + 5f) warned.removeIf(k -> k.startsWith(key));
            }
        }
    }
}
