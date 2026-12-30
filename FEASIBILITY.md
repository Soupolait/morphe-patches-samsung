# Étude de faisabilité — patchs runtime Samsung Health

## Périmètre retenu

- Bundle local **1.9.0**, cible initiale **Samsung Health 7.1.4.003**, téléphone uniquement.
- Fork de travail : `Soupolait/morphe-patches-samsung` ; ne pas pousser vers `bigyank/morphe-patches-samsung`.
- Toutes les fonctions patchées ont un interrupteur persistant dans **Paramètres → Patchs Morphe**.
- Les promotions et la collecte sont traitées sur les **surfaces identifiées dans cet APK**, sans garantie sur les formats futurs ou tous les contenus pilotés par serveur.
- La synchronisation Watch4/7 n'est pas déclarée corrigée. Le montage root est une piste étayée pour les contrôles PackageManager identifiés, à valider sur le téléphone et la montre.

La révision 1.9.0 est validée sur ordinateur, pas encore sur appareil. Les captures fournies pour la révision précédente montraient l'absence de l'entrée Morphe et la présence du menu **Promotions** ; elles ont servi de rapports de bug, pas de validation de la nouvelle révision.

## Constats sur l'APK stock

L'APK 7.1.4.003 contient 70 967 classes, 385 576 méthodes et 9 DEX. Son paquet est `com.sec.android.app.shealth`, avec `minSdk 29` et `targetSdk 36`.

### Entrée « Patchs Morphe » absente

L'écran photographié est cohérent avec `HomeSettingsMainActivity`, dont le constructeur de liste est `A1()`. L'ancienne injection était pourtant présente statiquement, ce qui démontrait qu'une simple présence d'appel ne prouvait pas son exécutabilité :

- dans `onCreate()`, le registre physique de `p0` est réutilisé pour des vues Samsung avant le retour final ;
- à la fin de `A1()`, ce registre est réutilisé pour contenir la `ArrayList` des paramètres.

Un appel injecté à ces retours pouvait donc recevoir le mauvais type au lieu de l'`Activity`. La révision 1.9.0 supprime le hook `onCreate` et le bouton flottant. Elle injecte `MorpheSettings.createItem(Activity)` comme première instruction de `A1()`, où `p0` est encore l'activité, puis ajoute une vraie ligne à la liste avant les lignes Samsung. Le vérificateur impose cette position et les huit instructions du préfixe pour empêcher une régression.

La distribution peut également expliquer un ancien comportement : `patches-bundle.json` référençait encore la release amont 1.8.0. Le bundle local porte maintenant la version 1.9.0 afin d'éviter une collision de cache avec cette release. Tant qu'une release 1.9.0 du fork n'est pas publiée, il faut sélectionner le `.mpp` construit depuis cette révision plutôt que supposer que « Add to Morphe » la contient.

### Promotion de la page d'accueil — issue #6

L'ancien patch interceptait uniquement `PromotionDiscoverCardViewModel.q`. Ce stub laissait le LiveData dans l'état `UNDEFINED` et ne masquait pas explicitement `PromotionDiscoverCardView`. Après un rafraîchissement ou une réinflation, la vue pouvait donc réapparaître.

L'APK contient également :

- le fragment `home/promotion`, ses requêtes, réponses et messages push ;
- les activités d'onglet et de détail des promotions ;
- les cartes Discover+, la carte Calm Premium et les cartes/liens de coupons GoodRx/1mg ;
- le menu du tableau de bord dans `DashboardFragment`.

Pour le menu, `DashboardCommonMenuHelper$DashboardMenu` contient la clé `menu_promotions`, et `Lz9n;->onClick` journalise `Promotion is clicked`. Surtout, `DashboardFragment.C0(Menu, MenuInflater)` gonfle le menu et `onPrepareOptionsMenu(Menu)` applique sa visibilité avec l'identifiant `0x7f0a10db` (`2131366107`). Bloquer uniquement le clic laisserait donc l'entrée visible.

La révision 1.9.0 remplace les cinq appels `MenuItem.setVisible` de ces deux méthodes par une passerelle Morphe et applique une dernière mise à jour après `invoke-super`. La passerelle mémorise la visibilité demandée par Samsung, masque l'entrée lorsque l'option est active et la restaure sinon. Les autres entrées du menu sont transmises sans changement à Android. La même option **Masquer les promotions (cartes et menu)** contrôle les cartes et cette entrée, avec effet à chaud.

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
- `MorpheSettings` : ligne programmatique **Patchs Morphe** et dialogue à neuf interrupteurs, sans activité ni layout Samsung décodé.

La ligne utilise un proxy dynamique pour l'interface interne `bnx`, enveloppé dans `jnx` par le bytecode. Ses méthodes fournissent la vue, la visibilité et `SettingType.ITEM` attendus par l'adaptateur Samsung. Les préférences sont dans `app.bigyank.morphe.preferences`. Toutes les options sont activées par défaut. Knox et le compte Samsung peuvent nécessiter un redémarrage ; les vues et l'entrée de menu restaurent leur visibilité stock lorsqu'on désactive le blocage.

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
| Promotions | 1 chemin de chargement, 8 groupes de vues, 8 chemins Home, 4 activités, 2 points d'entrée et 6 hooks de menu |
| Atlas | 2 chemins : constructeur d'URL et sender DLS |
| DiagMon | 3 writers conditionnels |
| Health/UEP | post, queue, URL et `SyncTelemetryWorker.checkConsent` |
| Firebase | `logToScion`, `logToFirelog`, export BigQuery |
| OpenTelemetry/BWell | retour conditionnel du singleton no-op |
| Partage Health | 5 résultats dans 3 écrans |
| Paramètres | 9 clés runtime et `createItem` en première instruction de `A1()` ; aucun hook `onCreate` |

Limites explicites :

- cela ne bloque pas tous les chemins IA, localisation ou personnalisation ;
- Firebase Messaging Analytics est ciblé, pas tout le SDK Firebase ;
- il ne s'agit pas d'un pare-feu et cela ne bloque pas la télémétrie des autres applications Samsung ;
- les futurs formats publicitaires et les contenus de pages web restent hors garantie ;
- les anciennes versions conservent un repli silencieux lorsqu'une ancre a changé, mais elles ne sont pas validées pour cette révision.

## Preuves de validation desktop/statique

Les commandes ont été exécutées séquentiellement avec JDK 21, Morphe Desktop 2.9.0 et le SDK Android local :

1. `python3 -m unittest discover -s scripts/tests` — **34 tests OK**.
2. `./gradlew :patches:buildAndroid generatePatchesList` — **BUILD SUCCESSFUL**, bundle `patches-1.9.0.mpp`.
3. `scripts/preflight_fingerprints.py` sur l'APK stock — **PASS**, tous les contrôles durs OK.
4. Morphe Desktop avec `java -Xmx2g` sur l'APK stock — **7 patchs appliqués**, 77 classes modifiées, terminé en **60,2 s avec le code 0**.
5. Vérification Morphe/SDK — **11 DEX validés avec dexdump/d8**, hiérarchie inter-DEX validée, APK signé puis vérification APK SDK terminée. `apksigner verify` confirme également la **signature v2 Morphe**.
6. `scripts/verify_patched.py` sur cet APK final — **PASS** : paramètres à l'entrée de `A1()`, 5 passerelles de menu, aucun `setVisible` stock restant dans ces méthodes, mise à jour après `invoke-super`, et tous les gardes historiques.

Une exécution précédente avec un heap de 3 Go avait été tuée avec le code 137 pendant la dernière vérification APK, après signature. Après inspection de l'étape et de la mémoire, l'exécution finale avec 2 Go a abouti normalement ; seul cet artefact final est utilisé pour les résultats ci-dessus.

Aucun test de la révision 1.9.0 n'a été effectué sur émulateur ou appareil physique. Le lancement, l'affichage réel de la ligne, le login, les achats éventuels, le basculement runtime, la restauration cloud et la synchronisation Watch restent à valider sur appareil. Aucun APK, cache, SDK ou artefact de build n'est destiné à être commité.
