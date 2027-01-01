# Architecture de Kiborde

## Objectifs

Kiborde est un clavier Android open-source pensé d'abord pour le **français**, destiné à
remplacer un clavier comme SwiftKey ou Gboard au quotidien :

1. **Taper vite et juste** : autocorrection et barre de suggestions de grande qualité en
   français (accents, élisions `j'ai`/`c'est`, homophones `a`/`à`, `ou`/`où`…), prédiction du
   mot suivant, saisie gestuelle (glisser), apprentissage local.
2. **Complet** : AZERTY / QWERTY / BÉPO / QWERTZ, symboles, pavé numérique, appui long pour les
   accents, emoji avec recherche en français, presse-papiers, dictée vocale, édition de texte,
   thèmes, mode une main, etc.
3. **Bonus** : traducteur, recherche d'images, mini-navigateur, kaomoji.
4. **Respect de la vie privée** : tout le traitement du texte est local. Le réseau n'est utilisé
   que sur action explicite (traducteur, recherche d'images, navigateur). Aucun apprentissage dans les champs
   mot de passe ou en mode incognito.

## Modules Gradle

```
:engine          Bibliothèque Kotlin/JVM pure : dictionnaires, correction, prédiction, gestes.
:app             Application Android : service IME, vue clavier, panneaux, réglages.
:tools:dictgen   CLI JVM : construit les dictionnaires binaires (.kdict) à partir des TSV.
tools/corpus/    Scripts Python : téléchargement des corpus et comptage des n-grammes.
tools/lm/        Scripts Python (PyTorch) : réseau de neurones et classifieur grammatical.
tools/emoji/     Script Python : noms et mots-clés des emoji.
tools/emulator/  Scripts d'essai du clavier sur un émulateur.
```

Le moteur est volontairement **indépendant d'Android** : toute la chaîne
correction / prédiction est testée et mesurée sur la JVM (`./gradlew :engine:test`), avec un
banc d'essai de qualité (taux de correction sur des phrases françaises bruitées).

## Moteur (`:engine`)

Contrat public : `dev.kiborde.engine.SuggestionEngine` (voir `Api.kt`).

- **Dictionnaire binaire `.kdict`** : vocabulaire + fréquences (unigrammes), trie compact
  stocké dans des tableaux primitifs, bigrammes et trigrammes élagués, entrées de contraction
  (`j'ai`, `c'est`, `aujourd'hui`…). Écrit par `:tools:dictgen`, lu par l'app depuis les assets.
- **Modèle de canal bruité** : score(candidat) = log P(candidat | contexte) (modèle de langue
  n-grammes avec repli) + log P(frappe | candidat) (modèle spatial gaussien sur les points de
  contact réels + coûts d'édition pondérés : accents quasi gratuits, apostrophe/trait d'union
  bon marché, transpositions, touches voisines).
- **Recherche** : parcours du trie avec ligne de Levenshtein pondérée et élagage, pour les
  corrections et les complétions de préfixe.
- **Réseau de neurones** (`neural/`) : un petit LSTM embarqué (`fr.knlm`, 32 000 mots, 8,3 Mo) est mélangé aux
  n-grammes. Il lit jusqu'à 33 jetons, à travers virgules et phrases (`NeuralContext`), et sert aux corrections
  comme au mot suivant.
- **Décision d'autocorrection** : seuil de confiance entre le mot tapé et le meilleur candidat,
  dépendant du réglage (douce / normale / agressive) ; jamais deux fois une correction annulée.
- **Règles de français** (`FrenchRules`) : les fautes que les mots voisins rendent certaines (« tu a », « vous avez
  finit », « ta vu »), sans calcul de probabilité. Une règle = un fichier `correction/*Rule.kt`, vérifié par
  `RuleAudit` sur des textes corrects : elle ne doit (presque) jamais les changer.
- **Argot et abréviations** (`shortcuts/SpokenFrench`, `correction/ShortenedJe`) : connus, donc jamais corrigés.
- **Relecture du mot précédent** (`Reviser`) : une fois le mot suivant tapé, ou à la ponctuation, un classifieur
  (`fr.kgrc`) posé sur le LSTM vérifie les homophones, les accords et la conjugaison. Un retour arrière annule.
- **Bilingue** (`LanguageMixer`) : chaque langue pèse selon les derniers mots validés et le mot précédent.
- **Apprentissage** : mots, paires et triplets de l'utilisateur, avec oubli progressif ; liste noire,
  dictionnaire personnel ; décalage habituel du doigt sur chaque touche (`TouchAdaptation`).
- **Gestes** : décodage de tracé par comparaison de formes (rééchantillonnage, distance de
  position et de forme) combiné au modèle de langue.
- **Emoji et raccourcis** : suggestions d'emoji à partir de mots-clés français (CLDR) et
  expansion d'abréviations (`stp` → `s'il te plaît`).

## Application (`:app`)

```
dev.kiborde
├── ime/          KibordeImeService, chargement du moteur et appels asynchrones (EngineManager),
│                 gestion de l'InputConnection, mot en composition,
│                 autocorrection à la frappe d'un séparateur, annulation par retour arrière,
│                 ponctuation intelligente, majuscules automatiques, double espace…
├── keyboard/     Modèle des dispositions (AZERTY…), KeyboardView dessinée sur Canvas,
│                 appui long / popups, aperçu de touche, glissés (espace, retour arrière, gestes).
├── suggestions/  Barre de suggestions et barre d'outils (Compose).
├── panel/        Contrat des panneaux (PanelHost, KeyboardPanel, InternalEditor) et registre.
├── feature/      Un package par panneau : emoji, clipboard, translate, images, browser,
│                 textedit, kaomoji. Chaque panneau n'utilise que PanelHost.
├── prefs/        Prefs : toutes les clés de réglages au même endroit.
├── theme/        KeyboardTheme : couleurs partagées par la vue Canvas et les panneaux Compose.
└── settings/     Application de réglages (Compose) + assistant de première configuration.
```

### Choix techniques

- **Kotlin**, AGP 9, minSdk 26, compileSdk 37.
- **Touches dessinées sur Canvas** (`KeyboardView`) : latence minimale, contrôle total des
  gestes et du rendu. **Jetpack Compose** pour tout le reste (barre de suggestions, panneaux,
  réglages), hébergé dans la fenêtre de l'IME (LifecycleOwner / SavedStateRegistryOwner fournis
  par le service).
- Le moteur tourne sur un **thread dédié**. L'interface ne l'attend qu'à l'espace ou à la ponctuation, 80 ms au
  plus : au-delà, le mot reste tel que tapé.
- **SharedPreferences** (lecture synchrone bon marché à chaque frappe).
- Réseau : OkHttp ; images : Coil ; contenu riche envoyé via `InputConnectionCompat.commitContent`
  et un `FileProvider`.

### Panneaux et champs internes

Un clavier ne peut pas taper dans sa propre fenêtre via l'IME système. Les panneaux qui ont
besoin d'un champ texte (recherche d'emoji, traducteur, recherche d'images, barre d'adresse)
activent un `InternalEditor` : l'IME affiche alors le panneau en mode compact au-dessus des
touches et redirige les frappes vers ce champ interne.

## Données des dictionnaires

Voir `tools/corpus/README.md` : sources, licences et procédure de reconstruction. Les
dictionnaires binaires générés sont versionnés dans `app/src/main/assets/dict/`.
