#!/usr/bin/env bash
# Downloads the sherpa-onnx Android AAR (offline text-to-speech, Apache-2.0) into android/app/libs/.
# It is not committed because of its size (~42 MB, all ABIs; only arm64-v8a ends up in the APK).
set -euo pipefail
VER=1.13.8   # 1.x still bundles espeak-ng (the Piper phonemizer); 2.x removed it
DIR="$(cd "$(dirname "$0")/.." && pwd)/android/app/libs"
mkdir -p "$DIR"
OUT="$DIR/sherpa-onnx-$VER.aar"
[ -f "$OUT" ] && { echo "already present: $OUT"; exit 0; }
curl -fL -o "$OUT" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$VER/sherpa-onnx-static-link-onnxruntime-$VER.aar"
echo "saved $OUT"
