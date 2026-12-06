"""Animations de la médiathèque du Pont des Arts (ateliers, lectures, heures du conte…).

La médiathèque publie ses rendez-vous et prend les inscriptions sur Billetweb, une billetterie en ligne : sa lettre
« La Confithèque » y renvoie (www.billetweb.fr/pro/nos-rdvs). L'API de Billetweb est réservée à l'organisateur
(identifiant et clé de son compte, qui ouvrent aussi les inscriptions) : on lit plutôt les pages publiques.

- La liste des animations (multi_event.php?multi=41156, la page qu'affiche nos-rdvs) : identifiant, lien et vignette.
- La page de chaque animation : ses séances en données structurées schema.org « Event » (titre, début, fin, lieu,
  description), le format que lisent les moteurs de recherche. Les heures y sont en temps universel.

On ne reprend que le titre, les séances à venir, une description courte, la vignette et le lien d'inscription :
l'animation se réserve chez Billetweb. La vignette (300 px) est téléchargée par le serveur dans public/animations/ :
les téléphones ne contactent jamais Billetweb avant d'ouvrir le lien d'inscription.

Une requête par animation, une fois par jour, une seconde d'écart : quelques requêtes en tout. Une liste vide est
possible (l'été) ; une page qui n'a plus la structure attendue fait échouer la collecte, la version précédente reste.
"""

from __future__ import annotations

import html
import json
import re
import time
from datetime import datetime, timedelta
from pathlib import Path
from typing import Any

import httpx

from ..commun.collecteur import Collecteur, ErreurSource, ErreurValidation, obtenir
from ..commun.modele import Modele
from ..commun.publication import Publieur
from ..commun.sante import Sante

ORGANISATEUR = "41156"
URL_LISTE = f"https://www.billetweb.fr/multi_event.php?multi={ORGANISATEUR}"
URL_PAGE = "https://www.billetweb.fr/pro/nos-rdvs"
DOSSIER_VIGNETTES = "animations"
ENTETES = {"Accept-Language": "fr-FR,fr;q=0.9"}
PAUSE = 1.0  # entre deux pages d'animation
DESCRIPTION_MAX = 300
HORIZON = timedelta(days=183)  # séances gardées : les six prochains mois
SEANCES_MAX = 6


class Seance(Modele):
    debut: datetime
    fin: datetime | None = None  # absente quand Billetweb ne donne que l'heure de début


class Animation(Modele):
    id: str  # identifiant Billetweb de l'animation
    titre: str
    seances: list[Seance]  # à venir, de la plus proche à la plus lointaine
    description: str | None = None
    mots_cles: list[str] = []
    lien: str  # page Billetweb : description complète et inscription
    vignette: str | None = None  # chemin relatif aux données, « animations/1448321.jpg »


class DonneesMediatheque(Modele):
    animations: list[Animation]  # par prochaine séance


def _texte(fragment: str) -> str:
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", fragment))).strip()


def lire_liste(page: str) -> list[dict[str, Any]]:
    """Animations de la liste : identifiant, lien (sans les paramètres d'affichage), vignette, mots-clés."""
    if 'id="multi_event_list"' not in page:
        raise ErreurValidation("liste des animations introuvable : la page Billetweb a-t-elle changé ?")
    res = []
    for bloc in re.split(r'<div id="multi_event_container_', page)[1:]:
        ident = re.match(r"(\d+)", bloc)
        lien = re.search(r'href="(https://www\.billetweb\.fr/[a-z0-9-]+)(?:\?[^"]*)?"', bloc)
        if not ident or not lien:
            continue
        image = re.search(r'multi_event_picture">\s*<img src="(/files/event/\d+/\d+\.jpg)', bloc)
        tags = re.search(r'<div class="multi_event_tags[^"]*"[^>]*>(.*?)</div>', bloc, flags=re.S)
        mots = [m.strip() for m in _texte(tags.group(1)).split(",") if m.strip()] if tags else []
        res.append({"id": ident.group(1), "lien": lien.group(1),
                    "image": f"https://www.billetweb.fr{image.group(1).split('?')[0]}" if image else None,
                    "mots_cles": [m for m in mots if m.lower() not in ("médiathèque", "bibliothèque")]})
    return res


def lire_seances(page: str) -> list[dict[str, Any]]:
    """Les « Event » schema.org de la page d'une animation (une entrée par séance)."""
    res = []
    for bloc in re.findall(r'<script[^>]*application/ld\+json[^>]*>(.*?)</script>', page, flags=re.S):
        try:
            d = json.loads(bloc, strict=False)
        except ValueError:
            continue
        for e in d if isinstance(d, list) else [d]:
            if isinstance(e, dict) and e.get("@type") == "Event" and e.get("startDate") and e.get("name"):
                res.append(e)
    return res


def _horodatage(valeur: str) -> datetime:
    d = datetime.fromisoformat(valeur.replace("Z", "+00:00"))
    if d.tzinfo is None:
        raise ValueError(f"horodatage sans fuseau : {valeur!r}")
    return d


def _description(texte: str | None) -> str | None:
    t = re.sub(r"\s+", " ", html.unescape(texte or "")).strip()
    if len(t) > DESCRIPTION_MAX:
        t = t[:DESCRIPTION_MAX].rsplit(" ", 1)[0].rstrip(" ,;:.") + "…"
    return t or None


def vers_animation(item: dict[str, Any], evenements: list[dict], vignette: str | None, maintenant: datetime) -> Animation | None:
    seances = []
    for e in evenements:
        debut = _horodatage(e["startDate"])
        fin = _horodatage(e["endDate"]) if e.get("endDate") else None
        if (fin or debut + timedelta(hours=1)) < maintenant or debut > maintenant + HORIZON:
            continue
        seances.append(Seance(debut=debut, fin=fin if fin and fin > debut else None))
    if not seances:
        return None
    seances = sorted({s.debut: s for s in seances}.values(), key=lambda s: s.debut)[:SEANCES_MAX]
    premier = evenements[0]
    return Animation(id=item["id"], titre=_texte(premier["name"]), seances=seances,
                     description=_description(premier.get("description")), mots_cles=item["mots_cles"],
                     lien=item["lien"], vignette=vignette)


class CollecteurMediatheque(Collecteur[DonneesMediatheque]):
    module = "mediatheque"
    source = "Médiathèque du Pont des Arts, sur Billetweb (extraction)"
    licence = "Informations publiques de la médiathèque ; l'animation se réserve sur Billetweb"
    url_source = URL_PAGE
    fraicheur = timedelta(days=1)
    modele_donnees = DonneesMediatheque
    _public: Path | None = None
    pause = PAUSE

    def executer(self, publieur: Publieur, sante: Sante, client: httpx.Client | None = None,
                 maintenant: datetime | None = None):
        self._public = publieur.dossier  # vignettes publiées à côté des JSON
        return super().executer(publieur, sante, client, maintenant)

    def _vignettes(self, client: httpx.Client, liste: list[dict]) -> dict[str, str]:
        """Télécharge (une fois) la vignette de chaque animation ; efface celles qui ne servent plus."""
        if self._public is None:
            return {}
        dossier = self._public / DOSSIER_VIGNETTES
        res = {}
        for a in liste:
            if not a["image"]:
                continue
            cible = dossier / f"{a['id']}.jpg"
            if not cible.exists():
                try:
                    r = obtenir(client, a["image"])
                except ErreurSource:
                    continue  # pas de vignette, l'animation reste
                if not r.content.startswith(b"\xff\xd8"):
                    continue
                dossier.mkdir(parents=True, exist_ok=True)
                tmp = dossier / f".{a['id']}.jpg.tmp"
                tmp.write_bytes(r.content)
                tmp.chmod(0o644)
                tmp.replace(cible)
            res[a["id"]] = f"{DOSSIER_VIGNETTES}/{a['id']}.jpg"
        if dossier.is_dir():
            for f in dossier.glob("*.jpg"):
                if f.stem not in res:
                    f.unlink(missing_ok=True)
        return res

    def telecharger(self, client: httpx.Client) -> Any:
        liste = lire_liste(obtenir(client, URL_LISTE, headers=ENTETES).text)
        pages = {}
        for i, a in enumerate(liste):
            if i:
                time.sleep(self.pause)
            pages[a["id"]] = obtenir(client, a["lien"], headers=ENTETES).text
        return {"liste": liste, "pages": pages, "vignettes": self._vignettes(client, liste)}

    def valider(self, brut: Any) -> None:
        for a in brut["liste"]:
            if not lire_seances(brut["pages"].get(a["id"], "")):
                raise ErreurValidation(f"aucune séance lisible pour l'animation {a['id']} : la page a-t-elle changé ?")

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesMediatheque:
        animations = [a for a in (vers_animation(item, lire_seances(brut["pages"][item["id"]]),
                                                 brut["vignettes"].get(item["id"]), maintenant)
                                  for item in brut["liste"]) if a]
        return DonneesMediatheque(animations=sorted(animations, key=lambda a: a.seances[0].debut))

    def valide_jusqu_a(self, donnees: DonneesMediatheque, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=2)
