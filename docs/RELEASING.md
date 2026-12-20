# Publier une version

## Clé de signature

Les APK de release sont signés avec une clé **stable**, pour que chaque nouvelle version
s'installe par-dessus la précédente. La clé n'est jamais dans le dépôt :

- **Locale** : un keystore PKCS12 et un fichier de propriétés hors du dépôt
  (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`), référencé depuis `local.properties` :
  `kiborde.signing.properties=/chemin/vers/kiborde-release.properties`
  (ou la variable d'environnement `KIBORDE_SIGNING_PROPERTIES`).
- **CI** : secrets du dépôt `KIBORDE_KEYSTORE_BASE64` (keystore en base64),
  `KIBORDE_KEYSTORE_PASSWORD`, `KIBORDE_KEY_ALIAS`, `KIBORDE_KEY_PASSWORD`.

Sans clé, une compilation locale signe avec la clé de debug ; le workflow de release, lui,
refuse de publier un APK qui n'est pas signé avec la clé Kiborde.

> ⚠️ **Sauvegardez le keystore et son mot de passe** (gestionnaire de mots de passe, copie
> chiffrée). Perdus, aucune mise à jour ne pourra plus s'installer par-dessus : il faudrait
> désinstaller l'application, et donc perdre l'historique appris et les réglages.

Empreinte SHA-256 du certificat :
`A9:AF:CF:AD:91:89:E1:48:61:A2:5C:31:DF:75:7E:97:28:52:D7:4E:37:F4:20:55:59:A5:01:A9:66:89:99:41`

## Étapes

1. Augmenter `versionCode` et `versionName` dans `app/build.gradle.kts` (PR habituelle).
2. Une fois fusionné sur `main` : `git tag -a vX.Y.Z -m "…" && git push origin vX.Y.Z`.
3. Le workflow `Release` teste, compile, vérifie la signature et publie la release GitHub
   avec un APK universel `kiborde-vX.Y.Z-universal.apk`, un APK par architecture
   (`-arm64-v8a`, `-armeabi-v7a`, `-x86_64`, `-x86`) et `SHA256SUMS.txt`.
