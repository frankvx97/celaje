#!/usr/bin/env python3
"""Descarga los modelos de IA y guarda sus pesos en media precisión (fp16).

El grafo sigue operando en fp32: cada peso se guarda en fp16 y se convierte
al cargar, así el archivo ocupa la mitad sin perder compatibilidad.

Uso:  pip install onnx numpy && python3 tools/prepare_models.py
Los resultados quedan en app/src/main/assets/models (no se versionan en git).
"""
import hashlib
import pathlib
import sys
import urllib.request

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/main/assets/models"
CACHE = ROOT / ".models-cache"

MODELS = {
    # Segmentación de sujeto: IS-Net (DIS), licencia Apache-2.0
    "subject.onnx": (
        "https://github.com/danielgatis/rembg/releases/download/v0.0.0/isnet-general-use.onnx",
        "60920e99c45464f2ba57bee2ad08c919a52bbf852739e96947fbb4358c0d964a",
    ),
    # Profundidad: MiDaS v2.1 small, licencia MIT
    "depth.onnx": (
        "https://github.com/isl-org/MiDaS/releases/download/v2_1/model-small.onnx",
        "2d8c6cb8f415229daf1eb041024208e2608c9f98e17c81cc7c6ecb449c56fd58",
    ),
    # Contorno de un objeto a partir de puntos o cajas: MobileSAM, licencia Apache-2.0 (conversión a ONNX: MIT)
    "trace-encoder.onnx": (
        "https://huggingface.co/Acly/MobileSAM/resolve/0d3b403339b4674a82493d5e97964dd78089ddc8/mobile_sam_image_encoder.onnx",
        "580f5fb648ea1062c0aabc26217aed56921985f03f0cbbd852bba81d760cc749",
    ),
    "trace-decoder.onnx": (
        "https://huggingface.co/Acly/MobileSAM/resolve/0d3b403339b4674a82493d5e97964dd78089ddc8/sam_mask_decoder_multi.onnx",
        "8976b90a87ba50a6a72217a5ff994f7d25ce16f2229fcc1ed259e1294c622ffe",
    ),
}


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def halve(model):
    graph = model.graph
    casts = []
    for init in graph.initializer:
        if init.data_type != TensorProto.FLOAT:
            continue
        data = numpy_helper.to_array(init)
        if data.size < 256 or np.abs(data).max() > 65000:
            continue
        name = init.name
        init.CopyFrom(numpy_helper.from_array(data.astype(np.float16), name + "_fp16"))
        casts.append(helper.make_node("Cast", [name + "_fp16"], [name], to=TensorProto.FLOAT))
    # Los pesos convertidos dejan de ser entradas del grafo.
    names = {c.output[0] for c in casts}
    inputs = [i for i in graph.input if i.name not in names]
    del graph.input[:]
    graph.input.extend(inputs)
    nodes = casts + list(graph.node)
    del graph.node[:]
    graph.node.extend(nodes)
    return model


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    CACHE.mkdir(exist_ok=True)
    for name, (url, digest) in MODELS.items():
        source = CACHE / name
        if not source.exists() or sha256(source) != digest:
            print(f"Descargando {name}…")
            urllib.request.urlretrieve(url, source)
        if sha256(source) != digest:
            sys.exit(f"{name}: la suma SHA-256 no coincide")
        model = halve(onnx.load(str(source)))
        onnx.save(model, str(OUT / name))
        print(f"{name}: {(OUT / name).stat().st_size / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
