"""Calendrier des élections et inscription sur les listes électorales, pour un électeur de métropole.

Source : les fiches de Service-Public.fr (Direction de l'information légale et administrative, Licence Ouverte),
dans leur version XML du « co-marquage », celle que l'État fournit aux sites des mairies :
- F1939 « Quelles sont les dates des prochaines élections ? » : le tableau de la métropole (élection, prochain vote,
  précédent vote), et les liens des téléservices (vérifier son inscription, s'inscrire, procuration) ;
- la fiche d'inscription du prochain scrutin, liée depuis F1939 (« Jusqu'à quelle date peut-on s'inscrire… »,
  F34240 pour la présidentielle de 2027) : date limite générale et date limite des cas particuliers.

Le prochain vote est publié en texte : « 18 avril et 2 mai 2027 » (jours exacts), « Mars 2028 », « 2029 ». On garde
les jours quand ils sont connus, sinon le mois ou l'année.
"""

from __future__ import annotations

import re
import xml.etree.ElementTree as ET
from datetime import date, datetime, timedelta
from typing import Any

import httpx

from ..commun.collecteur import Collecteur, ErreurValidation, obtenir
from ..commun.horaires import PARIS
from ..commun.modele import Modele

XML = "https://lecomarquage.service-public.gouv.fr/vdd/3.4/part/xml/{}.xml"
FICHE_CALENDRIER = "F1939"
PAGE = "https://www.service-public.gouv.fr/particuliers/vosdroits/{}"
PAGE_VILLE = "https://www.ville-cesson-sevigne.fr/elections/"
ECART_MAX_INSCRIPTION = timedelta(days=90)  # date limite d'inscription → 1er tour (6e vendredi avant, en pratique)

MOIS = {m: i for i, m in enumerate(["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août",
                                     "septembre", "octobre", "novembre", "décembre"], 1)}
_MOIS = "|".join(MOIS)
JOUR = re.compile(rf"\b(\d{{1,2}})\s*(?:er)?\s+({_MOIS})(?:\s+(\d{{4}}))?", re.I)
MOIS_ANNEE = re.compile(rf"\b({_MOIS})\s+(\d{{4}})\b", re.I)
ANNEE = re.compile(r"\b(20\d\d)\b")


class Election(Modele):
    nom: str  # « Élection présidentielle », « Élections régionales »
    prochain: str  # tel que publié : « 18 avril et 2 mai 2027 », « Mars 2028 », « 2029 »
    tours: list[date] = []  # jours de vote, quand ils sont fixés
    mois: int | None = None  # sinon, le mois prévu (1-12)…
    annee: int  # … et l'année
    precedent: str | None = None  # « Avril 2022 »


class Inscription(Modele):
    titre: str  # la question de la fiche
    date_limite: date  # cas général
    date_cas_particuliers: date | None = None  # 18 ans, déménagement, naturalisation… après la date limite
    lien: str


class Liens(Modele):
    situation: str  # vérifier son inscription et son bureau de vote
    inscription: str  # s'inscrire en ligne
    procuration: str
    calendrier: str  # la fiche F1939
    ville: str


class DonneesElections(Modele):
    elections: list[Election]  # à venir, dans l'ordre
    inscription: Inscription | None = None  # pour la première élection, quand la fiche est publiée
    liens: Liens


def texte(e: ET.Element | None) -> str:
    return "" if e is None else " ".join(" ".join(e.itertext()).split())


def _date(jour: str, mois: str, annee: str | int) -> date:
    return date(int(annee), MOIS[mois.lower()], int(jour))


def lire_prochain(prochain: str) -> tuple[list[date], int | None, int]:
    """« 18 avril et 2 mai 2027 » → ([18/04/2027, 02/05/2027], 4, 2027) ; « Mars 2028 » → ([], 3, 2028) ; « 2029 »."""
    annees = ANNEE.findall(prochain)
    if not annees:
        raise ErreurValidation(f"prochain vote sans année : {prochain!r}")
    derniere = annees[-1]
    jours = [_date(j, m, a or derniere) for j, m, a in JOUR.findall(prochain)]
    if jours:
        return sorted(jours), jours[0].month, jours[0].year
    m = MOIS_ANNEE.search(prochain)
    if m:
        return [], MOIS[m.group(1).lower()], int(m.group(2))
    return [], None, int(annees[0])


def tableau_metropole(racine: ET.Element) -> ET.Element:
    for chapitre in racine.iter("Chapitre"):
        if "métropole" in texte(chapitre.find("Titre")).lower():
            tableau = chapitre.find("Tableau")
            if tableau is not None:
                return tableau
    raise ErreurValidation("tableau des élections en métropole introuvable")


def lire_elections(racine: ET.Element) -> list[Election]:
    rangees = tableau_metropole(racine).findall("Rangée")
    entete = [texte(c).lower() for c in rangees[0]] if rangees else []
    if "prochain vote" not in entete:
        raise ErreurValidation(f"colonnes inattendues : {entete}")
    i_prochain = entete.index("prochain vote")
    i_precedent = entete.index("précédent vote") if "précédent vote" in entete else None
    elections = []
    for r in rangees[1:]:
        cellules = [texte(c) for c in r]
        if len(cellules) <= i_prochain or not cellules[0]:
            continue
        tours, mois, annee = lire_prochain(cellules[i_prochain])
        elections.append(Election(nom=cellules[0], prochain=cellules[i_prochain], tours=tours, mois=mois, annee=annee,
                                  precedent=cellules[i_precedent] if i_precedent is not None else None))
    return elections


def fiche_inscription(racine: ET.Element) -> str | None:
    """Identifiant de la fiche « Jusqu'à quelle date peut-on s'inscrire… » liée depuis F1939, s'il y en a une."""
    for q in racine.iter("QuestionReponse"):
        if texte(q).lower().replace("’", "'").startswith("jusqu'à quelle date peut-on s'inscrire"):
            return q.get("ID")
    return None


def lire_inscription(racine: ET.Element) -> Inscription:
    intro = texte(racine.find("Introduction"))
    m = re.search(rf"au plus tard le (\d{{1,2}})\s*(?:er)?\s+({_MOIS})\s+(\d{{4}})", intro, re.I)
    if not m:
        raise ErreurValidation(f"date limite d'inscription introuvable : {intro[:200]!r}")
    limite = _date(*m.groups())
    tout = texte(racine.find("Texte"))
    apres = [d for d in (_date(*g) for g in re.findall(rf"jusqu'au (\d{{1,2}})\s*(?:er)?\s+({_MOIS})\s+(\d{{4}})",
                                                       tout.replace("’", "'"), re.I)) if d > limite]
    titre = texte(racine.find("{http://purl.org/dc/elements/1.1/}title"))
    return Inscription(titre=titre, date_limite=limite, date_cas_particuliers=max(apres) if apres else None,
                       lien=racine.get("spUrl") or PAGE.format(racine.get("ID")))


def lire_liens(racine: ET.Element) -> Liens:
    urls = [s.get("URL") or "" for s in racine.iter("ServiceEnLigne")]

    def lien(motif: str, defaut: str) -> str:
        return next((u for u in urls if motif in u), defaut)

    return Liens(situation=lien("situation.elections", "https://situation.elections.interieur.gouv.fr/"),
                 inscription=lien("inscription.elections", "https://inscription.elections.interieur.gouv.fr"),
                 procuration=lien("maprocuration", "https://www.maprocuration.gouv.fr/"),
                 calendrier=PAGE.format(FICHE_CALENDRIER), ville=PAGE_VILLE)


def fin(e: Election) -> date:
    """Dernier jour possible du vote : le dernier tour, sinon la fin du mois ou de l'année prévus."""
    if e.tours:
        return e.tours[-1]
    if e.mois:
        return (date(e.annee + (e.mois == 12), e.mois % 12 + 1, 1)) - timedelta(days=1)
    return date(e.annee, 12, 31)


def debut(e: Election) -> date:
    return e.tours[0] if e.tours else date(e.annee, e.mois or 1, 1)


class CollecteurElections(Collecteur[DonneesElections]):
    module = "elections"
    source = "Service-Public.fr (Direction de l'information légale et administrative)"
    licence = "Licence Ouverte"
    url_source = PAGE.format(FICHE_CALENDRIER)
    fraicheur = timedelta(days=3)
    modele_donnees = DonneesElections

    def telecharger(self, client: httpx.Client) -> Any:
        calendrier = obtenir(client, XML.format(FICHE_CALENDRIER)).text
        try:
            ident = fiche_inscription(ET.fromstring(calendrier))
        except ET.ParseError as e:
            raise ErreurValidation(f"XML illisible : {e}") from e
        inscription = obtenir(client, XML.format(ident)).text if ident else None
        return {"calendrier": calendrier, "inscription": inscription}

    def valider(self, brut: Any) -> None:
        try:
            racine = ET.fromstring(brut["calendrier"])
            if brut.get("inscription"):
                lire_inscription(ET.fromstring(brut["inscription"]))
        except ET.ParseError as e:
            raise ErreurValidation(f"XML illisible : {e}") from e
        elections = lire_elections(racine)
        if len(elections) < 3 or not any("présidentielle" in e.nom.lower() for e in elections):
            raise ErreurValidation(f"tableau des élections incomplet : {[e.nom for e in elections]}")

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesElections:
        aujourdhui = maintenant.astimezone(PARIS).date()
        racine = ET.fromstring(brut["calendrier"])
        elections = sorted((e for e in lire_elections(racine) if fin(e) >= aujourdhui), key=lambda e: (debut(e), e.nom))
        inscription = lire_inscription(ET.fromstring(brut["inscription"])) if brut.get("inscription") else None
        # La fiche d'inscription vaut pour la prochaine élection : son 1er tour suit la date limite de peu.
        if inscription and not (elections and elections[0].tours
                                and timedelta(0) < elections[0].tours[0] - inscription.date_limite <= ECART_MAX_INSCRIPTION):
            inscription = None
        return DonneesElections(elections=elections, inscription=inscription, liens=lire_liens(racine))

    def valide_jusqu_a(self, donnees: DonneesElections, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=7)
