"""Pictogrammes du widget Android (res/drawable) convertis pour celui d'iOS (Commun/Pictos.xcassets).

    python3 iosApp/outils/pictos.py

À relancer quand un ic_alerte_*, ic_meteo_* ou ic_soleil_* change. Les alertes sont teintées à l'affichage ; la météo et
le soleil gardent leurs couleurs.
"""
import json
import shutil
import xml.etree.ElementTree as ET
from pathlib import Path

RACINE = Path(__file__).resolve().parents[2]
SOURCES = RACINE / "android/app/src/main/res/drawable"
SORTIE = RACINE / "iosApp/Commun/Pictos.xcassets"
A = "{http://schemas.android.com/apk/res/android}"
INFO = {"author": "xcode", "version": 1}


def couleur(argb: str) -> str:
    assert argb.upper().startswith("#FF") and len(argb) == 9, argb  # opaque
    return "#" + argb[3:]


def convertir(e: ET.Element) -> str:
    a = {k.removeprefix(A): v for k, v in e.attrib.items()}
    if e.tag == "group":
        inconnus = a.keys() - {"scaleX", "scaleY", "translateX", "translateY"}
        assert not inconnus, inconnus
        return (f'<g transform="translate({a["translateX"]} {a["translateY"]}) scale({a["scaleX"]} {a["scaleY"]})">'
                + "".join(map(convertir, e)) + "</g>")
    assert e.tag == "path", e.tag
    s = f'<path d="{a["pathData"]}" fill="{couleur(a["fillColor"]) if "fillColor" in a else "none"}"'
    if "strokeColor" in a:
        s += (f' stroke="{couleur(a["strokeColor"])}" stroke-width="{a["strokeWidth"]}"'
              f' stroke-linecap="{a["strokeLineCap"]}" stroke-linejoin="{a["strokeLineJoin"]}"')
    return s + "/>"


shutil.rmtree(SORTIE, ignore_errors=True)
SORTIE.mkdir(parents=True)
(SORTIE / "Contents.json").write_text(json.dumps({"info": INFO}, indent=2) + "\n")
n = 0
for famille in ("alerte", "meteo", "soleil"):
    for source in sorted(SOURCES.glob(f"ic_{famille}_*.xml")):
        nom = source.stem.removeprefix("ic_")
        r = ET.parse(source).getroot()
        l, h = r.get(A + "viewportWidth"), r.get(A + "viewportHeight")
        dossier = SORTIE / f"{nom}.imageset"
        dossier.mkdir()
        (dossier / f"{nom}.svg").write_text(
            f'<svg xmlns="http://www.w3.org/2000/svg" width="{l}" height="{h}" viewBox="0 0 {l} {h}">'
            + "".join(map(convertir, r)) + "</svg>\n")
        (dossier / "Contents.json").write_text(json.dumps({
            "images": [{"filename": f"{nom}.svg", "idiom": "universal"}], "info": INFO,
            "properties": {"preserves-vector-representation": True,
                           "template-rendering-intent": "template" if famille == "alerte" else "original"},
        }, indent=2) + "\n")
        n += 1
print(f"{n} pictogrammes")
