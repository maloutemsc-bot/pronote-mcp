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
