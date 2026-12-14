#!/usr/bin/env bash
# Downloads the sherpa-onnx Android library into app/libs. The cloud build runs this for you; run it
# yourself before building in Android Studio.
#
#   scripts/fetch-deps.sh
#
# The app downloads its speech model on first run. For an offline test build with the model inside
# the APK (about 700 MB), set BUNDLE_MODEL:
#
#   BUNDLE_MODEL=nemotron-en-0.6b-160ms scripts/fetch-deps.sh
set -euo pipefail

SHERPA_VERSION="${SHERPA_VERSION:-2.0.4}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LIBS="$ROOT/app/libs"
ASSETS="$ROOT/app/src/main/assets/model"

# sherpa-onnx AAR, pinned. (Not "the first .aar in the release": that's the RKNN build for
# Rockchip boards, which won't run on a Galaxy Tab.)
mkdir -p "$LIBS"
if [ "$(cat "$LIBS/.sherpa-version" 2>/dev/null || true)" != "$SHERPA_VERSION" ]; then
  echo "Downloading sherpa-onnx $SHERPA_VERSION AAR…"
  curl -fL --retry 3 \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$SHERPA_VERSION/sherpa-onnx-$SHERPA_VERSION.aar" \
    -o "$LIBS/sherpa-onnx.aar"
  echo "$SHERPA_VERSION" > "$LIBS/.sherpa-version"
else
  echo "sherpa-onnx $SHERPA_VERSION AAR already present."
fi

if [ -n "${BUNDLE_MODEL:-}" ]; then
  if [ "$(cat "$ASSETS/.model" 2>/dev/null || true)" = "$BUNDLE_MODEL" ]; then
    echo "Model $BUNDLE_MODEL already bundled."
  else
    bash "$ROOT/scripts/fetch-model.sh" "$BUNDLE_MODEL" "$ASSETS"
  fi
elif [ -d "$ASSETS" ]; then
  echo "Note: app/src/main/assets/model exists, so this build bundles that model. Delete it for a small APK."
fi
