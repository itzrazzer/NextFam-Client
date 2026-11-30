package com.nextfam.music;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Menyimpan refresh token terenkripsi (AES-256-GCM). Kunci diturunkan (PBKDF2) dari identitas mesin/akun OS + salt acak
 * per-instalasi. Ini mencegah token terbaca sebagai teks biasa dan tidak ikut terbawa jika file disalin ke komputer lain,
 * tetapi BUKAN pengganti Windows DPAPI: siapa pun yang menguasai akun OS pemain tetap bisa mendekripsinya.
 * Token tidak pernah ditulis ke log.
 */
public final class TokenStore {
    private final Path file, saltFile;
    public TokenStore(Path dir) { this.file = dir.resolve("spotify.tokens"); this.saltFile = dir.resolve("spotify.salt"); }

    private byte[] salt() throws Exception {
        if (Files.exists(saltFile)) return Base64.getDecoder().decode(Files.readString(saltFile).trim());
        byte[] s = new byte[16]; new SecureRandom().nextBytes(s);
        Files.createDirectories(saltFile.getParent());
        Files.writeString(saltFile, Base64.getEncoder().encodeToString(s));
        restrict(saltFile);
        return s;
    }

    private static void restrict(Path p) { try { Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rw-------")); } catch (Exception ignored) {} }

    private SecretKeySpec key() throws Exception {
        String id = System.getProperty("user.name", "") + "|" + System.getProperty("os.name", "") + "|" + System.getProperty("user.home", "") + "|nextfam-spotify-v1";
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        byte[] k = f.generateSecret(new PBEKeySpec(id.toCharArray(), salt(), 60_000, 256)).getEncoded();
        return new SecretKeySpec(k, "AES");
    }

    public void save(String refreshToken) throws Exception {
        byte[] iv = new byte[12]; new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(128, iv));
        byte[] ct = c.doFinal(refreshToken.getBytes(StandardCharsets.UTF_8));
        byte[] all = new byte[iv.length + ct.length];
        System.arraycopy(iv, 0, all, 0, iv.length); System.arraycopy(ct, 0, all, iv.length, ct.length);
        Files.createDirectories(file.getParent());
        Files.writeString(file, Base64.getEncoder().encodeToString(all));
        restrict(file);
    }

    /** null jika belum ada / tidak bisa didekripsi (mis. dipindah ke komputer lain). */
    public String load() {
        try {
            if (!Files.exists(file)) return null;
            byte[] all = Base64.getDecoder().decode(Files.readString(file).trim());
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, java.util.Arrays.copyOfRange(all, 0, 12)));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    public void clear() { try { Files.deleteIfExists(file); } catch (Exception ignored) {} }
    public boolean exists() { return Files.exists(file); }
}
