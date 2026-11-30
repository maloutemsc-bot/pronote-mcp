# pronote-mcp

Serveur MCP (lecture seule) qui connecte Claude à Pronote via l'ENT Val-de-Marne.

## Installation (depuis un téléphone)

1. Ouvre ce lien et connecte-toi à Render avec GitHub :
   https://render.com/deploy?repo=https://github.com/maloutemsc-bot/pronote-mcp
2. Remplis `PRONOTE_URL` (l'adresse Pronote élève de ton collège, du type
   `https://XXXXXXXX.index-education.net/pronote/eleve.html`), puis `PRONOTE_USERNAME`
   et `PRONOTE_PASSWORD` (tes identifiants ENT), et clique sur **Deploy**.
3. Quand c'est en ligne, ouvre l'adresse du service (`https://pronote-mcp-xxxx.onrender.com`),
   tape ton mot de passe ENT : la page affiche l'adresse du connecteur.
4. Sur claude.ai : Paramètres → Connecteurs → Ajouter un connecteur personnalisé → colle l'adresse.

## Variante : sur le téléphone avec Termux

Utile si l'ENT bloque les serveurs comme Render : la connexion part alors de ton téléphone.

1. Installe **Termux** depuis F-Droid (la version du Play Store n'est plus à jour).
2. Dans Termux :
   ```
   pkg update && pkg install -y python git cloudflared rust clang binutils
   git clone https://github.com/maloutemsc-bot/pronote-mcp
   cd pronote-mcp
   pip install -r requirements.txt
   ```
   (`pip install` peut prendre 10 à 20 min la première fois : il compile certains paquets.)
3. Lance `bash termux.sh`. La première fois, il demande l'adresse Pronote, l'ENT (Entrée pour
   `ent_94`), l'identifiant et le mot de passe, et les garde dans `~/.pronote-mcp.env`.
   `bash termux.sh --reset` pour les ressaisir.
4. Colle l'adresse affichée dans Claude (Paramètres → Connecteurs). Elle **change à chaque
   lancement** : mets-la à jour dans le connecteur.

Termux doit rester ouvert (le script empêche la mise en veille de Termux ; désactive aussi
l'optimisation de batterie pour Termux dans les réglages Android).
Pour relancer plus tard : `cd pronote-mcp && git pull && bash termux.sh`.

## Outils

| Outil | Rôle |
|---|---|
| `profil` | classe, établissement, trimestres |
| `contenu_des_cours` | cahier de textes (ce qui a été vu en cours) |
| `devoirs` | travail à faire |
| `emploi_du_temps` | cours et contrôles prévus |
| `notes` | notes et moyennes d'un trimestre |
| `competences` | évaluations par compétences |

## Sécurité

- L'adresse du connecteur contient `MCP_SECRET` (généré par Render) : ne la partage pas.
- Pour la changer : Render → Environment → régénère `MCP_SECRET`, puis remets la nouvelle adresse dans Claude.
- Le serveur ne fait que lire ; il ne modifie rien sur Pronote.

## Notes

- Offre gratuite Render : le serveur s'endort après ~15 min sans requête. Le premier appel
  peut prendre ~1 min ; si Claude dit que le connecteur ne répond pas, redemande.
- Autre ENT / autre collège : variables `PRONOTE_ENT` (fonction de `pronotepy.ent`) et `PRONOTE_URL`.
