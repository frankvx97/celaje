#!/usr/bin/env python3
"""Compara lo que revela el motor en Android con lo que revela en iOS.

    python3 tools/parity.py shots/motor shots-ios/motor

Las dos carpetas salen de RenderChecks. Falla si falta una imagen en alguna, o si dos se distinguen a simple vista.
Los modelos de IA no dan exactamente lo mismo en cada procesador, así que sus mapas y lo que depende de ellos tienen
un margen mayor. El emulador x86 de GitHub no aplica el mezclador de color (con una GPU real o en un Mac sí): para
compararlo, las capturas de Android tienen que salir de otro equipo. Requiere numpy y pillow.
"""
import pathlib
import sys

import numpy as np
from PIL import Image

# Diferencia media admitida por canal, sobre 255.
LIMIT, LIMIT_AI = 1.0, 2.5
AI = ("mapa_", "render_blur", "render_huge", "ajuste_near", "ajuste_far")


def main(a, b):
    names = [{p.name for p in pathlib.Path(d).glob("*.png")} for d in (a, b)]
    bad = sorted(names[0] ^ names[1])
    for n in bad:
        print(f"FALTA {n} en {b if n in names[0] else a}")
    rows = []
    for n in sorted(names[0] & names[1]):
        x, y = (np.asarray(Image.open(pathlib.Path(d, n)).convert("RGB"), np.float32) for d in (a, b))
        if x.shape != y.shape:
            print(f"TAMAÑO {n}: {x.shape} y {y.shape}")
            bad.append(n)
            continue
        d = np.abs(x - y)
        rows.append((d.mean(), np.percentile(d, 99.9), n))
        if d.mean() > (LIMIT_AI if n.startswith(AI) else LIMIT):
            bad.append(n)
    rows.sort(reverse=True)
    print(f"{len(rows)} imágenes comparadas. Diferencia media: {np.mean([r[0] for r in rows]):.3f} de 255. Las mayores:")
    for mean, peak, n in rows[:15]:
        print(f"  {mean:6.3f} media, {peak:5.1f} en el 0,1 % más distinto  {n}")
    if not rows or bad:
        sys.exit("No coinciden: " + ", ".join(bad) if bad else "No hay imágenes")


if __name__ == "__main__":
    main(*sys.argv[1:])
