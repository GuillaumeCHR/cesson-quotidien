"""Perturbations générales du trafic SNCF en Bretagne et vers Paris-Montparnasse (tempête, grève, panne…).

Source : le GTFS-RT national « service alerts » (ODbL, sans clé). Il mêle plusieurs centaines de messages, en six
langues : affluence, voitures hors quai, distributeurs en panne… On ne publie que le plus large de chaque zone :

- « bretagne » : il cite au moins un dixième des TER bretons du jour ou du lendemain ;
- « paris » : il cite au moins trois trains entre la Bretagne et Paris-Montparnasse, et les messages de ce genre
  touchent ensemble au moins un dixième de ceux du jour.

Le texte de la SNCF est donné tel quel : ni tri par train, ni lien avec la halte de Cesson ou les trains favoris.
C'est à chacun de vérifier son voyage.

L'épisode, daté par le serveur, permet une seule notification par perturbation : la SNCF republie souvent le même
message sous un autre identifiant.
"""

from __future__ import annotations

import html
import re
from datetime import datetime, timedelta
from pathlib import Path
from typing import Literal
from zoneinfo import ZoneInfo

import httpx
from google.transit import gtfs_realtime_pb2 as rt

from ..commun.collecteur import obtenir
from ..commun.modele import Modele
from ..commun.publication import ecrire_atomique

URL_ALERTES = "https://proxy.transport.data.gouv.fr/resource/sncf-gtfs-rt-service-alerts"
FICHIER = "trains_perturbations.json"
PARIS = ZoneInfo("Europe/Paris")
UIC_MONTPARNASSE = "87391003"
# Débuts de code des gares bretonnes (quelques gares de Loire-Atlantique s'y mêlent, sans effet sur les comptes).
PREFIXES_BRETAGNE = ("87471", "87473", "87474", "87476", "87334490")

RELECTURE = timedelta(minutes=4)  # le flux pèse 900 Ko : inutile de le relire toutes les 2 min
AGE_MAX = timedelta(minutes=30)  # flux en panne : au-delà, on ne dit plus rien
PAUSE_EPISODE = timedelta(hours=12)  # un message retiré puis remis dans ce délai reste le même épisode
TRES_LOIN = timedelta(days=366)  # la SNCF écrit « 2100 » quand elle ne connaît pas la fin
PART_MIN = 0.1
MIN_PARIS = 3

# Messages de confort, de service, ou travaux prévus de longue date (déjà dans les horaires).
SANS_RAPPORT = re.compile(r"affluence|complet\b|hors[ -]quai|positionnement|composition|équipement|distributeur|guichet"
                          r"|vente|restauration|\bbar\b|vélo|wi-?fi|\btravaux\b|opérations? programmées?", re.I)

Zone = Literal["bretagne", "paris"]
LIBELLES = {"bretagne": "Bretagne", "paris": "Bretagne – Paris-Montparnasse"}
OU = {"bretagne": "en Bretagne", "paris": "vers Paris"}
# Cause en un mot, pour la ligne en haut de la carte : la première trouvée dans le titre, sinon dans le texte.
CAUSES = [(nom, re.compile(motif, re.I)) for nom, motif in (
    ("Grève", r"\bgrèves?\b|mouvements? socia"), ("Tempête", r"\btemp[êe]te"), ("Neige et verglas", r"\bneige|verglas"),
    ("Inondations", r"inondation|\bcrues?\b"), ("Canicule", r"canicule|fortes? chaleurs?"),
    ("Intempéries", r"intempérie|orage|rafale|vents? violent|précipitation|météo|climatique"),
    ("Incendie", r"incendie"), ("Accident", r"accident|collision|heurt"), ("Malveillance", r"malveillan|vandalisme|vol de câble"),
    ("Panne", r"\bpannes?\b|défaillance|dérangement|avarie"))]
URLS = {"bretagne": "https://www.ter.sncf.com/bretagne", "paris": "https://www.sncf-connect.com/"}


class Perturbation(Modele):
    zone: Zone
    libelle: str  # « Bretagne » : les titres de la SNCF (« Train supprimé ») ne disent pas toujours où
    resume: str  # « Tempête : trains perturbés en Bretagne », le titre de la notification
    titre: str  # de la SNCF
    texte: str  # de la SNCF, en français, sans mise en forme
    episode: str  # « 2026-12-31|bretagne » : une notification chacun
    url: str


class Alerte(Modele):
    """Message en cours, avec les trains suivis qu'il cite (gardé dans l'état, pas publié tel quel)."""
    titre: str
    texte: str
    numeros: list[str]


class Releve(Modele):
    lu_le: datetime
    alertes: list[Alerte] = []
    episodes: dict[str, dict[str, str]] = {}  # zone -> {"id": …, "vu_le": …}


# --- Lecture du flux ------------------------------------------------------------------------------

def texte_simple(brut: str) -> str:
    """HTML de la SNCF -> texte : balises, entités et blancs en trop retirés."""
    t = html.unescape(re.sub(r"<[^>]*>", " ", html.unescape(brut)))
    t = re.sub(r"\s+", " ", t.replace("\u200b", ""))
    return re.sub(r" ([.,)])", r"\1", t).strip()


def en_francais(champ: rt.TranslatedString) -> str:
    """La version française ; un texte sans langue indiquée est pris tel quel."""
    for voulue in ("fr", ""):
        for t in champ.translation:
            if t.language.lower()[:2] == voulue:
                return texte_simple(t.text)
    return ""


def en_cours(a: rt.Alert, maintenant: datetime) -> bool:
    """Le message vaut maintenant ou dans les 24 h (sans période : toujours)."""
    t, demain = maintenant.timestamp(), (maintenant + timedelta(hours=24)).timestamp()
    return not a.active_period or any(p.start <= demain and (p.end == 0 or p.end >= t) for p in a.active_period)


def lire_alertes(flux: rt.FeedMessage, suivis: set[str], maintenant: datetime) -> list[Alerte]:
    """Perturbations en cours qui citent au moins un train de [suivis] (seuls gardés)."""
    from .trains import numero_train
    alertes = []
    for e in flux.entity:
        if not e.HasField("alert") or e.alert.cause == rt.Alert.MAINTENANCE or not en_cours(e.alert, maintenant):
            continue
        numeros = {numero_train(i.trip.trip_id) for i in e.alert.informed_entity if i.trip.trip_id} & suivis
        titre, texte = en_francais(e.alert.header_text), en_francais(e.alert.description_text)
        if numeros and (titre or texte) and not SANS_RAPPORT.search(titre):
            titre = titre.lstrip("⚠\ufe0f ")  # les cartes ont déjà leur symbole
            alertes.append(Alerte(titre=titre or "Info trafic", texte=texte, numeros=sorted(numeros)))
    return alertes


# --- Ce qui est publié ----------------------------------------------------------------------------

def choisir(releve: Releve, axes: dict[str, dict[str, list[str]]], maintenant: datetime) -> list[Perturbation]:
    """Le message le plus large de chaque zone. [axes] : jour -> zone -> numéros des trains du jour.

    Met à jour les épisodes de [releve]."""
    jour = maintenant.astimezone(PARIS).date()
    trafics = [axes.get((jour + timedelta(days=i)).strftime("%Y%m%d"), {}) for i in (0, 1)]

    def cites(numeros: set[str], zone: str) -> int:
        return max(len(numeros & set(t.get(zone, []))) for t in trafics)

    def large(numeros: set[str], zone: str) -> bool:
        return any(t.get(zone) and len(numeros & set(t[zone])) >= PART_MIN * len(t[zone]) for t in trafics)

    resultat = []
    for zone in ("bretagne", "paris"):
        if zone == "bretagne":
            retenues = [a for a in releve.alertes if large(set(a.numeros), zone)]
        else:  # les TGV d'une même perturbation sont souvent répartis entre plusieurs messages
            retenues = [a for a in releve.alertes if cites(set(a.numeros), zone) >= MIN_PARIS]
            if not large({n for a in retenues for n in a.numeros}, zone):
                retenues = []
        if retenues:
            a = max(retenues, key=lambda a: cites(set(a.numeros), zone))
            resultat.append(Perturbation(zone=zone, libelle=LIBELLES[zone], resume="", titre=a.titre, texte=a.texte,
                                         episode=_episode(releve, zone, maintenant), url=URLS[zone]))
            resultat[-1] = resultat[-1].model_copy(update={"resume": resumer(resultat[-1:])})
    return resultat


def causes(titre: str, texte: str) -> list[str]:
    """La cause du message en un mot, ou rien si la SNCF ne la dit pas."""
    return [nom for t in (titre, texte) for nom, motif in CAUSES if motif.search(t)][:1]


def resumer(perturbations: list[Perturbation]) -> str | None:
    """Toutes les perturbations en une ligne : « Tempête : trains perturbés en Bretagne et vers Paris »."""
    if not perturbations:
        return None
    noms = list(dict.fromkeys(c for p in perturbations for c in causes(p.titre, p.texte)))
    if len(noms) > 1 and {"Tempête", "Neige et verglas", "Inondations"} & set(noms):
        noms = [n for n in noms if n != "Intempéries"]  # déjà dit, en plus précis
    texte = "trains perturbés " + " et ".join(OU[p.zone] for p in perturbations)
    return f"{', '.join([noms[0], *(n.lower() for n in noms[1:])])} : {texte}" if noms else texte[0].upper() + texte[1:]


def _episode(releve: Releve, zone: str, maintenant: datetime) -> str:
    connu = releve.episodes.get(zone)
    if connu is None or maintenant - datetime.fromisoformat(connu["vu_le"]) > PAUSE_EPISODE:
        connu = {"id": f"{maintenant.astimezone(PARIS).date()}|{zone}"}
    releve.episodes[zone] = {"id": connu["id"], "vu_le": maintenant.isoformat()}
    return connu["id"]


# --- État -----------------------------------------------------------------------------------------

def lire_releve(dossier_etat: Path | None) -> Releve | None:
    if dossier_etat is None:
        return None
    try:
        return Releve.model_validate_json((dossier_etat / FICHIER).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None


def enregistrer(dossier_etat: Path | None, releve: Releve) -> None:
    if dossier_etat is not None:
        ecrire_atomique(dossier_etat / FICHIER, releve.model_dump_json() + "\n")


def relever(client: httpx.Client, dossier_etat: Path | None, suivis: set[str], maintenant: datetime) -> Releve | None:
    """Relit le flux s'il le faut. En panne : le dernier relevé, tant qu'il est assez récent, sinon None."""
    from .trains import decoder_rt
    ancien = lire_releve(dossier_etat)
    if ancien is not None and timedelta(0) <= maintenant - ancien.lu_le < RELECTURE:
        return ancien
    try:
        flux = decoder_rt(obtenir(client, URL_ALERTES).content)
        return Releve(lu_le=maintenant, alertes=lire_alertes(flux, suivis, maintenant),
                      episodes=ancien.episodes if ancien else {})
    except Exception:  # les trains passent avant leurs messages
        return ancien if ancien is not None and maintenant - ancien.lu_le <= AGE_MAX else None


def axes_du_gtfs(arrets: dict[str, set[str]], dates: dict[str, set[str]]) -> dict[str, dict[str, list[str]]]:
    """Numéros des trains bretons et des trains Bretagne – Montparnasse, par jour. [arrets] : voyage -> codes UIC des
    gares bretonnes et de Montparnasse desservies ; [dates] : voyage -> jours de circulation."""
    from .trains import numero_train
    axes: dict[str, dict[str, set[str]]] = {}
    for voyage, gares in arrets.items():
        numero = numero_train(voyage)
        if numero is None or len(gares) < 2:
            continue
        zone = "paris" if UIC_MONTPARNASSE in gares else "bretagne"
        for jour in dates.get(voyage, ()):
            axes.setdefault(jour, {}).setdefault(zone, set()).add(numero)
    return {j: {z: sorted(n) for z, n in sorted(zones.items())} for j, zones in sorted(axes.items())}
