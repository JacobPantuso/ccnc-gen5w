#!/usr/bin/env python3
"""
Rewrites the model so no tensor keeps its bytes in a short raw_data string, for the car (run by tts/fetch-tts.sh):

    align.py <in.onnx> <out.onnx>

On 32-bit Android, onnxruntime's protobuf keeps a raw_data of 10 bytes or fewer inside the string object itself, at an
odd address. Code that reads a scalar straight from there (a float or int64 load) is an unaligned access, and the head
unit's kernel answers those with SIGBUS instead of fixing them up (/proc/cpu/alignment: signal), which crashed the voice
on the car. Small tensors are moved to the typed fields (float_data, int64_data, ...), which are aligned arrays. The
values, and so the sound, stay exactly the same.
"""
import sys

import numpy as np
import onnx
from onnx import TensorProto, numpy_helper

SMALL = 64   # bytes: well above the short-string limit, to be safe

FIELD = {
    TensorProto.FLOAT: "float_data", TensorProto.DOUBLE: "double_data", TensorProto.INT64: "int64_data",
    TensorProto.UINT32: "uint64_data", TensorProto.UINT64: "uint64_data",
    TensorProto.INT32: "int32_data", TensorProto.INT16: "int32_data", TensorProto.UINT16: "int32_data",
    TensorProto.INT8: "int32_data", TensorProto.UINT8: "int32_data", TensorProto.BOOL: "int32_data",
    TensorProto.FLOAT16: "int32_data", TensorProto.BFLOAT16: "int32_data",
}


def fix(t):
    if not t.raw_data or len(t.raw_data) > SMALL or t.data_type not in FIELD:
        return 0
    a = numpy_helper.to_array(t).reshape(-1)
    if t.data_type in (TensorProto.FLOAT16, TensorProto.BFLOAT16):
        a = a.view(np.uint16)   # stored as their 16 bits
    field = FIELD[t.data_type]
    if field == "int32_data":
        a = a.astype(np.int32)   # bool, 8- and 16-bit values
    t.ClearField("raw_data")
    getattr(t, field).extend(a.tolist())
    return 1


def left(g):
    """Small raw_data tensors still in the graph (should be none)."""
    n = sum(1 for t in g.initializer if t.raw_data and len(t.raw_data) <= SMALL)
    for node in g.node:
        for a in node.attribute:
            n += sum(1 for t in list(a.tensors) + ([a.t] if a.type == onnx.AttributeProto.TENSOR else [])
                     if t.raw_data and len(t.raw_data) <= SMALL)
            if a.type == onnx.AttributeProto.GRAPH:
                n += left(a.g)
            for sg in a.graphs:
                n += left(sg)
    return n


def walk(g):
    n = sum(fix(t) for t in g.initializer)
    for node in g.node:
        for a in node.attribute:
            if a.type == onnx.AttributeProto.TENSOR:
                n += fix(a.t)
            for t in a.tensors:
                n += fix(t)
            if a.type == onnx.AttributeProto.GRAPH:
                n += walk(a.g)
            for sg in a.graphs:
                n += walk(sg)
    return n


def main(src, out):
    m = onnx.load(src)
    n = walk(m.graph)
    if left(m.graph) or len(m.graph.sparse_initializer) or len(m.functions):
        sys.exit("align: tensors this script can't move are left (new data type, sparse or functions): check the model")
    onnx.save(m, out)
    print("align: %d small tensors moved to typed fields" % n)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
