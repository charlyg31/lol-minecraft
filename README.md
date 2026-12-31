<div align="center">

# LolMC

**Le 5 contre 5 de League of Legends, dans Minecraft. Aucun mod à installer.**

[![Build](https://github.com/charlyg31/lol-minecraft/actions/workflows/build.yml/badge.svg)](https://github.com/charlyg31/lol-minecraft/actions/workflows/build.yml)
![Paper 26.3](https://img.shields.io/badge/Paper-26.3-blue)
![Java 25](https://img.shields.io/badge/Java-25-orange)
![Bêta](https://img.shields.io/badge/statut-b%C3%AAta-yellow)

[Télécharger](https://github.com/charlyg31/lol-minecraft/releases) · [Installer](#installation) · [Documentation](#documentation) · [Signaler un bug](https://github.com/charlyg31/lol-minecraft/issues)

![L'arène vue du ciel](docs/images/arene.jpg)

</div>

LolMC est un plugin Paper qui recrée fidèlement une partie de MOBA : trois voies, une jungle, des sbires, des tourelles, du brouillard de guerre et un Nexus à détruire. Les joueurs se connectent avec Minecraft vanilla et jouent directement.

## Points forts

- **173 champions**, chacun avec son passif et ses 4 sorts. Dégâts, délais, coûts et portées suivent le patch 26.20 de LoL.
- **Des sorts animés** en vrais modèles de blocs : haches géantes, requin, tornades, cages…
- **524 skins originaux**, dont 351 avec leurs propres visuels de sorts et 350 avec leur propre attaque de base. Annie Panda se bat avec un panda géant, Cho'Gath boulanger lance des tartes.
- **Une partie complète** : sbires, 22 tourelles, inhibiteurs, dragons, Héraut, Baron, plantes, buissons et balises de vision.
- **Objets, runes et sorts d'invocateur**, avec boutique accessible à la fontaine.
- **File d'attente avec rôles et groupes**, sélection des champions, parties normales et classées.
- **Retour en partie** après une déconnexion, tant que la partie n'est pas terminée.
- **Boutique de champions et de skins** payée en points gagnés en jouant. Rien ne se vend contre de l'argent réel.
- **Statistiques** : historique des parties, classements et tableau de bord web.

## Aperçu

| | |
|---|---|
| ![Combat 5 contre 5](docs/images/combat.jpg) | ![Baron Nashor](docs/images/baron.jpg) |
| ![Siège d'une tourelle](docs/images/siege.jpg) | ![La rivière](docs/images/riviere.jpg) |

<sub>Captures prises sur la carte du serveur.</sub>

![Une partie des personnages](docs/images/skins.jpg)

## Installation

Il faut un serveur **Paper 26.3** sous **Java 25**.

1. Télécharge `LolMC.jar` dans les [releases](https://github.com/charlyg31/lol-minecraft/releases) et place-le dans `plugins/`.
2. Démarre le serveur une fois : il crée `plugins/LolMC/config.yml`.
3. Construis ta carte dans le monde `lolmc_template`, puis place les structures en suivant le [guide de la carte](docs/carte.md).
4. Lance une partie de test seul avec `/lola solo`.

**En option**

- Les 524 skins fonctionnent sans rien installer. `/lola skins import` sert uniquement à ajouter tes propres images.
- [LuckPerms](https://luckperms.net), requis pour les achats en boutique.
- `LolMC-Bungee.jar` sur un proxy BungeeCord, pour une file d'attente sur tout le réseau.
- Multiverse-Core, pour gérer plusieurs mondes.

## Commandes utiles

| Commande | Effet |
|---|---|
| `/queue` | Rejoindre la file d'attente |
| `/roles` | Choisir ses rôles avant la partie |
| `/party` | Jouer en groupe |
| `/lol rejoin` | Revenir dans sa partie après une déconnexion (avec BungeeCord) |
| `/lol boutique` | Acheter des champions et des skins |
| `/l ff` | Voter l'abandon |
| `/lola solo` | Lancer une partie seul pour tester (admin) |

Toutes les commandes et permissions : [docs/commandes.md](docs/commandes.md).

## Documentation

| Page | Contenu |
|---|---|
| [Le jeu en détail](docs/gameplay.md) | Champions, sbires, tourelles, jungle, vision, fin de partie |
| [Configurer la carte](docs/carte.md) | Structures, routes, camps, plantes, minimap |
| [Configuration](docs/configuration.md) | `config.yml`, proxy, équilibrage, base de données, instances |
| [Commandes et permissions](docs/commandes.md) | Joueurs, admins, proxy, exemples LuckPerms |
| [Boutique, points et skins](docs/boutique-et-skins.md) | Gains, prix, installation des skins, sorts habillés |
| [Skins sur mesure](docs/skins-sur-mesure.md) | Dessiner les visuels d'un skin |
| [API web](docs/api.md) | Routes, tableau de bord |
| [Développement](docs/developpement.md) | Architecture, compilation, release |

## Compiler

```bash
mvn package                      # serveur de jeu
cd bungee-plugin && mvn package  # proxy
```

Il faut le JDK 25 et Maven 3.6.3 ou plus récent.

## État du projet

LolMC est en **bêta**. Les 173 champions ont été testés sur des parties complètes 5 contre 5, mais le projet manque encore de retours de vrais joueurs sur la durée. Des bugs subsistent sûrement : n'hésite pas à les signaler dans les [issues](https://github.com/charlyg31/lol-minecraft/issues), en précisant le champion, le sort et ce qui s'est passé.

## Mentions légales

LolMC est un projet de fan, gratuit et non officiel. Il n'est ni approuvé, ni sponsorisé par Riot Games ou Mojang. League of Legends et les noms de ses champions appartiennent à Riot Games. Minecraft appartient à Mojang et Microsoft.
