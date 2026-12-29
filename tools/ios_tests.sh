#!/usr/bin/env bash
# Prueba la app de iOS en un simulador, en un Mac con Xcode: compila, mide el motor y recorre la interfaz.
# Deja las capturas en ./shots-ios.  Uso: bash tools/ios_tests.sh [medidas|recorrido]
set -uo pipefail
cd "$(dirname "$0")/.."
out="$PWD/shots-ios"
mkdir -p "$out/motor"
what=${1:-todo}

# Un iPhone solo para esto: cada corrida desinstala la app, con su clave y sus ediciones.
# No le pongas el nombre de un simulador que alguien use a mano.
name="Contraluz CI"
id=$(xcrun simctl list devices | grep -F "$name (" | grep -oE '[0-9A-F-]{36}' | head -1)
if [ -z "$id" ]; then
  runtime=$(xcrun simctl list runtimes | grep -oE 'com\.apple\.CoreSimulator\.SimRuntime\.iOS-[0-9-]+' | sort -t- -k2,2n -k3,3n | tail -1)
  type=$(xcrun simctl list devicetypes | grep -oE 'com\.apple\.CoreSimulator\.SimDeviceType\.iPhone-1[0-9]\)' | tr -d ')' | sort | tail -1)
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

# Cada corrida empieza como recién instalada. El permiso de la fototeca lo piden y lo aceptan las propias pruebas:
# `simctl privacy grant` no sirve en iOS 26.
xcrun simctl uninstall "$id" app.celaje 2>/dev/null
xcrun simctl privacy "$id" reset all app.celaje 2>/dev/null
xcrun simctl addmedia "$id" app/src/androidTest/assets/{cat,landscape,portrait}.jpg
case $what in
  medidas) only=(-only-testing:ContraluzUITests/TourTests/testWholeEngine) ;;
  recorrido) only=(-skip-testing:ContraluzUITests/TourTests/testWholeEngine) ;;
  *) only=() ;;
esac
rm -f "$out/medidas.txt"
TEST_RUNNER_CAPTURAS="$out" TEST_RUNNER_FOTOS="$PWD/app/src/androidTest/assets" \
  xcodebuild test-without-building -project ios/Contraluz.xcodeproj -scheme Contraluz -configuration Debug -destination "id=$id" \
  -derivedDataPath ios/build/xcode ${only[@]+"${only[@]}"} > "$out/pruebas.txt" 2>&1
fail=$?
[ -f "$out/medidas.txt" ] && cut -c1-300 "$out/medidas.txt"
grep -E "error:|Test Case.*(passed|failed)|No aparece" "$out/pruebas.txt" | cut -c1-300
exit $fail
