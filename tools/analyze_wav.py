#!/usr/bin/env python3
"""Analyze / decode a KardiaMobile acoustic capture (e.g. audio.wav saved by OpenEKG).

    .venv/bin/python tools/analyze_wav.py recordings/20261009-123305/audio.wav [--carrier 19000]

Prints the carrier search results and signal quality, then writes next to the input:
    <name>.analysis.png   spectrogram, demodulator jitter, decoded ECG on ECG paper
    <name>.decoded.csv    time_s, ecg_raw_mV, ecg_filtered_mV (300 Hz)

The decoder mirrors the app (mix to baseband, FIR lowpass, phase-difference discriminator,
FIR lowpass to 300 Hz, / Hz-per-mV) but uses zero-phase filters since it runs offline.
"""
import argparse
import sys
from pathlib import Path

import numpy as np
from scipy import signal
from scipy.io import wavfile

OUT_FS = 300


def blackman_lowpass(numtaps, cutoff, fs):
    return signal.firwin(numtaps, cutoff, window="blackman", fs=fs)


def load(path):
    fs, x = wavfile.read(path)
    if x.ndim > 1:
        x = x[:, 0]
    if x.dtype.kind == "i":
        x = x.astype(np.float64) / np.iinfo(x.dtype).max
    return fs, x.astype(np.float64)


def find_carrier(x, fs, lo=14_000, hi=23_500):
    """Centre of the strongest ~2 kHz-wide band between lo and hi (FM spreads the carrier)."""
    f, p = signal.welch(x, fs, nperseg=8192)
    band = (f >= lo) & (f <= min(hi, fs / 2 - 200))
    fb, pb = f[band], p[band]
    df = f[1] - f[0]
    w = max(1, int(1_000 / df))
    smooth = np.convolve(pb, np.ones(2 * w + 1) / (2 * w + 1), mode="same")
    k = int(np.argmax(smooth))
    floor = np.median(pb)
    return fb[k], 10 * np.log10(smooth[k] / floor), (f, p)


def demodulate(x, fs, fc, hz_per_mv):
    d1 = fs // 6000
    mid = fs / d1
    n = np.arange(len(x))
    z = x * np.exp(-2j * np.pi * fc * n / fs)
    zb = signal.convolve(z, blackman_lowpass(255, 1600, fs), mode="same")[::d1]
    inst = np.angle(zb[1:] * np.conj(zb[:-1])) * mid / (2 * np.pi)
    inst = np.concatenate([[inst[0]], inst])
    d2 = int(round(mid / OUT_FS))
    y = signal.convolve(inst, blackman_lowpass(601, 120, mid), mode="same")[::d2] / hz_per_mv
    carrier_level = np.abs(zb) * 2
    return y, inst, mid, carrier_level


def jitter(inst, mid, win_s=0.25):
    w = int(mid * win_s)
    d = np.diff(inst)
    k = len(d) // w
    j = np.sqrt(np.mean(d[: k * w].reshape(k, w) ** 2, axis=1) / 2)
    m = inst[: k * w].reshape(k, w).mean(axis=1)
    return j, m


def ecg_filter(y, mains=60, lowpass=40.0):
    sos = [signal.butter(2, 0.5, "highpass", fs=OUT_FS, output="sos")]
    if mains:
        b, a = signal.iirnotch(mains, 30, fs=OUT_FS)
        sos.append(signal.tf2sos(b, a))
    if lowpass:
        sos.append(signal.butter(2, lowpass, "lowpass", fs=OUT_FS, output="sos"))
    return signal.sosfiltfilt(np.vstack(sos), y, padlen=min(len(y) - 1, 3 * OUT_FS))


def r_peaks(ecg):
    b = signal.sosfiltfilt(signal.butter(2, [5, 15], "bandpass", fs=OUT_FS, output="sos"), ecg)
    e = np.convolve(np.gradient(b) ** 2, np.ones(45) / 45, mode="same")
    win = 2 * OUT_FS
    maxima = [e[i:i + win].max() for i in range(0, len(e), win)]
    thr = 0.3 * np.median(maxima)
    pk, _ = signal.find_peaks(e, height=thr, distance=int(0.25 * OUT_FS))
    s = int(0.08 * OUT_FS)
    return np.array([max(0, p - s) + int(np.argmax(np.abs(b[max(0, p - s):p + s]))) for p in pk], dtype=int)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("wav")
    ap.add_argument("--carrier", type=float, help="carrier Hz (default: auto-detect)")
    ap.add_argument("--hz-per-mv", type=float, default=200.0)
    ap.add_argument("--mains", type=int, default=60)
    ap.add_argument("--invert", action="store_true")
    ap.add_argument("--no-plot", action="store_true")
    a = ap.parse_args()

    fs, x = load(a.wav)
    dur = len(x) / fs
    rms = np.sqrt(np.mean(x ** 2))
    print(f"file: {a.wav}\n  {fs} Hz, {dur:.2f} s, overall level {20 * np.log10(rms * np.sqrt(2) + 1e-12):.1f} dBFS, peak {np.max(np.abs(x)):.3f}")
    if fs < 44_100:
        sys.exit("sample rate too low for a 19 kHz carrier")

    fc_found, prom, (f, p) = find_carrier(x, fs)
    print(f"  strongest 14-23.5 kHz band centred at {fc_found:.0f} Hz, {prom:.1f} dB above band median")
    fc = a.carrier or (round(fc_found / 50) * 50 if prom > 6 else 19_000.0)

    y, inst, mid, level = demodulate(x, fs, fc, a.hz_per_mv)
    if a.invert:
        y = -y
    jit, meanf = jitter(inst, mid)
    good = jit < 200
    print(f"  demodulating at {fc:.0f} Hz: jitter median {np.median(jit):.0f} Hz, "
          f"good {100 * good.mean():.0f}% of 0.25 s windows")
    if good.any():
        off = np.median(meanf[good])
        w = len(inst) // len(good)
        dev = inst[: w * len(good)].reshape(len(good), w)[good].ravel() - off
        p1, p99 = np.percentile(dev, [1, 99])
        print(f"  measured carrier (good windows) = {fc + off:.1f} Hz; deviation p1..p99 = {p1:+.0f}..{p99:+.0f} Hz")

    yf = ecg_filter(y - np.median(y), a.mains)
    pk = r_peaks(yf) if len(yf) > 2 * OUT_FS else np.array([], dtype=int)
    if len(pk) >= 3:
        rr = np.diff(pk) / OUT_FS
        rr = rr[(rr > 0.25) & (rr < 2.5)]
        amp = np.median(yf[pk])
        print(f"  {len(pk)} beats, HR {60 / np.median(rr):.1f} bpm (median RR {np.median(rr) * 1000:.0f} ms), "
              f"median R amplitude {amp:+.2f} mV -> polarity looks {'normal' if amp > 0 else 'INVERTED'}")
    else:
        print("  no beats detected")

    base = Path(a.wav).with_suffix("")
    t = np.arange(len(y)) / OUT_FS
    np.savetxt(f"{base}.decoded.csv", np.column_stack([t, y, yf]), delimiter=",", fmt="%.4f",
               header="time_s,ecg_raw_mV,ecg_filtered_mV", comments="")
    print(f"  wrote {base}.decoded.csv")
    if a.no_plot:
        return

    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    rows = int(np.ceil(dur / 5))
    fig = plt.figure(figsize=(14, 6 + 1.6 * rows))
    gs = fig.add_gridspec(3 + rows, 1, height_ratios=[2.2, 1.2, 1.0] + [1.3] * rows, hspace=0.8)
    ax = fig.add_subplot(gs[0])
    ff, tt, S = signal.spectrogram(x, fs, nperseg=2048, noverlap=1536)
    sel = ff >= 12_000
    ax.pcolormesh(tt, ff[sel] / 1000, 10 * np.log10(S[sel] + 1e-20), shading="auto", cmap="magma")
    ax.axhline(fc / 1000, color="c", lw=0.6, ls="--")
    ax.set_ylabel("kHz"); ax.set_title(f"{Path(a.wav).name}: spectrogram (carrier {fc:.0f} Hz dashed)")
    ax = fig.add_subplot(gs[1])
    ax.semilogy(f / 1000, p, lw=0.7); ax.set_xlim(0, fs / 2000); ax.set_xlabel("kHz"); ax.set_title("average spectrum")
    ax = fig.add_subplot(gs[2])
    tj = (np.arange(len(jit)) + 0.5) * 0.25
    ax.plot(tj, jit, lw=1); ax.axhline(200, color="g", ls=":"); ax.axhline(400, color="orange", ls=":")
    ax.set_ylabel("jitter Hz"); ax.set_yscale("log"); ax.set_xlim(0, dur); ax.set_title("demodulator jitter (green: good < 200 Hz)")
    for r in range(rows):
        ax = fig.add_subplot(gs[3 + r])
        a0, a1 = r * 5 * OUT_FS, min(len(yf), (r + 1) * 5 * OUT_FS)
        ax.plot(t[a0:a1], yf[a0:a1], "k", lw=0.8)
        for q in pk[(pk >= a0) & (pk < a1)]:
            ax.axvline(t[q], color="r", lw=0.4, alpha=0.5)
        ax.set_xlim(r * 5, r * 5 + 5); ax.set_ylim(-1.5, 2.0)
        ax.set_xticks(np.arange(r * 5, r * 5 + 5.01, 0.2), minor=True); ax.set_yticks(np.arange(-1.5, 2.01, 0.5))
        ax.grid(True, which="both", color="#f0b0b0", lw=0.5)
        ax.set_ylabel("mV")
    fig.savefig(f"{base}.analysis.png", dpi=90, bbox_inches="tight")
    print(f"  wrote {base}.analysis.png")


if __name__ == "__main__":
    main()
