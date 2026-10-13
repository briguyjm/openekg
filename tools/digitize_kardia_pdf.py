#!/usr/bin/env python3
"""Digitize the ECG waveform from a Kardia single-recording PDF report.

The report draws the strip as many short black vector segments over a lavender grid, in
several stacked rows, at the standard scale printed on the page (25 mm/s, 10 mm/mV).
This extracts the black trace, splits it into rows, converts points to (time_s, ecg_mV),
and writes a CSV + PNG next to the PDF.

    .venv/bin/python tools/digitize_kardia_pdf.py compare/ecg-YYYYMMDD-HHMMSS.pdf

Assumptions (overridable): trace = black strokes ~0.45 pt wide; grid scale 25 mm/s & 10 mm/mV;
1 mm = 2.8346 pt. Baseline per row = median y of that row (isoelectric line).
"""
import argparse
import sys

import numpy as np
import pymupdf

PT_PER_MM = 72.0 / 25.4          # 2.8346
OUT_FS = 300                      # resample to match OpenEKG


def measure_grid(page):
    """Return measured points-per-mm from the lavender ECG grid, or None if not found.

    The grid's small square is 1 mm; measuring it avoids assuming the PDF uses an unscaled
    72 pt/inch (this report is scaled ~2%, which matters for absolute mV).
    """
    import numpy as np
    xs, ys = [], []
    for d in page.get_drawings():
        c = d.get("color")
        if d["type"] != "s" or not c:
            continue
        if not (abs(c[0] - 0.82) < 0.05 and abs(c[1] - 0.82) < 0.05 and abs(c[2] - 0.96) < 0.05):
            continue
        for it in d["items"]:
            if it[0] != "l":
                continue
            x0, y0, x1, y1 = it[1].x, it[1].y, it[2].x, it[2].y
            if abs(x1 - x0) < 0.5 and abs(y1 - y0) > 3:
                xs.append((x0 + x1) / 2)
            elif abs(y1 - y0) < 0.5 and abs(x1 - x0) > 3:
                ys.append((y0 + y1) / 2)
    sq = []
    for vals in (xs, ys):
        v = np.array(sorted(set(round(x, 2) for x in vals)))
        if len(v) < 5:
            continue
        dv = np.diff(v)
        sq.extend(dv[(dv > 0.5) & (dv < 6)])      # small (1 mm) squares only
    return float(np.median(sq)) if len(sq) >= 10 else None


def trace_strokes(page, width=0.45, tol=0.05, break_gap=3.0, min_xspan=250.0):
    """Reconstruct ordered polylines from the black trace.

    The waveform is stored as thousands of 2-point segments in draw order, each one's end
    meeting the next one's start; a jump larger than [break_gap] is a pen lift between rows.
    Returns one ordered (N,2) point array per row-length stroke.
    """
    segs = []
    for d in page.get_drawings():
        if d["type"] != "s" or not d["color"]:
            continue
        if not all(abs(c) < 0.02 for c in d["color"]) or abs((d["width"] or 0) - width) > tol:
            continue
        for it in d["items"]:
            if it[0] == "l":
                segs.append((it[1].x, it[1].y, it[2].x, it[2].y))
    segs = np.array(segs)
    if len(segs) < 100:
        return []
    gap = np.hypot(segs[1:, 0] - segs[:-1, 2], segs[1:, 1] - segs[:-1, 3])
    breaks = list(np.where(gap > break_gap)[0] + 1)
    strokes = []
    for s, e in zip([0] + breaks, breaks + [len(segs)]):
        chunk = segs[s:e]
        if len(chunk) < 5:
            continue
        pts = np.vstack([chunk[:, :2], chunk[-1, 2:]])
        if pts[:, 0].max() - pts[:, 0].min() >= min_xspan:
            strokes.append(pts)
    return strokes


def digitize(pdf_path, mm_per_s=25.0, mm_per_mv=10.0, out_fs=OUT_FS, verbose=True):
    doc = pymupdf.open(pdf_path)
    best = max(doc, key=lambda pg: len(trace_strokes(pg)) and sum(len(s) for s in trace_strokes(pg)))
    strokes = trace_strokes(best)
    if len(strokes) < 1:
        raise SystemExit("No row-length trace strokes found; is this a single-recording report?")
    strokes.sort(key=lambda s: np.median(s[:, 1]))     # top row (smallest y) first
    pt_per_mm = measure_grid(best) or PT_PER_MM
    px_per_s = mm_per_s * pt_per_mm
    px_per_mv = mm_per_mv * pt_per_mm
    if verbose:
        print("grid: %.3f pt/mm (%s)" % (pt_per_mm,
              "measured" if measure_grid(best) else "assumed 72 pt/in"))
    x0 = min(s[:, 0].min() for s in strokes)
    x1 = max(s[:, 0].max() for s in strokes)
    row_seconds = (x1 - x0) / px_per_s
    if verbose:
        print("%d rows (baseline y: %s), ~%.1f s/row"
              % (len(strokes), ", ".join("%.0f" % np.median(s[:, 1]) for s in strokes), row_seconds))

    times, mvs = [], []
    for r, st in enumerate(strokes):
        xs, ys = st[:, 0], st[:, 1]
        base = np.median(ys)                            # per-row isoelectric line
        xs_m = np.maximum.accumulate(xs)                # enforce monotic time
        n = max(2, int(round((xs_m.max() - xs_m.min()) / px_per_s * out_fs)))
        edges = np.linspace(xs_m.min(), xs_m.max(), n + 1)
        bins = np.clip(np.searchsorted(edges, xs_m, "right") - 1, 0, n - 1)
        # per time-bin, keep the sample with the largest excursion so sharp QRS peaks survive
        grid = np.full(n, np.nan)
        dev = ys - base
        for b, yv, dv in zip(bins, ys, dev):
            if np.isnan(grid[b]) or abs(dv) > abs(grid[b] - base):
                grid[b] = yv
        idx = np.arange(n)
        good = ~np.isnan(grid)
        grid = np.interp(idx, idx[good], grid[good])
        t = r * row_seconds + (idx + 0.5) / n * (xs_m.max() - xs_m.min()) / px_per_s
        mv = (base - grid) / px_per_mv                  # PDF y grows downward
        times.append(t)
        mvs.append(mv)

    t = np.concatenate(times)
    mv = np.concatenate(mvs)
    order = np.argsort(t)
    return t[order], mv[order]


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("pdf")
    ap.add_argument("--mm-per-s", type=float, default=25.0)
    ap.add_argument("--mm-per-mv", type=float, default=10.0)
    args = ap.parse_args(argv)

    t, mv = digitize(args.pdf, args.mm_per_s, args.mm_per_mv)
    base = args.pdf.rsplit(".", 1)[0]
    csv_path = base + ".kardia.csv"
    with open(csv_path, "w") as f:
        f.write("time_s,ecg_mV\n")
        for ti, vi in zip(t, mv):
            f.write("%.5f,%.4f\n" % (ti, vi))
    print("duration %.1f s, %d samples, amplitude p1..p99 = %.2f..%.2f mV"
          % (t[-1], len(t), np.percentile(mv, 1), np.percentile(mv, 99)))
    print("wrote", csv_path)

    try:
        import matplotlib
        matplotlib.use("Agg")
        import matplotlib.pyplot as plt
        m = t <= 8
        plt.figure(figsize=(11, 3))
        plt.plot(t[m], mv[m], lw=0.7, color="black")
        plt.axhline(0, color="k", lw=0.3)
        plt.title("Kardia PDF digitized (first 8 s)")
        plt.xlabel("s"); plt.ylabel("mV"); plt.grid(alpha=0.3)
        plt.tight_layout(); plt.savefig(base + ".kardia.png", dpi=110)
        print("wrote", base + ".kardia.png")
    except ImportError:
        pass
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
