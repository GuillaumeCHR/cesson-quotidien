"""Passages des food trucks à Cesson-Sévigné (HelloTrucks).

HelloTrucks a donné son accord le 14/12/2026 et ouvert une API pour partenaires. Elle demande une clé (en-tête
« X-API-Key »), lue dans le fichier désigné par CESSON_HELLOTRUCKS_IDENTIFIANTS (par défaut
/srv/cesson/secrets/hellotrucks.env, ligne « cle_api=… »). Deux appels par jour au plus, depuis le serveur seulement :
les téléphones lisent le JSON publié ici. Conditions : citer HelloTrucks, renvoyer vers la fiche de chaque camion (en
gardant le « utm_source » du lien), retirer un camion sur demande.

L'API décrit une semaine type (jour, heures, lieu). Depuis le 15/12/2026, elle donne aussi la date du prochain service
(« nextDate »), les absences saisies par les camions et le rythme de ceux qui ne viennent pas chaque semaine
(« periodicity »). Les camions oublient souvent leurs absences : on publie donc aussi les jours fériés à venir, pour que
l'app n'annonce pas les horaires habituels ces jours-là.

La photo de chaque camion (adresse donnée par l'API) est réduite et publiée dans public/food-trucks/ : les téléphones ne
contactent jamais HelloTrucks avant d'ouvrir une fiche. L'image générique d'une cuisine n'est pas reprise.
"""

from __future__ import annotations

import hashlib
import io
import logging
import math
import re
from datetime import date, datetime, timedelta
from pathlib import Path
from typing import Any
from zoneinfo import ZoneInfo

import httpx
from PIL import Image, ImageOps
from pydantic import Field

from ..commun.collecteur import Collecteur, ErreurSource, ErreurValidation, obtenir
from ..commun.feries import feries
from ..commun.modele import Coord, Lieu, Modele
from ..commun.publication import Publieur
from ..commun.sante import Sante
from ..commun.secrets import lire_secrets
from .accessibilite import adresse_courte

log = logging.getLogger(__name__)

API = "https://api-partners.hellotrucks.app/v1/slots/35/cesson-sevigne"
SITE = "https://hellotrucks.app/"
PARIS = ZoneInfo("Europe/Paris")
JOURS = {"lundi": 1, "mardi": 2, "mercredi": 3, "jeudi": 4, "vendredi": 5, "samedi": 6, "dimanche": 7}
HEURE = re.compile(r"([01]\d|2[0-3]):[0-5]\d")
CENTRE = Coord(lat=48.1213, lon=-1.603)
RAYON_KM = 10  # au-delà, les coordonnées sont fausses : le passage reste, sans distance
PASSAGES_MIN = 20  # 85 en décembre 2026 : en dessous, la réponse est tronquée ou son format a changé
SEMAINE_AFFICHEE = timedelta(days=6)  # l'app montre aujourd'hui et les six jours suivants
HORIZON_FERIES = timedelta(days=90)
DOSSIER_VIGNETTES = "food-trucks"
TAILLE_VIGNETTE = (264, 176)  # affichée en 88 × 58 dp
PHOTOS = SITE + "users/"  # les autres images sont celles, génériques, d'une cuisine


class Camion(Modele):
    id: str
    nom: str
    cuisines: list[str]
    lien: str  # fiche HelloTrucks
    mis_a_jour: date | None = None
    vignette: str | None = None  # chemin relatif aux données, « food-trucks/mon-camion-1a2b3c4d.jpg »


class Absence(Modele):
    debut: date
    fin: date | None = None  # dernier jour compris ; None : pas de retour annoncé


class Passage(Modele):
    """Passage habituel, chaque semaine sauf [periodicite]. [prochain] tient déjà compte des absences. [fin] avant [debut] : le service se termine après minuit."""

    camion: str  # Camion.id
    jour: int = Field(ge=1, le=7)  # 1 : lundi, 7 : dimanche
    debut: str  # « 11:30 », heure de Paris
    fin: str
    lieu: Lieu
    marche: bool = False  # place du Marché : l'app regroupe ces camions
    periodicite: str | None = None  # « en semaine paire » ; None : chaque semaine
    prochain: date | None = None  # date du service en cours ou du prochain, si HelloTrucks la donne
    absences: list[Absence] = []  # celles du camion qui concernent ce passage


class JourFerie(Modele):
    jour: date
    nom: str


class DonneesFoodTrucks(Modele):
    camions: list[Camion]  # par nom
    passages: list[Passage]  # par jour, puis heure de début
    jours_feries: list[JourFerie]


def _texte(valeur: Any) -> str:
    return " ".join(valeur.split()) if isinstance(valeur, str) else ""


def coord_plausible(lieu: dict[str, Any]) -> Coord | None:
    """Coordonnées du passage ; None si elles manquent ou tombent loin de Cesson."""
    lat, lon = lieu.get("lat"), lieu.get("lng")
    if any(isinstance(v, bool) or not isinstance(v, (int, float)) for v in (lat, lon)):
        return None
    km = math.hypot((lat - CENTRE.lat) * 111.2, (lon - CENTRE.lon) * 111.2 * math.cos(math.radians(CENTRE.lat)))
    return Coord(lat=round(lat, 6), lon=round(lon, 6)) if km <= RAYON_KM else None


def _date(valeur: Any) -> date | None:
    try:
        return date.fromisoformat(valeur[:10])
    except (TypeError, ValueError):
        return None


def _absences(companies: list[Any]) -> dict[str, list[tuple[Absence, set[str]]]]:
    """Absences par camion, avec les passages concernés (ensemble vide : tous)."""
    res: dict[str, list[tuple[Absence, set[str]]]] = {}
    for c in companies:
        if not isinstance(c, dict) or not isinstance(c.get("absences"), list):
            continue
        for a in c["absences"]:
            debut = _date(a.get("startDate")) if isinstance(a, dict) else None
            if debut is None or (a.get("endDate") and _date(a["endDate"]) is None):
                log.warning("food_trucks : absence illisible ignorée (%s)", c.get("slug"))
                continue
            res.setdefault(_texte(c.get("slug")), []).append(
                (Absence(debut=debut, fin=_date(a.get("endDate"))), {str(i) for i in a.get("slotIds") or []}))
    return res


def _camion(c: Any) -> Camion | None:
    if not isinstance(c, dict):
        return None
    ident, nom, lien = _texte(c.get("slug")), _texte(c.get("name")), c.get("url")
    if not ident or not nom or not isinstance(lien, str) or not lien.startswith(SITE):
        return None
    try:
        maj = datetime.fromisoformat(c["updatedAt"]).date()
    except (KeyError, TypeError, ValueError):
        maj = None
    cuisines = [_texte(x.get("label")) for x in c.get("cuisines") or [] if isinstance(x, dict)]
    return Camion(id=ident, nom=nom, cuisines=[x for x in cuisines if x], lien=lien, mis_a_jour=maj)


def _passage(s: Any, camions: dict[str, Camion], absences: dict[str, list[tuple[Absence, set[str]]]]) -> Passage | None:
    if not isinstance(s, dict) or not isinstance(s.get("place"), dict):
        return None
    jour = JOURS.get(_texte(s.get("dayLabel")).lower())
    debut, fin, lieu = s.get("start"), s.get("end"), s["place"]
    nom = _texte(lieu.get("label")).rstrip(".") or adresse_courte(lieu.get("address"))
    if (not s.get("id") or s.get("companySlug") not in camions or jour is None or not nom
            or not all(isinstance(h, str) and HEURE.fullmatch(h) for h in (debut, fin))):
        return None
    prochain = _date(s.get("nextDate"))
    if prochain and prochain.isoweekday() != jour:
        log.warning("food_trucks : prochaine date %s ignorée, ce n'est pas un %s", prochain, s["dayLabel"])
        prochain = None
    rythme = s.get("periodicity")
    return Passage(camion=s["companySlug"], jour=jour, debut=debut, fin=fin, marche=nom.lower() == "place du marché",
                   periodicite=(_texte(rythme.get("label")) or None) if isinstance(rythme, dict) else None, prochain=prochain,
                   absences=[a for a, ids in absences.get(s["companySlug"], []) if not ids or str(s["id"]) in ids],
                   lieu=Lieu(id=f"hellotrucks:{s['id']}", nom=nom, type="food_truck", coord=coord_plausible(lieu),
                             adresse=adresse_courte(lieu.get("address")), source="HelloTrucks"))


def vignette(octets: bytes) -> bytes:
    """Photo recadrée et réduite, en JPEG, sans ses métadonnées."""
    with Image.open(io.BytesIO(octets)) as im:
        rgba = ImageOps.fit(im.convert("RGBA"), TAILLE_VIGNETTE)
    fond = Image.new("RGB", TAILLE_VIGNETTE, "white")
    fond.paste(rgba, mask=rgba.getchannel("A"))
    sortie = io.BytesIO()
    fond.save(sortie, "JPEG", quality=82, optimize=True)
    return sortie.getvalue()


def lire(brut: dict[str, Any]) -> tuple[list[Camion], list[Passage]]:
    """Camions et passages exploitables ; un passage incomplet est écarté sans faire échouer la collecte."""
    camions = {c.id: c for c in map(_camion, brut["companies"]) if c}
    absences = _absences(brut["companies"])
    passages = [p for p in (_passage(s, camions, absences) for s in brut["slots"]) if p]
    ecartes = len(brut["slots"]) - len(passages)
    if ecartes:
        log.warning("food_trucks : %d passage(s) inexploitable(s) écarté(s)", ecartes)
    presents = {p.camion for p in passages}
    return (sorted((c for c in camions.values() if c.id in presents), key=lambda c: c.nom.casefold()),
            sorted(passages, key=lambda p: (p.jour, p.debut, p.fin, camions[p.camion].nom.casefold())))


def feries_a_venir(aujourdhui: date) -> list[JourFerie]:
    tous = feries(aujourdhui.year) | feries(aujourdhui.year + 1)
    return [JourFerie(jour=j, nom=n) for j, n in sorted(tous.items()) if aujourdhui <= j <= aujourdhui + HORIZON_FERIES]


class CollecteurFoodTrucks(Collecteur[DonneesFoodTrucks]):
    module = "food_trucks"
    source = "HelloTrucks"
    licence = "Données HelloTrucks, reprises avec son accord"
    url_source = "https://hellotrucks.app/35-cesson-sevigne?utm_source=cesson-app"
    fraicheur = timedelta(days=1)
    modele_donnees = DonneesFoodTrucks
    _public: Path | None = None

    def executer(self, publieur: Publieur, sante: Sante, client: httpx.Client | None = None,
                 maintenant: datetime | None = None):
        self._public = publieur.dossier  # vignettes publiées à côté des JSON
        return super().executer(publieur, sante, client, maintenant)

    def _vignettes(self, client: httpx.Client, brut: Any) -> dict[str, str]:
        """Télécharge (une fois par version) la photo de chaque camion ; efface celles qui ne servent plus."""
        if self._public is None:
            return {}
        dossier = self._public / DOSSIER_VIGNETTES
        res = {}
        for c in brut["companies"]:
            url, ident = (c.get("imageUrl"), c.get("slug")) if isinstance(c, dict) else (None, None)
            if not isinstance(url, str) or not url.startswith(PHOTOS) or not re.fullmatch(r"[a-z0-9-]+", ident or ""):
                continue
            # L'adresse change avec la photo (« ?v=114 ») : le nom du fichier aussi, pour les caches des téléphones.
            cible = dossier / f"{ident}-{hashlib.sha256(url.encode()).hexdigest()[:8]}.jpg"
            if not cible.exists():
                try:
                    octets = vignette(obtenir(client, url).content)
                except (ErreurSource, OSError, ValueError, Image.DecompressionBombError):
                    continue  # pas de vignette, le camion reste
                dossier.mkdir(parents=True, exist_ok=True)
                tmp = dossier / f".{cible.name}.tmp"
                tmp.write_bytes(octets)
                tmp.chmod(0o644)
                tmp.replace(cible)
            res[ident] = f"{DOSSIER_VIGNETTES}/{cible.name}"
        if dossier.is_dir():
            for f in dossier.glob("*.jpg"):
                if f"{DOSSIER_VIGNETTES}/{f.name}" not in res.values():
                    f.unlink(missing_ok=True)
        return res

    def telecharger(self, client: httpx.Client) -> Any:
        cle = lire_secrets("HelloTrucks", "CESSON_HELLOTRUCKS_IDENTIFIANTS", "hellotrucks.env", ("cle_api",))["cle_api"]
        r = obtenir(client, API, headers={"X-API-Key": cle, "Accept": "application/json"})
        try:
            brut = r.json()
        except ValueError as e:
            raise ErreurValidation(f"réponse non JSON : {e}") from e
        self.valider(brut)  # avant de toucher aux vignettes publiées
        return brut | {"vignettes": self._vignettes(client, brut)}

    def valider(self, brut: Any) -> None:
        if not isinstance(brut, dict) or not all(isinstance(brut.get(k), list) for k in ("companies", "slots")):
            raise ErreurValidation("champs « companies » et « slots » absents")
        n = len(lire(brut)[1])
        if n < PASSAGES_MIN or n < len(brut["slots"]) * 0.8:
            raise ErreurValidation(f"seulement {n} passage(s) exploitable(s) sur {len(brut['slots'])}")

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesFoodTrucks:
        camions, passages = lire(brut)
        aujourdhui = maintenant.astimezone(PARIS).date()
        # Aucun service dans la semaine affichée : retiré, aussi pour les versions de l'app qui ignorent ces dates.
        passages = [p for p in passages if p.prochain is None or p.prochain <= aujourdhui + SEMAINE_AFFICHEE]
        photos = brut.get("vignettes") or {}
        camions = [c.model_copy(update={"vignette": photos.get(c.id)}) for c in camions]
        return DonneesFoodTrucks(camions=camions, passages=passages,
                                 jours_feries=feries_a_venir(aujourdhui))

    def valide_jusqu_a(self, donnees: DonneesFoodTrucks, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=7)  # semaine type : elle reste utile si l'API tombe quelques jours
