<p align="center"><img src="docs/images/logo.png" width="160" alt="Logo de SkibiNote : un hippopotame sur un carnet, avec un stylo-plume"></p>

<h1 align="center">SkibiNote</h1>

<p align="center">Prise de notes manuscrites pour tablette Android, pensée pour le stylet.<br>Gratuite, sans compte et sans publicité.</p>

<p align="center"><a href="https://github.com/maximemchlt/SkibiNote/releases/latest"><b>Télécharger l'APK</b></a></p>

| Bibliothèque | Texte d'un PDF, copié ou surligné |
|---|---|
| ![Bibliothèque de carnets en thème sombre](docs/images/bibliotheque.png) | ![Sélection de texte dans un PDF, deux pages côte à côte](docs/images/pdf.png) |
| **Deux carnets à l'écran** | **Formes et styles de ligne** |
| ![Fenêtre flottante au-dessus d'un carnet](docs/images/fenetre-flottante.png) | ![Panneau des formes et des tirets réglables](docs/images/formes.png) |

## En bref

- Écriture au stylet : plume, stylo bille, crayon, surligneur, gomme, rejet de la paume.
- Formes reconnues à main levée, règle, équerre, rapporteur, axes avec courbes de fonctions.
- PDF : annoter, surligner le texte, fusionner, exporter.
- Calculs écrits à la main et équations LaTeX.
- Recherche dans l'écriture, les PDF et les photos, faite sur la tablette.
- Assistant IA facultatif, avec votre propre clé Gemini.

## Installer

Il faut une tablette ou un téléphone sous **Android 10 ou plus récent**. Un stylet est conseillé, le doigt fonctionne aussi.

1. Depuis l'appareil, ouvrir la [dernière version](https://github.com/maximemchlt/SkibiNote/releases/latest) et télécharger le fichier `.apk`.
2. L'ouvrir et autoriser l'installation depuis cette source si Android le demande.

Pour une mise à jour, installer le nouvel APK **par-dessus** l'ancien. Désinstaller efface les carnets : faire d'abord une sauvegarde depuis la bibliothèque.

## Vie privée

- Les carnets restent sur l'appareil. Pas de compte, pas de serveur SkibiNote.
- Si la sauvegarde Android est activée sur l'appareil, le système peut garder une copie des données de l'application dans votre compte Google.
- L'assistant n'envoie quelque chose à Google Gemini que si vous avez saisi votre clé et lancé une demande. La clé est chiffrée sur l'appareil et n'est pas comprise dans les sauvegardes.
- La lecture de l'écriture et des photos utilise Google ML Kit, sur l'appareil. Le modèle d'écriture se télécharge une fois, et ML Kit peut envoyer à Google des [mesures techniques d'utilisation](https://developers.google.com/ml-kit/android-data-disclosure).
- La sauvegarde vers Google Drive passe par le sélecteur de fichiers d'Android, vers le fichier que vous choisissez.

## Toutes les fonctions

- **Interface** : sombre par défaut, barre latérale dans la bibliothèque, onglets des carnets ouverts, barre d'outils en haut, pastilles flottantes et panneau du stylo (épaisseur, sensibilité à la pression, stabilisation). « Personnaliser » règle les boutons visibles, leur ordre, la position et la couleur de la barre ; l'ensemble s'enregistre sous un nom et se rappelle.
- **Barre simple** : une seule ligne, affichée par défaut ; la double barre se retrouve dans le menu ⋯ ou les réglages. Stylos préréglés, réglages qui s'ouvrent sous l'outil. Les fonctions sont les mêmes dans les deux modes.
- **Écran d'une note** : bouton à 9 points (tout afficher, outils seuls, plein écran), gestionnaire de pages, menu latéral (miniatures, plan, signets, annotations), curseur de pages, recherche dans la note.
- **Fenêtre flottante** : un deuxième carnet par-dessus le premier, dans lequel on peut écrire, copier et coller.
- **Affichage** : défilement vertical ou horizontal, deux pages côte à côte, document clair, sombre, gris ou sépia, annotations masquables.
- **Appui long** : sans bouger, au doigt ou au stylet, il ouvre un petit menu (coller à cet endroit, sélectionner, tout sélectionner, texte, photo). Sur le texte d'un PDF, il choisit le mot ; continuer le geste ou tirer les poignées étend le choix, à copier, souligner ou surligner. Les PDF numérisés, sans texte, n'ont que le menu.
- **Deux doigts** : un défilement ne zoome jamais ; un pincement franc zoome et déplace la page en même temps. Le zoom peut être bloqué.
- **Barre d'outils flottante** : déplaçable, horizontale ou verticale, à afficher depuis le menu ⋮, les réglages ou un bouton du stylet.
- **Boutons du stylet** : une action au choix pour chacun des deux boutons (gomme, outil précédent, surligneur, lasso, formes, couleur suivante, annuler, rétablir, barre flottante, lecture seule).
- **Lecture seule** : par carnet, gardée à la réouverture ; on défile et on zoome sans risque de modifier.
- **Calculs** : un calcul chiffré terminé par « = », écrit au stylet ou tapé, propose son résultat ; un appui l'ajoute. Le stylet demande le modèle d'écriture français (environ 20 Mo). Fractions, racines, exposants, sin, cos, tan et réciproques, dérivées et intégrales. Les angles sont en radians, sauf avec le signe °.
- **Équations LaTeX** : saisie avec aperçu, raccourcis, taille ; la formule reste modifiable. La conversion de l'écriture en LaTeX passe par Gemini, avec la clé personnelle.
- **Bibliothèque** : carnets, dossiers imbriqués, glisser-déposer, favoris, matières, couvertures dessinées, unies ou en image, duplication, tri par date ou titre, grille ou liste, onglets Tout, PDF et Carnets, sélection de plusieurs carnets. « Documents » montre les dossiers et les carnets non rangés ; « Tous les récents » montre tout.
- **Corbeille** : un carnet supprimé y reste jusqu'à sa restauration ou au vidage. Elle n'est pas comprise dans les sauvegardes.
- **Taille de l'interface** : de 80 à 140 %, dans les réglages. Les pages et l'écriture ne changent pas de taille.
- **Recherche** : titres, dossiers, texte tapé, écriture manuscrite, PDF et photos. Un résultat ouvre la bonne page. La lecture se fait sur la tablette (Google ML Kit) ; l'écriture demande un modèle français d'environ 20 Mo, téléchargé une fois.
- **Assistant IA (Gemini)** : questions sur une page, un carnet ou tous, avec renvoi aux pages ; résumés, fiches, QCM, exercices ; aide à l'écriture, traduction ; maths et courbes ; schémas ; insertion dans le carnet après confirmation. Il faut une clé d'API Gemini personnelle.
- **Pages** : défilement vertical continu, poignée de défilement à droite ou à gauche, ajout, ordre, suppression, miniatures, duplication, déplacement vers un autre carnet, sélection de plusieurs pages, rotation, signets, plan, corbeille des pages (non comprise dans les sauvegardes), ajout avant, après ou à la fin, sept papiers (vierge, ligné, quadrillé, pointillé, Cornell, musique, planning) et huit couleurs de papier.
- **Outils** : plume, stylo bille, crayon, surligneur à transparence réglable, gomme par trait ou partielle avec choix de ce qu'elle efface, ligne droite, couleurs personnalisées, styles de ligne (continu, tirets, pointillés, axe de symétrie en trait mixte, longueur des traits et espacement réglables) pour les stylos et les formes.
- **Formes** : outil dédié (forme libre, ligne, flèche, arc, rectangle, ellipse, triangle, losange, pentagone, axes x y, axes x y z), ou stylet maintenu immobile en fin de trait. Après reconnaissance, bouger le stylet ne déplace que le dernier point d'ancrage, et une ligne reste accrochée à son premier point ; les formes fermées peuvent avoir un fond ; la forme se modifie ensuite avec ses poignées, un triangle par ses trois sommets. Les noms des axes se cachent dans le réglage ƒ.
- **PDF** : import, lecture, écriture par-dessus, commentaires, fusion de plusieurs PDF ou carnets.
- **Export** : PDF (les pages d'origine gardent leur qualité et leur texte), PNG, JPEG, texte, partage et impression.
- **Format de page** : A4, A5, Lettre, carré, 16:9, portrait ou paysage, marge, espacement, image de fond, modèles personnels.
- **Sauvegarde** : un ou tous les carnets dans un fichier zip ; la restauration ajoute sans rien remplacer.
- **Google Drive** : le fichier `SkibiNote.zip` est choisi dans le sélecteur d'Android, puis renvoyé quand l'application passe en arrière-plan après une modification. C'est une sauvegarde, pas une synchronisation entre appareils.
- **Lasso** : déplacer, agrandir, tourner, recolorer, copier, coller, dupliquer, supprimer (traits, photos, textes). Une ligne se modifie par ses bouts, le reste par un cadre à 8 poignées et un bouton de rotation ; une barre flottante donne les actions.
- **Texte** : zones de texte avec police, taille, couleur et alignement.
- **Thème** : sombre par défaut, clair ou celui du système ; vert, mauve électrique ou couleur au choix ; l'icône prend le vert ou le mauve le plus proche.
- **Photos** : insertion depuis la galerie, puis mêmes actions que le lasso.
- **Navigation** : un doigt pour défiler, deux doigts pour zoomer et déplacer. En mode dessin, le zoom se cale quand la page remplit la largeur de l'écran, puis redevient libre si on continue le pincement.
- **Annuler / Rétablir** : 200 actions par note, boutons ou double tap à deux doigts. L'ajout, l'ordre et la suppression de pages ne sont pas annulables.
- **Sauvegarde automatique** à chaque modification, en local (Room, traits vectoriels).

## Compiler

Il faut un JDK 17 ou 21 et la plateforme Android **API 36**.

```bash
git clone https://github.com/maximemchlt/SkibiNote.git
cd SkibiNote
./gradlew testDebugUnitTest assembleRelease
```

L'APK se trouve dans `app/build/outputs/apk/release/`. Il est signé avec la clé de débogage de votre ordinateur : il ne peut donc pas s'installer par-dessus l'APK publié ici.

### Dépannage : « Incompatible Gradle JVM version » (JDK 25)

Gradle 8.11.1 supporte les JDK 8 à 23. Si Android Studio utilise un JDK plus récent (ex. 25), à la synchro :
cliquer **Apply compatible Gradle JDK configuration**, ou aller dans *File > Settings > Build, Execution, Deployment > Build Tools > Gradle > Gradle JDK* et choisir **jbr-21** (JDK embarqué d'Android Studio) ou un JDK 17, puis resynchroniser.

## Structure du code (`app/src/main/java/fr/plumier/notes`)

- `data/` : base Room et dépôt, seul point d'écriture.
- `model/` : pages, traits, photos, en unités « page » (800 × 1131).
- `editor/` : état de la note ouverte et historique.
- `canvas/` : caméra, rendu des pages, fonds PDF et image, gestes.
- `text/` : lecture du texte, de l'écriture et des documents, index de recherche.
- `ai/` : appels à Gemini, clé chiffrée, choix des pages, mise en page des résultats.
- `export/` : export PDF et images, partage, impression, sauvegarde.
- `geometry/` : lasso, gomme partielle, transformations, reconnaissance de formes (sans Android, testé).
- `library/`, `ui/` : bibliothèque et écrans Compose.

L'identifiant `fr.plumier.notes` vient du premier nom de l'application. Il ne change pas, pour que les mises à jour gardent les carnets.

## Contribuer

Les problèmes et les idées sont les bienvenus dans les [issues](https://github.com/maximemchlt/SkibiNote/issues). Pour un bug, indiquer le modèle de l'appareil, la version d'Android et celle de SkibiNote.

## Licences

Le code de SkibiNote est sous [licence MIT](LICENSE).

- Formules : [jlatexmath-android](https://github.com/noties/jlatexmath-android), GPL v2 ou plus avec exception de liaison.
- PDF : [PdfBox-Android](https://github.com/TomRoush/PdfBox-Android), Apache 2.0.
- Lecture de l'écriture et des images : Google ML Kit, sous les [conditions de Google](https://developers.google.com/ml-kit/terms).
- Polices : Bricolage Grotesque et Figtree, SIL Open Font License 1.1, textes dans `app/src/main/assets/licences`.
