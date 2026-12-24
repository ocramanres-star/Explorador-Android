#!/usr/bin/env bash
# Compila el SDK oficial de MEGA para una arquitectura y deja el resultado en mega/sdk/<abi>/.
# Uso: mega/compilar-sdk.sh arm64-v8a|x86_64
#
# Necesita: ANDROID_NDK_HOME, git, cmake, swig, un JDK y las herramientas autoconf, automake y libtool.
# Solo entran componentes con licencia permisiva: FreeImage, FFmpeg y PDFium quedan fuera.
set -euo pipefail

SDK_VERSION=v10.23.0
SDK_COMMIT=8576e539c973fb718951ce7e0f36025b3f39833b

abi=${1:?Falta la arquitectura: arm64-v8a o x86_64}
: "${ANDROID_NDK_HOME:?Falta la ruta del NDK}"
aqui=$(cd "$(dirname "$0")" && pwd)
trabajo=${MEGA_TRABAJO:-$aqui/build/sdk-nativo}
salida=$aqui/sdk/$abi
mkdir -p "$trabajo"

if [ ! -d "$trabajo/sdk" ]; then
  git -c advice.detachedHead=false clone --depth 1 --branch "$SDK_VERSION" https://github.com/meganz/sdk.git "$trabajo/sdk"
fi
real=$(git -C "$trabajo/sdk" rev-parse HEAD)
[ "$real" = "$SDK_COMMIT" ] || { echo "El SDK descargado ($real) no es el esperado ($SDK_COMMIT)"; exit 1; }

if [ ! -d "$trabajo/vcpkg" ]; then
  base=$(sed -n 's/.*"builtin-baseline": "\(.*\)".*/\1/p' "$trabajo/sdk/vcpkg.json")
  git clone --filter=blob:none --no-checkout https://github.com/microsoft/vcpkg.git "$trabajo/vcpkg"
  git -C "$trabajo/vcpkg" -c advice.detachedHead=false checkout "$base"
fi

compilacion=$trabajo/$abi
cmake -S "$trabajo/sdk" --preset mega-android -B "$compilacion" \
  -DVCPKG_ROOT="$trabajo/vcpkg" \
  -DCMAKE_BUILD_TYPE=Release \
  -DANDROID_PLATFORM=28 \
  -DANDROID_ABI="$abi" \
  -DUSE_FREEIMAGE=OFF -DUSE_FFMPEG=OFF -DUSE_PDFIUM=OFF \
  -DENABLE_MEDIA_FILE_METADATA=OFF
cmake --build "$compilacion" --target SDKJavaBindings -j "$(nproc)"

rm -rf "$salida"
mkdir -p "$salida/jni/$abi" "$salida/java/nz/mega/sdk" "$salida/licencias"
"$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/*/bin/llvm-strip \
  -o "$salida/jni/$abi/libmega.so" "$compilacion/bindings/java/libmega.so"
# Clases generadas y las escritas a mano por MEGA, salvo la de escritorio.
cp "$compilacion"/bindings/java/nz/mega/sdk/*.java "$salida/java/nz/mega/sdk/"
cp "$trabajo"/sdk/bindings/java/nz/mega/sdk/*.{java,kt} "$salida/java/nz/mega/sdk/"
rm -f "$salida/java/nz/mega/sdk/MegaApiSwing.java"

# Avisos de licencia del SDK y de lo que lleva dentro.
cp "$trabajo/sdk/LICENSE" "$salida/licencias/mega-sdk.txt"
for aviso in "$compilacion"/vcpkg_installed/*-android-mega/share/*/copyright; do
  cp "$aviso" "$salida/licencias/$(basename "$(dirname "$aviso")").txt"
done
ls -lR "$salida/jni" "$salida/licencias"
