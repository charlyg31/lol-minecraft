# Le jeu en détail

[← Retour au README](../README.md)

Champions, sbires, tourelles, jungle, vision, inactivité et fin de partie. Les valeurs suivent les données du patch 26.20 de League of Legends ; 100 unités LoL = 1 bloc.

## 173 champions

| Rôle | Champions |
|------|-----------|
| Top | Aatrox, Ambessa, Camille, Cho'Gath, Darius, Dr. Mundo, Fiora, Gangplank, Garen, Gnar, Gwen, Illaoi, Irelia, Jax, Jayce, K'Sante, Kayle, Kennen, Kled, Malphite, Mordekaiser, Nasus, Olaf, Ornn, Poppy, Quinn, Renekton, Riven, Rumble, Sett, Shen, Singed, Sion, Tahm Kench, Teemo, Trundle, Tryndamere, Urgot, Volibear, Yorick, Zaahen |
| Jungle | Amumu, Bel'Veth, Briar, Diana, Ekko, Elise, Evelynn, Fiddlesticks, Gragas, Graves, Hecarim, Ivern, Jarvan IV, Kayn, Kha'Zix, Kindred, Lee Sin, Lillia, Master Yi, Naafiri, Nidalee, Nocturne, Nunu & Willump, Rammus, Rek'Sai, Rengar, Sejuani, Shaco, Shyvana, Skarner, Udyr, Vi, Viego, Warwick, Wukong, Xin Zhao, Zac |
| Mid | Ahri, Akali, Akshan, Anivia, Annie, Aurelion Sol, Aurora, Azir, Brand, Cassiopeia, Corki, Fizz, Galio, Heimerdinger, Hwei, Karthus, Kassadin, Katarina, LeBlanc, Lissandra, Locke, Lux, Malzahar, Mel, Neeko, Orianna, Qiyana, Ryze, Swain, Sylas, Syndra, Taliyah, Talon, Twisted Fate, Veigar, Vel'Koz, Vex, Viktor, Vladimir, Xerath, Yasuo, Yone, Zed, Ziggs, Zoe |
| Support | Alistar, Bard, Blitzcrank, Braum, Janna, Karma, Leona, Lulu, Maokai, Milio, Morgana, Nami, Nautilus, Pantheon, Pyke, Rakan, Rell, Renata Glasc, Senna, Seraphine, Sona, Soraka, Taric, Thresh, Yuumi, Zilean, Zyra |
| ADC | Aphelios, Ashe, Caitlyn, Draven, Ezreal, Jhin, Jinx, Kai'Sa, Kalista, Kog'Maw, Lucian, Miss Fortune, Nilah, Samira, Sivir, Smolder, Tristana, Twitch, Varus, Vayne, Xayah, Yunara, Zeri |

Chaque champion a son passif et ses 4 sorts (Q/W/E/R) avec scaling AD/AP, une prévisualisation des sorts visible du seul lanceur et des recharges affichées dans la hotbar. Les sorts utilisent des modèles animés (jamais de particules) et suivent les délais de LoL.

## Sbires

- Première vague à 0:30, puis toutes les 30 s (25 s dès 14:00, 20 s dès 30:00).
- Vague : 3 mêlées, un canon (toutes les 3 vagues, puis 2 dès 14:00, puis chaque vague dès 25:00), 3 casters ; super-sbire en queue de vague après un inhibiteur détruit (2 quand les 3 sont tombés).
- Stats améliorées toutes les 90 s selon les formules du wiki ; or et XP par type.
- Ciblage LoL : appel à l'aide quand un champion allié est attaqué, sinon le **sbire ennemi le plus proche**, et un champion seulement s'il n'y a aucun sbire. La cible est gardée tant qu'elle reste valide et à portée.
- Casters et canons tirent des projectiles, y compris sur les structures, depuis leur portée.
- Les sbires ne voient pas un champion caché dans un buisson, sauf s'ils sont dans le même buisson ou que leur équipe y a de la vision.

## Tourelles et structures

- 0,833 attaque/s, portée 750, projectile à 1200 unités/s imblocable, dégâts selon le niveau de la tourelle et la minute.
- Priorité : appel à l'aide (champion qui blesse un champion allié), puis canon/super-sbire, mêlée, caster, champion. La cible est gardée tant qu'elle est valide.
- Montée en puissance (+50 % par tir sur un champion, max +150 %), 30 % de pénétration d'armure.
- **Armure renforcée** : −80 % de tous les dégâts sans sbire attaquant à proximité, réactivée 3 s après leur départ.
- Plaques (patch 26.1), Rempart, Croissance cristalline, baisse d'armure des tourelles extérieures de 11:00 à 15:00.
- Vision vraie des tourelles (1100 unités) : les buissons à portée ne cachent rien à leur équipe.
- Régénération des inhibiteurs, du Nexus et des tourelles de base ; réapparition des tourelles de Nexus.
- Protection anti-backdoor : chaque structure n'est attaquable qu'après celle qui la précède.

## Jungle

Camps classiques, buffs Bleu et Rouge, Larves du Néant, Héraut (invoqué puis monté par un allié qui dirige sa charge), Baron Nashor (3 formes de fosse, Main du Baron qui renforce les sbires), dragons élémentaires avec âme au 4ᵉ et Dragon Ancien. Plantes : Cône explosif, Fruit de miel et Bulbe révélateur (voir [Plantes](carte.md#plantes--lola-plant)).

Les monstres dorment jusqu'au premier coup, puis tout le camp attaque le champion le plus proche dans sa laisse. Chaque changement de cible coûte de la patience (6 au total) ; à zéro, hors laisse ou sans coup reçu, le monstre rentre au camp en se soignant. Les petits loups et raptors meurent 10 s après leur grand monstre, et les Krugs se divisent en mini-krugs déjà en combat.

## Vision

- Brouillard de guerre : champions, sbires, tourelles et wards donnent la vision de leur équipe.
- Buissons : un champion dedans est invisible pour les ennemis, sauf si ceux-ci ont un champion ou une ward dans le même buisson.
- Attaquer ou lancer un sort **révèle 2 s**, même depuis un buisson, si un champion ou un sbire ennemi est à 10 blocs ou moins (les monstres de la jungle ne comptent pas).
- **Reliques** (une à la fois, à charges, recharge selon le niveau moyen des champions) : Balise camouflée (2 charges, 210 → 90 s, donnée au départ), Brouilleur oraculaire (2 charges, 160 → 100 s ; drone de 8 s qui révèle et neutralise les balises ennemies), Altération divinatoire (dès le niveau 9 ; 198 → 99 s, vision 500 puis 800 et autodestruction 3 s après avoir repéré un champion).
- Balises de contrôle (2 max).

## Autres systèmes

- **Dégâts** : armure/RM, pénétration plate et en %, boucliers, réduction de soins, vrais dégâts, critiques, vol de vie, omnivamp.
- **Contrôles** : étourdissement, immobilisation, silence, ralentissement, projection, avec ténacité.
- **Économie** : or passif, or des sbires, primes de série, assistances, plaques.
- **Runes** : les 5 voies complètes, keystones et runes mineures (Grimoire déchaîné via `/l grimoire`).
- **Objets** : catalogue complet avec passifs et actifs, élixirs dès le niveau 9 ; boutique à la fontaine, hotbar à deux pages.
- **Sorts d'invocateur** : Flash, Embrasement, Soin, Barrière, Fatigue, Téléportation, Châtiment, Purge, Fantôme.

## Inactivité (AFK)

Toute action compte : déplacement, caméra, clic, changement de slot, boutique. Un champion mort n'est jamais inactif.

- Après 2 min sans action (`afk.warn-seconds`), le joueur est averti. Après 3 min (`afk.flag-seconds`), il est **signalé absent** à son équipe.
- Tant qu'un allié est absent ou déconnecté, l'abandon (`/l ff`) est possible dès **5 min** au lieu de 15 (`afk.early-ff-minutes`), et les absents ne comptent pas dans les votes.
- En classé, un joueur signalé absent pendant la partie ne gagne pas d'Elo et en perd 15 (`afk.elo-penalty`). La partie est marquée AFK dans son historique.

## Fin de partie

Après le titre de victoire, chaque joueur voit un **récapitulatif** (menu) avec les 10 joueurs :
- KDA, CS par minute, or, dégâts infligés et subis, soins, balises ;
- objets, keystone et sorts d'invocateur ;
- le meilleur joueur (★) de l'équipe gagnante.

Pendant les 30 s avant le retour au lobby, chacun peut **honorer un allié** : un clic sur sa tête, ou `/l honor <pseudo>`. `/l recap` rouvre le menu. Les honneurs reçus s'ajoutent au profil et à l'historique.
