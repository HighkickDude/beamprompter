#!/usr/bin/env bash
# Downloads the sherpa-onnx Android library and the offline speech model into the project.
# The cloud build runs this for you; run it yourself before building in Android Studio.
#
#   scripts/fetch-deps.sh [model]
#
# Models:
#   nemotron-en-0.6b-160ms  (default) NVIDIA Nemotron Speech Streaming 0.6B, int8, 160 ms chunks.
#                           Best accuracy; ~650 MB.
#   zipformer-en-fp32       Streaming Zipformer EN 2023-06-26, full precision. Lighter and faster,
#                           trained on audiobooks only, so less accurate on natural speech; ~290 MB.
set -euo pipefail

MODEL="${1:-nemotron-en-0.6b-160ms}"
SHERPA_VERSION="${SHERPA_VERSION:-2.0.4}"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LIBS="$ROOT/app/libs"
ASSETS="$ROOT/app/src/main/assets/model"
BASE="https://github.com/k2-fsa/sherpa-onnx/releases/download"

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
    LABEL="Zipformer FP32"
    ;;
  *)
    echo "Unknown model '$MODEL'. Use nemotron-en-0.6b-160ms or zipformer-en-fp32." >&2
    exit 1
    ;;
esac

# 1. sherpa-onnx AAR, pinned. (Not "the first .aar in the release": that's the RKNN build for
#    Rockchip boards, which won't run on a Galaxy Tab.)
mkdir -p "$LIBS"
if [ "$(cat "$LIBS/.sherpa-version" 2>/dev/null || true)" != "$SHERPA_VERSION" ]; then
  echo "Downloading sherpa-onnx $SHERPA_VERSION AAR…"
  curl -fL --retry 3 "$BASE/v$SHERPA_VERSION/sherpa-onnx-$SHERPA_VERSION.aar" -o "$LIBS/sherpa-onnx.aar"
  echo "$SHERPA_VERSION" > "$LIBS/.sherpa-version"
else
  echo "sherpa-onnx $SHERPA_VERSION AAR already present."
fi

# 2. Speech model, renamed to fixed names the app loads.
if [ "$(cat "$ASSETS/.model" 2>/dev/null || true)" = "$MODEL" ]; then
  echo "Model $MODEL already present."
  exit 0
fi

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
echo "Downloading $PKG…"
curl -fL --retry 3 "$BASE/asr-models/$PKG.tar.bz2" | tar -xj -C "$TMP"

rm -rf "$ASSETS"
mkdir -p "$ASSETS"
cp "$TMP/$PKG/$ENC" "$ASSETS/encoder.onnx"
cp "$TMP/$PKG/$DEC" "$ASSETS/decoder.onnx"
cp "$TMP/$PKG/$JOI" "$ASSETS/joiner.onnx"
cp "$TMP/$PKG/tokens.txt" "$ASSETS/tokens.txt"
cat > "$ASSETS/model.properties" <<EOF
label=$LABEL
modelType=$MODEL_TYPE
package=$PKG
EOF
echo "$MODEL" > "$ASSETS/.model"
echo "Model ready in app/src/main/assets/model ($(du -sh "$ASSETS" | cut -f1))."
