# PiExplorer

Explorador de archivos para Android con la forma de trabajar del Explorador de Windows. Hermano de PiWord.

**Estado:** fase 4, opciones y vista previa. Ventanas independientes con aspecto de Windows 11, panel de navegación,
barra de direcciones en la que se puede escribir, vistas de detalles, lista e iconos, temas claro y
oscuro, y copia segura al arrastrar o al pegar. Carpetas nuevas, cambio de nombre, papelera, deshacer y
rehacer, elección cuando un nombre se repite, y copias que se pueden pausar. Pestañas y vista doble, con
arrastre entre ellas, entre ventanas y hacia otras aplicaciones. Se usa con ratón y teclado o solo con los dedos.

Cada barra se puede configurar: posición, grosor, tamaño y orden de sus elementos, y cuándo se ve.
También la letra de cada elemento, el menú contextual, los favoritos, lo que se abre al empezar (con una página de
inicio propia), el panel de vista previa, el historial de archivos abiertos y los controles: atajos de teclado y gestos del ratón, de los dedos y del lápiz.

Además permite añadir una cuenta de **MEGA** como almacenamiento externo y usarla como una unidad más: navegar, y copiar o mover
archivos arrastrándolos en los dos sentidos. También **Google Drive**, **OneDrive, Dropbox, Box, pCloud, Koofr, Nextcloud**
y las nubes que admiten WebDAV, y los **servidores de la red local** que hablan SMB 2 o 3, como las
carpetas compartidas de Windows, Samba y los discos de red.

## Compilar

1. `mega/compilar-sdk.sh arm64-v8a` compila el SDK oficial de MEGA (una sola vez; tarda bastante).
   Necesita el NDK 27, cmake y swig.
2. `motor/compilar.sh arm64-v8a` compila el motor de las demás nubes, rclone (un par de minutos). Necesita Go y el NDK 27.
3. `./gradlew assembleRelease` (JDK 17 o posterior y SDK de Android 36).

GitHub Actions compila cada
cambio, lo prueba en una tablet simulada y guarda el APK como artefacto.

La clave `app/prototipo-debug.keystore` es solo de depuración y pública a propósito. No debe usarse
para publicar la aplicación.

## Código

- `ReglaArrastre.kt`: cuándo se copia, se mueve o se pregunta.
- `Arrastre.kt`: teclas y arrastre en curso, compartidos entre ventanas.
- `Pestanas.kt`: qué vistas y pestañas tiene una ventana, sin dependencias de Android. `Sesion.kt` las guarda.
- `Zona.kt`: una vista en pantalla. `BarraPestanas.kt`: sus pestañas, en cualquier borde.
- `Interfaz.kt`: qué se puede configurar de cada barra, sin dependencias de Android. `Cajon.kt` coloca
  cada barra y la esconde o la asoma.
- `PanelOpciones.kt`: el panel de opciones y sus niveles. `Pagina.kt`: las piezas de cada apartado.
  `PaginasOpciones.kt` y `PaginasControles.kt`: los apartados.
- `MenuPropio.kt`: qué puede llevar el menú contextual. `Favoritos.kt`: las carpetas favoritas.
- `Inicio.kt` y `PaginaInicio.kt`: la página de inicio. Las unidades abiertas en ella son otras `Zona` dentro de la suya. `Entradas.kt`: lo que comparte con el panel de navegación.
- `Previa.kt` y `PanelPrevia.kt`: la vista previa. `Recientes.kt` y `PanelRecientes.kt`: el historial.
- `Busqueda.kt`: qué se busca y los resultados, vistos como una carpeta más.
- `Busquedas.kt` y `ListaBusquedas.kt`: el historial de búsquedas.
- `AjusteVisor.kt`: los botones y los gestos del visor que se pueden elegir.
- `MiniaturasZip.kt`: las miniaturas guardadas de lo que hay en los ZIP.
- `Cache.kt`: lo que se guarda y se puede borrar desde «Caché».
- `Formas.kt`: la vista y el orden que recuerda cada carpeta.
- `Acceso.kt`: los accesos directos guardados como archivos.
- `Zip.kt`: los ZIP como carpetas de solo lectura, extraer y comprimir.
- `Aspecto.kt` e `IconoCarpeta.kt`: el color y el símbolo de cada carpeta.
- `WidgetCarpeta.kt`: el widget de una carpeta y su acceso directo. `AbrirDeFuera.kt`: lo que se pulsa en ellos, y elegir su carpeta.
- `Respaldo.kt`: las opciones escritas en un archivo.
- `Descripcion.kt`: el texto que sale al dejar quieto el ratón o el lápiz encima de algo.
- `Visor.kt` y `VentanaVisor.kt`: el visor de imágenes y vídeos. `LienzoVisor.kt`: sus gestos.
  `HojaVisor.kt`: cada foto o vídeo. `Encuadre.kt`: ampliar y mover, sin dependencias de Android. `Reproductor.kt`: lo que
  se le pide al motor de vídeo; `ReproductorMedia3.kt` es el que hay.
- `Controles.kt`: qué hace cada gesto y cada combinación de teclas.
- `Aviso.kt`: un texto breve que se cierra al tocarlo. `Mensaje.kt`: el que ofrece deshacer.
- `Apertura.kt`: abrir con otra aplicación, o explicar por qué no se puede. `TipoReal.kt`: qué hay en un archivo cuando su nombre no lo dice.
- `Compartir.kt`: entrega de archivos a otras aplicaciones.
- `Encargo.kt` y `BarraEncargo.kt`: al revés, la ventana que otra aplicación abre para adjuntar o para guardar lo que comparte.
- `ProveedorDocumentos.kt`: PiExplorer dentro del selector de archivos de Android.
- `MainActivity.kt`: una ventana. `ListaArchivos.kt` y `Cuadricula.kt`: las vistas y sus gestos.
- `Nombres.kt`: qué nombres sirven, y qué está oculto.
- `Seleccion.kt`, `Orden.kt`, `Historial.kt`, `Tipos.kt`: reglas sin dependencias de Android.
- `Tema.kt`: todos los colores. `Temas.kt`: los que se pueden elegir y los propios. `Fuentes.kt`: los estilos de letra de Android y las fuentes instaladas en el sistema.
- `Unidades.kt`: qué es una unidad, sea de la tablet o de la nube. Añadir otro servicio consiste en
  escribir otra `UnidadNube`.
- `Traslado.kt`: copiar y mover entre dos unidades cualesquiera, con los nombres repetidos. `Copiador.kt`:
  la copia comprobada de cada archivo dentro de la tablet.
- `Edicion.kt`: crear, renombrar, eliminar, restaurar y deshacer. Cada operación devuelve una lista de
  `Cambio`, y darle la vuelta produce otra: así funcionan deshacer y rehacer.
- `Papelera.kt`: cada unidad guarda la suya en la carpeta oculta `.piexplorer`, junto con las copias a medias.
- `Operaciones.kt`: las tareas en marcha, comunes a todas las ventanas, con pausa y preguntas.
- `BarraComandos.kt`, `BarraProgreso.kt`, `BarraDirecciones.kt`, `PanelNavegacion.kt`: cada barra es una pieza
  independiente, que se monta en horizontal o en vertical.
- `Pendientes.kt`: las copias que han fallado o se han interrumpido, hasta que se reintentan o se descartan.
- `Impresion.kt`: qué se puede imprimir, y las hojas de fotos, PDF y texto.
- `Cola.kt`: el orden de la música. `Audio.kt`: lo que suena, uno para toda la aplicación, con `MotorAudio.kt` y
  `Ecualizador.kt`. `ServicioAudio.kt`: sigue sin ventanas, con sus controles. `VentanaAudio.kt` y `BarraAudio.kt`: lo que se ve.
- `Lote.kt`: los nombres nuevos al cambiar muchos. `Espacio.kt`: qué ocupa el espacio y qué está repetido. `DialogoLote.kt` y `PanelEspacio.kt`: lo que se ve.
- `BrilloVisor.kt`: aclarar u oscurecer en el visor, sin cambiar el archivo.
- `ServicioTransferencias.kt`: mantiene las copias en marcha sin ninguna ventana a la vista.
- `mega/`: la cuenta de MEGA (`Mega.kt`), sus archivos (`UnidadMega.kt`) y la sesión cifrada
  (`CajaFuerte.kt`). La contraseña no se guarda.
- `nube/`: los servicios web de archivos. `Servicio.kt` dice qué debe saber hacer cada uno, `Drive.kt` es Google Drive,
  `UnidadServicio.kt` los convierte en unidades y `LlaveGoogle.kt` pide el permiso. Google reconoce la app por su nombre de
  paquete y su firma, que hay que registrar en su consola; no hay ninguna clave en el código.
- `nube/Copias.kt`: los archivos de una nube que se mantienen en el dispositivo y cómo se ponen al día en los dos sentidos.
  `UnidadConCopias.kt` los enseña y los abre sin conexión, y `SinConexion.kt` decide cuándo mirar, descargar y subir
- `motor/`: rclone, con solo las nubes que ofrece la app. `nube/Motor.kt` le da las órdenes, `Rclone.kt` lo convierte en un servicio más,
  `TipoNube.kt` dice qué pide cada nube, y `Nubes.kt` y `DialogoNube.kt` las añaden. OneDrive, Dropbox, Box y pCloud piden registrar la app;
  sus identificadores se escriben en la propia app y no están en el código. Los permisos se guardan cifrados.
- `red/`: los servidores de la red local (`Redes.kt`, `UnidadRed.kt`), cómo se encuentran (`Buscador.kt`) y el diálogo
  para añadirlos. La contraseña se guarda cifrada.
- `Pruebas.kt`: informe de resultados en la tablet.
- `herramientas/generar_icono_app.py`: dibuja el icono de la aplicación, a juego con el de PiWord.

## Componentes de otros autores

Todos con licencia permisiva y con su aviso dentro del APK: el SDK de MEGA (BSD de 2 cláusulas) y sus
dependencias (OpenSSL, curl, Crypto++, libsodium, SQLite, ICU, libuv…), la biblioteca estándar de Kotlin,
AndroidX ExifInterface, AndroidX Media3 (los vídeos del visor y la música) y Guava (Apache 2.0), smbj, asn-one, Commons IO y Commons Lang (Apache 2.0),
smbj-rpc (BSD de 3 cláusulas), Bouncy Castle, SLF4J y MBassador (MIT) para la red local,
rclone (MIT) y sus dependencias (MIT, BSD, Apache 2.0 y CC0) para las demás nubes,
play-services-auth para elegir la cuenta de Google (de Google: gratuita, pero no de código abierto), y los iconos de Lucide (ISC y MIT). El SDK se compila sin FreeImage, FFmpeg ni PDFium.
