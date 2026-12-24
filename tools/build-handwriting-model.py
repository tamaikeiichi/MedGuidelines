"""Build app/src/main/assets/handwriting/digits.onnx from PP-OCRv5_mobile_rec.

pip install onnx pyyaml, then download inference.onnx and inference.yml from
https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_rec_onnx and run:
  python build-handwriting-model.py <folder with both files> <output.onnx>
"""
import sys

import onnx
import yaml
from onnx import numpy_helper

source, target = sys.argv[1], sys.argv[2]
model = onnx.load(f"{source}/inference.onnx")
config = yaml.safe_load(open(f"{source}/inference.yml", encoding="utf-8"))
characters = [""] + config["PostProcess"]["character_dict"] + [" "]
keep = [0] + [characters.index(c) for c in "0123456789."]

graph = model.graph
for node in graph.node:
    if node.op_type == "Constant" and node.output[0] in ("linear_8.w_0", "linear_8.b_0"):
        tensor = node.attribute[0].t
        tensor.CopyFrom(numpy_helper.from_array(numpy_helper.to_array(tensor)[..., keep].copy()))

softmax = graph.node[-1]
assert softmax.op_type == "Softmax"
graph.output[0].name = softmax.input[0]
last = graph.output[0].type.tensor_type.shape.dim[-1]
last.Clear()
last.dim_value = len(keep)
graph.node.remove(softmax)
model.producer_name = "PP-OCRv5_mobile_rec, output layer reduced to digits"
onnx.checker.check_model(model)
onnx.save(model, target)
