# Kiborde ⌨️🇫🇷

**Kiborde** est un clavier Android open-source pensé pour le français : autocorrection
précise, suggestions intelligentes, prédiction du mot suivant, saisie gestuelle — et tout le
confort d'un clavier moderne, sans envoyer vos frappes à qui que ce soit.

> 🚧 Projet en cours de développement actif.

<p align="center">
  <img src="docs/screenshots/clavier.png" width="45%" alt="Clavier AZERTY avec barre d'outils" />
  <img src="docs/screenshots/emoji.png" width="45%" alt="Panneau emoji et recherche en français" />
</p>

## Fonctionnalités

- Autocorrection et suggestions optimisées pour le français (accents, élisions, homophones)
- Prédiction du mot suivant, apprentissage local de votre vocabulaire
- Saisie gestuelle (glisser sur les lettres)
- AZERTY, QWERTY, BÉPO, QWERTZ ; frappe bilingue français / anglais
- Emoji avec recherche en français, kaomoji
- Presse-papiers avec historique et épinglage
- Dictée vocale, panneau d'édition (curseur, sélection, copier / coller)
- Traducteur, banque de mèmes, mini-navigateur
- Thèmes clair / sombre / noir AMOLED / Material You, mode une main, hauteur réglable

## Captures

| Panneaux (presse-papiers, traduction, mèmes, navigateur, édition) | Thèmes |
|---|---|
| ![Panneaux](docs/screenshots/panneaux.png) | ![Thèmes](docs/screenshots/themes.png) |

## Compiler

Prérequis : JDK 17+ et le SDK Android (compileSdk 37).

```bash
./gradlew assembleDebug          # APK de debug
./gradlew :engine:test           # tests du moteur (correction, prédiction)
```

L'APK se trouve dans `app/build/outputs/apk/debug/`. Après installation, ouvrez l'application
Kiborde et suivez l'assistant pour activer le clavier.

## Architecture

Voir [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Licences

Copyright © 2026 KGriss. Code sous licence [GPL 3](LICENSE). Les données de dictionnaires ont leurs propres
licences, détaillées dans [NOTICE.md](NOTICE.md).
