#!/bin/bash
# Arma la app de prueba, la abre en un simulador de iPhone y deja capturas y medidas en salida/.
set -euo pipefail
cd "$(dirname "$0")"
raiz=..
app=build/Contraluz.app
rm -rf "$app" salida; mkdir -p "$app/shaders" salida
cp build/bin/iosSimulatorArm64/releaseExecutable/Contraluz.kexe "$app/Contraluz"
cp Info.plist "$app/"
cp $raiz/app/src/main/assets/shaders/* "$app/shaders/"
cp $raiz/app/src/main/res/font/manrope.ttf $raiz/app/src/androidTest/assets/{cat,landscape}.jpg "$app/"
codesign --force --sign - "$app"
xcrun simctl list devices available | tee salida/simuladores.txt
id=$(xcrun simctl list devices available | grep -E 'iPhone 1[67]' | head -1 | grep -oE '[0-9A-F-]{36}')
xcrun simctl boot "$id"
xcrun simctl bootstatus "$id" -b
xcrun simctl status_bar "$id" override --time 9:41 --batteryState charged --batteryLevel 100 || true
xcrun simctl install "$id" "$app"
xcrun simctl launch --console-pty --terminate-running-process "$id" app.celaje.prueba medir > salida/consola.txt 2>&1 & pid=$!
docs=$(xcrun simctl get_app_container "$id" app.celaje.prueba data)/Documents
for _ in $(seq 120); do grep -qs FIN "$docs/resultado.txt" && break; sleep 2; done
kill $pid 2>/dev/null || true
cp "$docs"/* salida/ || true
for modo in editor aviso hoja; do
  xcrun simctl launch --terminate-running-process "$id" app.celaje.prueba $modo
  # Hasta que se dibuje la foto, la captura es casi negra y pesa muy poco.
  for _ in $(seq 40); do
    sleep 2
    xcrun simctl io "$id" screenshot "salida/captura-$modo.png" 2>/dev/null
    [ "$(stat -f %z "salida/captura-$modo.png")" -gt 400000 ] && break
  done
  if [ $modo = hoja ]; then sleep 12; fi
  xcrun simctl io "$id" screenshot "salida/captura-$modo.png"
done
cp ~/Library/Logs/DiagnosticReports/Contraluz* salida/ 2>/dev/null || true
cat salida/resultado.txt
