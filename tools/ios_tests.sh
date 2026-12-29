#!/usr/bin/env bash
# Prueba la app de iOS en un simulador, en un Mac con Xcode: compila, mide el motor y recorre la interfaz.
# Deja las capturas en ./shots-ios.  Uso: bash tools/ios_tests.sh [medidas|recorrido]
set -uo pipefail
cd "$(dirname "$0")/.."
out="$PWD/shots-ios"
mkdir -p "$out/motor"
what=${1:-todo}

# Un iPhone propio para las pruebas, así no toca los simuladores que ya se usan.
name="Contraluz pruebas"
id=$(xcrun simctl list devices | grep -F "$name (" | grep -oE '[0-9A-F-]{36}' | head -1)
if [ -z "$id" ]; then
  runtime=$(xcrun simctl list runtimes | grep -oE 'com\.apple\.CoreSimulator\.SimRuntime\.iOS-[0-9-]+' | sort -t- -k2,2n -k3,3n | tail -1)
  type=$(xcrun simctl list devicetypes | grep -oE 'com\.apple\.CoreSimulator\.SimDeviceType\.iPhone-1[0-9]\b' | sort | tail -1)
  id=$(xcrun simctl create "$name" "$type" "$runtime")
fi
echo "Simulador $id"
xcrun simctl boot "$id" 2>/dev/null
(xcodebuild build-for-testing -project ios/Contraluz.xcodeproj -scheme Contraluz -configuration Debug -destination "id=$id" \
  -derivedDataPath ios/build/xcode > "$out/xcodebuild.txt" 2>&1; echo $? > "$out/.build") &
xcrun simctl bootstatus "$id" -b > /dev/null
wait
if [ "$(cat "$out/.build")" != 0 ]; then
  grep -E "error:|^e: |ld: |Undefined symbol|What went wrong" -A3 "$out/xcodebuild.txt" | head -80
  exit 1
fi

fail=0
xcrun simctl addmedia "$id" app/src/androidTest/assets/{cat,landscape,portrait}.jpg
if [ "$what" != recorrido ]; then
  xcrun simctl install "$id" ios/build/xcode/Build/Products/Debug-iphonesimulator/Contraluz.app
  xcrun simctl privacy "$id" grant photos app.celaje
  SIMCTL_CHILD_CONTRALUZ_PRUEBA=medidas SIMCTL_CHILD_CONTRALUZ_FOTOS="$PWD/app/src/androidTest/assets" SIMCTL_CHILD_CONTRALUZ_SALIDA="$out/motor" \
    xcrun simctl launch --console-pty "$id" app.celaje 2>&1 | tee "$out/medidas.txt" | grep -E "^PRUEBA|Error|error|^  *at " | cut -c1-300
  grep -q "PRUEBAS BIEN" "$out/medidas.txt" || fail=1
fi
if [ "$what" != medidas ]; then
  xcrun simctl privacy "$id" grant photos app.celaje
  TEST_RUNNER_CAPTURAS="$out" xcodebuild test-without-building -project ios/Contraluz.xcodeproj -scheme Contraluz -configuration Debug -destination "id=$id" \
    -derivedDataPath ios/build/xcode > "$out/recorrido.txt" 2>&1 || fail=1
  grep -E "error:|Test Case.*(passed|failed)|No aparece" "$out/recorrido.txt" | cut -c1-300
fi
exit $fail
