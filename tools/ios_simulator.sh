#!/usr/bin/env bash
# Abre Contraluz en un simulador de iPhone. Necesita un Mac con Xcode 16 o posterior.
#   bash tools/ios_simulator.sh            # el simulador que esté abierto, o un iPhone cualquiera
#   bash tools/ios_simulator.sh "iPhone 17 Pro"
set -euo pipefail
cd "$(dirname "$0")/.."

if ! xcodebuild -version >/dev/null 2>&1; then
  echo "Falta Xcode. Si ya está instalado: sudo xcode-select -s /Applications/Xcode.app"; exit 1
fi
if ! python3 tools/prepare_models.py --check; then
  echo "Preparando los modelos de IA (la primera vez, y si cambia alguno)…"
  [ -d build/python ] || python3 -m venv build/python
  build/python/bin/pip install --quiet onnx numpy
  build/python/bin/python tools/prepare_models.py
fi

find() { xcrun simctl list devices available | grep -E "$1" | grep -oE '[0-9A-F-]{36}' | head -1 || true; }
if [ -n "${1:-}" ]; then id=$(find "^ +$1 \("); else id=$(find 'iPhone.*\(Booted\)'); [ -n "$id" ] || id=$(find '^ +iPhone'); fi
[ -n "$id" ] || { echo "No hay un simulador de iPhone. Agrega uno en Xcode > Settings > Components."; exit 1; }

echo "Compilando. La primera vez tarda varios minutos…"
log=ios/build/simulador.txt
mkdir -p ios/build
if ! xcodebuild build -project ios/Contraluz.xcodeproj -scheme Contraluz -configuration Release -destination "id=$id" -derivedDataPath ios/build/xcode > "$log" 2>&1; then
  grep -E "error:|^e: " "$log" | head -20
  echo "No compiló. El detalle está en $log"; exit 1
fi
xcrun simctl boot "$id" 2>/dev/null || true
# Desde Xcode 27 la ventana es de Device Hub. Si ninguna de las dos abre, la app se instala igual.
open -a Simulator --args -CurrentDeviceUDID "$id" 2>/dev/null || open -a DeviceHub 2>/dev/null ||
  echo "No pude abrir la ventana del simulador. Ábrela desde Xcode > Open Developer Tool."
xcrun simctl bootstatus "$id" -b >/dev/null
xcrun simctl install "$id" ios/build/xcode/Build/Products/Release-iphonesimulator/Contraluz.app
xcrun simctl launch "$id" app.celaje >/dev/null
echo "Listo: Contraluz está abierta en el simulador. Para darle fotos: xcrun simctl addmedia $id foto.jpg"
