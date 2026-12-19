# Kiborde ⌨️🇫🇷

**Kiborde** est un clavier Android open-source pensé d'abord pour le français. Il offre une
autocorrection précise, une barre de suggestions intelligente, la prédiction du mot suivant et
la saisie gestuelle, avec tout le confort d'un clavier moderne. La correction et l'apprentissage
se font **entièrement sur le téléphone** : vos frappes ne quittent jamais l'appareil.

<p align="center">
  <img src="docs/screenshots/clavier.png" width="45%" alt="Clavier AZERTY avec barre d'outils" />
  <img src="docs/screenshots/emoji.png" width="45%" alt="Panneau emoji et recherche en français" />
</p>

## Installation

1. Téléchargez l'APK de la dernière [release](../../releases), ou compilez-le (voir plus bas).
2. Installez-le, puis ouvrez l'application **Kiborde**.
3. L'assistant vous guide pour activer Kiborde, le choisir comme clavier et l'essayer.

Android 8.0 (API 26) ou plus récent.

## Fonctionnalités

### Autocorrection et suggestions, la priorité
- **Moteur maison de correction par canal bruité** : un modèle de langue (trigrammes avec
  repli, issus de corpus français) combiné à un modèle des contacts réels sur les touches. Une
  frappe décalée vers une touche voisine coûte peu ; une lettre au hasard coûte cher.
- **Le français d'abord** : accents rétablis (`tres` → `très`, `ca` → `ça`), élisions
  (`jai` → `j'ai`, `quon` → `qu'on`, `jusqua` → `jusqu'à`), mots composés, `œ`, espace manquante
  (`jesuis` → `je suis`), apostrophe typographique ou droite au choix.
- **Autocorrection prudente** : un mot correct n'est remplacé que par sa forme accentuée quand le
  contexte est net. Les homophones (`et`/`est`, `son`/`sont`, `a`/`à`…) sont proposés mais jamais
  imposés. Noms propres, codes, e-mails, liens et mots étirés (`ouiii`) sont protégés.
- **Barre de suggestions** à trois emplacements : le mot tapé, la correction mise en avant et
  les complétions, avec emoji suggérés (`pizza` → 🍕). Appui long sur une suggestion pour
  l'oublier.
- **Annulation instantanée** : un retour arrière juste après une correction rétablit votre mot
  et le moteur retient ce refus.
- **Prédiction du mot suivant** après chaque espace, majuscules automatiques en début de phrase,
  double espace → point.
- **Apprentissage local** de votre vocabulaire et de vos tournures, dictionnaire personnel, liste
  noire, raccourcis personnalisés et abréviations SMS courantes (`pk`, `stp`, `tkt`, `jsp`…).
- **Frappe bilingue** français + anglais (ou d'autres combinaisons) sans changer de clavier.
- Typographie française en option : espace insécable avant `; : ! ?` et dans les guillemets.
- **Mode incognito** : aucun apprentissage tant qu'il est actif.

### Clavier
- Dispositions AZERTY, QWERTY, BÉPO pour le français, QWERTY anglais, QWERTZ allemand (sans
  dictionnaire allemand pour l'instant). Rangée de chiffres optionnelle.
- **Saisie gestuelle** : glissez sur les lettres, l'espace est ajoutée automatiquement.
- Appui long pour les accents et symboles (`e` → é è ê ë…), glisser sur la barre d'espace pour
  déplacer le curseur, glisser depuis ⌫ pour effacer des mots.
- Claviers adaptés au champ : e-mail, URL, nombres, téléphone, mot de passe (sans apprentissage
  ni historique du presse-papiers).

### Panneaux intégrés
- **Emoji** : catégories, récents, couleurs de peau, recherche en français (`pouce` → 👍) ; kaomoji.
- **Presse-papiers** : historique, épinglage, collage rapide du dernier élément copié.
- **Traducteur** : traduit votre texte avant de l'envoyer (Lingva avec repli MyMemory, ou votre
  propre serveur LibreTranslate).
- **Mèmes** : modèles classiques et mèmes français et internationaux, partagés en image.
- **Mini-navigateur** : cherchez puis insérez un lien, un titre ou une sélection sans quitter
  la conversation.
- **Édition** : flèches, sélection, tout sélectionner, couper / copier / coller, début / fin.
- **Dictée vocale** via la reconnaissance vocale d'Android.

### Personnalisation
- Thèmes clair, sombre, noir AMOLED, Material You, quatre thèmes colorés et un thème à fort
  contraste.
- Hauteur du clavier, mode une main, son et vibration, bordures des touches, popups.
- Sauvegarde et restauration des réglages, du dictionnaire personnel et de l'historique.

## Résultats mesurés

Banc d'essai sur 5 000 phrases françaises tenues à l'écart de l'entraînement, tapées avec un
bruit de contact réaliste sur AZERTY ([détails](engine/BENCHMARK.md)) :

| Mesure | Résultat |
|---|---|
| Mots justes après autocorrection | **94,5 %** (53,9 % tels que tapés) |
| Mots bien tapés modifiés à tort | **0,21 %** |
| Bon mot dans les 3 suggestions pour un mot mal tapé | 96,8 % |
| Saisie gestuelle, top 1 / top 3 avec contexte ([détails](engine/GESTURE.md)) | 92,2 % / 97,2 % |
| Latence d'une suggestion (p95, ordinateur) | 2 ms |

## Confidentialité

- Correction, prédiction et apprentissage sont 100 % locaux. Rien de ce que vous tapez n'est
  envoyé sur Internet.
- Seuls le traducteur, les mèmes et le navigateur utilisent le réseau, et uniquement quand vous
  les ouvrez. Le traducteur n'envoie que le texte que vous lui donnez à traduire.
- Pas de publicité, pas de traceur, pas de statistiques d'usage.

## Captures

| Panneaux (presse-papiers, traduction, mèmes, navigateur, édition) | Thèmes |
|---|---|
| ![Panneaux](docs/screenshots/panneaux.png) | ![Thèmes](docs/screenshots/themes.png) |

## Compiler

Prérequis : JDK 17+ et le SDK Android (compileSdk 37).

```bash
./gradlew assembleDebug          # APK de debug (paquet dev.kiborde.keyboard.debug)
./gradlew assembleRelease        # APK optimisé (R8)
./gradlew :engine:test           # tests du moteur, dont 200 cas français obligatoires
./gradlew :app:testDebugUnitTest # tests de l'application (logique de saisie, panneaux…)
```

Les dictionnaires (`app/src/main/assets/dict/*.kdict`) sont fournis. Pour les régénérer depuis
les corpus, voir `tools/corpus` et `tools/dictgen`.

## Architecture

- `engine/` : moteur de texte en Kotlin pur (sans Android), testable sur ordinateur.
  Dictionnaire binaire compact, correction, prédiction, gestes, apprentissage.
- `app/` : service de saisie (IME), clavier dessiné sur Canvas, barre et panneaux en Jetpack
  Compose, réglages.
- `tools/` : génération des corpus, des dictionnaires et des données emoji.

Détails dans [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Licences

Copyright © 2026 KGriss. Code sous licence [GPL 3](LICENSE). Les données de dictionnaires et d'emoji ont leurs
propres licences, détaillées dans [NOTICE.md](NOTICE.md).
