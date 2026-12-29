#!/bin/bash
# Lo que Xcode necesita antes de compilar: los modelos de IA, ONNX Runtime y el código de Kotlin.
set -euo pipefail
cd "$(dirname "$0")/.."

if ! python3 tools/prepare_models.py --check; then
  echo "error: Los modelos de IA faltan o son de otra versión. Corre: pip3 install onnx numpy && python3 tools/prepare_models.py"
  exit 1
fi
python3 tools/metal_shaders.py --check || { echo "error: Los shaders de Metal no están al día."; exit 1; }

# La misma versión que usa Android; al cambiarla hay que poner también su suma. NuGet es donde se publica el paquete oficial para iOS.
version=$(sed -n 's/^onnxruntime *= *"\(.*\)"/\1/p' gradle/libs.versions.toml)
sum=769d1d3ea8ab6cd69f737c9dd4d4462aa4ad0ccfa106eaf506efc40d7bead5db
ort=ios/build/onnxruntime-$version
if [ ! -d "$ort/onnxruntime.xcframework" ]; then
  tmp=$(mktemp -d)
  curl -fsSL --retry 5 -o "$tmp/ort.zip" "https://api.nuget.org/v3-flatcontainer/microsoft.ml.onnxruntime/$version/microsoft.ml.onnxruntime.$version.nupkg"
  echo "$sum  $tmp/ort.zip" | shasum -a 256 -c -
  unzip -qo "$tmp/ort.zip" 'runtimes/ios/*' -d "$tmp"
  mkdir -p "$ort"
  unzip -qo "$tmp/runtimes/ios/native/onnxruntime.xcframework.zip" -d "$ort"
  rm -rf "$tmp"
fi
ln -sfn "onnxruntime-$version" ios/build/onnxruntime

# Xcode abre las herramientas sin el PATH de la persona; Gradle necesita saber dónde está Java.
if ! java -version >/dev/null 2>&1; then
  for j in "${JAVA_HOME:-}" "$(/usr/libexec/java_home 2>/dev/null || true)" /opt/homebrew/opt/openjdk*/libexec/openjdk.jdk/Contents/Home "/Applications/Android Studio.app/Contents/jbr/Contents/Home"; do
    [ -n "$j" ] && [ -x "$j/bin/java" ] && export JAVA_HOME="$j" && break
  done
fi
./gradlew -p ios embedAndSignAppleFrameworkForXcode --console=plain ${CONTRALUZ_VERSION:+-Pcontraluz.version=$CONTRALUZ_VERSION}
