#!/usr/bin/env python3
"""Icono de PiExplorer (elegido por Ocram el 2026-12-25): carpeta blanca con una π sobre fondo amarillo.

Todas las aplicaciones de la familia siguen la misma regla: fondo liso del color de la aplicación, su dibujo en
blanco y, dentro, una π del color del fondo.

Genera, desde un único dibujo de 108x108:
- app/src/main/res/drawable/ic_launcher_frente.xml (primer plano del icono adaptativo)
- herramientas/icono-app.svg (icono completo, con el contorno cuadrado de esquinas pequeñas)

El color de fondo está también en app/src/main/res/values/estilos.xml (icono_fondo).
Necesita fonttools y la fuente DejaVu Sans Mono Bold.
"""
import os

from fontTools.misc.transform import Identity
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

RAIZ = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MONO = TTFont("/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf")
FONDO, SOLAPA, BLANCO = "#FFB900", "#FFE3A0", "#FFFFFF"


def letra(caracter, x, y, alto):
    """Letra centrada en x y apoyada en y."""
    glifos = MONO.getGlyphSet()
    glifo = glifos[MONO.getBestCmap()[ord(caracter)]]
    s = alto / MONO["head"].unitsPerEm
    p = SVGPathPen(glifos, ntos=lambda v: f"{v:.2f}".rstrip("0").rstrip("."))
    glifo.draw(TransformPen(p, Identity.translate(x - glifo.width * s / 2, y).scale(s, -s)))
    return p.getCommands()


# Android enseña los 72 dp centrales y los recorta con la forma del fabricante. Capas de atrás adelante.
CAPAS = [
    (SOLAPA, "M34 34h13a4 4 0 0 1 3 1.3l4.2 4.7H74a4 4 0 0 1 4 4v26a4 4 0 0 1-4 4H34a4 4 0 0 1-4-4V38a4 4 0 0 1 4-4z"),
    (BLANCO, "M34 44H74a4 4 0 0 1 4 4v22.5a4 4 0 0 1-4 4H34a4 4 0 0 1-4-4V48a4 4 0 0 1 4-4z"),
    (FONDO, letra("π", 54, 70.3, 40)),
]

with open(os.path.join(RAIZ, "app/src/main/res/drawable/ic_launcher_frente.xml"), "w", encoding="utf-8") as f:
    f.write('<?xml version="1.0" encoding="utf-8"?>\n<!-- Generado por herramientas/generar_icono_app.py: no lo edites a mano. -->\n')
    f.write('<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp"\n    android:height="108dp"\n    android:viewportWidth="108"\n    android:viewportHeight="108">\n')
    for color, d in CAPAS:
        f.write(f'    <path\n        android:fillColor="{color}"\n        android:pathData="{d}" />\n')
    f.write("</vector>\n")

with open(os.path.join(RAIZ, "herramientas/icono-app.svg"), "w", encoding="utf-8") as f:
    f.write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72"><rect x="18" y="18" width="72" height="72" rx="9.4" fill="{FONDO}"/>\n')
    for color, d in CAPAS:
        f.write(f'<path fill="{color}" d="{d}"/>\n')
    f.write("</svg>\n")
