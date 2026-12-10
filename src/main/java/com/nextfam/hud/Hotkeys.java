package com.nextfam.hud;

import com.nextfam.music.Notify;
import net.minecraft.client.MinecraftClient;
import org.lwjgl.glfw.GLFW;
import java.util.HashMap;
import java.util.Map;

/** Hotkey untuk menyalakan / mematikan modul mana pun (diatur di OPTIONS modul > General > Toggle Hotkey). */
public final class Hotkeys {
    private Hotkeys() {}
    public static final String[] NAMES = {"None", "F6", "F7", "F8", "F9", "F10", "F12", "Insert", "Delete", "Home", "End", "Page Up", "Page Down",
        "Numpad 0", "Numpad 1", "Numpad 2", "Numpad 3", "Numpad 4", "Numpad 5", "Numpad 6", "Numpad 7", "Numpad 8", "Numpad 9",
        "Z", "X", "C", "V", "B", "N", "M", "G", "H", "J", "K", "L"};
    private static final int[] CODES = {0, 295, 296, 297, 298, 299, 301, 260, 261, 268, 269, 266, 267,
        320, 321, 322, 323, 324, 325, 326, 327, 328, 329, 90, 88, 67, 86, 66, 78, 77, 71, 72, 74, 75, 76};
    private static final Map<String, Boolean> DOWN = new HashMap<>();

    public static void tick(MinecraftClient c) {
        if (c.currentScreen != null) { DOWN.clear(); return; }
        long w = c.getWindow().getHandle();
        for (HudElement e : HudManager.ELEMENTS) {
            int i = e.hotkey.idx;
            if (i <= 0 || i >= CODES.length) continue;
            boolean d = GLFW.glfwGetKey(w, CODES[i]) == GLFW.GLFW_PRESS;
            if (d && !DOWN.getOrDefault(e.id, false)) {
                e.enabled = !e.enabled;
                Notify.show(e.name + ": " + (e.enabled ? "ON" : "OFF"));
                HudManager.saveAll();
            }
            DOWN.put(e.id, d);
        }
    }
}
