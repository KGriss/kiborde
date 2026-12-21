# Kiborde : contexte pour Claude

Clavier Android open-source, pensé d'abord pour le français, destiné à remplacer Microsoft SwiftKey
au quotidien. Priorité absolue : **l'autocorrection et la barre de suggestions en français**.
S'y ajoutent un traducteur, une banque de mèmes et un mini-navigateur.

- Dépôt GitHub **privé** : `KGriss/kiborde`, branche `main`. Dernière version : **v0.4.0** (21/12/2026).
- Ce fichier contient ce que le code ne dit pas : décisions, préférences, pièges, état des travaux.
  Pour le reste, voir « Où trouver quoi ». Mets-le à jour quand une décision ou l'état change.

## Règles de travail

- **Flux** : branche `feature/…`, `fix/…` ou `docs/…` → push → `gh pr create` → CI verte
  (`gh pr checks N --watch`) → `gh pr merge N --merge --delete-branch`. Pas de commit direct sur `main`.
- Commits et PR se terminent par la ligne d'attribution que la session fournit. **Aucun identifiant de
  modèle** ailleurs dans les commits, PR ou commentaires de code.
- **Secrets** : ne jamais afficher ni committer la clé ou le mot de passe de signature (`docs/RELEASING.md`).
- N'arrêter que les processus qu'on a lancés soi-même. Finir par `./gradlew --stop`.
- **Une fausse correction coûte plus cher qu'une correction manquée** : en cas de gain faible,
  choisir le réglage qui en fait le moins. Mesurer avant et après tout changement du moteur.
- Vérifier sur l'émulateur tout changement visible, et dire clairement ce qui n'a pas été testé.

## Construire et tester

```bash
export ANDROID_HOME=~/Android/Sdk   # et JAVA_HOME : un JDK 17 ou plus récent
./gradlew :engine:test :app:testDebugUnitTest :app:assembleDebug   # à faire avant chaque PR
./gradlew :app:lintDebug                                           # 0 erreur attendue
./gradlew :engine:benchmark -Pargs="--modes fr,conv --strength AGGRESSIVE --out /tmp/bench.md"
```

- Pile : AGP 9.1.1, Kotlin 2.3.20, Gradle 9.3.1, compileSdk 37, minSdk 26, Compose. ID d'application
  `dev.kiborde.keyboard` (`.debug` en debug), paquet de code `dev.kiborde`.
- `ANDROID_HOME` est indispensable dans un worktree : `local.properties` n'y est pas copié.
- La CI lance `:engine:test`, `assembleDebug` et `lintDebug`, **pas** `:app:testDebugUnitTest` (seule la
  release le fait) : le lancer soi-même.
- **Benchmark** : sans `--out`, il réécrit `engine/BENCHMARK.md` (la partie sous « maintained by hand »
  est conservée). Un essai partiel doit donc avoir un `--out`. Modes : `fr`, `conv`, `sigma`,
  `variants`, `grammar`, `touch`, `fren`, `user`. `--set clé=valeur` essaie un paramètre
  (`ParamOverrides`), `--typing off` ne mesure que les prédictions, `--limit` et `--variant-limit`
  raccourcissent. Options complètes en tête de `BenchmarkMain.kt`.
- Le benchmark cherche `build-data/` dans les dossiers parents : il marche aussi dans un worktree.

### Publier

Voir `docs/RELEASING.md`. Augmenter `versionCode` (actuel : 6) et `versionName`, fusionner, puis pousser
un tag `vX.Y.Z` : `release.yml` publie un APK universel, un par architecture et `SHA256SUMS.txt`. La
signature est stable, les mises à jour s'installent par-dessus. Recommander l'APK `arm64-v8a`.

### Émulateur (`tools/emulator/`)

```bash
tools/emulator/start.sh                 # AVD Pixel_4a sans fenêtre, s'il ne tourne pas déjà
tools/emulator/install.sh               # installe l'APK de debug x86_64 et sélectionne Kiborde
tools/emulator/open-sms.sh 5551300      # champ SMS vide (brouillon par numéro : en changer)
python3 tools/emulator/type.py "il fais beau, des chose." 3
tools/emulator/shot.sh essai            # capture de 432 px de large : x réel = x image × 2,5
tools/emulator/pref.sh long_press_delay_ms i 300
```

- Les vues Compose de l'IME sont **invisibles pour uiautomator** : toucher par coordonnées lues sur une
  capture. Écran 1080×2340 : chiffres y≈1540, `azerty` 1680, `qsdf` 1827, `wxcv` 1975, bas 2122
  (`123` 65, emoji 177, virgule 281, espace 593, point 860, entrée 990). Flèche de la barre d'outils :
  (55, 1404). Barre ouverte, champ vide, y≈1405 : emoji 60, presse-papiers 180, traducteur 300,
  mèmes 420, navigateur 540, édition 660, micro 780, une main 900, réglages 1020.
- `am start -S` sur l'application de debug tue l'IME et Android repasse à LatinIME : relancer
  `install.sh` et vérifier `default_input_method` avant de croire un essai.
- L'historique appris reste entre les essais et influence les suggestions.

## Où trouver quoi

| Sujet | Fichier |
|---|---|
| Vue d'ensemble | `docs/ARCHITECTURE.md`, `README.md` |
| Chiffres de qualité, journal des réglages, limites | `engine/BENCHMARK.md` (gestes : `engine/GESTURE.md`) |
| Réseau de neurones et grammaire : entraînement, export | `tools/lm/README.md` |
| Corpus et dictionnaires | `tools/corpus/README.md`, `tools/dictgen` |
| Contrat du moteur, façade | `engine/…/Api.kt`, `KibordeEngine.kt` |
| Paramètres réglables | `engine/…/correction/CorrectionParams.kt`, `ErrorModelParams.kt` |
| Logique de saisie | `app/…/ime/InputLogic.kt` (tests : `InputLogicTest.kt`) |
| Service, chargement du moteur | `app/…/ime/KibordeImeService.kt`, `EngineManager.kt` |
| Touches, appui long, dispositions | `app/…/keyboard/view/KeyboardView.kt`, `keyboard/layout/` |
| Barre de suggestions et d'outils | `app/…/suggestions/TopBar.kt` |
| Panneaux | `app/…/panel/PanelHost.kt`, `app/…/feature/*` |
| Champs internes des panneaux (curseur) | `app/…/panel/TextFieldEditor.kt`, `feature/net/CaretText.kt` |
| Saisie dans une page web (JavaScript) | `app/…/feature/browser/PageEditor.kt` |
| Sources de mèmes | `app/…/feature/memes/MemeApis.kt` (Imgflip, Memegen, Reddit, Lemmy) |
| Tous les réglages | `app/…/prefs/Prefs.kt` (sauvegarde : `settings/data/BackupManager.kt`) |

`README.md` (tableau de résultats, homophones « jamais imposés ») et `docs/ARCHITECTURE.md` (sans le
réseau, la relecture grammaticale ni les expressions apprises) datent d'avant la v0.2 : à rafraîchir.

## Comment marche la correction

1. **Canal bruité** : modèle de langue + modèle gaussien des contacts réels sur les touches, plus un
   décalage appris par touche (`spatial/TouchAdaptation.kt`), sur le mot entier.
2. **Modèle de langue** : trigrammes (`fr.kdict`, `en.kdict`) mélangés à un petit LSTM embarqué
   (`fr.knlm`, 32 000 mots, 8,3 Mo, environ 16 Mo de RAM), poids 0,75.
3. **Contexte** : `Tokenizer.previousTokens` rend jusqu'à 40 jetons à travers virgules et phrases, avec
   `<s>` et `<c>`. Le réseau en voit 33, grâce à deux pistes LSTM (`NeuralContext`) ; les trigrammes et
   la décision d'autocorrection restent sur le segment courant.
4. **Relecture (`Reviser.kt`)** : une fois le mot suivant tapé, ou à la ponctuation, le mot précédent est
   relu par un classifieur (`fr.kgrc`, 0,43 Mo) posé sur le LSTM gelé : homophones, accords, conjugaison.
   L'IME attend au plus 80 ms (`SEPARATOR_WAIT_MS`). Un retour arrière annule. Un mot choisi dans la
   barre n'est jamais relu ; un accent tapé exprès est seulement complété (« mangé » → « mangées »).
5. **Apprentissage local** : mots, paires et triplets, avec oubli progressif. Peut proposer une
   expression de 3 mots. Rien en incognito ni dans les mots de passe.
6. **Bilingue** : français + anglais actifs par défaut. `LanguageMixer` suit les mots validés, et
   `contextLanguageWeight` pèse chaque langue selon le mot précédent (sans lui, « Salut » → « the »).

**Zones de touches** : rectangles fixes (`KeyboardView.keyAt`). La technique d'Apple (zones agrandies
selon la lettre probable) n'existe **pas** ici ; c'est l'étape 1 ci-dessus qui rattrape les erreurs.

### À garder synchronisé

- Ensembles de confusions : `tools/lm/grammar.py` ↔ `Reviser.kt` (`ConfusionSetsSyncTest` le vérifie).
- Tokenizer : `engine/…/text/Tokenizer.kt` ↔ `tools/corpus/corpus/tokenizer.py`.
- Réentraîner `fr.knlm` impose de réentraîner `fr.kgrc`.
- Un nouveau réglage va dans `Prefs.kt`, un écran de `settings/screens/` et `BackupManager.kt`.
- Effacer les données apprises passe par `learnedDataVersion` : supprimer les fichiers ne suffit pas,
  le moteur les réécrirait.

### Résultats de la v0.4.0

Test de presse, force normale : 95,55 % de mots justes après autocorrection, 0,31 % de fausses
corrections, bon mot parmi les 3 prédictions 33,8 %. Conversation : 95,88 %, 0,42 %, 35,5 %.
Grammaire, fautes corrigées : jeu d'origine 72,3 %, accords 57,2 %, conjugaison 45,9 %. 0,19 % des mots
d'un texte correct sont changés, souvent à raison ; vraies erreurs relevées à la main : environ 0,05 %.

## État et suite

Fait (PR n° 1 à 28) : v0.1 clavier complet ; v0.1.1 clé de signature ; relecture du mot précédent ;
v0.2 réseau de neurones et classifieur grammatical ; v0.3 interface Material 3 et mèmes ; v0.3.1 retours
d'usage ; v0.4 contexte long, expressions apprises, bilingue, accords et conjugaison.
Depuis la v0.4.0, non publié : touches plus lisibles ; liste noire et raccourcis ; curseur dans les
panneaux ; saisie dans les pages web ; plus de sources de mèmes.
Aucun travail en cours ni PR ouverte.

**Pas décidé** : zones de touches dynamiques à la Apple, à ne pas commencer sans l'accord du mainteneur. Utile surtout là où l'autocorrection n'agit pas (noms propres, mots
inconnus, mots de passe).

**Écarté** : réseau plus gros ; décodage neuronal des gestes.

**Essayé sans gain** : réentraîner le LSTM en masquant les limites de messages (`--messages`, candidat
dans `build-data/lm/fr-msg`) ; poids d'historique plus forts ; groupes de terminaisons qui ne sonnent
pas pareil (eux/euse, al/aux, client/cliente). Détails dans `engine/BENCHMARK.md`.

**Limites connues**
- « les pommes que j'ai mangé » reste tel quel : « mangées » est hors des 32 000 mots du réseau. Accord
  avec « avoir » et complément placé avant : rarement assez sûr.
- Corrections qui changent le nombre de mots (« quelque soit » → « quel que soit ») non gérées.
- Fausse correction observée au benchmark : « est ouverte » → « et ouverte ».
- Une espace tapée à la main avant une virgule n'est pas retirée (« Salut , ») ; seule une espace
  automatique l'est.
- Navigateur intégré : la saisie n'atteint pas les champs d'un cadre (iframe) venant d'un autre site. Pas
  d'autocorrection dans les champs internes ni dans les pages.
- Pas de dictionnaire allemand pour QWERTZ.
- La recherche de mèmes passe par Lemmy (`rance@jlai.lu` avec la requête telle quelle, communautés
  anglophones avec sa traduction) et Reddit, qui répond 403 à certaines connexions.

**Jamais vérifié sur un vrai téléphone** : vitesse du réseau à deux pistes dans un long texte, relecture en fin
de phrase, silencieux sans vibration (pas testé sur l'émulateur non plus), recherche Reddit.

## Cette machine

- Debian, 15 Go de RAM : limiter les builds Gradle simultanés. GTX 1060 3 Go (CUDA utilisable).
- Entraînement : `tools/lm/.venv` (Python 3.12, torch 2.6 cu124), créé avec `uv` car le Python système
  n'a pas `ensurepip`. LSTM : environ 2 h 30 ; grammaire : environ 20 min.
- `build-data/` (6,4 Go, hors git) : corpus, sorties, jeux de test, modèles. Dans `lm/fr/` : `nlm.pt`
  (LSTM livré), `grammar.pt` (grammaire livrée), `grammar-pr26.pt` (la précédente). `lm/fr-msg`
  (750 Mo) est le candidat non livré.
- Clé de signature : `~/.android-keystores/` (hors dépôt), référencée par `local.properties`. La perdre
  empêcherait toute mise à jour.
- Agents en worktree : `.claude/worktrees/` ; supprimer le worktree avant sa branche.
- `gh pr edit` échoue (API Projects classic) : passer par
  `gh api -X PATCH repos/KGriss/kiborde/pulls/N -F body=@fichier`.
