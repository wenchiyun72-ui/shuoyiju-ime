#!/bin/bash
# 说一句 manual build pipeline (no Gradle): aapt2 + javac + d8 + zipalign + apksigner
# Required env:
#   JAVA_HOME   JDK 17 home
#   ANDROID_BT  Android SDK build-tools dir (contains aapt2/d8/zipalign/apksigner)
#   ANDROID_JAR path to android.jar (platform android-34)
#   KEYSTORE    your signing keystore (never commit it)
#   KS_PASS / KEY_PASS  keystore / key passwords
# Prerequisites (see README): app/assets/models/{zh.tzf.gz,silero_vad.onnx.gz},
# app/build/lib/arm64-v8a/libtinyasr_jni.so
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
export PATH="$JAVA_HOME/bin:$PATH"
APP="$ROOT/app"
cd "$APP"

rm -rf build/classes build/dex build/res-compiled
mkdir -p build/classes build/dex build/res-compiled

"$ANDROID_BT/aapt2" compile --dir res -o build/res-compiled/res.zip
"$ANDROID_BT/aapt2" link -o build/unsigned.apk -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml -A assets build/res-compiled/res.zip

javac -encoding UTF-8 -source 8 -target 8 -cp "$ANDROID_JAR" -d build/classes \
  $(find src -name '*.java')

"$ANDROID_BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex \
  $(find build/classes -name '*.class')

python3 - <<'EOF'
import zipfile
z = zipfile.ZipFile('build/unsigned.apk', 'a')
z.write('build/dex/classes.dex', 'classes.dex', zipfile.ZIP_DEFLATED)
z.write('build/lib/arm64-v8a/libtinyasr_jni.so',
        'lib/arm64-v8a/libtinyasr_jni.so', zipfile.ZIP_STORED)
z.close()
EOF

"$ANDROID_BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
"$ANDROID_BT/apksigner" sign --ks "$KEYSTORE" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KEY_PASS" \
  --out build/shuoyiju-ime.apk build/aligned.apk
echo BUILD_OK build/shuoyiju-ime.apk
