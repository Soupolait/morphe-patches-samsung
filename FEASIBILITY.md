# Étude de faisabilité — patchs runtime Samsung Health

## Périmètre retenu

- Révision de travail sur branche, bundle local non publié, cible initiale **Samsung Health 7.1.4.003**, téléphone uniquement.
- Fork de travail : `Soupolait/morphe-patches-samsung` ; ne pas pousser vers `bigyank/morphe-patches-samsung`.
- Toutes les fonctions patchées ont un interrupteur persistant dans **Paramètres → Patchs Morphe**.
- Les promotions et la collecte sont traitées sur les **surfaces identifiées dans cet APK**, sans garantie sur les formats futurs ou tous les contenus pilotés par serveur.
- La synchronisation Watch4/7 n'est pas déclarée corrigée. Le montage root est une piste étayée pour les contrôles PackageManager identifiés, à valider sur le téléphone et la montre.

Cette révision est validée sur ordinateur, pas encore sur appareil. Les captures fournies pour les révisions précédentes ont servi de rapports de bug, pas de validation de l'APK final. La ligne de paramètres avait été confirmée sur appareil dans une itération antérieure, mais le nouveau sous-menu et le correctif de synchronisation restent à tester.

## Constats sur l'APK stock

L'APK 7.1.4.003 contient 70 967 classes, 385 576 méthodes et 9 DEX. Son paquet est `com.sec.android.app.shealth`, avec `minSdk 29` et `targetSdk 36`.

### Entrée « Patchs Morphe » absente

L'écran photographié est cohérent avec `HomeSettingsMainActivity`, dont le constructeur de liste est `A1()`. L'ancienne injection était pourtant présente statiquement, ce qui démontrait qu'une simple présence d'appel ne prouvait pas son exécutabilité :

- dans `onCreate()`, le registre physique de `p0` est réutilisé pour des vues Samsung avant le retour final ;
- à la fin de `A1()`, ce registre est réutilisé pour contenir la `ArrayList` des paramètres.

Un appel injecté à ces retours pouvait donc recevoir le mauvais type au lieu de l'`Activity`. La révision de travail supprime le hook `onCreate` et le bouton flottant. Elle injecte `MorpheSettings.createItem(Activity)` comme première instruction de `A1()`, où `p0` est encore l'activité, puis ajoute une vraie ligne à la liste avant les lignes Samsung. Le vérificateur impose cette position et les huit instructions du préfixe pour empêcher une régression.

La distribution peut également expliquer un ancien comportement : `patches-bundle.json` référençait encore une release amont. Tant que semantic-release n'a pas attribué et publié la prochaine version, il faut sélectionner le `.mpp` construit depuis la révision voulue plutôt que supposer que « Add to Morphe » la contient. Le bundle local de validation porte le numéro Gradle `1.0.0`, mais son contenu est différent de la release publique `v1.0.0` déjà publiée : le numéro local ne suffit donc pas à identifier l'artefact.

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
- `MorpheSettings` : ligne programmatique **Patchs Morphe** et sous-menu plein écran de style OneUI à neuf interrupteurs, sans activité ni layout Samsung décodé.

La ligne utilise un proxy dynamique pour l'interface interne `bnx`, enveloppé dans `jnx` par le bytecode. Ses méthodes fournissent la vue, la visibilité et `SettingType.ITEM` attendus par l'adaptateur Samsung. Le clic ouvre un `Dialog` plein écran avec retour, titre, `ScrollView`, cartes arrondies et un `Switch` natif par fonction ; les couleurs proviennent du thème clair/sombre et les actions globales sont conservées. Les préférences sont dans `app.bigyank.morphe.preferences`. Toutes les options sont activées par défaut. Knox et le compte Samsung peuvent nécessiter un redémarrage ; les vues et l'entrée de menu restaurent leur visibilité stock lorsqu'on désactive le blocage.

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
| Paramètres | 9 clés runtime, `createItem` en première instruction de `A1()` et sous-menu plein écran à 9 `Switch` ; aucun hook `onCreate` |

Limites explicites :

- cela ne bloque pas tous les chemins IA, localisation ou personnalisation ;
- Firebase Messaging Analytics est ciblé, pas tout le SDK Firebase ;
- il ne s'agit pas d'un pare-feu et cela ne bloque pas la télémétrie des autres applications Samsung ;
- les futurs formats publicitaires et les contenus de pages web restent hors garantie ;
- les anciennes versions conservent un repli silencieux lorsqu'une ancre a changé, mais elles ne sont pas validées pour cette révision.

## Preuves de validation desktop/statique

Les commandes ont été exécutées séquentiellement avec JDK 21, Morphe Desktop 2.9.0 et le SDK Android local :

1. `python3 -m unittest discover -s scripts/tests` — **41 tests OK**.
2. `./gradlew :patches:buildAndroid generatePatchesList` — **BUILD SUCCESSFUL**, bundle local `patches-1.0.0.mpp`.
3. `scripts/preflight_fingerprints.py` sur l'APK stock — **PASS**, tous les contrôles durs OK, dont **20 ancres compte/synchronisation requises**.
4. Morphe Desktop avec `java -Xmx2g` sur l'APK stock — **7 patchs appliqués**, **65 classes modifiées**, terminé en **61,1 s avec le code 0**.
5. Vérification Morphe/SDK — **11 DEX validés avec dexdump/d8**, hiérarchie inter-DEX validée, APK signé puis vérification APK SDK terminée. `apksigner verify` confirme également la **signature v2 Morphe**.
6. `scripts/verify_patched.py` sur cet APK final — **PASS** : 20 ancres de synchronisation préservées, **28 appels de résolveurs d'interface**, paramètres à l'entrée de `A1()`, sous-menu plein écran à interrupteurs, 5 passerelles de menu, aucun `setVisible` stock restant dans ces méthodes, mise à jour après `invoke-super`, et tous les gardes historiques.
7. Diff de disassembly stock contre APK final — **vide** pour `SamsungAccountOdcConnection` et ses classes internes, `SamsungAccountConstants`, `RxOdcSamsungAccount`, `SyncTimeStore`, `HealthSyncAdapter` et `SeMobileServiceBindManager$ServiceHandler`.

Le bundle local `patches-1.0.0.mpp` utilisé pour ces contrôles n'est pas la release publique `v1.0.0` : cette dernière ne contient ni le correctif de synchronisation ni le nouveau sous-menu. Il faut donc sélectionner le `.mpp` construit depuis la révision voulue, sans se fier au seul numéro local.

Une exécution précédente avec un heap de 3 Go avait été tuée avec le code 137 pendant la dernière vérification APK, après signature. Après inspection de l'étape et de la mémoire, l'exécution finale avec 2 Go a abouti normalement ; seul cet artefact final est utilisé pour les résultats ci-dessus.

Aucun test de cette révision n'a été effectué sur émulateur ou appareil physique. Le lancement de cet APK, le nouveau sous-menu et ses neuf interrupteurs, les actions globales, le login réel, les achats éventuels, le basculement runtime, la sauvegarde/restauration cloud avec root mount et la synchronisation Watch restent à valider sur appareil. La ligne de paramètres avait été confirmée dans une itération antérieure, ce qui ne valide pas l'APK final. Aucun APK, cache, SDK ou artefact de build n'est destiné à être commité.
