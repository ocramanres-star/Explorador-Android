#!/usr/bin/env bash
# Prepara el equipo de GitHub, compila el SDK de MEGA y resume los errores en las anotaciones.
set -uo pipefail
sudo apt-get update -q && sudo apt-get install -qy swig autoconf autoconf-archive automake libtool pkg-config nasm
ndk=$(ls -d "$ANDROID_HOME"/ndk/27.* 2>/dev/null | tail -1)
export ANDROID_NDK_HOME=${ndk:-$ANDROID_NDK_LATEST_HOME}
echo "NDK: $ANDROID_NDK_HOME"
if ! bash mega/compilar-sdk.sh "$1" 2>&1 | tee compilacion.log; then
  resumen=$(grep -nE 'error:|Error|ERROR|FAILED|failed' compilacion.log | head -c 2500; echo; echo ---; tail -c 2500 compilacion.log)
  resumen="${resumen//'%'/'%25'}"
  resumen="${resumen//$'\r'/}"
  echo "::error title=SDK de MEGA $1::${resumen//$'\n'/'%0A'}"
  exit 1
fi
