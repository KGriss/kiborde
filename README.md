# Kiborde ⌨️🇫🇷

**Kiborde** est un clavier Android libre, pensé d'abord pour le français : une autocorrection précise, une barre
de suggestions qui comprend la phrase, et le confort d'un clavier moderne. La correction, les suggestions et
l'apprentissage se font **sur le téléphone** : ce que vous tapez n'est envoyé nulle part.

*Kiborde is a free and open-source Android keyboard built for French first. Autocorrection, next-word prediction
and learning all run on the device. The interface and most of the documentation are in French.*

<p align="center">
  <img src="docs/screenshots/clavier.png" width="32%" alt="Clavier AZERTY et barre de suggestions" />
  <img src="docs/screenshots/emoji.png" width="32%" alt="Emoji et recherche en français" />
  <img src="docs/screenshots/traduction.png" width="32%" alt="Traducteur au-dessus des touches" />
</p>

## Installation

1. Téléchargez l'APK de la dernière [version](../../releases/latest) : `arm64-v8a` pour presque tous les téléphones
   récents, `universal` en cas de doute.
2. Installez-le, puis ouvrez l'application **Kiborde**.
3. L'assistant vous guide pour activer le clavier, le choisir et l'essayer.

Il faut Android 8.0 ou plus récent. Android prévient, comme pour tout clavier, qu'il peut lire ce que vous tapez :
voyez [Confidentialité](#confidentialité).

## Fonctionnalités

### Autocorrection et suggestions
- **Fautes de frappe** : Kiborde compare l'endroit exact touché par le doigt aux mots probables à cet endroit de la
  phrase. Une touche voisine coûte peu, une lettre au hasard coûte cher.
- **Français** : accents (`tres` → `très`), élisions (`jai` → `j'ai`, `quon` → `qu'on`), traits d'union, `œ`,
  espace oubliée (`jesuis` → `je suis`).
- **Grammaire** : une fois le mot suivant tapé, le mot précédent est relu (homophones, accords, conjugaison), et
  n'est changé que si la phrase ne laisse guère de doute.
- **Fautes sans ambiguïté** : `tu a` → `tu as`, `vous avez finit` → `fini`, `ta vu` → `t'as vu`, `il c'est trompé` →
  `s'est trompé`.
- **Argot, abréviations et anglais respectés** : `mdr`, `tkt`, `wsh`, `chokbar`, `jsuis` ou un mot anglais au milieu
  d'une phrase restent tels quels.
- **Mot suivant** : un petit réseau de neurones embarqué lit la phrase en cours, à travers les virgules et les points.
- **Annulation** : un retour arrière juste après une correction rétablit votre mot, et Kiborde s'en souvient.
- **Apprentissage local** de vos mots et de vos tournures, dictionnaire personnel, liste noire, raccourcis.
- **Français et anglais** dans la même phrase, sans changer de clavier.
- Trois forces d'autocorrection, ou aucune. **Mode incognito** : rien n'est appris.

### Clavier
- AZERTY, QWERTY et BÉPO pour le français, QWERTY anglais, QWERTZ allemand (sans dictionnaire allemand).
- Appui long pour les accents et les symboles, glisser sur l'espace pour déplacer le curseur, depuis ⌫ pour effacer
  des mots, saisie en glissant sur les lettres.
- Espaces de la ponctuation française automatiques.
- Dispositions adaptées aux adresses, nombres, numéros de téléphone et mots de passe.
- Touches lisibles par un lecteur d'écran comme TalkBack.
- Thèmes clair, sombre, noir AMOLED, Material You, colorés et à fort contraste ; hauteur, mode une main, sons et
  vibrations réglables.

### Panneaux
- **Emoji** avec recherche en français, et kaomoji.
- **Presse-papiers** : historique, éléments épinglés, collage rapide.
- **Traducteur** : écrivez en français, insérez la traduction (MyMemory, puis Lingva en secours, ou votre serveur
  LibreTranslate).
- **Images** : recherche dans une grille intégrée au clavier (images, GIF, dessins), aperçu avant l'envoi, favoris et images à envoyer.
- **Mini-navigateur** : trouvez une page et insérez son lien sans quitter la conversation.
- **Édition** : flèches, sélection, copier, couper, coller. **Dictée** avec le service vocal du téléphone.

<p align="center">
  <img src="docs/screenshots/panneaux.png" width="48%" alt="Presse-papiers et panneau d'édition" />
  <img src="docs/screenshots/themes.png" width="48%" alt="Six des thèmes" />
</p>

## Résultats mesurés

Banc d'essai de la version 0.4 : 5 000 phrases que les modèles n'ont jamais vues, tapées avec l'imprécision de vrais
doigts ([détails et limites](engine/BENCHMARK.md)).

| Mesure | Résultat |
|---|---|
| Mots justes sans correction | 53,9 % |
| Mots justes après autocorrection | **95,6 %** |
| Mots bien tapés changés à tort | **0,31 %** |
| Mot voulu parmi les 3 suggestions, pour un mot mal tapé | 97,1 % |
| Mot suivant deviné parmi les 3 suggestions | 33,8 % |
| Temps d'une suggestion (95 % des cas, sur ordinateur) | 3 ms |

## Confidentialité

- Correction, suggestions et apprentissage restent sur le téléphone. Rien n'est appris dans les mots de passe ni en
  mode incognito.
- Pas de publicité, pas de compte, pas de statistiques d'usage.
- Internet ne sert qu'aux panneaux que vous ouvrez :
  - le **traducteur** envoie au service de traduction le texte à traduire ;
  - la **recherche d'images** interroge Bing, ou Openverse quand Bing ne répond pas, puis charge les images depuis leur site ;
  - le **navigateur** visite les pages que vous demandez.
- La **dictée** passe par le service vocal du téléphone, qui peut envoyer votre voix à son éditeur.

## Compiler

Il faut un JDK 17 ou plus récent et le SDK Android (plateforme 37), indiqué par `ANDROID_HOME` ou par la ligne
`sdk.dir=…` de `local.properties`. [Android Studio](https://developer.android.com/studio) installe les deux.

```bash
./gradlew :app:assembleDebug      # APK de debug, installable à côté de la version publiée
./gradlew :engine:test :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleRelease    # signé avec la clé de debug si aucune clé n'est configurée
```

Les dictionnaires et les modèles sont dans le dépôt. Pour les reconstruire : [corpus et dictionnaires](tools/corpus/README.md),
[réseau de neurones et grammaire](tools/lm/README.md), [emoji](tools/emoji/README.md).

## Organisation

- `engine/` : le moteur de texte, en Kotlin pur, testé et mesuré sur ordinateur.
- `app/` : le clavier (touches dessinées sur Canvas, panneaux en Jetpack Compose) et ses réglages.
- `tools/` : corpus, dictionnaires, modèles, emoji, essais sur émulateur.

Voir l'[architecture](docs/ARCHITECTURE.md) et la [publication d'une version](docs/RELEASING.md).

## Licences

Copyright © 2026 KGriss. Le code est sous licence [GPL 3](LICENSE) : chacun peut l'utiliser, le modifier et le
redistribuer, à condition de fournir le code source de sa version sous la même licence. Les dictionnaires, les modèles et les données d'emoji gardent leurs
propres licences : [NOTICE.md](NOTICE.md).
