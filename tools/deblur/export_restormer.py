"""Exporte le graphe seul. Les données externes pointent dans le fichier original vérifié."""
import hashlib
import struct
import zipfile

import numpy as np
import onnx
import onnxruntime as ort
import torch
from onnx.external_data_helper import set_external_data

from compare import CACHE, load_network, prepare


def export():
    prepare()
    weights = CACHE / "restormer.pth"
    offsets = {}
    with zipfile.ZipFile(weights) as archive, weights.open("rb") as stream:
        for info in archive.infolist():
            if not info.filename.startswith("archive/data/"):
                continue
            assert info.compress_type == zipfile.ZIP_STORED
            stream.seek(info.header_offset + 26)
            name, extra = struct.unpack("<HH", stream.read(4))
            offsets[hashlib.sha256(archive.read(info)).digest()] = info.header_offset + 30 + name + extra

    model = load_network("restormer_arch", "Restormer", "restormer.pth", "cpu")
    x = torch.rand(1, 3, 128, 128)
    graph = CACHE / "restormer.onnx"
    torch.onnx.export(model, x, graph, opset_version=17, input_names=["input"], output_names=["output"])
    proto = onnx.load(graph)
    for tensor in proto.graph.initializer:
        raw = tensor.raw_data
        offset = offsets[hashlib.sha256(raw).digest()]
        set_external_data(tensor, weights.name, offset=offset, length=len(raw))
        tensor.ClearField("raw_data")
    graph.write_bytes(proto.SerializeToString())
    onnx.checker.check_model(str(graph))
    options = ort.SessionOptions()
    options.enable_cpu_mem_arena = False
    options.intra_op_num_threads = 4
    session = ort.InferenceSession(str(graph), options, providers=["CPUExecutionProvider"])
    actual = session.run(None, {"input": x.numpy()})[0]
    with torch.inference_mode():
        np.testing.assert_allclose(actual, model(x).numpy(), atol=1e-4)
    print(graph)


if __name__ == "__main__":
    export()
