#!/usr/bin/env bash
# Build a signed UBOS release APK in the AntiGem Android environment.
set -euo pipefail
cd "$(dirname "$0")/.."

if [ ! -f release.jks ]; then
  echo "Creating a new release keystore (store this safely; losing it prevents updates)."
  read -rsp 'Keystore password: ' STORE_PASS; echo
  read -rsp 'Key password: ' KEY_PASS; echo
  adev "keytool -genkeypair -v -keystore release.jks -alias ubos -keyalg RSA -keysize 2048 -validity 10000 -storepass $STORE_PASS -keypass $KEY_PASS -dname 'CN=UBOS, OU=Internal Evaluation, O=Prashant Sabale, L=Pune, ST=MH, C=IN'"
else
  read -rsp 'Keystore password: ' STORE_PASS; echo
  read -rsp 'Key password: ' KEY_PASS; echo
fi
cat > local.properties <<EOF
UBOS_KEYSTORE=release.jks
UBOS_STORE_PASSWORD=$STORE_PASS
UBOS_KEY_ALIAS=ubos
UBOS_KEY_PASSWORD=$KEY_PASS
EOF
chmod 600 local.properties release.jks

adev ./gradlew testDebugUnitTest assembleDebug assembleRelease --console=plain
APK=app/build/outputs/apk/release/app-release.apk
ls -lh "$APK"
adev "apksigner verify --verbose $APK" || true
echo "Signed APK: $(pwd)/$APK"
