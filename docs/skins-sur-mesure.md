# Skins sur mesure

[← Retour au README](../README.md)

Chaque variante de skin a ses propres sorts : matières, projectiles, modèles de blocs et animations. C'est seulement visuel : les dégâts, les portées et les délais ne changent pas.

Un fichier par champion : `src/main/resources/skins/art/<champion>.yml`. Les emplacements sont `p` (passif et attaques), `q`, `w`, `e` et `r`. Un skin sans dessin garde les couleurs de sa saison.

## Attaques de base
Chaque skin a aussi sa propre attaque de base, avec la ligne `attaque` : `{modele: crosse, style: balaye, eclat: palet}`.
- `modele` : l'objet du skin tenu ou lancé ; `eclat` : le petit objet qui saute sur le champion touché (trois sur un coup critique).
- `style`, en mêlée : `balaye` (un coup sur deux de l'autre côté), `abat`, `pique` ou `croise` (deux objets) ; à distance : `vole` ou `roule`.

## Passifs et attaques renforcées
- Une attaque renforcée (Q de Wukong, de Yorick…) garde le décor du sort qui l'a armée.
- Un sort passif joue ses décors `touche`, `coup` et `impact` sur la cible quand il se déclenche.
- Un sort qui rend invisible laisse son décor `lancer` au point de départ : il ne suit jamais le joueur caché.

## Rien ne cache un joueur
- Un gros décor posé sur un joueur reste en grand une demi-seconde, puis rapetisse à ses pieds.
- `voir: true` dans un sort met en verre teinté les grandes pièces de ses modèles remplacés (fumée, mur, tour, transformation).

## Format
```yaml
automne:                        # identifiant du skin
  idee: "Boulanger : fournée d'automne, tarte à la citrouille et pains chauds"
  base:                         # valeurs par défaut des 5 emplacements
    verre: [BROWN_STAINED_GLASS, ORANGE_STAINED_GLASS, WHITE_STAINED_GLASS]   # 3 verres teintés : sombre, moyen, clair
    blocs: [SPRUCE_PLANKS, PUMPKIN, HAY_BLOCK]                                # 3 blocs pleins : sombre, moyen, clair
    lumiere: SHROOMLIGHT        # remplace les blocs lumineux
    debris: [HAY_BLOCK, PUMPKIN]
    objets: [BREAD, PUMPKIN_PIE]   # objets affichés à la place des objets magiques
    arme: COPPER                # matière des armes : WOODEN STONE COPPER IRON GOLDEN DIAMOND NETHERITE
    son: "block.azalea_leaves.break 0.8"      # son Minecraft puis hauteur (0.5 à 2)
  attaque: {modele: croissant, style: abat, eclat: tarte}
  modeles:                      # MATIERE x y z largeur hauteur profondeur [inclinaison en degrés]
    croissant:
      - "ORANGE_TERRACOTTA 0 0.25 0 0.5 0.5 0.5"
      - "HAY_BLOCK 0.42 0.2 0.08 0.42 0.4 0.4"
      # …
  q:
    verre: [...]                # facultatif : toute clé de « base » peut être redéfinie pour un sort
    matieres: {PURPLE_TERRACOTTA: PUMPKIN}    # facultatif : remplacement exact d'une matière (bloc ou objet)
    projectile: {modele: croissant, taille: 1, roule: true}      # si le sort a un projectile
    remplace: {BONE_BLOCKx7-3f2a: croissant}  # modèle d'origine (clé : première matière, nombre de pièces, empreinte) remplacé par le tien
    effets:                     # animations ajoutées (0 à 3 par sort)
      - {quand: impact, anim: tombe, modele: tarte, n: 1, taille: 1.4}
      - {quand: zone, anim: couronne, modele: pain, n: 6, taille: 0.6, duree: 40}
```
Modèle : x = droite, y = haut, z = avant ; la valeur est le CENTRE de la pièce. Posé au sol : le bas vers y = 0. Taille normale : 0,6 à 1,6 bloc
(« taille » agrandit ensuite). 5 à 12 pièces, 16 au plus. L'inclinaison tourne la pièce autour de l'axe droite-gauche ; positif = l'avant descend.
Pièces : blocs entiers, verres, feuillages ou plantes (pas de dalle, escalier, lanterne, barrière…). Utilise de petites pièces de couleur franche
(béton, laine, terre cuite, cuivre…) : à 0,2 bloc, une texture chargée ne se voit pas, la couleur oui. Évite que deux pièces aient une face exactement au même endroit.
`remplace` : ton modèle est mis automatiquement à la même place, avec la même plus grande dimension que l'original. S'il remplace une arme longue
ou une aile, donne-lui la même orientation et des proportions proches (voir taille=LxHxP). Ne remplace pas ce qui sert à comprendre le jeu
si ton modèle est illisible. Un modèle d'origine de hauteur 0,0 ou 0,1 est un marquage au sol : on ne le remplace pas. Un modèle d'origine non remplacé est simplement recoloré avec ta palette.
Un mur garde la hauteur de l'original, et devient du verre teinté si l'original était transparent : un skin ne cache jamais un adversaire de plus.

Moments (`quand`), joués seulement si le sort les provoque, sauf `lancer` qui marche toujours :
- lancer : au lancement, sur le lanceur
- zone : quand une zone ou un cercle apparaît (rayon et durée connus)
- impact : explosion, onde de choc, piques, colonne
- touche : un champion ennemi est blessé par ce sort
- ruee : le lanceur fonce
- bouclier : un bouclier apparaît sur une unité
- coup : coup d'arme

Animations (`anim`) :
- tombe : tombe du ciel puis reste un peu ; jaillit : sort du sol ; eclate : gonfle et disparaît ; tourne : tourne sur place pendant la durée
- couronne : n copies sur le bord du cercle, tournées vers l'extérieur ; ronde : n copies tournent autour ; pluie : n copies tombent partout dans le rayon
- fonce : n copies partent du centre vers le bord ; envole : monte en tournant
- porte : au-dessus de la tête du lanceur ; dos : collé au lanceur et tourné comme lui (modèle dessiné autour d'un joueur de 1,8 bloc : ailes, sac, casque…)
- traine : n copies laissées derrière une ruée
`n` × pièces ≤ 72. `taille` 0,15 à 2,5. `duree` en ticks (20 = 1 s), facultative.


Une erreur dans un fichier (matière ou modèle inconnu) est écrite dans la console au premier port du skin, et le skin garde alors les couleurs de sa saison.
