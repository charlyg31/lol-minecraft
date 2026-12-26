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

LolMC est un plugin Paper qui recrée une vraie partie de MOBA : trois voies, une jungle, des sbires, des tourelles, du brouillard de guerre et un Nexus à détruire. Les joueurs se connectent avec un Minecraft normal et jouent.

## Points forts

- **173 champions**, chacun avec son passif et ses 4 sorts. Dégâts, délais, coûts et portées suivent le patch 26.20 de LoL.
- **Des sorts animés** en vrais modèles de blocs : haches géantes, requin, tornades, cages…
- **524 skins originaux**, dont 351 avec leurs propres sorts et 350 avec leur propre attaque de base. Annie Panda se bat avec un panda géant, Cho'Gath boulanger lance des tartes.
- **Une partie complète** : sbires, 22 tourelles, inhibiteurs, dragons, Héraut, Baron, plantes, buissons et balises.
- **Objets, runes et sorts d'invocateur**, avec boutique à la fontaine.
- **File d'attente avec rôles et groupes**, sélection des champions, parties normales et classées.
- **Retour en partie** après une déconnexion ou un changement de serveur, tant qu'elle n'est pas finie.
- **Boutique de champions et de skins** payée en points gagnés en jouant. Rien ne se vend en argent réel.
- **Statistiques** : historique, classements et tableau de bord web.

## Aperçu

| | |
|---|---|
| ![Combat 5 contre 5](docs/images/combat.jpg) | ![Baron Nashor](docs/images/baron.jpg) |
| ![Siège d'une tourelle](docs/images/siege.jpg) | ![La rivière](docs/images/riviere.jpg) |

<sub>Images de présentation, dessinées à partir de la vraie carte et de parties enregistrées sur le serveur.</sub>

![Une partie des personnages](docs/images/skins.jpg)

## Installation

Il faut un serveur **Paper 26.3** sous **Java 25**.

1. Télécharge `LolMC.jar` dans les [releases](https://github.com/charlyg31/lol-minecraft/releases) et mets-le dans `plugins/`.
2. Démarre le serveur une fois : il crée `plugins/LolMC/config.yml`.
3. Construis ta carte dans le monde `lolmc_template`, puis place les structures en suivant le [guide de la carte](docs/carte.md).
4. Essaie seul avec `/lola solo`.

**En option**

- Les 524 skins marchent sans rien installer. `/lola skins import` sert seulement à mettre tes propres images.
- [LuckPerms](https://luckperms.net), obligatoire pour les achats en boutique.
- `LolMC-Bungee.jar` sur un proxy BungeeCord, pour une file d'attente sur tout le réseau.
- Multiverse-Core, pour gérer les mondes.

## Commandes utiles

| Commande | Effet |
|---|---|
| `/queue` | Rejoindre la file d'attente |
| `/roles` | Choisir ses rôles |
| `/party` | Jouer en groupe |
| `/lol rejoin` | Revenir dans sa partie après une déconnexion (avec BungeeCord) |
| `/lol boutique` | Acheter des champions et des skins |
| `/l ff` | Voter l'abandon |
| `/lola solo` | Partie seul, pour tester (admin) |

Toutes les commandes et permissions : [docs/commandes.md](docs/commandes.md).

## Documentation

| Page | Contenu |
|---|---|
| [Le jeu en détail](docs/gameplay.md) | Liste des champions, sbires, tourelles, jungle, vision, fin de partie |
| [Configurer la carte](docs/carte.md) | Structures, routes, camps, plantes, minimap |
| [Configuration](docs/configuration.md) | `config.yml`, proxy, équilibrage, base de données, plusieurs parties |
| [Commandes et permissions](docs/commandes.md) | Joueurs, admins, proxy, exemples LuckPerms |
| [Boutique, points et skins](docs/boutique-et-skins.md) | Gains, prix, installation des skins, sorts habillés |
| [Skins sur mesure](docs/skins-sur-mesure.md) | Dessiner les sorts d'un skin |
| [API web](docs/api.md) | Routes, tableau de bord |
| [Développement](docs/developpement.md) | Architecture, compilation, release |

## Compiler

```bash
mvn package                      # serveur de jeu
cd bungee-plugin && mvn package  # proxy
```

Il faut le JDK 25 et Maven 3.6.3 ou plus récent.

## État du projet

LolMC est en **bêta**. Tous les champions ont été testés par des robots, dans des batailles 5 contre 5 et avec deux parties en même temps, mais pas encore par de vrais joueurs sur une longue durée. Il reste sûrement des bugs : dis-le dans les [issues](https://github.com/charlyg31/lol-minecraft/issues), avec le champion, le sort et ce qui s'est passé.

## Mentions légales

LolMC est un projet de fan, gratuit et non officiel. Il n'est ni approuvé, ni sponsorisé par Riot Games ou Mojang. League of Legends et les noms de ses champions appartiennent à Riot Games. Minecraft appartient à Mojang et Microsoft.
