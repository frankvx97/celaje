#!/usr/bin/env python3
"""Traduce los shaders de Android a Metal, para la app de iOS.

Hay que correrlo cada vez que cambia algo en app/src/main/assets/shaders, y versionar el resultado:

    python3 tools/metal_shaders.py            # necesita glslang y spirv-cross (apt o brew)
    python3 tools/metal_shaders.py --check    # solo comprueba que estén al día; no necesita nada
"""
import hashlib
import pathlib
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/assets/shaders"
OUT = ROOT / "ios/shaders"
HEAD = "#version 310 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\nprecision highp sampler2DArray;\n"


def sources():
    """Nombre y texto GLSL de cada shader, armado igual que en render/Gl.kt."""
    vert = (SRC / "quad.vert").read_text().split("\n", 1)[1].replace("gl_VertexID", "gl_VertexIndex")
    # GLSL ES 3.1 exige numerar lo que pasa de un shader a otro.
    yield "quad", "vert", HEAD + vert.replace("out highp vec2 vOut", "layout(location = 0) out highp vec2 vOut")
    common = (SRC / "common.glsl").read_text()
    for f in sorted(SRC.glob("*.frag")):
        yield f.stem, "frag", HEAD + common + f.read_text()


def mark(text):
    return "// Generado por tools/metal_shaders.py. No editar. Origen: " + hashlib.sha256(text.encode()).hexdigest()


def translate(name, stage, text):
    with tempfile.TemporaryDirectory() as d:
        src = pathlib.Path(d, f"{name}.{stage}")
        src.write_text(text)
        spv = pathlib.Path(d, "out.spv")
        # -R junta los uniforms en un solo bloque: Metal admite 31 búferes como máximo.
        subprocess.run(["glslang", "-V", "-R", "--auto-map-locations", "--auto-map-bindings", "-o", spv, src], check=True, stdout=subprocess.DEVNULL)
        cmd = ["spirv-cross", "--msl", "--msl-ios", "--msl-version", "20100", "--rename-entry-point", "main", f"{name}_main", stage]
        # En Metal la fila 0 es la de arriba: así cada textura queda igual que en OpenGL.
        if stage == "vert":
            cmd.append("--flip-vert-y")
        return subprocess.run(cmd + [str(spv)], check=True, capture_output=True, text=True).stdout


def main():
    old = []
    OUT.mkdir(parents=True, exist_ok=True)
    for name, stage, text in sources():
        f = OUT / f"{name}.metal"
        if "--check" in sys.argv:
            if not f.exists() or f.read_text().split("\n", 1)[0] != mark(text):
                old.append(name)
        else:
            f.write_text(mark(text) + "\n" + translate(name, stage, text))
            print(f"{f.relative_to(ROOT)}: listo")
    if old:
        sys.exit(f"Shaders de Metal sin actualizar: {', '.join(old)}. Corre python3 tools/metal_shaders.py y sube el resultado.")


if __name__ == "__main__":
    main()
