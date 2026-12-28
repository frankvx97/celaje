#!/usr/bin/env bash
# Instala la app en el emulador conectado, corre las pruebas y descarga las capturas en ./shots
set -uo pipefail
APP=app.celaje.debug
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w $APP.test/androidx.test.runner.AndroidJUnitRunner | tee result.txt
mkdir -p shots
adb pull "/sdcard/Android/data/$APP/files/shots/." shots/ || true
adb logcat -d > shots/logcat.txt
cp result.txt shots/
grep -q "^OK (" result.txt
