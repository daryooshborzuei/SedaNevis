#!/bin/sh
# Downloads the four model files from the official TinyASR repository (a fixed commit) and checks them.
set -e
cd "$(dirname "$0")/../models"
for f in fa.tzf.gz en-ru-uk.tzf.gz silero_vad.onnx.gz tinylid.bin.gz; do
  curl -fL --retry 3 -o "$f" "https://raw.githubusercontent.com/dkaraush/tinyasr/82df8aaa266baacd80f54f80459028dd24e55b31/models/$f"
done
sha256sum -c SHA256SUMS
