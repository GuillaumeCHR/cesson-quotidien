"""Déchets acceptés à la déchetterie de Cesson-Sévigné et aux deux plus proches (jeu de données de Rennes Métropole).

Les horaires restent dans `saisie/equipements.yaml` (module « equipements ») : le jeu de données n'en publie pas.
Il dit en revanche, champ par champ (1 = oui, 0 = non), quels déchets la déchetterie accepte, et s'il y a un
espace réemploi. On publie la liste lisible des déchets acceptés, et les refus qui méritent d'être connus avant
de charger la voiture. Données qui bougent peu : collecte quotidienne, pour suivre une fermeture exceptionnelle.

Les déchetteries de Thorigné-Fouillard et de la Plaine de Baud (Rennes) complètent celle de Cesson : le verre, refusé
à Cesson, y est accepté, les pneus et l'amiante ne le sont qu'à Cesson… On publie pour chacune ses déchets acceptés,
puis leur répartition : ce que toutes acceptent, ce que seules certaines acceptent (groupé par déchetteries), ce
qu'aucune n'accepte. Une voisine absente du jeu de données est simplement omise ; Cesson reste obligatoire.
"""

from __future__ import annotations

from datetime import datetime, timedelta
from typing import Any

import httpx

from ..commun.collecteur import Collecteur, ErreurValidation
from ..commun.rennes_metropole import obtenir_rennes
from ..commun.modele import Modele

URL = "https://data.rennesmetropole.fr/api/explore/v2.1/catalog/datasets/decheteries_plateformes_vegetaux/records"
INSEE = "35051"
# « nom_court » du jeu de données -> (identifiant de l'équipement dans saisie/equipements.yaml, nom affiché).
SITES = {
    "Cesson-Sévigné": ("equipement:decheterie", "Cesson"),
    "Thorigné-Fouillard": ("equipement:decheterie_thorigne", "Thorigné-Fouillard"),
    "Rennes Baud": ("equipement:decheterie_baud", "la Plaine de Baud"),
}
# Hors de la répartition : à Cesson, le tout-venant est remplacé par les « incinérables » ; le comparer d'un site à
# l'autre dérouterait plus qu'il n'aiderait.
HORS_REPARTITION = {"f_tt_vt"}

# Champ du jeu de données -> libellé, dans l'ordre d'affichage (les apports les plus courants d'abord).
# Les libellés reprennent la description officielle des champs.
ACCEPTES = {
    "dv": "Végétaux",
    "f_souches": "Souches",
    "f_bois": "Bois",
    "f_mobilier": "Meubles",
    "f_dee": "Appareils électriques et électroniques",
    "f_ferraille": "Ferraille",
    "f_gravats": "Gravats",
    "f_platre": "Plâtre",
    "f_carton": "Cartons",
    "f_jm": "Journaux et magazines",
    "f_textile": "Textiles (conteneur)",
    "f_incinerables": "Objets incinérables",
    "f_tt_vt": "Tout-venant",
    "f_plastrigides": "Plastiques rigides",
    "f_toxique": "Déchets dangereux ou toxiques",
    "f_huile_f": "Huile alimentaire",
    "f_huile_v": "Huile de vidange",
    "f_batteries": "Batteries",
    "f_piles": "Piles",
    "f_cart_impr": "Cartouches d'imprimante vides",
    "f_pneus": "Pneus",
    "f_amiante": "Amiante",
    "f_verre": "Verre",
}
# Refus utiles à connaître : on les publie seulement s'ils le sont (le tout-venant, remplacé par les
# « incinérables », n'est pas listé : ce serait plus déroutant qu'utile).
REFUS_SIGNALES = {"f_verre": "Verre (colonnes à verre)", "f_plastrigides": "Plastiques rigides"}


class SiteDecheterie(Modele):
    id: str  # identifiant de l'équipement (horaires), « equipement:decheterie_thorigne »
    nom: str  # court : « Cesson », « Thorigné-Fouillard », « la Plaine de Baud »
    acceptes: list[str]
    reemploi: bool
    fermeture_exceptionnelle: str | None = None


class Repartition(Modele):
    """Déchets acceptés par ces déchetteries seulement (identifiants des sites, dans l'ordre de [sites])."""
    sites: list[str]
    dechets: list[str]


class DonneesDecheterie(Modele):
    # Cesson (les versions de l'app antérieures à la 1.2 ne lisent que ces champs).
    nom: str
    acceptes: list[str]
    refuses: list[str]
    reemploi: bool  # objets en bon état déposés pour une seconde vie
    fermeture_exceptionnelle: str | None = None
    # Cesson et ses voisines, et la façon dont elles se complètent.
    sites: list[SiteDecheterie] = []
    partout: list[str] = []  # acceptés par toutes
    repartition: list[Repartition] = []  # acceptés par certaines seulement, Cesson d'abord
    nulle_part: list[str] = []  # refus signalés partout (plastiques rigides)


def _oui(v: Any) -> bool:
    return v in (1, "1", True)


class CollecteurDecheterie(Collecteur[DonneesDecheterie]):
    module = "decheterie"
    source = "Rennes Métropole (déchetteries et plateformes végétaux)"
    licence = "ODbL"
    url_source = "https://data.rennesmetropole.fr/explore/dataset/decheteries_plateformes_vegetaux/"
    fraicheur = timedelta(days=1)
    modele_donnees = DonneesDecheterie

    def telecharger(self, client: httpx.Client) -> Any:
        noms = ", ".join(f"'{n}'" for n in SITES)
        r = obtenir_rennes(client, URL, params={"where": f"nom_court in ({noms})", "limit": 20})
        try:
            return r.json()
        except ValueError as e:
            raise ErreurValidation(f"réponse non JSON : {e}") from e

    @staticmethod
    def _fiches(brut: Any) -> dict[str, dict]:
        """Fiche active de chaque déchetterie suivie, par « nom_court » ; celle de Cesson est obligatoire."""
        # « Déchèterie » : orthographe du jeu de données de Rennes Métropole, à reprendre telle quelle.
        actives = [r for r in (brut.get("results") or []) if r.get("type") == "Déchèterie" and r.get("etat") == "actif"]
        cesson = [r for r in actives if r.get("code_insee") == INSEE]
        if len(cesson) != 1:
            raise ErreurValidation(f"{len(cesson)} déchetterie(s) active(s) à Cesson au lieu d'une")
        return {r["nom_court"]: r for r in actives if r.get("nom_court") in SITES}

    def valider(self, brut: Any) -> None:
        if not isinstance(brut, dict):
            raise ErreurValidation("réponse inattendue")
        for nom, f in self._fiches(brut).items():
            manquants = [c for c in ACCEPTES if c != "dv" and c not in f]
            if manquants:
                raise ErreurValidation(f"{nom} : champs absents : {', '.join(manquants)}")

    @staticmethod
    def _acceptes(f: dict) -> set[str]:
        oui = {c for c in ACCEPTES if c != "dv" and _oui(f.get(c))}
        if _oui(f.get("dv_pf")) or _oui(f.get("dv_caisson")):
            oui.add("dv")
        return oui

    def convertir(self, brut: Any, maintenant: datetime) -> DonneesDecheterie:
        fiches = self._fiches(brut)
        suivis = [(nom, fiches[nom]) for nom in SITES if nom in fiches]  # Cesson d'abord, ordre de SITES
        acceptes = {nom: self._acceptes(f) for nom, f in suivis}
        for nom, oui in acceptes.items():
            if len(oui) < 5:
                raise ErreurValidation(f"{nom} : seulement {len(oui)} type(s) de déchets acceptés")
        sites = [SiteDecheterie(id=SITES[nom][0], nom=SITES[nom][1], acceptes=[lib for c, lib in ACCEPTES.items() if c in acceptes[nom]],
                                reemploi=_oui(f.get("reemploi")),
                                fermeture_exceptionnelle=(f.get("fermeture_except") or "").strip() or None)
                 for nom, f in suivis]

        # Répartition : chaque déchet selon les déchetteries qui l'acceptent, groupé, Cesson et ses exclusivités d'abord.
        groupes: dict[tuple[str, ...], list[str]] = {}
        partout, nulle_part = [], []
        for c, lib in ACCEPTES.items():
            if c in HORS_REPARTITION:
                continue
            qui = tuple(SITES[nom][0] for nom, _ in suivis if c in acceptes[nom])
            if len(qui) == len(suivis):
                partout.append(lib)
            elif qui:
                groupes.setdefault(qui, []).append(lib)
            elif c in REFUS_SIGNALES:
                nulle_part.append(lib)
        ordre = [SITES[nom][0] for nom, _ in suivis]
        repartition = [Repartition(sites=list(q), dechets=d)
                       for q, d in sorted(groupes.items(), key=lambda g: (len(g[0]), [ordre.index(i) for i in g[0]]))]

        cesson = fiches["Cesson-Sévigné"]
        oui = acceptes["Cesson-Sévigné"]
        return DonneesDecheterie(
            nom=f"Déchetterie de {cesson.get('nom_court') or 'Cesson-Sévigné'}",
            acceptes=[lib for c, lib in ACCEPTES.items() if c in oui],
            refuses=[lib for c, lib in REFUS_SIGNALES.items() if c not in oui],
            reemploi=_oui(cesson.get("reemploi")),
            fermeture_exceptionnelle=sites[0].fermeture_exceptionnelle,
            sites=sites, partout=partout, repartition=repartition, nulle_part=nulle_part,
        )

    def valide_jusqu_a(self, donnees: DonneesDecheterie, maintenant: datetime) -> datetime:
        return maintenant + timedelta(days=7)
