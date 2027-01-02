# Kiborde : contexte pour Claude

Clavier Android open-source, pensé d'abord pour le français, destiné à remplacer Microsoft SwiftKey
au quotidien. Priorité absolue : **l'autocorrection et la barre de suggestions en français**.
S'y ajoutent un traducteur, une recherche d'images et un mini-navigateur.

- Dépôt GitHub : `KGriss/kiborde`, branche `main`. Dernière version : **v0.6.2** (02/01/2027).
- Ce fichier contient ce que le code ne dit pas : décisions, préférences, pièges, état des travaux.
  Pour le reste, voir « Où trouver quoi ». Mets-le à jour quand une décision ou l'état change.
- Notes propres à une personne ou à une machine : `CLAUDE.local.md`, ignoré par Git.

## Choix d'interface à ne pas défaire

- Disposition inspirée de SwiftKey, style Material 3 Expressive (sans reprendre la marque SwiftKey).
- Logo bleu, blanc, rouge doux : le K et l'ombre de la touche ont la même couleur (`#FF8A8A`). Un rouge vif a été
  refusé. Versions sauvegardées dans `docs/logo/`.
- Touches **sans contour** (`keyBorders` faux par défaut), rangée de chiffres affichée.
- Rangée du bas : `123`, emoji, virgule (appui long : dictée), espace, point, entrée. La barre d'outils
  s'ouvre avec une petite flèche, pas une icône à quatre carrés. `123` est étroit pour laisser la place à
  l'espace. Pas de touche `.com` dans les champs d'adresse. Emojis petits (`Adaptive(34.dp)`).
- `123` ne change **ni la hauteur du clavier ni la place de la rangée du bas** (`matchNumberRowHeight`).
- Menu d'appui long **centré sur le caractère de la touche** : relâcher sans bouger tape la lettre.
- Glisser vers la droite sur `.` tape `?`, même sans appui long. Dans le menu du point, `?` est la case
  **tout à droite** (`pinRight` dans `KeyboardOverlayView.showPopup`).
- Appui long réglable jusqu'à **0 ms** pour les touches à menu de caractères ; les touches d'action
  gardent au moins 300 ms (`ACTION_LONG_PRESS_MIN_MS`), sinon chaque virgule lancerait la dictée.
- **Liste noire** : un mot refusé n'est jamais proposé ; tapé quand même, il ne reçoit que ses accents
  (« ca » → « ça »), jamais un autre mot. Si « ça » est refusé, « ca » reste tel quel. **Raccourcis** de
  l'utilisateur : appliqués à l'espace (retour arrière annule) ; ceux d'origine sont seulement proposés.
- Espace automatique après la ponctuation (réglage, actif par défaut) : les signes s'enchaînent collés,
  une seule espace à la fin (`Quoi ?!? Comme ça`) ; `3,5` et `12:30` restent intacts. Jamais d'espace avant une
  virgule ou un point, même tapée à la main (sauf en début de ligne). En français, toujours une espace avant
  `?` et `!`, sauf après un autre `?` ou `!`.
- En français, `:` et `;` gardent l'espace ajoutée après un mot choisi dans la barre (`::` reste collé).
- Un emoji touché dans la barre **remplace** le mot qui l'a fait proposer. Les emojis se cherchent aussi en anglais.
- Emojis que le téléphone n'a pas : dessinés avec la police livrée (`EmojiText`), environ 10 Mo d'APK. Ne pas passer par
  `EmojiCompat` : essayé, il ne reconnaissait aucun emoji de cette police.
- Recherche d'images : **grille dessinée par le clavier**, jamais la page web d'un moteur (essayée en v0.6.0, refusée).
  Un appui ouvre l'aperçu, l'envoi se fait depuis l'aperçu. Une fois la recherche lancée, les touches laissent leur place
  aux résultats (`KeyboardPanel.hidesIdleKeys`) ; toucher le champ les ramène.
- Source : Bing (`/images/async`, pas une API officielle), Openverse en secours. **En HTTP/1.1 seulement** : en HTTP/2, Bing
  ignore la page, le filtre et souvent tout sauf le premier mot, sur Android (pas depuis un PC). L'application s'annonce sous
  son nom, pas comme un navigateur. Essayer toute source **depuis l'application**, pas seulement depuis le PC.
- GIF trouvés : pris dans la copie animée de Bing (`bmurl`), puis sur leur site. Les miniatures de Bing sont toujours fixes : la
  grille charge donc les GIF entiers (1 à 5 Mo pièce), sauf en données mobiles (réglage `gifsOnMobileData`, désactivé par défaut). **Jamais d'image fixe envoyée à la place d'un
  GIF sans le dire** : si le site le refuse, le bouton devient « Envoyer l'image fixe ».
- Téléphone en silencieux : ni son **ni vibration** des touches. Le mode vibreur garde les vibrations.
- Barre d'Android sous le clavier (flèche et globe, navigation par gestes) : **masquée par défaut**, réglage
  « Masquer la barre sous le clavier » (`hideSystemBar`). Visible seulement à partir d'Android 15 : les versions 13 et
  14 dessinent la barre mais ignorent la demande. Le choix du clavier reste sur l'appui long sur espace.
- Traducteur : « Insérer » et « Remplacer » referment le panneau. Le navigateur s'affiche
  **au-dessus** des touches (`KeyboardPanel.aboveKeys`), sans remplacer le clavier.
- Réglages : l'effet d'un interrupteur doit être visible immédiatement. Sur un téléphone EMUI, l'écouteur de
  SharedPreferences ne suffisait pas : les setters de `Prefs` appellent `notifyChanged()` directement.

## Règles de travail

- **Flux** : branche `feature/…`, `fix/…` ou `docs/…` → push → `gh pr create` → CI verte
  (`gh pr checks N --watch`) → `gh pr merge N --merge --delete-branch`. Pas de commit direct sur `main`.
- Commits et PR se terminent par la ligne d'attribution que la session fournit. **Aucun identifiant de
  modèle** ailleurs dans les commits, PR ou commentaires de code.
- **Secrets** : ne jamais afficher ni committer la clé ou le mot de passe de signature (`docs/RELEASING.md`).
- N'arrêter que les processus qu'on a lancés soi-même. Finir par `./gradlew --stop`.
- **Un correctif = un commit**, annulable seul avec `git revert` : pas de lignes voisines entre deux correctifs, une
  règle de français = un fichier `correction/*Rule.kt`.
- **Une fausse correction coûte plus cher qu'une correction manquée** : en cas de gain faible,
  choisir le réglage qui en fait le moins. Mesurer avant et après tout changement du moteur.
- Vérifier sur l'émulateur tout changement visible, et dire clairement ce qui n'a pas été testé.
- **Cible** : un téléphone de milieu de gamme de 2018 (Kirin 710, 4 Go de RAM, Android 10). Tout modèle embarqué
  doit rester léger.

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
- La CI lance les tests du moteur, de l'application et des outils de corpus, `assembleDebug` et `lintDebug`.
- **Benchmark** : sans `--out`, il réécrit `engine/BENCHMARK.md` (la partie sous « maintained by hand »
  est conservée). Un essai partiel doit donc avoir un `--out`. Modes : `fr`, `conv`, `sigma`,
  `variants`, `grammar`, `touch`, `fren`, `user`. `--set clé=valeur` essaie un paramètre
  (`ParamOverrides`), `--typing off` ne mesure que les prédictions, `--limit` et `--variant-limit`
  raccourcissent. Options complètes en tête de `BenchmarkMain.kt`.
- Le benchmark cherche `build-data/` dans les dossiers parents : il marche aussi dans un worktree.

### Publier

Voir `docs/RELEASING.md`. Augmenter `versionCode` (actuel : 15) et `versionName`, fusionner, puis pousser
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
  images 420, navigateur 540, édition 660, micro 780, une main 900, réglages 1020.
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
| Recherche d'images | `app/…/feature/images/` (sources et lecture des réponses : `ImageSearch.kt`) |
| Emojis : données, police | `tools/emoji/README.md`, `app/…/feature/emoji/EmojiFont.kt` |
| Tous les réglages | `app/…/prefs/Prefs.kt` (sauvegarde : `settings/data/BackupManager.kt`) |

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
   Avant lui, **les règles sûres (`FrenchRules`)** : « tu a », « vous avez finit », « ta vu ». Toute nouvelle règle passe
   par `RuleAudit` (textes corrects) : si elle en change un seul de travers, elle n'est pas pour ici.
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

Fait (PR n° 1 à 35) : v0.1 clavier complet ; v0.1.1 clé de signature ; relecture du mot précédent ;
v0.2 réseau de neurones et classifieur grammatical ; v0.3 interface Material 3 et mèmes ; v0.3.1 retours
d'usage ; v0.4 contexte long, expressions apprises, bilingue, accords et conjugaison.
v0.4.1 : touches plus lisibles ; liste noire et raccourcis ; curseur dans les
panneaux ; saisie dans les pages web ; plus de sources de mèmes.
v0.4.2 : espaces autour de `, . ? !` ; hauteur du clavier constante avec `123`.
v0.5.0 : révision complète (saisie, moteur, panneaux, réglages, accessibilité), un commit par correction ; règles sûres
du français (`FrenchRules`) ; licence GPL 3. Première version publiée dans ce dépôt.
v0.5.1 : logo bleu, blanc, rouge.
v0.5.2 : rangée du bas au-dessus de la barre qu'Android dessine sur le clavier (Xiaomi 14T).
v0.5.3 : réglage pour masquer cette barre, actif par défaut (Android 15 et plus).
v0.6.0 : recherche d'images à la place de la banque de mèmes (favoris et images importées conservés) ; emojis en anglais,
police d'emojis récents, emoji qui remplace son mot ; espace gardée avant `:` et `;`.
v0.6.1 : résultats de la recherche d'images dans une grille du clavier, avec aperçu (essayée sur un vrai téléphone) ; Bing en HTTP/1.1.
v0.6.2 : GIF animés dans la grille et envoyés animés ; réglage pour les animer aussi en données mobiles.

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
- Navigateur intégré : la saisie n'atteint pas les champs d'un cadre (iframe) venant d'un autre site. Pas
  d'autocorrection dans les champs internes ni dans les pages.
- Mini-navigateur : les listes déroulantes et les choix de date d'une page ne s'ouvrent pas.
- Anglais court au milieu du français : « so tired » → « si », « too much » → « toi ».
- Le dernier mot d'un message envoyé sans espace ni ponctuation n'est pas corrigé (voulu).
- Pas de dictionnaire allemand pour QWERTZ.
- Les 9 emojis d'Unicode 18 (2026) manquent à la police livrée : cachés si le téléphone ne les a pas.
- Recherche d'images : si Bing change ses pages, `Bing.parse` ne trouve rien et la recherche passe à Openverse (peu de
  résultats).

**Jamais vérifié sur un vrai téléphone** : vitesse du réseau à deux pistes dans un long texte, relecture en fin
de phrase, silencieux sans vibration (pas testé sur l'émulateur non plus), emojis récents sous Android 10, envoi d'une image trouvée, marge du bas sous
HyperOS (Xiaomi) en navigation par gestes : la barre « fermer / changer de clavier » qu'Android dessine sur le
clavier est une `captionBar`, à compter en plus de `navigationBars` (vérifié sur l'émulateur, app plein écran). Son
masquage (`hideSystemBar`) non plus.
