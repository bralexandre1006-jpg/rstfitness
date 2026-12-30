# RST Fitness

App Android personnelle pour la Redmi Watch 6, faite à partir de Gadgetbridge 2026.12.0 (AGPL-3.0). La connexion à la montre vient de Gadgetbridge ; l'interface est réécrite en Jetpack Compose.

## Règles de travail
- Répondre brièvement en français, sans jargon.
- Avant un push : résumer les fichiers touchés, dire si le push déclenche une compilation ou une publication, attendre un accord explicite. Jamais de Release sans accord. Ne supprimer ni branche ni historique.
- Expliquer tout changement du workflow GitHub Actions avant de le faire.
- Ne supprimer ni données ni fonctions sans accord.
- Aucun secret dans le dépôt, les logs ou les réponses : ni la clé d'authentification de la montre (elle se saisit dans l'app), ni la clé de signature ou ses mots de passe (secrets GitHub Actions).
- Modifier les fichiers sur place, sans réécriture entière ; commentaires seulement pour une logique non évidente.
- Design : sombre et net, sans effets de lumière ni textures « IA », sans ajouts non demandés. Cible : Xiaomi 17T Pro (poinçon, barres système, gestes, clavier). Ne pas prétendre avoir testé sur le téléphone.
- Après une compilation réussie : première ligne « Télécharger l'APK » avec un lien vérifié. Dire ce qui est vérifié et ce qui reste à tester sur le téléphone.

## Fiche projet
| | |
|---|---|
| Nom | RST Fitness |
| Stack | Gadgetbridge (Java/Kotlin) + interface Kotlin/Jetpack Compose |
| applicationId | `com.alexandre.rstfitness` (le `namespace` reste `nodomain.freeyourgadget.gadgetbridge`) |
| Workflow | `.github/workflows/apk.yml` : à chaque push (hors `.md`), tests, APK signé, puis Release `v<versionName>` si elle n'existe pas encore (jamais remplacée) |
| Signature | clé unique de l'utilisateur dans le secret GitHub `RST_CLE` (clé privée et certificat au format PEM), alias `rstfitness` |
| Version | `versionCode` +1 à chaque APK distribué ; `versionName` 1.0, 1.1… |
| Données | base SQLite et préférences privées de l'app ; cadrans ajoutés dans `files/cadrans` |

## Où est quoi
- `app/src/main/java/com/alexandre/rstfitness/` : tout ce qui est propre à RST Fitness.
  - `RstActivity` écran principal et onglets, `PageCadrans`, `PageSommeil`, `PageCoeur`, `PageNotifs` notifications appli par appli, `Cadre` calendrier et panneaux, `Base` couleurs, police, boutons.
  - `Modele` état des écrans, `Donnees` lecture de la base, `CadransMontre` cadrans de la montre et fichiers `.face`, `AppsMontre` applis `.rpk` de la montre, `PasMontre` total du jour compté par la montre, `Synchro` relève toutes les 5 min quand le téléphone est utilisé (`PauseNuit` : jamais pendant le sommeil, quelle que soit l'heure), `Liaisons` Focus et Breezy Weather, `MessagesFocus` échanges avec l'app Focus de la montre, `Telephone` notifications et connexion au démarrage.
- `app/src/main/assets/cadrans/<identifiant>.png` : images des cadrans perso (la montre ne donne que leur nom).
- Code de Gadgetbridge : le modifier le moins possible, pour pouvoir reprendre ses mises à jour.

## Liaisons
- Focus (`com.alexandre.focus`) lit les pas dans Santé Connect. Après chaque envoi, RST Fitness lui adresse la diffusion `com.alexandre.rstfitness.DONNEES`.
- Focus → montre : Focus envoie la diffusion `com.alexandre.rstfitness.VERS_MONTRE` (explicite, `setPackage("com.alexandre.rstfitness")`, avec ce paquet dans ses `<queries>` ; extras texte `appId` = `com.alexandre.focus` et `payload`, JSON de 8 Ko au plus), reçue par `RecepteurFocus` puis transmise à l'app `.rpk` du même identifiant. Montre déconnectée : le message est abandonné, l'app de la montre redemande. App de la montre vue ouverte depuis moins de 5 min : envoi sans la relancer.
- Montre → Focus : RST Fitness envoie à Focus la diffusion explicite `com.alexandre.rstfitness.DE_MONTRE`, mêmes extras. Focus doit déclarer ce récepteur exporté dans son manifeste.
- Protocole `.rpk` (type 20) : 6 = la montre demande si l'app du téléphone est là ; toujours répondre 7 (même `app`, `unknown2` = 1), sinon elle n'échange rien. 8 = message téléphone → montre, 9 = montre → téléphone.
- Breezy Weather envoie la météo avec l'action `nodomain.freeyourgadget.gadgetbridge.ACTION_GENERIC_WEATHER` : garder ce récepteur exporté et ce nom.

## Compiler
Java 21, Android SDK (platform 37.2, build-tools 37.0.0), Gradle 9.9.3 : `gradle :app:assembleMainlineDebug`.
