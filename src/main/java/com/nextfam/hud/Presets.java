package com.nextfam.hud;

import com.nextfam.music.Notify;
import java.util.List;

/** Quick Setup: satu klik mengatur modul mana yang aktif. Keadaan sebelumnya disimpan ke profil "backup-last". */
public final class Presets {
    private Presets() {}
    public record Preset(String name, String desc, List<String> on) {}

    public static final List<Preset> ALL = List.of(
        new Preset("PvP", "Combat info, keystrokes, armor, totem, shield", List.of("fps", "cps", "ping", "keystrokes", "armor", "potions", "target", "hit", "combo", "cooldown", "totem", "shield", "reach", "crosshair", "damagetint", "togglesprint", "zoom", "nflogo", "kills")),
        new Preset("Survival", "Coordinates, durability, enchants, items, light overlay", List.of("fps", "coords", "direction", "biome", "clock", "compass", "armor", "potions", "durability", "enchants", "itemcounter", "totem", "lightoverlay", "togglesprint", "zoom", "blockoutline", "deathpoint", "nflogo")),
        new Preset("Builder", "Coordinates, inventory, chunk borders, height limit", List.of("fps", "coords", "direction", "compass", "invhud", "durability", "blockoutline", "chunkborder", "heightlimit", "lightoverlay", "zoom", "freelook", "nflogo")),
        new Preset("Streamer", "Clean overlay: FPS, CPS, keystrokes, ping equalizer", List.of("fps", "cps", "keystrokes", "pingeq", "compass", "nflogo")),
        new Preset("Minimal", "Only the FPS counter", List.of("fps")),
        new Preset("Max FPS", "FPS counter + FPS Optimizer (no visual changes)", List.of("fps", "fpsopt")));

    public static void apply(Preset p) {
        HudManager.backupProfile("backup-last");
        for (HudElement e : HudManager.ELEMENTS) {
            if (e.category.equals("Music") || e.category.equals("Chat")) continue;     // musik dan chat tidak diubah preset
            e.enabled = p.on().contains(e.id);
        }
        HudManager.saveAll();
        Notify.show("Preset applied: " + p.name() + " (previous setup saved as profile 'backup-last')");
    }
}
