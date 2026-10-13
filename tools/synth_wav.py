#!/usr/bin/env python3
"""Write a synthetic KardiaMobile-style FM signal (19 kHz carrier, 200 Hz/mV, 72 bpm).

    .venv/bin/python tools/synth_wav.py out.wav [--seconds 30] [--carrier 19000] [--level -20]

Useful for testing the decoder, or for playing through a speaker near the phone to test the
app end-to-end without the device.
"""
import argparse

import numpy as np
from scipy.io import wavfile


def ecg(t, bpm=72.0):
    ph = np.mod(t, 60 / bpm) - 0.3
    g = lambda a, mu, s: a * np.exp(-((ph - mu) ** 2) / (2 * s * s))
    return g(0.15, -0.2, 0.025) + g(-0.1, -0.03, 0.01) + g(1.2, 0, 0.012) + g(-0.25, 0.03, 0.01) + g(0.3, 0.25, 0.05)


ap = argparse.ArgumentParser()
ap.add_argument("out")
ap.add_argument("--seconds", type=float, default=30)
ap.add_argument("--carrier", type=float, default=19_000)
ap.add_argument("--hz-per-mv", type=float, default=200)
ap.add_argument("--bpm", type=float, default=72)
ap.add_argument("--level", type=float, default=-20, help="dBFS")
ap.add_argument("--noise", type=float, default=-60, help="white noise dBFS")
ap.add_argument("--fs", type=int, default=48_000)
a = ap.parse_args()

t = np.arange(int(a.seconds * a.fs)) / a.fs
phase = 2 * np.pi * np.cumsum(a.carrier + a.hz_per_mv * ecg(t, a.bpm)) / a.fs
x = 10 ** (a.level / 20) * np.sin(phase) + 10 ** (a.noise / 20) * np.random.default_rng(0).standard_normal(len(t))
ramp = np.minimum(1, np.minimum(t, t[-1] - t) / 0.05)  # 50 ms fades avoid clicks on playback
wavfile.write(a.out, a.fs, (x * ramp * 32767).astype(np.int16))
print(f"wrote {a.out}: {a.seconds:.0f} s, carrier {a.carrier:.0f} Hz, {a.bpm:.0f} bpm")
