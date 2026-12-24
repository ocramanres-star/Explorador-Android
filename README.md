# Explorador para Android

Explorador de archivos para Android con la forma de trabajar del Explorador de Windows.

**Estado:** prototipo. Sirve para comprobar en una Galaxy Tab S10+ tres cosas antes de
construir la aplicación definitiva:

1. Que cada apertura crea una ventana independiente.
2. Que se pueden arrastrar archivos entre ventanas y detectar Ctrl (copiar) y Mayús (mover).
3. Que se puede copiar a la tarjeta SD, y a qué velocidad.

## Compilar

`./gradlew assembleDebug` (JDK 17 o posterior y SDK de Android 36). GitHub Actions compila cada
cambio, lo prueba en una tablet simulada y guarda el APK como artefacto.

La clave `app/prototipo-debug.keystore` es solo de depuración y pública a propósito. No debe usarse
para publicar la aplicación.

## Código

- `ReglaArrastre.kt`: cuándo se copia, se mueve o se pregunta.
- `Arrastre.kt`: teclas y arrastre en curso, compartidos entre ventanas.
- `Copiador.kt`: copia segura, sin dependencias de Android.
- `Pruebas.kt`: informe de resultados en la tablet.

El APK no incluye bibliotecas de terceros, salvo la biblioteca estándar de Kotlin (Apache 2.0).
