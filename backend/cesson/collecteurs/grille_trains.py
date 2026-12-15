"""Changements à venir de la grille SNCF à la halte de Cesson (« le 7h08 passe à 7h06 à partir du 14/12 »).

Les horaires extraits du GTFS couvrent cinq semaines. Pour chaque jour de la semaine, on compare le premier jour
à venir (la grille actuelle) aux suivants : un départ qui disparaît, ou apparaît, et le reste jusqu'à la fin de
l'horizon (au moins deux semaines de suite) est un changement durable. Les absences d'un jour (travaux, veille de
fête) ne comptent pas, et les jours fériés sont écartés : ils suivent la grille du dimanche ou du samedi.

Un départ disparu et un départ apparu le même jour, dans la même direction, sont le même train déplacé s'ils portent
le même numéro de TER (la SNCF le garde d'un service à l'autre : le 855207 est passé de 7h08 à 7h06 le 14/12/2026),
à 90 min au plus l'un de l'autre ; sinon, s'ils sont à 15 min au plus l'un de l'autre. Le téléphone s'en sert pour faire suivre un train favori ; le Pi, pour prévenir le
développeur (ntfy) quand la grille va changer.
"""

from __future__ import annotations

from datetime import date, datetime, timedelta

from ..commun.feries import ferie
from ..commun.modele import Modele

ECART_MAX_MIN = 15  # au-delà, sans le même numéro, ce n'est plus le même train
ECART_MAX_NUMERO_MIN = 90  # même numéro de TER : le train peut avoir bougé davantage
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
    numero: str | None = None  # numéro du TER, quand le rapprochement s'est fait par lui


Cle = tuple[str, str]  # (direction, « HH:MM »)
# (heure de Paris, direction, destination[, numéro du TER])
Depart = tuple[datetime, str, str] | tuple[datetime, str, str, str | None]


def grilles_par_jour(departs: list[Depart], debut: date, nb_jours: int) -> dict[date, set[Cle]]:
    """Les jours sans aucun départ (au-delà de la fin du GTFS) sont écartés : on ne sait rien d'eux."""
    jours: dict[date, set[Cle]] = {debut + timedelta(days=i): set() for i in range(nb_jours)}
    for local, direction, *_ in departs:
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


def changements_grille(departs: list[Depart], aujourdhui: date) -> list[ChangementGrille]:
    grilles = grilles_par_jour(departs, aujourdhui, 7 * SEMAINES_ANALYSEES)
    destinations = {(d, local.strftime("%H:%M")): dest for local, d, dest, *_ in departs}
    # (jour de la semaine, direction, « HH:MM ») -> numéros des TER qui partent à cette heure ce jour-là
    numeros: dict[tuple[int, str, str], set[str]] = {}
    for local, d, _, *reste in departs:
        if reste and reste[0]:
            numeros.setdefault((local.isoweekday(), d, local.strftime("%H:%M")), set()).add(reste[0])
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
    trouves: dict[tuple[str, str | None, str | None], tuple[date, set[int], str | None]] = {}

    def noter(direction: str, avant: str | None, apres: str | None, jour: date, jour_semaine: int,
              numero: str | None = None) -> None:
        cle = (direction, avant, apres)
        premier, jours, n = trouves.get(cle, (jour, set(), numero))
        trouves[cle] = (min(premier, jour), jours | {jour_semaine}, n or numero)

    for (js, direction, jour) in sorted(retraits.keys() | ajouts.keys()):
        partis = list(retraits.get((js, direction, jour), []))
        venus = list(ajouts.get((js, direction, jour), []))
        # D'abord le même numéro de TER (jusqu'à 90 min d'écart), puis l'heure la plus proche (15 min au plus).
        paires = sorted((abs(_minutes(a) - _minutes(b)), a, b) for a in partis for b in venus)
        for ecart, a, b in paires:
            communs = numeros.get((js, direction, a), set()) & numeros.get((js, direction, b), set())
            if communs and ecart <= ECART_MAX_NUMERO_MIN and a in partis and b in venus:
                partis.remove(a)
                venus.remove(b)
                noter(direction, a, b, jour, js, min(communs))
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
                          destination=destinations.get((d, b or a), ""), numero=n)
         for (d, a, b), (jour, jours, n) in trouves.items()),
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


# --- Ce que le Pi décide pour le téléphone (étape 2 : la grille change sans mise à jour de l'app) ------------------

HISTORIQUE = timedelta(days=60)  # changements passés publiés : un téléphone resté éteint rattrape son train favori
ANNONCE_AVANT = timedelta(days=14)  # l'annonce d'une nouvelle grille paraît deux semaines avant…
ANNONCE_APRES = timedelta(days=3)  # … et reste trois jours après

JOURS = ["lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"]
MOIS = ["janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre",
        "décembre"]


def encore_vrai(c: ChangementGrille, grilles: dict[date, set[Cle]]) -> bool:
    """Le changement se lit-il encore dans la grille extraite ? Vrai si aucun jour concerné n'y figure (on ne sait
    rien), ou si la plupart des jours concernés suivent bien la nouvelle grille."""
    jours = [j for j in grilles if j >= c.a_partir_du and j.isoweekday() in c.jours and not ferie(j)]
    if not jours:
        return True
    conformes = sum((c.apres is None or (c.direction, c.apres) in grilles[j])
                    and (c.avant is None or (c.direction, c.avant) not in grilles[j]) for j in jours)
    return 2 * conformes >= len(jours)


def fusionner(historique: list[ChangementGrille], detectes: list[ChangementGrille], aujourdhui: date,
              departs: list[Depart] | None = None) -> list[ChangementGrille]:
    """Historique des changements : ceux détectés aujourd'hui, plus ceux déjà connus, gardés 60 jours après leur date.

    Un changement à venir n'est plus détecté la semaine où il arrive (la grille de référence est déjà la nouvelle) :
    il reste dans l'historique tant que la grille extraite ([departs]) le confirme ; s'il la contredit, la SNCF l'a
    annulé et il disparaît.
    """
    grilles = grilles_par_jour(departs, aujourdhui, 7 * SEMAINES_ANALYSEES) if departs else {}
    garde = {cle(c): c for c in historique
             if aujourdhui - HISTORIQUE <= c.a_partir_du and (c.a_partir_du <= aujourdhui or encore_vrai(c, grilles))}
    garde.update({cle(c): c for c in detectes})
    # Un même train déplacé, vu d'un jour à l'autre, change de date apparente : le lundi 7 déc., le 7h08 → 7h06 part
    # du 14 ; vu le mardi 8, la grille de référence des lundis est déjà la nouvelle, et il ne part plus que du 15
    # (mardi-vendredi). C'est le même changement : on garde la date la plus ancienne et tous les jours.
    uniques: dict[tuple[str, str | None, str | None], ChangementGrille] = {}
    for c in sorted(garde.values(), key=lambda c: c.a_partir_du):
        k = (c.direction, c.avant, c.apres)
        if k in uniques:
            u = uniques[k]
            uniques[k] = u.model_copy(update={"jours": sorted(set(u.jours) | set(c.jours)),
                                              "numero": u.numero or c.numero})
        else:
            uniques[k] = c
    return sorted(uniques.values(), key=lambda c: (c.a_partir_du, c.direction, c.avant or c.apres or ""))


def _jour(d: date) -> str:
    return f"{d.day}/{d.month:02d}"


def precisions(changements: list[ChangementGrille], aujourdhui: date) -> dict[tuple[str, str], tuple[str, date]]:
    """(direction, « HH:MM ») -> (« dès » ou « jusqu'au », date du changement) : pour les départs de la semaine qui
    appartiennent à la grille suivante ou à celle qui s'achève. Le texte s'écrit avec [texte_precision], après avoir
    vérifié les dates de circulation du départ."""
    textes: dict[tuple[str, str], tuple[str, date]] = {}
    for c in changements:
        if c.a_partir_du <= aujourdhui:
            continue
        if c.apres:
            textes.setdefault((c.direction, c.apres), ("dès", c.a_partir_du))
        if c.avant:
            textes.setdefault((c.direction, c.avant), ("jusqu'au", c.a_partir_du))
    return textes


def texte_precision(precision: tuple[str, date] | None, dates: list[date]) -> str | None:
    """« dès le 14/12 » si le départ ne circule pas avant ; « jusqu'au 13/12 » s'il ne circule plus ensuite ; sinon
    rien : les dates de circulation publiées font foi."""
    if precision is None or not dates:
        return None
    sens, jour = precision
    if sens == "dès" and min(dates) >= jour:
        return f"dès le {_jour(jour)}"
    if sens == "jusqu'au" and max(dates) < jour:
        return f"jusqu'au {_jour(jour - timedelta(days=1))}"
    return None


def _compte(n: int, singulier: str, pluriel: str) -> str:
    return f"{n} {singulier if n == 1 else pluriel}"


def annonce(changements: list[ChangementGrille], aujourdhui: date) -> str | None:
    """« Nouvelle grille SNCF à partir du lundi 14 décembre : 13 trains décalés. Vos trains favoris suivent. » —
    deux semaines avant le changement le plus proche, et trois jours après."""
    dates = sorted({c.a_partir_du for c in changements
                    if aujourdhui - ANNONCE_APRES <= c.a_partir_du <= aujourdhui + ANNONCE_AVANT})
    if not dates:
        return None
    jour = dates[0]
    lot = [c for c in changements if c.a_partir_du == jour]
    parties = [p for p in (
        _compte(sum(bool(c.avant and c.apres) for c in lot), "train décalé", "trains décalés"),
        _compte(sum(c.apres is None for c in lot), "train supprimé", "trains supprimés"),
        _compte(sum(c.avant is None for c in lot), "nouveau train", "nouveaux trains"),
    ) if not p.startswith("0 ")]
    quand = f"{JOURS[jour.weekday()]} {jour.day} {MOIS[jour.month - 1]}"
    debut = f"Nouvelle grille SNCF {'depuis le' if jour <= aujourdhui else 'à partir du'} {quand}"
    liste = ", ".join(parties[:-1]) + (" et " if len(parties) > 1 else "") + parties[-1]
    return f"{debut} à la halte : {liste}. Les trains favoris suivent seuls leur nouvel horaire."
