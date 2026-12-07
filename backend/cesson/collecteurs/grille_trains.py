"""Changements à venir de la grille SNCF à la halte de Cesson (« le 7h08 passe à 7h06 à partir du 14/12 »).

Les horaires extraits du GTFS couvrent cinq semaines. Pour chaque jour de la semaine, on compare le premier jour
à venir (la grille actuelle) aux suivants : un départ qui disparaît, ou apparaît, et le reste jusqu'à la fin de
l'horizon (au moins deux semaines de suite) est un changement durable. Les absences d'un jour (travaux, veille de
fête) ne comptent pas, et les jours fériés sont écartés : ils suivent la grille du dimanche ou du samedi.

Un départ disparu et un départ apparu le même jour, dans la même direction, à 15 min au plus l'un de l'autre, sont
le même train déplacé. Le téléphone s'en sert pour faire suivre un train favori ; le Pi, pour prévenir le
développeur (ntfy) quand la grille va changer.
"""

from __future__ import annotations

from datetime import date, datetime, timedelta

from ..commun.feries import ferie
from ..commun.modele import Modele

ECART_MAX_MIN = 15  # au-delà, ce n'est plus le même train
SEMAINES_ANALYSEES = 5
OCCURRENCES_MIN = 2  # un changement doit tenir au moins deux semaines de suite


class ChangementGrille(Modele):
    """Départ régulier qui change à partir d'une date : déplacé (avant et après), supprimé (sans après) ou nouveau
    (sans avant). Heures de Paris, « 07:08 »."""
    direction: str
    avant: str | None = None
    apres: str | None = None
    destination: str
    a_partir_du: date  # premier jour concerné
    jours: list[int]  # jours de la semaine concernés, 1 = lundi … 7 = dimanche


Cle = tuple[str, str]  # (direction, « HH:MM »)


def grilles_par_jour(departs: list[tuple[datetime, str, str]], debut: date, nb_jours: int) -> dict[date, set[Cle]]:
    """departs : (heure de Paris, direction, destination). Les jours sans aucun départ (au-delà de la fin du GTFS)
    sont écartés : on ne sait rien d'eux."""
    jours: dict[date, set[Cle]] = {debut + timedelta(days=i): set() for i in range(nb_jours)}
    for local, direction, _ in departs:
        if local.date() in jours:
            jours[local.date()].add((direction, local.strftime("%H:%M")))
    return {j: s for j, s in jours.items() if s}


def _minutes(heure: str) -> int:
    h, m = heure.split(":")
    return int(h) * 60 + int(m)


def _bascule(presences: list[bool], etat_initial: bool) -> int | None:
    """Indice à partir duquel toutes les présences diffèrent de l'état initial, s'il en reste assez."""
    i = len(presences)
    while i > 0 and presences[i - 1] != etat_initial:
        i -= 1
    return i if len(presences) - i >= OCCURRENCES_MIN else None


def changements_grille(departs: list[tuple[datetime, str, str]], aujourdhui: date) -> list[ChangementGrille]:
    grilles = grilles_par_jour(departs, aujourdhui, 7 * SEMAINES_ANALYSEES)
    destinations = {(d, local.strftime("%H:%M")): dest for local, d, dest in departs}
    # (jour de la semaine, direction, date) -> heures disparues, heures apparues
    retraits: dict[tuple[int, str, date], list[str]] = {}
    ajouts: dict[tuple[int, str, date], list[str]] = {}
    for jour_semaine in range(1, 8):
        occurrences = sorted(j for j in grilles if j.isoweekday() == jour_semaine and not ferie(j))
        if len(occurrences) < 1 + OCCURRENCES_MIN:
            continue
        reference, suite = occurrences[0], occurrences[1:]
        actuelle = grilles[reference]
        for cle in actuelle.union(*(grilles[j] for j in suite)):
            avant = cle in actuelle
            i = _bascule([cle in grilles[j] for j in suite], avant)
            if i is not None:
                cible = retraits if avant else ajouts
                cible.setdefault((jour_semaine, cle[0], suite[i]), []).append(cle[1])

    # Appariement : le départ apparu le plus proche d'un départ disparu, dans la limite de 15 min.
    trouves: dict[tuple[str, str | None, str | None], tuple[date, set[int]]] = {}

    def noter(direction: str, avant: str | None, apres: str | None, jour: date, jour_semaine: int) -> None:
        cle = (direction, avant, apres)
        premier, jours = trouves.get(cle, (jour, set()))
        trouves[cle] = (min(premier, jour), jours | {jour_semaine})

    for (js, direction, jour) in sorted(retraits.keys() | ajouts.keys()):
        partis = list(retraits.get((js, direction, jour), []))
        venus = list(ajouts.get((js, direction, jour), []))
        paires = sorted((abs(_minutes(a) - _minutes(b)), a, b) for a in partis for b in venus)
        for ecart, a, b in paires:
            if ecart <= ECART_MAX_MIN and a in partis and b in venus:
                partis.remove(a)
                venus.remove(b)
                noter(direction, a, b, jour, js)
        for a in partis:
            noter(direction, a, None, jour, js)
        for b in venus:
            noter(direction, None, b, jour, js)

    return sorted(
        (ChangementGrille(direction=d, avant=a, apres=b, a_partir_du=jour, jours=sorted(jours),
                          destination=destinations.get((d, b or a), ""))
         for (d, a, b), (jour, jours) in trouves.items()),
        key=lambda c: (c.a_partir_du, c.direction, c.avant or c.apres or ""))


def cle(c: ChangementGrille) -> str:
    return f"{c.a_partir_du}|{c.direction}|{c.avant or ''}|{c.apres or ''}"


def resume(changements: list[ChangementGrille]) -> str:
    """Texte de l'alerte ntfy : un paragraphe par date de changement."""
    def h(x: str) -> str:
        return f"{int(x[:2])}h{x[3:]}"

    blocs = []
    for jour in sorted({c.a_partir_du for c in changements}):
        lot = [c for c in changements if c.a_partir_du == jour]
        lignes = []
        for c in lot:
            quoi = (f"{h(c.avant)} → {h(c.apres)}" if c.avant and c.apres
                    else f"{h(c.avant)} supprimé" if c.avant else f"{h(c.apres)} nouveau")
            lignes.append(f"• {quoi} vers {c.destination or c.direction}")
        deplaces = sum(bool(c.avant and c.apres) for c in lot)
        supprimes = sum(c.apres is None for c in lot)
        nouveaux = sum(c.avant is None for c in lot)
        blocs.append(f"À partir du {jour.strftime('%d/%m')} : {deplaces} décalé(s), {supprimes} supprimé(s), "
                     f"{nouveaux} nouveau(x)\n" + "\n".join(lignes[:30]) + ("\n…" if len(lignes) > 30 else ""))
    return "[cesson] Grille SNCF de la halte\n" + "\n\n".join(blocs)
