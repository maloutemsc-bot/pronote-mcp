# Position Fixe

Appli Android de position fictive qui **reste active jusqu'à ce que tu la désactives** :

- service au premier plan + `START_STICKY` + wake lock → survit à l'écran éteint et au balayage des applis récentes ;
- relance automatique après redémarrage du téléphone si elle était active ;
- **aucune notification visible sur Android 13+** (l'appli ne demande pas la permission de notifier) ; sur les versions plus anciennes, notification silencieuse en priorité minimale ;
- position envoyée chaque seconde aux fournisseurs GPS, réseau et fused, avec une micro-variation < 1 m.

## Installation

1. Télécharger `PositionFixe.apk` depuis la release **« Position Fixe (dernier build) »** du dépôt (ou l'artefact de l'action GitHub).
2. L'installer (autoriser les sources inconnues si demandé).
3. Options développeur → **Sélectionner une application de position fictive** → *Position Fixe*.
4. Dans l'appli : bouton **Ignorer l'optimisation de batterie** (important sur Xiaomi/Samsung/Huawei ; sur certaines marques, mettre aussi l'appli en « Pas de restriction » / « Démarrage auto »).
5. Coller les coordonnées (ex. `48.8584, 2.2945`, copiées depuis Google Maps) → **Activer**.

Pour arrêter : bouton **Désactiver** dans l'appli.
