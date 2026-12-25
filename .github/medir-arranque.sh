#!/usr/bin/env bash
# Abre la aplicación en frío varias veces y dice la mediana, hasta el primer fotograma y hasta que se ven los archivos.
set -uo pipefail
app=app.explorador.prototipo
veces=9
apks=app/build/outputs/apk

mediana() { sort -n | awk '{v[NR]=$1} END {print NR ? v[int((NR+1)/2)] : "?"}'; }

medir() {
  local nombre=$1 fotograma="" contenido=""
  adb logcat -c
  for i in $(seq $veces); do
    adb shell am force-stop $app
    sleep 2
    fotograma+="$(adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $app/app.explorador.MainActivity | sed -n 's/TotalTime: //p' | tr -d '\r')"$'\n'
    sleep 3
  done
  adb logcat -d -s Arranque:I AndroidRuntime:E > /tmp/marcas.txt
  # La primera vez de cada una prepara cosas que las demás ya encuentran hechas.
  fotograma=$(echo -n "$fotograma" | tail -n +2 | mediana)
  contenido=$(sed -n 's/.*: \([0-9]*\) ms: contenido.*/\1/p' /tmp/marcas.txt | tail -n +2 | mediana)
  echo "== $nombre: primer fotograma $fotograma ms, archivos a la vista $contenido ms"
  echo "::notice title=$nombre::primer fotograma $fotograma ms, archivos a la vista $contenido ms"
  sed -n 's/.*: \([0-9]* ms: .*\)/\1/p' /tmp/marcas.txt | tail -11
  grep AndroidRuntime /tmp/marcas.txt | head -20
}

adb shell settings put global package_verifier_enable 0
sleep 20
adb install -r $apks/debug/app-debug.apk
adb shell appops set $app MANAGE_EXTERNAL_STORAGE allow
medir "Depuración"
adb install -r $apks/release/app-release.apk
medir "Entrega"
adb shell dumpsys package $app | grep -A4 'Dexopt state' | tail -4
adb shell cmd package compile -m speed -f $app
medir "Entrega, compilada entera por Android"
adb shell dumpsys package $app | grep -c DEBUGGABLE
exit 0
