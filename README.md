<div align="center">

# LolMC

**Le 5 contre 5 de League of Legends, dans Minecraft. Aucun mod à installer.**

[![Build](https://github.com/charlyg31/lol-minecraft/actions/workflows/build.yml/badge.svg)](https://github.com/charlyg31/lol-minecraft/actions/workflows/build.yml)
![Paper 26.3](https://img.shields.io/badge/Paper-26.3-blue)
![Java 25](https://img.shields.io/badge/Java-25-orange)
![173 champions](https://img.shields.io/badge/champions-173-brightgreen)
![524 skins](https://img.shields.io/badge/skins-524-purple)
![Bêta](https://img.shields.io/badge/statut-b%C3%AAta-yellow)

[Télécharger](https://github.com/charlyg31/lol-minecraft/releases) · [Installation](#installation) · [Commandes](#commandes) · [Configuration](#configuration) · [Documentation](#documentation) · [Signaler un bug](https://github.com/charlyg31/lol-minecraft/issues)

![L'arène vue du ciel](docs/images/arene.jpg)

</div>

LolMC est un plugin Paper qui recrée fidèlement une partie de MOBA : trois voies, une jungle, des sbires, des tourelles, du brouillard de guerre et un Nexus à détruire. Les joueurs se connectent avec Minecraft vanilla et jouent directement — aucun mod, aucun resource pack obligatoire.

---

## Sommaire

- [Points forts](#points-forts)
- [Aperçu](#aperçu)
- [173 champions](#173-champions)
- [Mécanique de jeu](#mécanique-de-jeu)
- [Skins](#skins)
- [File d'attente et lobby](#file-dattente-et-lobby)
- [Installation](#installation)
- [Configuration](#configuration)
- [Commandes](#commandes)
- [Permissions](#permissions)
- [Documentation](#documentation)
- [Compiler](#compiler)
- [Mentions légales](#mentions-légales)

---

## Points forts

- **173 champions** avec leur passif et leurs 4 sorts — dégâts, délais, coûts et portées suivent le patch 26.20 de LoL (100 unités LoL = 1 bloc).
- **Sorts animés** en vrais modèles de blocs : haches géantes, requin, tornades, cages, boule de feu… jamais de simples particules.
- **524 skins** signés dans le jar — ils fonctionnent sans rien installer. 351 skins changent aussi l'apparence des sorts, 350 ont leur propre animation d'attaque de base.
- **Partie complète** : sbires, 22 tourelles, inhibiteurs, Héraut, Baron Nashor, dragons élémentaires, Dragon Ancien, plantes, buissons et balises de vision.
- **Objets, runes et sorts d'invocateur** avec boutique accessible à la fontaine.
- **File d'attente avec rôles et groupes**, sélection des champions, parties normales et classées.
- **Retour en partie** après une déconnexion ou un changement de serveur, tant que la partie n'est pas terminée.
- **Boutique de champions et de skins** payée en points gagnés en jouant. Rien ne se vend contre de l'argent réel.
- **Statistiques** : historique des parties, classements et tableau de bord web.
- **Multi-instances** (expérimental) : plusieurs parties simultanées sur un seul serveur, chacune dans son propre monde isolé.

---

## Aperçu

| | |
|---|---|
| ![Combat 5 contre 5](docs/images/combat.jpg) | ![Baron Nashor](docs/images/baron.jpg) |
| ![Siège d'une tourelle](docs/images/siege.jpg) | ![La rivière](docs/images/riviere.jpg) |

<sub>Captures prises sur la carte du serveur.</sub>

![Une partie des skins disponibles](docs/images/skins.jpg)

---

## 173 champions

| Rôle | Champions |
|------|-----------|
| **Top** | Aatrox, Ambessa, Camille, Cho'Gath, Darius, Dr. Mundo, Fiora, Gangplank, Garen, Gnar, Gwen, Illaoi, Irelia, Jax, Jayce, K'Sante, Kayle, Kennen, Kled, Malphite, Mordekaiser, Nasus, Olaf, Ornn, Poppy, Quinn, Renekton, Riven, Rumble, Sett, Shen, Singed, Sion, Tahm Kench, Teemo, Trundle, Tryndamere, Urgot, Volibear, Yorick, Zaahen |
| **Jungle** | Amumu, Bel'Veth, Briar, Diana, Ekko, Elise, Evelynn, Fiddlesticks, Gragas, Graves, Hecarim, Ivern, Jarvan IV, Kayn, Kha'Zix, Kindred, Lee Sin, Lillia, Master Yi, Naafiri, Nidalee, Nocturne, Nunu & Willump, Rammus, Rek'Sai, Rengar, Sejuani, Shaco, Shyvana, Skarner, Udyr, Vi, Viego, Warwick, Wukong, Xin Zhao, Zac |
| **Mid** | Ahri, Akali, Akshan, Anivia, Annie, Aurelion Sol, Aurora, Azir, Brand, Cassiopeia, Corki, Fizz, Galio, Heimerdinger, Hwei, Karthus, Kassadin, Katarina, LeBlanc, Lissandra, Locke, Lux, Malzahar, Mel, Neeko, Orianna, Qiyana, Ryze, Swain, Sylas, Syndra, Taliyah, Talon, Twisted Fate, Veigar, Vel'Koz, Vex, Viktor, Vladimir, Xerath, Yasuo, Yone, Zed, Ziggs, Zoe |
| **Support** | Alistar, Bard, Blitzcrank, Braum, Janna, Karma, Leona, Lulu, Maokai, Milio, Morgana, Nami, Nautilus, Pantheon, Pyke, Rakan, Rell, Renata Glasc, Senna, Seraphine, Sona, Soraka, Taric, Thresh, Yuumi, Zilean, Zyra |
| **ADC** | Aphelios, Ashe, Caitlyn, Draven, Ezreal, Jhin, Jinx, Kai'Sa, Kalista, Kog'Maw, Lucian, Miss Fortune, Nilah, Samira, Sivir, Smolder, Tristana, Twitch, Varus, Vayne, Xayah, Yunara, Zeri |

Chaque champion a son passif et ses 4 sorts (Q/W/E/R) avec scaling AD/AP, prévisualisation des sorts visible du seul lanceur, et recharges affichées dans la hotbar.

---

## Mécanique de jeu

### Sbires

- Première vague à 0:30, puis toutes les 30 s (25 s dès 14:00, 20 s dès 25:00).
- Vague : 3 mêlées, 1 canon (toutes les 3 vagues, puis toutes les 2, puis chaque vague), 3 casters. Super-sbire en queue de vague après un inhibiteur détruit (2 quand les 3 tombent).
- Stats améliorées toutes les 90 s selon les formules du wiki LoL ; or et XP par type de sbire.
- Ciblage identique à LoL : appel à l'aide sur un allié attaqué, sinon sbire ennemi le plus proche, champion en dernier recours.
- Les sbires ne voient pas un champion caché dans un buisson (sauf vision alliée dans le même buisson).

### Tourelles et structures

- 0,833 attaque/s, portée 750, projectile imblocable à 1200 unités/s.
- **Armure renforcée** : −80 % de tous les dégâts sans sbire allié à portée.
- Plaques (patch 26.1), Rempart, Croissance cristalline, baisse d'armure des tourelles extérieures de 11:00 à 15:00.
- Vision vraie (1100 unités) : les buissons à portée ne cachent rien.
- Régénération des inhibiteurs, du Nexus et des tourelles de base. Protection anti-backdoor.

### Jungle

Camps classiques, buffs Bleu et Rouge, Larves du Néant, **Héraut** (invoqué puis monté pour diriger sa charge), **Baron Nashor** (3 formes, Main du Baron qui renforce les sbires), **dragons élémentaires** avec âme au 4ᵉ et Dragon Ancien.

**Plantes** : Cône explosif, Fruit de miel, Bulbe révélateur.

Les monstres dorment jusqu'au premier coup, puis attaquent le champion le plus proche dans leur laisse. Chaque changement de cible coûte de la patience (6 au total) ; à zéro ou hors laisse, le monstre rentre en se soignant.

### Vision

- Brouillard de guerre : champions, sbires, tourelles et wards révèlent la zone pour leur équipe.
- **Buissons** : un champion dedans est invisible pour les ennemis sans vision dans ce buisson.
- Attaquer ou lancer un sort révèle le champion 2 s si un ennemi est à ≤ 10 blocs.
- **Reliques** : Balise camouflée (donnée au départ), Brouilleur oraculaire (drone 8 s qui neutralise les balises ennemies), Altération divinatoire (dès niveau 9).
- Balises de contrôle (2 max par joueur).

### Systèmes de combat

- **Dégâts** : armure/RM, pénétration plate et en %, boucliers, réduction de soins, vrais dégâts, critiques, vol de vie, omnivamp.
- **Contrôles** : étourdissement, immobilisation, silence, ralentissement, projection — avec ténacité.
- **Économie** : or passif, or des sbires, primes de série, assistances, plaques de tourelle.
- **Runes** : les 5 voies complètes, keystones et runes mineures.
- **Objets** : catalogue complet avec passifs et actifs, élixirs dès niveau 9. Hotbar à deux pages.
- **Sorts d'invocateur** : Flash, Embrasement, Soin, Barrière, Fatigue, Téléportation, Châtiment, Purge, Fantôme.

### Fin de partie

Après la victoire, chaque joueur voit un **récapitulatif** : KDA, CS/min, or, dégâts, soins, balises, objets, keystone, sorts d'invocateur et le meilleur joueur (★) de l'équipe gagnante. Pendant 30 s, chacun peut **honorer un allié** (`/l honor <pseudo>`).

### Inactivité (AFK)

Après 2 min sans action, le joueur est averti. Après 3 min, il est **signalé absent** à son équipe — l'abandon devient possible dès 5 min et les absents ne comptent pas dans les votes. En classé, un joueur signalé absent ne gagne pas d'Elo et en perd 15.

---

## Skins

**524 skins** sont signés dans le jar et fonctionnent sans rien faire :
- **173** skins de base (un par champion)
- **351** variantes avec leurs propres visuels de sorts et animations d'attaque

Le skin porté change aussi l'apparence des sorts : Annie Panda appelle un panda géant, Cho'Gath boulanger d'automne fait tomber une tarte à la citrouille.

Pour ajouter ou modifier un skin : remplacer l'image dans `plugins/LolMC/skins/` (`<champion>.png` ou `<champion>_<skin>.png`, 64×64) puis `/lola skins import`. Une clé gratuite mineskin.org (`skins.mineskin-api-key`) accélère l'opération.

---

## File d'attente et lobby

La file d'attente supporte les **rôles** (top, jungle, mid, adc, support), les **groupes** (jusqu'à 5) et les **parties classées** avec bans et picks. Le flux complet :

1. `/lol top mid` — rejoindre la file avec ses rôles préférés
2. Partie trouvée → `/lol accept`
3. Sélection des champions → `/pick <champion>` ou menu `/champion`
4. Partie lancée automatiquement

**Boutique de champions et de skins** : `/lol boutique` (depuis n'importe quel serveur du réseau) ou `/shop` directement sur le serveur de jeu. Les points sont gagnés en jouant (barème des IP de LoL avant 2017). Première victoire du jour : +150 points bonus. Les champions coûtent leur prix IP de fin 2016 (450 à 6300), les skins 6300 points. `/lola points <joueur> [±nombre]` pour consulter ou modifier un solde (admin).

**Rotation gratuite** : 10 champions changent chaque semaine (2 par rôle), jouables par tous sans achat.

---

## Installation

Pré-requis : **Paper 26.3**, **Java 25**.

### Serveur seul

1. Télécharge `LolMC.jar` dans les [releases](https://github.com/charlyg31/lol-minecraft/releases) et place-le dans `plugins/`.
2. Démarre le serveur une fois : il crée `plugins/LolMC/config.yml`.
3. Construis ta carte dans le monde `lolmc_template` et place les structures avec `/lola` ([guide](docs/carte.md)).
4. Lance une partie de test seul avec `/lola solo`.

### Avec BungeeCord (réseau multi-serveurs)

1. Installe `LolMC-Bungee.jar` dans `plugins/` du proxy.
2. Dans `plugins/LolMC-Bungee/config.yml`, renseigne `game-server` et `lobby-server`.
3. Dans `plugins/LolMC/config.yml` du serveur de jeu, active `bridge.enabled: true`.
4. Les joueurs utilisent `/lol` depuis n'importe quel serveur du réseau.

**Dépendances optionnelles**

| Plugin | Rôle |
|--------|------|
| [LuckPerms](https://luckperms.net) | Obligatoire pour la boutique et les permissions de champions/skins |
| BungeePerms | Alternative à LuckPerms côté proxy |
| Multiverse-Core | Gestion de plusieurs mondes |
| BungeeTabListPlus | Variables de stats dans la tabliste (`lolmc_team`, `lolmc_kda`, etc.) |

---

## Configuration

### `plugins/LolMC/config.yml` (extraits)

```yaml
bridge:
  enabled: false          # true derrière BungeeCord
  game-server: "lolmc-01"
  lobby-server: "lobby"

world:
  template: "lolmc_template"
  use-instances: false    # multi-instances (expérimental)
  max-instances: 4

shop:
  base-only: true         # achat uniquement à la fontaine
  base-radius: 15.0

combat:
  aa-lock-on: true        # clic = verrouillage de cible

fog:
  enabled: true
  vision-range: 13.5      # 1350 unités

database:
  type: sqlite            # sqlite | mysql
  mysql: { host: localhost, port: 3306, database: lolmc, user: root, password: "" }

api:
  enabled: false
  port: 8080
  key: ""                 # clé X-Api-Key (vide = sans auth)
```

### `plugins/LolMC-Bungee/config.yml`

```yaml
game-server: "lolmc-01"
lobby-server: "lobby"
fallback-server: "survie"
players-per-game: 10
max-party-size: 5
```

### Équilibrage — `plugins/LolMC/champions.yml`

Facultatif. Ne sert qu'à **surcharger** les valeurs du code (délais, coûts, dégâts, ratios) sans recompiler. Rechargé par `/lola reload`. Livré vide ; une ancienne version est sauvegardée automatiquement en `.bak`.

### Mode multi-instances (expérimental)

Avec `use-instances: true`, chaque match copie le monde template dans un monde isolé (`lolmc_game_1`, `lolmc_game_2`…). Chaque instance a sa propre partie, ses sbires, sa jungle, ses tourelles, son brouillard et ses statistiques. Les mondes vides sont supprimés automatiquement ; les mondes laissés par un crash sont nettoyés au démarrage.

---

## Commandes

### Joueur — serveur de jeu

| Commande | Description |
|----------|-------------|
| `/roles` | Menu de préparation (rôles, file d'attente) |
| `/queue [leave]` | Rejoindre ou quitter la file locale |
| `/party <invite\|accept\|leave\|info>` | Gérer son groupe |
| `/champion <pick <nom>\|list>` · `/pick <champion>` | Choisir son champion |
| `/spell <sort1> <sort2>` · `/lock` | Sorts d'invocateur, verrouiller la sélection |
| `/runes` | Page de runes |
| `/shop` | Boutique d'objets |
| `/recall` | Retour à la base |
| `/ping <danger\|omw\|missing\|assist\|enemy>` | Ping d'équipe |
| `/t <message>` · `/a <message>` | Chat d'équipe / chat de toute la partie |
| `/l ff` | Vote d'abandon |
| `/l stats` | Statistiques en cours de partie |
| `/l grimoire <sort possédé> <nouveau>` | Grimoire déchaîné : échanger un sort d'invocateur |
| `/l recap` · `/l honor <pseudo>` | Fin de partie : récapitulatif, honorer un allié |

### Admin — `/lola`

| Catégorie | Commandes |
|-----------|-----------|
| Partie | `start`, `stop`, `select`, `join <champion>`, `reload`, `permcheck` |
| Carte | `set`, `position`, `center`, `schem`, `road`, `jungle`, `plant`, `baronpit`, `shopnpc`, `mode`, `template [save]` |
| Test | `solo`, `testgame`, `give`, `level`, `gold`, `hp`, `resetcd`, `buff`, `spawn`, `wave`, `team`, `debug` |
| Instances | `instance` (liste), `instance <n>`, `instance template` |
| Skins/points | `skins import`, `points <joueur> [±nombre]` |

**`/lola join <champion>`** — rejoindre une partie en cours. Le joueur entre dans l'équipe la moins remplie, au niveau moyen des participants, avec or de rattrapage, sa page de runes et ses sorts d'invocateur.

### Proxy — `/lol`, `/lols`, `/lolr`

| Commande | Description |
|----------|-------------|
| `/lol <rôle1> <rôle2>` | Rejoindre la file normale (min. 2 rôles) |
| `/lol all` | Accepter tous les rôles |
| `/lol leave` | Quitter la file |
| `/lol accept` · `/lol refuse` | Répondre à une partie trouvée |
| `/lol rejoin` | Revenir dans sa partie après une déconnexion |
| `/lol boutique` | Boutique de champions et de skins |
| `/lol party invite\|accept\|leave\|kick\|promote\|disband` | Gérer le groupe |
| `/lolr …` | File classée (bans et picks) |
| `/lols [rôle]` | Test solo du flux complet (admin) |

---

## Permissions

Compatibles **LuckPerms**. Chaque famille a un joker `.*`.

| Permission | Rôle |
|------------|------|
| `lolmc.player.*` | Toutes les commandes joueur |
| `lolmc.admin.*` | Toutes les commandes admin |
| `lolmc.admin.game` | `start`, `stop`, `join`, `instance`… |
| `lolmc.admin.config` | `set`, `position`, `road`, `skins`… |
| `lolmc.admin.test` | `solo`, `give`, `level`, `gold`… |
| `lolmc.champion.<id>` | Posséder un champion (`garen`, `drmundo`, `kaisa`…) |
| `lolmc.champion.*` | Tous les champions |
| `lolmc.skin.<champion>.<skin>` | Posséder un skin |
| `lolmc.skin.*` | Tous les skins |
| `lolmc.play` | File d'attente côté proxy |

```bash
# Exemples LuckPerms
/lpb group default permission set lolmc.play true
/lp group admin permission set lolmc.admin.* true
/lp user Pseudo permission set lolmc.champion.* true
/lp group vip permission set lolmc.skin.* true
```

---

## Documentation

| Page | Contenu |
|------|---------|
| [Le jeu en détail](docs/gameplay.md) | Champions, sbires, tourelles, jungle, vision, AFK, fin de partie |
| [Configurer la carte](docs/carte.md) | Structures, voies, camps, plantes, minimap |
| [Configuration](docs/configuration.md) | `config.yml`, proxy, équilibrage, base de données, instances |
| [Commandes et permissions](docs/commandes.md) | Référence complète, exemples LuckPerms |
| [Boutique, points et skins](docs/boutique-et-skins.md) | Gains, prix, installation des skins, sorts habillés |
| [Skins sur mesure](docs/skins-sur-mesure.md) | Dessiner les visuels d'un skin |
| [API web](docs/api.md) | Routes, tableau de bord |
| [Développement](docs/developpement.md) | Architecture, compilation, release |

---

## Compiler

```bash
# Serveur de jeu
mvn package

# Plugin proxy BungeeCord
cd bungee-plugin && mvn package
```

Nécessite le **JDK 25** et **Maven 3.6.3** ou plus récent.

---

## Mentions légales

LolMC est un projet de fan, gratuit et non officiel. Il n'est ni approuvé ni sponsorisé par Riot Games ou Mojang. League of Legends et les noms de ses champions appartiennent à **Riot Games**. Minecraft appartient à **Mojang** et **Microsoft**.
