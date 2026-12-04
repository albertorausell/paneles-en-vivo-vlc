#!/usr/bin/env python3
"""Genera las tres capas del icono (full, fondo, fg) a 1024 para el navegador.

El diseno vive en un lienzo de 512 (viewBox) y se captura a 1024 (el doble), que
al reducirlo da tamanos pequenos mucho mas limpios.

  full.html  -> el icono entero, con su panel redondeado y la trama de puntos
  fondo.html -> solo el fondo, a sangre (sin esquinas redondeadas)
  fg.html    -> el dibujo en BLANCO sobre negro, sin fondo (de aqui sale el alfa
                por luminancia: ver generar.py)

El dibujo es el tren de cuadraditos (los mismos 15x15 con paso 17 que los puntos
de la tipografia Doto) y VLC debajo, en la composicion del icono C.
"""
import pathlib
import re

AQUI = pathlib.Path(__file__).parent
RAIZ = AQUI.parent.parent

# La tipografia, incrustada en base64 para que funcione con file://
fuente = re.search(r"src:url\(data:font/woff2;base64,([A-Za-z0-9+/=]+)\)",
                   (AQUI / "trenA.html").read_text()).group(1)

# El tren de cuadraditos: se saca de trenA.html (ya estaba dibujado ahi)
trenA = (AQUI / "trenA.html").read_text()
cuerpo_trenA = trenA[trenA.find("<svg"):]
CUADRADOS = re.findall(r'<rect x="[\d.]+" y="[\d.]+" width="15" height="15"/>', cuerpo_trenA)
assert len(CUADRADOS) > 100, "no he encontrado el tren de cuadraditos"

TREN = '<g fill="#%s">\n    ' + "\n    ".join(CUADRADOS) + "\n  </g>"
# El tren ocupa x 44..467 e y 68..270 (centro 255.5,169). Se pone al 67.4% para
# dejarlo del tamano que tenia en el icono C (285 px de ancho) y centrado en
# (256,175), que es donde caia en C.
TREN_T = 'transform="translate(83.8,61.1) scale(0.674)"'

CAB = """<!doctype html><html><head><meta charset="utf-8"><style>
@font-face { font-family:'Doto'; font-weight:400 900;
  src:url(data:font/woff2;base64,%s) format('woff2'); }
html,body{margin:0;background:#000} svg{display:block}
</style></head><body>
""" % fuente

DEFS = """  <defs>
    <pattern id="grid" width="7" height="7" patternUnits="userSpaceOnUse">
      <circle cx="3.5" cy="3.5" r="1.5" fill="#ff9d1f" opacity="0.18"/>
    </pattern>
    <filter id="glow" x="-30%%" y="-30%%" width="160%%" height="160%%">
      <feGaussianBlur stdDeviation="5" result="b"/>
      <feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge>
    </filter>
  </defs>
"""


def vlc(color, filtro=True):
    f = ' filter="url(#glow)"' if filtro else ""
    return ('  <text x="256" y="420" text-anchor="middle" font-family="Doto" font-weight="800"\n'
            '        font-size="150" fill="%s"%s textLength="300"\n'
            '        lengthAdjust="spacingAndGlyphs">VLC</text>' % (color, f))


def svg(relleno):
    return ('<svg width="1024" height="1024" viewBox="0 0 512 512" '
            'xmlns="http://www.w3.org/2000/svg">\n' + DEFS + relleno + '</svg>')


def escribe(nombre, contenido):
    (AQUI / nombre).write_text(CAB + contenido + "\n</body></html>")


# full: panel redondeado + trama + dibujo ambar
escribe("full.html", svg(
    '  <rect width="512" height="512" rx="112" fill="#0a0d10"/>\n'
    '  <rect width="512" height="512" rx="112" fill="url(#grid)"/>\n'
    '  <g %s>' % TREN_T + "\n    " + TREN % "ff9d1f" + "\n  </g>\n" + vlc("#ff9d1f")))

# fondo: igual pero a sangre (sin esquinas redondeadas), para el maskable
escribe("fondo.html", svg(
    '  <rect width="512" height="512" fill="#0a0d10"/>\n'
    '  <rect width="512" height="512" fill="url(#grid)"/>'))

# fg: el dibujo en blanco sobre negro, sin fondo
escribe("fg.html", svg(
    '  <g %s>' % TREN_T + "\n    " + TREN % "ffffff" + "\n  </g>\n" + vlc("#ffffff")))

print("escritos full.html, fondo.html y fg.html (%d cuadraditos)" % len(CUADRADOS))
