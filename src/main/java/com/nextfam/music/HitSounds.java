package com.nextfam.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.nextfam.audio.CustomSounds;
import com.nextfam.audio.SoundPlayer;
import com.nextfam.config.NfConfig;
import com.nextfam.hud.HudElement;
import com.nextfam.hud.HudManager;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import java.util.*;

/**
 * Custom Hit Sound. Hit dianggap berhasil hanya jika damage TERVERIFIKASI: setelah serangan, target harus menunjukkan
 * animasi hurt baru (hurtTime naik) atau health turun dalam 12 tick. Meleset / diblok perisai / tidak ada damage = tidak ada suara.
 */
public final class HitSounds {
    private HitSounds() {}

    public record Sound(String id, String name, String cat) {}

    public static final List<Sound> LIBRARY = List.of(
        new Sound("classic_hit", "Classic Hit", "Classic"), new Sound("soft_hit", "Soft Hit", "Classic"),
        new Sound("minecraft_hit", "Minecraft Hit", "Classic"), new Sound("default_hit", "Default Hit", "Classic"),
        new Sound("pvp_hit_1", "PvP Hit 1", "PvP"), new Sound("pvp_hit_2", "PvP Hit 2", "PvP"), new Sound("pvp_hit_3", "PvP Hit 3", "PvP"),
        new Sound("combo_hit", "Combo Hit", "PvP"), new Sound("sharp_hit", "Sharp Hit", "PvP"),
        new Sound("digital_hit", "Digital Hit", "Modern"), new Sound("click_hit", "Click Hit", "Modern"), new Sound("pop_hit", "Pop Hit", "Modern"),
        new Sound("electronic_hit", "Electronic Hit", "Modern"), new Sound("minimal_hit", "Minimal Hit", "Modern"),
        new Sound("magic_hit", "Magic Hit", "Fantasy"), new Sound("crystal_hit", "Crystal Hit", "Fantasy"),
        new Sound("energy_hit", "Energy Hit", "Fantasy"), new Sound("arcane_hit", "Arcane Hit", "Fantasy"),
        new Sound("critical_hit_1", "Critical Hit 1", "Critical"), new Sound("critical_hit_2", "Critical Hit 2", "Critical"),
        new Sound("critical_hit_3", "Critical Hit 3", "Critical"), new Sound("special_critical", "Special Critical", "Critical"));

    public static final List<String> regular = new ArrayList<>(List.of("b:classic_hit")), critical = new ArrayList<>(List.of("b:critical_hit_1"));
    private static final SoundCategory[] CATS = {SoundCategory.MASTER, SoundCategory.PLAYERS, SoundCategory.HOSTILE, SoundCategory.NEUTRAL, SoundCategory.BLOCKS};

    private record Pending(int id, int tick, int prevHurt, float prevHp, boolean crit) {}
    private static final List<Pending> PENDING = new ArrayList<>();
    private static int tickN, lastPlayTick = -10;
    private static String lastId = "";
    private static final Random RNG = new Random();
    private static SoundInstance previewInstance;

    // ---------- seleksi ----------
    public static void loadSelection() {
        JsonObject o = NfConfig.read("hitsound.json");
        if (o.has("regular")) { regular.clear(); for (var e : o.getAsJsonArray("regular")) regular.add(e.getAsString()); }
        if (o.has("critical")) { critical.clear(); for (var e : o.getAsJsonArray("critical")) critical.add(e.getAsString()); }
    }
    public static void saveSelection() {
        JsonObject o = new JsonObject(); JsonArray a = new JsonArray(), b = new JsonArray();
        regular.forEach(a::add); critical.forEach(b::add);
        o.add("regular", a); o.add("critical", b);
        NfConfig.write("hitsound.json", o);
    }
    public static List<String> pool(boolean crit) { return crit ? critical : regular; }
    public static void toggle(boolean crit, String id) {
        List<String> l = pool(crit);
        if (!l.remove(id)) l.add(id);
        saveSelection();
    }

    // ---------- init / deteksi ----------
    public static void init() {
        loadSelection();
        CustomSounds.rescan();
        SoundPlayer.warmUp();
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            try { onAttack(player, world.isClient(), entity); } catch (Throwable ignored) {}
            return ActionResult.PASS;
        });
        ClientTickEvents.END_CLIENT_TICK.register(HitSounds::onTick);
    }

    private static boolean on() { HudElement m = HudManager.get("hitsound"); return m != null && m.enabled; }

    private static boolean targetOk(HudElement m, LivingEntity le) {
        if (m.s("tAll").b) return true;
        return (m.s("tPlayers").b && le instanceof PlayerEntity) || (m.s("tHostile").b && le instanceof Monster) || (m.s("tPassive").b && le instanceof PassiveEntity);
    }

    /** Kriteria critical vanilla, dihitung dari kondisi pemain saat menyerang. */
    private static boolean isCrit(PlayerEntity p) {
        boolean strong = p.getAttackCooldownProgress(0.5f) > 0.9f;
        return strong && p.getVelocity().y < 0 && !p.isOnGround() && !p.isClimbing() && !p.isTouchingWater()
                && !p.hasStatusEffect(StatusEffects.BLINDNESS) && !p.hasVehicle() && !p.isSprinting();
    }

    private static void onAttack(PlayerEntity player, boolean clientSide, net.minecraft.entity.Entity entity) {
        if (!clientSide || !on() || !(entity instanceof LivingEntity le)) return;
        HudElement m = HudManager.get("hitsound");
        if (!targetOk(m, le)) return;
        boolean crit = isCrit(player);
        if (!m.s("verify").b) { playHit(m, le, crit); return; }          // mode instan (tidak diverifikasi), hanya jika pemain memilihnya
        if (PENDING.size() < 16) PENDING.add(new Pending(le.getId(), tickN, le.hurtTime, le.getHealth(), crit));
    }

    private static void onTick(MinecraftClient c) {
        tickN++;
        if (c.world == null) { PENDING.clear(); return; }
        if (PENDING.isEmpty()) return;
        HudElement m = HudManager.get("hitsound");
        Iterator<Pending> it = PENDING.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            var e = c.world.getEntityById(p.id());
            if (!(e instanceof LivingEntity le)) { if (tickN - p.tick() > 2) it.remove(); continue; }
            boolean confirmed = le.hurtTime > p.prevHurt() || le.getHealth() < p.prevHp() - 0.001f;
            if (confirmed) { it.remove(); if (m != null && m.enabled) playHit(m, le, p.crit()); }
            else if (tickN - p.tick() > 12) it.remove();                    // tidak ada damage: tidak ada suara
        }
    }

    // ---------- pemilihan + pemutaran ----------
    private static void playHit(HudElement m, LivingEntity target, boolean crit) {
        if (lastPlayTick == tickN) return;                                  // satu suara per tick
        boolean useCrit = crit && m.s("critSep").b;
        List<String> pool = useCrit && !critical.isEmpty() ? critical : regular;
        if (pool.isEmpty()) return;
        String id;
        if (m.s("randomSound").b && pool.size() > 1) {
            do { id = pool.get(RNG.nextInt(pool.size())); } while (m.s("noRepeat").b && id.equals(lastId));
        } else id = pool.get(0);
        lastId = id; lastPlayTick = tickN;
        float vol = useCrit ? m.s("critVolume").f : m.s("volume").f;
        float lo = Math.min(m.s("minPitch").f, m.s("maxPitch").f), hi = Math.max(m.s("minPitch").f, m.s("maxPitch").f);
        boolean rand = useCrit ? m.s("critRandPitch").b : m.s("randomPitch").b;
        float pitch = rand ? lo + RNG.nextFloat() * (hi - lo) : (useCrit ? m.s("critPitch").f : m.s("pitch").f);
        dispatch(m, id, vol, pitch, target.getLerpedPos(1.0f), false);
    }

    private static void dispatch(HudElement m, String id, float vol, float pitch, Vec3d at, boolean preview) {
        var mc = MinecraftClient.getInstance();
        SoundCategory cat = CATS[Math.max(0, Math.min(CATS.length - 1, m.s("category").idx))];
        if (id.startsWith("b:")) {
            SoundEvent ev = SoundEvent.of(Identifier.of("nextfam", "hit." + id.substring(2)));
            SoundInstance si;
            Vec3d ear = mc.player.getLerpedPos(1.0f);
            if (preview || (!m.s("positional").b && cat == SoundCategory.MASTER))
                si = new PositionedSoundInstance(ev, SoundCategory.MASTER, vol, pitch, net.minecraft.util.math.random.Random.create(), ear.x, ear.y, ear.z);
            else {
                Vec3d p = m.s("positional").b && at != null ? at : ear;
                si = new PositionedSoundInstance(ev, cat, vol, pitch, net.minecraft.util.math.random.Random.create(), p.x, p.y, p.z);
            }
            if (preview) { stopPreviewMc(); previewInstance = si; }
            mc.getSoundManager().play(si);
        } else if (id.startsWith("c:")) {
            var e = CustomSounds.get(id.substring(2));
            if (e == null || e.state != CustomSounds.State.READY) { Notify.show("Sound not ready: " + id.substring(2) + (e != null && e.state == CustomSounds.State.FAILED ? " (" + e.error + ")" : "")); return; }
            float master = preview ? 1f : mc.options.getSoundVolume(SoundCategory.MASTER) * mc.options.getSoundVolume(cat);
            SoundPlayer.play(e.bytes, e.pcm.channels(), e.pcm.rate(), vol * master, pitch, preview);
        }
    }

    // ---------- preview (tidak memicu hit event) ----------
    public static void preview(String id) {
        HudElement m = HudManager.get("hitsound");
        if (m == null) return;
        dispatch(m, id, m.s("previewVol").f, 1.0f, null, true);
    }
    public static void previewSelected(boolean crit) {
        List<String> p = pool(crit).isEmpty() ? regular : pool(crit);
        if (p.isEmpty()) { Notify.show("No sound selected"); return; }
        preview(p.get(0));
    }
    private static void stopPreviewMc() {
        if (previewInstance != null) { try { MinecraftClient.getInstance().getSoundManager().stop(previewInstance); } catch (Throwable ignored) {} previewInstance = null; }
    }
    public static void stopPreview() { stopPreviewMc(); SoundPlayer.stopPreview(); }
}
