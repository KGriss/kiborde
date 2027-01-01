# Génération des données emoji

`generate_emoji.py` (Python 3, bibliothèque standard uniquement) produit
`app/src/main/assets/emoji/emoji.tsv`, versionné dans le dépôt.

```
python3 tools/emoji/generate_emoji.py            # utilise tools/emoji/.cache s'il existe
python3 tools/emoji/generate_emoji.py --refresh  # re-télécharge les sources
```

## Format (contrat, lu par le panneau emoji ET par le moteur de suggestions)

Une ligne par emoji « fully-qualified » (ordre CLDR de `emoji-test.txt`), champs séparés par une tabulation :

| # | champ | exemple |
|---|-------|---------|
| 1 | emoji | `👍` |
| 2 | groupe : `smileys people animals food travel activities objects symbols flags` | `people` |
| 3 | `skinToneSupport` : `1` si une variante avec teinte de peau existe | `1` |
| 4 | nom français (CLDR `tts`) | `pouce vers le haut` |
| 5 | mots-clés français séparés par `|`, en minuscules, apostrophe droite, avec variantes sans accent | `ok|d'accord|top|bravo|...` |
| 6 | nom anglais (CLDR `tts`), puis mots-clés anglais séparés par `|` ; servent quand le français ne donne rien de mieux | `thumbs up|+1|good|...` |

`modifier_bases.txt` liste (un point de code hexadécimal par ligne) les emoji de base qui reçoivent une teinte ;
il sert à construire les variantes de teinte à l'exécution, indépendamment de la version d'ICU de l'appareil.

Les variantes avec teinte de peau et les composants (`component`) ne sont pas écrits : les teintes sont
construites à l'exécution (`SkinTone.kt`).

## Sources et licences

- **Unicode `emoji-test.txt`** (https://unicode.org/Public/emoji/latest/emoji-test.txt) : liste, groupes, ordre.
- **CLDR `annotations/fr.xml` et `annotationsDerived/fr.xml`**
  (https://github.com/unicode-org/cldr, `common/annotations*/fr.xml`) : noms et mots-clés en français ;
  mêmes fichiers `en.xml` pour l'anglais.
- Les deux jeux de données sont publiés sous **Unicode License V3** (SPDX `Unicode-3.0`,
  https://www.unicode.org/license.txt) : redistribution autorisée avec conservation de la notice de copyright
  « Copyright © 1991-2026 Unicode, Inc. ».
- `overrides_fr.tsv` : mots-clés d'argot de messagerie (mdr, ptdr, stp, bisous…) ajoutés à la main pour ce projet,
  même licence que le reste du dépôt.

Le générateur ajoute pour chaque emoji : mots-clés CLDR, nom complet et mots du nom (hors mots vides),
mots-clés des overrides (placés en premier : la recherche classe mieux les mots-clés situés tôt), et la version sans accent (`cœur` -> `coeur`, `fête` -> `fete`) de chacun.
