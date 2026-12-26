#!/usr/bin/env bash
# Ejecuta las pruebas en el emulador y resume el resultado en las anotaciones de GitHub.
set -uo pipefail
mkdir -p resultados
apks=app/build/outputs/apk
adb install -r "$apks/debug/app-debug.apk"
adb install -r "$apks/androidTest/debug/app-debug-androidTest.apk"
# Si algo del sistema tapa la pantalla, como un aviso de que no responde, ninguna ventana recibiría el foco.
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null
adb shell input keyevent KEYCODE_HOME
sleep 5
adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'
# Para repetir solo lo que ha fallado, el mensaje del cambio lleva una línea como «Pruebas: AudioEnPantallaTest,MegaTest».
solo=$(git log -1 --format=%B | sed -n 's/^Pruebas: *\([A-Za-z,]*\)$/\1/p' | head -n 1)
clases=${solo:+-e class app.explorador.${solo//,/,app.explorador.}}
[ -n "$solo" ] && echo "::notice title=Tablet simulada::Solo $solo"
# shellcheck disable=SC2086
adb shell am instrument -w -r $clases app.explorador.prototipo.test/androidx.test.runner.AndroidJUnitRunner | tee resultados/pruebas.txt
adb logcat -d > resultados/logcat.txt
adb pull /sdcard/Download/capturas resultados/ || true

if grep -q '^OK (' resultados/pruebas.txt; then
  echo "::notice title=Tablet simulada::$(grep '^OK (' resultados/pruebas.txt)"
else
  resumen=$(grep -vE 'INSTRUMENTATION_STATUS: (id|numtests|class|current)' resultados/pruebas.txt | tail -c 6000)
  resumen="${resumen//'%'/'%25'}"
  resumen="${resumen//$'\r'/}"
  echo "::error title=Tablet simulada::${resumen//$'\n'/'%0A'}"
  adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'
  # El primer fallo suele arrastrar a los demás: se ve lo que pasaba alrededor.
  primero=$(grep -nE 'TestRunner: failed:' resultados/logcat.txt | head -n 1 | cut -d: -f1)
  if [ -n "$primero" ]; then
    echo "--- Alrededor del primer fallo"
    head -n "$((primero + 300))" resultados/logcat.txt | tail -n 1500 | grep -vE 'WindowManagerShell: +(try handler|Checking filter)'
    echo "--- Fin del primer fallo"
  fi
  # Qué ha hecho Android con las ventanas, para poder leerlo en el registro del trabajo.
  grep -E 'ActivityTaskManager|WindowManager|InputDispatcher|ActivityManager|AndroidRuntime|TestRunner|Choreographer' resultados/logcat.txt | tail -n 1500
  exit 1
fi
