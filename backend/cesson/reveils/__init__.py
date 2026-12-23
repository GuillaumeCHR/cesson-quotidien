"""Réveils de l'app iOS, par le service de notifications d'Apple (APNs).

iOS ne laisse pas une app se réveiller seule à heure fixe. Le serveur envoie donc un réveil **silencieux et sans
contenu**, le même à tous les iPhone, quand une information susceptible de déclencher une alerte change (vigilance,
air, trains…). L'app relit alors les fichiers publics et décide sur l'appareil s'il y a quelque chose à dire, comme
sur Android : le serveur ne sait ni qui suit quoi, ni ce qui a été affiché.

Seule donnée gardée : le jeton anonyme donné par Apple (registre.py), effacé dès que les alertes sont coupées.
"""
