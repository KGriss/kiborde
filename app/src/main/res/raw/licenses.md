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
- Sous-titres issus d'OpenSubtitles.org, qui appartiennent à leurs auteurs. Seules des statistiques sont conservées, pas les textes.

## Tatoeba
- Phrases d'exemple en français et en anglais, créées par la communauté Tatoeba.
- Licence Creative Commons BY 2.0 FR : https://creativecommons.org/licenses/by/2.0/fr/
- https://tatoeba.org/

## Leipzig Corpora Collection
- Corpus de textes (presse, web) de l'Université de Leipzig, utilisés pour les fréquences et les n-grammes.
- Licence Creative Commons BY : https://wortschatz.uni-leipzig.de/
- D. Goldhahn, T. Eckart, U. Quasthoff, Building Large Monolingual Dictionaries at the Leipzig Corpora Collection, LREC 2012.

## SCOWL
- Listes de mots utilisées pour valider l'orthographe anglaise.
- Copyright 2000-2018 by Kevin Atkinson. Permission to use, copy, modify, distribute and sell these word lists, the associated scripts, the output created from the scripts, and its documentation for any purpose is hereby granted without fee, provided that the above copyright notice appears in all copies and that both that copyright notice and this permission notice appear in supporting documentation. Kevin Atkinson makes no representations about the suitability of this array for any purpose. It is provided "as is" without express or implied warranty.
- Notices complètes : https://github.com/KGriss/kiborde/blob/main/licenses/SCOWL.txt

## Unicode CLDR
- Noms et mots-clés des emoji en français et en anglais, utilisés pour la recherche et les suggestions d'emoji.
- Données Unicode, licence Unicode License v3 : https://www.unicode.org/license.txt
- © Unicode, Inc.

## Noto Color Emoji
- Police de Google, pour les emoji que le téléphone n'a pas.
- Licence SIL Open Font License 1.1 : https://openfontlicense.org
- https://github.com/googlefonts/noto-emoji

# Bibliothèques logicielles

Kiborde utilise les bibliothèques libres suivantes, toutes sous licence Apache 2.0 (https://www.apache.org/licenses/LICENSE-2.0) :
- Kotlin et kotlinx.coroutines (JetBrains)
- Jetpack Compose, AndroidX (Google)
- OkHttp (Square)
- Coil (Coil Contributors)
- Icônes Material (Google)

OkHttp contient aussi la Public Suffix List de Mozilla (https://publicsuffix.org), sous licence MPL 2.0 : https://www.mozilla.org/MPL/2.0/

# Services en ligne

Les fonctions optionnelles du traducteur, de la banque de mèmes et du mini-navigateur contactent des services tiers uniquement quand vous les utilisez : MyMemory, LibreTranslate, Lingva, Imgflip, Memegen, Lemmy, Reddit, meme-api.com et le moteur de recherche que vous avez choisi. Leurs conditions d'utilisation et leurs politiques de confidentialité s'appliquent.

# Texte de la licence Unicode v3

UNICODE LICENSE V3

COPYRIGHT AND PERMISSION NOTICE

Copyright © 1991-2026 Unicode, Inc.

NOTICE TO USER: Carefully read the following legal agreement. BY DOWNLOADING, INSTALLING, COPYING OR OTHERWISE USING DATA FILES, AND/OR SOFTWARE, YOU UNEQUIVOCALLY ACCEPT, AND AGREE TO BE BOUND BY, ALL OF THE TERMS AND CONDITIONS OF THIS AGREEMENT. IF YOU DO NOT AGREE, DO NOT DOWNLOAD, INSTALL, COPY, DISTRIBUTE OR USE THE DATA FILES OR SOFTWARE.

Permission is hereby granted, free of charge, to any person obtaining a copy of data files and any associated documentation (the "Data Files") or software and any associated documentation (the "Software") to deal in the Data Files or Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, and/or sell copies of the Data Files or Software, and to permit persons to whom the Data Files or Software are furnished to do so, provided that either (a) this copyright and permission notice appear with all copies of the Data Files or Software, or (b) this copyright and permission notice appear in associated Documentation.

THE DATA FILES AND SOFTWARE ARE PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT OF THIRD PARTY RIGHTS.

IN NO EVENT SHALL THE COPYRIGHT HOLDER OR HOLDERS INCLUDED IN THIS NOTICE BE LIABLE FOR ANY CLAIM, OR ANY SPECIAL INDIRECT OR CONSEQUENTIAL DAMAGES, OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THE DATA FILES OR SOFTWARE.

Except as contained in this notice, the name of a copyright holder shall not be used in advertising or otherwise to promote the sale, use or other dealings in these Data Files or Software without prior written authorization of the copyright holder.
