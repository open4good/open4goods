"""Détourage des visuels de la maquette : images d'origine (fond blanc ou décor) -> WebP à fond transparent.

    python3 outils/detourage.py DOSSIER_DES_ORIGINAUX DOSSIER_DE_SORTIE

Les images d'origine ne sont pas au dépôt : ce sont les visuels de catégorie du site et la photo marchande du produit
d'exemple. Une nouvelle image garde le nom de sa catégorie ; ses coordonnées de découpe s'ajoutent ci-dessous.
Dépend de Pillow et de NumPy. Ensuite, `visuels.mjs` produit les trois tailles du site.
"""

import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

SOURCE, SORTIE = (Path(p) for p in sys.argv[1:3])


def enregistrer(image, nom, cote):
    """Recadre sur les pixels visibles, puis ramène le plus grand côté à `cote`."""
    visible = image.split()[3].point(lambda v: 255 if v > 14 else 0).getbbox()
    image = image.crop(visible)
    rapport = cote / max(image.size)
    taille = (round(image.width * rapport), round(image.height * rapport))
    image.resize(taille, Image.LANCZOS).save(
        SORTIE / f"{nom}.webp", quality=86, method=6
    )
    print(nom, taille)


def polygone(source, nom, points, cote):
    """Objet en perspective : contour donné à la main, bord adouci."""
    image = Image.open(SOURCE / f"{source}.webp").convert("RGB")
    masque = Image.new("L", (image.width * 2, image.height * 2), 0)
    ImageDraw.Draw(masque).polygon([(x * 2, y * 2) for x, y in points], fill=255)
    masque = masque.filter(ImageFilter.GaussianBlur(2)).resize(image.size, Image.LANCZOS)
    image.putalpha(masque)
    enregistrer(image, nom, cote)


def boite(source, nom, rectangle, cote=900):
    """Objet de face : rectangle à coins arrondis. Un détourage par couleur mangerait les portes blanches."""
    image = Image.open(SOURCE / f"{source}.webp").convert("RGB")
    masque = Image.new("L", image.size, 0)
    ImageDraw.Draw(masque).rounded_rectangle(rectangle, radius=8, fill=255)
    image.putalpha(masque.filter(ImageFilter.GaussianBlur(0.8)))
    enregistrer(image, nom, cote)


def remplissage(source, nom, cote):
    """Photo marchande sur fond uni : remplissage depuis les quatre coins, puis masque resserré."""
    image = Image.open(SOURCE / f"{source}.webp").convert("RGB")
    fond = image.copy()
    droite, bas = image.width - 1, image.height - 1
    for coin in [(0, 0), (droite, 0), (0, bas), (droite, bas)]:
        ImageDraw.floodfill(fond, coin, (255, 0, 255), thresh=9)
    objet = ~np.all(np.asarray(fond) == (255, 0, 255), axis=2)
    masque = Image.fromarray((objet * 255).astype("uint8"))
    masque = masque.filter(ImageFilter.GaussianBlur(7)).point(lambda v: 255 if v > 176 else 0)
    image.putalpha(masque.filter(ImageFilter.GaussianBlur(1.2)))
    enregistrer(image, nom, cote)


# Originaux déjà transparents : recadrage seul.
for source, nom in {
    "tv": "tv",
    "oven": "four",
    "smartphones": "telephone",
    "dishwasher": "lave-vaisselle",
    "washing-machine": "lave-linge",
    "wine-cooler": "cave",
}.items():
    enregistrer(Image.open(SOURCE / f"{source}.webp").convert("RGBA"), nom, 900)

boite("refrigerator", "frigo", (350, 91, 902, 1168))
boite("freezer", "congelateur", (414, 90, 840, 1166))

ECHELLE = 2.2261
polygone(
    "air-conditioner",
    "clim",
    [
        (x * ECHELLE, y * ECHELLE)
        for x, y in [
            (78.5, 172), (82, 166), (92, 161), (540, 94), (556, 92.5), (598, 103),
            (608, 108), (613, 117), (613, 302), (609, 309), (598, 311), (540, 315),
            (160, 334.5), (140, 332), (118, 322), (96, 307), (80, 291),
        ]
    ],
    1000,
)
remplissage("cecotec-17479210303214373643", "cecotec", 1100)
