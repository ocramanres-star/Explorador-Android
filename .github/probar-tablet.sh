#!/usr/bin/env bash
# Ejecuta las pruebas en el emulador y resume el resultado en las anotaciones de GitHub.
set -uo pipefail
mkdir -p resultados
apks=app/build/outputs/apk
adb install -r "$apks/debug/app-debug.apk"
adb install -r "$apks/androidTest/debug/app-debug-androidTest.apk"
adb shell am instrument -w -r app.explorador.prototipo.test/androidx.test.runner.AndroidJUnitRunner | tee resultados/pruebas.txt
adb logcat -d > resultados/logcat.txt
adb pull /sdcard/Download/capturas resultados/ || true

if grep -q '^OK (' resultados/pruebas.txt; then
  echo "::notice title=Tablet simulada::$(grep '^OK (' resultados/pruebas.txt)"
else
  resumen=$(grep -vE 'INSTRUMENTATION_STATUS: (id|numtests|class|current)' resultados/pruebas.txt | tail -c 6000)
  resumen="${resumen//'%'/'%25'}"
  resumen="${resumen//$'\r'/}"
  echo "::error title=Tablet simulada::${resumen//$'\n'/'%0A'}"
  # Qué ha hecho Android con las ventanas, para poder leerlo en el registro del trabajo.
  grep -E 'ActivityTaskManager|WindowManager|InputDispatcher|ActivityManager|AndroidRuntime|TestRunner|Choreographer' resultados/logcat.txt | tail -n 1500
  exit 1
fi
