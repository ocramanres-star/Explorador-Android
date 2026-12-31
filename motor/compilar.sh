#!/usr/bin/env bash
# Compila el motor de las nubes (rclone, licencia MIT) y deja el resultado en motor/compilado/<abi>/.
# Uso: motor/compilar.sh arm64-v8a|x86_64|linux
#
# Necesita Go y, para Android, ANDROID_NDK_HOME. «linux» es para las pruebas que no se hacen en Android: necesita JAVA_HOME.
# Se niega a compilar si alguna dependencia es GPL, LGPL o AGPL, o si no se encuentra su licencia.
set -euo pipefail

abi=${1:?Falta la arquitectura: arm64-v8a, x86_64 o linux}
aqui=$(cd "$(dirname "$0")" && pwd)
salida=$aqui/compilado/$abi
export CGO_ENABLED=1
ajustes="-s -w"
case $abi in
  arm64-v8a) export GOOS=android GOARCH=arm64; prefijo=aarch64 ;;
  x86_64) export GOOS=android GOARCH=amd64; prefijo=x86_64 ;;
  linux) : "${JAVA_HOME:?Falta la ruta del JDK}"; export CGO_CFLAGS="-I$JAVA_HOME/include -I$JAVA_HOME/include/linux" ;;
  *) echo "No se conoce la arquitectura $abi"; exit 1 ;;
esac
if [ "$abi" != linux ]; then
  : "${ANDROID_NDK_HOME:?Falta la ruta del NDK}"
  CC=$(ls "$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/"$prefijo"-linux-android34-clang)
  export CC
  # Hay dispositivos con páginas de memoria de 16 KB.
  ajustes="$ajustes -extldflags=-Wl,-z,max-page-size=16384,-soname,libmotor.so"
fi

rm -rf "$salida"
mkdir -p "$salida/jni/$abi" "$salida/licencias"
cd "$aqui/go"
go mod download

avisos=$salida/licencias/rclone-y-componentes.txt
go list -deps -f '{{with .Module}}{{if not .Main}}{{.Path}} {{.Version}} {{.Dir}}{{end}}{{end}}' . | sort -u | while read -r modulo version carpeta; do
  licencias=$(find "$carpeta" -maxdepth 1 -type f \( -iname 'licen[sc]e*' -o -iname 'copying*' -o -iname 'notice*' \) | sort)
  [ -n "$licencias" ] || { echo "No se encuentra la licencia de $modulo"; exit 1; }
  while read -r licencia; do
    if grep -qiE 'GNU +(LESSER |LIBRARY |AFFERO )?GENERAL +PUBLIC' "$licencia"; then
      echo "$modulo lleva una licencia GPL, y no se admiten: $licencia"
      exit 1
    fi
    printf '==== %s %s ====\n\n' "$modulo" "$version"
    cat "$licencia"
    printf '\n\n'
  done <<< "$licencias" >> "$avisos.parte"
done
{ cat "$avisos.parte"; printf '==== Go ====\n\n'; cat "$(go env GOROOT)/LICENSE"; } > "$avisos"
rm "$avisos.parte"

go build -buildmode=c-shared -trimpath -ldflags "$ajustes" -o "$salida/jni/$abi/libmotor.so" .
rm -f "$salida/jni/$abi/libmotor.h"
ls -lR "$salida"
