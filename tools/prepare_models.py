#!/usr/bin/env python3
"""Descarga los modelos de IA y guarda sus pesos en 8 bits.

El grafo sigue operando en fp32: los pesos se convierten una sola vez, al
abrir el modelo, así el archivo ocupa la cuarta parte y corre igual de rápido.
Los pesos más sensibles, que ocupan poco, se guardan en 16 bits (fp16).

Uso:  pip install onnx numpy && python3 tools/prepare_models.py
      python3 tools/prepare_models.py --check   # sin instalar nada: falla si faltan o son de otra versión
Los resultados quedan en app/src/main/assets/models (no se versionan en git).
"""
import hashlib
import pathlib
import sys
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/main/assets/models"
CACHE = ROOT / ".models-cache"
# Con qué versión de este archivo se prepararon: si cambia un modelo, hay que repetirlo.
STAMP = CACHE / "listo"
VERSION = hashlib.sha256(pathlib.Path(__file__).read_bytes()).hexdigest()
if sys.argv[1:] == ["--check"]:
    sys.exit(0 if (OUT / "depth.onnx").exists() and STAMP.exists() and STAMP.read_text() == VERSION else 1)

import numpy as np
import onnx
from onnx import TensorProto, helper, numpy_helper

MODELS = {
    # Segmentación de sujeto: IS-Net (DIS), licencia Apache-2.0
    "subject.onnx": (
        "https://github.com/danielgatis/rembg/releases/download/v0.0.0/isnet-general-use.onnx",
        "60920e99c45464f2ba57bee2ad08c919a52bbf852739e96947fbb4358c0d964a",
    ),
    # Profundidad: Depth Anything V2 Small, licencia Apache-2.0
    "depth.onnx": (
        "https://huggingface.co/onnx-community/depth-anything-v2-small/resolve/4472b7362082ad9968fee890ca0f1e5aca36b93d/onnx/model.onnx",
        "afb6a5c28f3b6bf1618c6e43f02073ef9dfdc70e937502d51603e57b0a1df10c",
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


# Por debajo de este tamaño no compensa perder precisión.
SMALL = 40_000


def channel_axis(node, dims):
    """Eje de los canales de salida del peso de [node], o None si no lleva pesos."""
    if node.op_type == "Conv":
        return 0
    if node.op_type == "ConvTranspose":
        return 1
    if node.op_type == "MatMul":
        return dims - 1
    if node.op_type == "Gemm":
        return 0 if any(a.name == "transB" and a.i for a in node.attribute) else 1
    return None


def to_int8(data, axis):
    """Pesos en 8 bits con una escala por canal: la que deja menos error."""
    others = tuple(i for i in range(data.ndim) if i != axis)
    peak = np.abs(data).max(axis=others, keepdims=True)
    peak[peak == 0] = 1
    best_error, best_scale = None, None
    for part in (1, 0.9, 0.8, 0.7, 0.6, 0.5):
        scale = (peak * part / 127).astype(np.float32)
        error = ((np.clip(np.round(data / scale), -127, 127) * scale - data) ** 2).sum(axis=others, keepdims=True)
        if best_error is None:
            best_error, best_scale = error, scale
        else:
            better = error < best_error
            best_error = np.where(better, error, best_error)
            best_scale = np.where(better, scale, best_scale)
    return np.clip(np.round(data / best_scale), -127, 127).astype(np.int8), best_scale


def shrink(model):
    graph = model.graph
    # Las constantes grandes se tratan como un peso más.
    for node in [n for n in graph.node if n.op_type == "Constant" and n.attribute[0].name == "value"]:
        tensor = node.attribute[0].t
        if tensor.data_type == TensorProto.FLOAT and np.prod(tensor.dims) >= 256:
            graph.initializer.append(numpy_helper.from_array(numpy_helper.to_array(tensor), node.output[0]))
            graph.node.remove(node)

    users = {}
    for node in graph.node:
        for name in node.input:
            users.setdefault(name, []).append(node)
    unpack = []
    for init in list(graph.initializer):
        if init.data_type != TensorProto.FLOAT:
            continue
        data = numpy_helper.to_array(init)
        if data.size < 256 or np.abs(data).max() > 65000:
            continue
        name = init.name
        node = users[name][0]
        is_weight = len(users[name]) == 1 and data.ndim > 1 and len(node.input) > 1 and node.input[1] == name
        axis = channel_axis(node, data.ndim) if is_weight else None
        depthwise = data.ndim == 4 and data.shape[1] == 1
        if axis is None or depthwise or data.size < SMALL:
            init.CopyFrom(numpy_helper.from_array(data.astype(np.float16), name + "_fp16"))
            unpack.append(helper.make_node("Cast", [name + "_fp16"], [name], to=TensorProto.FLOAT))
        else:
            packed, scale = to_int8(data, axis)
            init.CopyFrom(numpy_helper.from_array(packed, name + "_int8"))
            graph.initializer.append(numpy_helper.from_array(scale, name + "_scale"))
            unpack.append(helper.make_node("Cast", [name + "_int8"], [name + "_steps"], to=TensorProto.FLOAT))
            unpack.append(helper.make_node("Mul", [name + "_steps", name + "_scale"], [name]))
    # Los pesos convertidos dejan de ser entradas del grafo.
    names = {n.output[0] for n in unpack}
    inputs = [i for i in graph.input if i.name not in names]
    del graph.input[:]
    graph.input.extend(inputs)
    nodes = unpack + list(graph.node)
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
        model = shrink(onnx.load(str(source)))
        onnx.save(model, str(OUT / name))
        print(f"{name}: {(OUT / name).stat().st_size / 1e6:.1f} MB")
    STAMP.write_text(VERSION)


if __name__ == "__main__":
    main()
