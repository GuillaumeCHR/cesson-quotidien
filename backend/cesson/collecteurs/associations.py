"""Annuaire des associations de Cesson-Sévigné.

Source : l'annuaire de la Ville, hébergé par mademande.fr. La page publique le lit sur une API de recherche, avec
l'accès « invité » qu'elle envoie à tout visiteur ; on fait la même requête.

On ne garde que ce qui décrit l'association : nom, activité, public, présentation, site web et logo. Le nom du
contact, son téléphone et son courriel (souvent des coordonnées personnelles de bénévoles) sont écartés dès la
lecture : ils ne sont ni stockés ni publiés. Pour joindre une association, l'app renvoie à son site, sinon à
l'annuaire de la Ville.

Les logos sont réduits (128 px) et publiés par le Pi dans public/logos-associations/ : les téléphones ne contactent
pas l'annuaire.
"""

from __future__ import annotations

import io
import logging
import re
from datetime import datetime, timedelta
from pathlib import Path
from typing import Any

import httpx
from PIL import Image

from ..commun.collecteur import Collecteur, ErreurSource, ErreurValidation, obtenir
from ..commun.modele import Modele
from ..commun.publication import Publieur
from ..commun.sante import Sante

log = logging.getLogger(__name__)

HOTE = "https://cesson-sevigne.mademande.fr"
RECHERCHE = HOTE + "/annuaire-associations/api/tenants/cessonsevigne/ui/associations/search"
PAGE = HOTE + "/annuaire-associations/ui/#/cessonsevigne/associations?villesHidden=true&quartiersHidden=true"
ACCES_INVITE = ("guest", "guest")  # celui de la page publique, pour tout visiteur
TAILLE_MAX = 1000  # l'annuaire en compte une centaine
MINIMUM = 50  # en deçà, la réponse est suspecte : on garde le fichier précédent
DOSSIER_LOGOS = "logos-associations"
COTE_LOGO = 128


class Association(Modele):
    id: str  # référence de l'annuaire
    nom: str
    activites: list[str]  # « karaté », « danses de salon »
    publics: list[str]  # « Adultes », « Enfants - Adolescents », « Jeunes enfants (- 5 ans) »
    presentation: str | None = None
    site: str | None = None
    logo: str | None = None  # chemin relatif à la racine des données : logos-associations/w4F7keZx5.png
    mis_a_jour: str  # date de la dernière modification de la fiche, AAAA-MM-JJ


class DonneesAssociations(Modele):
    associations: list[Association]  # par nom
    publics: list[str]  # tous les publics, adultes d'abord
    annuaire: str


def propre(t: str | None) -> str | None:
    """Espaces et guillemets parasites retirés ; None si vide."""
    if not t:
        return None
    t = "\n".join(" ".join(l.split()) for l in t.replace("\r", "").split("\n"))
    t = re.sub(r"\n{3,}", "\n\n", t).strip().strip('"«» ').strip()
    return t or None


COURRIEL = re.compile(r"[\w.+-]+@[\w-]+(?:\.[\w-]+)+")
TELEPHONE = re.compile(r"(?:\+33\s?|\b0)[1-9](?:[\s.-]?\d{2}){4}\b")


def sans_coordonnees(t: str | None) -> str | None:
    """Une présentation ne publie ni courriel ni téléphone, même s'ils y sont écrits."""
    if not t:
        return t
    return propre(TELEPHONE.sub("(téléphone sur l'annuaire)", COURRIEL.sub("(courriel sur l'annuaire)", t)))


def site_web(s: str | None) -> str | None:
    s = (s or "").strip()
    if not s or " " in s or "@" in s.split("/")[0]:
        return None
    return s if s.startswith(("http://", "https://")) else "https://" + s


def nom_affiche(nom: str) -> str:
    """« CESSON DANSE » reste tel quel ; seuls les guillemets et les espaces sont nettoyés."""
    return propre(nom) or nom


class CollecteurAssociations(Collecteur[DonneesAssociations]):
    module = "associations"
    source = "Annuaire des associations de la Ville de Cesson-Sévigné (mademande.fr)"
    licence = "Informations publiées par la Ville"
    url_source = PAGE
    fraicheur = timedelta(days=10)
    modele_donnees = DonneesAssociations

    def executer(self, publieur: Publieur, sante: Sante, client: httpx.Client | None = None,
                 maintenant: datetime | None = None):
        self._public = publieur.dossier  # logos publiés à côté du fichier
        return super().executer(publieur, sante, client, maintenant)

    def telecharger(self, client: httpx.Client) -> Any:
        r = client.post(RECHERCHE, json={"size": TAILLE_MAX, "from": 0}, auth=ACCES_INVITE)
        if r.status_code >= 400:
            raise ErreurSource(f"annuaire : HTTP {r.status_code}")
        try:
            brut = r.json()
        except ValueError as e:
            raise ErreurValidation(f"réponse non JSON : {e}") from e
        # Les coordonnées ne quittent jamais cette fonction.
        fiches = [{k: v for k, v in (h.get("_source") or {}).items() if k not in ("contact", "courriel", "telephone")}
                  for h in (brut.get("hits") or {}).get("hits") or []]
        self._logos(client, fiches)
        return {"fiches": fiches}

    def _logos(self, client: httpx.Client, fiches: list[dict]) -> None:
        public = getattr(self, "_public", None)
        if public is None:
            return
        dossier = Path(public) / DOSSIER_LOGOS
        utiles = set()
        for f in fiches:
            url, ref = f.get("logoUrl"), f.get("reference")
            if not url or not ref:
                continue
            version = re.sub(r"\W", "", url.rsplit("version=", 1)[-1])[:20] if "version=" in url else "1"
            relatif = f"{DOSSIER_LOGOS}/{ref}-{version}.png"
            cible = Path(public) / relatif
            if not cible.exists():
                try:
                    image = Image.open(io.BytesIO(obtenir(client, HOTE + url).content))
                    image.thumbnail((COTE_LOGO, COTE_LOGO))
                    if image.mode not in ("RGB", "RGBA"):
                        image = image.convert("RGBA")
                    dossier.mkdir(parents=True, exist_ok=True)
                    tmp = cible.with_name(f".{cible.name}.tmp")
                    image.save(tmp, "PNG", optimize=True)
                    tmp.chmod(0o644)
                    tmp.replace(cible)
                except (ErreurSource, OSError, ValueError) as e:
                    log.warning("logo %s : %s", ref, e)
                    continue
            f["_logo"] = relatif
            utiles.add(cible.name)
        if dossier.exists():  # les logos remplacés ou d'associations disparues
            for vieux in dossier.glob("*.png"):
                if vieux.name not in utiles:
                    vieux.unlink(missing_ok=True)

    def valider(self, brut: Any) -> None:
        fiches = brut.get("fiches") if isinstance(brut, dict) else None
        if not isinstance(fiches, list) or len(fiches) < MINIMUM:
            raise ErreurValidation(f"annuaire incomplet : {len(fiches or [])} associations")
        for f in fiches:
            if not f.get("reference") or not f.get("raisonSociale"):
                raise ErreurValidation(f"fiche incomplète : {sorted(f)}")
            if {"contact", "courriel", "telephone"} & set(f):
                raise ErreurValidation("coordonnées présentes : elles doivent être écartées au téléchargement")

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesAssociations:
        # L'annuaire publie une ligne par public et par activité d'une même association : on les réunit.
        par_id: dict[str, dict] = {}
        for f in brut["fiches"]:
            a = par_id.setdefault(f["reference"], {
                "id": f["reference"], "nom": nom_affiche(f["raisonSociale"]), "activites": [], "publics": [],
                "presentation": None, "site": None, "logo": None,
                "mis_a_jour": (f.get("date") or "")[:10] or maintenant.date().isoformat()})
            for cle, valeur in (("activites", propre(f.get("activite")) or "autres activités"),
                                ("publics", propre(f.get("public")) or "Tous publics")):
                if valeur not in a[cle]:
                    a[cle].append(valeur)
            a["presentation"] = a["presentation"] or sans_coordonnees(propre(f.get("objet")))
            a["site"] = a["site"] or site_web(f.get("site"))
            a["logo"] = a["logo"] or f.get("_logo")
        ordre = lambda p: ("jeunes" in p.lower(), "enfant" in p.lower(), p)
        assos = [Association(**dict(a, publics=sorted(a["publics"], key=ordre))) for a in par_id.values()]
        assos.sort(key=lambda x: x.nom.casefold())
        publics = sorted({p for a in assos for p in a.publics}, key=ordre)
        return DonneesAssociations(associations=assos, publics=publics, annuaire=PAGE)

    def valide_jusqu_a(self, donnees: DonneesAssociations, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=14)
