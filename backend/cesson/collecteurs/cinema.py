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

Réservation : le site de la salle (plateforme Webedia) publie ses séances en JSON, chacune avec son lien vers la
billetterie (voir reservations_du_site). Chaque séance du programme prend le lien de la séance qui commence à la même
minute (une seule salle) ; chaque film, la page du site qui liste ses séances. Site injoignable ou séance pas encore en
vente : pas de lien, le programme reste publié.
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
from pdfminer.layout import LTChar, LTFigure, LTImage, LTTextContainer, LTTextLine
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
URL_PLAN_SITE = f"{URL_SITE}sitemap-0.xml"
JOURS_RESERVATION = 45  # la billetterie ouvre les séances au fil du mois
MOIS_GRILLE = ["janvier", "fevrier", "mars", "avril", "mai", "juin", "juillet", "aout", "septembre", "octobre",
               "novembre", "decembre"]
COLONNE_TITRES = 270  # au-delà, on est dans les colonnes des jours
TOLERANCE_LIGNE = 2.5

MOIS = {"janvier": 1, "février": 2, "fevrier": 2, "mars": 3, "avril": 4, "mai": 5, "juin": 6, "juillet": 7,
        "août": 8, "aout": 8, "septembre": 9, "octobre": 10, "novembre": 11, "décembre": 12, "decembre": 12}
ABREGES = {"janv": 1, "févr": 2, "fevr": 2, "fév": 2, "avr": 4, "juil": 7, "sept": 9, "oct": 10, "nov": 11, "déc": 12, "dec": 12}
_HEURE = re.compile(r"^(\d{1,2})h(\d{2})(\*?)$")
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
    sortie_nationale: bool = False
    seances: list[Seance]
    fiche: Fiche | None = None  # facultative : film non reconnu, ou TMDB injoignable
    page_salle: str | None = None  # page du film sur le site du cinéma (séances et réservation)


class DonneesCinema(Modele):
    salle: str
    adresse: str | None = None
    films: list[Film]  # séances à venir seulement, films triés par prochaine séance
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
    annonces: list[str] = []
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
                annonces.append(m.texte)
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
        if not fusionnes:
            continue
        centres = [(b[0].y + b[-1].y) / 2 for b in fusionnes]

        for h in heures:
            k = min(range(len(fusionnes)), key=lambda j: abs(centres[j] - h.y))
            b = fusionnes[k]
            titre_brut = " ".join(l.texte for l in b if not l.texte.startswith("*") and not any(
                x.texte.startswith("*") and x.y < l.y for x in b))
            note = " ".join(l.texte for l in b if l.texte.startswith("*") or any(
                x.texte.startswith("*") and x.y < l.y for x in b)).lstrip("* ").strip() or None
            jour = dates[min(range(7), key=lambda c: abs(colonnes[c] - h.x))]
            hh, mm, etoile = _HEURE.match(h.texte).groups()
            tarif = None
            for p in prix:
                if abs(p.x - h.x) < 20 and 0 < p.y - h.y < 16:
                    euros, cents = _PRIX.match(p.texte).groups()
                    tarif = f"{euros},{(cents or '00').ljust(2, '0')} €"
            f = films.setdefault(cle(titre_brut), {"titre": titre_brut, "seances": []})
            f["seances"].append(Seance(
                debut=datetime(jour.year, jour.month, jour.day, int(hh), int(mm), tzinfo=PARIS),
                tarif=tarif, note=note if etoile else None,
            ))
    # Une annonce sur deux lignes : la seconde continue la première tant que celle-ci ne finit pas une phrase.
    recollees: list[str] = []
    for a in annonces:
        if recollees and not recollees[-1].endswith((".", "!", "?")):
            recollees[-1] = f"{recollees[-1]} {a}"
        else:
            recollees.append(a)
    return {"films": list(films.values()), "annonces": recollees, "tarifs": tarifs}


JOURS_SEMAINE = ["lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"]
_SEANCE = re.compile(r"^(lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)\s+(\d{1,2})(?:er)?\s+([a-zéèûô]+)\.?\s+"
                     r"à\s+(\d{1,2})\s?h\s?(\d{2})?\s*(.*)$", re.I)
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
            for m in sorted((m for m in colonne if m.y > marque), key=lambda m: m.y):
                s = _SEANCE.match(m.texte)
                if s:
                    jour, num, mois_nom, hh, mm, reste = s.groups()
                    d = _date_seance(jour, int(num), mois_nom, annee, mois_journal)
                    if d is None:
                        raise ErreurValidation(f"séance « {m.texte} » : date impossible")
                    seances.append({"debut": datetime(d.year, d.month, d.day, int(hh), int(mm or 0), tzinfo=PARIS),
                                    "reste": reste, "note": []})
                elif seances:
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
            if vieux.stem.isdigit() and int(vieux.stem) >= DEBUT_AFFICHES_JOURNAL and vieux.name not in utiles:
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
            d["seances"] += [s for s in f["seances"] if s.debut not in connues]
            d["vo"] = d.get("vo", False) or f.get("vo", False)
            d["sortie_nationale"] = d.get("sortie_nationale", False) or f.get("sortie_nationale", False)
            if not d.get("fiche_pdf") and f.get("fiche_pdf"):
                d["fiche_pdf"] = f["fiche_pdf"]
        annonces += [a for a in g["annonces"] if a not in annonces]
    return {"films": list(films.values()), "annonces": annonces,
            "tarifs": next((g["tarifs"] for g in programmes if g["tarifs"]), None)}


def cle_seance(debut: datetime) -> str:
    """Heure locale à la minute : « 2026-12-04T20:30 »."""
    return debut.astimezone(PARIS).strftime("%Y-%m-%dT%H:%M")


def lire_reservations(seances: dict, plan: str) -> tuple[dict[str, tuple[str, str]], dict[str, str]]:
    """Réponse de l'API des séances (et plan du site) -> {minute: (film, lien de réservation)}, {film: page du film}."""
    liens = {}
    for film, jours in ((seances.get(SALLE_WEBEDIA) or {}).get("schedule") or {}).items():
        for liste in (jours or {}).values():
            for x in liste or []:
                urls = [u for t in ((x.get("data") or {}).get("ticketing") or []) for u in t.get("urls") or []]
                debut = str(x.get("startsAt") or "")
                if urls and not x.get("isExpired") and re.match(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}", debut):
                    liens[debut[:16]] = (str(film), urls[0])
    pages = {m.group(1): m.group(0) for m in re.finditer(rf"{re.escape(URL_SITE)}movies/(\d+)-[^<\s]*", plan)}
    return liens, pages


def reservations_du_site(client: httpx.Client, aujourdhui: date) -> tuple[dict[str, tuple[str, str]], dict[str, str]]:
    debut = datetime.combine(aujourdhui, datetime.min.time())
    r = obtenir(client, URL_SEANCES_SITE, params={
        "from": (debut + timedelta(hours=3)).isoformat(), "to": (debut + timedelta(days=JOURS_RESERVATION)).isoformat(),
        "theaters": json.dumps({"id": SALLE_WEBEDIA, "timeZone": "Europe/Paris"}, separators=(",", ":")),
    })
    try:
        seances = r.json()
    except ValueError as e:
        raise ErreurValidation(f"séances du site : réponse non JSON : {e}") from e
    try:
        plan = obtenir(client, URL_PLAN_SITE).text
    except ErreurSource:
        plan = ""  # sans plan : pas de page de film, les séances gardent leur lien
    return lire_reservations(seances if isinstance(seances, dict) else {}, plan)


def id_drive(url: str) -> str | None:
    m = re.search(r"/d/([A-Za-z0-9_-]{10,})", url) or re.search(r"[?&]id=([A-Za-z0-9_-]{10,})", url)
    return m.group(1) if m else None


class CollecteurCinema(Collecteur[DonneesCinema]):
    module = "cinema"
    source = "Cinéma Le Sévigné (programme mensuel des séances)"
    licence = "Informations publiques du cinéma Le Sévigné"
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

        # Le programme principal doit se lire ; un voisin illisible (pas encore en ligne, autre mise en page) est
        # seulement signalé dans le journal.
        lien, pdf, principal = lire_le_mois(liens[0])
        programmes = [principal]
        for autre in liens[1:]:
            try:
                programmes.append(lire_le_mois(autre)[2])
            except (ErreurSource, ErreurValidation) as e:
                log.warning("cinéma : programme voisin %s ignoré : %s", autre, e)
        grille = fusionner(programmes)
        fiches: dict[str, Fiche] = {}
        if self._dossiers:
            debut_journee = datetime.combine(maintenant.astimezone(PARIS).date(), datetime.min.time(), PARIS)
            a_venir = []
            for f in grille["films"]:
                if any(s.debut >= debut_journee for s in f["seances"]):
                    titre, _, sortie = nettoyer_titre(f["titre"])
                    a_venir.append({"titre": titre, "sortie_nationale": sortie or f.get("sortie_nationale", False)})
            fiches = FichesFilms(*self._dossiers, self.config.get("fiches")).completer(client, a_venir, maintenant)
            fiches = completer_par_le_journal(grille, fiches, self._dossiers[0], lien, {f["titre"] for f in a_venir})
        try:
            reservations, pages = reservations_du_site(client, aujourdhui)
        except (ErreurSource, ErreurValidation) as e:
            log.warning("cinéma : liens de réservation indisponibles : %s", e)
            reservations, pages = {}, {}
        return {"pdf": pdf, "lien": lien, "grille": grille, "fiches": fiches,
                "reservations": reservations, "pages": pages}

    def valider(self, brut: Any) -> None:
        pass  # la lecture elle-même valide : voir convertir()

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesCinema:
        aujourdhui = maintenant.astimezone(PARIS).date()
        g = brut.get("grille") or lire_programme(brut["pdf"], aujourdhui)
        if not any(f["seances"] for f in g["films"]):
            raise ErreurValidation("aucune séance lue dans la grille")
        debut_journee = datetime.combine(aujourdhui, datetime.min.time(), PARIS)
        reservations, pages = brut.get("reservations") or {}, brut.get("pages") or {}
        films = []
        for f in g["films"]:
            seances = sorted((s for s in f["seances"] if s.debut >= debut_journee), key=lambda s: s.debut)
            if not seances:
                continue
            titre, vo, sortie = nettoyer_titre(f["titre"])
            vo, sortie = vo or f.get("vo", False), sortie or f.get("sortie_nationale", False)
            reservees = [reservations.get(cle_seance(s.debut)) for s in seances]
            seances = [s.model_copy(update={"reservation": r[1]}) if r else s for s, r in zip(seances, reservees)]
            # Page du film : celle du film le plus souvent trouvé à ses horaires (une séance peut avoir changé).
            ids = [r[0] for r in reservees if r]
            page = pages.get(max(set(ids), key=ids.count)) if ids else None
            films.append(Film(titre=titre, vo=vo, sortie_nationale=sortie, seances=seances,
                              fiche=brut.get("fiches", {}).get(titre), page_salle=page))
        films.sort(key=lambda f: f.seances[0].debut)
        return DonneesCinema(salle=self.config.get("nom", "Cinéma Le Sévigné"), adresse=self.config.get("adresse"),
                             films=films, annonces=g["annonces"], tarifs=g["tarifs"], grille=brut["lien"])

    def valide_jusqu_a(self, donnees: DonneesCinema, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=2)
