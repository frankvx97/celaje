#!/bin/bash
# Copia dentro de la app los modelos, las listas y la tipografía que comparte con Android, y le pone la versión.
set -euo pipefail
cd "$(dirname "$0")/.."
to="$TARGET_BUILD_DIR/$UNLOCALIZED_RESOURCES_FOLDER_PATH/assets"
mkdir -p "$to"
rsync -a --delete --exclude shaders --exclude manrope.ttf app/src/main/assets/ "$to/"
cp app/src/main/res/font/manrope.ttf "$to/"

version=${CONTRALUZ_VERSION:-$(sed -n 's/^contraluz\.version=//p' gradle.properties)}
IFS=. read -r major minor patch <<< "$version"
plist="$TARGET_BUILD_DIR/$INFOPLIST_PATH"
/usr/libexec/PlistBuddy -c "Set :CFBundleShortVersionString $version" -c "Set :CFBundleVersion $((major * 1000000 + minor * 1000 + patch))" "$plist"
