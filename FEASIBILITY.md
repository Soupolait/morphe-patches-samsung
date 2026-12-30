# Étude de faisabilité — patchs runtime Samsung Health

## Périmètre retenu

- Cible initiale : **Samsung Health 7.1.4.003**, téléphone uniquement.
- Fork de travail : `Soupolait/morphe-patches-samsung` ; ne pas pousser vers `bigyank/morphe-patches-samsung`.
- Toutes les fonctions patchées ont un interrupteur persistant dans **Paramètres → Patchs Morphe**.
- Les promotions et la collecte sont traitées sur les **surfaces identifiées dans cet APK**, sans garantie sur les formats futurs ou tous les contenus pilotés par serveur.
- La synchronisation Watch4/7 est documentée comme un blocage de signature côté montre, pas comme une fonction corrigée par ce patch téléphone.

## Constats sur l'APK stock

L'APK 7.1.4.003 contient 70 967 classes, 385 576 méthodes et 9 DEX. Son paquet est `com.sec.android.app.shealth`, avec `minSdk 29` et `targetSdk 36`.

### Promotion de la page d'accueil — issue #6

L'ancien patch interceptait uniquement `PromotionDiscoverCardViewModel.q`. Ce stub laissait le LiveData dans l'état `UNDEFINED` et ne masquait pas explicitement `PromotionDiscoverCardView`. Après un rafraîchissement ou une réinflation, la vue pouvait donc réapparaître.

L'APK contient également :

- le fragment `home/promotion`, ses requêtes, réponses et messages push ;
- les activités d'onglet et de détail des promotions ;
- les cartes Discover+ ;
- la carte Calm Premium ;
- les cartes, activités et liens de coupons GoodRx/1mg.

Le correctif agit donc sur la vue, le chargement, les réponses et les points d'entrée, pas seulement sur le ViewModel.

### Synchronisation Watch — issue #7

La montre fait confiance au certificat Samsung d'origine du téléphone. Morphe re-signe l'APK et change ce certificat :

- téléphone stock, SHA-1 : `9741a0f330dc2e8619b76a2597f308c37dbe30a2` ;
- téléphone patché dans le rapport d'issue : `ef866b296030b86f3516ba391e88308ebadc5da9` ;
- montre, SHA-1 : `9ca5170f381919dfe0446fcdab18b19a143b3163`.

Le manifeste du téléphone confirme la déclaration :

```xml
<meta-data
    android:name="wear-trusted-peer-packages"
    android:value="com.samsung.android.wear.shealth:9CA5170F381919DFE0446FCDAB18B19A143B3163" />
```

La liste de confiance déjà installée dans l'application système de la montre ne peut pas être modifiée par un patch DEX du téléphone. Galaxy Fit3 emprunte un autre chemin et ne démontre pas la compatibilité Watch4/7. Une correction complète demanderait un travail côté montre/Galaxy Wearable et une validation sur appareil.

## Architecture retenue

### Contraintes

- Pas de `resourcePatch` ni de décodage des ressources : ils provoquent un OOM sur l'APK d'environ 300–340 Mo.
- Les identifiants `val` des patchs Morphe et leur comportement activé par défaut sont conservés.
- Les stubs Knox/compte échouent bruyamment ; les fonctions de confort échouent silencieusement avec un journal.
- Le bytecode injecté utilise des registres temporaires typés et préserve les cibles de branche et les blocs try/catch.

### Extension commune

`extensions/shealth.mpe` contient :

- `MorpheRuntime` : préférences privées persistantes, résolveur de compte bidirectionnel, suivi des vues promotionnelles et endpoints bloqués ;
- `MorpheSettings` : bouton programmatique **Patchs Morphe** et dialogue à neuf interrupteurs, sans activité ni layout Samsung décodé.

Les préférences sont dans `app.bigyank.morphe.preferences`. Toutes les options sont activées par défaut. Knox et le compte Samsung peuvent nécessiter un redémarrage ; les vues promotionnelles suivies restaurent leur visibilité d'origine lorsqu'on désactive le blocage.

### Bytecode conditionnel

Les anciens `returnEarly` permanents sont remplacés par des gardes du type :

```smali
invoke-static {}, Lapp/bigyank/extension/shealth/MorpheRuntime;-><clé>()Z
move-result t0
if-eqz t0, :original
<comportement du patch>
:original
nop
```

Le corps stock reste présent et s'exécute lorsque l'option est désactivée. Le partage de données conserve le `move-result` original puis ne force le résultat Samsung que si l'option est active. Le retour de connexion utilise un registre entier déjà validé pour éviter tout conflit de types au branchement.

Les chaînes `com.osp.app.signin` ne sont plus réécrites définitivement. Un résolveur les convertit dans les deux sens selon la préférence, y compris lors des lectures des cinq champs statiques identifiés. Le transformeur supprime uniquement l'instruction ciblée avant d'insérer le résolveur ; il ne supprime plus les instructions voisines.

## Couverture implémentée sur 7.1.4.003

| Domaine | Hooks statiquement confirmés |
|---|---|
| Compte Samsung | 56 résolveurs et stub conditionnel du provider |
| Promotions | 1 chemin de chargement, 8 groupes de vues, 8 chemins Home, 4 activités, 2 points d'entrée |
| Atlas | 2 chemins : constructeur d'URL et sender DLS |
| DiagMon | 3 writers conditionnels |
| Health/UEP | post, queue, URL et `SyncTelemetryWorker.checkConsent` |
| Firebase | `logToScion`, `logToFirelog`, export BigQuery |
| OpenTelemetry/BWell | retour conditionnel du singleton no-op |
| Partage Health | 5 résultats dans 3 écrans |
| Paramètres | 9 clés runtime et injection du bouton sur les deux retours de `onCreate` |

Limites explicites :

- cela ne bloque pas tous les chemins IA, localisation ou personnalisation ;
- Firebase Messaging Analytics est ciblé, pas tout le SDK Firebase ;
- il ne s'agit pas d'un pare-feu et cela ne bloque pas la télémétrie des autres applications Samsung ;
- les futurs formats publicitaires et les contenus de pages web restent hors garantie ;
- les anciennes versions conservent un repli silencieux lorsqu'une ancre a changé, mais elles ne sont pas validées pour cette révision.

## Preuves de validation desktop/statique

Les commandes ont été exécutées séquentiellement avec JDK 21, Morphe Desktop 2.9.0 et le SDK Android local :

1. `python3 -m unittest discover -s scripts/tests` — **31 tests OK**.
2. `./gradlew :patches:buildAndroid generatePatchesList` — **BUILD SUCCESSFUL**.
3. `scripts/preflight_fingerprints.py` sur l'APK stock — **PASS**, tous les contrôles durs OK.
4. Morphe Desktop sur l'APK stock — **7 patchs appliqués**, 76 classes modifiées, APK signé.
5. Vérification Morphe/SDK — **11 DEX validés avec dexdump/d8** et hiérarchie inter-DEX validée. Lors de la régénération finale, le processus parent a été tué avec le code 137 pendant la vérification APK, après la signature. L'artefact `rebuilt.apk` a été récupéré puis revérifié directement avec `apksigner verify` — **signature v2 Morphe valide**.
6. `scripts/verify_patched.py` sur cet APK final récupéré — **PASS** pour tous les gardes et points d'ancrage listés ci-dessus.

La régénération finale ne doit donc pas être présentée comme une commande Morphe terminée avec le code 0 : les validations DEX ont abouti dans son journal, et la signature ainsi que le contrôle statique ont été confirmés séparément sur son artefact.

Aucun émulateur ni appareil physique n'a été utilisé. Le lancement, le login, les achats éventuels, la restauration cloud et la synchronisation sur appareil restent à valider. Aucun APK, cache, SDK ou artefact de build n'est destiné à être commité.
