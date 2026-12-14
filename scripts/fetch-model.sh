#!/usr/bin/env bash
# Downloads one offline speech model and writes its four files, under the fixed names the app
# expects, into an output folder.
#
#   scripts/fetch-model.sh <model> <out-dir>
#
# Models:
#   nemotron-en-0.6b-160ms  NVIDIA Nemotron Speech Streaming 0.6B, int8, 160 ms chunks.
#                           Best accuracy; ~640 MB.
#   zipformer-en-fp32       Streaming Zipformer EN 2023-06-26, full precision. Lighter and faster,
#                           trained on audiobooks only, so less accurate on natural speech; ~290 MB.
#
# The cloud build publishes each model once as a "model-<model>" release; the app downloads it from
# there on first run, so app updates don't carry the model.
set -euo pipefail

MODEL="${1:?model name}"
OUT="${2:?output folder}"
BASE="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models"

case "$MODEL" in
  nemotron-en-0.6b-160ms)
    PKG="sherpa-onnx-nemotron-speech-streaming-en-0.6b-160ms-int8-2026-04-25"
    ENC="encoder.int8.onnx"; DEC="decoder.int8.onnx"; JOI="joiner.int8.onnx"
    MODEL_TYPE=""
    LABEL="Nemotron 0.6B"
    ;;
  zipformer-en-fp32)
    PKG="sherpa-onnx-streaming-zipformer-en-2023-06-26"
    ENC="encoder-epoch-99-avg-1-chunk-16-left-128.onnx"
    DEC="decoder-epoch-99-avg-1-chunk-16-left-128.onnx"
    JOI="joiner-epoch-99-avg-1-chunk-16-left-128.onnx"
    MODEL_TYPE="zipformer2"
    LABEL="Zipformer"
    ;;
  *)
    echo "Unknown model '$MODEL'. Use nemotron-en-0.6b-160ms or zipformer-en-fp32." >&2
    exit 1
    ;;
esac

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
echo "Downloading $PKG…"
curl -fL --retry 3 "$BASE/$PKG.tar.bz2" | tar -xj -C "$TMP"

rm -rf "$OUT"
mkdir -p "$OUT"
cp "$TMP/$PKG/$ENC" "$OUT/encoder.onnx"
cp "$TMP/$PKG/$DEC" "$OUT/decoder.onnx"
cp "$TMP/$PKG/$JOI" "$OUT/joiner.onnx"
cp "$TMP/$PKG/tokens.txt" "$OUT/tokens.txt"
cat > "$OUT/model.properties" <<EOF
label=$LABEL
modelType=$MODEL_TYPE
package=$PKG
EOF
echo "$MODEL" > "$OUT/.model"
echo "Model $MODEL ready in $OUT ($(du -sh "$OUT" | cut -f1))."
