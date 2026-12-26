#!/usr/bin/env bash
# Abre en frío la versión de antes y la de ahora, por turnos, y dice la mediana de cada una y en qué se va el tiempo.
set -uo pipefail
app=app.explorador.prototipo

poner() {
  adb install -r "$1.apk" > /dev/null
  adb shell appops set $app MANAGE_EXTERNAL_STORAGE allow
}

abrir() {
  adb shell am force-stop $app
  sleep 1
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n $app/app.explorador.MainActivity > /dev/null
  sleep "$1"
}

adb shell settings put global package_verifier_enable 0
# Una carpeta con lo que suele haber en un móvil.
adb shell 'cd /sdcard && for i in $(seq 20); do mkdir -p "Carpeta $i"; echo hola > "archivo $i.txt"; done'
sleep 15
for turno in 1 2 3; do
  for cual in antes ahora; do
    poner $cual
    # La primera vez prepara cosas que las demás ya encuentran hechas.
    abrir 2
    adb logcat -c
    for i in 1 2 3 4 5; do abrir 2; done
    adb logcat -d -s Arranque:I AndroidRuntime:E >> $cual.txt
  done
done
for cual in antes ahora; do
  echo "== $cual"
  for paso in onCreate vistas onResume "archivos leídos" "primer dibujo" contenido; do
    echo "$paso: $(sed -n "s/.*: \([0-9]*\) ms: $paso.*/\1/p" $cual.txt | sort -n | awk '{v[NR]=$1} END {print v[int((NR+1)/2)] " ms (" NR ")"}')"
  done
  grep AndroidRuntime $cual.txt | head -20
done
adb shell setprop log.tag.ArranqueMuestras DEBUG
for cual in antes ahora; do
  poner $cual
  abrir 2
  adb logcat -c
  abrir 8
  echo "== Muestras: $cual"
  adb logcat -d -v raw -s ArranqueMuestras:D
done
exit 0
