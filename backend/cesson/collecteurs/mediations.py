"""Médiations scolaires du Pont des Arts : spectacles, expositions et ateliers proposés aux classes.

Source : `saisie/mediations.yaml`, recopié des quatre « Guides des médiations » de la Ville (maternelle,
élémentaire, collège, lycée). Ces PDF n'ont pas de structure lisible et ne paraissent qu'une fois par an : on les
recopie chaque été plutôt que de les lire. Le backend publie les rendez-vous pas encore terminés, du plus proche au
plus lointain, et les liens des guides. Aucun appel réseau.
"""

from __future__ import annotations

from datetime import date, datetime, timedelta
from pathlib import Path
from typing import Any

import yaml

from ..commun.collecteur import Collecteur, ErreurValidation
from ..commun.horaires import PARIS
from ..commun.modele import Modele

SAISIE = Path(__file__).resolve().parents[2] / "saisie" / "mediations.yaml"
NIVEAUX = ("maternelle", "elementaire", "college", "lycee")
TYPES = ("Spectacle", "Exposition", "Atelier", "Parcours croisé", "Accueil mutualisé", "Semaine thématique")
ENTITES = ("Spectacle vivant", "Médiathèque", "Galerie Pictura", "École des arts")
CHAMPS = {"id", "titre", "type", "genre", "par", "entite", "niveaux", "classes", "du", "au", "seances", "horaires",
          "precision", "sans_date", "lieu", "tarif", "note", "a_confirmer"}


class Guide(Modele):
    niveau: str  # maternelle, elementaire, college, lycee
    lien: str  # PDF de la Ville


class RendezVous(Modele):
    id: str
    titre: str
    type: str  # Spectacle, Exposition, Atelier, Parcours croisé, Accueil mutualisé, Semaine thématique
    genre: str | None = None  # « Danse », « Théâtre d'objets »
    par: str | None = None  # compagnie, artiste
    entite: str  # Spectacle vivant, Médiathèque, Galerie Pictura, École des arts
    niveaux: list[str]
    classes: str  # en clair : « CP, CE1, CE2 », « Une classe, à partir de la 3e »
    du: date
    au: date
    seances: list[date] = []  # jours précis, quand le guide les donne
    horaires: str | None = None
    precision: str | None = None  # date vague : « Mi-novembre », « Premier semestre 2027 »
    sans_date: bool = False  # aucune date dans le guide : affiché en fin de liste
    lieu: str | None = None
    tarif: str | None = None
    note: str | None = None
    a_confirmer: str | None = None  # incohérence du guide, à vérifier auprès du Pont des Arts


class DonneesMediations(Modele):
    annee: str  # « 2026-2027 »
    page: str
    inscriptions: str
    guides: list[Guide]
    rendez_vous: list[RendezVous]  # pas encore terminés ; datés d'abord, par date de début


class CollecteurMediations(Collecteur[DonneesMediations]):
    module = "mediations"
    source = "Guides des médiations du Pont des Arts (Ville de Cesson-Sévigné), saisie manuelle"
    licence = "Informations publiques de la Ville ; les classes s'inscrivent auprès du Pont des Arts"
    url_source = "https://www.ville-cesson-sevigne.fr/les-mediations/"
    fraicheur = timedelta(days=2)
    modele_donnees = DonneesMediations

    def __init__(self, chemin: Path = SAISIE) -> None:
        self.chemin = chemin

    def telecharger(self, client: Any) -> Any:
        try:
            return yaml.safe_load(self.chemin.read_text(encoding="utf-8"))
        except (OSError, yaml.YAMLError) as e:
            raise ErreurValidation(f"{self.chemin.name} illisible : {e}") from e

    def valider(self, brut: Any) -> None:
        m = brut.get("mediations") if isinstance(brut, dict) else None
        if not isinstance(m, dict):
            raise ErreurValidation("clé « mediations » absente")
        if not isinstance(m.get("verifie_le"), date) or not m.get("annee") or not m.get("page"):
            raise ErreurValidation("annee, page et verifie_le (AAAA-MM-JJ) attendus")
        if sorted(g.get("niveau") for g in m.get("guides") or []) != sorted(NIVEAUX):
            raise ErreurValidation("un guide par niveau attendu")
        ids = set()
        for r in m.get("rendez_vous") or []:
            nom = r.get("id", "?")
            if inconnus := set(r) - CHAMPS:
                raise ErreurValidation(f"{nom} : champs inconnus {sorted(inconnus)}")
            if not all(r.get(k) for k in ("id", "titre", "type", "entite", "niveaux", "classes")):
                raise ErreurValidation(f"{nom} : rendez-vous incomplet")
            if nom in ids:
                raise ErreurValidation(f"{nom} : identifiant en double")
            ids.add(nom)
            if r["type"] not in TYPES or r["entite"] not in ENTITES or not set(r["niveaux"]) <= set(NIVEAUX):
                raise ErreurValidation(f"{nom} : type, entité ou niveau inconnu")
            if not isinstance(r.get("du"), date) or not isinstance(r.get("au"), date) or r["au"] < r["du"]:
                raise ErreurValidation(f"{nom} : du / au attendus (AAAA-MM-JJ), dans l'ordre")
            if any(not isinstance(s, date) or not r["du"] <= s <= r["au"] for s in r.get("seances") or []):
                raise ErreurValidation(f"{nom} : séance hors de la période")
        if not ids:
            raise ErreurValidation("aucun rendez-vous")

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesMediations:
        m = brut["mediations"]
        aujourdhui = maintenant.astimezone(PARIS).date()
        rdv = [RendezVous(**r) for r in m["rendez_vous"] if r["au"] >= aujourdhui]
        rdv.sort(key=lambda r: (r.sans_date, r.du, r.au, r.titre))
        return DonneesMediations(annee=str(m["annee"]), page=m["page"], inscriptions=m.get("inscriptions", ""),
                                 guides=[Guide(**g) for g in m["guides"]], rendez_vous=rdv)

    def valide_jusqu_a(self, donnees: DonneesMediations, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=2)
