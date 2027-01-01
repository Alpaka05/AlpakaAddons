#!/usr/bin/env python3
"""
Procedural composer & synthesizer for AlpakaAddons Island Soundtrack.

Generates 27 seamless-looping stereo OGG Vorbis tracks (44.1 kHz):
- All 24 Hypixel SkyBlock islands (matching Islands.kt)
- 3 boss fight themes (Slayer Boss, Dungeon Boss, World / Dragon Boss)

Every track has its own key, mode, tempo, meter, 16-bar A/B progression,
bespoke instrument palette, and circular FFT convolution stereo reverb so
the reverb and note tails wrap seamlessly across the loop boundary with
zero clicks or gaps.

Run from repo root:
    python3 tools/compose_soundtrack.py
"""

from __future__ import annotations

import hashlib
import math
import subprocess
from dataclasses import dataclass
from pathlib import Path

import imageio_ffmpeg
import numpy as np

SR = 44100
OUT_DIR = Path("src/main/resources/assets/alpaka/sounds/soundtrack")
FFMPEG_EXE = imageio_ffmpeg.get_ffmpeg_exe()


def nearest_smooth(n: int) -> int:
    """Nearest 5-smooth number (2^a * 3^b * 5^c) so circular rfft runs in milliseconds."""
    best = n
    best_diff = n
    p2 = 1
    while p2 < n * 2:
        p3 = p2
        while p3 < n * 2:
            p5 = p3
            while p5 < n * 2:
                diff = abs(p5 - n)
                if diff < best_diff:
                    best_diff = diff
                    best = p5
                p5 *= 5
            p3 *= 3
        p2 *= 2
    return max(1024, best)


# ---------------------------------------------------------------------------
# Music theory helpers
# ---------------------------------------------------------------------------

NOTE_BASE = {
    "C": 0, "C#": 1, "Db": 1, "D": 2, "D#": 3, "Eb": 3, "E": 4,
    "F": 5, "F#": 6, "Gb": 6, "G": 7, "G#": 8, "Ab": 8, "A": 9,
    "A#": 10, "Bb": 10, "B": 11,
}

SCALES = {
    "major": [0, 2, 4, 5, 7, 9, 11],
    "minor": [0, 2, 3, 5, 7, 8, 10],
    "harmonic_minor": [0, 2, 3, 5, 7, 8, 11],
    "dorian": [0, 2, 3, 5, 7, 9, 10],
    "phrygian": [0, 1, 3, 5, 7, 8, 10],
    "phrygian_dom": [0, 1, 4, 5, 7, 8, 10],
    "lydian": [0, 2, 4, 6, 7, 9, 11],
    "mixolydian": [0, 2, 4, 5, 7, 9, 10],
    "pent_major": [0, 2, 4, 7, 9],
    "pent_minor": [0, 3, 5, 7, 10],
    "lydian_aug": [0, 2, 4, 6, 8, 9, 11],
}


def midi_to_hz(midi: float) -> float:
    return 440.0 * (2.0 ** ((midi - 69.0) / 12.0))


def note_midi(name: str, octave: int) -> int:
    return 12 * (octave + 1) + NOTE_BASE[name]


def scale_midi(root_midi: int, scale_name: str, degree: int) -> int:
    intervals = SCALES[scale_name]
    n = len(intervals)
    oct_shift, idx = divmod(degree, n)
    return root_midi + 12 * oct_shift + intervals[idx]


def triad_from_degree(root_midi: int, scale_name: str, deg: int, seventh: bool = False) -> list[int]:
    notes = [
        scale_midi(root_midi, scale_name, deg),
        scale_midi(root_midi, scale_name, deg + 2),
        scale_midi(root_midi, scale_name, deg + 4),
    ]
    if seventh:
        notes.append(scale_midi(root_midi, scale_name, deg + 6))
    return notes


# ---------------------------------------------------------------------------
# Circular stereo mix buffer & studio instruments
# ---------------------------------------------------------------------------

class LoopCanvas:
    """Stereo circular audio buffer where every note wraps smoothly at loop end."""

    def __init__(self, duration_sec: float, sr: int = SR):
        self.sr = sr
        self.n = nearest_smooth(int(round(duration_sec * sr)))
        self.buf = np.zeros((self.n, 2), dtype=np.float64)

    def add(self, start_sec: float, signal: np.ndarray, pan: float = 0.0, gain: float = 1.0) -> None:
        """Mix mono or stereo signal into the loop buffer with equal-power pan (-1..+1)."""
        if signal.size == 0:
            return
        start_idx = int(round(start_sec * self.sr)) % self.n
        length = signal.shape[0]

        if signal.ndim == 1:
            angle = (pan + 1.0) * (math.pi * 0.25)
            l_gain = math.cos(angle) * gain
            r_gain = math.sin(angle) * gain
            stereo = np.empty((length, 2), dtype=np.float64)
            stereo[:, 0] = signal * l_gain
            stereo[:, 1] = signal * r_gain
        else:
            stereo = signal * gain

        # Circular add (handles wrap-around seamlessly, even if longer than buffer)
        pos = 0
        while pos < length:
            dst = (start_idx + pos) % self.n
            chunk = min(length - pos, self.n - dst)
            self.buf[dst:dst + chunk] += stereo[pos:pos + chunk]
            pos += chunk


def _env_adsr(n: int, sr: int, a: float, d: float, s: float, r: float) -> np.ndarray:
    na = max(1, int(a * sr))
    nd = max(1, int(d * sr))
    nr = max(1, int(r * sr))
    env = np.empty(n, dtype=np.float64)
    if na + nr >= n:
        half = max(1, n // 2)
        env[:half] = np.linspace(0.0, 1.0, half, endpoint=False)
        env[half:] = np.linspace(1.0, 0.0, n - half)
        return env
    ns = max(0, n - na - nd - nr)
    idx = 0
    end_a = min(n, na)
    env[idx:end_a] = np.linspace(0.0, 1.0, end_a - idx, endpoint=False)
    idx = end_a
    end_d = min(n - nr, idx + nd)
    if end_d > idx:
        env[idx:end_d] = np.linspace(1.0, s, end_d - idx, endpoint=False)
        idx = end_d
    end_s = max(idx, n - nr)
    if end_s > idx:
        env[idx:end_s] = s
        idx = end_s
    if n > idx:
        env[idx:n] = np.linspace(env[idx - 1] if idx > 0 else s, 0.0, n - idx)
    return env


def synth_piano(hz: float, dur: float, vel: float = 0.8) -> np.ndarray:
    """Warm felt piano with partial-dependent damping and gentle hammer attack."""
    tail = min(2.4, max(0.8, 120.0 / max(hz, 60.0)))
    total = dur + tail
    n = int(total * SR)
    t = np.arange(n, dtype=np.float64) / SR
    out = np.zeros(n, dtype=np.float64)
    weights = [1.0, 0.44, 0.19, 0.09, 0.04, 0.018]
    # Soft felt brightness scaling with velocity
    bright = 0.55 + 0.45 * vel
    for k, w in enumerate(weights, start=1):
        fk = hz * k * (1.0 + 0.00018 * (k * k - 1))
        if fk >= SR * 0.42:
            break
        decay = (1.1 + 0.55 * (k ** 1.35)) / max(0.6, bright)
        amp = w * (bright ** (k - 1))
        out += amp * np.sin(2.0 * math.pi * fk * t) * np.exp(-t * decay)
        if k <= 2:
            # Subtle warm unison beating
            out += (amp * 0.22) * np.sin(2.0 * math.pi * (fk + 0.14 * k) * t) * np.exp(-t * decay)
    # Soft hammer attack
    attack = np.minimum(1.0, t / 0.012)
    rel_start = int(dur * SR)
    release = np.ones(n, dtype=np.float64)
    if rel_start < n:
        rt = t[rel_start:] - dur
        release[rel_start:] = np.exp(-rt * 3.8)
    # Smooth end fade to zero
    fade = min(400, n // 4)
    release[-fade:] *= np.linspace(1.0, 0.0, fade)
    return out * attack * release * (0.28 * vel)


def synth_pluck(hz: float, dur: float, vel: float = 0.8, bright: float = 0.7, rng: np.random.Generator | None = None) -> np.ndarray:
    """Acoustic harp / lute / nylon guitar pluck with harmonic damping."""
    total = max(dur + 0.5, min(2.2, 180.0 / max(hz, 80.0)))
    n = int(total * SR)
    t = np.arange(n, dtype=np.float64) / SR
    out = np.zeros(n, dtype=np.float64)
    weights = [1.0, 0.62, 0.36, 0.22, 0.13, 0.08, 0.045, 0.025]
    for k, w in enumerate(weights, start=1):
        fk = hz * k
        if fk >= SR * 0.42:
            break
        decay = 1.45 + 0.95 * (k ** 1.4) * (1.25 - 0.5 * bright)
        out += w * (bright ** ((k - 1) * 0.55)) * np.sin(2.0 * math.pi * fk * t) * np.exp(-t * decay)
    # Subtle string pluck finger transient
    if rng is not None:
        tn = min(int(0.018 * SR), n)
        noise = rng.standard_normal(tn)
        # Simple 1-pole smoothing
        kernel = np.exp(-np.arange(12) / 3.0)
        kernel /= kernel.sum()
        noise = np.convolve(noise, kernel, mode="same")
        out[:tn] += noise * np.exp(-t[:tn] * 180.0) * 0.14 * bright
    attack = np.minimum(1.0, t / 0.004)
    fade = min(350, n // 4)
    out[-fade:] *= np.linspace(1.0, 0.0, fade)
    return out * attack * (0.25 * vel)


def synth_pad(hz: float, dur: float, vel: float = 0.6, warmth: float = 0.75, choir: bool = False) -> np.ndarray:
    """Lush detuned stereo string or choir pad with gentle breathing modulation."""
    tail = 0.9
    n = int((dur + tail) * SR)
    t = np.arange(n, dtype=np.float64) / SR
    detunes_l = [-0.0045, 0.0018, 0.0062]
    detunes_r = [-0.0060, -0.0015, 0.0048]
    if choir:
        harmonics = [1.0, 0.52, 0.28, 0.18, 0.06]
    else:
        harmonics = [1.0, 0.42, 0.24, 0.13, 0.07, 0.035]
    stereo = np.zeros((n, 2), dtype=np.float64)
    for ch, detunes in enumerate((detunes_l, detunes_r)):
        sig = np.zeros(n, dtype=np.float64)
        for d in detunes:
            f0 = hz * (1.0 + d)
            phase0 = (d * 317.0) % (2.0 * math.pi)
            for k, w in enumerate(harmonics, start=1):
                fk = f0 * k
                if fk >= SR * 0.40:
                    break
                sig += (w * (warmth ** (k - 1))) * np.sin(2.0 * math.pi * fk * t + phase0)
        stereo[:, ch] = sig / len(detunes)
    # Slow breathing LFO
    breath = 0.88 + 0.12 * np.sin(2.0 * math.pi * 0.28 * t)
    env = _env_adsr(n, SR, a=min(0.65, dur * 0.32), d=0.25, s=0.88, r=tail)
    return stereo * (env * breath * 0.16 * vel)[:, None]


def synth_flute(hz: float, dur: float, vel: float = 0.75, rng: np.random.Generator | None = None) -> np.ndarray:
    """Expressive woodwind flute / ocarina with delayed vibrato and soft breath chiff."""
    tail = 0.22
    n = int((dur + tail) * SR)
    t = np.arange(n, dtype=np.float64) / SR
    vib_depth = 0.0055 * np.clip((t - 0.12) / 0.25, 0.0, 1.0)
    inst_freq = hz * (1.0 + vib_depth * np.sin(2.0 * math.pi * 5.2 * t))
    phase = 2.0 * math.pi * np.cumsum(inst_freq) / SR
    out = (
        1.0 * np.sin(phase)
        + 0.24 * np.sin(2.0 * phase)
        + 0.07 * np.sin(3.0 * phase)
        + 0.02 * np.sin(4.0 * phase)
    )
    if rng is not None:
        # Soft breathy air envelope
        breath_noise = rng.standard_normal(n)
        k = np.exp(-np.arange(16) / 4.5)
        k /= k.sum()
        breath_noise = np.convolve(breath_noise, k, mode="same")
        chiff = np.exp(-t * 16.0) * 0.12 + 0.025
        out += breath_noise * chiff
    env = _env_adsr(n, SR, a=0.065, d=0.08, s=0.86, r=tail)
    return out * env * (0.24 * vel)


def synth_marimba(hz: float, dur: float, vel: float = 0.8, kalimba: bool = False) -> np.ndarray:
    """Warm wooden marimba or metallic-wood kalimba."""
    total = max(dur + 0.35, 0.75 if not kalimba else 1.25)
    n = int(total * SR)
    t = np.arange(n, dtype=np.float64) / SR
    if kalimba:
        out = (
            1.0 * np.sin(2.0 * math.pi * hz * t) * np.exp(-t * 3.1)
            + 0.30 * np.sin(2.0 * math.pi * hz * 2.92 * t) * np.exp(-t * 8.5)
            + 0.10 * np.sin(2.0 * math.pi * hz * 5.4 * t) * np.exp(-t * 16.0)
        )
    else:
        out = (
            1.0 * np.sin(2.0 * math.pi * hz * t) * np.exp(-t * 5.2)
            + 0.26 * np.sin(2.0 * math.pi * hz * 4.0 * t) * np.exp(-t * 18.0)
            + 0.07 * np.sin(2.0 * math.pi * hz * 9.2 * t) * np.exp(-t * 34.0)
        )
    attack = np.minimum(1.0, t / 0.003)
    fade = min(250, n // 4)
    out[-fade:] *= np.linspace(1.0, 0.0, fade)
    return out * attack * (0.27 * vel)


def synth_bell(hz: float, dur: float, vel: float = 0.75, mod_ratio: float = 2.0, index: float = 1.6) -> np.ndarray:
    """Crystalline FM bell / celesta / music-box shimmer."""
    total = max(dur + 0.8, 2.1)
    n = int(total * SR)
    t = np.arange(n, dtype=np.float64) / SR
    mod_env = index * np.exp(-t * 4.2)
    carrier = np.sin(2.0 * math.pi * hz * t + mod_env * np.sin(2.0 * math.pi * hz * mod_ratio * t))
    shimmer = 0.24 * np.sin(2.0 * math.pi * hz * 2.0 * t) * np.exp(-t * 3.0)
    out = (carrier * np.exp(-t * 1.9) + shimmer) * np.minimum(1.0, t / 0.004)
    fade = min(400, n // 4)
    out[-fade:] *= np.linspace(1.0, 0.0, fade)
    return out * (0.23 * vel)


def synth_bass(hz: float, dur: float, vel: float = 0.8, bowed: bool = False) -> np.ndarray:
    """Warm upright / cello / sub bass."""
    tail = 0.22 if bowed else 0.35
    n = int((dur + tail) * SR)
    t = np.arange(n, dtype=np.float64) / SR
    out = (
        1.0 * np.sin(2.0 * math.pi * hz * t)
        + 0.52 * np.sin(2.0 * math.pi * hz * 2.0 * t) * np.exp(-t * (0.6 if bowed else 2.2))
        + 0.20 * np.sin(2.0 * math.pi * hz * 3.0 * t) * np.exp(-t * (1.2 if bowed else 4.0))
        + 0.08 * np.sin(2.0 * math.pi * hz * 4.0 * t) * np.exp(-t * (2.0 if bowed else 6.5))
    )
    if bowed:
        env = _env_adsr(n, SR, a=0.09, d=0.1, s=0.86, r=tail)
    else:
        env = _env_adsr(n, SR, a=0.008, d=0.18, s=0.45, r=tail) * np.exp(-t * 0.9)
    return out * env * (0.30 * vel)


def synth_brass(hz: float, dur: float, vel: float = 0.8) -> np.ndarray:
    """Heroic warm orchestral horn / brass swell with dynamic filter bloom."""
    tail = 0.28
    n = int((dur + tail) * SR)
    t = np.arange(n, dtype=np.float64) / SR
    bloom = np.clip(t / 0.14, 0.25, 1.0)
    out = np.zeros(n, dtype=np.float64)
    for det in (-0.003, 0.003):
        f0 = hz * (1.0 + det)
        for k in range(1, 9):
            fk = f0 * k
            if fk >= SR * 0.42:
                break
            amp = (1.0 / (k ** 1.12)) * (bloom ** (k - 1))
            out += amp * np.sin(2.0 * math.pi * fk * t)
    env = _env_adsr(n, SR, a=0.06, d=0.12, s=0.82, r=tail)
    return out * env * (0.14 * vel)


def synth_perc(kind: str, vel: float = 0.7, rng: np.random.Generator | None = None) -> np.ndarray:
    """Tasteful percussion voices."""
    r = rng if rng is not None else np.random.default_rng(1)
    if kind in ("kick", "taiko"):
        dur = 0.38 if kind == "taiko" else 0.26
        n = int(dur * SR)
        t = np.arange(n, dtype=np.float64) / SR
        f_start = 108.0 if kind == "taiko" else 135.0
        f_end = 48.0 if kind == "taiko" else 44.0
        freq = f_end + (f_start - f_end) * np.exp(-t * (18.0 if kind == "taiko" else 28.0))
        phase = 2.0 * math.pi * np.cumsum(freq) / SR
        body = np.sin(phase) * np.exp(-t * (6.8 if kind == "taiko" else 11.0))
        click = r.standard_normal(n) * np.exp(-t * 140.0) * 0.25
        return (body + click) * (0.42 * vel)
    if kind == "tom":
        n = int(0.35 * SR)
        t = np.arange(n, dtype=np.float64) / SR
        freq = 86.0 + 55.0 * np.exp(-t * 16.0)
        phase = 2.0 * math.pi * np.cumsum(freq) / SR
        return np.sin(phase) * np.exp(-t * 8.0) * (0.34 * vel)
    if kind in ("snare", "shaker", "sleigh"):
        dur = 0.16 if kind == "snare" else (0.10 if kind == "shaker" else 0.22)
        n = int(dur * SR)
        t = np.arange(n, dtype=np.float64) / SR
        noise = r.standard_normal(n)
        if kind == "snare":
            # Band-shaped noise + warm body
            k = np.array([0.25, 0.5, 0.25])
            noise = np.convolve(noise, k, mode="same")
            body = np.sin(2.0 * math.pi * 185.0 * t) * np.exp(-t * 28.0) * 0.45
            return (noise * np.exp(-t * 22.0) * 0.55 + body) * (0.28 * vel)
        if kind == "shaker":
            hp = np.diff(noise, prepend=0.0)
            env = np.minimum(1.0, t / 0.015) * np.exp(-t * 36.0)
            return hp * env * (0.12 * vel)
        # sleigh bells: shimmering high-passed metallic burst
        hp = np.diff(np.diff(noise, prepend=0.0), prepend=0.0)
        ring = np.sin(2.0 * math.pi * 4186.0 * t) * 0.25 + np.sin(2.0 * math.pi * 5587.0 * t) * 0.18
        env = np.minimum(1.0, t / 0.008) * np.exp(-t * 18.0)
        return (hp * 0.25 + ring) * env * (0.12 * vel)
    if kind == "woodblock":
        n = int(0.11 * SR)
        t = np.arange(n, dtype=np.float64) / SR
        sig = (np.sin(2.0 * math.pi * 780.0 * t) + 0.45 * np.sin(2.0 * math.pi * 1190.0 * t))
        return sig * np.exp(-t * 42.0) * (0.24 * vel)
    if kind == "anvil":
        n = int(0.45 * SR)
        t = np.arange(n, dtype=np.float64) / SR
        base = 920.0
        sig = (
            1.0 * np.sin(2.0 * math.pi * base * t) * np.exp(-t * 7.5)
            + 0.55 * np.sin(2.0 * math.pi * base * 2.756 * t) * np.exp(-t * 12.0)
            + 0.30 * np.sin(2.0 * math.pi * base * 4.07 * t) * np.exp(-t * 18.0)
            + 0.15 * np.sin(2.0 * math.pi * base * 5.43 * t) * np.exp(-t * 25.0)
        )
        return sig * np.minimum(1.0, t / 0.002) * (0.18 * vel)
    return np.zeros(0, dtype=np.float64)


# ---------------------------------------------------------------------------
# Circular stereo hall reverb & mastering
# ---------------------------------------------------------------------------

def apply_circular_reverb(stereo: np.ndarray, decay_sec: float, wet: float, seed: int) -> np.ndarray:
    """Mathematically circular stereo FFT hall reverb (100% seamless loop wrap)."""
    if wet <= 0.001 or decay_sec <= 0.05:
        return stereo
    n = stereo.shape[0]
    ir_len = min(n, int(min(decay_sec * 3.0, 5.5) * SR))
    rng = np.random.default_rng(seed)
    t = np.arange(ir_len, dtype=np.float64) / SR
    # Smooth exponential tail with gentle pre-delay and air damping
    env = np.exp(-t * (6.9 / max(decay_sec, 0.2)))
    predelay = int(0.018 * SR)
    env[:predelay] *= np.linspace(0.0, 0.35, predelay)

    out = np.empty_like(stereo)
    for ch in range(2):
        noise = rng.standard_normal(ir_len)
        # Warm low-pass on the IR so reverb sounds lush rather than fizzy
        k = np.exp(-np.arange(14) / 3.5)
        k /= k.sum()
        ir_raw = np.convolve(noise, k, mode="same") * env
        # Add a few early reflections
        for ms, g in ((19, 0.32), (31, 0.24), (47, 0.18), (68, 0.13)):
            idx = int((ms + ch * 5) * SR / 1000)
            if idx < ir_len:
                ir_raw[idx] += g
        ir_raw /= (np.sqrt(np.sum(ir_raw * ir_raw)) + 1e-12)
        ir_padded = np.zeros(n, dtype=np.float64)
        ir_padded[:ir_len] = ir_raw
        wet_sig = np.fft.irfft(np.fft.rfft(stereo[:, ch]) * np.fft.rfft(ir_padded), n=n)
        out[:, ch] = stereo[:, ch] * (1.0 - 0.35 * wet) + wet_sig * wet
    return out


def master_loop(stereo: np.ndarray, target_rms_db: float = -17.0) -> np.ndarray:
    """High-pass sub-rumble, gentle loudness leveling, and soft limiting.

    Because both note wrap-around and FFT convolution reverb are mathematically circular on
    ``canvas.n``, the signal is already continuous across the loop boundary without an edge notch.
    """
    n = stereo.shape[0]
    freqs = np.fft.rfftfreq(n, d=1.0 / SR)
    hp = np.clip((freqs - 24.0) / 16.0, 0.0, 1.0)
    lp = 1.0 / np.sqrt(1.0 + (freqs / 13500.0) ** 4)
    curve = hp * lp
    cleaned = np.empty_like(stereo)
    for ch in range(2):
        cleaned[:, ch] = np.fft.irfft(np.fft.rfft(stereo[:, ch]) * curve, n=n)

    rms = float(np.sqrt(np.mean(cleaned * cleaned)) + 1e-12)
    target_rms = 10.0 ** (target_rms_db / 20.0)
    scaled = cleaned * (target_rms / rms)
    # Gentle soft-knee limiting (keeps peaks below -1 dBFS without harsh clipping)
    limited = np.tanh(scaled * 0.92) / math.tanh(0.92) * 0.89
    return limited.astype(np.float32)


# ---------------------------------------------------------------------------
# Track blueprint & arrangement engine
# ---------------------------------------------------------------------------

@dataclass(frozen=True)
class TrackSpec:
    slug: str
    title: str
    root: str
    octave: int
    scale: str
    bpm: float
    beats_per_bar: int
    bars: int
    prog_a: tuple[int, ...]        # scale degrees for A section (length 4 or 8)
    prog_b: tuple[int, ...]        # scale degrees for B section (length 4 or 8)
    pad_style: str                 # "strings", "choir", "warm", "none"
    lead_style: str                # "piano", "flute", "bell", "brass", "marimba", "kalimba", "pluck"
    arp_style: str                 # "pluck", "piano", "marimba", "kalimba", "bell", "none"
    bass_style: str                # "bowed", "plucked", "driving", "drone"
    perc_style: str                # "none", "soft", "folk", "march", "anvil", "cavern", "waltz", "sleigh", "clockwork", "boss", "raid", "safari", "spider"
    reverb_sec: float
    reverb_wet: float
    melody_a: tuple[tuple[float, int, float], ...]  # (beat_offset_in_4bar, scale_deg, dur_beats)
    melody_b: tuple[tuple[float, int, float], ...]
    seventh_chords: bool = False
    arp_density: int = 2           # notes per beat (1, 2, or 4)
    lead_octave_shift: int = 12


def _seed_for(slug: str) -> int:
    return int.from_bytes(hashlib.sha256(f"alpaka-ost-{slug}".encode()).digest()[:4], "little")


def _render_lead(style: str, hz: float, dur: float, vel: float, rng: np.random.Generator) -> np.ndarray:
    if style == "piano":
        return synth_piano(hz, dur, vel)
    if style == "flute":
        return synth_flute(hz, dur, vel, rng)
    if style == "bell":
        return synth_bell(hz, dur, vel, mod_ratio=2.0, index=1.5)
    if style == "brass":
        return synth_brass(hz, dur, vel)
    if style == "marimba":
        return synth_marimba(hz, dur, vel, kalimba=False)
    if style == "kalimba":
        return synth_marimba(hz, dur, vel, kalimba=True)
    return synth_pluck(hz, dur, vel, bright=0.75, rng=rng)


def _render_arp(style: str, hz: float, dur: float, vel: float, rng: np.random.Generator) -> np.ndarray:
    if style == "piano":
        return synth_piano(hz, dur, vel * 0.85)
    if style == "marimba":
        return synth_marimba(hz, dur, vel * 0.85, kalimba=False)
    if style == "kalimba":
        return synth_marimba(hz, dur, vel * 0.85, kalimba=True)
    if style == "bell":
        return synth_bell(hz, dur, vel * 0.72, mod_ratio=3.0, index=1.2)
    return synth_pluck(hz, dur, vel * 0.88, bright=0.68, rng=rng)


def compose_track(spec: TrackSpec) -> np.ndarray:
    rng = np.random.default_rng(_seed_for(spec.slug))
    raw_total_sec = (60.0 / spec.bpm) * spec.beats_per_bar * spec.bars
    canvas = LoopCanvas(raw_total_sec)
    # Align the musical beat grid exactly to the circular buffer length (<=0.5% tempo nudge)
    # so every bar, beat, and percussion hit wraps across the loop boundary with 0.000 ms drift.
    total_sec = canvas.n / SR
    bar_sec = total_sec / spec.bars
    beat_sec = bar_sec / spec.beats_per_bar
    root_m = note_midi(spec.root, spec.octave)

    # Build full chord sequence across all bars
    half_bars = spec.bars // 2
    chords: list[int] = []
    for i in range(half_bars):
        chords.append(spec.prog_a[i % len(spec.prog_a)])
    for i in range(spec.bars - half_bars):
        chords.append(spec.prog_b[i % len(spec.prog_b)])

    # 1. Pad & Bass layers (per bar)
    for bar, deg in enumerate(chords):
        t_bar = bar * bar_sec
        is_b = bar >= half_bars
        triad = triad_from_degree(root_m, spec.scale, deg, seventh=spec.seventh_chords)
        # Keep voicing in comfortable mid-register
        voiced = [m - 12 if m > root_m + 14 else m for m in triad]
        if spec.pad_style != "none":
            warmth = 0.82 if spec.pad_style == "warm" else 0.72
            choir = spec.pad_style == "choir"
            pad_vel = (0.48 if not is_b else 0.56)
            for idx, m in enumerate(voiced):
                sig = synth_pad(midi_to_hz(m), bar_sec * 1.02, vel=pad_vel / math.sqrt(len(voiced)),
                                warmth=warmth, choir=choir)
                canvas.add(t_bar, sig, pan=0.0, gain=1.0)

        # Bass
        bass_m = scale_midi(root_m - 12, spec.scale, deg)
        while bass_m > 52:
            bass_m -= 12
        while bass_m < 33:
            bass_m += 12
        bass_hz = midi_to_hz(bass_m)
        fifth_hz = midi_to_hz(bass_m + 7)
        if spec.bass_style == "drone":
            canvas.add(t_bar, synth_bass(bass_hz, bar_sec * 1.04, vel=0.72, bowed=True), pan=0.0)
        elif spec.bass_style == "bowed":
            canvas.add(t_bar, synth_bass(bass_hz, bar_sec * 0.95, vel=0.75, bowed=True), pan=-0.04)
            if spec.beats_per_bar == 4 and is_b:
                canvas.add(t_bar + 2 * beat_sec, synth_bass(fifth_hz, beat_sec * 1.8, vel=0.52, bowed=True), pan=0.04)
        elif spec.bass_style == "driving":
            steps = spec.beats_per_bar * 2
            for s in range(steps):
                t_s = t_bar + s * (beat_sec * 0.5)
                hz = fifth_hz if (s % 4 == 3) else (bass_hz * (2.0 if s % 4 == 2 else 1.0))
                vel = 0.78 if s % 2 == 0 else 0.54
                canvas.add(t_s, synth_bass(hz, beat_sec * 0.44, vel=vel, bowed=False), pan=0.0)
        else:  # plucked
            canvas.add(t_bar, synth_bass(bass_hz, beat_sec * 1.6, vel=0.76, bowed=False), pan=0.0)
            if spec.beats_per_bar == 4:
                canvas.add(t_bar + 2.0 * beat_sec, synth_bass(fifth_hz, beat_sec * 1.4, vel=0.58, bowed=False), pan=0.0)
            elif spec.beats_per_bar == 3:
                canvas.add(t_bar + 1.5 * beat_sec, synth_bass(fifth_hz, beat_sec * 1.1, vel=0.50, bowed=False), pan=0.0)

        # 2. Arpeggio / accompaniment layer
        if spec.arp_style != "none":
            arp_notes = triad + [triad[0] + 12]
            if spec.beats_per_bar == 3:
                pattern = [0, 1, 2, 3, 2, 1]
                step_beats = 0.5
            elif spec.arp_density == 4:
                pattern = [0, 2, 1, 3, 2, 1, 3, 2] * 2
                step_beats = 0.25
            elif spec.arp_density == 1:
                pattern = [0, 2, 1, 3]
                step_beats = 1.0
            else:
                pattern = [0, 1, 2, 3, 2, 1, 2, 0]
                step_beats = 0.5

            for s_idx, p_idx in enumerate(pattern):
                if s_idx * step_beats >= spec.beats_per_bar:
                    break
                # Occasional gentle breathing rest in A section
                if not is_b and spec.arp_density >= 2 and (s_idx == len(pattern) - 1) and (bar % 2 == 1):
                    continue
                m = arp_notes[p_idx % len(arp_notes)]
                t_note = t_bar + s_idx * step_beats * beat_sec
                vel = 0.56 if (s_idx % 2 == 0) else 0.42
                if is_b:
                    vel *= 1.12
                pan = -0.32 if (s_idx % 2 == 0) else 0.32
                sig = _render_arp(spec.arp_style, midi_to_hz(m), step_beats * beat_sec * 1.35, vel, rng)
                canvas.add(t_note, sig, pan=pan)

        # 3. Percussion layer
        _add_percussion(canvas, spec.perc_style, t_bar, beat_sec, spec.beats_per_bar, bar, is_b, rng)

    # 4. Melody layer (repeated across 4-bar phrases in A and B with subtle B-section lift)
    phrase_bars = 4
    phrase_sec = phrase_bars * bar_sec
    for phrase_idx in range(spec.bars // phrase_bars):
        t_phrase = phrase_idx * phrase_sec
        is_b = phrase_idx >= (spec.bars // (2 * phrase_bars))
        mel = spec.melody_b if is_b else spec.melody_a
        # Second pass of A or B gets subtle octave / dynamic lift
        second_pass = (phrase_idx % 2 == 1)
        for beat_off, deg, dur_b in mel:
            t_note = t_phrase + beat_off * beat_sec
            m = scale_midi(root_m + spec.lead_octave_shift, spec.scale, deg)
            vel = 0.78 if not is_b else 0.86
            if second_pass and beat_off >= phrase_bars * spec.beats_per_bar * 0.5:
                vel *= 1.06
            sig = _render_lead(spec.lead_style, midi_to_hz(m), dur_b * beat_sec, vel, rng)
            canvas.add(t_note, sig, pan=0.08 if not is_b else -0.06)
            # Subtle harmony sparkle on second pass of B section
            if is_b and second_pass and dur_b >= 1.0:
                harm_m = scale_midi(root_m + spec.lead_octave_shift, spec.scale, deg - 2)
                hsig = _render_lead(spec.lead_style, midi_to_hz(harm_m), dur_b * beat_sec, vel * 0.36, rng)
                canvas.add(t_note, hsig, pan=-0.24)

    # 5. Circular stereo reverb & mastering
    wet = apply_circular_reverb(canvas.buf, spec.reverb_sec, spec.reverb_wet, _seed_for(spec.slug) ^ 0x5A5A)
    return master_loop(wet)


def _add_percussion(
    canvas: LoopCanvas, style: str, t_bar: float, beat_sec: float,
    bpb: int, bar: int, is_b: bool, rng: np.random.Generator,
) -> None:
    if style == "none":
        return
    if style == "soft":
        canvas.add(t_bar, synth_perc("kick", 0.45, rng), pan=0.0)
        if bpb == 4:
            canvas.add(t_bar + 2.0 * beat_sec, synth_perc("shaker", 0.42, rng), pan=0.22)
            if is_b:
                canvas.add(t_bar + 3.0 * beat_sec, synth_perc("shaker", 0.34, rng), pan=-0.22)
    elif style == "waltz":
        canvas.add(t_bar, synth_perc("kick", 0.40, rng), pan=0.0)
        canvas.add(t_bar + 1.0 * beat_sec, synth_perc("shaker", 0.32, rng), pan=0.18)
        canvas.add(t_bar + 2.0 * beat_sec, synth_perc("shaker", 0.28, rng), pan=-0.18)
    elif style == "sleigh":
        canvas.add(t_bar, synth_perc("kick", 0.42, rng), pan=0.0)
        for b in range(bpb):
            canvas.add(t_bar + b * beat_sec, synth_perc("sleigh", 0.55 if b == 0 else 0.38, rng), pan=0.25 if b % 2 else -0.25)
    elif style == "folk":
        canvas.add(t_bar, synth_perc("kick", 0.55, rng), pan=0.0)
        canvas.add(t_bar + 1.0 * beat_sec, synth_perc("shaker", 0.45, rng), pan=0.20)
        canvas.add(t_bar + 2.0 * beat_sec, synth_perc("kick", 0.42, rng), pan=0.0)
        canvas.add(t_bar + 2.5 * beat_sec, synth_perc("shaker", 0.35, rng), pan=-0.20)
        canvas.add(t_bar + 3.0 * beat_sec, synth_perc("snare", 0.42, rng), pan=-0.08)
    elif style == "march":
        canvas.add(t_bar, synth_perc("taiko", 0.68, rng), pan=0.0)
        canvas.add(t_bar + 1.0 * beat_sec, synth_perc("snare", 0.46, rng), pan=-0.12)
        canvas.add(t_bar + 2.0 * beat_sec, synth_perc("taiko", 0.58, rng), pan=0.0)
        canvas.add(t_bar + 3.0 * beat_sec, synth_perc("snare", 0.52, rng), pan=0.12)
        if is_b:
            canvas.add(t_bar + 3.5 * beat_sec, synth_perc("tom", 0.46, rng), pan=0.18)
    elif style == "anvil":
        canvas.add(t_bar, synth_perc("taiko", 0.62, rng), pan=0.0)
        canvas.add(t_bar + 1.0 * beat_sec, synth_perc("anvil", 0.52, rng), pan=0.26)
        canvas.add(t_bar + 2.0 * beat_sec, synth_perc("taiko", 0.52, rng), pan=0.0)
        canvas.add(t_bar + 3.0 * beat_sec, synth_perc("anvil", 0.46, rng), pan=-0.24)
        if is_b and bar % 2 == 1:
            canvas.add(t_bar + 3.5 * beat_sec, synth_perc("anvil", 0.36, rng), pan=0.14)
    elif style == "cavern":
        canvas.add(t_bar, synth_perc("tom", 0.52, rng), pan=-0.15)
        canvas.add(t_bar + 2.5 * beat_sec, synth_perc("tom", 0.40, rng), pan=0.18)
        if is_b:
            canvas.add(t_bar + 1.5 * beat_sec, synth_perc("woodblock", 0.34, rng), pan=0.25)
    elif style == "spider":
        for step in (0.0, 0.5, 1.5, 2.0, 3.0, 3.5):
            kind = "kick" if step in (0.0, 2.0) else "woodblock"
            vel = 0.58 if kind == "kick" else (0.45 if is_b else 0.34)
            canvas.add(t_bar + step * beat_sec, synth_perc(kind, vel, rng), pan=-0.28 if step % 1.0 else 0.22)
    elif style == "clockwork":
        for step in (0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 3.5):
            if step in (0.0, 2.0):
                canvas.add(t_bar + step * beat_sec, synth_perc("kick", 0.44, rng), pan=0.0)
            vel = 0.44 if (int(step * 2) % 2 == 0) else 0.28
            canvas.add(t_bar + step * beat_sec, synth_perc("woodblock", vel, rng), pan=-0.30 if int(step * 2) % 2 == 0 else 0.30)
    elif style == "safari":
        for step, kind, vel, pan in (
            (0.0, "tom", 0.62, -0.15), (0.75, "woodblock", 0.40, 0.25),
            (1.5, "tom", 0.50, 0.15), (2.0, "kick", 0.58, 0.0),
            (2.5, "shaker", 0.44, -0.22), (3.0, "tom", 0.54, 0.20),
            (3.5, "woodblock", 0.44, -0.25),
        ):
            canvas.add(t_bar + step * beat_sec, synth_perc(kind, vel * (1.1 if is_b else 0.92), rng), pan=pan)
    elif style in ("boss", "raid"):
        # High-energy combat percussion
        for s in range(bpb * 2):
            step = s * 0.5
            if s in (0, 3, 4, 6):
                canvas.add(t_bar + step * beat_sec, synth_perc("taiko" if style == "raid" else "kick", 0.82, rng), pan=0.0)
            if s in (2, 6):
                canvas.add(t_bar + step * beat_sec, synth_perc("snare", 0.72, rng), pan=-0.08)
            canvas.add(t_bar + step * beat_sec, synth_perc("shaker", 0.48 if s % 2 == 0 else 0.34, rng), pan=0.24 if s % 2 else -0.24)
            if is_b and s in (5, 7):
                canvas.add(t_bar + step * beat_sec, synth_perc("tom", 0.66, rng), pan=0.22 if s == 5 else -0.22)


# ---------------------------------------------------------------------------
# All 27 SkyBlock compositions (24 Islands + 3 Boss Themes)
# ---------------------------------------------------------------------------

TRACKS: list[TrackSpec] = [
    # 1. Private Island — "Hearth & Sky" (Warm 3/4 home waltz)
    TrackSpec(
        slug="private_island", title="Hearth & Sky",
        root="F", octave=4, scale="major", bpm=84, beats_per_bar=3, bars=16,
        prog_a=(0, 4, 5, 3), prog_b=(3, 0, 1, 4),
        pad_style="warm", lead_style="piano", arp_style="pluck", bass_style="bowed", perc_style="none",
        reverb_sec=1.6, reverb_wet=0.34, seventh_chords=True,
        melody_a=(
            (0.0, 2, 1.5), (1.5, 4, 1.5), (3.0, 3, 2.0), (5.0, 2, 1.0),
            (6.0, 0, 2.0), (8.0, 2, 1.0), (9.0, 1, 3.0),
        ),
        melody_b=(
            (0.0, 5, 1.5), (1.5, 4, 1.5), (3.0, 2, 2.0), (5.0, 4, 1.0),
            (6.0, 3, 1.5), (7.5, 2, 1.5), (9.0, 4, 2.5),
        ),
    ),
    # 2. Garden — "Sunlit Plots" (Pastoral acoustic guitar & flute)
    TrackSpec(
        slug="garden", title="Sunlit Plots",
        root="G", octave=4, scale="major", bpm=96, beats_per_bar=4, bars=16,
        prog_a=(0, 3, 5, 4), prog_b=(3, 4, 2, 5),
        pad_style="warm", lead_style="flute", arp_style="pluck", bass_style="plucked", perc_style="soft",
        reverb_sec=1.5, reverb_wet=0.28,
        melody_a=(
            (0.0, 2, 1.0), (1.0, 4, 1.0), (2.0, 5, 1.5), (3.5, 4, 0.5),
            (4.0, 3, 2.0), (6.0, 2, 1.5),
            (8.0, 0, 1.0), (9.0, 2, 1.0), (10.0, 4, 2.0),
            (12.0, 3, 1.0), (13.0, 2, 1.0), (14.0, 1, 2.0),
        ),
        melody_b=(
            (0.0, 5, 1.5), (1.5, 6, 0.5), (2.0, 7, 2.0),
            (4.0, 6, 1.0), (5.0, 5, 1.0), (6.0, 4, 2.0),
            (8.0, 4, 1.0), (9.0, 5, 1.0), (10.0, 4, 1.0), (11.0, 2, 1.0),
            (12.0, 3, 2.0), (14.0, 4, 2.0),
        ),
    ),
    # 3. Hub — "Village Square" (Iconic welcoming RPG town theme)
    TrackSpec(
        slug="hub", title="Village Square",
        root="C", octave=4, scale="major", bpm=104, beats_per_bar=4, bars=16,
        prog_a=(0, 4, 5, 3), prog_b=(1, 4, 2, 5),
        pad_style="strings", lead_style="flute", arp_style="pluck", bass_style="plucked", perc_style="folk",
        reverb_sec=1.7, reverb_wet=0.30,
        melody_a=(
            (0.0, 0, 1.0), (1.0, 2, 1.0), (2.0, 4, 1.5), (3.5, 5, 0.5),
            (4.0, 4, 1.0), (5.0, 2, 1.0), (6.0, 1, 2.0),
            (8.0, 2, 1.0), (9.0, 3, 1.0), (10.0, 4, 1.5), (11.5, 2, 0.5),
            (12.0, 3, 1.5), (13.5, 2, 0.5), (14.0, 0, 2.0),
        ),
        melody_b=(
            (0.0, 5, 1.0), (1.0, 6, 1.0), (2.0, 7, 1.5), (3.5, 5, 0.5),
            (4.0, 4, 1.5), (5.5, 5, 0.5), (6.0, 4, 2.0),
            (8.0, 6, 1.0), (9.0, 5, 1.0), (10.0, 4, 1.0), (11.0, 2, 1.0),
            (12.0, 3, 1.0), (13.0, 4, 1.0), (14.0, 4, 2.0),
        ),
    ),
    # 4. Dark Auction — "Velvet Bids" (Secretive 3/4 harmonic minor intrigue)
    TrackSpec(
        slug="dark_auction", title="Velvet Bids",
        root="D", octave=4, scale="harmonic_minor", bpm=92, beats_per_bar=3, bars=16,
        prog_a=(0, 5, 3, 4), prog_b=(0, 6, 5, 4),
        pad_style="strings", lead_style="bell", arp_style="piano", bass_style="plucked", perc_style="waltz",
        reverb_sec=2.0, reverb_wet=0.38,
        melody_a=(
            (0.0, 4, 1.5), (1.5, 5, 1.5), (3.0, 4, 2.0), (5.0, 2, 1.0),
            (6.0, 3, 1.5), (7.5, 2, 1.5), (9.0, 1, 1.5), (10.5, 6, 1.5),
        ),
        melody_b=(
            (0.0, 7, 1.5), (1.5, 6, 1.5), (3.0, 5, 1.5), (4.5, 4, 1.5),
            (6.0, 5, 2.0), (8.0, 3, 1.0), (9.0, 4, 3.0),
        ),
    ),
    # 5. The Farming Islands — "Golden Harvest" (Lively folk groove)
    TrackSpec(
        slug="the_farming_islands", title="Golden Harvest",
        root="D", octave=4, scale="major", bpm=108, beats_per_bar=4, bars=16,
        prog_a=(0, 3, 0, 4), prog_b=(5, 3, 0, 4),
        pad_style="warm", lead_style="pluck", arp_style="marimba", bass_style="plucked", perc_style="folk",
        reverb_sec=1.3, reverb_wet=0.24,
        melody_a=(
            (0.0, 0, 0.5), (0.5, 2, 0.5), (1.0, 4, 1.0), (2.0, 5, 1.0), (3.0, 4, 1.0),
            (4.0, 3, 1.0), (5.0, 2, 1.0), (6.0, 0, 2.0),
            (8.0, 2, 0.5), (8.5, 4, 0.5), (9.0, 5, 1.0), (10.0, 4, 1.0), (11.0, 2, 1.0),
            (12.0, 1, 1.5), (13.5, 2, 0.5), (14.0, 4, 2.0),
        ),
        melody_b=(
            (0.0, 5, 1.0), (1.0, 7, 1.0), (2.0, 6, 1.0), (3.0, 5, 1.0),
            (4.0, 4, 1.5), (5.5, 3, 0.5), (6.0, 2, 2.0),
            (8.0, 4, 1.0), (9.0, 5, 1.0), (10.0, 7, 1.5), (11.5, 5, 0.5),
            (12.0, 4, 1.0), (13.0, 2, 1.0), (14.0, 4, 2.0),
        ),
    ),
    # 6. The Park — "Canopy Breeze" (Serene forest Lydian woodwinds & marimba)
    TrackSpec(
        slug="the_park", title="Canopy Breeze",
        root="E", octave=4, scale="lydian", bpm=88, beats_per_bar=4, bars=16,
        prog_a=(0, 1, 5, 4), prog_b=(3, 0, 1, 0),
        pad_style="warm", lead_style="flute", arp_style="marimba", bass_style="bowed", perc_style="soft",
        reverb_sec=2.1, reverb_wet=0.36, seventh_chords=True,
        melody_a=(
            (0.0, 4, 2.0), (2.0, 3, 1.0), (3.0, 2, 1.0),
            (4.0, 1, 2.5), (6.5, 2, 1.5),
            (8.0, 4, 1.5), (9.5, 5, 0.5), (10.0, 6, 2.0),
            (12.0, 4, 3.0),
        ),
        melody_b=(
            (0.0, 6, 1.5), (1.5, 7, 0.5), (2.0, 6, 2.0),
            (4.0, 4, 1.5), (5.5, 3, 0.5), (6.0, 2, 2.0),
            (8.0, 3, 1.5), (9.5, 4, 0.5), (10.0, 5, 2.0),
            (12.0, 4, 1.5), (13.5, 2, 0.5), (14.0, 0, 2.0),
        ),
    ),
    # 7. Moonglade Marsh — "Bioluminescent Mist" (Mystical glowing twilight swamp)
    TrackSpec(
        slug="moonglade_marsh", title="Bioluminescent Mist",
        root="F#", octave=4, scale="dorian", bpm=78, beats_per_bar=4, bars=16,
        prog_a=(0, 3, 5, 6), prog_b=(3, 0, 2, 6),
        pad_style="choir", lead_style="bell", arp_style="kalimba", bass_style="drone", perc_style="none",
        reverb_sec=3.0, reverb_wet=0.46, seventh_chords=True,
        melody_a=(
            (0.0, 4, 2.0), (2.0, 6, 2.0), (4.0, 5, 2.5), (6.5, 4, 1.5),
            (8.0, 2, 2.0), (10.0, 3, 2.0), (12.0, 1, 3.5),
        ),
        melody_b=(
            (0.0, 7, 2.0), (2.0, 6, 1.5), (3.5, 5, 0.5), (4.0, 4, 3.0),
            (8.0, 5, 2.0), (10.0, 4, 1.5), (11.5, 2, 0.5), (12.0, 3, 3.5),
        ),
    ),
    # 8. Torrhus Canyon — "Red Rock Echoes" (Dusty open canyon guitar & flute)
    TrackSpec(
        slug="torrhus_canyon", title="Red Rock Echoes",
        root="A", octave=3, scale="dorian", bpm=96, beats_per_bar=4, bars=16,
        prog_a=(0, 6, 3, 0), prog_b=(2, 6, 3, 4),
        pad_style="warm", lead_style="flute", arp_style="pluck", bass_style="plucked", perc_style="cavern",
        reverb_sec=2.6, reverb_wet=0.42, lead_octave_shift=12,
        melody_a=(
            (0.0, 0, 1.5), (1.5, 2, 0.5), (2.0, 4, 2.0),
            (4.0, 3, 1.5), (5.5, 2, 0.5), (6.0, 1, 2.0),
            (8.0, 5, 2.0), (10.0, 4, 1.0), (11.0, 2, 1.0),
            (12.0, 0, 3.0),
        ),
        melody_b=(
            (0.0, 7, 1.5), (1.5, 5, 0.5), (2.0, 4, 2.0),
            (4.0, 6, 1.5), (5.5, 4, 0.5), (6.0, 3, 2.0),
            (8.0, 4, 1.0), (9.0, 5, 1.0), (10.0, 4, 2.0),
            (12.0, 2, 1.5), (13.5, 1, 0.5), (14.0, 0, 2.0),
        ),
    ),
    # 9. Spider's Den — "Silk & Shadow" (Creeping Phrygian tension)
    TrackSpec(
        slug="spiders_den", title="Silk & Shadow",
        root="E", octave=4, scale="phrygian", bpm=112, beats_per_bar=4, bars=16,
        prog_a=(0, 1, 0, 6), prog_b=(3, 1, 6, 0),
        pad_style="strings", lead_style="bell", arp_style="pluck", bass_style="driving", perc_style="spider",
        reverb_sec=1.8, reverb_wet=0.35, arp_density=2,
        melody_a=(
            (0.0, 0, 1.0), (1.0, 1, 1.0), (2.0, 4, 1.5), (3.5, 3, 0.5),
            (4.0, 1, 2.0), (6.0, 0, 1.5),
            (8.0, 4, 1.0), (9.0, 5, 1.0), (10.0, 4, 1.0), (11.0, 1, 1.0),
            (12.0, 2, 1.5), (13.5, 1, 0.5), (14.0, 0, 2.0),
        ),
        melody_b=(
            (0.0, 7, 1.0), (1.0, 5, 1.0), (2.0, 4, 1.5), (3.5, 5, 0.5),
            (4.0, 3, 2.0), (6.0, 1, 2.0),
            (8.0, 4, 1.0), (9.0, 3, 1.0), (10.0, 1, 1.0), (11.0, 2, 1.0),
            (12.0, 1, 2.0), (14.0, 0, 2.0),
        ),
    ),
    # 10. The End — "Void Horizon" (Vast haunting cosmic pads & obsidian bells)
    TrackSpec(
        slug="the_end", title="Void Horizon",
        root="C#", octave=4, scale="minor", bpm=76, beats_per_bar=4, bars=16,
        prog_a=(0, 5, 2, 6), prog_b=(3, 0, 5, 4),
        pad_style="choir", lead_style="bell", arp_style="piano", bass_style="drone", perc_style="none",
        reverb_sec=3.5, reverb_wet=0.50, arp_density=1, seventh_chords=True,
        melody_a=(
            (0.0, 4, 2.5), (3.0, 2, 1.0), (4.0, 5, 3.0),
            (8.0, 6, 2.0), (10.0, 4, 2.0), (12.0, 1, 3.5),
        ),
        melody_b=(
            (0.0, 7, 2.5), (3.0, 6, 1.0), (4.0, 4, 3.0),
            (8.0, 5, 2.0), (10.0, 3, 2.0), (12.0, 4, 3.5),
        ),
    ),
    # 11. Crimson Isle — "Brimstone Reign" (Volcanic Phrygian Dominant brass & war drums)
    TrackSpec(
        slug="crimson_isle", title="Brimstone Reign",
        root="D", octave=3, scale="phrygian_dom", bpm=118, beats_per_bar=4, bars=16,
        prog_a=(0, 1, 6, 0), prog_b=(3, 1, 5, 0),
        pad_style="choir", lead_style="brass", arp_style="pluck", bass_style="driving", perc_style="march",
        reverb_sec=2.0, reverb_wet=0.36, lead_octave_shift=12,
        melody_a=(
            (0.0, 0, 1.5), (1.5, 1, 0.5), (2.0, 2, 1.5), (3.5, 1, 0.5),
            (4.0, 4, 2.5), (6.5, 2, 1.5),
            (8.0, 5, 1.5), (9.5, 4, 0.5), (10.0, 2, 2.0),
            (12.0, 1, 2.0), (14.0, 0, 2.0),
        ),
        melody_b=(
            (0.0, 7, 1.5), (1.5, 5, 0.5), (2.0, 4, 2.0),
            (4.0, 5, 1.0), (5.0, 4, 1.0), (6.0, 2, 2.0),
            (8.0, 4, 1.5), (9.5, 2, 0.5), (10.0, 1, 2.0),
            (12.0, 2, 1.5), (13.5, 1, 0.5), (14.0, 0, 2.0),
        ),
    ),
    # 12. Gold Mine — "Pickaxe & Lantern" (Rhythmic cheerful mine delve)
    TrackSpec(
        slug="gold_mine", title="Pickaxe & Lantern",
        root="A", octave=3, scale="dorian", bpm=102, beats_per_bar=4, bars=16,
        prog_a=(0, 3, 6, 0), prog_b=(2, 3, 6, 4),
        pad_style="warm", lead_style="pluck", arp_style="marimba", bass_style="plucked", perc_style="anvil",
        reverb_sec=1.9, reverb_wet=0.34, lead_octave_shift=12,
        melody_a=(
            (0.0, 0, 1.0), (1.0, 2, 0.5), (1.5, 3, 0.5), (2.0, 4, 2.0),
            (4.0, 5, 1.0), (5.0, 4, 1.0), (6.0, 2, 2.0),
            (8.0, 3, 1.0), (9.0, 4, 1.0), (10.0, 2, 1.5), (11.5, 1, 0.5),
            (12.0, 0, 3.0),
        ),
        melody_b=(
            (0.0, 4, 1.0), (1.0, 5, 1.0), (2.0, 7, 2.0),
            (4.0, 6, 1.0), (5.0, 5, 1.0), (6.0, 4, 2.0),
            (8.0, 5, 1.0), (9.0, 4, 1.0), (10.0, 2, 1.0), (11.0, 3, 1.0),
            (12.0, 4, 2.0), (14.0, 2, 2.0),
        ),
    ),
    # 13. Deep Caverns — "Echoing Shafts" (Mysterious resonant underground marimba)
    TrackSpec(
        slug="deep_caverns", title="Echoing Shafts",
        root="G", octave=3, scale="minor", bpm=86, beats_per_bar=4, bars=16,
        prog_a=(0, 5, 3, 4), prog_b=(2, 5, 3, 6),
        pad_style="strings", lead_style="marimba", arp_style="kalimba", bass_style="bowed", perc_style="cavern",
        reverb_sec=2.7, reverb_wet=0.44, lead_octave_shift=12,
        melody_a=(
            (0.0, 0, 1.5), (1.5, 2, 1.5), (3.0, 4, 1.0),
            (4.0, 5, 2.0), (6.0, 4, 2.0),
            (8.0, 3, 1.5), (9.5, 2, 0.5), (10.0, 1, 2.0),
            (12.0, 2, 1.5), (13.5, 0, 2.5),
        ),
        melody_b=(
            (0.0, 6, 2.0), (2.0, 5, 1.0), (3.0, 4, 1.0),
            (4.0, 5, 2.0), (6.0, 2, 2.0),
            (8.0, 4, 1.5), (9.5, 3, 0.5), (10.0, 2, 2.0),
            (12.0, 1, 2.0), (14.0, 4, 2.0),
        ),
    ),
    # 14. Dwarven Mines — "Halls of Mithril" (Noble dwarven horn & forge-anvil theme)
    TrackSpec(
        slug="dwarven_mines", title="Halls of Mithril",
        root="D", octave=3, scale="dorian", bpm=100, beats_per_bar=4, bars=16,
        prog_a=(0, 6, 3, 0), prog_b=(2, 6, 3, 4),
        pad_style="strings", lead_style="brass", arp_style="piano", bass_style="bowed", perc_style="anvil",
        reverb_sec=2.5, reverb_wet=0.40, lead_octave_shift=12,
        melody_a=(
            (0.0, 0, 1.5), (1.5, 4, 0.5), (2.0, 4, 1.5), (3.5, 5, 0.5),
            (4.0, 6, 2.0), (6.0, 4, 2.0),
            (8.0, 3, 1.5), (9.5, 2, 0.5), (10.0, 4, 2.0),
            (12.0, 2, 1.5), (13.5, 1, 0.5), (14.0, 0, 2.0),
        ),
        melody_b=(
            (0.0, 7, 2.0), (2.0, 6, 1.0), (3.0, 5, 1.0),
            (4.0, 4, 2.0), (6.0, 5, 2.0),
            (8.0, 6, 1.5), (9.5, 5, 0.5), (10.0, 4, 2.0),
            (12.0, 5, 1.5), (13.5, 4, 0.5), (14.0, 4, 2.0),
        ),
    ),
    # 15. Crystal Hollows — "Prismatic Depths" (Sparkling Lydian crystal chimes)
    TrackSpec(
        slug="crystal_hollows", title="Prismatic Depths",
        root="B", octave=3, scale="lydian", bpm=90, beats_per_bar=4, bars=16,
        prog_a=(0, 1, 4, 0), prog_b=(5, 1, 3, 4),
        pad_style="choir", lead_style="bell", arp_style="bell", bass_style="bowed", perc_style="soft",
        reverb_sec=3.2, reverb_wet=0.48, seventh_chords=True, lead_octave_shift=12,
        melody_a=(
            (0.0, 4, 1.5), (1.5, 6, 0.5), (2.0, 7, 2.0),
            (4.0, 6, 1.5), (5.5, 4, 0.5), (6.0, 3, 2.0),
            (8.0, 4, 1.0), (9.0, 5, 1.0), (10.0, 6, 2.0),
            (12.0, 7, 3.0),
        ),
        melody_b=(
            (0.0, 9, 1.5), (1.5, 7, 0.5), (2.0, 6, 2.0),
            (4.0, 7, 1.5), (5.5, 6, 0.5), (6.0, 4, 2.0),
            (8.0, 3, 1.5), (9.5, 4, 0.5), (10.0, 6, 2.0),
            (12.0, 4, 3.5),
        ),
    ),
    # 16. Mineshaft — "Glacite Silence" (Icy frozen tunnel bells & sparse piano)
    TrackSpec(
        slug="mineshaft", title="Glacite Silence",
        root="F#", octave=4, scale="minor", bpm=72, beats_per_bar=4, bars=16,
        prog_a=(0, 5, 3, 4), prog_b=(2, 5, 6, 0),
        pad_style="choir", lead_style="piano", arp_style="bell", bass_style="drone", perc_style="none",
        reverb_sec=3.4, reverb_wet=0.50, arp_density=1, seventh_chords=True,
        melody_a=(
            (0.0, 4, 2.5), (3.0, 3, 1.0), (4.0, 2, 3.0),
            (8.0, 5, 2.0), (10.0, 4, 2.0), (12.0, 1, 3.5),
        ),
        melody_b=(
            (0.0, 7, 2.0), (2.0, 5, 2.0), (4.0, 4, 2.5), (6.5, 2, 1.5),
            (8.0, 3, 2.0), (10.0, 2, 2.0), (12.0, 0, 3.5),
        ),
    ),
    # 17. Backwater Bayou — "Swamp Lantern" (Laid-back Mixolydian swamp groove)
    TrackSpec(
        slug="backwater_bayou", title="Swamp Lantern",
        root="G", octave=3, scale="mixolydian", bpm=88, beats_per_bar=4, bars=16,
        prog_a=(0, 6, 3, 0), prog_b=(3, 6, 0, 4),
        pad_style="warm", lead_style="pluck", arp_style="kalimba", bass_style="plucked", perc_style="soft",
        reverb_sec=2.2, reverb_wet=0.38, lead_octave_shift=12,
        melody_a=(
            (0.0, 0, 1.0), (1.0, 2, 1.5), (2.5, 3, 0.5), (3.0, 4, 1.0),
            (4.0, 6, 1.5), (5.5, 4, 0.5), (6.0, 2, 2.0),
            (8.0, 3, 1.5), (9.5, 2, 0.5), (10.0, 0, 2.0),
            (12.0, 1, 1.0), (13.0, 2, 1.0), (14.0, 0, 2.0),
        ),
        melody_b=(
            (0.0, 5, 1.5), (1.5, 6, 0.5), (2.0, 4, 2.0),
            (4.0, 6, 1.0), (5.0, 4, 1.0), (6.0, 3, 2.0),
            (8.0, 4, 1.5), (9.5, 2, 0.5), (10.0, 1, 2.0),
            (12.0, 2, 1.5), (13.5, 4, 2.5),
        ),
    ),
    # 18. Lotus Atoll — "Coral Tide" (Breezy tropical marimba & kalimba)
    TrackSpec(
        slug="lotus_atoll", title="Coral Tide",
        root="Eb", octave=4, scale="major", bpm=94, beats_per_bar=4, bars=16,
        prog_a=(0, 5, 3, 4), prog_b=(3, 0, 1, 4),
        pad_style="warm", lead_style="kalimba", arp_style="marimba", bass_style="plucked", perc_style="soft",
        reverb_sec=2.0, reverb_wet=0.36, seventh_chords=True,
        melody_a=(
            (0.0, 2, 1.0), (1.0, 4, 1.5), (2.5, 5, 1.5),
            (4.0, 4, 1.5), (5.5, 2, 0.5), (6.0, 0, 2.0),
            (8.0, 3, 1.0), (9.0, 4, 1.0), (10.0, 5, 1.5), (11.5, 4, 0.5),
            (12.0, 2, 2.0), (14.0, 1, 2.0),
        ),
        melody_b=(
            (0.0, 5, 1.5), (1.5, 7, 0.5), (2.0, 6, 1.5), (3.5, 5, 0.5),
            (4.0, 4, 2.0), (6.0, 2, 2.0),
            (8.0, 4, 1.0), (9.0, 5, 1.0), (10.0, 4, 1.5), (11.5, 2, 0.5),
            (12.0, 4, 3.0),
        ),
    ),
    # 19. Jerry's Workshop — "Snowfall Hearth" (Festive 3/4 celesta & sleigh bells)
    TrackSpec(
        slug="jerrys_workshop", title="Snowfall Hearth",
        root="Bb", octave=4, scale="major", bpm=106, beats_per_bar=3, bars=16,
        prog_a=(0, 3, 4, 0), prog_b=(5, 3, 1, 4),
        pad_style="strings", lead_style="bell", arp_style="piano", bass_style="plucked", perc_style="sleigh",
        reverb_sec=1.9, reverb_wet=0.36,
        melody_a=(
            (0.0, 4, 1.0), (1.0, 5, 1.0), (2.0, 4, 1.0),
            (3.0, 3, 1.5), (4.5, 2, 1.5),
            (6.0, 1, 1.0), (7.0, 2, 1.0), (8.0, 4, 1.0),
            (9.0, 2, 2.5),
        ),
        melody_b=(
            (0.0, 7, 1.5), (1.5, 6, 1.5), (3.0, 5, 1.5), (4.5, 4, 1.5),
            (6.0, 3, 1.0), (7.0, 4, 1.0), (8.0, 5, 1.0), (9.0, 4, 2.5),
        ),
    ),
    # 20. Dungeon Hub — "Before the Gate" (Somber cathedral calm before the run)
    TrackSpec(
        slug="dungeon_hub", title="Before the Gate",
        root="C", octave=3, scale="minor", bpm=82, beats_per_bar=4, bars=16,
        prog_a=(0, 5, 3, 4), prog_b=(5, 2, 3, 4),
        pad_style="choir", lead_style="brass", arp_style="bell", bass_style="drone", perc_style="none",
        reverb_sec=3.0, reverb_wet=0.46, arp_density=1, lead_octave_shift=12,
        melody_a=(
            (0.0, 0, 2.0), (2.0, 2, 2.0), (4.0, 5, 2.5), (6.5, 4, 1.5),
            (8.0, 3, 2.0), (10.0, 2, 2.0), (12.0, 4, 3.5),
        ),
        melody_b=(
            (0.0, 5, 2.0), (2.0, 6, 2.0), (4.0, 7, 2.5), (6.5, 5, 1.5),
            (8.0, 4, 2.0), (10.0, 3, 2.0), (12.0, 4, 3.5),
        ),
    ),
    # 21. Catacombs — "Crypt Sprint" (Driving gothic dungeon clear)
    TrackSpec(
        slug="catacombs", title="Crypt Sprint",
        root="E", octave=3, scale="harmonic_minor", bpm=128, beats_per_bar=4, bars=16,
        prog_a=(0, 5, 3, 4), prog_b=(0, 2, 5, 4),
        pad_style="strings", lead_style="bell", arp_style="pluck", bass_style="driving", perc_style="march",
        reverb_sec=2.1, reverb_wet=0.35, arp_density=2, lead_octave_shift=12,
        melody_a=(
            (0.0, 4, 1.0), (1.0, 5, 0.5), (1.5, 4, 0.5), (2.0, 2, 1.0), (3.0, 0, 1.0),
            (4.0, 5, 1.5), (5.5, 4, 0.5), (6.0, 3, 2.0),
            (8.0, 3, 1.0), (9.0, 4, 1.0), (10.0, 5, 1.0), (11.0, 3, 1.0),
            (12.0, 4, 1.5), (13.5, 6, 0.5), (14.0, 7, 2.0),
        ),
        melody_b=(
            (0.0, 7, 1.0), (1.0, 6, 0.5), (1.5, 7, 0.5), (2.0, 9, 2.0),
            (4.0, 7, 1.0), (5.0, 5, 1.0), (6.0, 4, 2.0),
            (8.0, 5, 1.0), (9.0, 4, 1.0), (10.0, 3, 1.0), (11.0, 2, 1.0),
            (12.0, 4, 2.0), (14.0, 6, 2.0),
        ),
    ),
    # 22. Kuudra — "Tides of Ash" (Relentless volcanic lava raid)
    TrackSpec(
        slug="kuudra", title="Tides of Ash",
        root="C", octave=3, scale="phrygian", bpm=134, beats_per_bar=4, bars=16,
        prog_a=(0, 1, 6, 0), prog_b=(3, 1, 6, 4),
        pad_style="choir", lead_style="brass", arp_style="pluck", bass_style="driving", perc_style="raid",
        reverb_sec=1.6, reverb_wet=0.30, arp_density=2, lead_octave_shift=12,
        melody_a=(
            (0.0, 0, 1.0), (1.0, 4, 1.0), (2.0, 5, 1.0), (3.0, 4, 1.0),
            (4.0, 1, 1.5), (5.5, 2, 0.5), (6.0, 4, 2.0),
            (8.0, 6, 1.0), (9.0, 5, 1.0), (10.0, 4, 1.0), (11.0, 1, 1.0),
            (12.0, 0, 3.0),
        ),
        melody_b=(
            (0.0, 7, 1.0), (1.0, 6, 1.0), (2.0, 5, 1.0), (3.0, 4, 1.0),
            (4.0, 5, 1.5), (5.5, 4, 0.5), (6.0, 1, 2.0),
            (8.0, 4, 1.0), (9.0, 5, 1.0), (10.0, 6, 1.5), (11.5, 4, 0.5),
            (12.0, 5, 1.5), (13.5, 1, 0.5), (14.0, 0, 2.0),
        ),
    ),
    # 23. The Rift — "Inverted Clockwork" (Quirky surreal Lydian-Augmented clockwork)
    TrackSpec(
        slug="the_rift", title="Inverted Clockwork",
        root="Ab", octave=4, scale="lydian_aug", bpm=98, beats_per_bar=4, bars=16,
        prog_a=(0, 2, 4, 1), prog_b=(3, 0, 5, 2),
        pad_style="choir", lead_style="bell", arp_style="marimba", bass_style="plucked", perc_style="clockwork",
        reverb_sec=2.6, reverb_wet=0.42, seventh_chords=True,
        melody_a=(
            (0.0, 0, 0.75), (0.75, 3, 0.75), (1.5, 4, 1.5), (3.0, 2, 1.0),
            (4.0, 5, 1.5), (5.5, 4, 0.5), (6.0, 3, 2.0),
            (8.0, 6, 1.0), (9.0, 4, 1.0), (10.0, 3, 1.5), (11.5, 1, 0.5),
            (12.0, 2, 2.0), (14.0, 0, 2.0),
        ),
        melody_b=(
            (0.0, 7, 1.0), (1.0, 5, 1.0), (2.0, 6, 1.5), (3.5, 4, 0.5),
            (4.0, 3, 1.5), (5.5, 5, 0.5), (6.0, 4, 2.0),
            (8.0, 5, 1.0), (9.0, 3, 1.0), (10.0, 2, 1.0), (11.0, 4, 1.0),
            (12.0, 3, 2.0), (14.0, 1, 2.0),
        ),
    ),
    # 24. Critter Safari — "Wild Trail" (Upbeat kalimba, marimba & hand drums)
    TrackSpec(
        slug="critter_safari", title="Wild Trail",
        root="A", octave=4, scale="pent_major", bpm=112, beats_per_bar=4, bars=16,
        prog_a=(0, 3, 4, 0), prog_b=(2, 3, 4, 3),
        pad_style="warm", lead_style="flute", arp_style="kalimba", bass_style="plucked", perc_style="safari",
        reverb_sec=1.5, reverb_wet=0.28,
        melody_a=(
            (0.0, 0, 0.75), (0.75, 1, 0.75), (1.5, 2, 1.0), (2.5, 3, 1.5),
            (4.0, 4, 1.0), (5.0, 3, 1.0), (6.0, 2, 2.0),
            (8.0, 3, 0.75), (8.75, 4, 0.75), (9.5, 5, 1.5), (11.0, 3, 1.0),
            (12.0, 2, 1.5), (13.5, 1, 0.5), (14.0, 0, 2.0),
        ),
        melody_b=(
            (0.0, 5, 1.0), (1.0, 6, 1.0), (2.0, 5, 1.0), (3.0, 4, 1.0),
            (4.0, 3, 1.5), (5.5, 4, 0.5), (6.0, 5, 2.0),
            (8.0, 4, 1.0), (9.0, 3, 1.0), (10.0, 2, 1.0), (11.0, 3, 1.0),
            (12.0, 4, 2.0), (14.0, 2, 2.0),
        ),
    ),
    # 25. Boss: Slayer — "Blood & Steel" (Fast high-adrenaline combat theme)
    TrackSpec(
        slug="boss_slayer", title="Blood & Steel",
        root="D", octave=3, scale="minor", bpm=142, beats_per_bar=4, bars=16,
        prog_a=(0, 5, 2, 6), prog_b=(3, 5, 6, 4),
        pad_style="strings", lead_style="brass", arp_style="pluck", bass_style="driving", perc_style="boss",
        reverb_sec=1.3, reverb_wet=0.26, arp_density=2, lead_octave_shift=12,
        melody_a=(
            (0.0, 0, 0.75), (0.75, 0, 0.75), (1.5, 2, 0.5), (2.0, 4, 1.5), (3.5, 3, 0.5),
            (4.0, 5, 1.5), (5.5, 4, 0.5), (6.0, 2, 2.0),
            (8.0, 2, 1.0), (9.0, 4, 1.0), (10.0, 6, 1.5), (11.5, 5, 0.5),
            (12.0, 4, 1.5), (13.5, 2, 0.5), (14.0, 1, 2.0),
        ),
        melody_b=(
            (0.0, 7, 1.5), (1.5, 6, 0.5), (2.0, 5, 1.0), (3.0, 4, 1.0),
            (4.0, 5, 1.5), (5.5, 7, 0.5), (6.0, 6, 2.0),
            (8.0, 6, 1.0), (9.0, 5, 1.0), (10.0, 4, 1.0), (11.0, 3, 1.0),
            (12.0, 4, 2.0), (14.0, 6, 2.0),
        ),
    ),
    # 26. Boss: Dungeon — "Necron's Throne" (Epic gothic orchestral boss theme)
    TrackSpec(
        slug="boss_dungeon", title="Necron's Throne",
        root="F", octave=3, scale="harmonic_minor", bpm=138, beats_per_bar=4, bars=16,
        prog_a=(0, 5, 3, 4), prog_b=(5, 2, 3, 4),
        pad_style="choir", lead_style="brass", arp_style="piano", bass_style="driving", perc_style="raid",
        reverb_sec=2.1, reverb_wet=0.35, arp_density=2, lead_octave_shift=12,
        melody_a=(
            (0.0, 0, 1.5), (1.5, 2, 0.5), (2.0, 4, 2.0),
            (4.0, 5, 1.5), (5.5, 4, 0.5), (6.0, 3, 2.0),
            (8.0, 3, 1.0), (9.0, 4, 1.0), (10.0, 5, 1.5), (11.5, 4, 0.5),
            (12.0, 6, 2.0), (14.0, 7, 2.0),
        ),
        melody_b=(
            (0.0, 7, 1.5), (1.5, 8, 0.5), (2.0, 9, 2.0),
            (4.0, 7, 1.5), (5.5, 6, 0.5), (6.0, 5, 2.0),
            (8.0, 5, 1.0), (9.0, 4, 1.0), (10.0, 3, 1.0), (11.0, 4, 1.0),
            (12.0, 6, 2.0), (14.0, 4, 2.0),
        ),
    ),
    # 27. Boss: World / Dragon — "Wings of the Void" (Sweeping cinematic dragon theme)
    TrackSpec(
        slug="boss_world", title="Wings of the Void",
        root="G", octave=3, scale="minor", bpm=132, beats_per_bar=4, bars=16,
        prog_a=(0, 6, 5, 4), prog_b=(2, 6, 5, 4),
        pad_style="choir", lead_style="brass", arp_style="pluck", bass_style="driving", perc_style="boss",
        reverb_sec=2.4, reverb_wet=0.38, arp_density=2, lead_octave_shift=12,
        melody_a=(
            (0.0, 4, 1.5), (1.5, 5, 0.5), (2.0, 7, 2.0),
            (4.0, 6, 1.5), (5.5, 5, 0.5), (6.0, 4, 2.0),
            (8.0, 5, 1.5), (9.5, 4, 0.5), (10.0, 2, 2.0),
            (12.0, 3, 1.0), (13.0, 4, 1.0), (14.0, 4, 2.0),
        ),
        melody_b=(
            (0.0, 9, 2.0), (2.0, 7, 1.0), (3.0, 6, 1.0),
            (4.0, 5, 2.0), (6.0, 6, 2.0),
            (8.0, 7, 1.5), (9.5, 6, 0.5), (10.0, 5, 2.0),
            (12.0, 4, 1.5), (13.5, 6, 0.5), (14.0, 7, 2.0),
        ),
    ),
]


def write_ogg_vorbis(path: Path, stereo_f32: np.ndarray, quality: float = 1.5) -> None:
    """Encode stereo float32 PCM to OGG Vorbis via ffmpeg's libvorbis."""
    pcm = np.ascontiguousarray(stereo_f32, dtype="<f4").tobytes()
    cmd = [
        FFMPEG_EXE, "-y", "-hide_banner", "-loglevel", "error",
        "-f", "f32le", "-ar", str(SR), "-ac", "2", "-i", "pipe:0",
        "-c:a", "libvorbis", "-q:a", str(quality),
        str(path),
    ]
    proc = subprocess.run(cmd, input=pcm, capture_output=True)
    if proc.returncode != 0:
        raise RuntimeError(f"ffmpeg failed for {path}: {proc.stderr.decode(errors='replace')}")


def _render_one(args: tuple[int, int, TrackSpec]) -> tuple[int, str, int]:
    idx, total, spec = args
    audio = compose_track(spec)
    out_path = OUT_DIR / f"{spec.slug}.ogg"
    write_ogg_vorbis(out_path, audio, quality=1.0)
    size = out_path.stat().st_size
    dur = audio.shape[0] / SR
    target_dur = (60.0 / spec.bpm) * spec.beats_per_bar * spec.bars
    tempo_drift_pct = abs(dur - target_dur) / target_dur * 100.0
    rms_db = 20.0 * math.log10(float(np.sqrt(np.mean(audio * audio))) + 1e-12)
    peak_db = 20.0 * math.log10(float(np.max(np.abs(audio))) + 1e-12)
    seam = float(np.max(np.abs(audio[-1] - audio[0])))
    line = (
        f"[{idx:2d}/{total}] {spec.slug:22s} | {spec.title:20s} | "
        f"{dur:5.2f}s (bpmΔ {tempo_drift_pct:.2f}%) | {size/1024:5.1f} KB | RMS {rms_db:5.1f} dB | Peak {peak_db:5.1f} dB | seam {seam:.4f}"
    )
    return idx, line, size


def main() -> None:
    from concurrent.futures import ProcessPoolExecutor

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    jobs = [(i, len(TRACKS), spec) for i, spec in enumerate(TRACKS, start=1)]
    total_bytes = 0
    with ProcessPoolExecutor(max_workers=3) as pool:
        for _, line, size in pool.map(_render_one, jobs):
            total_bytes += size
            print(line, flush=True)
    print(f"\nTotal: {len(TRACKS)} tracks, {total_bytes / (1024 * 1024):.2f} MB in {OUT_DIR}")


if __name__ == "__main__":
    main()
