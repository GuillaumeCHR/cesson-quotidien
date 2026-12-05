"""Génère la table des fêtes du jour pour l'app Android et la version web, à partir de fetes.tsv.

    python3 tools/ephemeride/generer_fetes.py

Vérifie que chaque jour de l'année (29 février compris) a exactement une ligne.
"""

import datetime
import json
from pathlib import Path

RACINE = Path(__file__).resolve().parents[2]
SOURCE = Path(__file__).with_name("fetes.tsv")
KOTLIN = RACINE / "android/environnement/src/main/java/com/yogistudio/cesson/environnement/FetesDuJour.kt"
JS = RACINE / "web/fetes.js"


def lire() -> list[tuple[str, list[str], str]]:
    lignes = []
    for brute in SOURCE.read_text(encoding="utf-8").splitlines():
        if not brute.strip() or brute.startswith("#"):
            continue
        jour, prenoms, evenement = (brute.split("\t") + ["", ""])[:3]
        lignes.append((jour, [p.strip() for p in prenoms.split(",") if p.strip()], evenement.strip()))
    attendus = [(datetime.date(2024, 1, 1) + datetime.timedelta(days=i)).strftime("%m-%d") for i in range(366)]
    if [j for j, _, _ in lignes] != attendus:
        manquants = sorted(set(attendus) - {j for j, _, _ in lignes})
        raise SystemExit(f"fetes.tsv incomplet ou dans le désordre (manquants : {manquants})")
    for jour, prenoms, evenement in lignes:
        if not prenoms and not evenement:
            raise SystemExit(f"{jour} : ni prénom ni événement")
    return lignes


def kotlin(lignes) -> str:
    def chaine(s: str) -> str:
        return json.dumps(s, ensure_ascii=False).replace("$", "\\$")

    corps = ",\n".join(
        f"    Fete({', '.join(chaine(p) for p in prenoms) and 'listOf(' + ', '.join(chaine(p) for p in prenoms) + ')' or 'emptyList()'}, "
        f"{chaine(evenement) if evenement else 'null'})"
        for _, prenoms, evenement in lignes
    )
    return (
        "// Fichier généré par tools/ephemeride/generer_fetes.py à partir de tools/ephemeride/fetes.tsv : ne pas modifier.\n"
        "package com.yogistudio.cesson.environnement\n\n"
        "/** Fêtes du calendrier usuel, du 1er janvier au 31 décembre, 29 février compris (366 jours). */\n"
        f"internal val FETES_DU_JOUR: List<Fete> = listOf(\n{corps},\n)\n"
    )


def js(lignes) -> str:
    table = ",\n".join(f"  [{json.dumps(prenoms, ensure_ascii=False)}, {json.dumps(evenement or None, ensure_ascii=False)}]"
                       for _, prenoms, evenement in lignes)
    return (
        "// Fichier généré par tools/ephemeride/generer_fetes.py à partir de tools/ephemeride/fetes.tsv : ne pas modifier.\n"
        "// Fêtes du calendrier usuel, du 1er janvier au 31 décembre, 29 février compris : [prénoms, événement].\n"
        f"export default [\n{table},\n];\n"
    )


if __name__ == "__main__":
    l = lire()
    KOTLIN.write_text(kotlin(l), encoding="utf-8")
    JS.write_text(js(l), encoding="utf-8")
    print(f"{len(l)} jours → {KOTLIN.relative_to(RACINE)}, {JS.relative_to(RACINE)}")
