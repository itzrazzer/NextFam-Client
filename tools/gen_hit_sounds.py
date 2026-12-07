#!/usr/bin/env python3
"""Membuat 22 hit sound ORIGINAL (sintesis murni dengan numpy) lalu meng-encode ke OGG Vorbis dengan ffmpeg.
Semua suara dibuat dari nol (tidak ada sampel pihak ketiga). Lisensi: CC0 / bebas dipakai."""
import json, os, subprocess, sys, tempfile
import numpy as np
from scipy.signal import butter, lfilter
from scipy.io import wavfile

SR = 44100
rng = np.random.default_rng(20261128)
OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
os.makedirs(OUT, exist_ok=True)

def tt(d): return np.arange(int(SR * d)) / SR
def env(t, a=0.002, d=0.08, curve=3.0):
    e = np.where(t < a, t / max(a, 1e-6), np.exp(-(t - a) / max(d, 1e-6) * curve))
    return e
def sweep(t, f0, f1, shape="exp"):
    f = f0 * (f1 / f0) ** (t / t[-1]) if shape == "exp" else f0 + (f1 - f0) * t / t[-1]
    return np.sin(2 * np.pi * np.cumsum(f) / SR)
def noise(n): return rng.standard_normal(n)
def bp(x, lo, hi, order=3):
    b, a = butter(order, [lo / (SR / 2), hi / (SR / 2)], btype="band"); return lfilter(b, a, x)
def lp(x, fc, order=3):
    b, a = butter(order, fc / (SR / 2), btype="low"); return lfilter(b, a, x)
def hp(x, fc, order=3):
    b, a = butter(order, fc / (SR / 2), btype="high"); return lfilter(b, a, x)
def mix(*parts):
    n = max(len(p) for p in parts); o = np.zeros(n)
    for p in parts: o[:len(p)] += p
    return o
def delay(x, ms, g):
    d = int(SR * ms / 1000); o = np.zeros(len(x) + d); o[:len(x)] += x; o[d:] += x * g; return o
def reverb(x, tail=0.25):
    o = x.copy()
    for ms, g in [(23, .35), (37, .28), (53, .22), (71, .16), (97, .1)]: o = delay(o, ms, g)
    return o

S = {}
# ---- Classic ----
t = tt(.16); S["classic_hit"] = sweep(t, 190, 55) * env(t, .001, .06) + .35 * bp(noise(len(t)), 900, 3500) * env(t, .0005, .012)
t = tt(.12); S["soft_hit"] = lp(noise(len(t)), 900) * env(t, .012, .05) * 1.6 + .5 * sweep(t, 120, 70) * env(t, .01, .05)
t = tt(.14); S["minecraft_hit"] = np.sign(sweep(t, 230, 110)) * .4 * env(t, .001, .05) + .5 * lp(noise(len(t)), 2400) * env(t, .0005, .02)
t = tt(.18); S["default_hit"] = sweep(t, 150, 72) * env(t, .001, .07) + .45 * bp(noise(len(t)), 700, 2200) * env(t, .0005, .025)
# ---- PvP ----
t = tt(.12); S["pvp_hit_1"] = .7 * hp(noise(len(t)), 2500) * env(t, .0003, .012) + sweep(t, 420, 190) * env(t, .0005, .05)
t = tt(.16); S["pvp_hit_2"] = bp(noise(len(t)), 1200, 2800) * env(t, .0004, .03) + .8 * sweep(t, 110, 70) * env(t, .002, .08)
t = tt(.2); fm = np.sin(2 * np.pi * 900 * t + 3.5 * np.sin(2 * np.pi * 900 * 2.7 * t)); S["pvp_hit_3"] = fm * env(t, .0004, .06) * .8 + .3 * hp(noise(len(t)), 4000) * env(t, .0003, .008)
a = tt(.11); b = tt(.13)
S["combo_hit"] = mix(sweep(a, 170, 80) * env(a, .001, .045), np.concatenate([np.zeros(int(SR * .07)), sweep(b, 260, 120) * env(b, .001, .05)]) * 1.0)
t = tt(.1); S["sharp_hit"] = .8 * hp(noise(len(t)), 3500) * env(t, .0002, .01) + sweep(t, 1500, 500) * env(t, .0003, .03)
# ---- Modern ----
t = tt(.09); sq = np.sign(sweep(t, 700, 280)); S["digital_hit"] = np.round(sq * env(t, .0005, .035) * 6) / 6 * .7
t = tt(.04); S["click_hit"] = (bp(noise(len(t)), 2000, 6000) * env(t, .0002, .006) + .5 * np.sin(2 * np.pi * 3200 * t) * env(t, .0002, .004))
t = tt(.12); S["pop_hit"] = sweep(t, 620, 140) * env(t, .0008, .035) * 1.1
t = tt(.2); saw = 2 * ((330 * t) % 1) - 1; S["electronic_hit"] = lp(saw, 5000) * env(t, .001, .07) * .6 + .3 * sweep(t, 90, 50) * env(t, .001, .06)
t = tt(.06); S["minimal_hit"] = np.sin(2 * np.pi * 1050 * t) * env(t, .0006, .015)
# ---- Fantasy ----
t = tt(.3); arp = sum(np.sin(2 * np.pi * f * t + i) * np.where(t > i * .03, 1, 0) * env(np.maximum(t - i * .03, 0), .002, .12) for i, f in enumerate([780, 1170, 1560, 2340]))
S["magic_hit"] = arp * (1 + .3 * np.sin(2 * np.pi * 14 * t)) * .45
t = tt(.5); S["crystal_hit"] = sum(a_ * np.sin(2 * np.pi * 1250 * r_ * t) * env(t, .0005, d_) for r_, a_, d_ in [(1, 1, .24), (2.76, .6, .16), (5.4, .4, .1), (8.93, .25, .06)]) * .5
t = tt(.28); S["energy_hit"] = bp(noise(len(t)), 300, 6000) * np.sin(np.pi * np.clip(t / .28, 0, 1)) ** 2 * .7 + .9 * sweep(t, 220, 60) * env(t, .002, .09)
t = tt(.4); base = np.sin(2 * np.pi * 440 * t) + np.sin(2 * np.pi * 442.5 * t) + .6 * np.sin(2 * np.pi * 660 * t); S["arcane_hit"] = reverb(base * env(t, .003, .1) * .35)
# ---- Critical ----
t = tt(.28); S["critical_hit_1"] = sweep(t, 210, 60) * env(t, .001, .07) + .8 * hp(noise(len(t)), 3000) * env(t, .0003, .01) + .4 * np.sin(2 * np.pi * 1500 * t) * env(t, .001, .12)
a = tt(.12); b = tt(.12); c = tt(.3)
S["critical_hit_2"] = mix(sweep(a, 200, 80) * env(a, .001, .05), np.concatenate([np.zeros(int(SR * .06)), sweep(b, 300, 90) * env(b, .001, .05)]), np.concatenate([np.zeros(int(SR * .05)), hp(noise(len(c)), 5000) * env(c, .002, .1) * .35]))
t = tt(.42); S["critical_hit_3"] = sweep(t, 95, 40) * env(t, .002, .18) * 1.2 + bp(noise(len(t)), 1000, 5000) * env(t, .0003, .02) * .9 + .35 * sweep(t, 900, 200) * env(t, .001, .08)
t = tt(.55); crystal = sum(a_ * np.sin(2 * np.pi * 1500 * r_ * t) * env(t, .0005, d_) for r_, a_, d_ in [(1, 1, .3), (2.76, .5, .18), (5.4, .3, .1)])
rise = bp(noise(len(t)), 500, 8000) * (t / .55) ** 2 * np.exp(-((t - .35) / .12) ** 2) * .4
S["special_critical"] = reverb(.45 * crystal + .9 * sweep(t, 110, 45) * env(t, .002, .15) + rise + .6 * hp(noise(len(t)), 3500) * env(t, .0003, .012))

META = {}
for name, x in S.items():
    x = np.nan_to_num(x); x = x - np.mean(x)
    fade = int(SR * .006); x[-fade:] *= np.linspace(1, 0, fade)
    x = x / (np.max(np.abs(x)) + 1e-9) * 0.7079      # -3 dBFS
    wav = os.path.join(tempfile.gettempdir(), name + ".wav")
    wavfile.write(wav, SR, (x * 32767).astype(np.int16))
    ogg = os.path.join(OUT, name + ".ogg")
    subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", wav, "-ac", "1", "-c:a", "libvorbis", "-q:a", "6", ogg], check=True)
    META[name] = round(len(x) / SR, 3)
print(json.dumps(META))
