"""Enregistre une réponse d'un relais public de nudger.fr comme fixture de stub-front-api-etendu.mjs
(GOU-3623). Les relais renvoient le JSON de front-api, mais les `Set` Java y deviennent `{}` vides,
que le client généré ne relit pas (`new Set({})`, `{}.map`) : ces champs redeviennent des tableaux
vides. Les noms de champs concernés sont lus dans le client généré (frontend/shared/api-client).

Usage (depuis la racine du dépôt) :
  python3 -I docs/design/outils/enregistrer-fixture.py <route front-api> <url du relais> <fichier>
Exemple :
  python3 -I docs/design/outils/enregistrer-fixture.py /products/7333394145372 \
    "https://nudger.fr/api/products/7333394145372?include=base,identity,names,resources,scores,offers,eprel,attributes,timeline,datasources" \
    /tmp/fixtures/produit.json
"""
import json
import re
import sys
import urllib.request
from pathlib import Path

CLIENT = Path("frontend/shared/api-client")
MOTIF = re.compile(r"json\['(\w+)'\] as Array<any>\)\.map|new Set\(\(?json\['(\w+)'\]")


def champs_tableaux() -> set:
    champs = set()
    for fichier in CLIENT.rglob("*.ts"):
        for m in MOTIF.finditer(fichier.read_text(encoding="utf-8")):
            champs.add(m.group(1) or m.group(2))
    return champs


def reparer(valeur, champs):
    if isinstance(valeur, dict):
        return {k: ([] if k in champs and v == {} else reparer(v, champs)) for k, v in valeur.items()}
    if isinstance(valeur, list):
        return [reparer(v, champs) for v in valeur]
    return valeur


def main():
    route, url, sortie = sys.argv[1:4]
    requete = urllib.request.Request(url, headers={"accept": "application/json"})
    with urllib.request.urlopen(requete, timeout=30) as reponse:
        corps = json.load(reponse)
    Path(sortie).write_text(json.dumps({"route": route, "source": url, "body": reparer(corps, champs_tableaux())}))
    print(f"{route} <- {url}")


if __name__ == "__main__":
    main()
