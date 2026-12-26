"""Registre des collecteurs : nom du module -> classe."""

from ..commun.collecteur import Collecteur
from .accessibilite import CollecteurAccessibilite
from .actus import CollecteurActus
from .agenda import CollecteurAgenda
from .associations import CollecteurAssociations
from .atmo import CollecteurEpisodes, CollecteurPollens, CollecteurQualiteAir
from .balades import CollecteurBalades
from .carburants import CollecteurCarburants
from .cinema import CollecteurCinema
from .circulation import CollecteurCirculation
from .collecte import CollecteurCollecte
from .decheterie import CollecteurDecheterie
from .deliberations import CollecteurDeliberations
from .eau_potable import CollecteurEauPotable
from .elections import CollecteurElections
from .epidemies import CollecteurEpidemies
from .equipements import CollecteurEquipements
from .familles import CollecteurFamilles
from .food_trucks import CollecteurFoodTrucks
from .football import CollecteurFootball
from .handball import CollecteurHandball
from .lieux_pratiques import CollecteurBornes, CollecteurDefibrillateurs
from .lignes_star import CollecteurLignesStar
from .mediations import CollecteurMediations
from .mediatheque import CollecteurMediatheque
from .meteo import CollecteurMeteo
from .pharmacies import CollecteurPharmacies
from .trains import CollecteurTrains
from .trains_retour import CollecteurTrainsRetour
from .travaux import CollecteurTravaux
from .usages_eau import CollecteurUsagesEau
from .vacances_scolaires import CollecteurVacancesScolaires
from .velo import CollecteurVelo
from .vigicrues import CollecteurVigicrues
from .vigilance_meteo import CollecteurVigilanceMeteo
from .vilaine import CollecteurVilaine

COLLECTEURS: dict[str, type[Collecteur]] = {
    c.module: c for c in (CollecteurAccessibilite, CollecteurAssociations, CollecteurActus, CollecteurAgenda, CollecteurBalades, CollecteurBornes, CollecteurCarburants, CollecteurCinema, CollecteurCirculation, CollecteurCollecte, CollecteurDecheterie, CollecteurDefibrillateurs, CollecteurDeliberations, CollecteurEauPotable, CollecteurElections, CollecteurEpidemies, CollecteurEpisodes, CollecteurEquipements, CollecteurFamilles, CollecteurFoodTrucks, CollecteurFootball, CollecteurHandball, CollecteurLignesStar, CollecteurMediations, CollecteurMediatheque, CollecteurMeteo, CollecteurPharmacies, CollecteurPollens, CollecteurQualiteAir, CollecteurTrains, CollecteurTrainsRetour, CollecteurTravaux, CollecteurUsagesEau, CollecteurVacancesScolaires, CollecteurVelo, CollecteurVigicrues, CollecteurVigilanceMeteo, CollecteurVilaine)
}
