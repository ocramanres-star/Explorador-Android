#!/usr/bin/env python3
"""Icono de PiExplorer (elegido por Ocram el 2026-12-24): carpeta con una π y tablet con la E, a juego con PiWord.

Genera, desde un único dibujo de 260x260:
- app/src/main/res/drawable/ic_launcher_frente.xml (primer plano del icono adaptativo)
- herramientas/icono-app.svg (icono completo, con las letras ya convertidas en trazados)

El color de fondo está en app/src/main/res/values/estilos.xml (icono_fondo).
Necesita fonttools y las fuentes DejaVu Sans Bold y DejaVu Sans Mono Bold.
"""
import math
import os

from fontTools.misc.transform import Identity
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.svgLib.path import parse_path
from fontTools.ttLib import TTFont

RAIZ = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SANS = TTFont("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf")
MONO = TTFont("/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf")
MORADO, OSCURO, BLANCO = "#7C3AED", "#4C1D95", "#FFFFFF"
CARPETA_DETRAS, CARPETA_DELANTE = "#E0A21B", "#FFCF57"

# Como en PiWord: el dibujo va ampliado un 8 % desde el centro, y la carpeta, girada 8 grados.
TODO = Identity.translate(130, 130).scale(1.08).translate(-130, -130)
CARPETA = TODO.translate(104, 112).rotate(-8 * math.pi / 180).translate(-104, -112)


def lapiz():
    return SVGPathPen(None, ntos=lambda v: f"{v:.2f}".rstrip("0").rstrip("."))


def trazado(d, t):
    p = lapiz()
    parse_path(d, TransformPen(p, t))
    return p.getCommands()


def letra(fuente, caracter, x, y, alto, t):
    """Letra centrada en x y apoyada en y."""
    glifo = fuente.getGlyphSet()[fuente.getBestCmap()[ord(caracter)]]
    s = alto / fuente["head"].unitsPerEm
    p = lapiz()
    glifo.draw(TransformPen(p, t.translate(x - glifo.width * s / 2, y).scale(s, -s)))
    return p.getCommands()


def redondeado(x, y, w, h, r):
    a = f"a{r} {r} 0 0 1"
    return f"M{x + r} {y}h{w - 2 * r}{a} {r} {r}v{h - 2 * r}{a} {-r} {r}h{-(w - 2 * r)}{a} {-r} {-r}v{-(h - 2 * r)}{a} {r} {-r}z"


def capas(t):
    """Capas (color, trazado), de atrás adelante."""
    carpeta, todo = t.transform(CARPETA), t.transform(TODO)
    detras = "M54 42h38a12 12 0 0 1 9 4l12 13h57a12 12 0 0 1 12 12v86a12 12 0 0 1-12 12H54a12 12 0 0 1-12-12V54a12 12 0 0 1 12-12z"
    return [
        (CARPETA_DETRAS, trazado(detras, carpeta)),
        (CARPETA_DELANTE, trazado(redondeado(42, 74, 140, 109, 12), carpeta)),
        (OSCURO, letra(MONO, "π", 97, 137, 86, carpeta)),
        (OSCURO, trazado(redondeado(111.5, 141.5, 127, 83, 16.5), todo)),
        (BLANCO, trazado(redondeado(120.5, 150.5, 109, 65, 7.5), todo)),
        (OSCURO, letra(SANS, "E", 175, 188, 40, todo)),
        (OSCURO, trazado("M170.5 210a4.5 4.5 0 1 1 9 0a4.5 4.5 0 1 1-9 0z", todo)),
    ]


# Android enseña 72 de los 108 dp y los recorta a su gusto: el dibujo entero tiene que caber en ese círculo.
android = Identity.translate(54, 54).scale(0.236).translate(-140, -128)
with open(os.path.join(RAIZ, "app/src/main/res/drawable/ic_launcher_frente.xml"), "w", encoding="utf-8") as f:
    f.write('<?xml version="1.0" encoding="utf-8"?>\n<!-- Generado por herramientas/generar_icono_app.py: no lo edites a mano. -->\n')
    f.write('<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp"\n    android:height="108dp"\n    android:viewportWidth="108"\n    android:viewportHeight="108">\n')
    for color, d in capas(android):
        f.write(f'    <path\n        android:fillColor="{color}"\n        android:pathData="{d}" />\n')
    f.write("</vector>\n")

with open(os.path.join(RAIZ, "herramientas/icono-app.svg"), "w", encoding="utf-8") as f:
    f.write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 260 260"><rect width="260" height="260" rx="58" fill="{MORADO}"/>\n')
    for color, d in capas(Identity):
        f.write(f'<path fill="{color}" d="{d}"/>\n')
    f.write("</svg>\n")
