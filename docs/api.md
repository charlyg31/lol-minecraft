# API web des statistiques

[← Retour au README](../README.md)

Statistiques des joueurs et des parties, en lecture seule, avec un tableau de bord intégré.

Serveur HTTP en lecture seule, activé par `api.enabled: true`.

| Route | Description |
|-------|-------------|
| `GET /api/player/{uuid}` · `GET /api/player/name/{pseudo}` | Fiche d'un joueur (avec honneurs et parties AFK) |
| `GET /api/player-champions/{uuid}` | Statistiques par champion |
| `GET /api/match/history/{uuid}` | Historique des parties (`?limit=20&offset=0&mode=ranked\|normal`) |
| `GET /api/match/detail/{id}` | Détail d'une partie : 10 joueurs (objets, keystone, runes, sorts, honneurs, AFK), vainqueur, frise |
| `GET /api/matches/recent` | Dernières parties du serveur (`?limit=20&offset=0`) |
| `GET /api/leaderboard` · `/normal` | Classement Elo, ou victoires en normal |
| `GET /api/leaderboard/season/{n}` | Classement d'une saison (victoires en classé) |
| `GET /api/seasons` | Saison en cours et saisons jouées |
| `GET /api/champions` | Liste des champions |
| `GET /api/champions/stats` | Victoires, sélection, KDA, CS et dégâts par minute par champion (`?season=n`) |
| `GET /api/items` · `GET /api/runes` | Noms des objets et des runes |
| `GET /api/online` | Joueurs en ligne, statut et instance |
| `GET /api/status` | Statut du serveur et de chaque instance |

La **frise** d'une partie liste les éliminations, structures détruites et monstres épiques (dragons, Ancien, Baron, Héraut, larves) avec leur minute. La **saison** en cours (`stats.season`) est enregistrée avec chaque partie : il suffit de l'incrémenter pour ouvrir une nouvelle saison.

**Tableau de bord** : `http://<api.bind>:<api.port>/` sert une page web (accueil, profils et historique, détail des parties avec frise, classements par saison, statistiques des champions). Si `api.key` est défini, la page demande la clé une fois. Désactivable par `api.dashboard: false` ; les fichiers de `plugins/LolMC/web/` (`index.html`, `app.js`, `style.css`) remplacent ceux du plugin.

Écoute par défaut sur `127.0.0.1`. Pour un site externe : `api.bind: "0.0.0.0"`, port ouvert et clé `api.key` (en-tête `X-Api-Key`).
