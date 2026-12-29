#!/usr/bin/env python3
"""Dibuja el icono de Contraluz: una C de luz con los rayos cruzando su círculo interno.

Genera las dos capas del icono adaptable de Android, el de iOS y la imagen de docs/. Requiere numpy y pillow.
Las medidas van en las 72 unidades visibles del icono; el lienzo de Android tiene 108.
"""
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
SCALE = 12  # muestras por unidad; se reduce al guardar
CENTER, OUTER, INNER, SHIFT = np.array([36.3, 35.8]), 22.0, 15.9, 4.7
LIGHT = np.array([-1.0, 1.0]) / np.sqrt(2)  # la luz llega desde abajo a la izquierda
BEAMS = [(-19.5, 3.2, 2.6, 0.85), (-7.5, 2.4, 2.2, 0.85), (4.5, 4.6, 3.0, 1.25), (19.5, 3.6, 2.8, 0.9)]


def color(h):
    return (np.array([int(h[i:i + 2], 16) for i in (1, 3, 5)]) / 255.0) ** 2.2


def smooth(a, b, v):
    t = np.clip((v - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def streaks(deg, seed=6, size=2.5):
    """Variación suave a lo ancho de los rayos, en dos escalas."""
    rnd, grid, out = np.random.default_rng(seed), np.arange(-190, 191, 1.0), 0
    for s, k in ((size, 1), (size * 0.42, 0.45)):
        v = np.convolve(rnd.normal(0, 1, len(grid) + 120), np.exp(-(np.arange(-60, 61) / s) ** 2), "valid")
        out = out + k * (v - v.mean()) / v.std()
    out = (out - out.min()) / (out.max() - out.min())
    return smooth(0.42, 0.8, np.interp(deg, grid, out)) * np.exp(-(deg / 90) ** 4)


def develop(light, grain=0.012):
    v = np.clip(1 - np.exp(-light * 1.5), 0, 1) ** (1.18 / 2.2)
    noise = np.random.default_rng(3).normal(0, grain, v.shape[:2] + (1,))
    return np.clip(v + noise * (0.3 + v.mean(-1, keepdims=True)), 0, 1)


def layers():
    n = 108 * SCALE
    y, x = np.mgrid[0:n, 0:n].astype(np.float32)
    x, y = (x + 0.5) / SCALE - 18, (y + 0.5) / SCALE - 18
    dist = lambda c: np.hypot(x - c[0], y - c[1])
    inner = CENTER - LIGHT * SHIFT
    out_edge, in_edge = dist(CENTER) - OUTER, dist(inner) - INNER
    facing = ((x - CENTER[0]) * LIGHT[0] + (y - CENTER[1]) * LIGHT[1]) / np.maximum(dist(CENTER), 1e-3)
    facing = np.clip((facing + 1) / 2, 0, 1)
    paint = lambda img, amount, c: img + amount[..., None] * color(c)

    far = np.maximum(out_edge, 0)
    back = np.ones((n, n, 3)) * color("#07031C")
    back = paint(back, np.exp(-far / 10) * facing ** 2.2, "#6A12F5")
    back = paint(back, np.exp(-far / 3.4) * facing ** 2.4 * 1.5, "#FF38D0")

    source = inner + LIGHT * (INNER + 12)
    reach = np.maximum(dist(source) - 12, 0)
    axis = np.arctan2(-LIGHT[1], -LIGHT[0])
    deg = np.degrees((np.arctan2(y - source[1], x - source[0]) - axis + np.pi) % (2 * np.pi) - np.pi)
    rays = sum(k * (1 - smooth(w - e, w + e, np.abs(deg - c))) for c, w, e, k in BEAMS)
    rays = rays * (0.75 + 0.25 * streaks(deg))
    hole = np.ones((n, n, 3)) * color("#050218")
    hole = paint(hole, (rays * 0.95 + 0.05) * np.exp(-reach / 8.5) * 3.8, "#4B32FF")
    hole = paint(hole, np.exp(np.minimum(in_edge, 0) / 3) * facing ** 2.2 * 1.7, "#B07CFF")

    m = (facing ** 1.7)[..., None]
    hot, mid, edge = color("#FFFFFF"), color("#F2B8FF"), color("#5B2BFF")
    tint = np.where(m > 0.45, mid + (hot - mid) * np.clip((m - 0.45) / 0.4, 0, 1), edge + (mid - edge) * np.clip(m / 0.45, 0, 1))
    arc = color("#07031C") + tint * 2.8 * m
    soft = 0.12
    is_hole = (1 - smooth(-soft, soft, in_edge))[..., None]
    front = arc * (1 - is_hole) + hole * is_hole
    alpha = 1 - smooth(-soft, soft, out_edge)
    return develop(back), np.dstack([develop(front), alpha])


def image(a):
    return Image.fromarray((a * 255 + 0.5).astype("uint8"))


def main():
    back, front = map(image, layers())
    for name, k in (("mdpi", 1), ("hdpi", 1.5), ("xhdpi", 2), ("xxhdpi", 3), ("xxxhdpi", 4)):
        folder = RES / f"mipmap-{name}"
        folder.mkdir(exist_ok=True)
        side = int(108 * k)
        back.resize((side, side), Image.LANCZOS).save(folder / "ic_background.webp", quality=95, method=6)
        front.resize((side, side), Image.LANCZOS).save(folder / "ic_foreground.webp", quality=95, method=6)
    full = back.convert("RGBA")
    full.alpha_composite(front)
    a, b = 18 * SCALE, 90 * SCALE
    full = full.crop((a, a, b, b))
    # iOS redondea las esquinas por su cuenta y no admite transparencia.
    full.convert("RGB").resize((1024, 1024), Image.LANCZOS).save(ROOT / "ios/Contraluz/Assets.xcassets/AppIcon.appiconset/icon.png", optimize=True)
    mask = Image.new("L", full.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, full.width - 1, full.height - 1), int(full.width * 0.27), fill=255)
    full.putalpha(mask)
    full.resize((512, 512), Image.LANCZOS).save(ROOT / "docs/icon.png", optimize=True)


if __name__ == "__main__":
    main()
