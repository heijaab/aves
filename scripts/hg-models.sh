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
exit "$fail"
