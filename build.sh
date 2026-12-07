#!/bin/sh
# Builds and signs the APK without an IDE. The voice samples (one per voice of the troupe) go to assets/voice, native libraries to lib/;
# the speech model, the microphone's recognizer, the large stress list and the AI model's engine are pieces the app fetches.
set -e
AJ=${ANDROID_JAR:?set ANDROID_JAR to a platform jar, API 34 or newer}
KS=${KEYSTORE:?set KEYSTORE}; KA=${KEY_ALIAS:?set KEY_ALIAS}
rm -rf out && mkdir -p out/gen out/classes out/apk
# Voice samples are not in git either; a voice without its sample would speak with the first voice's.
for n in 1 2 3 4 5 6 7 8 9 10 11 12 13; do
  [ -f assets/voice/voice$n.wav ] || { echo "assets/voice/voice$n.wav is missing"; exit 1; }
done
# The recognizer and the large stress list are fetched by the app now: leftovers must not slip into the package.
if [ -d assets/hear ] || [ -f assets/lexicons/stress-big.tsv ]; then
  echo "assets/hear or assets/lexicons/stress-big.tsv is present: they are pieces now, remove them"; exit 1
fi
# The package gets a copy of the assets. A sample that is byte for byte another voice's goes in once;
# the pairs are read from the shared-sample table in the voice list code, so the two cannot drift apart,
# and a pair whose files differ stops the build.
PAIRS=$(sed -n 's/.*SHARED_SAMPLE = {\(.*\)};.*/\1/p' src/com/shumtugle/hora/Cast.java \
  | tr -d ' ' | sed 's/},{/ /g' | tr -d '{}' | tr ',' ':')
[ -n "$PAIRS" ] || { echo "the shared-sample table was not found"; exit 1; }
cp -r assets out/assets
for pair in $PAIRS; do
  v=${pair%%:*}; s=${pair#*:}
  cmp -s out/assets/voice/voice$v.wav out/assets/voice/voice$s.wav \
    || { echo "voice$v.wav is not the same as voice$s.wav: update the shared-sample table"; exit 1; }
  rm out/assets/voice/voice$v.wav
done
# Content stamp: the app unpacks its voice samples again only when they change, not with every build.
rm -f out/assets/voice/stamp.txt
( cd out/assets/voice && ls | sort | xargs cat | md5sum | cut -c1-32 ) > out/assets/voice/stamp.txt
# Scenes are WebP: a JPEG left among them would be counted but never shown.
if [ -d out/assets/cards ] && find out/assets/cards -name '*.jpg' | grep -q .; then
  echo "assets/cards holds JPEG scenes: convert them to WebP"; exit 1
fi
aapt package -f -M AndroidManifest.xml -S res -A out/assets -I "$AJ" -J out/gen -F out/base.apk
javac -nowarn -source 8 -target 8 -bootclasspath "$AJ" -d out/classes \
  $(find src out/gen -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output=out/apk/classes.dex out/classes
cp out/base.apk out/unsigned.apk
( cd out/apk && zip -q ../unsigned.apk classes.dex )
( zip -q -r out/unsigned.apk lib )
zipalign -f -p 4 out/unsigned.apk out/aligned.apk
# KS_PASS, when set, is read from the environment; otherwise the signer asks for the password.
if [ -n "$KS_PASS" ]; then
  apksigner sign --ks "$KS" --ks-key-alias "$KA" --ks-pass env:KS_PASS --key-pass env:KS_PASS --out out/hora.apk out/aligned.apk
else
  apksigner sign --ks "$KS" --ks-key-alias "$KA" --out out/hora.apk out/aligned.apk
fi
apksigner verify out/hora.apk
