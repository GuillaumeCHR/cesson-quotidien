"""Qualité de l'eau du robinet à Cesson-Sévigné : résultats du contrôle sanitaire de l'ARS Bretagne.

Source : « Résultats du contrôle sanitaire de l'eau distribuée commune par commune » (ministère chargé de la Santé,
data.gouv.fr, Licence Ouverte), mis à jour chaque mois. Hub'Eau publie les mêmes données, mais son API « qualité de
l'eau potable » est souvent saturée ; le fichier de data.gouv.fr, lui, est servi par un CDN.

Chaque archive annuelle par département pèse plus de 250 Mo : on n'en lit que les trois fichiers utiles (réseaux par
commune, prélèvements et résultats de l'Ille-et-Vilaine), par requêtes partielles (HTTP Range) dans le zip.

Cesson est desservie par deux réseaux (unités de distribution) : le nord et le sud de la commune. Pour chacun : le
dernier prélèvement fait à Cesson (à défaut, le dernier du réseau), avec la conclusion de l'ARS telle quelle, le bilan des 12 derniers mois, et quelques mesures
parlantes (nitrates, dureté, chlore, pesticides, PFAS, chlorates), chacune à sa dernière analyse.
"""

from __future__ import annotations

import csv
import io
import re
import struct
import zlib
from datetime import date, datetime, timedelta
from typing import Any

import httpx

from ..commun.collecteur import Collecteur, ErreurSource, ErreurValidation, obtenir
from ..commun.modele import Modele

INSEE = "35051"
DEPARTEMENT = "035"
URL_JEU = "https://www.data.gouv.fr/api/1/datasets/resultats-du-controle-sanitaire-de-leau-distribuee-commune-par-commune/"
URL_PAGE = "https://www.data.gouv.fr/datasets/resultats-du-controle-sanitaire-de-leau-distribuee-commune-par-commune"
DELAI_ZIP = httpx.Timeout(90.0, connect=15.0)

# Mesures retenues : code, libellé du paramètre dans les fichiers, nom affiché.
MESURES = [
    ("nitrates", "NITRATES (EN NO3)", "Nitrates"),
    ("durete", "TITRE HYDROTIMÉTRIQUE", "Dureté"),
    ("chlore", "CHLORE LIBRE", "Chlore libre"),
    ("pesticides", "TOTAL DES PESTICIDES ANALYSÉS", "Pesticides (total)"),
    ("pfas", "SOMME DE 20 PFAS", "PFAS (somme de 20)"),
    ("chlorates", "CHLORATES EN CAS DE TRAITEMENT POUVANT EN GÉNÉRER", "Chlorates"),
]
PARAMETRES = {libelle for _, libelle, _ in MESURES}


class Mesure(Modele):
    code: str  # nitrates, durete, chlore, pesticides, pfas, chlorates
    nom: str
    valeur: str  # telle que publiée : « 18,6 mg/L », « non détecté »
    nombre: float | None = None
    limite: str | None = None  # limite de qualité réglementaire, « 50 mg/L »
    date: date


class Secteur(Modele):
    quartier: str  # « Nord », « Sud »
    reseau: str  # code de l'unité de distribution
    nom_reseau: str
    exploitant: str | None = None
    dernier_prelevement: date
    lieu_prelevement: str | None = None  # commune du dernier prélèvement retenu, si ce n'est pas Cesson
    conforme: bool  # dernier prélèvement conforme aux limites de qualité (bactériologie et chimie)
    references_respectees: bool  # références de qualité (indicateurs, sans risque sanitaire direct)
    conclusion: str  # conclusion sanitaire de l'ARS, reprise telle quelle
    prelevements_12_mois: int
    non_conformes_12_mois: int
    mesures: list[Mesure] = []


class DonneesEauPotable(Modele):
    secteurs: list[Secteur]
    lien: str = URL_PAGE


# --- Lecture partielle d'un zip distant --------------------------------------------------------------------------


class ZipDistant:
    """Lit un fichier d'une archive zip en ligne sans la télécharger : répertoire central, puis le seul membre voulu."""

    def __init__(self, client: httpx.Client, url: str):
        self.client, self.url = client, url
        debut = self._plage(0, 0)
        taille_totale = int(debut.headers.get("content-range", "/0").rsplit("/", 1)[1])
        if not taille_totale:
            raise ErreurSource(f"{url} : lecture partielle (HTTP Range) non prise en charge")
        fin = self._plage(max(0, taille_totale - 65_536), taille_totale - 1).content
        i = fin.rfind(b"PK\x05\x06")
        if i < 0:
            raise ErreurValidation(f"{url} : fin de répertoire zip introuvable")
        taille_rep, debut_rep = struct.unpack("<II", fin[i + 12:i + 20])
        rep = self._plage(debut_rep, debut_rep + taille_rep - 1).content
        self.membres: dict[str, tuple[int, int, int]] = {}
        p = 0
        while p + 46 <= len(rep) and rep[p:p + 4] == b"PK\x01\x02":
            methode, = struct.unpack("<H", rep[p + 10:p + 12])
            taille_c, = struct.unpack("<I", rep[p + 20:p + 24])
            ln, le, lc = struct.unpack("<HHH", rep[p + 28:p + 34])
            entete, = struct.unpack("<I", rep[p + 42:p + 46])
            nom = rep[p + 46:p + 46 + ln].decode("utf-8", "replace")
            self.membres[nom] = (entete, taille_c, methode)
            p += 46 + ln + le + lc

    def _plage(self, debut: int, fin: int) -> httpx.Response:
        r = obtenir(self.client, self.url, headers={"Range": f"bytes={debut}-{fin}"}, delai=DELAI_ZIP)
        if r.status_code != 206:
            raise ErreurSource(f"{self.url} : lecture partielle refusée (HTTP {r.status_code})")
        return r

    def lire(self, nom: str) -> str:
        if nom not in self.membres:
            raise ErreurValidation(f"{nom} absent de l'archive")
        entete, taille_c, methode = self.membres[nom]
        ln, le = struct.unpack("<HH", self._plage(entete + 26, entete + 29).content)
        debut = entete + 30 + ln + le
        donnees = self._plage(debut, debut + taille_c - 1).content if taille_c else b""
        if methode == 8:
            donnees = zlib.decompress(donnees, -15)
        elif methode != 0:
            raise ErreurValidation(f"{nom} : compression {methode} non prise en charge")
        return donnees.decode("utf-8-sig")


# --- Collecteur ---------------------------------------------------------------------------------------------------


def _lignes(texte: str) -> list[dict[str, str]]:
    return list(csv.DictReader(io.StringIO(texte)))


def _nombre(texte: str) -> float | None:
    try:
        return float(texte)
    except (TypeError, ValueError):
        return None


def _propre(texte: str) -> str:
    return re.sub(r"\s+", " ", texte or "").strip()


def _valeur(rqana: str, unite: str) -> str:
    v = _propre(rqana)
    if v.upper().startswith("<SEUIL"):
        return "non détecté"
    if v.startswith("<"):
        return f"moins de {v[1:].strip()} {unite}".strip()
    return f"{v} {unite}".strip()


def _limite(texte: str) -> str | None:
    t = _propre(texte).removeprefix("<=").strip()
    return t or None


def _quartier(texte: str) -> str:
    t = _propre(texte).strip(" -")
    return t.capitalize() if t else "Toute la commune"


class CollecteurEauPotable(Collecteur[DonneesEauPotable]):
    module = "eau_potable"
    source = "Contrôle sanitaire de l'eau (ARS Bretagne, ministère chargé de la Santé)"
    licence = "Licence Ouverte 2.0"
    url_source = URL_PAGE
    fraicheur = timedelta(days=45)  # fichier mensuel, publié avec un ou deux mois de décalage
    modele_donnees = DonneesEauPotable

    def __init__(self, annee: int | None = None):
        self.annee = annee

    def telecharger(self, client: httpx.Client) -> Any:
        try:
            jeu = obtenir(client, URL_JEU).json()
        except ValueError as e:
            raise ErreurValidation(f"data.gouv.fr : réponse non JSON : {e}") from e
        urls = {r.get("title"): r.get("url") for r in jeu.get("resources", [])}
        annee = self.annee or date.today().year
        # L'année en cours et la précédente : 12 mois glissants, et rien de perdu en janvier.
        annees = [a for a in (annee, annee - 1) if urls.get(f"dis-{a}-dept.zip")]
        if not annees:
            raise ErreurValidation("data.gouv.fr : aucune archive dis-AAAA-dept.zip récente")
        brut: dict[str, Any] = {"communes": [], "prelevements": [], "resultats": []}
        reseaux: set[str] = set()
        for i, a in enumerate(annees):
            z = ZipDistant(client, urls[f"dis-{a}-dept.zip"])
            if i == 0:
                communes = [r for r in _lignes(z.lire(f"DIS_COM_UDI_{a}.txt")) if r.get("inseecommune") == INSEE]
                brut["communes"] = communes
                reseaux = {r["cdreseau"] for r in communes}
            plv = [r for r in _lignes(z.lire(f"DIS_PLV_{a}_{DEPARTEMENT}.txt")) if r.get("cdreseau") in reseaux]
            refs = {r["referenceprel"] for r in plv}
            brut["prelevements"] += plv
            brut["resultats"] += [r for r in _lignes(z.lire(f"DIS_RESULT_{a}_{DEPARTEMENT}.txt"))
                                  if r.get("referenceprel") in refs and r.get("libmajparametre", "").strip() in PARAMETRES]
        return brut

    def valider(self, brut: Any) -> None:
        if not brut.get("communes"):
            raise ErreurValidation(f"aucun réseau de distribution pour la commune {INSEE}")
        if not brut.get("prelevements"):
            raise ErreurValidation("aucun prélèvement pour les réseaux de Cesson")
        for cle in ("cdreseau", "referenceprel", "dateprel", "conclusionprel", "plvconformitebacterio"):
            if cle not in brut["prelevements"][0]:
                raise ErreurValidation(f"prélèvements : colonne {cle} absente")

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesEauPotable:
        prelevements = {p["referenceprel"]: p for p in brut["prelevements"]}
        secteurs = []
        for c in sorted(brut["communes"], key=lambda r: r["quartier"]):
            plv = sorted((p for p in prelevements.values() if p["cdreseau"] == c["cdreseau"]),
                         key=lambda p: (p["dateprel"], p.get("heureprel", "")))
            if not plv:
                continue
            # Le réseau sud est celui de Rennes : on retient le dernier prélèvement fait à Cesson, s'il y en a un
            # dans l'année, plutôt que le dernier du réseau, qui peut avoir été fait n'importe où dans Rennes.
            il_y_a_un_an = (maintenant - timedelta(days=365)).date().isoformat()
            a_cesson = [p for p in plv if p.get("inseecommuneprinc") == INSEE and p["dateprel"] >= il_y_a_un_an]
            dernier = (a_cesson or plv)[-1]
            lieu = None if dernier.get("inseecommuneprinc") == INSEE else _propre(dernier.get("nomcommuneprinc", "")).title() or None
            recents = [p for p in plv if p["dateprel"] >= il_y_a_un_an]

            def non_conforme(p):
                return "N" in (p["plvconformitebacterio"], p["plvconformitechimique"])

            mesures = []
            for code, libelle, nom in MESURES:
                analyses = sorted((r for r in brut["resultats"] if r["libmajparametre"].strip() == libelle
                                   and r["referenceprel"] in prelevements
                                   and prelevements[r["referenceprel"]]["cdreseau"] == c["cdreseau"]),
                                  key=lambda r: prelevements[r["referenceprel"]]["dateprel"])
                if not analyses:
                    continue
                # Comme pour la conclusion : une analyse faite à Cesson dans l'année, sinon la dernière du réseau.
                locales = [r for r in analyses if prelevements[r["referenceprel"]].get("inseecommuneprinc") == INSEE
                           and prelevements[r["referenceprel"]]["dateprel"] >= il_y_a_un_an]
                r = (locales or analyses)[-1]
                mesures.append(Mesure(
                    code=code, nom=nom, valeur=_valeur(r["rqana"], r["cdunitereferencesiseeaux"]),
                    nombre=_nombre(r.get("valtraduite")), limite=_limite(r.get("limitequal", "")),
                    date=date.fromisoformat(prelevements[r["referenceprel"]]["dateprel"]),
                ))
            secteurs.append(Secteur(
                quartier=_quartier(c["quartier"]),
                reseau=c["cdreseau"],
                nom_reseau=_propre(c["nomreseau"]),
                exploitant=_propre(dernier.get("distrlib", "")) or None,
                dernier_prelevement=date.fromisoformat(dernier["dateprel"]),
                lieu_prelevement=lieu,
                conforme=not non_conforme(dernier),
                references_respectees="N" not in (dernier["plvconformitereferencebact"], dernier["plvconformitereferencechim"]),
                conclusion=_propre(dernier["conclusionprel"]),
                prelevements_12_mois=len(recents),
                non_conformes_12_mois=sum(non_conforme(p) for p in recents),
                mesures=mesures,
            ))
        if not secteurs:
            raise ErreurValidation("aucun secteur avec un prélèvement")
        return DonneesEauPotable(secteurs=secteurs)
