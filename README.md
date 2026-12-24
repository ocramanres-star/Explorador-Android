# Explorador para Android

Explorador de archivos para Android con la forma de trabajar del Explorador de Windows.

**Estado:** prototipo. Sirve para comprobar en una Galaxy Tab S10+ tres cosas antes de
construir la aplicación definitiva:

1. Que cada apertura crea una ventana independiente.
2. Que se pueden arrastrar archivos entre ventanas y detectar Ctrl (copiar) y Mayús (mover).
3. Que se puede copiar a la tarjeta SD, y a qué velocidad.

Además permite conectar una cuenta de **MEGA** y usarla como una unidad más: navegar, y copiar o mover
archivos arrastrándolos en los dos sentidos.

## Compilar

1. `mega/compilar-sdk.sh arm64-v8a` compila el SDK oficial de MEGA (una sola vez; tarda bastante).
   Necesita el NDK 27, cmake y swig.
2. `./gradlew assembleDebug` (JDK 17 o posterior y SDK de Android 36).

GitHub Actions compila cada
cambio, lo prueba en una tablet simulada y guarda el APK como artefacto.

La clave `app/prototipo-debug.keystore` es solo de depuración y pública a propósito. No debe usarse
para publicar la aplicación.

## Código

- `ReglaArrastre.kt`: cuándo se copia, se mueve o se pregunta.
- `Arrastre.kt`: teclas y arrastre en curso, compartidos entre ventanas.
- `Unidades.kt`: qué es una unidad, sea de la tablet o de la nube. Añadir otro servicio consiste en
  escribir otra `UnidadNube`.
- `Copiador.kt`: copia segura entre unidades de la tablet, sin dependencias de Android.
- `Traslado.kt`: copia segura desde y hacia la nube.
- `ServicioTransferencias.kt`: mantiene las copias en marcha sin ninguna ventana a la vista.
- `mega/`: la cuenta de MEGA (`Mega.kt`), sus archivos (`UnidadMega.kt`) y la sesión cifrada
  (`CajaFuerte.kt`). La contraseña no se guarda.
- `Pruebas.kt`: informe de resultados en la tablet.

## Componentes de otros autores

Todos con licencia permisiva y con su aviso dentro del APK: el SDK de MEGA (BSD de 2 cláusulas) y sus
dependencias (OpenSSL, curl, Crypto++, libsodium, SQLite, ICU, libuv…), la biblioteca estándar de Kotlin y
AndroidX ExifInterface (Apache 2.0). El SDK se compila sin FreeImage, FFmpeg ni PDFium.
