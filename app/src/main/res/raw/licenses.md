# Kiborde

Le code source de Kiborde est distribué sous licence GPL 3 (GNU General Public License, version 3). Copyright © 2026 KGriss. Vous pouvez l'utiliser, le modifier et le redistribuer selon les termes de cette licence, sans aucune garantie : https://www.gnu.org/licenses/gpl-3.0.html

# Données linguistiques

Les dictionnaires et les modèles de prédiction embarqués dans l'application sont dérivés des sources ouvertes suivantes.

## Lexique 3.83
- Vocabulaire du français et fréquences d'usage.
- Boris New, Christophe Pallier et al., Université Paris Descartes / CNRS.
- Licence Creative Commons BY-SA 4.0 : https://creativecommons.org/licenses/by-sa/4.0/
- Les dictionnaires dérivés de cette source sont donc redistribués sous la même licence.

## OpenSubtitles / OPUS
- Corpus de sous-titres multilingues, utilisé pour compter les suites de mots (n-grammes).
- Pierre Lison et Jörg Tiedemann, OPUS : http://opus.nlpl.eu/
- Sous-titres issus d'OpenSubtitles.org. Seules des statistiques agrégées de mots sont conservées, aucun texte intégral.

## Tatoeba
- Phrases d'exemple en français et en anglais, créées par la communauté Tatoeba.
- Licence Creative Commons BY 2.0 FR : https://creativecommons.org/licenses/by/2.0/fr/
- https://tatoeba.org/

## Leipzig Corpora Collection
- Corpus de textes (presse, web) de l'Université de Leipzig, utilisés pour les fréquences et les n-grammes.
- Licence Creative Commons BY : https://wortschatz.uni-leipzig.de/
- D. Goldhahn, T. Eckart, U. Quasthoff, Building Large Monolingual Dictionaries at the Leipzig Corpora Collection, LREC 2012.

## Unicode CLDR
- Noms et mots-clés des emoji en français et en anglais, utilisés pour la recherche et les suggestions d'emoji.
- Données Unicode, licence Unicode License v3 : https://www.unicode.org/license.txt
- © Unicode, Inc.

# Bibliothèques logicielles

Kiborde utilise les bibliothèques libres suivantes, toutes sous licence Apache 2.0 (https://www.apache.org/licenses/LICENSE-2.0) :
- Kotlin et kotlinx.coroutines (JetBrains)
- Jetpack Compose, AndroidX (Google)
- OkHttp (Square)
- Coil (Coil Contributors)

# Services en ligne

Les fonctions optionnelles du traducteur, de la banque de mèmes et du mini-navigateur contactent des services tiers uniquement quand vous les utilisez : MyMemory, LibreTranslate, Lingva, Reddit et le moteur de recherche que vous avez choisi. Leurs conditions d'utilisation et leurs politiques de confidentialité s'appliquent.
