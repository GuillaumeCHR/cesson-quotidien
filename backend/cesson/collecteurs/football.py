"""Matchs à domicile de l'équipe première de l'OC Cesson Football (National 2), au stade Roger Belliard.

Source : deux pages du site du club (www.occessonfootball.com), faute de flux ouvert (la Fédération n'en publie pas) :
- « Billetterie » : tous les matchs à domicile de la saison (jour, heure, adversaire, lien d'achat), sans l'année ;
- l'accueil : le prochain match à domicile et le dernier match joué, avec l'année et le score.
Le club les tient à la main, c'est donc une extraction fragile. Si aucun match ne se lit, la collecte échoue et la
version précédente reste publiée.

L'année vient de la saison, déduite des dates complètes de l'accueil (août à décembre, puis janvier à juillet). Le
National 2 se joue presque toujours le samedi : si les dates obtenues tombent surtout un autre jour, les deux pages ne
parlent pas de la même saison et on refuse la collecte. Un match déplacé se voit d'abord sur l'accueil : sa date
l'emporte sur celle de la billetterie.

Le club met le même lien d'achat (sa page HelloAsso) sur tous les matchs, mais n'y vend que le prochain match à domicile
(vérifié le 26 déc. 2026) : lui seul garde le lien.
"""

from __future__ import annotations

import html
import re
import unicodedata
from datetime import date, datetime, time, timedelta
from typing import Any

import httpx

from ..commun.collecteur import Collecteur, ErreurValidation, obtenir
from ..commun.horaires import PARIS
from ..commun.modele import Modele

ACCUEIL = "https://www.occessonfootball.com/wp/"
BILLETTERIE = "https://www.occessonfootball.com/wp/billetterie/"
CLUB = "oc cesson"
STADE = "Stade Roger Belliard"
SAMEDI = 5

MOIS = {"janv": 1, "fevr": 2, "mars": 3, "avr": 4, "mai": 5, "juin": 6, "juil": 7, "aout": 8, "sept": 9, "oct": 10,
        "nov": 11, "dec": 12}

# Le club écrit ses adversaires en capitales, et pas toujours pareil d'une page à l'autre.
ADVERSAIRES = {
    "af virois": "AF Virois", "as vitre": "Vitré", "asptt caen": "ASPTT Caen", "brest b": "Brest B",
    "ea guingamp b": "Guingamp B", "fc saint lo": "Saint-Lô", "fc st lo manche": "Saint-Lô",
    "ginglin cesson": "Saint-Brieuc Ginglin", "st brieuc ginglin as": "Saint-Brieuc Ginglin",
    "lannion fc": "Lannion", "rennes b": "Rennes B", "stade rennais fc": "Rennes B", "sm caen b": "Caen B",
    "st pierre mi": "Saint-Pierre de Milizac", "ta rennes": "TA Rennes", "vannes": "Vannes",
}


class MatchFootball(Modele):
    id: str  # « national-2-12e-journee-lannion » : stable si le match est déplacé
    debut: datetime  # heure de Paris
    horaire_a_confirmer: bool = False
    adversaire: str  # « Lannion »
    competition: str | None = None  # « National 2 », « Coupe de France »
    tour: str  # « 12e journée »
    salle: str  # « Stade Roger Belliard »
    score_cesson: int | None = None
    score_adversaire: int | None = None
    billetterie: str | None = None  # prochain match à domicile seulement


class DernierMatch(Modele):
    date: date
    domicile: bool
    adversaire: str
    competition: str | None = None
    tour: str
    score_cesson: int
    score_adversaire: int


class DonneesFootball(Modele):
    saison: str  # « 2026-2027 »
    a_venir: list[MatchFootball]  # à domicile seulement
    dernier: DernierMatch | None = None  # à domicile ou à l'extérieur


def _texte(fragment: str) -> str:
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", fragment))).strip()


def _simple(s: str) -> str:
    """« 5ÈМЕ JOURNÉE » -> « 5eme journee ». Le club a tapé des lettres cyrilliques (М, Е) dans certains titres."""
    s = s.translate(str.maketrans("АВЕКМНОРСТХ", "ABEKMHOPCTX"))
    s = unicodedata.normalize("NFKD", s).encode("ascii", "ignore").decode().lower()
    return re.sub(r"[^a-z0-9]+", " ", s).strip()


def _balise(bloc: str, classe: str) -> str | None:
    m = re.search(rf'<(span|div)\b[^>]*class="{classe}"[^>]*>(.*?)</\1>', bloc, flags=re.S)
    return _texte(m.group(2)) if m else None


def _mois(mot: str) -> int | None:
    return next((n for debut, n in MOIS.items() if mot.startswith(debut)), None)


def _jour(texte: str | None) -> tuple[int, int, int | None] | None:
    """« 13 FÉVR. » -> (13, 2, None) ; « SAMEDI 23 JANVIER 2027 • 18H00 » -> (23, 1, 2027)."""
    m = re.search(r"\b(\d{1,2})(?:er)? ([a-z]+)(?: (\d{4}))?\b", _simple(texte or ""))
    mois = _mois(m.group(2)) if m else None
    return (int(m.group(1)), mois, int(m.group(3)) if m.group(3) else None) if m and mois else None


def _heure(texte: str | None) -> time | None:
    m = re.search(r"\b(\d{1,2})\s*[hH:]\s*(\d{2})\b", texte or "")
    return time(int(m.group(1)), int(m.group(2))) if m and int(m.group(1)) < 24 and int(m.group(2)) < 60 else None


def _numero(texte: str) -> int | None:
    """« 12ÈME JOURNÉE » ou « NATIONAL 2 (J12) » -> 12."""
    s = _simple(texte)
    m = re.search(r"\bj(\d{1,2})\b", s) or re.search(r"\b(\d{1,2}) ?(?:ere|er|eme|e) journee", s)
    return int(m.group(1)) if m else None


def _tour(texte: str) -> str:
    n = _numero(texte)
    if n:
        return "1re journée" if n == 1 else f"{n}e journée"
    entre = re.search(r"\(([^)]+)\)", texte)
    return re.sub(r"(\d+)(?:ème|eme)\b", r"\1e", (entre.group(1) if entre else texte).strip().capitalize())


def _competition(texte: str) -> str:
    return re.sub(r"\s*\(.*", "", texte).strip().capitalize().replace("france", "France").replace("bretagne", "Bretagne")


def adversaire(nom: str) -> str:
    connu = ADVERSAIRES.get(_simple(nom))
    # Sigles en capitales (« FC », « AS »), le reste en minuscules.
    return connu or " ".join(m if len(m) <= 2 else m.capitalize() for m in nom.split())


def _lien(bloc: str) -> str | None:
    m = re.search(r'<a\b[^>]*href="(https://[^"]+)"[^>]*>\s*Acheter', bloc, flags=re.S | re.I)
    return html.unescape(m.group(1)) if m else None


def lire_billetterie(page: str) -> list[dict[str, Any]]:
    """Matchs à domicile de la saison, sans année."""
    page = re.sub(r"<!--.*?-->", "", page, flags=re.S)
    matchs = []
    for bloc in re.split(r'<div class="match-card-premium">', page)[1:]:
        bloc = bloc.split("<style")[0]
        jour, quand = _jour(_balise(bloc, "date-text")), _heure(_balise(bloc, "hour-text"))
        equipes = [_texte(e) for e in re.findall(r'<span class="team-name">(.*?)</span>', bloc, flags=re.S)]
        if not jour or len(equipes) != 2 or _simple(equipes[0]) != CLUB:
            continue
        tour = _balise(bloc, "match-day") or ""
        matchs.append({"jour": jour[0], "mois": jour[1], "heure": quand, "adversaire": adversaire(equipes[1]),
                       "competition": _competition(_balise(bloc, "league-name") or ""), "tour": _tour(tour),
                       "billetterie": _lien(bloc)})
    return matchs


def lire_prochain(page: str) -> dict[str, Any] | None:
    """« Prochain match à domicile » de l'accueil."""
    page = re.sub(r"<!--.*?-->", "", page, flags=re.S)
    morceaux = page.split('<div class="occ-big-card">')
    if len(morceaux) < 2:
        return None
    bloc = morceaux[1].split("<style")[0]
    quand = _balise(bloc, "occ-date-time")
    jour, comp = _jour(quand), _balise(bloc, "occ-comp") or ""
    equipes = [_texte(e) for e in re.findall(r'<span class="occ-club-name">(.*?)</span>', bloc, flags=re.S)]
    if not jour or not jour[2] or len(equipes) != 2 or _simple(equipes[0]) != CLUB:
        return None
    return {"date": date(jour[2], jour[1], jour[0]), "heure": _heure(quand), "adversaire": adversaire(equipes[1]),
            "competition": _competition(comp), "tour": _tour(comp), "billetterie": _lien(bloc)}


def lire_dernier(page: str) -> DernierMatch | None:
    """« Notre dernier match » de l'accueil, à domicile ou à l'extérieur."""
    page = re.sub(r"<!--.*?-->", "", page, flags=re.S)
    morceaux = page.split('<div class="last-match-card">')
    if len(morceaux) < 2:
        return None
    bloc = morceaux[1].split("<style")[0]
    jour = _jour(_balise(bloc, "match-date"))
    equipes = [_texte(e) for e in re.findall(r'<div class="team-title">(.*?)</div>', bloc, flags=re.S)]
    score = [_texte(s) for s in re.findall(r'<span class="score-num">(.*?)</span>', bloc, flags=re.S)]
    ligue = re.search(r'<div class="league-badge">.*?<span>(.*?)</span>', bloc, flags=re.S)
    if not jour or not jour[2] or len(equipes) != 2 or len(score) != 2 or not all(s.isdigit() for s in score):
        return None
    if CLUB not in (_simple(equipes[0]), _simple(equipes[1])):
        return None
    domicile = _simple(equipes[0]) == CLUB
    nous, eux = (0, 1) if domicile else (1, 0)
    comp = _texte(ligue.group(1)) if ligue else ""
    return DernierMatch(date=date(jour[2], jour[1], jour[0]), domicile=domicile, adversaire=adversaire(equipes[eux]),
                        competition=_competition(comp) or None, tour=_tour(comp),
                        score_cesson=int(score[nous]), score_adversaire=int(score[eux]))


def _slug(s: str) -> str:
    return _simple(s).replace(" ", "-")


def saison(accueil: str) -> int:
    """Année de début de la saison, d'après les dates complètes de l'accueil."""
    prochain, dernier = lire_prochain(accueil), lire_dernier(accueil)
    dates = [d for d in (prochain and prochain["date"], dernier and dernier.date) if d]
    if not dates:
        raise ErreurValidation("saison introuvable : ni prochain ni dernier match daté sur l'accueil du club")
    d = max(dates)
    return d.year if d.month >= 8 else d.year - 1


def matchs_de_la_saison(accueil: str, billetterie: str) -> list[MatchFootball]:
    debut = saison(accueil)
    lus = [m | {"date": date(debut if m["mois"] >= 8 else debut + 1, m["mois"], m["jour"])}
           for m in lire_billetterie(billetterie)]
    if not lus:
        raise ErreurValidation("aucun match lisible sur la page Billetterie du club : la page a-t-elle changé ?")
    if sum(m["date"].weekday() == SAMEDI for m in lus) * 2 < len(lus):
        raise ErreurValidation("les dates de la billetterie ne tombent pas le samedi : page d'une autre saison ?")
    p = lire_prochain(accueil)
    if p:
        meme = next((m for m in lus if (m["competition"], m["tour"], m["adversaire"]) ==
                     (p["competition"], p["tour"], p["adversaire"])), None)
        if meme:
            meme.update(date=p["date"], heure=p["heure"] or meme["heure"], billetterie=p["billetterie"] or meme["billetterie"])
        elif all(m["date"] != p["date"] for m in lus):
            lus.append(p)  # un match de coupe, par exemple
    return sorted((MatchFootball(
        id=_slug(f"{m['competition']} {m['tour']} {m['adversaire']}"),
        debut=datetime.combine(m["date"], m["heure"] or time(18), PARIS), horaire_a_confirmer=m["heure"] is None,
        adversaire=m["adversaire"], competition=m["competition"] or None, tour=m["tour"], salle=STADE,
        billetterie=m["billetterie"],
    ) for m in lus), key=lambda m: m.debut)


class CollecteurFootball(Collecteur[DonneesFootball]):
    module = "football"
    source = "Site de l'OC Cesson Football (extraction)"
    licence = "Informations publiques du club ; le match se réserve chez le club"
    url_source = BILLETTERIE
    fraicheur = timedelta(days=2)
    modele_donnees = DonneesFootball

    def telecharger(self, client: httpx.Client) -> Any:
        return {"accueil": obtenir(client, ACCUEIL).text, "billetterie": obtenir(client, BILLETTERIE).text}

    def valider(self, brut: Any) -> None:
        matchs_de_la_saison(brut["accueil"], brut["billetterie"])

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesFootball:
        debut = saison(brut["accueil"])
        matchs = matchs_de_la_saison(brut["accueil"], brut["billetterie"])
        a_venir = [m for m in matchs if m.debut + timedelta(hours=3) > maintenant]
        return DonneesFootball(
            saison=f"{debut}-{debut + 1}",
            a_venir=a_venir[:1] + [m.model_copy(update={"billetterie": None}) for m in a_venir[1:]],
            dernier=lire_dernier(brut["accueil"]),
        )

    def valide_jusqu_a(self, donnees: DonneesFootball, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=2)
