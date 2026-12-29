#!/usr/bin/env bash
# Instala la app en el emulador conectado, corre las pruebas y descarga las capturas en ./shots
set -uo pipefail
APP=app.celaje.debug
OUT=app/build/outputs/apk
mkdir -p shots
adb shell settings put global hide_error_dialogs 1
# Pantalla más pequeña: la GPU por software del emulador es muy lenta.
adb shell wm size 720x1560
adb shell wm density 300
adb install -r -g $OUT/debug/app-debug.apk
adb install -r -g $OUT/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
fail=0
for t in RenderTest TourTest; do
  adb shell am instrument -w -e class app.celaje.$t $APP.test/androidx.test.runner.AndroidJUnitRunner | tee shots/$t.txt
  grep -q "^OK (" shots/$t.txt || fail=1
done
adb pull "/sdcard/Android/data/$APP/files/shots/." shots/ || true

# La versión final pasa por R8, así que se comprueba aparte: abrir, detectar, guardar y reabrir.
# Va en inglés, porque TourTest ya recorre la app en español.
REL=app.celaje
adb install -r -g $OUT/release/app-release.apk
adb shell cmd locale set-app-locales $REL --user current --locales en
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  read -r x y < <(adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
m = re.search(r"(?:text|content-desc)=\"%s\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]" % re.escape(sys.argv[1]), sys.stdin.read())
print((int(m[1]) + int(m[3])) // 2, (int(m[2]) + int(m[4])) // 2) if m else print("0 0")' "$1")
  [ "$x" = 0 ] && { echo "No aparece: $1"; fail=1; return; }
  adb shell input tap "$x" "$y"
}
snap() { adb exec-out screencap -p > "shots/release_$1.png"; }
adb shell am start -W -n $REL/app.celaje.MainActivity; sleep 8; snap 0_guia
tap "Skip"; sleep 3; snap 1_galeria
tap "Photo"; sleep 12; snap 2_editor
tap "Auto"; sleep 4
adb shell input swipe 640 1440 200 1440 600; sleep 2   # la pestaña queda fuera de la pantalla
tap "Background"; sleep 45; snap 3_fondo
tap "Back"; sleep 6; snap 4_guardada
tap "Edited"; sleep 3; snap 5_editadas
adb shell pidof $REL >/dev/null || { echo "La versión final se cerró"; fail=1; }

# Con el aviso de versiones activado, la app debe volver a abrir: el trabajo se programa en cada inicio.
tap "Settings"; sleep 3
adb shell input swipe 360 1000 360 600 600; sleep 2
tap "Notify me about new versions"; sleep 3; snap 6_aviso
adb shell am force-stop $REL
adb shell am start -W -n $REL/app.celaje.MainActivity; sleep 8; snap 7_reabierta
adb shell pidof $REL >/dev/null || { echo "La versión final no reabre con el aviso activado"; fail=1; }
adb shell dumpsys jobscheduler | grep -q "$REL/.data.UpdateJob" || { echo "La búsqueda diaria no quedó programada"; fail=1; }
adb logcat -d > shots/logcat.txt
grep -A12 "FATAL EXCEPTION" shots/logcat.txt && fail=1
exit $fail
