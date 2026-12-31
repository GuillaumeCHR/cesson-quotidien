"""Séances du cinéma Le Sévigné, lues dans le programme mensuel que la salle publie en PDF, sous l'une de deux formes :
la grille (un tableau d'une page tiré d'un tableur, lire_grille) ou le journal (une fiche par film, lire_journal).

La grille est un tableau : une ligne d'en-tête par semaine (« du 4 au 10 Novembre », puis « M 4 », « J 5 »…),
puis une ligne par film, ses horaires dans la colonne de leur jour. On lit la position de chaque mot sur la
page (pdfminer) :

- chaque horaire va au jour de la colonne la plus proche, et au film dont le titre est verticalement le plus
  proche (un titre sur deux lignes est centré sur sa ligne d'horaires ; une case sur deux lignes, « 14h30 »
  puis « 4€50 », est centrée sur la ligne de son film) ;
- « VO » et « Sortie nationale » deviennent des étiquettes ; une ligne commençant par « * » est la note des
  séances marquées d'un astérisque ; un prix dans une case (« 4€50 ») va à la séance juste au-dessus ;
- les annonces (lignes qui traversent le tableau) et la ligne des tarifs sont reprises telles quelles.

Si la mise en page change au point qu'aucune séance ne se lit, la collecte échoue : la version précédente
reste publiée et l'alerte de santé prévient.

Transition entre deux mois : on lit aussi le programme du mois suivant et celui du précédent quand le site les
publie, et leurs séances sont réunies (voir programmes_utiles et fusionner) ; en fin de mois, la semaine qui vient
reste ainsi visible.

Chaque film reçoit ensuite, s'il est reconnu, sa fiche (affiche, synopsis, réalisateur… : voir fiches_films.py). Un film
que TMDB ne connaît pas prend la fiche de son journal : réalisation, durée, synopsis et affiche (voir
completer_par_le_journal).

Source principale : le site de la salle (plateforme Webedia) publie en JSON les séances en vente (heure, VO ou VF,
lien de billetterie) et la fiche de chaque film (voir lire_site). Le PDF du mois complète : tarif particulier et note
d'une séance (associés par la minute de début, une seule salle), annonces et tarifs du mois, et les séances déjà
annoncées mais pas encore en vente (hors des jours couverts par le site, voir jours_couverts). Un jour couvert par le
site, une séance du PDF absente du site est écartée (déplacée ou annulée). Site injoignable : le PDF seul, comme avant ; PDF illisible :
le site seul. La collecte n'échoue que si les deux manquent.

Fiche d'un film : celle de TMDB quand il est reconnu (liens Wikipédia, Allociné, classification), sinon celle du
journal. Les fiches du site (synopsis et affiches de la base AlloCiné) ne sont reprises que si `fiches_du_site: true`
dans saisie/cinema.yaml : les conditions d'utilisation du site en interdisent la reproduction sans accord (demandé à
l'association le 2 déc. 2026). Elles viennent alors après TMDB, l'affiche publiée sous affiches/<nombre>.jpg (au-delà
de DEBUT_AFFICHES_SITE).
"""

from __future__ import annotations

import hashlib
import json
import logging
import io
import re
import unicodedata
from datetime import date, datetime, timedelta
from difflib import SequenceMatcher
from pathlib import Path
from typing import Any

import httpx
import yaml
from pdfminer.high_level import extract_pages
from pdfminer.layout import LTChar, LTCurve, LTFigure, LTImage, LTTextContainer, LTTextLine
from PIL import Image, ImageChops, UnidentifiedImageError

from ..commun.collecteur import Collecteur, ErreurSource, ErreurValidation, obtenir
from ..commun.horaires import PARIS
from ..commun.modele import Modele
from ..commun.publication import Publieur
from ..commun.sante import Sante
from .fiches_films import DOSSIER_AFFICHES, Fiche, FichesFilms, premiere_phrase

log = logging.getLogger(__name__)
SAISIE = Path(__file__).resolve().parents[2] / "saisie" / "cinema.yaml"
# Le site de la salle publie chaque mois un nouveau fichier Drive, titré « grille novembre 26 » ou « Journal décembre » :
# on y lit le lien du mois. Le lien saisi dans cinema.yaml sert de secours si le site est injoignable ou change.
URL_SITE = "https://www.cinesevigne.fr/"
SALLE_WEBEDIA = "P0762"  # identifiant de la salle sur la plateforme du site
URL_SEANCES_SITE = f"{URL_SITE}api/gatsby-source-boxofficeapi/schedule"
URL_FILMS_SITE = f"{URL_SITE}api/gatsby-source-boxofficeapi/movies"
URL_PLAN_SITE = f"{URL_SITE}sitemap-0.xml"
JOURS_SITE = 45  # la billetterie ouvre les séances au fil du mois
TROU_SITE = 3  # jours d'écart, au plus, entre deux jours en vente pour que ceux du milieu soient vraiment sans séance
VO_SITE = "Localization.Version.Original"
AVANT_PREMIERE = "Avant-première"
_AVANT_PREMIERE = re.compile(r"avant[\s-]*premi[eè]re", re.I)
MOIS_GRILLE = ["janvier", "fevrier", "mars", "avril", "mai", "juin", "juillet", "aout", "septembre", "octobre",
               "novembre", "decembre"]
COLONNE_TITRES = 270  # au-delà, on est dans les colonnes des jours
TOLERANCE_LIGNE = 2.5

MOIS = {"janvier": 1, "février": 2, "fevrier": 2, "mars": 3, "avril": 4, "mai": 5, "juin": 6, "juillet": 7,
        "août": 8, "aout": 8, "septembre": 9, "octobre": 10, "novembre": 11, "décembre": 12, "decembre": 12}
ABREGES = {"janv": 1, "févr": 2, "fevr": 2, "fév": 2, "avr": 4, "juil": 7, "sept": 9, "oct": 10, "nov": 11, "déc": 12, "dec": 12}
_HEURE = re.compile(r"^(\d{1,2})h(\d{2})(\*?)$")
_SOIREE = re.compile(r"\s*soirée\s+ciné-club$", re.I)
_AVANT_PREMIERE_FIN = re.compile(r"\s+avant[\s-]*premi[eè]re$", re.I)
_PRIX = re.compile(r"^(\d{1,2})\s?€\s?(\d{0,2})$")
_JOUR = re.compile(r"\b([LMJVSD])\s*(\d{1,2})\b")


class Seance(Modele):
    debut: datetime
    tarif: str | None = None  # tarif particulier de la séance (« 4,50 € »)
    note: str | None = None  # « Présenté par… »
    version: str | None = None  # « VO » ou « VF », quand le film passe dans les deux versions
    reservation: str | None = None  # billetterie de la séance, quand elle est en vente


class Film(Modele):
    titre: str
    vo: bool = False
    sortie_nationale: bool = False  # séances du jour de la sortie
    avant_premiere: bool = False  # séances d'avant la sortie
    seances: list[Seance]
    fiche: Fiche | None = None  # facultative : film non reconnu, ou TMDB injoignable
    page_salle: str | None = None  # page du film sur le site du cinéma (séances et réservation)


class DonneesCinema(Modele):
    salle: str
    adresse: str | None = None
    films: list[Film]  # séances à venir seulement, triés par prochaine séance ; un film a une entrée
    # par étiquette (avant-première, jour de la sortie, ensuite)
    annonces: list[str] = []
    tarifs: str | None = None
    grille: str  # lien vers le programme d'origine (grille ou journal)


class Mot:
    def __init__(self, y: float, x0: float, x1: float, texte: str, h: float = 0) -> None:
        self.y, self.x0, self.x1, self.texte, self.h = y, x0, x1, texte, h

    @property
    def x(self) -> float:
        return (self.x0 + self.x1) / 2


def mots_du_pdf(pdf: bytes) -> list[Mot]:
    mots = []
    for page in extract_pages(io.BytesIO(pdf)):
        for bloc in page:
            if isinstance(bloc, LTTextContainer):
                for ligne in bloc:
                    if isinstance(ligne, LTTextLine) and (t := " ".join(ligne.get_text().split())):
                        mots.append(Mot(page.height - ligne.y1, ligne.x0, ligne.x1, t))
        break  # la grille tient sur une page
    return sorted(mots, key=lambda m: (m.y, m.x0))


def traits_du_tableau(pdf: bytes) -> list[float]:
    """Hauteurs des traits horizontaux qui traversent toute la grille : ils séparent les films, sans rien deviner."""
    page = next(iter(extract_pages(io.BytesIO(pdf))))
    ys = sorted(page.height - o.y1 for o in page if isinstance(o, LTCurve)  # LTRect et LTLine en sont
                and o.height < 2 and o.x0 < COLONNE_TITRES / 2 and o.x1 > page.width * 0.9)
    return [y for i, y in enumerate(ys) if i == 0 or y - ys[i - 1] > 3]


def _mois_de(texte: str) -> list[int]:
    t = texte.lower()
    trouves = []
    for m in re.finditer(r"[a-zéèûô]+", t):
        mot = m.group(0)
        if mot in MOIS:
            trouves.append(MOIS[mot])
        elif mot in ABREGES:
            trouves.append(ABREGES[mot])
    return trouves


def lire_grille(pdf: bytes, aujourdhui: date) -> dict:
    """Films et séances de la grille, avec leurs dates complètes."""
    mots = mots_du_pdf(pdf)
    traits = traits_du_tableau(pdf)

    def rangee(m: Mot) -> int:
        return sum(y < m.y + 2 for y in traits)

    entetes = [m for m in mots if m.texte.lower().startswith("du ") and m.x0 < COLONNE_TITRES and _mois_de(m.texte)]
    if not entetes:
        raise ErreurValidation("aucune semaine dans la grille (mise en page changée ?)")
    # Colonnes des jours : celles d'un en-tête aux sept jours bien séparés.
    colonnes = None
    for e in entetes:
        jours = [m for m in mots if abs(m.y - e.y) < TOLERANCE_LIGNE and m.x0 >= COLONNE_TITRES and _JOUR.fullmatch(m.texte)]
        if len(jours) == 7:
            colonnes = [j.x for j in sorted(jours, key=lambda j: j.x)]
            break
    if colonnes is None:
        raise ErreurValidation("colonnes des jours introuvables")

    films: dict[str, dict] = {}
    annonces: list[Mot] = []
    seances_par_rangee: dict[int, list[tuple[list[Seance], int]]] = {}  # (séances du film, rang)
    tarifs = next((m.texte for m in mots if m.texte.lower().startswith("tarifs")), None)
    for i, e in enumerate(entetes):
        y_fin = entetes[i + 1].y if i + 1 < len(entetes) else float("inf")
        # Dates des sept colonnes : numéros de l'en-tête, mois du libellé, passage au mois suivant si le numéro baisse.
        texte_jours = " ".join(m.texte for m in mots if abs(m.y - e.y) < TOLERANCE_LIGNE and m.x0 >= COLONNE_TITRES)
        numeros = [int(n) for _, n in _JOUR.findall(texte_jours)]
        if len(numeros) != 7:
            raise ErreurValidation(f"semaine « {e.texte} » : {len(numeros)} jours lus au lieu de 7")
        mois = _mois_de(e.texte)[0]
        annee = aujourdhui.year + (1 if mois < aujourdhui.month - 6 else -1 if mois > aujourdhui.month + 6 else 0)
        dates = []
        for n in numeros:
            if dates and n < dates[-1].day:
                mois, annee = (1, annee + 1) if mois == 12 else (mois + 1, annee)
            dates.append(date(annee, mois, n))

        corps = [m for m in mots if e.y + TOLERANCE_LIGNE < m.y < y_fin - TOLERANCE_LIGNE]
        heures = [m for m in corps if m.x0 >= COLONNE_TITRES and _HEURE.match(m.texte)]
        prix = [m for m in corps if m.x0 >= COLONNE_TITRES and _PRIX.match(m.texte)]
        lignes_titres = []
        for m in corps:
            if m.x0 >= COLONNE_TITRES or m.texte.lower().startswith("tarifs"):
                continue
            if m.x1 > COLONNE_TITRES + 40:  # traverse le tableau : annonce
                annonces.append(m)
            else:
                lignes_titres.append(m)

        # Blocs de film : une ligne continue la précédente si une ligne d'horaires passe exactement entre les deux
        # (titre sur deux lignes), ou si c'est une note (« * ») et sa suite.
        rangs = sorted({round(h.y, 1) for h in heures})
        blocs: list[list[Mot]] = []
        for m in lignes_titres:
            if blocs:
                prec = blocs[-1][-1]
                milieu = (prec.y + m.y) / 2
                dans_la_note = any(l.texte.startswith("*") for l in blocs[-1])
                if m.texte.startswith("*") or dans_la_note or any(abs(r - milieu) < TOLERANCE_LIGNE for r in rangs):
                    blocs[-1].append(m)
                    continue
            blocs.append([m])
        # Un bloc sans aucun horaire à sa hauteur est la suite d'une note : on le rattache au précédent.
        fusionnes: list[list[Mot]] = []
        for b in blocs:
            centre = (b[0].y + b[-1].y) / 2
            if fusionnes and not any(abs(h.y - centre) < 10 for h in heures) and \
                    any(l.texte.startswith("*") for l in fusionnes[-1]):
                fusionnes[-1].extend(b)
            else:
                fusionnes.append(b)
        # Traits du tableau lisibles (au moins un par film) : une rangée, un film.
        par_rangee: dict[int, list[Mot]] = {}
        for m in lignes_titres:
            par_rangee.setdefault(rangee(m), []).append(m)
        traits_surs = bool(par_rangee) and {rangee(h) for h in heures} <= set(par_rangee) and rangee(e) not in par_rangee
        if traits_surs:
            fusionnes = list(par_rangee.values())
        if not fusionnes:
            continue
        centres = [(b[0].y + b[-1].y) / 2 for b in fusionnes]

        for h in heures:
            if traits_surs:
                b = par_rangee[rangee(h)]
            else:
                b = fusionnes[min(range(len(fusionnes)), key=lambda j: abs(centres[j] - h.y))]
            titre_brut = " ".join(l.texte for l in b if not l.texte.startswith("*") and not any(
                x.texte.startswith("*") and x.y < l.y for x in b))
            note = " ".join(l.texte for l in b if l.texte.startswith("*") or any(
                x.texte.startswith("*") and x.y < l.y for x in b)).lstrip("* ").strip() or None
            if h.texte.endswith("*") and not note and traits_surs:  # la note occupe les cases libres de la rangée
                cases = [m for m in corps if m.x0 >= COLONNE_TITRES and rangee(m) == rangee(h) and m not in heures]
                debut = next((i for i, m in enumerate(cases) if m.texte.startswith("*")), None)
                if debut is not None:
                    note = " ".join(m.texte for m in cases[debut:]).lstrip("* ").strip() or None
            if m_soiree := _SOIREE.search(titre_brut):
                titre_brut = titre_brut[:m_soiree.start()].strip()
                soiree = m_soiree.group(0).strip()
                note = f"{soiree}. {note}" if note else soiree
                mention = True
            else:
                mention = False
            if m_avant := _AVANT_PREMIERE_FIN.search(titre_brut):
                titre_brut = titre_brut[:m_avant.start()].strip()
                note = f"{AVANT_PREMIERE}. {note}" if note else AVANT_PREMIERE
                mention = True
            jour = dates[min(range(7), key=lambda c: abs(colonnes[c] - h.x))]
            hh, mm, etoile = _HEURE.match(h.texte).groups()
            version = next((m.texte for m in corps if m.texte in ("VO", "VF") and abs(m.x - h.x) < 20 and 0 < m.y - h.y < 16), None)
            tarif = None
            for p in prix:
                if abs(p.x - h.x) < 20 and 0 < p.y - h.y < 16:
                    euros, cents = _PRIX.match(p.texte).groups()
                    tarif = f"{euros},{(cents or '00').ljust(2, '0')} €"
            f = films.setdefault(cle(titre_brut), {"titre": titre_brut, "seances": []})
            f["seances"].append(Seance(
                debut=datetime(jour.year, jour.month, jour.day, int(hh), int(mm), tzinfo=PARIS),
                tarif=tarif, note=note if etoile or mention else None, version=version,
            ))
            if traits_surs:
                seances_par_rangee.setdefault(rangee(h), []).append((f["seances"], len(f["seances"]) - 1))
    # Une annonce sur plusieurs lignes : la suivante continue la première tant que celle-ci ne finit pas une phrase et
    # qu'aucun trait du tableau ne les sépare.
    recollees: list[str] = []
    precedente: Mot | None = None
    for a in annonces:
        meme_rangee = precedente is not None and rangee(precedente) == rangee(a)
        precedente = a
        if traits and rangee(a) in seances_par_rangee:  # dans la rangée d'un film : elle parle de ses séances
            for liste, n in seances_par_rangee[rangee(a)]:
                s = liste[n]
                note = f"{s.note}{' ' if meme_rangee else '. '}{a.texte}" if s.note else a.texte
                liste[n] = s.model_copy(update={"note": note})
        elif meme_rangee and recollees and not recollees[-1].endswith((".", "!", "?")):
            recollees[-1] = f"{recollees[-1]} {a.texte}"
        else:
            recollees.append(a.texte)
    return {"films": list(films.values()), "annonces": recollees, "tarifs": tarifs}


JOURS_SEMAINE = ["lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"]
_SEANCE = re.compile(r"^(lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)\s+(\d{1,2})(?:er)?\s+([a-zéèûô]+)\.?\s+"
                     r"(?:à\s+)?(\d{1,2})\s?h\s?(\d{2})?\s*(.*)$", re.I)
_RENVOI = re.compile(r"\s*p\.\s*(\d{1,3})$")  # « p.04 » : page de la fiche, dans le récapitulatif
_DUREE = re.compile(r"^\d{1,2}h\d{2}\s+")
_EN_TETE_JOURNAL = 50  # au-dessus : la semaine de la page
_PIED_JOURNAL = 390  # au-dessous : numéro de page et mois


def _texte_de_ligne(ligne: LTTextLine) -> str:
    t = " ".join(ligne.get_text().replace("\u200c", " ").split())
    # Ligne justifiée lettre à lettre (« s e c o u e l a F r a n c e ») : les mots se lisent aux plus grands écarts.
    jetons = t.split()
    if sum(len(j) == 1 for j in jetons) >= max(5, len(jetons) / 2):
        lettres = [c for c in ligne if isinstance(c, LTChar) and c.get_text().strip()]
        ecarts = [b.x0 - a.x1 for a, b in zip(lettres, lettres[1:])]
        if ecarts and max(ecarts) - min(ecarts) > 1:
            seuil = (max(ecarts) + min(ecarts)) / 2
            t = lettres[0].get_text() + "".join((" " if e > seuil else "") + c.get_text()
                                                for e, c in zip(ecarts, lettres[1:]))
    return t


class Illustration:
    def __init__(self, y0: float, y1: float, x0: float, x1: float, jpeg: bytes) -> None:
        self.y0, self.y1, self.x0, self.x1, self.jpeg = y0, y1, x0, x1, jpeg

    @property
    def x(self) -> float:
        return (self.x0 + self.x1) / 2


def _lignes_et_images(page) -> tuple[list[Mot], list[Illustration]]:
    mots, images = [], []

    def parcourir(objets) -> None:
        for o in objets:
            if isinstance(o, LTImage):
                filtres = [f[0].name if hasattr(f[0], "name") else str(f[0]) for f in o.stream.get_filters()]
                if filtres == ["DCTDecode"]:  # JPEG tel quel
                    images.append(Illustration(page.height - o.y1, page.height - o.y0, o.x0, o.x1, o.stream.get_rawdata()))
            elif isinstance(o, LTFigure):
                parcourir(o)

    for bloc in page:
        if isinstance(bloc, LTTextContainer):
            for ligne in bloc:
                if isinstance(ligne, LTTextLine) and (t := _texte_de_ligne(ligne)):
                    mots.append(Mot(page.height - ligne.y1, ligne.x0, ligne.x1, t, ligne.height))
        elif isinstance(bloc, (LTFigure, LTImage)):
            parcourir([bloc])
    return sorted(mots, key=lambda m: (m.y, m.x0)), images


def _lignes(page) -> list[Mot]:
    return _lignes_et_images(page)[0]


def _affiche_de(images: list[Illustration], dans_colonne) -> bytes | None:
    """L'affiche d'une fiche : la plus grande image en portrait (3:4 environ) de sa moitié de page. Les publicités sont
    carrées ou en largeur."""
    affiches = [i for i in images if dans_colonne(i.x) and i.y1 - i.y0 >= 90
                and 1.15 <= (i.y1 - i.y0) / max(i.x1 - i.x0, 1) <= 1.6]
    return max(affiches, key=lambda i: (i.y1 - i.y0) * (i.x1 - i.x0)).jpeg if affiches else None


def _recoller(lignes: list[str]) -> str:
    """Lignes d'un paragraphe en un texte : césure (« prio- » + « ritaire »), espace oubliée après la ponctuation."""
    texte = ""
    for l in lignes:
        if texte.endswith("-") and l[:1].islower():
            texte = texte[:-1] + l
        else:
            texte = f"{texte} {l}" if texte else l
    texte = re.sub(r"(?<=[a-zà-ÿ\)])([,;.!?])(?=[A-Za-zÀ-ÿ«])", r"\1 ", texte)
    return re.sub(r"\s+", " ", texte).strip()


def _noms(texte: str) -> list[str]:
    texte = re.sub(r"(?<=[a-zà-ÿ])(?=[A-ZÀ-Ý])", " ", texte)  # « AvecCharlotteGainsbourg »
    texte = re.sub(r",(?=\S)", ", ", texte)
    return [n.strip() for n in re.split(r",\s*|\s+et\s+", texte) if n.strip()]


def _fiche_du_journal(colonne: list[Mot], marque: float, affiche: bytes | None) -> dict:
    """Réalisation, distribution, durée et synopsis d'une fiche du journal (petits caractères)."""
    petit = [m for m in colonne if m.h < 12]
    realisation = next((m for m in petit if re.match(r"^(De|D[’'])\s?\S", m.texte)), None)
    avec = next((m for m in petit if m.texte.startswith("Avec")), None)
    duree = next((re.match(r"^(\d{1,2})h(\d{2})", m.texte) for m in colonne if re.match(r"^\d{1,2}h\d{2}\b", m.texte)), None)
    credits = max((m.y for m in (realisation, avec) if m), default=None)
    synopsis = None
    if credits is not None:
        corps = [m.texte for m in petit if credits < m.y < marque and not _SEANCE.match(m.texte)]
        synopsis = _recoller(corps) or None
    return {
        "realisateurs": _noms(re.sub(r"^(De|D[’'])\s?", "", realisation.texte))[:2] if realisation else [],
        "distribution": _noms(avec.texte[4:])[:4] if avec else [],
        "duree_min": int(duree.group(1)) * 60 + int(duree.group(2)) if duree else None,
        "synopsis": synopsis,
        "affiche": affiche,
    }


def _recapitulatif(lignes: list[Mot]) -> list[tuple[str, int]]:
    """« Vos films du mois » : (titre, page de sa fiche). Le titre et le renvoi sont sur la même ligne, à 2 pt près."""
    titres, renvois = [], []
    for m in lignes:
        if (r := _RENVOI.search(m.texte)):
            renvois.append((m.y, int(r.group(1))))
        avant = m.texte.split("n n n")[0].strip() if m.x0 < 150 else ""
        if avant and not avant.lower().startswith("semaine") and ("n n n" in m.texte or m.h < 11):
            titres.append((m.y, avant))
    res = []
    for y, titre in titres:
        proches = [r for r in renvois if abs(r[0] - y) < 3]
        if proches:
            res.append((titre, min(proches, key=lambda r: abs(r[0] - y))[1]))
    return res


def _date_seance(jour: str, numero: int, mois_nom: str, annee: int, mois_journal: int) -> date | None:
    """Date d'une séance, en corrigeant une coquille de mois (« dimanche 6 novembre » d'un journal de décembre) :
    le jour de la semaine fait foi, cherché dans le mois du journal et le suivant."""
    mois = _mois_de(mois_nom)
    candidats = []
    for m in ([mois[0]] if mois else []) + [mois_journal, mois_journal % 12 + 1]:
        a = annee + (1 if m < mois_journal - 6 else 0)
        try:
            d = date(a, m, numero)
        except ValueError:
            continue
        if JOURS_SEMAINE[d.weekday()] == jour.lower():
            return d
        candidats.append(d)
    return None


def _tarif(texte: str) -> str | None:
    m = re.fullmatch(r"(\d{1,2})(?:[.,](\d{1,2}))?\s?€", texte.strip())
    return f"{m.group(1)},{(m.group(2) or '00').ljust(2, '0')} €" if m else None


def lire_journal(pdf: bytes, aujourdhui: date) -> dict:
    """Films et séances du journal mensuel (livret d'une fiche par film, une ou deux fiches par page).

    Le récapitulatif de la dernière page donne les titres et la page de chaque fiche. Sur une page à deux fiches,
    chacune occupe une moitié. Dans une fiche, le titre est en grands caractères en haut ; les séances, en toutes
    lettres sous le marqueur « n n n » (« Samedi 5 décembre à 14h30 (4.50 €) »), suivies parfois d'une note
    (« Séance en présence de… »). « VO » seul dans la fiche : film en version originale ; « (VO) » ou « (VF) »
    après une séance : version de cette séance."""
    pages, images, largeur = [], [], 425.0
    for p in extract_pages(io.BytesIO(pdf)):
        lignes, illustrations = _lignes_et_images(p)
        pages.append(lignes)
        images.append(illustrations)
        largeur = p.width
    recap = next((r for r in (_recapitulatif(l) for l in reversed(pages)) if len(r) >= 2), None)
    if not recap:
        raise ErreurValidation("récapitulatif des films introuvable dans le journal (mise en page changée ?)")
    mois_annee = next((re.match(r"^([a-zéû]+)\s+(\d{4})$", m.texte.lower()) for l in pages for m in l
                       if re.match(r"^[a-zéû]+\s+\d{4}$", m.texte.lower()) and _mois_de(m.texte)), None)
    if mois_annee:
        mois_journal, annee = _mois_de(mois_annee.group(1))[0], int(mois_annee.group(2))
    else:
        mois_journal, annee = aujourdhui.month, aujourdhui.year

    par_page: dict[int, list[str]] = {}
    for titre, n in recap:
        par_page.setdefault(n, []).append(titre)
    films: dict[str, dict] = {}
    lues, impossibles = 0, []
    for n, titres_recap in sorted(par_page.items()):
        if not 1 <= n <= len(pages):
            continue
        corps = [m for m in pages[n - 1] if _EN_TETE_JOURNAL < m.y < _PIED_JOURNAL]
        milieu = largeur / 2
        cotes = [lambda x: True] if len(titres_recap) == 1 else [lambda x: x < milieu, lambda x: x >= milieu]
        for cote in cotes:
            colonne = [m for m in corps if cote(m.x)]
            grand = " ".join(_DUREE.sub("", m.texte) for m in colonne if m.h >= 13)
            titre = max(titres_recap, key=lambda t: _ressemblance(t, grand))
            if len(titres_recap) > 1 and _ressemblance(titre, grand) < 0.5:
                raise ErreurValidation(f"page {n} : titre « {grand} » introuvable dans le récapitulatif")
            if _ressemblance(titre, grand) >= 0.9:
                titre = grand  # le titre de la fiche, mieux typographié que celui du récapitulatif
            vo = any(m.texte == "VO" for m in colonne)
            sortie = any(re.fullmatch(r"sortie\s+nationale", m.texte, re.I) for m in colonne)
            f = films.setdefault(cle(titre), {"titre": titre, "seances": [], "vo": vo, "sortie_nationale": sortie})
            marque = next((m.y for m in colonne if m.texte == "n n n"), None)
            if marque is None:
                raise ErreurValidation(f"page {n} : séances de « {titre} » introuvables")
            if "fiche_pdf" not in f:  # la première fiche du film suffit
                f["fiche_pdf"] = _fiche_du_journal(colonne, marque, _affiche_de(images[n - 1], cote))
            seances: list[dict] = []
            ecartee = False  # la note d'une séance écartée ne va pas à la précédente
            for m in sorted((m for m in colonne if m.y > marque), key=lambda m: m.y):
                s = _SEANCE.match(m.texte)
                if s:
                    jour, num, mois_nom, hh, mm, reste = s.groups()
                    d = _date_seance(jour, int(num), mois_nom, annee, mois_journal)
                    lues += 1
                    if d is None:  # jour et numéro se contredisent : rien ne dit lequel est juste
                        impossibles.append(m.texte)
                        log.warning("cinéma : séance « %s » (%s) écartée, date impossible", m.texte, titre)
                        ecartee = True
                        continue
                    ecartee = False
                    seances.append({"debut": datetime(d.year, d.month, d.day, int(hh), int(mm or 0), tzinfo=PARIS),
                                    "reste": reste, "note": []})
                elif seances and not ecartee:
                    if seances[-1]["reste"].count("(") > seances[-1]["reste"].count(")"):
                        seances[-1]["reste"] += " " + m.texte  # parenthèse sur deux lignes
                    else:
                        seances[-1]["note"].append(m.texte)
            for s in seances:
                version = tarif = None
                notes = []
                for p in re.findall(r"\(([^)]*)\)?", s["reste"]):
                    p = " ".join(p.split())
                    if p.upper() in ("VO", "VF", "VOST", "VOSTFR"):
                        version = "VO" if p.upper().startswith("VO") else "VF"
                    elif _tarif(p):
                        tarif = _tarif(p)
                    elif p:
                        notes.append(p[0].upper() + p[1:])
                note = " ".join(notes + s["note"]).strip()
                note = re.sub(r"^\((.*)\)$", r"\1", note)
                f["seances"].append(Seance(debut=s["debut"], tarif=tarif, note=note or None,
                                           version=None if vo else version))
    if not any(f["seances"] for f in films.values()):
        raise ErreurValidation("aucune séance lue dans le journal")
    if len(impossibles) > lues / 4:  # quelques coquilles, oui ; au-delà, c'est le mois ou l'année qui est mal lu
        raise ErreurValidation(f"{len(impossibles)} séances sur {lues} à une date impossible (« {impossibles[0]} »)")
    return {"films": list(films.values()), "annonces": [], "tarifs": None}


def _ressemblance(a: str, b: str) -> float:
    return SequenceMatcher(None, cle(a), cle(b)).ratio()


def cle(t: str) -> str:
    t = "".join(c for c in unicodedata.normalize("NFD", t.lower()) if not unicodedata.combining(c))
    return re.sub(r"[^a-z0-9]", "", t)


def nettoyer_titre(brut: str) -> tuple[str, bool, bool]:
    """« L'affaire Marie-Claire Sortie Nationale » → (« L'affaire Marie-Claire », VO non, sortie nationale oui)."""
    t = brut
    sortie = bool(re.search(r"sortie\s+nationale", t, re.I))
    t = re.sub(r"\s*sortie\s+nationale", "", t, flags=re.I)
    t = re.sub(r"\s*[–-]\s*(VO\s+ou\s+VF|VF\s+ou\s+VO)\b", "", t)  # la version est alors sur chaque séance
    vo = bool(re.search(r"[–-]\s*VO\b", t))
    t = re.sub(r"\s*[–-]\s*VO\b", "", t)
    return re.sub(r"\s+", " ", t).strip(" –-"), vo, sortie


GENRES_PROGRAMME = ["grille", "journal", "livret"]  # par ordre de préférence pour un même mois


LARGEUR_AFFICHE = 185  # comme les affiches TMDB (w185)
# Affiches du journal : nommées par un nombre tiré de leur contenu, au-delà des identifiants TMDB. Le Pi (nginx) et l'app
# ne servent et ne gardent que des « affiches/<nombre>.jpg », considérées comme immuables.
DEBUT_AFFICHES_JOURNAL = 10**15


def affiche_jpeg(jpeg: bytes) -> bytes | None:
    """Affiche du journal prête pour les téléphones : RVB, 185 px de large. Les JPEG CMJN d'Adobe (imprimerie)
    stockent leurs encres inversées."""
    try:
        im = Image.open(io.BytesIO(jpeg))
        im.load()
    except (UnidentifiedImageError, OSError):
        return None
    if im.mode == "CMYK" and "adobe" in im.info:
        im = ImageChops.invert(im)
    im = im.convert("RGB")
    if im.width > LARGEUR_AFFICHE:
        im = im.resize((LARGEUR_AFFICHE, round(im.height * LARGEUR_AFFICHE / im.width)), Image.LANCZOS)
    sortie = io.BytesIO()
    im.save(sortie, "JPEG", quality=85, optimize=True)
    return sortie.getvalue()


def completer_par_le_journal(grille: dict, fiches: dict[str, Fiche], public: Path, lien: str,
                             titres: set[str] | None = None) -> dict[str, Fiche]:
    """Fiches tirées du journal : pour un film que TMDB ne connaît pas, et pour combler une fiche TMDB sans affiche ni
    synopsis. Une telle fiche porte tmdb = 0 et renvoie au programme (champs exigés par l'app 0.8.0). Les affiches
    du journal sont publiées sous affiches/<nombre>.jpg ; celles des films qui ne passent plus sont retirées."""
    dossier = public / DOSSIER_AFFICHES
    utiles: set[str] = set()
    res = dict(fiches)
    for f in grille["films"]:
        pdf = f.get("fiche_pdf")
        titre = nettoyer_titre(f["titre"])[0]
        if not pdf or (titres is not None and titre not in titres):
            continue
        affiche = None
        tmdb = res.get(titre)
        if pdf.get("affiche") and (tmdb is None or not tmdb.affiche) and (jpeg := affiche_jpeg(pdf["affiche"])):
            nom = f"{DEBUT_AFFICHES_JOURNAL + int(hashlib.sha256(jpeg).hexdigest()[:12], 16)}.jpg"
            cible = dossier / nom
            if not cible.exists():
                dossier.mkdir(parents=True, exist_ok=True)
                tmp = cible.with_name(f".{nom}.tmp")
                tmp.write_bytes(jpeg)
                tmp.chmod(0o644)
                tmp.replace(cible)
            affiche = f"{DOSSIER_AFFICHES}/{nom}"
            utiles.add(nom)
        if tmdb is None:
            res[titre] = Fiche(tmdb=0, titre=titre, realisateurs=pdf["realisateurs"], distribution=pdf["distribution"],
                               duree_min=pdf["duree_min"], synopsis=pdf["synopsis"],
                               resume=premiere_phrase(pdf["synopsis"]), affiche=affiche, page_tmdb=lien)
        elif affiche or (not tmdb.synopsis and pdf["synopsis"]):
            res[titre] = tmdb.model_copy(update={
                "affiche": tmdb.affiche or affiche, "synopsis": tmdb.synopsis or pdf["synopsis"],
                "resume": tmdb.resume or premiere_phrase(pdf["synopsis"])})
    if dossier.is_dir():
        for vieux in dossier.glob("*.jpg"):
            if (vieux.stem.isdigit() and DEBUT_AFFICHES_JOURNAL <= int(vieux.stem) < 2 * DEBUT_AFFICHES_JOURNAL
                    and vieux.name not in utiles):  # au-delà : affiches du site (affiches_du_site)
                vieux.unlink(missing_ok=True)
    return res


def programmes_du_site(page: str, aujourdhui: date | None = None) -> list[tuple[date, str]]:
    """Programmes publiés sur le site de la salle : (premier jour du mois, lien Drive), tous, par mois puis par ordre de
    préférence (un programme illisible, comme un PDF en images, laisse sa place au suivant du même mois).

    Titres lus : « grille novembre 26 » (le tableau des séances), « Journal décembre » ou « livret novembre 26 » (une
    fiche par film). Pour un même mois, la grille passe avant le journal. Sans année, c'est le mois le plus proche
    d'aujourd'hui."""
    aujourdhui = aujourdhui or datetime.now(PARIS).date()
    trouves: dict[tuple[date, str], int] = {}
    for lien, titre in re.findall(r'href="(https://drive\.google\.com/[^"]+)"[^>]*title="([^"]+)"', page):
        t = "".join(c for c in unicodedata.normalize("NFD", titre.lower()) if not unicodedata.combining(c))
        m = re.match(r"(grille|journal|livret)\s+(?:de\s+|d')?([a-z]+)(?:\s+(\d{2,4}))?", t)
        if not m or m.group(2) not in MOIS_GRILLE:
            continue
        mois = MOIS_GRILLE.index(m.group(2)) + 1
        if m.group(3):
            annee = int(m.group(3)) + (2000 if len(m.group(3)) == 2 else 0)
        else:
            annee = aujourdhui.year + (1 if mois < aujourdhui.month - 6 else -1 if mois > aujourdhui.month + 6 else 0)
        debut, rang = date(annee, mois, 1), GENRES_PROGRAMME.index(m.group(1))
        trouves[(debut, lien)] = min(rang, trouves.get((debut, lien), rang))
    mois_vus = list(dict.fromkeys(d for d, _ in trouves))  # les mois dans l'ordre du site
    return [cle for cle, _ in sorted(trouves.items(), key=lambda kv: (mois_vus.index(kv[0][0]), kv[1]))]


def grilles_du_site_depuis(programmes: list[tuple[date, str]]) -> list[tuple[date, str]]:
    """Le programme préféré de chaque mois."""
    choisis: dict[date, str] = {}
    for d, lien in programmes:
        choisis.setdefault(d, lien)
    return list(choisis.items())


def grilles_du_site(page: str, aujourdhui: date | None = None) -> list[tuple[date, str]]:
    """Le programme préféré de chaque mois publié sur le site (voir programmes_du_site)."""
    return grilles_du_site_depuis(programmes_du_site(page, aujourdhui))


def lire_programme(pdf: bytes, aujourdhui: date) -> dict:
    """La grille (une page) ou, à défaut, le journal (une fiche par film)."""
    try:
        return lire_grille(pdf, aujourdhui)
    except ErreurValidation as e:
        try:
            return lire_journal(pdf, aujourdhui)
        except ErreurValidation as f:
            raise ErreurValidation(f"ni grille ({e}) ni journal ({f})") from f


def grille_du_mois(grilles: list[tuple[date, str]], aujourdhui: date) -> str | None:
    """La grille du mois en cours ; à défaut, la plus récente déjà commencée, puis la prochaine."""
    mois = aujourdhui.replace(day=1)
    passees = sorted((g for g in grilles if g[0] <= mois), reverse=True)
    futures = sorted(g for g in grilles if g[0] > mois)
    choix = (passees or futures or [None])[0]
    return choix[1] if choix else None


def programmes_utiles(grilles: list[tuple[date, str]], aujourdhui: date) -> list[str]:
    """Programmes à lire, le principal d'abord (celui de grille_du_mois), puis ceux du mois suivant et du mois précédent
    s'ils sont en ligne. En fin de mois, le suivant donne déjà les premiers jours du mois d'après ; en début de mois,
    le précédent couvre les jours que le nouveau commence plus tard (le journal de décembre part du 2)."""
    principal = grille_du_mois(grilles, aujourdhui)
    if principal is None:
        return []
    mois = next(d for d, l in grilles if l == principal)
    suivant = (mois.replace(year=mois.year + 1, month=1) if mois.month == 12 else mois.replace(month=mois.month + 1))
    precedent = (mois.replace(year=mois.year - 1, month=12) if mois.month == 1 else mois.replace(month=mois.month - 1))
    autres = [l for d in (suivant, precedent) for dd, l in grilles if dd == d]
    return [principal] + autres


def fusionner(programmes: list[dict]) -> dict:
    """Un seul programme à partir de plusieurs (mois en cours, puis voisins) : films réunis par titre, séances sans
    doublon (la première lue l'emporte), étiquettes cumulées ; annonces et tarifs du programme principal d'abord."""
    films: dict[str, dict] = {}
    annonces: list[str] = []
    for g in programmes:
        for f in g["films"]:
            titre, vo, sortie = nettoyer_titre(f["titre"])
            k = cle(titre)
            if k not in films:
                films[k] = {**f, "seances": list(f["seances"])}
                continue
            d = films[k]
            connues = {s.debut for s in d["seances"]}
            ajoutees = [s for s in f["seances"] if s.debut not in connues]
            if vo and any(s.version for s in d["seances"]):  # l'autre mois donne la version séance par séance
                ajoutees = [s if s.version else s.model_copy(update={"version": "VO"}) for s in ajoutees]
            d["seances"] += ajoutees
            d["vo"] = d.get("vo", False) or f.get("vo", False)
            d["sortie_nationale"] = d.get("sortie_nationale", False) or f.get("sortie_nationale", False)
            if not d.get("fiche_pdf") and f.get("fiche_pdf"):
                d["fiche_pdf"] = f["fiche_pdf"]
        annonces += [a for a in g["annonces"] if a not in annonces]
    return {"films": list(films.values()), "annonces": annonces,
            "tarifs": next((g["tarifs"] for g in programmes if g["tarifs"]), None)}


def corriger(programme: dict, corrections: list[dict]) -> dict:
    """Erreurs du programme corrigées à la main (saisie/cinema.yaml) : la séance du film à l'heure annoncée est déplacée.
    Sans effet dès que la salle publie un programme corrigé, où cette séance n'existe plus."""
    for c in corrections:
        annoncee, corrigee = (datetime.fromisoformat(c[k]).replace(tzinfo=PARIS) for k in ("annoncee", "corrigee"))
        for f in programme["films"]:
            if cle(nettoyer_titre(f["titre"])[0]) != cle(c["film"]) or all(s.debut != annoncee for s in f["seances"]):
                continue
            deja = any(s.debut == corrigee for s in f["seances"])
            f["seances"] = [s.model_copy(update={"debut": corrigee}) if s.debut == annoncee else s
                            for s in f["seances"] if not (deja and s.debut == annoncee)]
            log.info("cinéma : « %s », séance du %s corrigée au %s", c["film"], c["annoncee"], c["corrigee"])
    return programme


def cle_seance(debut: datetime) -> str:
    """Heure locale à la minute : « 2026-12-04T20:30 »."""
    return debut.astimezone(PARIS).strftime("%Y-%m-%dT%H:%M")


def lire_site(seances: dict, films: list, plan: str) -> list[dict]:
    """Réponses de l'API du site (séances, films) et plan du site -> un film par identifiant :
    {id, titre, vo, seances: [Seance], page_salle, detail}. Le site donne l'heure locale de chaque séance."""
    details = {str(m.get("id")): m for m in films if isinstance(m, dict)}
    pages = {m.group(1): m.group(0) for m in re.finditer(rf"{re.escape(URL_SITE)}movies/(\d+)-[^<\s]*", plan)}
    res = []
    for ident, jours in ((seances.get(SALLE_WEBEDIA) or {}).get("schedule") or {}).items():
        brutes = []
        for liste in (jours or {}).values():
            for x in liste or []:
                debut = str(x.get("startsAt") or "")
                if x.get("isExpired") or not re.match(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}", debut):
                    continue
                urls = [u for t in ((x.get("data") or {}).get("ticketing") or []) for u in t.get("urls") or []]
                brutes.append((datetime.fromisoformat(debut[:19]).replace(tzinfo=PARIS),
                               "VO" if VO_SITE in (x.get("tags") or []) else "VF", urls[0] if urls else None))
        detail = details.get(str(ident)) or {}
        titre = str(detail.get("title") or "").strip()
        if not brutes or not titre:
            continue
        versions = {v for _, v, _ in brutes}
        res.append({
            "id": str(ident), "titre": titre, "vo": versions == {"VO"}, "page_salle": pages.get(str(ident)),
            # La version n'est indiquée que si le film passe dans les deux (comme dans le programme).
            "seances": sorted((Seance(debut=d, version=v if len(versions) > 1 else None, reservation=r)
                               for d, v, r in brutes), key=lambda s: s.debut),
            "detail": detail,
        })
    return res


def films_du_site(client: httpx.Client, aujourdhui: date) -> list[dict]:
    debut = datetime.combine(aujourdhui, datetime.min.time())
    r = obtenir(client, URL_SEANCES_SITE, params={
        "from": (debut + timedelta(hours=3)).isoformat(), "to": (debut + timedelta(days=JOURS_SITE)).isoformat(),
        "theaters": json.dumps({"id": SALLE_WEBEDIA, "timeZone": "Europe/Paris"}, separators=(",", ":")),
    })
    try:
        seances = r.json()
        ids = list(((seances.get(SALLE_WEBEDIA) or {}).get("schedule") or {}))
        films = obtenir(client, URL_FILMS_SITE, params=[("basic", "false"), ("castingLimit", "4")]
                        + [("ids", i) for i in ids]).json() if ids else []
    except (ValueError, AttributeError) as e:
        raise ErreurValidation(f"séances du site illisibles : {e}") from e
    try:
        plan = obtenir(client, URL_PLAN_SITE).text
    except ErreurSource:
        plan = ""  # sans plan : pas de page de film, les séances gardent leur lien
    return lire_site(seances, films if isinstance(films, list) else [], plan)


def semaine_cinema(jour: date) -> date:
    """Le mercredi qui ouvre la semaine de cinéma."""
    return jour - timedelta(days=(jour.weekday() - 2) % 7)


def jours_couverts(site: list[dict]) -> set[date]:
    """Jours dont le site donne toutes les séances : ceux en vente, et les trous de quelques jours entre eux (relâche).
    Un trou plus long n'est pas encore ouvert à la vente. Une semaine de cinéma où le site ne vend que des films d'un
    seul jour non plus : une conférence vendue à l'avance ne dit rien des films de sa semaine, ni des jours qui la
    précèdent (fin décembre 2026, celles des 6 et 20 janvier effaçaient les films du 2 au 5). La première semaine en
    vente est ouverte dès deux films : il peut n'y rester qu'une séance de chacun."""
    par_film = [{s.debut.astimezone(PARIS).date() for s in f["seances"]} for f in site]
    jours = set().union(*par_film)
    if not jours:
        return set()
    # Deux films au moins la même semaine, ou un film sur plusieurs jours : ce n'est pas une conférence isolée.
    premiere = semaine_cinema(min(jours))
    en_vente = sum(any(semaine_cinema(j) == premiere for j in film) for film in par_film) > 1
    ouvertes = ({premiere} if en_vente else set()) | {semaine_cinema(j) for film in par_film if len(film) > 1 for j in film}
    tries = sorted(j for j in jours if semaine_cinema(j) in ouvertes)
    couverts = set(tries)
    for a, b in zip(tries, tries[1:]):
        if (b - a).days <= TROU_SITE:
            couverts |= {a + timedelta(days=n) for n in range(1, (b - a).days)}
    return couverts


def reunir(site: list[dict], programme: dict | None) -> dict:
    """Le programme publié : les films du site, complétés par le PDF (voir l'en-tête du module). Sans site, le PDF."""
    if not site:
        return programme or {"films": [], "annonces": [], "tarifs": None}
    programme = programme or {"films": [], "annonces": [], "tarifs": None}
    couverts = jours_couverts(site)
    par_minute = {cle_seance(s.debut): (f, i) for f in site for i, s in enumerate(f["seances"])}
    films = [dict(f, seances=list(f["seances"]), sortie_nationale=False) for f in site]
    par_id = {f["id"]: f for f in films}
    nb_site = {f["id"]: len(f["seances"]) for f in site}
    par_titre = {cle(nettoyer_titre(f["titre"])[0]): f for f in films}
    for p in programme["films"]:
        titre, vo, sortie = nettoyer_titre(p["titre"])
        # Le film du site : celui dont les séances tombent aux mêmes minutes, à défaut le même titre.
        ids = [par_minute[k][0]["id"] for s in p["seances"] if (k := cle_seance(s.debut)) in par_minute]
        cible = par_id[max(set(ids), key=ids.count)] if ids else par_titre.get(cle(titre))
        for s in p["seances"]:
            if (k := cle_seance(s.debut)) in par_minute:
                f, i = par_minute[k]
                g = par_id[f["id"]]
                g["seances"][i] = g["seances"][i].model_copy(update={"tarif": s.tarif, "note": s.note})
            elif s.debut.date() not in couverts:  # annoncée, pas (ou plus) en vente sur le site
                if cible is None:
                    cible = {"id": None, "titre": titre, "vo": vo or p.get("vo", False), "seances": [],
                             "page_salle": None, "detail": None, "sortie_nationale": False}
                    films.append(cible)
                    par_titre[cle(titre)] = cible
                cible["seances"].append(s.model_copy(update={"version": s.version}))
        if cible is not None:
            cible["sortie_nationale"] = cible["sortie_nationale"] or sortie or p.get("sortie_nationale", False)
            if p.get("fiche_pdf"):
                cible["fiche_pdf"] = p["fiche_pdf"]
    for f in films:
        # Le site ne vend encore qu'une version (ses séances n'en portent pas), le programme annonce aussi l'autre :
        # l'étiquette VO du film serait fausse pour ses séances en VF. La version passe alors sur chaque séance du site ;
        # celles du programme qui n'en disent rien restent sans étiquette. Les séances du site sont les premières.
        n = nb_site.get(f["id"], 0)
        du_site, autre = ("VO", "VF") if f["vo"] else ("VF", "VO")
        if n and not any(s.version for s in f["seances"][:n]) and any(s.version == autre for s in f["seances"][n:]):
            f["vo"] = False
            f["seances"][:n] = [s.model_copy(update={"version": du_site}) for s in f["seances"][:n]]
        f["seances"].sort(key=lambda s: s.debut)
    return {"films": films, "annonces": programme["annonces"], "tarifs": programme["tarifs"]}


def date_de_sortie(f: dict, fiche: Fiche | None = None) -> date | None:
    """Sortie en France : la date du site du cinéma (base AlloCiné), à défaut celle de TMDB."""
    site, tmdb = _jour_iso((f.get("detail") or {}).get("release")), fiche.sortie_france if fiche else None
    if site and tmdb and site != tmdb:
        log.info("cinéma : « %s » sort le %s d'après le site, le %s d'après TMDB ; date du site retenue", f["titre"], site, tmdb)
    return site or tmdb


def jour_de_sortie(f: dict, sortie: date | None, annoncee: bool) -> date | None:
    """Jour qui porte « Sortie nationale » : la date de sortie. Inconnue, et si le programme annonce une sortie nationale,
    le jour de la première séance, avant-premières annoncées mises à part, à condition que ce soit un mercredi, jour
    des sorties en France : sinon les premières séances manquent, ou c'est une avant-première non signalée. Dans le
    doute, aucun : pas d'étiquette plutôt qu'une fausse."""
    if sortie or not annoncee:
        return sortie
    premier = min((s.debut.astimezone(PARIS).date() for s in f["seances"] if not est_avant_premiere(s, None)), default=None)
    return premier if premier and premier.weekday() == 2 else None


def est_avant_premiere(s: Seance, sortie: date | None) -> bool:
    """Séance d'avant la date de sortie, ou annoncée comme telle dans le programme."""
    return bool(sortie and s.debut.astimezone(PARIS).date() < sortie or _AVANT_PREMIERE.search(s.note or ""))


def _noter_avant_premiere(s: Seance) -> Seance:
    """La mention dans la note aussi : les versions de l'app jusqu'à la 1.3.0 n'ont pas l'étiquette."""
    if _AVANT_PREMIERE.search(s.note or ""):
        return s
    return s.model_copy(update={"note": f"{AVANT_PREMIERE}. {s.note}" if s.note else AVANT_PREMIERE})


def _jour_iso(valeur: Any) -> date | None:
    try:
        return date.fromisoformat(str(valeur)[:10]) if valeur else None
    except ValueError:
        return None


DEBUT_AFFICHES_SITE = 2 * 10**15  # affiches du site : DEBUT_AFFICHES_SITE + identifiant du film sur la plateforme


def fiche_du_site(detail: dict, affiche: str | None, page: str | None) -> Fiche:
    """Fiche tirée du site (film inconnu de TMDB) : tmdb = 0, le lien mène à la page du film sur le site."""
    titre = str(detail.get("title") or "").strip()
    original = str(detail.get("originalTitle") or "").strip()
    synopsis = (detail.get("synopsis") or (detail.get("locale") or {}).get("synopsis") or "").strip() or None
    sortie = _jour_iso(detail.get("release"))
    return Fiche(
        tmdb=0, titre=titre, titre_original=original if original and cle(original) != cle(titre) else None,
        annee=sortie.year if sortie else None, realisateurs=[str(x) for x in detail.get("direction") or []],
        distribution=[str(x) for x in detail.get("casting") or []][:4],
        duree_min=int(detail["runtime"]) // 60 if str(detail.get("runtime") or "").isdigit() and int(detail["runtime"]) else None,
        genres=[g.strip() for g in str(detail.get("genres") or "").split(",") if g.strip()],
        synopsis=synopsis, resume=premiere_phrase(synopsis), affiche=affiche, page_tmdb=page or URL_SITE)


def indices_tmdb(f: dict) -> dict | None:
    """Ce que le site dit du film, pour trouver le bon dans TMDB : identifiant AlloCiné, titre original, année de sortie,
    réalisateurs (des faits, pas du contenu : rien n'en est republié)."""
    d = f.get("detail")
    if not d or not str(f.get("id") or "").isdigit():
        return None
    sortie = _jour_iso(d.get("release"))
    return {"allocine": str(f["id"]), "titre_original": str(d.get("originalTitle") or "").strip() or None,
            "annee": sortie.year if sortie else None, "realisateurs": [str(x) for x in d.get("direction") or []]}


def affiches_du_site(client: httpx.Client, films: list[dict], public: Path) -> dict[str, str]:
    """Affiche de chaque film du site {id: affiches/<nombre>.jpg}, publiée une fois ; celles des films qui ne passent
    plus sont retirées."""
    dossier = public / DOSSIER_AFFICHES
    res: dict[str, str] = {}
    for f in films:
        url = (f.get("detail") or {}).get("poster")
        if not f.get("id") or not str(f["id"]).isdigit() or not url:
            continue
        nom = f"{DEBUT_AFFICHES_SITE + int(f['id'])}.jpg"
        cible = dossier / nom
        if not cible.exists():
            try:
                jpeg = affiche_jpeg(obtenir(client, url).content)
            except ErreurSource as e:
                log.warning("affiche du site %s : %s", f["id"], e)
                continue
            if not jpeg:
                continue
            dossier.mkdir(parents=True, exist_ok=True)
            tmp = cible.with_name(f".{nom}.tmp")
            tmp.write_bytes(jpeg)
            tmp.chmod(0o644)
            tmp.replace(cible)
        res[f["id"]] = f"{DOSSIER_AFFICHES}/{nom}"
    if dossier.is_dir():
        utiles = {Path(c).name for c in res.values()}
        for vieux in dossier.glob("*.jpg"):
            if vieux.stem.isdigit() and int(vieux.stem) >= DEBUT_AFFICHES_SITE and vieux.name not in utiles:
                vieux.unlink(missing_ok=True)
    return res


def id_drive(url: str) -> str | None:
    m = re.search(r"/d/([A-Za-z0-9_-]{10,})", url) or re.search(r"[?&]id=([A-Za-z0-9_-]{10,})", url)
    return m.group(1) if m else None


class CollecteurCinema(Collecteur[DonneesCinema]):
    module = "cinema"
    source = "Cinéma Le Sévigné (séances du site de la salle, programme mensuel)"
    licence = "Séances et réservation : site du cinéma Le Sévigné (cinesevigne.fr) ; fiches des films : TMDB"
    url_source = URL_SITE
    fraicheur = timedelta(hours=12)
    modele_donnees = DonneesCinema

    def __init__(self, chemin: Path = SAISIE) -> None:
        self.config = (yaml.safe_load(chemin.read_text(encoding="utf-8")) or {}).get("cinema") or {}
        self._dossiers: tuple[Path, Path] | None = None

    def executer(self, publieur: Publieur, sante: Sante, client: httpx.Client | None = None,
                 maintenant: datetime | None = None):
        self._dossiers = (publieur.dossier, sante.chemin.parent)  # affiches publiées, cache des fiches
        self._maintenant = maintenant
        return super().executer(publieur, sante, client, maintenant)

    def _lire(self, client: httpx.Client, lien: str, aujourdhui: date) -> tuple[bytes, dict]:
        ident = id_drive(lien)
        if not ident:
            raise ErreurValidation(f"lien du programme illisible : {lien!r} (site de la salle ou saisie/cinema.yaml)")
        pdf = obtenir(client, "https://drive.google.com/uc", params={"export": "download", "id": ident}).content
        if not pdf.startswith(b"%PDF"):
            raise ErreurValidation("le programme téléchargé n'est pas un PDF (lien privé ou déplacé ?)")
        return pdf, lire_programme(pdf, aujourdhui)

    def telecharger(self, client: httpx.Client) -> Any:
        maintenant = self._maintenant or datetime.now(PARIS)
        aujourdhui = maintenant.astimezone(PARIS).date()
        liens, tous = [self.config.get("grille", "")], []
        try:
            tous = programmes_du_site(obtenir(client, URL_SITE).text, aujourdhui)
            liens = programmes_utiles(grilles_du_site_depuis(tous), aujourdhui) or liens
        except ErreurSource:
            pass  # site injoignable : le lien saisi prend le relais

        def lire_le_mois(lien: str) -> tuple[str, bytes, dict]:
            """Le programme préféré du mois ; illisible (PDF en images…), le suivant publié pour ce mois."""
            mois = next((d for d, l in tous if l == lien), None)
            candidats = [lien] + [l for d, l in tous if d == mois and l != lien]
            erreur: Exception | None = None
            for c in candidats:
                try:
                    return (c, *self._lire(client, c, aujourdhui))
                except (ErreurSource, ErreurValidation) as e:
                    if len(candidats) > 1:
                        log.warning("cinéma : programme %s illisible, essai du suivant : %s", c, e)
                    erreur = e
            raise erreur  # type: ignore[misc]

        site: list[dict] = []
        try:
            site = films_du_site(client, aujourdhui)
        except (ErreurSource, ErreurValidation) as e:
            log.warning("cinéma : séances du site indisponibles, programme PDF seul : %s", e)
        # Le programme principal doit se lire (sauf si le site donne les séances) ; un voisin illisible (pas encore en
        # ligne, autre mise en page) est seulement signalé dans le journal.
        try:
            lien, pdf, principal = lire_le_mois(liens[0])
            programmes = [principal]
            for autre in liens[1:]:
                try:
                    programmes.append(lire_le_mois(autre)[2])
                except (ErreurSource, ErreurValidation) as e:
                    log.warning("cinéma : programme voisin %s ignoré : %s", autre, e)
            programme: dict | None = corriger(fusionner(programmes), self.config.get("corrections") or [])
        except (ErreurSource, ErreurValidation) as e:
            if not site:
                raise
            log.warning("cinéma : programme PDF illisible, séances du site seules : %s", e)
            lien, pdf, programme = URL_SITE, b"", None
        grille = reunir(site, programme)
        fiches: dict[str, Fiche] = {}
        if self._dossiers:
            debut_journee = datetime.combine(maintenant.astimezone(PARIS).date(), datetime.min.time(), PARIS)
            a_venir = []
            for f in grille["films"]:
                if any(s.debut >= debut_journee for s in f["seances"]):
                    titre, _, sortie = nettoyer_titre(f["titre"])
                    a_venir.append({"titre": titre, "sortie_nationale": sortie or f.get("sortie_nationale", False),
                                    "site": indices_tmdb(f)})
            fiches = FichesFilms(*self._dossiers, self.config.get("fiches")).completer(client, a_venir, maintenant)
            # Puis la fiche du site si l'association l'autorise (film inconnu de TMDB, ou affiche manquante), enfin
            # celle du journal. Sans autorisation, les affiches du site déjà publiées sont retirées.
            avec_site = bool(self.config.get("fiches_du_site"))
            affiches = affiches_du_site(client, [f for f in grille["films"] if f.get("detail") and avec_site],
                                        self._dossiers[0])
            for f in grille["films"] if avec_site else []:
                titre = nettoyer_titre(f["titre"])[0]
                if not f.get("detail") or titre not in {a["titre"] for a in a_venir}:
                    continue
                if (connue := fiches.get(titre)) is None:
                    fiches[titre] = fiche_du_site(f["detail"], affiches.get(f["id"]), f.get("page_salle"))
                elif not connue.affiche and affiches.get(f["id"]):
                    fiches[titre] = connue.model_copy(update={"affiche": affiches[f["id"]]})
            fiches = completer_par_le_journal(grille, fiches, self._dossiers[0], lien, {f["titre"] for f in a_venir})
        return {"pdf": pdf, "lien": lien, "grille": grille, "fiches": fiches}

    def valider(self, brut: Any) -> None:
        pass  # la lecture elle-même valide : voir convertir()

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesCinema:
        aujourdhui = maintenant.astimezone(PARIS).date()
        g = brut.get("grille") or lire_programme(brut["pdf"], aujourdhui)
        if not any(f["seances"] for f in g["films"]):
            raise ErreurValidation("aucune séance, ni sur le site ni dans le programme")
        debut_journee = datetime.combine(aujourdhui, datetime.min.time(), PARIS)
        films = []
        for f in g["films"]:
            seances = sorted((s for s in f["seances"] if s.debut >= debut_journee), key=lambda s: s.debut)
            if not seances:
                continue
            titre, vo, sortie = nettoyer_titre(f["titre"])
            vo, sortie = vo or f.get("vo", False), sortie or f.get("sortie_nationale", False)
            # « Avant-première » et « Sortie nationale » (le jour même seulement) : une entrée par étiquette, car les
            # applications affichent l'étiquette du film à toutes ses séances.
            fiche = brut.get("fiches", {}).get(titre)
            date_sortie = date_de_sortie(f, fiche)
            jour = jour_de_sortie(f, date_sortie, annoncee=sortie)
            avant = [s for s in seances if est_avant_premiere(s, date_sortie)]
            le_jour_meme = [s for s in seances if s not in avant and s.debut.astimezone(PARIS).date() == jour]
            ensuite = [s for s in seances if s not in avant and s not in le_jour_meme]
            for groupe, avant_premiere, sortie_nationale in (([_noter_avant_premiere(s) for s in avant], True, False),
                                                             (le_jour_meme, False, True), (ensuite, False, False)):
                if groupe:
                    films.append(Film(titre=titre, vo=vo, sortie_nationale=sortie_nationale, avant_premiere=avant_premiere,
                                      seances=groupe, fiche=fiche, page_salle=f.get("page_salle")))
        films.sort(key=lambda f: f.seances[0].debut)
        return DonneesCinema(salle=self.config.get("nom", "Cinéma Le Sévigné"), adresse=self.config.get("adresse"),
                             films=films, annonces=g["annonces"], tarifs=g["tarifs"], grille=brut["lien"])

    def valide_jusqu_a(self, donnees: DonneesCinema, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=2)
