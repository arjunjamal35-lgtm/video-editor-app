#!/usr/bin/env bash
# Builds and signs Video-Editor.apk with the tools of the Android SDK alone (no Gradle, nothing to download).
#   REPO=owner/name KEY=key.p12 KEY_PASS=... bash build.sh OUT_FOLDER
# On GitHub the SDK is already on the machine. JAR and TOOLS can point elsewhere.
set -euo pipefail
OUT="$(mkdir -p "$1" && cd "$1" && pwd)" # before the cd below: the folder is meant from where the script is called
cd "$(dirname "$0")"
: "${REPO:?}" "${KEY:?}" "${KEY_PASS:?}"
case "$REPO" in *[!A-Za-z0-9._/-]*|*/*/*|/*|*/) echo "bad repo name"; exit 1;; */*) ;; *) echo "bad repo name"; exit 1;; esac
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
# the newest finished platform (android-35, 36, 36.1 ...; no betas, no extension levels)
if [ -z "${JAR:-}" ]; then JAR="$(ls -d "$SDK"/platforms/android-* | grep -E '/android-[0-9]+(\.[0-9]+)?$' | sort -V | tail -1)/android.jar"; fi
if [ -z "${TOOLS:-}" ]; then TOOLS="$(ls -d "$SDK"/build-tools/* | grep -E '/[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -1)"; fi
echo "platform: $JAR"; echo "tools: $TOOLS"
BUILD="$(sed -n 's/.*"build": *\([0-9][0-9]*\).*/\1/p' app.json)"
VERSION="$(sed -n 's/.*"version": *"\([0-9.]*\)".*/\1/p' app.json)"
[ -n "$BUILD" ] && [ -n "$VERSION" ] || { echo "app.json has no build or version"; exit 1; }

T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mkdir -p "$T/gen/com/barzan/videoeditor" "$T/classes" "$T/dex"
printf 'package com.barzan.videoeditor;\n/** the repository that built this APK: its releases are where the app looks for updates */\nfinal class Repo { static final String NAME = "%s"; }\n' "$REPO" > "$T/gen/com/barzan/videoeditor/Repo.java"

"$TOOLS/aapt2" compile --dir res -o "$T/res.zip"
"$TOOLS/aapt2" link -o "$T/base.apk" -I "$JAR" --manifest AndroidManifest.xml --java "$T/gen" -A assets \
  --version-code "$BUILD" --version-name "$VERSION" --min-sdk-version 26 --target-sdk-version 34 "$T/res.zip"
javac -nowarn -Xlint:-options -encoding UTF-8 -source 8 -target 8 -bootclasspath "$JAR" -classpath "$JAR" -d "$T/classes" $(find java "$T/gen" -name '*.java')
if [ -x "$TOOLS/d8" ]; then
  "$TOOLS/d8" --release --min-api 26 --lib "$JAR" --output "$T/dex" $(find "$T/classes" -name '*.class')
else # only for a check on a machine without the SDK
  "$TOOLS/dx" --dex --min-sdk-version=28 --output="$T/dex/classes.dex" "$T/classes"
fi
(cd "$T/dex" && zip -q -X "$T/base.apk" classes*.dex)
"$TOOLS/zipalign" -f -p 4 "$T/base.apk" "$T/aligned.apk"
"$TOOLS/apksigner" sign --ks "$KEY" --ks-type PKCS12 --ks-key-alias ve --ks-pass env:KEY_PASS --key-pass env:KEY_PASS \
  --min-sdk-version 26 --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true --out "$OUT/Video-Editor.apk" "$T/aligned.apk"
"$TOOLS/apksigner" verify --min-sdk-version 26 --print-certs "$OUT/Video-Editor.apk" | sed -n 's/.*certificate SHA-256 digest: *//p' | head -1 > "$OUT/key.txt"
[ -s "$OUT/key.txt" ]
rm -f "$OUT"/*.idsig
# what installed apps read to know that a newer one is there
python3 -I - app.json "$OUT" <<'PY'
import hashlib, json, os, sys
a = json.load(open(sys.argv[1], encoding='utf8')); f = os.path.join(sys.argv[2], 'Video-Editor.apk'); b = open(f, 'rb').read()
a.update(size=len(b), sha256=hashlib.sha256(b).hexdigest())
json.dump(a, open(os.path.join(sys.argv[2], 'app.json'), 'w', encoding='utf8'), ensure_ascii=False)
PY
echo "Video-Editor.apk: build $BUILD, version $VERSION, $(wc -c < "$OUT/Video-Editor.apk") bytes, key $(cat "$OUT/key.txt")"
