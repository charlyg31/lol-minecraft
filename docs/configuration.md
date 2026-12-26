# Configuration

[← Retour au README](../README.md)

Réglages du serveur de jeu, du proxy, de l'équilibrage et de la base de données.

## Serveur de jeu — `plugins/LolMC/config.yml` (extraits)

```yaml
bridge:
  enabled: false                 # true derrière le proxy BungeeCord
  game-server: "lolmc-01"
  lobby-server: "lobby"

world:
  template: "lolmc_template"     # monde de référence, configuré une fois via /lola
  use-instances: false           # EXPÉRIMENTAL (voir plus bas)
  max-instances: 4               # parties simultanées max (0 = illimité)
  empty-game-minutes: 10         # partie sans aucun joueur connecté : minutes avant de l'abandonner (mode instances)
  name: "lolmc_template"         # monde de jeu utilisé quand use-instances=false
  lobby: "lobby"

bushes:
  blocks: [TALL_GRASS, LARGE_FERN, FERN, SWEET_BERRY_BUSH]   # blocs qui forment un buisson

shop:
  base-only: true                # achat uniquement à la fontaine
  base-radius: 15.0

combat:
  aa-lock-on: true               # un clic verrouille la cible, l'AA s'enchaîne à portée

turrets:
  attack-radius: 7.5             # 750 unités
  detection-height: 6
  beam-height: 6

fog:
  enabled: true
  vision-range: 13.5             # 1350 unités (vision d'un champion)

minimap:
  center-x: 0
  center-z: 0
  scale: CLOSE                   # CLOSEST=128 CLOSE=256 NORMAL=512 FAR=1024 FARTHEST=2048 blocs

database:
  type: sqlite                   # sqlite | mysql
  mysql: { host: localhost, port: 3306, database: lolmc, user: root, password: "", ssl: false }

api:
  enabled: false
  bind: "127.0.0.1"
  port: 8080
  key: ""                        # clé exigée dans l'en-tête X-Api-Key (vide = sans auth)
  cors-origin: "*"
```

## Équilibrage — `plugins/LolMC/champions.yml`

Facultatif. Les valeurs du jeu (délais, coûts par rang, dégâts, ratios) sont dans le code de chaque champion ; ce fichier ne sert qu'à les **surcharger** (une clé absente = valeur du code), rechargé par `/lola reload`. Il est livré vide (version 3) : au démarrage, une ancienne version qui dupliquait toutes les valeurs est sauvegardée en `champions.yml.v<ancienne version>.bak` puis remplacée.

Le bloc `heads:` liste les 173 champions avec un champ `PASTE_VALUE_HERE` à remplacer par la valeur base64 d'une tête personnalisée (par exemple depuis minecraft-heads.com).

## Proxy — `plugins/LolMC-Bungee/config.yml`

```yaml
game-server: "lolmc-01"     # nom exact du serveur de jeu dans la config BungeeCord
lobby-server: "lobby"
fallback-server: "survie"   # repli si le serveur d'origine du joueur est inconnu
players-per-game: 10
max-party-size: 5
```

**Retour en partie** : un joueur qui se déconnecte ou change de serveur garde sa place tant que la partie n'est pas finie. À son retour sur le réseau, et à chaque changement de serveur, le chat lui rappelle de faire `/lol rejoin` (cliquable). Il retrouve son champion, son niveau, son or et ses objets. En attendant, il ne peut pas chercher une autre partie. Sans BungeeCord, il suffit de se reconnecter au serveur de jeu.

Si le serveur de jeu s'arrête ou plante pendant une partie, le proxy ramène les joueurs sur `lobby-server`. La partie est annulée et n'est pas enregistrée dans l'historique.

## Persistance

`database.type` : `sqlite` (par défaut, fichier local) ou `mysql`. Les colonnes ajoutées par les mises à jour sont créées automatiquement dans une base existante.

MySQL 8 et MariaDB sont pris en charge. Si la connexion tombe, le plugin se reconnecte tout seul et enregistre la partie ensuite. Si elle échoue au démarrage, la console affiche la vraie cause (mot de passe refusé, hôte introuvable…).

## Mode multi-instances (expérimental)

Par défaut (`use-instances: false`), une seule partie tourne, directement dans le monde `world.name`. C'est le mode le plus testé.

Avec `use-instances: true`, chaque match copie le monde template dans un monde isolé (`lolmc_game_1`, `lolmc_game_2`…), dans la limite de `world.max-instances`.

- **Isolé par instance :** partie, sbires, jungle, tourelles, brouillard, récompenses, annonces, hauts faits, passifs, base, sélection des champions, vote d'abandon, tab et statistiques de fin de partie.
- **Équipes :** une seule table joueur → équipe, mais toutes les lectures sont limitées au monde du joueur ; deux parties ne se mélangent jamais.
- **Template :** copié depuis `plugins/LolMC/template/` s'il contient un monde, sinon depuis le dossier `world.template`. `/lola template save` enregistre le monde courant comme template et y rattache `map.yml`, `roads.yml` et `jungle.yml`.
- **Plantes :** chaque instance a les siennes (mêmes emplacements que le template), dont les chunks restent chargés pendant la partie.
- **Nettoyage :** un monde d'instance vide est supprimé (60 s après pour une partie en cours) ; les mondes `lolmc_game_*` laissés par un crash sont supprimés au démarrage.
- **Serveur partagé :** la map principale du serveur peut être une autre map. L'état d'un joueur (objets, niveau, vie, position, mode de jeu) est enregistré dans `plugins/LolMC/joueurs/` à l'entrée et rendu à la sortie, même après un crash ; les autres joueurs ne sont ni déplacés ni modifiés.
- **Mort :** le joueur voit la partie par les yeux d'un allié vivant (accroupi : allié suivant), sans pouvoir voler librement ni regarder un ennemi, puis revient à la fontaine avec toute sa vie.
- **Arène incassable :** les joueurs y sont en mode aventure, la casse et la pose de blocs sont bloquées sauf en créatif.
- **BungeeTabListPlus :** variables `lolmc_team`, `lolmc_champion`, `lolmc_kills`, `lolmc_deaths`, `lolmc_assists`, `lolmc_kda`, `lolmc_cs`, `lolmc_gold`, `lolmc_game` (ex. `${player lolmc_kda}`). Les classes BTLP de `src/main/java/codecrafter47` sont des stubs de compilation exclus du JAR.
