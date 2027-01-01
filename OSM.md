# OpenStreetMap dans Samsung Health

## Périmètre

Le patch **OpenStreetMap maps** cible Samsung Health **7.1.4.003**, téléphone uniquement. Il s'agit du huitième patch de la révision et de la treizième preference runtime : `open_street_map`, dans `app.bigyank.morphe.preferences`, activée par défaut comme les autres options.

L'implémentation reste **DEX/extension-only**. Elle n'ajoute ni `resourcePatch`, ni décodage de ressources, ni activité, ni entrée de manifeste, ni layout. L'APK stock reste nécessaire pour construire le patch ; aucun APK, cache, SDK ou artefact de build n'est à committer.

## Architecture

Les cartes Samsung utilisent le SDK Google Maps intégré, pas une simple URL Google Maps ou un intent `geo:`. Le patch ne redirige donc pas un lien externe : il enveloppe la vue stock dans un `FrameLayout`, conserve cette vue pour son cycle de vie et place au-dessus une `WebView` opaque contenant Leaflet 1.9.4.

- `SupportMapFragment.onCreateView` capture le fragment à l'entrée avec `beginMapView`, puis enveloppe la vue réellement retournée avec `wrapMapView`. La capture à l'entrée est nécessaire car la méthode stock réutilise physiquement `p0`/`v0` comme registre scratch.
- `SupportMapFragment.onDestroyView` libère la WebView et la session associée.
- `MapView.onCreate` couvre les vues directes. Cet APK R8 ne contient plus `MapView.onDestroy` : un listener de changement d’attachement libère la WebView à la détache et la recrée à la réattache, sans supprimer les overlays conservés.
- Les callbacks concrets `onMapReady(GoogleMap)` associent la carte Google à sa session. Quatorze callbacks ont été trouvés et hookés dans cet APK.
- `GoogleMap.addPolyline`, `addMarker`, `addCircle` et `clear` capturent les options Samsung par réflexion et conservent le comportement stock. Les points, couleurs, largeurs, titres, snippets et cercles sont ensuite rendus dans Leaflet.
- `GoogleMap.setMapType` passe par `resolveMapType`. Le type Google précédent est mémorisé, le type `0` (`MAP_TYPE_NONE`) est appliqué seulement lorsque la WebView OSM est utilisable, et l'ancien type est restauré lorsque l'option est désactivée ou que Leaflet échoue.
- Les deux surcharges de `GoogleMap.snapshot` sont court-circuitées pendant l'affichage OSM. Cela évite que Daily Activity remplace le fragment interactif par un bitmap Google. Les appelants qui attendent absolument un callback de snapshot peuvent donc être affectés.
- Les overlays sont mis en file jusqu'à `onPageFinished`, puis conservés lorsque OSM est désactivé. Une bascule à chaud ne nécessite normalement pas de recharger l'écran. `GoogleMap.clear()` efface aussi les overlays OSM pour éviter les tracés obsolètes.

Leaflet est chargé depuis :

```text
https://unpkg.com/leaflet@1.9.4/dist/leaflet.css
https://unpkg.com/leaflet@1.9.4/dist/leaflet.js
```

Les tuiles sont demandées à :

```text
https://tile.openstreetmap.org/{z}/{x}/{y}.png
```

L'attribution **© OpenStreetMap contributors** est affichée dans la carte. Le contenu mixte est bloqué, l'accès aux fichiers et aux content providers est désactivé, et le DOM storage n'est pas activé.

## Réseau et confidentialité

Une connexion réseau est indispensable : il n'y a pas de tuiles embarquées ni de cache hors ligne implémenté. Les destinataires supplémentaires sont :

- **unpkg.com**, qui reçoit les requêtes CSS/JavaScript Leaflet et l'adresse IP du téléphone ; les ressources relatives de Leaflet, notamment les images de marqueurs, peuvent également venir de ce CDN ;
- **tile.openstreetmap.org**, qui reçoit les requêtes de tuiles, donc l'adresse IP, le zoom et les coordonnées de la zone affichée. Les tracés GPS sont rendus localement dans la WebView, mais la zone demandée peut révéler une position approximative ;
- **Android System WebView** et son stack réseau, qui effectuent réellement ces requêtes.

Le SDK Google Maps et la vue stock restent présents pour préserver le cycle de vie Samsung. Le patch masque leurs tuiles sur les chemins hookés, mais **ne supprime pas le SDK et ne garantit pas l'arrêt de tout trafic Google**, notamment pendant l'initialisation ou sur un chemin non couvert. Le script Leaflet distant s'exécute dans la même page que les overlays : il n'y a pas d'envoi volontaire des tracés à unpkg, mais ce CDN reste une dépendance de confiance. Une version auto-hébergée de Leaflet serait nécessaire pour supprimer cette dépendance, et n'est pas implémentée ici.

En cas d'échec de la WebView, du document principal ou du chargement Leaflet, le runtime journalise avec `Logger("SamsungHealth")`, masque la WebView et restaure la carte stock. Une nouvelle activation après un échec recrée la WebView. Ces mécanismes sont statiquement présents, mais leur comportement réseau réel n'a pas été testé.

## Limites fonctionnelles

- Les polylignes, marqueurs et cercles capturés sont couverts ; les ground overlays, icônes personnalisées, suppressions individuelles d’overlays et tous les gestes/listeners propre à Samsung ne sont pas nécessairement reproduits.
- La position caméra Google, le mode « ma position », les déplacements en direct et certains contrôles de zoom ne sont pas automatiquement synchronisés. Sans overlay à cadrage, Leaflet peut afficher sa vue initiale.
- Les clics de marqueurs Leaflet et les popups ne conservent pas nécessairement les actions métier Samsung.
- La sélection de session utilise un repli `currentSession` pour certains callbacks obfusqués. Sur un écran contenant plusieurs cartes simultanées, l'association peut être ambiguë et doit être validée sur appareil.
- Les snapshots Google sont ignorés pendant OSM ; une fonctionnalité qui attend ce callback peut rester en attente.
- Les ancres non trouvées sur une autre version sont ignorées avec un journal. Seule la version 7.1.4.003 a été analysée et vérifiée statiquement.

## Correctif suite au logcat

Le logcat fourni contient deux échecs identiques dans `SupportMapFragment.onCreateView` : `NullPointerException: Layout parameters cannot be null` à `OsmMapRuntime.wrapMapViewInternal`, appel de `View.setLayoutParams` avec les paramètres nuls de la vue Google. Le runtime retombait alors volontairement sur la carte stock, ce qui expliquait l'absence de remplacement OSM.

Le wrapper ne transmet plus jamais ces paramètres nuls à `setLayoutParams`. Il conserve les paramètres stock non nuls, laisse le parent générer les siens lors d'un attachement et utilise un `ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)` pour une vue de fragment pas encore attachée. La régression est couverte par un test de source et la lecture du DEX final confirme le branchement avant l'appel Android.

## Vérifications effectuées

Les contrôles suivants ont été exécutés séquentiellement avec JDK 21, `java -Xmx2g` et le SDK local :

1. `python3 -m unittest discover -s scripts/tests` — **52 tests OK**, dont les fixtures OSM positives et négatives et la régression des paramètres nuls.
2. `./gradlew :patches:buildAndroid generatePatchesList` — **BUILD SUCCESSFUL** ; `patches-list.json` contient **8 patches**.
3. `scripts/preflight_fingerprints.py` sur l'APK stock — **PASS**, dont les **20 ancres compte/synchronisation** et l'ancre Général.
4. Morphe Desktop 2.9.0 avec `--verify-with-sdk` — **8 patches appliqués**, **90 classes modifiées**, **11 DEX vérifiés**, signature et vérification APK SDK terminées avec le code 0 en **69,3 s**.
5. `scripts/verify_patched.py` — **PASS** : anciens gardes privacy/account conservés, 13 clés runtime, fragment=3, GoogleMap=7, MapView direct=1, callbacks=14, chaînes OSM et cleanup présents. Le contrôle négatif sur l'APK stock est également **PASS** car le runtime OSM y est absent.
6. Lecture directe du DEX — les appels fragment utilisent bien `beginMapView` à l'entrée et `wrapMapView(View)` avant le `return-object`, sans passer deux fois le même registre scratch ; les gardes de snapshot ont des cibles de branche valides.
7. `apksigner verify --verbose` — signature **v2 true**, **1 signataire**.

L'artefact local de validation est `.cache/apks/osm-layout-fix/rebuilt.apk` : **300 251 917 octets**, SHA-256 `483a8aa2ea01fcf7d867fbf035a77bc3ba29a1fcbfc59a248e57cf1e1f0b9161`. Il est ignoré par Git et ne doit pas être commité. Les diffs de disassembly des classes compte/synchronisation listées dans `FEASIBILITY.md` sont vides entre le stock et cet artefact.

Ces résultats sont **desktop/statiques uniquement**. Le logcat utilisateur a permis d’identifier et de corriger l’exception de paramètres nuls, mais **aucun retest sur appareil ou émulateur n’a été effectué après ce correctif**. Aucun chargement réel de tuiles, test réseau ou validation du basculement à chaud et du rendu des parcours n’a été réalisé dans le sandbox. Il ne faut donc pas présenter cet APK comme validé sur téléphone.
