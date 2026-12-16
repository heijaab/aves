"""Exercise the packaged model interfaces without personal images."""
from pathlib import Path
import json
import numpy as np
import onnxruntime as ort

root = Path("android/app/src/main/assets/hg")
settings = ort.SessionOptions()
settings.log_severity_level = 3
settings.intra_op_num_threads = 2
vocab = json.loads((root / "tokenizer.json").read_text())["model"]["vocab"]
tokens = np.array([[49406, vocab["a</w>"], vocab["photo</w>"], 49407]], dtype=np.int64)
for name, size, output, channels in [
    ("text", 0, 512, 0), ("vision",224,512,3), ("face",112,128,3),
    ("mask",320,320**2,3), ("detail",224,672**2,1)
]:
    model = ort.InferenceSession(str(root / (name+".onnx")),settings,providers=["CPUExecutionProvider"])
    data = tokens if not size else np.random.default_rng(42).random((1,channels,size,size),dtype=np.float32)
    out = model.run(None, {model.get_inputs()[0].name:data})[0]
    assert out.size == output and np.isfinite(out).all(),name
    print("Inference passed:",name,out.shape)
    del model
