#!/usr/bin/env bash
set -eu
mkdir -p android/app/src/main/assets/hg
cd android/app/src/main/assets/hg
clip=https://huggingface.co/Xenova/clip-vit-base-patch32/resolve/main
fetch(){
  if curl --retry 2 --connect-timeout 20 -fsSL "$2" -o "$1"; then
    echo "MODEL $(sha256sum "$1") $(stat -c%s "$1")"
  else
    echo "MODEL failed $1"
    return 1
  fi
}
fail=0
fetch vision.onnx "$clip/onnx/vision_model_quantized.onnx" || fail=1
fetch text.onnx "$clip/onnx/text_model_quantized.onnx" || fail=1
fetch tokenizer.json "$clip/tokenizer.json" || fail=1
fetch face.onnx https://media.githubusercontent.com/media/opencv/opencv_zoo/main/models/face_recognition_sface/face_recognition_sface_2021dec.onnx || fail=1
fetch mask.onnx https://github.com/danielgatis/rembg/releases/download/v0.0.0/u2netp.onnx || fail=1
fetch detail.onnx https://media.githubusercontent.com/media/onnx/models/main/validated/vision/super_resolution/sub_pixel_cnn_2016/model/super-resolution-10.onnx || fail=1
if [ "$fail" -ne 0 ]; then exit 1; fi
sha256sum -c <<'HASHES'
583fd1110a514667812fee7d684952aaf82a99b959760c8d7dca7e0ab9839299  vision.onnx
73baab855d406190da9faa498cfedf65f15cf309f4cc7385b7b032e6d08e5c3a  text.onnx
f7f3b7af117d467b58374797691a6438d3e6b9e9cef800dfd5dced7f697a90cd  tokenizer.json
0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79  face.onnx
309c8469258dda742793dce0ebea8e6dd393174f89934733ecc8b14c76f4ddd8  mask.onnx
85f36ff88cc504a24af5e0602148bc56a8aa09a58eca8c0da2756f3e8186035e  detail.onnx
HASHES
