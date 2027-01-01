# Étude de faisabilité — patchs runtime Samsung Health

## Périmètre retenu

- Révision de travail sur branche, bundle local non publié, cible initiale **Samsung Health 7.1.4.003**, téléphone uniquement.
- Fork de travail : `Soupolait/morphe-patches-samsung` ; ne pas pousser vers `bigyank/morphe-patches-samsung`.
- Toutes les fonctions patchées ont un interrupteur persistant dans **Paramètres → Patchs Morphe**.
- Les promotions et la collecte sont traitées sur les **surfaces identifiées dans cet APK**, sans garantie sur les formats futurs ou tous les contenus pilotés par serveur.
- La synchronisation Watch4/7 n'est pas déclarée corrigée. Le montage root est une piste étayée pour les contrôles PackageManager identifiés, à valider sur le téléphone et la montre.

Cette révision est validée sur ordinateur, pas encore sur appareil. Les captures fournies ont successivement servi à corriger l'absence de la ligne, puis son style, sa duplication après un swipe down/up et le fenêtrage du sous-menu. Elles ne valident pas l'APK final : la reconstruction de la liste, le style natif de Général, les inserts des barres système, le nouveau sous-menu et le correctif de synchronisation restent à tester sur appareil.

L'audit des collectes hors sauvegarde, les 47 catégories AI/Healix prouvées, les nouveaux gardes Insight/Firebase/AI/HTTP/localisation et leurs limites sont documentés dans [PRIVACY.md](PRIVACY.md). Aucune capture réseau sur appareil n'a été réalisée.

Le remplacement des cartes Google intégrées par Leaflet/OpenStreetMap est documenté dans [OSM.md](OSM.md) : architecture DEX-only, hooks, destinataires unpkg/OpenStreetMap, exposition de la zone GPS dans les requêtes de tuiles et limites fonctionnelles. Aucun chargement de tuiles, rendu de parcours ou basculement OSM n'a été testé sur appareil ou émulateur.

## Constats sur l'APK stock

L'APK 7.1.4.003 contient 70 967 classes, 385 576 méthodes et 9 DEX. Son paquet est `com.sec.android.app.shealth`, avec `minSdk 29` et `targetSdk 36`.

### Entrée « Patchs Morphe » : position, style et duplication

L'écran photographié est cohérent avec `HomeSettingsMainActivity`, dont le constructeur de liste est `A1()`. Les premières injections étaient présentes statiquement mais incorrectes :

- dans `onCreate()` ou à la fin de `A1()`, le registre physique de `p0` pouvait être réutilisé pour une vue ou une `ArrayList` au lieu de l'`Activity` ;
- l'ajout à l'index 0 de `A1()` insérait un `jnx` construit manuellement dans la liste globale `HomeSettingsMainActivity.b`, au-dessus de la section Compte Samsung et sans passer par le styleur de section ;
- à chaque reconstruction de `A1()`, cet ajout global créait une nouvelle entrée Morphe, d'où la duplication visible après un swipe down/up.

La révision actuelle repère l'en-tête `common_tracker_general` (`0x7f14053e`, `2132018494`), puis insère uniquement le proxy `bnx` dans la **liste locale de cette section**, immédiatement après l'en-tête et avant `Unités de mesure`. Samsung appelle ensuite `pyg.A(ArrayList)`, qui filtre l'élément, crée le `jnx`, attribue les propriétés de coins et applique le recyclage normal. Il n'y a plus aucun ajout direct à la liste globale. Le vérificateur impose un seul appel, le même registre de liste que l'en-tête, le registre Activity valide et l'absence d'insertion globale.

La vue utilise le layout Samsung existant `home_settings_main_item_layout`, résolu par nom, avec son `SeslRoundedLinearLayout`, son titre et ses couleurs natives. Les vues de sous-titre et de switch sont masquées. Le proxy met cette vue en cache comme les entrées Samsung, au lieu d'en créer une nouvelle à chaque appel de l'adaptateur. Un repli programmatique subsiste si le layout n'existe plus sur une autre version.

La distribution peut également expliquer un ancien comportement : `patches-bundle.json` référençait encore une release amont. Tant que semantic-release n'a pas attribué et publié la prochaine version, il faut sélectionner le `.mpp` construit depuis la révision voulue plutôt que supposer que « Add to Morphe » la contient. Le bundle local de validation porte le numéro Gradle `1.3.0` et reste un artefact de branche non publié : le numéro local ne suffit donc pas à identifier l'artefact.

### Promotion de la page d'accueil — issue #6

L'ancien patch interceptait uniquement `PromotionDiscoverCardViewModel.q`. Ce stub laissait le LiveData dans l'état `UNDEFINED` et ne masquait pas explicitement `PromotionDiscoverCardView`. Après un rafraîchissement ou une réinflation, la vue pouvait donc réapparaître.

L'APK contient également :

- le fragment `home/promotion`, ses requêtes, réponses et messages push ;
- les activités d'onglet et de détail des promotions ;
- les cartes Discover+, la carte Calm Premium et les cartes/liens de coupons GoodRx/1mg ;
- le menu du tableau de bord dans `DashboardFragment`.

Pour le menu, `DashboardCommonMenuHelper$DashboardMenu` contient la clé `menu_promotions`, et `Lz9n;->onClick` journalise `Promotion is clicked`. Surtout, `DashboardFragment.C0(Menu, MenuInflater)` gonfle le menu et `onPrepareOptionsMenu(Menu)` applique sa visibilité avec l'identifiant `0x7f0a10db` (`2131366107`). Bloquer uniquement le clic laisserait donc l'entrée visible.

La révision de travail remplace les cinq appels `MenuItem.setVisible` de ces deux méthodes par une passerelle Morphe et applique une dernière mise à jour après `invoke-super`. La passerelle mémorise la visibilité demandée par Samsung, masque l'entrée lorsque l'option est active et la restaure sinon. Les autres entrées du menu sont transmises sans changement à Android. La même option **Masquer les promotions (cartes et menu)** contrôle les cartes et cette entrée, avec effet à chaud.

### Synchronisation Watch — issue #7

Les certificats observés sont :

- téléphone stock, SHA-1 : `9741a0f330dc2e8619b76a2597f308c37dbe30a2` ;
- téléphone patché dans le rapport d'issue : `ef866b296030b86f3516ba391e88308ebadc5da9` ;
- montre, SHA-1 : `9ca5170f381919dfe0446fcdab18b19a143b3163`.

Le manifeste du téléphone confirme la déclaration :

```xml
<meta-data
    android:name="wear-trusted-peer-packages"
    android:value="com.samsung.android.wear.shealth:9CA5170F381919DFE0446FCDAB18B19A143B3163" />
```

L'analyse du DEX apporte une preuve supplémentaire, côté téléphone :

- `WearableMessageLibBroadcastManager.broadcastData()` appelle `WearableMessageLibSignatureCheckerLib.checkSignature()` pour `com.sec.android.app.shealth` et abandonne avec `signature false` si le contrôle échoue ;
- ce contrôle utilise `PackageManager.getPackageInfo(packageName, 64)` puis `PackageInfo.signatures`, comparés à cinq certificats Samsung intégrés ;
- `WearableService.c()` lit également les signatures PackageManager et compare leur SHA-256 à une liste reçue.

Une installation standard re-signée par Morphe ne satisfait donc pas ces contrôles PackageManager avec le certificat Morphe. En revanche, la [documentation officielle du root mount Morphe](https://github.com/MorpheApp/morphe-manager/blob/main/docs/installers.md) indique que l'APK stock reste installé et que l'APK patché est bind-mounté par-dessus : Android conserve le même paquet, la même signature PackageManager et le même répertoire de données.

Il faut distinguer deux signatures :

1. **Certificat PackageManager de l'application installée** : avec le root mount, il reste celui de l'APK stock et peut satisfaire les contrôles ci-dessus.
2. **Signature cryptographique des octets de l'APK patché** : elle reste celle de Morphe. Le montage ne re-signe pas les DEX modifiés avec la clé Samsung et ne garantit pas un contrôle qui lirait directement ces octets.

Le root mount est donc une piste sérieuse pour les gates identifiés, pas une preuve que toute la synchronisation Watch4/7 fonctionnera. Le côté montre, d'autres contrôles Samsung/Knox et les échanges serveur restent à tester. Le mode doit être choisi **avant** le patchage, l'APK stock installé doit être exactement en **7.1.4.003**, puis il faut utiliser **Mount** dans Morphe. Galaxy Fit3 emprunte un autre chemin et ne démontre pas la compatibilité Watch4/7.

## Architecture retenue

### Contraintes

- Pas de `resourcePatch` ni de décodage des ressources : ils provoquent un OOM sur l'APK d'environ 300–340 Mo.
- Les identifiants `val` des patchs Morphe et leur comportement activé par défaut sont conservés.
- Les stubs Knox/compte échouent bruyamment ; les fonctions de confort échouent silencieusement avec un journal.
- Le bytecode injecté utilise des registres temporaires typés et préserve les cibles de branche et les blocs try/catch. La position dans le flot de registres est vérifiée, pas seulement la présence de l'appel.

### Extension commune

`extensions/shealth.mpe` contient :

- `MorpheRuntime` : préférences privées persistantes, résolveur de compte bidirectionnel, suivi des vues promotionnelles, visibilité stock des `MenuItem` et endpoints bloqués ;
- `MorpheSettings` : ligne native **Patchs Morphe** dans Général et sous-menu edge-to-edge de style OneUI à treize interrupteurs, sans activité, ressource ajoutée ni layout Samsung décodé.
- `OsmMapRuntime` : enveloppe Leaflet/OpenStreetMap des vues Google identifiées, capture des polylignes/marqueurs/cercles, bascule à chaud et restauration de la carte stock en cas d'échec.

La ligne utilise un proxy dynamique pour l'interface interne `bnx`, enveloppé dans `jnx` par `pyg.A` et non plus par le bytecode injecté. Ses méthodes fournissent la vue Samsung mise en cache, la visibilité et `SettingType.ITEM` attendus par l'adaptateur. Le clic ouvre un `Dialog` avec retour, titre, `ScrollView`, cartes arrondies et un `Switch` natif par fonction. La fenêtre utilise un thème d'activité, `MATCH_PARENT`, `FLAG_LAYOUT_NO_LIMITS`, des barres système opaques de la même couleur que le fond et aucun dim derrière. Sur Android 11+, `setDecorFitsSystemWindows(false)` et `WindowInsets.Type.systemBars()` appliquent les inserts modernes ; Android 10 conserve le chemin legacy. Le contenu est ainsi dessiné derrière les barres sans être coupé par elles, et la page précédente ne reste pas visible derrière la fenêtre. Les couleurs proviennent du thème clair/sombre et les actions globales sont conservées. Les préférences sont dans `app.bigyank.morphe.preferences`. Toutes les options sont activées par défaut. Knox et le compte Samsung peuvent nécessiter un redémarrage ; les vues et l'entrée de menu restaurent leur visibilité stock lorsqu'on désactive le blocage.

### Cartes OpenStreetMap

Le SDK Google Maps est intégré à l'APK ; aucun chemin simple d'URL Google Maps ou d'intent `geo:` ne suffisait. `OpenStreetMapPatch.kt` enveloppe donc la vue stock dans un `FrameLayout` et ajoute une WebView opaque Leaflet 1.9.4. La vue Google reste attachée pour son cycle de vie. Les options `PolylineOptions`, `MarkerOptions` et `CircleOptions` sont lues par réflexion et rendues dans Leaflet, tandis que les appels stock continuent.

`SupportMapFragment.onCreateView` n'a aucun registre local : `p0` et `v0` sont le même registre physique et le stock réutilise `p0` comme scratch. Le patch capture donc le propriétaire à l'entrée avec `beginMapView`, puis appelle `wrapMapView(View)` avant le `return-object`. Une injection à deux arguments utilisant `p0` à la sortie était incorrecte et a été rejetée par la lecture DEX. Les 14 callbacks concrets `onMapReady` sont hookés. `MapView.onCreate` couvre les vues directes ; comme R8 a supprimé `MapView.onDestroy`, le runtime utilise les callbacks d'attachement/détachement.

Le type Google précédent est mémorisé. `setMapType(0)` n'est appliqué que si la WebView OSM est utilisable ; une désactivation ou un échec Leaflet restaure l'ancien type. Les deux snapshots sont ignorés pendant OSM pour éviter le remplacement du fragment interactif par un bitmap Daily Activity. Les overlays sont conservés pendant les bascules et `clear()` efface aussi Leaflet. Le repli `currentSession` reste ambigu sur les écrans multi-cartes et nécessite une validation sur appareil.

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

Les chaînes `com.osp.app.signin` ne sont plus réécrites définitivement. Pour les intentions d'interface, un résolveur les convertit dans les deux sens selon la préférence, y compris lors des lectures des champs statiques identifiés. Le transformeur supprime uniquement l'instruction ciblée avant d'insérer le résolveur ; il ne supprime plus les instructions voisines. Les packages Health privilégiés, Samsung Mobile Service et les classes serveur de compte/jeton/synchronisation sont exclus de cette réécriture afin de conserver l'identité Samsung réelle.

### Synchronisation cloud — cause du « Service inaccessible »

L'ancienne réécriture globale transformait le package explicite de `SamsungAccountOdcConnection.bindService()` en `com.notsamsung.dummy`. Android tentait donc de lier `com.msc.sa.service.RequestService` dans un package inexistant au lieu de `com.osp.app.signin`. Le type de compte Android pouvait également devenir dummy, provoquant « Not logged in ». Ces échecs de compte/jeton aboutissent notamment au code `-4`, pour lequel `HomeSyncNowHelper` utilise le message générique « Service unavailable ». Le décodage des branchements confirme que le code `0` n'affiche pas ce message.

Le correctif conserve les chemins réels du compte, d'`AccountManager`, d'ODC et des services mobiles. Sur l'APK corrigé, le disassembly d'`SamsungAccountOdcConnection`, `SamsungAccountConstants`, `RxOdcSamsungAccount`, `SyncTimeStore`, `HealthSyncAdapter` et du `ServiceHandler` mobile est identique au stock. Vingt ancres de synchronisation sont requises par le préflight et par la vérification finale. Cette preuve statique ne garantit pas l'acceptation par Samsung : le montage root reste recommandé pour conserver la signature stock, et la sauvegarde cloud doit être testée sur appareil.

## Couverture implémentée sur 7.1.4.003

| Domaine | Hooks statiquement confirmés |
|---|---|
| Compte Samsung | 28 résolveurs d’interface, stub conditionnel du provider et 20 ancres réelles de synchronisation préservées |
| Promotions | 1 chemin de chargement, 8 groupes de vues, 8 chemins Home, 4 activités, 2 points d'entrée et 6 hooks de menu |
| Atlas | 2 chemins : constructeur d'URL et sender DLS |
| DiagMon | 3 writers conditionnels |
| Health/UEP | post, queue, URL et `SyncTelemetryWorker.checkConsent` |
| Firebase | `logToScion`, `logToFirelog`, export BigQuery |
| OpenTelemetry/BWell | retour conditionnel du singleton no-op |
| Partage Health | 5 résultats dans 3 écrans |
| Paramètres | 13 clés runtime, un `createItem` unique dans la liste locale de Général avant `Unités de mesure`, layout Samsung natif mis en cache et sous-menu edge-to-edge à 13 `Switch` avec inserts ; aucun hook `onCreate` ni ajout global |
| OpenStreetMap | 3 hooks fragment, 7 hooks GoogleMap, 1 hook MapView direct, 14 callbacks `onMapReady`, capture polylignes/marqueurs/cercles/clear, résolution du type de carte et 2 gardes de snapshot |

Limites explicites :

- cela ne bloque pas tous les chemins IA, localisation ou personnalisation ;
- Firebase Messaging Analytics est ciblé, pas tout le SDK Firebase ;
- il ne s'agit pas d'un pare-feu et cela ne bloque pas la télémétrie des autres applications Samsung ;
- les futurs formats publicitaires et les contenus de pages web restent hors garantie ;
- les anciennes versions conservent un repli silencieux lorsqu'une ancre a changé, mais elles ne sont pas validées pour cette révision.
- OSM nécessite unpkg et les tuiles OpenStreetMap ; la zone affichée et l'adresse IP sont exposées à ces services, et le SDK Google n'est pas supprimé ;
- les gestes Samsung, la position en direct, la synchronisation caméra, certains clics de marqueurs et les écrans multi-cartes ne sont pas garantis ;

## Preuves de validation desktop/statique

Les commandes ont été exécutées séquentiellement avec JDK 21, Morphe Desktop 2.9.0 et le SDK Android local :

1. `python3 -m unittest discover -s scripts/tests` — **52 tests OK**.
2. `./gradlew :patches:buildAndroid generatePatchesList` — **BUILD SUCCESSFUL**, bundle local `patches-1.3.0.mpp`, 8 patches dans `patches-list.json`.
3. `scripts/preflight_fingerprints.py` sur l'APK stock — **PASS**, tous les contrôles durs OK, dont **20 ancres compte/synchronisation requises** et l'ancre de la section Général.
4. Morphe Desktop avec `java -Xmx2g` sur l'APK stock — **8 patchs appliqués**, **90 classes modifiées**, terminé en **69,3 s avec le code 0**.
5. Vérification Morphe/SDK — **11 DEX validés avec dexdump/d8**, hiérarchie inter-DEX validée, APK signé puis vérification APK SDK terminée. `apksigner verify` confirme également la **signature v2 Morphe** avec un signataire.
6. `scripts/verify_patched.py` sur cet APK final — **PASS** : 20 ancres de synchronisation préservées, **28 appels de résolveurs d'interface**, une ligne unique en haut de Général via sa liste locale, layout Samsung natif, flags edge-to-edge et inserts des barres système, 5 passerelles de menu, Insight 6/6, Firebase 6, AI/Healix 3/3, journalisation HTTP 1, localisation 3/3 et OSM fragment=3/GoogleMap=7/direct=1/callbacks=14. Le contrôle négatif OSM sur le stock est également **PASS**.
7. Lecture directe du DEX final — `createItem` se trouve entre l'en-tête Général et `Unités de mesure`, utilise le même registre de liste locale `v1` et le registre Activity `v7`, sans insertion directe dans `HomeSettingsMainActivity.b`. La capture OSM à l'entrée, le wrapper avant retour et les branches de snapshot sont également confirmés.
8. Tests de régression — l'APK précédent est rejeté pour son injection globale et son ancien `Dialog` flottant ; l'APK stock est rejeté séparément par chaque nouveau contrôle Insight/Firebase/AI/HTTP/localisation et par le contrôle OSM.
9. Diff de disassembly stock contre APK final — **vide** pour `SamsungAccountOdcConnection` et ses classes internes, `SamsungAccountConstants`, `RxOdcSamsungAccount`, `SyncTimeStore`, `HealthSyncAdapter` et `SeMobileServiceBindManager$ServiceHandler`.

Le bundle local `patches-1.3.0.mpp` utilisé pour ces contrôles est un artefact de branche, pas une release publiée. Il faut donc sélectionner le `.mpp` construit depuis la révision voulue, sans se fier au seul numéro local.

Une exécution précédente avec un heap de 3 Go avait été tuée avec le code 137 pendant la dernière vérification APK, après signature. Après inspection de l'étape et de la mémoire, l'exécution finale avec 2 Go a abouti normalement ; seul cet artefact final est utilisé pour les résultats ci-dessus.

Aucun retest de cette révision n'a été effectué sur émulateur ou appareil physique après le correctif OSM. Le logcat utilisateur a néanmoins identifié précisément l’exception `NullPointerException: Layout parameters cannot be null`, corrigée dans `wrapMapViewInternal` et vérifiée par lecture DEX. Le lancement de cet APK, les swipe down/up sans duplication, le style natif de la ligne Général, le sous-menu edge-to-edge sans page précédente visible ni contenu coupé par les boutons de navigation, les treize interrupteurs, les actions globales, le login réel, les achats éventuels, le basculement runtime, le blocage réseau réel des nouveaux gardes, le chargement des tuiles OSM, le rendu des parcours GPS et le basculement OSM à chaud, la sauvegarde/restauration cloud avec root mount et la synchronisation Watch restent à valider sur appareil. Aucun APK, cache, SDK ou artefact de build n'est destiné à être commité.
