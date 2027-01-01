# Notices et licences des données

Copyright © 2026 KGriss. Le code de Kiborde est distribué sous licence [GPL 3](LICENSE) (`GPL-3.0-only`). Cette licence ne couvre pas les données
ci-dessous, qui gardent la leur.

| Fichiers | Contenu | Licence |
|---|---|---|
| `app/src/main/assets/dict/fr.kdict` | dictionnaire et n-grammes français | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| `app/src/main/assets/dict/fr.knlm`, `fr.kgrc` | réseau de neurones et classifieur grammatical, entraînés sur les mêmes sources | CC BY-SA 4.0 |
| `app/src/main/assets/dict/en.kdict` | dictionnaire et n-grammes anglais | CC BY-SA 4.0 |
| `app/src/main/assets/emoji/` | noms et mots-clés des emoji | [Unicode License v3](licenses/Unicode-3.0.txt) |

## Dictionnaires et modèles

Ils sont dérivés des sources suivantes (voir `tools/corpus/README.md` et `tools/lm/README.md` pour le détail) :

- **Lexique 3.83** — liste de formes orthographiques et fréquences, licence
  [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
  Boris New, Christophe Pallier, Marc Brysbaert, Ludovic Ferrand (2004). *Lexique 2: a new French lexical
  database*. Behavior Research Methods, Instruments, & Computers, 36(3), 516-524. https://www.lexique.org
  Boris New, Marc Brysbaert, Jean Veronis, Christophe Pallier (2007). *The use of film subtitles to estimate
  word frequencies*. Applied Psycholinguistics, 28(4), 661-677.
  Les dictionnaires dérivés de Lexique restent soumis aux conditions de partage à l'identique (CC BY-SA 4.0).
- **OpenSubtitles (OPUS)** — corpus monolingue OpenSubtitles 2018. OPUS le met à disposition sans licence
  explicite ; les sous-titres appartiennent à leurs auteurs. Kiborde n'en contient que des statistiques (fréquences
  de mots, suites de deux ou trois mots, poids des modèles), pas les textes. Pierre Lison, Jörg Tiedemann (2016). *OpenSubtitles2016: Extracting Large
  Parallel Corpora from Movie and TV Subtitles*. LREC 2016. https://opus.nlpl.eu / https://www.opensubtitles.org
- **Tatoeba** — phrases françaises et anglaises, licence
  [CC BY 2.0 FR](https://creativecommons.org/licenses/by/2.0/fr/) © contributeurs Tatoeba, https://tatoeba.org
- **Leipzig Corpora Collection** — corpus `fra_news_2023`, `fra_wikipedia_2021`, `fra_mixed_2009`, `eng_news_2023`,
  `eng_wikipedia_2016`, licence CC BY 4.0 (parties Wikipédia : CC BY-SA). D. Goldhahn, T. Eckart, U. Quasthoff
  (2012). *Building Large Monolingual Dictionaries at the Leipzig Corpora Collection: From 100 to 200 Languages*.
  LREC 2012. https://wortschatz.uni-leipzig.de
- **SCOWL** (Spell Checker Oriented Word Lists) 2020.12.07 — Kevin Atkinson, http://wordlist.aspell.net ,
  licence permissive de type MIT ; sert à valider l'orthographe anglaise. Notices complètes :
  [licenses/SCOWL.txt](licenses/SCOWL.txt).

## Emoji

`emoji.tsv` et `modifier_bases.txt` viennent d'`emoji-test.txt` (Unicode) et des annotations françaises et anglaises de CLDR,
complétés de mots-clés ajoutés à la main. Copyright © 1991-2026 Unicode, Inc., distribués selon la
[Unicode License v3](licenses/Unicode-3.0.txt).

Les emoji que le téléphone n'a pas sont dessinés avec la police [Noto Color Emoji](https://github.com/googlefonts/noto-emoji)
de Google, livrée par la bibliothèque AndroidX `emoji2-bundled`, sous licence [SIL Open Font License 1.1](licenses/OFL-1.1.txt).

## Icônes

Les icônes de l'interface, dont `ic_keyboard.xml`, sont des
[Material Icons](https://github.com/google/material-design-icons) de Google, sous licence [Apache 2.0](licenses/Apache-2.0.txt).

## Bibliothèques

Kotlin, kotlinx.coroutines, AndroidX (dont Jetpack Compose), OkHttp et Coil sont sous licence [Apache 2.0](licenses/Apache-2.0.txt). OkHttp
embarque la [Public Suffix List](https://publicsuffix.org) de Mozilla, sous licence
[MPL 2.0](https://www.mozilla.org/MPL/2.0/).
