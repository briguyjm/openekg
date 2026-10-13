#!/usr/bin/env python3
"""Compare an OpenEKG recording against a Kardia PDF from the same sitting.

The two recordings are NOT the same beats (one app records at a time), so this compares
beat *morphology* via a median beat (the trick Kardia uses internally), plus heart rate and
absolute amplitude. It auto-aligns polarity (ECG sign is a display convention) and the median
beats' timing by cross-correlation, then reports concrete deltas and an overlay figure.

    .venv/bin/python tools/compare_kardia.py \
        recordings/<id>/ecg.csv  compare/ecg-<...>.kardia.csv  [--out compare/overlay.png]

Both inputs are time_s,ecg_mV at (nominally) 300 Hz. The Kardia CSV comes from
tools/digitize_kardia_pdf.py; the OpenEKG CSV uses its filtered column.
"""
import argparse
import csv

import numpy as np

FS = 300


def load(path, prefer_filtered=True):
    rows = list(csv.reader(open(path)))
    hdr = rows[0]
    arr = np.array([[float(x) for x in r] for r in rows[1:]])
    col = len(hdr) - 1
    if prefer_filtered:
        for i, h in enumerate(hdr):
            if "filt" in h.lower():
                col = i
    return arr[:, col].astype(float)


def detect_r(sig, fs=FS):
    """Lightweight Pan-Tompkins-ish detector, polarity independent."""
    from scipy.signal import butter, filtfilt
    b, a = butter(2, [5 / (fs / 2), 15 / (fs / 2)], "band")
    band = filtfilt(b, a, sig)
    energy = np.convolve(np.diff(band, prepend=band[0]) ** 2, np.ones(int(0.15 * fs)), "same")
    win = 2 * fs
    typ = np.median([energy[i:i + win].max() for i in range(0, len(energy), win)])
    thr = 0.3 * typ
    peaks, last, ref = [], -10 ** 9, int(0.25 * fs)
    for i in range(1, len(energy) - 1):
        if energy[i] > thr and energy[i] >= energy[i - 1] and energy[i] > energy[i + 1]:
            if i - last < ref:
                if energy[i] > energy[peaks[-1]]:
                    peaks[-1] = i
            else:
                peaks.append(i);
            last = i
    # refine to largest |deflection| of the band within +-80 ms
    s = int(0.08 * fs)
    out = []
    for p in peaks:
        j0, j1 = max(0, p - s), min(len(band), p + s)
        out.append(j0 + int(np.argmax(np.abs(band[j0:j1] - np.median(band)))))
    return np.array(sorted(set(out)))


def median_beat(sig, peaks, fs=FS, pre=0.30, post=0.42):
    a, b = int(pre * fs), int(post * fs)
    segs = [sig[p - a:p + b] for p in peaks if p - a >= 0 and p + b <= len(sig)]
    if len(segs) < 3:
        return None, None
    m = np.median(np.vstack(segs), axis=0)
    t = (np.arange(-a, b)) / fs * 1000  # ms, R at 0
    return t, m


def orient_up(beat):
    """Flip so the dominant QRS deflection is positive (R up)."""
    base = np.median(beat)
    return beat if (beat.max() - base) >= (base - beat.min()) else (2 * base - beat)


def qrs_width_ms(t, beat, fs=FS):
    base = np.median(beat)
    dev = beat - base
    pk = np.argmax(np.abs(dev))
    half = abs(dev[pk]) / 2
    i = pk
    while i > 0 and abs(dev[i]) > half:
        i -= 1
    j = pk
    while j < len(dev) - 1 and abs(dev[j]) > half:
        j += 1
    return (j - i) / fs * 1000


def hr(peaks, fs=FS):
    rr = np.diff(peaks) / fs
    rr = rr[(rr > 0.25) & (rr < 2.5)]
    return 60 / np.median(rr) if len(rr) else float("nan")


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("openekg_csv")
    ap.add_argument("kardia_csv")
    ap.add_argument("--out", default="compare/overlay.png")
    args = ap.parse_args(argv)

    oe = load(args.openekg_csv, prefer_filtered=True)
    ka = load(args.kardia_csv, prefer_filtered=False)
    oe_p, ka_p = detect_r(oe), detect_r(ka)
    to, mo = median_beat(oe, oe_p)
    tk, mk = median_beat(ka, ka_p)
    if mo is None or mk is None:
        raise SystemExit("Not enough beats to build a median beat.")

    # polarity as recorded by each (before we force both up for overlay)
    def polarity(beat):
        base = np.median(beat)
        return "R up" if (beat.max() - base) >= (base - beat.min()) else "R down"
    oe_pol, ka_pol = polarity(mo), polarity(mk)
    mo_u, mk_u = orient_up(mo), orient_up(mk)

    # align timing by cross-correlation of the upright median beats
    lag = np.argmax(np.correlate(mo_u - mo_u.mean(), mk_u - mk_u.mean(), "full")) - (len(mk_u) - 1)
    mk_shift = np.roll(mk_u, lag)

    def amp(beat):
        base = np.median(beat)
        return abs(beat[np.argmax(np.abs(beat - base))] - base)
    oe_amp, ka_amp = amp(mo_u), amp(mk_u)

    corr = np.corrcoef(mo_u, mk_shift)[0, 1]

    print("=== Heart rate ===")
    print("  OpenEKG %.1f bpm (%d beats)   Kardia %.1f bpm (%d beats)"
          % (hr(oe_p), len(oe_p), hr(ka_p), len(ka_p)))
    print("=== Polarity as recorded ===")
    print("  OpenEKG: %s      Kardia: %s%s" % (oe_pol, ka_pol,
          "   <-- DISAGREE (convention/placement)" if oe_pol != ka_pol else ""))
    print("=== QRS amplitude (dominant deflection) ===")
    print("  OpenEKG %.3f mV   Kardia %.3f mV   ratio OpenEKG/Kardia = %.2f"
          % (oe_amp, ka_amp, oe_amp / ka_amp))
    print("=== QRS width (half-amplitude) ===")
    print("  OpenEKG %.0f ms    Kardia %.0f ms" % (qrs_width_ms(to, mo_u), qrs_width_ms(tk, mk_u)))
    print("=== Median-beat shape correlation (polarity+timing aligned) ===")
    print("  r = %.3f" % corr)

    try:
        import matplotlib
        matplotlib.use("Agg")
        import matplotlib.pyplot as plt
        fig, ax = plt.subplots(1, 2, figsize=(12, 4))
        ax[0].plot(to, mo_u, label="OpenEKG", color="seagreen")
        ax[0].plot(tk + lag / FS * 1000, mk_shift, label="Kardia (digitized)", color="black", lw=1)
        ax[0].set_title("Median beat, polarity+timing aligned (r=%.2f)" % corr)
        ax[0].set_xlabel("ms (R at 0)"); ax[0].set_ylabel("mV"); ax[0].legend(); ax[0].grid(alpha=.3)
        ax[0].axhline(0, color="k", lw=.3)
        # scaled overlay to compare shape independent of amplitude
        ax[1].plot(to, (mo_u - np.median(mo_u)) / oe_amp, label="OpenEKG", color="seagreen")
        ax[1].plot(tk + lag / FS * 1000, (mk_shift - np.median(mk_shift)) / ka_amp,
                   label="Kardia", color="black", lw=1)
        ax[1].set_title("Amplitude-normalized shape"); ax[1].set_xlabel("ms"); ax[1].grid(alpha=.3)
        ax[1].axhline(0, color="k", lw=.3)
        plt.tight_layout(); plt.savefig(args.out, dpi=120)
        print("wrote", args.out)
    except ImportError:
        pass
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
