# Commandes et permissions

[← Retour au README](../README.md)

Tout ce que les joueurs et les administrateurs peuvent taper, et les permissions à donner.

## Commandes

### Joueur (serveur de jeu)

| Commande | Description |
|----------|-------------|
| `/roles` (alias `/lobby`, `/play`) | Menu de préparation (rôles, file) |
| `/queue [leave]` | Rejoindre ou quitter la file locale |
| `/party <invite\|accept\|leave\|info>` | Gérer son groupe |
| `/champion <pick <nom>\|list>` · `/pick <champion>` | Choisir son champion |
| `/spell <sort1> <sort2>` · `/lock` | Sorts d'invocateur, verrouiller la sélection |
| `/runes` | Page de runes |
| `/shop` | Boutique |
| `/team <bleu\|rouge\|auto>` · `/t <message>` · `/a <message>` | Équipe, chat d'équipe, chat de toute la partie |
| `/recall` | Retour à la base |
| `/ping <danger\|omw\|missing\|assist\|enemy>` | Ping d'équipe |
| `/l <runes\|ping\|ff\|stats\|shop>` | Raccourcis en partie (`ff` = vote d'abandon) |
| `/l recap` · `/l honor <pseudo>` | Fin de partie : rouvrir le récapitulatif, honorer un allié |
| `/l grimoire <sort possédé> <nouveau>` | Grimoire déchaîné : échanger un sort d'invocateur |

### Admin — `/lola` (alias `/lolAdmin`)

| Catégorie | Sous-commandes |
|-----------|----------------|
| Partie | `start`, `stop`, `select`, `join <champion> [instance]` (alias `rejoindre`), `reload`, `help`, `permcheck` |
| Carte (monde template) | `set`, `position`, `center`, `schem`, `road`, `jungle`, `plant`, `baronpit`, `shopnpc`, `mode`, `template [save]` (détail : [Configurer la carte](carte.md)) |
| Test (partie en cours) | `solo`, `testgame`, `give`, `level`, `gold`, `hp`, `resetcd`, `buff`, `spawn`, `wave`, `team`, `debug` |
| Instances | `instance` (liste), `instance <n>`, `instance template` (téléportation) |

**`/lola join` — rejoindre une partie en cours.** LoL ne le permet pas : les règles de rattrapage sont propres au plugin. Le joueur entre dans l'équipe la moins remplie (refus si 5 contre 5), dans la partie la moins remplie si plusieurs instances tournent (ou celle donnée en argument). Il arrive à la fontaine au niveau moyen des participants (arrondi à l'inférieur, points de compétence à répartir), avec 500 PO plus l'or passif écoulé depuis 1:50, sa page de runes, Saut éclair + Embrasement (Châtiment pour un jungler) et la Balise camouflée. Il devient participant à part entière (reconnexion, statistiques, fin de partie). Un joueur déjà dans la partie se reconnecte simplement ; la commande est refusée pendant la sélection des champions.

### Proxy — `/lol`, `/lols`, `/lolr`

| Commande | Description |
|----------|-------------|
| `/lol <rôle1> <rôle2> …` | Rejoindre la file normale (min. 2 rôles, ou 1 en groupe de 5) |
| `/lol all` | Accepter tous les rôles |
| `/lol leave` · `/lol stop` · `/lol quitter` | Quitter la file |
| `/lol rejoin` (`rejoindre`, `reconnect`) | Revenir dans sa partie en cours après une déconnexion ou un changement de serveur |
| `/lol boutique` | Boutique de champions et de skins (depuis un autre serveur, amène sur le serveur de jeu puis ramène à la fermeture) |
| `/lol accept` · `/lol refuse` | Répondre à une partie trouvée |
| `/lol party invite\|accept\|decline\|leave\|kick\|promote\|disband\|liste` | Gérer le groupe |
| `/lol start` | Chef de groupe : lancer la recherche |
| `/lolr …` | File classée (mêmes règles, avec bans et picks) ; `/lolr on\|off` pour les admins |
| `/lols [rôle]` | Test solo de l'enchaînement file → sélection → partie (`lolmc.admin`) |

Rôles : `top`, `jungle`, `mid`, `adc`, `support`. En groupe, chaque membre choisit ses rôles, puis le chef lance la recherche une fois tout le monde prêt ; le groupe reste dans la même équipe. Les rôles sont sauvegardés par joueur (`roles_data.yml`) et chacun retourne à son serveur et à sa position d'origine en fin de partie.

## Permissions

Déclarées dans `plugin.yml`, compatibles **LuckPerms**. Chaque famille a un joker `.*` qui donne tout, et chaque commande sa propre permission. Sans plugin de permissions, les opérateurs ont tout et les autres joueurs ont les commandes joueur, mais aucun champion (sauf la rotation gratuite).

### Serveur de jeu

**Admin (`/lola`)** : `lolmc.admin.<commande>` pour une seule commande, `lolmc.admin.<groupe>` pour un groupe, `lolmc.admin.*` pour tout (défaut : op). `lolmc.admin` reste accepté comme ancien nom de `lolmc.admin.*`. L'aide et l'autocomplétion de `/lola` n'affichent que les commandes autorisées.

| Groupe | Commandes (`lolmc.admin.<commande>`) |
|--------|--------------------------------------|
| `lolmc.admin.game` | `start`, `stop`, `select`, `join` (aussi `/lola rejoindre`), `instance`, `reload`, `permcheck` |
| `lolmc.admin.config` | `set`, `position`, `center`, `schem`, `road`, `jungle`, `plant`, `baronpit`, `shopnpc`, `mode`, `template`, `skins`, `points` |
| `lolmc.admin.test` | `solo`, `testgame`, `give`, `level`, `gold`, `hp`, `resetcd`, `buff`, `spawn`, `wave`, `team`, `debug` |

`lolmc.admin.give` permet aussi de changer de champion pendant une partie ou une sélection.

**Joueur** : `lolmc.player.<commande>`, toutes : `lolmc.player.*` (défaut : tout le monde ; `lolmc.player` = ancien nom). Commandes : `shop`, `team`, `party`, `queue`, `recall`, `ping`, `pick` (aussi `/champion`), `runes`, `spell`, `lock`, `roles`, `lobby`, et pour `/l` : `ff`, `stats`, `grimoire`, `honor` (`/l recap` et `/l honor` ; `/l runes`, `/l ping` et `/l shop` utilisent `runes`, `ping` et `shop`).

**Champions** : il faut **posséder** un champion pour le jouer : `lolmc.champion.<id>`, tous : `lolmc.champion.*` (défaut : op ; `lolmc.champion.use` = ancien nom). L'identifiant est le nom du champion en minuscules, sans espace ni apostrophe (`garen`, `drmundo`, `kaisa`, `jarvaniv`).
- La **rotation gratuite** rend 10 champions (2 par rôle) jouables par tout le monde et change chaque mardi à minuit : `champions.auto-rotation` dans `config.yml` (`enabled`, `per-role`, `day`). `champions.free-rotation` ajoute des champions gratuits en permanence. `/champion list` affiche les champions gratuits et la date du prochain changement.
- Les champions non possédés apparaissent verrouillés (🔒) dans les menus et barrés dans `/champion list` ; la sélection automatique (fin du temps) ne choisit qu'un champion possédé.
- Un joueur qui ne possède aucun champion ne peut pas entrer en file locale (`/queue`, `/roles`). Via le proxy, le contrôle n'a lieu qu'en sélection : s'il ne possède rien, il reçoit le premier champion de la rotation gratuite (ou, si elle est vide, Garen : la partie ne peut pas démarrer avec une place vide).
- `/lola join` exige aussi de posséder le champion choisi.

**Skins** : `lolmc.skin.<champion>.<skin>` (ex. `lolmc.skin.jinx.arcane`), tous : `lolmc.skin.*` (défaut : personne ; `lolmc.skin` = ancien nom). `/lola permcheck` vérifie que chaque skin du code a sa permission déclarée.

### Proxy

| Permission | Rôle |
|------------|------|
| `lolmc.play` | `/lol` et `/lolr` (accordée à la connexion si aucun plugin de permissions n'a décidé) |
| `lolmc.admin` | `/lolr on\|off`, `/lols` |

### Exemples LuckPerms

```
/lpb group default permission set lolmc.play true      # proxy : file pour tous
/lpb group admin permission set lolmc.admin true       # proxy : gestion du classé
/lp group admin permission set lolmc.admin.* true      # jeu : admin complet
/lp group moderateur permission set lolmc.admin.test true
/lp group animateur permission set lolmc.admin.join true   # seulement /lola join
/lp group default permission set lolmc.champion.garen true # posséder Garen
/lp user Pseudo permission set lolmc.champion.* true       # tous les champions
/lp group vip permission set lolmc.skin.* true
```
