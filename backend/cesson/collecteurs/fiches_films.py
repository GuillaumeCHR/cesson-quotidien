"""Fiches des films du cinéma : affiche, synopsis, réalisateur, durée… (TMDB), liens Wikipédia et Allociné (Wikidata).

Chaque titre lu sur la grille est cherché dans TMDB, en français et sans limite de date (la salle passe aussi des
classiques). Le bon film :

- une année dans le titre (« Taxi driver (1976) ») limite la recherche à cette année ;
- « Sortie nationale » : le film du titre sorti le plus récemment, s'il est sorti depuis moins de trois mois ;
- sinon, le titre exact (français ou original) ; entre plusieurs titres exacts, le seul sorti depuis moins de six mois
  (la salle passe surtout des films récents, et la grille donne l'année des classiques), à défaut le plus connu s'il
  l'est nettement plus que le suivant. En cas de doute, pas de fiche plutôt qu'une fausse ; `fiches` dans saisie/cinema.yaml
  impose un film (identifiant TMDB) ou aucun (0).

Film en vente sur le site de la salle : son identifiant AlloCiné (celui de l'API du site) donne le film TMDB exact par
Wikidata (propriétés P1265 et P4947, une requête SPARQL par collecte pour les films pas encore connus). À défaut, la
recherche se fait sur le titre français et le titre original, l'année de sortie limite les résultats et le réalisateur
annoncé par le site départage (ou écarte un film au même titre mais d'un autre réalisateur).

Le Pi télécharge les affiches (185 px) dans public/affiches/ : les téléphones ne contactent jamais TMDB.
Correspondances et fiches restent en cache dans etat/ (fiches revues chaque semaine, titres sans film chaque jour).
La fiche est facultative : sans jeton, ou si TMDB ne répond pas, les séances sont publiées sans elle.

Résumé d'une ligne : la première phrase du synopsis officiel, coupée sur un mot au-delà de 120 caractères.

Jeton d'accès en lecture TMDB (« jeton=eyJ… ») dans /srv/cesson/secrets/tmdb.env, ou le fichier que désigne
CESSON_TMDB_IDENTIFIANTS.
"""

from __future__ import annotations

import json
import logging
import re
import unicodedata
from datetime import date, datetime, timedelta
from difflib import SequenceMatcher
from pathlib import Path
from typing import Any

import httpx

from ..commun.collecteur import ErreurSource, obtenir
from ..commun.modele import Modele
from ..commun.publication import ecrire_atomique
from ..commun.secrets import lire_secrets

log = logging.getLogger(__name__)

API = "https://api.themoviedb.org/3"
IMAGES = "https://image.tmdb.org/t/p/w185"
WIKIDATA = "https://www.wikidata.org/w/api.php"
SPARQL = "https://query.wikidata.org/sparql"
ALLOCINE = "https://www.allocine.fr/film/fichefilm_gen_cfilm={}.html"
VERIFIER_REALISATEUR = 3  # candidats dont on lit les crédits au plus
DOSSIER_AFFICHES = "affiches"
CACHE = "fiches_films.json"
REVOIR_FICHE = timedelta(days=7)
VERSION_FICHE = 2  # à augmenter quand une fiche gagne un champ : celles du cache sont alors redemandées
SORTIE_EN_SALLE = 3  # type de sortie TMDB (1 : avant-première, 2 : sortie limitée, 4 et plus : vidéo, télévision)
REVOIR_SANS_FILM = timedelta(days=1)
GARDER_AFFICHE = timedelta(days=60)  # après la dernière séance
RECENTE = timedelta(days=92)
SEMESTRE = timedelta(days=183)
NETTEMENT_PLUS_CONNU = 3.0
TITRE_PROCHE = 0.92


class Fiche(Modele):
    tmdb: int
    titre: str  # titre français de TMDB
    titre_original: str | None = None  # s'il diffère
    annee: int | None = None
    sortie_france: date | None = None  # sortie en salle en France
    realisateurs: list[str] = []
    distribution: list[str] = []  # quatre premiers rôles
    duree_min: int | None = None
    genres: list[str] = []
    synopsis: str | None = None
    resume: str | None = None  # première phrase du synopsis, raccourcie
    classification: str | None = None  # visa français : « 12 », « 16 »… (rien = tous publics ou inconnu)
    affiche: str | None = None  # chemin relatif à la racine des données : affiches/103.jpg
    wikipedia: str | None = None
    allocine: str | None = None
    page_tmdb: str


def cle(t: str) -> str:
    t = "".join(c for c in unicodedata.normalize("NFD", t.lower()) if not unicodedata.combining(c))
    return re.sub(r"[^a-z0-9]", "", t)


def titre_et_annee(titre: str) -> tuple[str, int | None]:
    """« Taxi driver (1976) » → (« Taxi driver », 1976)."""
    m = re.match(r"^(.*?)\s*\((\d{4})\)\s*$", titre)
    return (m.group(1), int(m.group(2))) if m else (titre, None)


def _date(s: str | None) -> date | None:
    try:
        return date.fromisoformat(s) if s else None
    except ValueError:
        return None


def candidats_par_titre(resultats: list[dict], titres: list[str], annee: int | None) -> list[dict]:
    """Résultats au titre exact (français ou original), à défaut très proche ; d'une année voisine si elle est connue."""
    cles = [cle(t) for t in titres if t]

    def proximite(r: dict) -> float:
        return max(SequenceMatcher(None, c, cle(r.get(k) or "")).ratio() for c in cles for k in ("title", "original_title"))

    if annee is not None:
        resultats = [r for r in resultats if (d := _date(r.get("release_date"))) and abs(d.year - annee) <= 1]
    exacts = [r for r in resultats if proximite(r) == 1.0]
    return exacts or [r for r in resultats if proximite(r) >= TITRE_PROCHE]


def choisir(resultats: list[dict], titre: str, annee: int | None, sortie_nationale: bool,
            aujourdhui: date, titre_original: str | None = None) -> int | None:
    """Identifiant TMDB du film de la grille parmi les résultats de recherche, ou None en cas de doute."""
    candidats = candidats_par_titre(resultats, [titre, titre_original or ""], annee)
    if not candidats:
        return None
    if sortie_nationale:
        recents = [r for r in candidats if (d := _date(r.get("release_date")))
                   and aujourdhui - RECENTE <= d <= aujourdhui + timedelta(days=31)]
        if recents:
            return max(recents, key=lambda r: r["release_date"])["id"]
    if len(candidats) == 1:
        return candidats[0]["id"]
    if annee is None:
        du_semestre = [r for r in candidats if (d := _date(r.get("release_date")))
                       and aujourdhui - SEMESTRE <= d <= aujourdhui + timedelta(days=31)]
        if len(du_semestre) == 1:
            return du_semestre[0]["id"]
    tries = sorted(candidats, key=lambda r: r.get("popularity") or 0, reverse=True)
    premier, second = (tries[0].get("popularity") or 0), (tries[1].get("popularity") or 0)
    return tries[0]["id"] if premier >= NETTEMENT_PLUS_CONNU * max(second, 0.1) else None


def fiche_de(detail: dict, liens: dict[str, str], affiche: str | None = None) -> Fiche:
    credits = detail.get("credits") or {}
    visas = next((p.get("release_dates") or [] for p in (detail.get("release_dates") or {}).get("results", [])
                  if p.get("iso_3166_1") == "FR"), [])
    classification = next((v["certification"].strip() for v in visas if (v.get("certification") or "").strip()), None)
    if classification in ("U", "TP", "Tous publics"):
        classification = None
    sorties = [d for v in visas if v.get("type") == SORTIE_EN_SALLE and (d := _date((v.get("release_date") or "")[:10]))]
    titre = detail.get("title") or detail.get("original_title") or ""
    original = detail.get("original_title")
    annee = _date(detail.get("release_date"))
    return Fiche(
        tmdb=detail["id"],
        titre=titre,
        titre_original=original if original and cle(original) != cle(titre) else None,
        annee=annee.year if annee else None,
        sortie_france=min(sorties, default=None),
        realisateurs=[p["name"] for p in credits.get("crew", []) if p.get("job") == "Director"][:2],
        distribution=[p["name"] for p in sorted(credits.get("cast", []), key=lambda p: p.get("order", 99))][:4],
        duree_min=detail.get("runtime") or None,
        genres=[g["name"] for g in detail.get("genres", [])][:3],
        synopsis=(detail.get("overview") or "").strip() or None,
        resume=premiere_phrase(detail.get("overview")),
        classification=classification,
        affiche=affiche,
        wikipedia=liens.get("wikipedia"),
        allocine=liens.get("allocine"),
        page_tmdb=f"https://www.themoviedb.org/movie/{detail['id']}",
    )


def liens_wikidata(entite: dict) -> dict[str, str]:
    liens = {}
    if (page := (entite.get("sitelinks") or {}).get("frwiki", {}).get("title")):
        liens["wikipedia"] = "https://fr.wikipedia.org/wiki/" + page.replace(" ", "_")
    for a in (entite.get("claims") or {}).get("P1265", []):  # identifiant AlloCiné film
        if (v := a.get("mainsnak", {}).get("datavalue", {}).get("value")) and str(v).isdigit():
            liens["allocine"] = f"https://www.allocine.fr/film/fichefilm_gen_cfilm={v}.html"
            break
    return liens


RESUME_MAX = 120  # caractères
RESUME_MIN = 60  # en deçà, la première phrase est un lieu ou une date : on prend aussi la suivante


def premiere_phrase(synopsis: str | None) -> str | None:
    """Première phrase du synopsis ; au-delà de RESUME_MAX caractères, coupée sur un mot et suivie de « … ».

    Une première phrase de moins de RESUME_MIN caractères (« New York, Queens, 1986. ») ne dit rien du film : on y
    ajoute la suivante.
    """
    if not synopsis:
        return None
    t = " ".join(synopsis.split())
    phrases = re.split(r"(?<=[.!?…])\s+(?=[A-ZÀ-Ý«])", t)
    phrase = phrases[0]
    for suivante in phrases[1:]:
        if len(phrase) >= RESUME_MIN:
            break
        phrase = f"{phrase} {suivante}"
    if len(phrase) <= RESUME_MAX:
        return phrase
    coupe = phrase[:RESUME_MAX - 1].rsplit(" ", 1)[0]
    coupe = re.sub(r"[\s,;:–-]+$", "", coupe)
    coupe = re.sub(r"\s+(et|ou|de|du|des|la|le|les|un|une|à|au|aux|en|par|pour|sur|qui|que|dont|d’|l’)$", "", coupe, flags=re.I)
    return coupe + "…"


class FichesFilms:
    def __init__(self, public: Path, etat: Path, forcees: dict[str, int] | None = None) -> None:
        self.public, self.etat = Path(public), Path(etat)
        self.forcees = {cle(k): int(v) for k, v in (forcees or {}).items()}
        try:
            self.cache = json.loads((self.etat / CACHE).read_text(encoding="utf-8"))
        except (OSError, ValueError):
            self.cache = {}
        self.cache.setdefault("titres", {})
        self.cache.setdefault("fiches", {})
        self.cache.setdefault("allocine", {})  # identifiant AlloCiné -> TMDB, par Wikidata

    def _jeton(self) -> str:
        return lire_secrets("TMDB", "CESSON_TMDB_IDENTIFIANTS", "tmdb.env", ("jeton",))["jeton"]

    def completer(self, client: httpx.Client, films: list[dict], maintenant: datetime) -> dict[str, Fiche]:
        """Fiche de chaque titre {titre: Fiche} ; un titre sans fiche n'y figure pas. N'échoue jamais."""
        try:
            entetes = {"Authorization": f"Bearer {self._jeton()}", "Accept": "application/json"}
        except ErreurSource as e:
            log.warning("fiches des films : %s", e)
            entetes = None
        aujourdhui = maintenant.date()
        if entetes is not None:
            self._par_wikidata(client, [str((f.get("site") or {}).get("allocine")) for f in films
                                        if (f.get("site") or {}).get("allocine")], maintenant)
        resultat: dict[str, Fiche] = {}
        for f in films:
            try:
                ident = self._identifiant(client, entetes, f, aujourdhui, maintenant)
                if ident and (fiche := self._fiche(client, entetes, ident, maintenant)):
                    if not fiche.allocine and (allocine := (f.get("site") or {}).get("allocine")):
                        fiche = fiche.model_copy(update={"allocine": ALLOCINE.format(allocine)})
                    resultat[f["titre"]] = fiche
            except ErreurSource as e:  # une source muette : ce film reste sans fiche
                log.warning("fiche de « %s » : %s", f["titre"], e)
            except (KeyError, TypeError, ValueError) as e:
                log.warning("fiche de « %s » illisible : %s", f["titre"], e)
        self._ranger_affiches({x.tmdb for x in resultat.values()}, maintenant)
        ecrire_atomique(self.etat / CACHE, json.dumps(self.cache, indent=1, ensure_ascii=False) + "\n")
        return resultat

    def _identifiant(self, client, entetes, f: dict, aujourdhui: date, maintenant: datetime) -> int | None:
        k = cle(f["titre"]) + ("+sn" if f.get("sortie_nationale") else "")
        if cle(f["titre"]) in self.forcees:
            return self.forcees[cle(f["titre"])] or None
        site = f.get("site") or {}
        if (par_wikidata := self.cache["allocine"].get(str(site.get("allocine")), {}).get("tmdb")):
            return par_wikidata
        if site.get("allocine"):
            k = f"allocine:{site['allocine']}"  # la recherche guidée par le site a sa propre entrée
        connu = self.cache["titres"].get(k)
        if connu and (connu["tmdb"] or maintenant - datetime.fromisoformat(connu["le"]) < REVOIR_SANS_FILM):
            return connu["tmdb"]
        if entetes is None:
            return None
        titre, annee = titre_et_annee(f["titre"])
        if f.get("site"):  # film du site : ses données guident la recherche
            ident = self._chercher_avec_le_site(client, entetes, titre, f["site"], aujourdhui)
            self.cache["titres"][k] = {"tmdb": ident, "le": maintenant.isoformat()}
            return ident
        params = {"query": titre, "language": "fr-FR", "include_adult": "false"}
        if annee:
            params["year"] = str(annee)
        resultats = obtenir(client, f"{API}/search/movie", params=params, headers=entetes).json().get("results", [])
        ident = choisir(resultats, titre, annee, bool(f.get("sortie_nationale")), aujourdhui)
        if ident is None:
            log.info("fiche de « %s » : aucun film certain parmi %d résultat(s)", f["titre"], len(resultats))
        self.cache["titres"][k] = {"tmdb": ident, "le": maintenant.isoformat()}
        return ident

    def _par_wikidata(self, client: httpx.Client, allocine: list[str], maintenant: datetime) -> None:
        """Identifiants TMDB des films AlloCiné pas encore connus, en une requête ; un film absent de Wikidata est
        redemandé le lendemain. Wikidata muet : la recherche par titre prend le relais."""
        a_chercher = [a for a in dict.fromkeys(allocine) if a.isdigit() and not (
            (c := self.cache["allocine"].get(a)) and (c["tmdb"] or maintenant - datetime.fromisoformat(c["le"]) < REVOIR_SANS_FILM))]
        if not a_chercher:
            return
        requete = ("SELECT ?allocine ?tmdb WHERE { VALUES ?allocine { %s } ?film wdt:P1265 ?allocine ; wdt:P4947 ?tmdb . }"
                   % " ".join(f'"{a}"' for a in a_chercher))
        try:
            liaisons = obtenir(client, SPARQL, params={"query": requete, "format": "json"},
                               headers={"Accept": "application/sparql-results+json"}).json()["results"]["bindings"]
        except (ErreurSource, KeyError, ValueError) as e:
            log.warning("Wikidata (AlloCiné → TMDB) : %s", e)
            return
        trouves = {b["allocine"]["value"]: int(b["tmdb"]["value"]) for b in liaisons
                   if str(b.get("tmdb", {}).get("value", "")).isdigit()}
        for a in a_chercher:
            self.cache["allocine"][a] = {"tmdb": trouves.get(a), "le": maintenant.isoformat()}

    def _chercher_avec_le_site(self, client, entetes, titre: str, site: dict, aujourdhui: date) -> int | None:
        """Recherche TMDB guidée par la fiche du site : titres français et original, année de sortie, réalisateur."""
        titres = list(dict.fromkeys(t for t in (titre, site.get("titre_original")) if t))
        resultats: dict[int, dict] = {}
        for t in titres:
            for r in obtenir(client, f"{API}/search/movie", headers=entetes, params={
                    "query": t, "language": "fr-FR", "include_adult": "false"}).json().get("results", []):
                resultats.setdefault(r["id"], r)
        annee = site.get("annee")
        candidats = candidats_par_titre(list(resultats.values()), titres, annee)
        if not candidats and annee:  # année française et année d'origine peuvent s'écarter davantage
            candidats = candidats_par_titre(list(resultats.values()), titres, None)
        realisateurs = {cle(n.split()[-1]) for n in site.get("realisateurs") or [] if n.split()}
        if realisateurs:
            tries = sorted(candidats, key=lambda r: r.get("popularity") or 0, reverse=True)[:VERIFIER_REALISATEUR]
            bons = []
            for r in tries:
                equipe = obtenir(client, f"{API}/movie/{r['id']}/credits", headers=entetes).json().get("crew", [])
                noms = {cle(p["name"].split()[-1]) for p in equipe if p.get("job") == "Director" and p.get("name")}
                if not noms or noms & realisateurs:  # TMDB sans réalisateur : on ne peut pas écarter
                    bons.append((bool(noms), r))
            confirmes = [r for ok, r in bons if ok]
            candidats = confirmes or [r for _, r in bons]
        if len(candidats) == 1:
            return candidats[0]["id"]
        return choisir(candidats, titre, None, False, aujourdhui, site.get("titre_original"))

    def _fiche(self, client, entetes, ident: int, maintenant: datetime) -> Fiche | None:
        connue = self.cache["fiches"].get(str(ident))
        a_jour = connue and connue.get("version") == VERSION_FICHE and (
            maintenant - datetime.fromisoformat(connue["le"]) < REVOIR_FICHE)
        if connue and (entetes is None or a_jour):
            return self._du_cache(connue, maintenant)
        if entetes is None:
            return None
        try:
            detail = obtenir(client, f"{API}/movie/{ident}", headers=entetes, params={
                "language": "fr-FR", "append_to_response": "credits,release_dates,external_ids"}).json()
        except ErreurSource as e:
            if not connue:
                raise
            log.warning("fiche TMDB %s pas revue, celle du cache reste : %s", ident, e)
            return self._du_cache(connue, maintenant)
        liens: dict[str, str] = {}
        if (qid := (detail.get("external_ids") or {}).get("wikidata_id")):
            try:
                entites = obtenir(client, WIKIDATA, params={
                    "action": "wbgetentities", "ids": qid, "props": "claims|sitelinks", "sitefilter": "frwiki",
                    "format": "json"}).json().get("entities", {})
                liens = liens_wikidata(entites.get(qid, {}))
            except ErreurSource as e:
                log.warning("Wikidata %s : %s", qid, e)
                ancienne = (connue or {}).get("fiche") or {}
                liens = {k: ancienne[k] for k in ("wikipedia", "allocine") if ancienne.get(k)}
        affiche = self._affiche(client, ident, chemin) if (chemin := detail.get("poster_path")) else None
        fiche = fiche_de(detail, liens, affiche)
        self.cache["fiches"][str(ident)] = {"fiche": fiche.model_dump(mode="json", exclude_none=True),
                                            "le": maintenant.isoformat(), "vue": maintenant.isoformat(),
                                            "version": VERSION_FICHE}
        return fiche

    @staticmethod
    def _du_cache(connue: dict, maintenant: datetime) -> Fiche:
        connue["vue"] = maintenant.isoformat()
        fiche = Fiche.model_validate(connue["fiche"])
        # Le résumé est recalculé à chaque fois : une fiche en cache profite des corrections de premiere_phrase.
        return fiche if not fiche.synopsis else fiche.model_copy(update={"resume": premiere_phrase(fiche.synopsis)})

    def _affiche(self, client, ident: int, chemin: str) -> str | None:
        relatif = f"{DOSSIER_AFFICHES}/{ident}.jpg"
        cible = self.public / relatif
        if cible.exists():
            return relatif
        try:
            r = obtenir(client, IMAGES + chemin)
        except ErreurSource as e:
            log.warning("affiche %s : %s", ident, e)
            return None
        if not r.content.startswith(b"\xff\xd8"):
            return None
        cible.parent.mkdir(parents=True, exist_ok=True)
        tmp = cible.with_name(f".{cible.name}.tmp")
        tmp.write_bytes(r.content)
        tmp.chmod(0o644)
        tmp.replace(cible)
        return relatif

    def _ranger_affiches(self, utiles: set[int], maintenant: datetime) -> None:
        """Oublie les fiches et affiches des films qui ne passent plus depuis deux mois."""
        for ident, c in list(self.cache["fiches"].items()):
            if int(ident) in utiles:
                c["vue"] = maintenant.isoformat()
            elif maintenant - datetime.fromisoformat(c.get("vue", c["le"])) > GARDER_AFFICHE:
                del self.cache["fiches"][ident]
                (self.public / DOSSIER_AFFICHES / f"{ident}.jpg").unlink(missing_ok=True)
