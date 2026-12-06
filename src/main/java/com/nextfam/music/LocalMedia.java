package com.nextfam.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Membaca lagu yang sedang diputar langsung dari Windows (System Media Transport Controls) lewat satu proses PowerShell
 * yang berjalan di latar. Tidak butuh akun developer, login, OAuth, atau Premium: cukup aplikasi Spotify desktop (Free atau Premium).
 * Jika SMTC tidak tersedia, jatuh ke judul jendela Spotify ("Artis - Judul").
 * Skrip bersifat tetap (tidak ada input pengguna yang disisipkan) dan dikirim lewat -EncodedCommand.
 */
public final class LocalMedia {
    private LocalMedia() {}

    private static volatile boolean running;
    private static Thread thread;
    private static volatile Process proc;
    private static volatile boolean anySource;
    private static volatile String lastErr = "";

    public static boolean isRunning() { return running; }
    public static boolean supported() { return System.getProperty("os.name", "").toLowerCase().contains("win"); }

    public static synchronized void start(boolean any) {
        if (running) return;
        anySource = any;
        if (!supported()) { SpotifyManager.localError("Windows media mode needs Windows - use the Web API source instead"); return; }
        running = true;
        SpotifyManager.status = SpotifyManager.Status.CONNECTING;
        thread = new Thread(LocalMedia::loop, "NextFam-Media");
        thread.setDaemon(true); thread.start();
    }

    public static synchronized void stop() {
        running = false;
        Process p = proc; proc = null;
        if (p != null) p.destroyForcibly();
        if (thread != null) thread.interrupt();
        thread = null;
    }

    private static String powershell() {
        String root = System.getenv("SystemRoot");
        if (root != null) { File f = new File(root, "System32\\WindowsPowerShell\\v1.0\\powershell.exe"); if (f.exists()) return f.getAbsolutePath(); }
        return "powershell.exe";
    }

    private static void loop() {
        int fails = 0;
        while (running) {
            boolean got = false;
            try {
                String script = SCRIPT.replace("__ANY__", anySource ? "$true" : "$false");
                String b64 = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
                Process p = new ProcessBuilder(powershell(), "-NoLogo", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-WindowStyle", "Hidden", "-EncodedCommand", b64).start();
                proc = p;
                Thread err = new Thread(() -> {
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
                        String l; while ((l = r.readLine()) != null) if (!l.isBlank() && !l.startsWith("#<")) lastErr = l.length() > 80 ? l.substring(0, 80) : l;
                    } catch (Exception ignored) {}
                }, "NextFam-Media-err");
                err.setDaemon(true); err.start();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while (running && (line = r.readLine()) != null) { if (handle(line)) { got = true; fails = 0; } }
                }
                p.destroyForcibly();
            } catch (Throwable t) { lastErr = t.getClass().getSimpleName(); }
            if (!running) break;
            fails++;
            SpotifyManager.localError(got ? "Media reader restarted" : "Cannot read Windows media session" + (lastErr.isEmpty() ? "" : " (" + lastErr + ")"));
            try { Thread.sleep(Math.min(30_000L, 2000L << Math.min(4, fails))); } catch (InterruptedException e) { break; }
        }
    }

    private static boolean handle(String line) {
        try {
            if (!line.startsWith("{")) return false;
            JsonObject o = JsonParser.parseString(line).getAsJsonObject();
            if (o.has("err")) { SpotifyManager.localError("Windows media: " + o.get("err").getAsString()); return false; }
            if (o.has("none")) { SpotifyManager.localNone(); return true; }
            String title = o.get("title").getAsString(), artist = o.get("artist").getAsString(), album = o.get("album").getAsString();
            if (title.isEmpty()) { SpotifyManager.localPausedNoTrack(); return true; }
            boolean playing = "Playing".equals(o.get("status").getAsString());
            long pos = Math.round(o.get("pos").getAsDouble() * 1000.0), dur = Math.round(o.get("dur").getAsDouble() * 1000.0);
            int[] cover = null;
            if (o.has("thumb") && !o.get("thumb").getAsString().isEmpty()) {
                try {
                    BufferedImage im = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(o.get("thumb").getAsString())));
                    if (im != null) cover = SpotifyManager.toCover(im);
                } catch (Exception ignored) {}
            }
            SpotifyManager.localUpdate(title, artist, album, playing, Math.max(0, pos), Math.max(0, dur), cover);
            return true;
        } catch (Exception e) { return false; }
    }

    private static final String SCRIPT = """
        $ErrorActionPreference = 'SilentlyContinue'
        [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
        $any = __ANY__
        $smtc = $false
        try {
          Add-Type -AssemblyName System.Runtime.WindowsRuntime
          $asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
          function Await($op, $type) { $t = $asTaskGeneric.MakeGenericMethod($type).Invoke($null, @($op)); [void]$t.Wait(5000); $t.Result }
          [void][Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime]
          [void][Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType=WindowsRuntime]
          $mgr = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
          if ($mgr -ne $null) { $smtc = $true }
        } catch { }
        $lastKey = ''
        $thumbTries = 0
        $thumbOk = $false
        while ($true) {
          $out = $null
          try {
            if ($smtc) {
              $s = $null
              foreach ($x in $mgr.GetSessions()) { if ($x.SourceAppUserModelId -match 'Spotify') { $s = $x; break } }
              if ($s -eq $null -and $any) { $s = $mgr.GetCurrentSession() }
              if ($s -ne $null) {
                $p = Await ($s.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
                $tl = $s.GetTimelineProperties()
                $st = $s.GetPlaybackInfo().PlaybackStatus.ToString()
                $pos = [double]$tl.Position.TotalSeconds
                $dur = [double]($tl.EndTime.TotalSeconds - $tl.StartTime.TotalSeconds)
                if ($st -eq 'Playing') {
                  $age = ([DateTimeOffset]::UtcNow - $tl.LastUpdatedTime).TotalSeconds
                  if ($age -gt 0 -and $age -lt 3600) { $pos += $age }
                }
                if ([double]::IsNaN($pos) -or [double]::IsInfinity($pos) -or $pos -lt 0) { $pos = 0 }
                if ([double]::IsNaN($dur) -or [double]::IsInfinity($dur) -or $dur -lt 0) { $dur = 0 }
                $key = "$($p.Title)|$($p.Artist)|$($p.AlbumTitle)"
                if ($key -ne $lastKey) { $lastKey = $key; $thumbTries = 0; $thumbOk = $false }
                $thumb = ''
                if (-not $thumbOk -and $thumbTries -lt 8) {
                  $thumbTries++
                  try {
                    if ($p.Thumbnail -ne $null) {
                      $rs = Await ($p.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
                      $net = [System.IO.WindowsRuntimeStreamExtensions]::AsStreamForRead($rs)
                      $ms = New-Object System.IO.MemoryStream
                      $net.CopyTo($ms)
                      if ($ms.Length -gt 0 -and $ms.Length -lt 400000) { $thumb = [Convert]::ToBase64String($ms.ToArray()); $thumbOk = $true }
                    }
                  } catch { }
                }
                $out = @{ mode = 'smtc'; title = [string]$p.Title; artist = [string]$p.Artist; album = [string]$p.AlbumTitle; status = $st; pos = $pos; dur = $dur; thumb = $thumb }
              } else { $out = @{ none = $true } }
            } else {
              $w = Get-Process -Name Spotify | Where-Object { $_.MainWindowTitle } | Select-Object -First 1
              if ($w) {
                $t = [string]$w.MainWindowTitle
                if ($t -notmatch '^Spotify' -and $t -match '^(.+?) - (.+)$') {
                  $out = @{ mode = 'title'; title = $Matches[2]; artist = $Matches[1]; album = ''; status = 'Playing'; pos = 0; dur = 0; thumb = '' }
                } else { $out = @{ mode = 'title'; title = ''; artist = ''; album = ''; status = 'Paused'; pos = 0; dur = 0; thumb = '' } }
              } else { $out = @{ none = $true } }
            }
          } catch { $out = @{ err = [string]$_.Exception.Message } }
          if ($out -eq $null) { $out = @{ none = $true } }
          [Console]::Out.WriteLine(($out | ConvertTo-Json -Compress))
          [Console]::Out.Flush()
          Start-Sleep -Milliseconds 1000
        }
        """;
}
