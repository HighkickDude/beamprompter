#!/usr/bin/env bash
# Downloads one offline speech model and writes its four files, under the fixed names the app
# expects (encoder.onnx, decoder.onnx, joiner.onnx, tokens.txt), into an output folder.
#
#   scripts/fetch-model.sh <model-id> <out-dir>
#   scripts/fetch-model.sh --list
#
# The models are listed in app/src/main/assets/models.json, which the app reads too. The cloud
# build publishes each one once as a "model-<id>" release; the app downloads it from there.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CATALOG="$ROOT/app/src/main/assets/models.json"
BASE="https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models"
export PYTHONIOENCODING=utf-8
PY="${PYTHON:-$(command -v python3 || command -v python)}"

if [ "${1:-}" = "--list" ]; then
  "$PY" -c 'import json,sys; print(json.dumps([m["id"] for m in json.load(open(sys.argv[1], encoding="utf-8"))["models"]]))' "$CATALOG"
  exit 0
fi

MODEL="${1:?model id (see --list)}"
OUT="${2:?output folder}"

# Prints: package, then "dest src" lines for the four files, then label and model type.
SPEC="$("$PY" - "$CATALOG" "$MODEL" <<'EOF'
import json, sys
models = {m["id"]: m for m in json.load(open(sys.argv[1], encoding="utf-8"))["models"]}
m = models.get(sys.argv[2])
if m is None:
    sys.exit("Unknown model '%s'. Known: %s" % (sys.argv[2], ", ".join(models)))
print(m["package"])
for dest, src in m["files"].items():
    print(dest, src)
print("label=" + m["label"])
print("modelType=" + m["modelType"])
EOF
)"
PKG="$(echo "$SPEC" | sed -n 1p)"

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
echo "Downloading $PKG…"
curl -fL --retry 3 "$BASE/$PKG.tar.bz2" | tar -xj -C "$TMP"

rm -rf "$OUT"
mkdir -p "$OUT"
echo "$SPEC" | sed -n 2,5p | while read -r dest src; do
  cp "$TMP/$PKG/$src" "$OUT/$dest"
done
{
  echo "$SPEC" | sed -n 6,7p
  echo "package=$PKG"
} > "$OUT/model.properties"
echo "$MODEL" > "$OUT/.model"
echo "Model $MODEL ready in $OUT ($(du -sh "$OUT" | cut -f1))."
