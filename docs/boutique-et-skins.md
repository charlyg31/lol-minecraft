# Boutique, points et skins

[← Retour au README](../README.md)

Acheter des champions et des skins avec des points gagnés en jouant, et installer les 524 skins.

## Boutique

`/lol boutique` (`lolmc.player.boutique`), deux catégories. *Champions* : ceux que le joueur ne possède pas ; un champion de la rotation gratuite reste en vente, car il n'est pas possédé. *Skins* : ceux des champions possédés. Un achat donne la permission par **LuckPerms**, obligatoire pour acheter ; un article possédé ne peut pas être racheté. Les points suivent le barème des points d'influence (IP) de LoL avant 2017 : 18 + 2,312 par minute pour une victoire, 16 + 1,405 pour une défaite (30 min : 87 et 58), rien sous 15 minutes ou si le joueur est signalé absent. La première victoire du jour ajoute 150 points (de nouveau disponible après 22 h). Les champions coûtent leur prix en IP de fin 2016 (450 à 6300) et un skin 6300 points. Prix, durée minimale et multiplicateur : `boutique` dans `config.yml`. `/lola points <joueur> [±nombre]` affiche ou modifie un solde.

## Skins

![Une partie des personnages](images/skins.jpg)

### Installer les skins et les têtes

`/lola skins import` envoie les images de `plugins/LolMC/skins` (`<champion>.png` ou `<champion>_<skin>.png`, 64×64) à mineskin.org pour les faire signer, puis remplit `skins.yml` ; la tête du champion dans les menus vient du même skin. 524 skins originaux (173 personnages et 351 variantes) sont fournis. Pour changer un skin, remplacer son image et relancer la commande. Le serveur doit avoir accès à Internet ; une clé gratuite (`skins.mineskin-api-key`, ou un fichier `Api.txt` à la racine du serveur) accélère l'installation.

### Sorts habillés par le skin

chaque variante donne aussi son thème aux sorts (blocs, projectiles, armes affichées, sons, petite animation d'ultime) : hiver, braise, nuit étoilée, printemps, royal, coraux, automne, tempête, cristal. *Annie Panda* a son propre thème (nature et bambou) et un panda géant à la place de l'ours. C'est uniquement visuel : dégâts, portées, tailles et délais ne changent pas. Twisted Fate, Qiyana, Aphelios, Udyr, Hwei et Kayn gardent leurs couleurs, car elles informent les joueurs (carte, élément, arme, forme). Les thèmes se règlent dans `champion/kit/SkinFx.java`.

Permissions des skins et des champions : [Commandes et permissions](commandes.md#permissions).
