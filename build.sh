#!/data/data/com.termux/files/usr/bin/bash
# Builds a signed release APK on-device with aapt2 + javac + d8 + apksigner.
# Output: build/mh-agent-release.apk
set -euo pipefail
cd "$(dirname "$0")"

SDK_JAR=${SDK_JAR:-$HOME/android-sdk/android-36/android.jar}
KEYSTORE=${KEYSTORE:-$HOME/.mh-agent-keys/release.jks}
PACKAGE=com.mh.agent
INFO=app/src/main/java/com/mh/agent/BuildInfo.java
VERSION_NAME=$(sed -n 's/.*VERSION = "\(.*\)";/\1/p' "$INFO")
VERSION_CODE=$(sed -n 's/.*VERSION_CODE = \([0-9]*\);/\1/p' "$INFO")
SRC=app/src/main
OUT=build

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

# proot and the other native libraries are built from source if not already present
[[ -f $SRC/jniLibs/arm64-v8a/libproot.so ]] || native/build.sh

echo "1/6 Compiling resources"
aapt2 compile --dir "$SRC/res" -o "$OUT/res.zip"

echo "2/6 Linking resources and manifest"
sed "s|<manifest |<manifest package=\"$PACKAGE\" |" "$SRC/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"
aapt2 link -I "$SDK_JAR" --manifest "$OUT/AndroidManifest.xml" \
  --min-sdk-version 30 --target-sdk-version 36 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  -A "$SRC/assets" --java "$OUT/gen" -o "$OUT/base.apk" "$OUT/res.zip"

echo "3/6 Compiling Java"
javac --release 8 -classpath "$SDK_JAR" -Xlint:-options -encoding UTF-8 \
  -d "$OUT/classes" $(find "$SRC/java" "$OUT/gen" -name '*.java')

echo "4/6 Dexing"
d8 --release --min-api 30 --lib "$SDK_JAR" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

echo "5/6 Packaging and aligning"
cp "$OUT/base.apk" "$OUT/unaligned.apk"
python3 - "$OUT/unaligned.apk" "$OUT/dex/classes.dex" "$SRC/jniLibs" <<'EOF'
import os, sys, zipfile
with zipfile.ZipFile(sys.argv[1], "a", zipfile.ZIP_DEFLATED) as z:
    z.write(sys.argv[2], "classes.dex")
    jni = sys.argv[3]
    if os.path.isdir(jni):
        for abi in sorted(os.listdir(jni)):
            for name in sorted(os.listdir(os.path.join(jni, abi))):
                z.write(os.path.join(jni, abi, name), "lib/%s/%s" % (abi, name))
EOF
python3 tools/zipalign.py "$OUT/unaligned.apk" "$OUT/aligned.apk"

echo "6/6 Signing"
if [ ! -f "$KEYSTORE" ]; then
  echo "Creating release keystore at $KEYSTORE"
  mkdir -p "$(dirname "$KEYSTORE")"
  chmod 700 "$(dirname "$KEYSTORE")"
  PASS=$(head -c 24 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 24)
  printf '%s' "$PASS" > "$(dirname "$KEYSTORE")/password"
  chmod 600 "$(dirname "$KEYSTORE")/password"
  keytool -genkeypair -keystore "$KEYSTORE" -alias buddy -keyalg RSA -keysize 4096 -validity 10000 \
    -storepass "$PASS" -keypass "$PASS" -dname "CN=Mahmoud Adel, OU=editortrue, O=MH Agent" >/dev/null 2>&1
fi
apksigner sign --ks "$KEYSTORE" --ks-key-alias buddy \
  --ks-pass "file:$(dirname "$KEYSTORE")/password" \
  --out "$OUT/mh-agent-release.apk" "$OUT/aligned.apk"
apksigner verify "$OUT/mh-agent-release.apk"

ls -l "$OUT/mh-agent-release.apk"
echo "Built $OUT/mh-agent-release.apk (version $VERSION_NAME, code $VERSION_CODE)"
