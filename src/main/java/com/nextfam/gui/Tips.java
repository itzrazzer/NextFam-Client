package com.nextfam.gui;

import com.nextfam.config.Setting;
import java.util.HashMap;
import java.util.Map;

/** Teks bantuan singkat untuk pengaturan (muncul saat kursor diam di atas pengaturan). */
public final class Tips {
    private Tips() {}
    private static final Map<String, String> M = new HashMap<>();
    static {
        M.put("scale", "Makes this HUD bigger or smaller.");
        M.put("opacity", "How see-through the whole HUD is.");
        M.put("bg", "Shows a dark panel behind the HUD.");
        M.put("bgColor", "Panel color. Click to open the color picker (palette, custom colors and transparency).");
        M.put("gradient", "Fades the panel from the first color to the gradient color.");
        M.put("bgColor2", "Second color used when Gradient is ON.");
        M.put("textColor", "Color of the text. Click to pick any color.");
        M.put("textShadow", "Adds a small shadow behind the text so it stays readable.");
        M.put("align", "Aligns the text inside the HUD: left, center or right.");
        M.put("pad", "Space between the text and the edge of the panel.");
        M.put("border", "Draws an outline around the panel.");
        M.put("borderColor", "Color of the outline and glow.");
        M.put("borderW", "Thickness of the outline.");
        M.put("radius", "How round the panel corners are.");
        M.put("shadow", "Soft shadow under the panel.");
        M.put("glow", "Soft glow around the panel using the border color.");
        M.put("animStyle", "How this HUD appears and disappears: Fade, Slide, Scale or None.");
        M.put("showIcon", "Shows the Minecraft item icon on the left.");
        M.put("hotkey", "Press this key in-game to turn this module ON or OFF.");
        M.put("graph", "Shows a small history graph under the number.");
        M.put("size", "Size of the element.");
        M.put("mode", "Choose how this module works.");
        M.put("preset", "Pick a screen corner, or Custom and drag it in the HUD Editor.");
        M.put("fOff", "How far in front of you the lyrics float.");
        M.put("hDist", "How far to the side of you the lyrics float.");
        M.put("maxW", "Long lines are shrunk automatically so they never get wider than this.");
        M.put("perSide", "2 = two lines stacked on one side, then the other side. 1 = switch side on every line.");
        M.put("font", "Minecraft pixel font or the smooth NextFam font.");
        M.put("verify", "Only play the sound after the server confirms the hit did damage.");
        M.put("randomSound", "Picks a random sound from the ones you selected in the Sound Selector.");
        M.put("source", "Windows media needs no login and works for Free and Premium.");
        M.put("uncap", "Removes the FPS limit. Does not change how the game looks.");
        M.put("vsync", "Turns VSync off for lower input delay (may cause screen tearing).");
        M.put("onTarget", "The crosshair changes color when you aim at an entity.");
        M.put("menuKey", "The key that opens this menu in-game.");
        M.put("packKey", "The key that opens Pack Studio in-game.");
        M.put("animations", "Turns menu and HUD animations ON or OFF.");
        M.put("speed", "How fast animations play.");
    }
    public static String of(Setting s) { return !s.tip.isEmpty() ? s.tip : M.getOrDefault(s.key, ""); }
}
