#!/usr/bin/env python3
"""Monta todas las salidas del icono a partir de las tres capas a 1024.

Entradas (las captura el navegador desde full.html / fondo.html / fg.html):
  full-1024.png   el icono entero, panel redondeado y trama
  fondo-1024.png  solo el fondo, a sangre
  fg-1024.png     el dibujo en blanco sobre negro

Salidas: el icono de Play, el clasico y el redondo del lanzador, la capa de
primer plano del adaptativo, los maskable de la web y los iconos web.

DOS ESCALAS DISTINTAS, y aqui esta la trampa que costo una pasada:

  * El icono ADAPTATIVO de Android no ensena el lienzo entero: el lanzador
    recorta con una mascara y la zona que se ve siempre es la de 72 dp de los
    108 dp del lienzo, o sea un circulo de radio 0.333*lado. Si el dibujo se
    escala a 0.5*lado (el circulo del lienzo completo) el lanzador le corta las
    puntas. Medido sobre el icono anterior: la capa estaba a 0.48 y en el movil
    se veia cortada por los cuatro costados.
  * El maskable de la web (PWA) si usa la zona segura del 80%, radio 0.4*lado.
"""
import io
import math
import pathlib

from PIL import Image, ImageDraw

AQUI = pathlib.Path(__file__).parent
RAIZ = AQUI.parent.parent
ASSETS = RAIZ / "app/src/main/assets"
RES = RAIZ / "app/src/main/res"
FICHA = RAIZ / "ficha"
TMP = pathlib.Path("/home/hermesdev/.hermes/cache/scratch")

AMBAR = (255, 157, 31)
SEGURO_ADAPTATIVO = 0.32   # radio del dibujo, con un pelo de margen sobre 0.333
SEGURO_MASKABLE = 0.40     # radio del dibujo sobre el fondo a sangre

full = Image.open(TMP / "full-1024.png").convert("RGB")
fondo = Image.open(TMP / "fondo-1024.png").convert("RGB")
lum = Image.open(TMP / "fg-1024.png").convert("L")


def reduce(im, lado):
    return im.resize((lado, lado), Image.LANCZOS)


def capa_dibujo(lado, fraccion):
    """El dibujo ambar con alfa, escalado para caber en un circulo de radio
    `fraccion*lado` y centrado en un lienzo transparente de `lado`."""
    # distancia maxima del contenido al centro, en el lienzo de 1024
    px = lum.load()
    w, h = lum.size
    cx = cy = (w - 1) / 2
    peor = 0.0
    for y in range(h):
        for x in range(w):
            if px[x, y] > 40:
                d = math.hypot(x - cx, y - cy)
                if d > peor:
                    peor = d
    escala = (fraccion * lado) / peor
    lado_dibujo = max(1, int(round(1024 * escala)))
    chico = lum.resize((lado_dibujo, lado_dibujo), Image.Resampling.LANCZOS)
    alfa = Image.new("L", (lado, lado), 0)
    alfa.paste(chico, ((lado - lado_dibujo) // 2, (lado - lado_dibujo) // 2))
    capa = Image.new("RGBA", (lado, lado), (AMBAR[0], AMBAR[1], AMBAR[2], 0))
    capa.putalpha(alfa)                       # el brillo hace de alfa
    return capa, peor, escala


def mascara_circulo(im):
    lado = im.size[0]
    m = Image.new("L", im.size, 0)
    ImageDraw.Draw(m).ellipse((0, 0, lado - 1, lado - 1), fill=255)
    o = Image.new("RGBA", im.size, (0, 0, 0, 0))
    o.paste(im.convert("RGBA"), (0, 0), m)
    return o


# ---------- el icono de Play: a sangre, sin marco negro ----------------------
# El panel con esquinas redondeadas deja un marco negro alrededor del dibujo. En
# la ficha no hace falta: Google ya le pone sus propias esquinas al icono, asi
# que se sirve el fondo a sangre (el panel ocupa todo el cuadrado) con el dibujo
# a la misma escala. El de Play va en RGBA: Google pide un PNG de 32 bits.
capa_sangre = Image.new("RGBA", (1024, 1024), (AMBAR[0], AMBAR[1], AMBAR[2], 0))
capa_sangre.putalpha(lum)
play = Image.alpha_composite(fondo.convert("RGBA"), capa_sangre).convert("RGB")
play.resize((512, 512), Image.Resampling.LANCZOS).convert("RGBA").save(FICHA / "icono-512.png")

# ---------- los clasicos del lanzador (el diseno entero) ----------------------
for dens, lado in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
    d = RES / ("mipmap-" + dens)
    reduce(full, lado).save(d / "ic_launcher.png")
    mascara_circulo(reduce(full, lado)).save(d / "ic_launcher_round.png")

# ---------- la capa de primer plano del adaptativo (sin fondo, con alfa) ------
for dens, lado in (("mdpi", 108), ("hdpi", 162), ("xhdpi", 216), ("xxhdpi", 324), ("xxxhdpi", 432)):
    capa, peor, escala = capa_dibujo(lado, SEGURO_ADAPTATIVO)
    capa.save(RES / ("mipmap-" + dens) / "ic_launcher_foreground.png")
print("adaptativo: contenido a %.1f px del centro en el lienzo de 1024, escala %.3f"
      % (peor, escala))

# ---------- los maskable de la web (fondo a sangre + dibujo al 80%) -----------
for lado in (192, 512):
    base = reduce(fondo, lado).convert("RGBA")
    capa, _, _ = capa_dibujo(lado, SEGURO_MASKABLE)
    Image.alpha_composite(base, capa).convert("RGB").save(ASSETS / ("icon-maskable-%d.png" % lado))

# ---------- los iconos web ----------------------------------------------------
for lado in (16, 32, 48, 64, 128, 192, 256, 512):
    reduce(full, lado).save(ASSETS / ("icon-%d.png" % lado))
for nombre in ("apple-touch-icon.png", "apple-touch-icon-180.png"):
    reduce(full, 180).save(ASSETS / nombre)
ico = reduce(full, 256)
ico.save(ASSETS / "favicon.ico",
         sizes=[(16, 16), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])

# ---------- comprobacion: que el dibujo quepa donde tiene que quedar ----------
def radio_contenido(im, umbral=40):
    im = im.convert("RGBA")
    w, h = im.size
    px = im.load()
    peor = 0.0
    for y in range(h):
        for x in range(w):
            if px[x, y][3] > umbral:
                d = math.hypot(x - (w - 1) / 2, y - (h - 1) / 2)
                if d > peor:
                    peor = d
    return peor

fg432 = Image.open(RES / "mipmap-xxxhdpi/ic_launcher_foreground.png")
r = radio_contenido(fg432)
print("capa de primer plano a 432: radio %.1f -> %.3f*lado (el lanzador corta a 0.333) %s"
      % (r, r / 432, "CABE" if r / 432 <= 0.3335 else "SE SALE"))
for f in ("icon-maskable-512.png", "icon-512.png"):
    im = Image.open(ASSETS / f)
    print("%-24s %s" % (f, im.size))
