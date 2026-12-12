#!/usr/bin/env python3
"""Renders the Play Store listing graphics with headless Chrome.

  icon-512.png          512x512 hi-res app icon (Play rounds the corners itself)
  feature-graphic.png   1024x500 feature graphic

Run from anywhere: python3 play-store/src/make_assets.py
"""
import math
import pathlib
import subprocess

SRC = pathlib.Path(__file__).resolve().parent
OUT = SRC.parent
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

# Launcher icon artwork, copied from res/drawable/ic_launcher_foreground.xml (108x108 viewport).
HEART = "M54,78 L33,57 C26,50 27,39 35,35 C41,32 48,34 54,41 C60,34 67,32 73,35 C81,39 82,50 75,57 Z"
TRACE = "M30,52 L44,52 L48,44 L53,62 L58,40 L62,52 L78,52"
ICON_BG = "#FFF1F0"
HEART_RED = "#E53935"


def heart_svg(attrs: str) -> str:
    return f"""<svg {attrs} xmlns="http://www.w3.org/2000/svg">
  <path fill="{HEART_RED}" d="{HEART}"/>
  <path fill="none" stroke="#FFFFFF" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round" d="{TRACE}"/>
</svg>"""


def icon_html() -> str:
    # Crop the 108-unit art around the heart (centre 54,55) so it fills ~62% of the square.
    size = 86.8
    x0, y0 = 54 - size / 2, 55 - size / 2
    grid = "".join(
        f'<line x1="{x0 + i * size / 8:.2f}" y1="{y0}" x2="{x0 + i * size / 8:.2f}" y2="{y0 + size}"/>'
        f'<line x1="{x0}" y1="{y0 + i * size / 8:.2f}" x2="{x0 + size}" y2="{y0 + i * size / 8:.2f}"/>'
        for i in range(1, 8)
    )
    return f"""<!doctype html><meta charset="utf-8">
<style>html,body{{margin:0;width:512px;height:512px;overflow:hidden;background:{ICON_BG}}}</style>
<svg width="512" height="512" viewBox="{x0:.2f} {y0:.2f} {size} {size}" xmlns="http://www.w3.org/2000/svg">
  <rect x="{x0}" y="{y0}" width="{size}" height="{size}" fill="{ICON_BG}"/>
  <g stroke="#F8DCD8" stroke-width="0.3">{grid}</g>
  <path fill="{HEART_RED}" d="{HEART}"/>
  <path fill="none" stroke="#FFFFFF" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round" d="{TRACE}"/>
</svg>"""


def ecg_mv(t: float) -> float:
    """Synthetic Lead I beat (mV) at time t seconds into a 0.83 s cycle (~72 bpm)."""
    g = lambda mu, s: math.exp(-((t - mu) ** 2) / (2 * s * s))
    return (0.12 * g(0.16, 0.025) - 0.12 * g(0.300, 0.010) + 1.25 * g(0.322, 0.011)
            - 0.28 * g(0.346, 0.012) + 0.30 * g(0.56, 0.045))


def feature_html() -> str:
    w, h = 1024, 500
    px_mm = 10                      # 25 mm/s, 10 mm/mV at 10 px/mm
    px_s, px_mv = 25 * px_mm, 10 * px_mm
    base = 420
    # Calibration pulse (1 mV, 0.2 s) then beats.
    pts = [(24, base), (40, base), (40, base - px_mv), (90, base - px_mv), (90, base), (110, base)]
    beat = 0.83
    for x in range(110, w + 2):
        t = ((x - 110) / px_s + 0.72) % beat
        pts.append((x, base - ecg_mv(t) * px_mv))
    trace = "M" + " L".join(f"{x:.0f},{y:.1f}" for x, y in pts)

    minor = "".join(f'<line x1="{x}" y1="0" x2="{x}" y2="{h}"/>' for x in range(0, w + 1, px_mm)) + \
            "".join(f'<line x1="0" y1="{y}" x2="{w}" y2="{y}"/>' for y in range(0, h + 1, px_mm))
    major = "".join(f'<line x1="{x}" y1="0" x2="{x}" y2="{h}"/>' for x in range(0, w + 1, 5 * px_mm)) + \
            "".join(f'<line x1="0" y1="{y}" x2="{w}" y2="{y}"/>' for y in range(0, h + 1, 5 * px_mm))

    return f"""<!doctype html><meta charset="utf-8">
<style>
@font-face {{ font-family: Plex; src: url(ibm_plex_sans.ttf); font-weight: 100 700; }}
@font-face {{ font-family: PlexMono; src: url(ibm_plex_mono_medium.ttf); }}
html,body {{ margin:0; width:{w}px; height:{h}px; overflow:hidden; background:#FFF7F6; }}
.wrap {{ position:relative; width:{w}px; height:{h}px; }}
svg.bg {{ position:absolute; inset:0; }}
.brand {{ position:absolute; left:88px; top:92px; display:flex; align-items:center; gap:26px; }}
.brand svg {{ width:150px; height:150px; flex:none; }}
h1 {{ margin:0; font:600 92px/1 Plex; letter-spacing:-2px; color:#16181B; }}
p {{ margin:14px 0 0 3px; font:400 32px/1.25 Plex; color:#3B4046; }}
.scale {{ position:absolute; left:24px; bottom:18px; font:13px PlexMono; letter-spacing:.5px; color:#9A6A64; }}
</style>
<div class="wrap">
<svg class="bg" width="{w}" height="{h}" xmlns="http://www.w3.org/2000/svg">
  <defs><radialGradient id="fade" cx="380" cy="175" r="420" gradientUnits="userSpaceOnUse" gradientTransform="translate(380 175) scale(1 .42) translate(-380 -175)">
    <stop offset="0" stop-color="#FFF7F6" stop-opacity=".92"/><stop offset=".6" stop-color="#FFF7F6" stop-opacity=".6"/><stop offset="1" stop-color="#FFF7F6" stop-opacity="0"/>
  </radialGradient></defs>
  <g stroke="#F8E0DC" stroke-width="1">{minor}</g>
  <g stroke="#EDC3BD" stroke-width="1.2">{major}</g>
  <rect width="{w}" height="{h}" fill="url(#fade)"/>
  <path d="{trace}" fill="none" stroke="#1B1B1F" stroke-width="3" stroke-linejoin="round" stroke-linecap="round"/>
</svg>
<div class="brand">
  {heart_svg('viewBox="24 28 60 54"')}
  <div><h1>OpenEKG</h1><p>Record single-lead ECGs.<br>Keep every bit of the data.</p></div>
</div>
<div class="scale">25 mm/s · 10 mm/mV · Lead I</div>
</div>"""


def render(name: str, html: str, w: int, h: int) -> None:
    page = SRC / f"{name}.html"
    page.write_text(html)
    subprocess.run([CHROME, "--headless", "--disable-gpu", "--hide-scrollbars", "--force-device-scale-factor=1",
                    "--default-background-color=FFFFFFFF",
                    f"--window-size={w},{h}", f"--screenshot={OUT / (name + '.png')}", page.as_uri()],
                   check=True, capture_output=True)


if __name__ == "__main__":
    render("icon-512", icon_html(), 512, 512)
    render("feature-graphic", feature_html(), 1024, 500)
    print("wrote", OUT / "icon-512.png", "and", OUT / "feature-graphic.png")
