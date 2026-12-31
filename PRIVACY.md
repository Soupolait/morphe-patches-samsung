# Confidentialité Samsung Health 7.1.4.003

## Périmètre et méthode

Cette étude porte sur l'APK phone **Samsung Health 7.1.4.003**, par analyse statique des DEX et de quelques classes décompilées avec jadx. Les sauvegardes, la synchronisation Samsung Account et la synchronisation Watch sont **exclues** des flux décrits ci-dessous. Les partages manuels et les fonctionnalités réseau demandées par l'utilisateur ne sont pas assimilés à de la télémétrie.

Trois niveaux de preuve sont distingués :

- **Flux prouvé** : le code lit les données, construit la requête et appelle le réseau ;
- **Schéma identifié** : les champs ou l'endpoint existent, mais leur population dans une exécution précise n'est pas entièrement tracée ;
- **Non confirmé** : la présence d'une URL ou d'un nom de classe ne suffit pas à prouver un envoi.

Aucun capture réseau sur téléphone ou émulateur n'a été réalisée. Les résultats ci-dessous sont donc des preuves statiques, pas une mesure du trafic réellement observé sur un appareil.

## État des lieux des collectes hors sauvegarde

### 1. Health/UEP analytics — flux prouvé

Le pipeline `UepAnalyticsManager` / `UepAnalyticsServer` bufferise des événements puis envoie des lots JSON à :

- `https://analytics-api.samsunghealthanalytics.com` ;
- ses variantes staging et développement.

Les propriétés communes réellement renseignées dans le code incluent :

| Données | Clé UEP |
| :--- | :--- |
| Identifiant utilisateur | `uid` |
| Pays, langue | `cc`, `lc` |
| Modèle, OS, version OS, firmware, version de l'app | `mid`, `os`, `osv`, `fwvs`, `appvs` |
| MCC/MNC SIM/réseau | `mcc`, `mnc` |
| Année de naissance et genre du profil santé | `by`, `gd` |
| Ancienneté d'installation et version initiale | `ed`, `sv` |
| Champs personnalisés et lots de logs | `cfmap`, `logs` |

Les événements peuvent contenir catégorie, canal, source, page et détail de page, section/nom/détails/valeur d'événement, erreurs, champs réservés et horodatage. Le code lit explicitement `BIRTH_DATE` et `GENDER_EXTENDED` dans le profil santé pour renseigner `by` et `gd`.

Des contrôles de fonctionnalité, restriction, région, compte et consentement existent. Ils déterminent si un événement est accepté dans une exécution donnée ; leur présence ne doit pas être interprétée comme un envoi systématique dans tous les états.

**Patch :** `block_health_analytics` bloque conditionnellement le POST, la file, l'URL de base et `SyncTelemetryWorker.checkConsent`.

### 2. Insight et dimensions personnalisées — flux prouvé, contenu variable

`InsightSaLogController` construit des événements à partir de `screenId`, `eventId`, `privacyType` et de dimensions telles que :

- nom de flux, position, canal, identifiant de tracker ;
- type de conseil, titre/texte/label de bouton ;
- titre de service, type de message, URL d'action ;
- `pillarId`, `messageName`, `wellnessTipsId` ;
- dimensions conditionnelles `llm` ou `rule`.

Ces événements passent par le gestionnaire de logs Samsung Analytics/service log. Les appels de scripts Insight utilisent aussi `https://insight.samsunghealth.com/v3/` et ses variantes. Les méthodes `saTemplate` et `testSaTemplate` placent leurs paramètres dans les en-têtes ; `insights` et `testInsights` les placent dans la query string.

Les clés `cc`, `shvc`, `lc`, `userGroup`, `os`, `gender` et `ageGroup` apparaissent dans les maps de diagnostic. Leur population dans chaque appel de production n'a pas été entièrement tracée : il s'agit donc d'un **schéma identifié**, pas de la preuve que toutes ces valeurs sont toujours envoyées. Aucune mesure de santé précise n'a été prouvée dans les dimensions personnalisées lues.

**Patch :** `block_health_analytics` bloque aussi les trois URL Insight et les trois points d'entrée du gestionnaire de logs Insight.

### 3. Samsung Health AI / Healix — envoi de données de santé prouvé

Le chemin suivant est entièrement présent dans l'APK :

1. aggregation des données locales dans `UserHealthDataV2` ;
2. conversion en `UserHealthDataV2Contract` puis en `SessionRequestContract.healthData` ;
3. conversion en `SessionRequestDto` ;
4. `POST app/chat/sessions` sur `https://api.samsunghealthai.com/`.

`UserHealthDataV2` contient `metadata`, `daily`, `weekly`, `calendarWeekly`, `monthly`, `phr` et `medication`. L'enum `HealixDataApi` énumère 47 catégories :

- activité, comparaison de pas, âge, antioxydant, informations de base ;
- glycémie, cible glycémique, HbA1c estimée, tension artérielle et cible ;
- composition corporelle, plages/cibles de poids, température corporelle ;
- cycle et métadonnées de cycle ;
- appareil courant, énergie, exercice, score cardiaque ;
- fréquence cardiaque et plage de fréquence cardiaque ;
- localisation, humeur, objectif de pleine conscience, PFI, PHR ;
- sommeil, cible et historiques/session/coaching du sommeil ;
- SpO₂, stress, hydratation, appareils wearables ;
- nutrition et calorie recommandée, niveau d'activité, badges de profil ;
- catégorie Boost, charge vasculaire et métadonnées, conseil de bien-être ;
- médicaments.

Les appels `app/chat/sessions/%s/rollover` et `app/chat/sessions/%s/generate-summary` existent également. Le second accepte `timezone` et `geohash_location`. Le gestionnaire de session lit aussi le nom et l'identifiant du profil ; leur sérialisation exacte dans chaque DTO n'a pas été tracée et n'est donc pas affirmée.

**Patch :** `block_ai_health_data` injecte une `IOException` conditionnelle immédiatement avant les trois appels Retrofit de session, dans leur `try/catch` existant. L'application suit son chemin d'erreur normal. L'assistant AI peut être limité ou indisponible ; les données locales, le compte et la sauvegarde ne sont pas supprimés ni désactivés.

### 4. Localisation précise et météo — flux prouvé vers des tiers

Trois fetchers reçoivent latitude et longitude en `double` et construisent des requêtes vers :

- `api.weather.com` ;
- `api.jp-weathernews.com` ;
- `galaxy.wni.com`.

Ces destinataires sont des **fournisseurs tiers**, pas des serveurs Samsung. Les ressources de l'application indiquent également que des fonctionnalités basées sur la localisation peuvent traiter une géolocalisation précise. La catégorie AI `Location` et le paramètre `geohash_location` constituent d'autres chemins identifiés.

**Patch :** `block_precise_location` bloque les trois `fetchCurrentCondition(D, D, callback)`. Leur méthode publique `fetchWeatherInfo` délègue bien à ces méthodes. Les prévisions météo, autres formulaires de localisation et composants système ne sont pas tous couverts.

### 5. Firebase — mesures et collecte automatique prouvées, trafic total non couvert

Le patch existant et son extension couvrent :

- `MessagingAnalytics.logToScion` ;
- `MessagingAnalytics.logToFirelog` ;
- `deliveryMetricsExportToBigQueryEnabled` ;
- `DataCollectionConfigStorage.readAutoDataCollectionEnabled` ;
- `readManifestDataCollectionEnabled` ;
- `isEnabled`.

**Patch :** `block_firebase_analytics` conditionne ces six méthodes. Cela ne bloque pas tout Firebase : `FirebaseInstallationServiceClient` peut encore créer un identifiant d'installation et demander des jetons, et FCM peut encore fonctionner. Aucune classe `FirebaseAnalytics` n'a été trouvée dans cet APK.

### 6. Atlas, DiagMon et OpenTelemetry/BWell

- **Atlas** : constructeurs d'URL et sender DLS vers `dc.di.atlas.samsung.com`, `regi.di.atlas.samsung.com` et `dls.di.atlas.samsung.com` — bloqués par `block_diagnostics`.
- **DiagMon** : writers utilisant `com.sec.android.log.diagmonagent` — bloqués par `block_diagnostics`.
- **BWell/OpenTelemetry** : endpoints BWell tiers et collecteur OpenTelemetry — la factory existante retourne conditionnellement son singleton sans opération via `block_open_telemetry`.

### 7. Endpoints présents mais envois non confirmés

Des URLs Samsung Knowledge, social/feed, Summary API et consent/accord existent dans le DEX. Leur seule présence ne prouve pas quelles mesures locales sont envoyées, ni dans quel état de consentement. Elles n'ont pas été bloquées indistinctement afin de ne pas casser le compte, la sauvegarde ou des fonctionnalités principales. Le traitement côté serveur, la durée de conservation et les partages ultérieurs ne peuvent pas être déduits de l'APK.

## Réponse à la question « quelles données santé locales sont envoyées à Samsung hors sauvegarde ? »

**Preuve directe la plus large : le subsystem AI/Healix.** Il agrège les 47 catégories listées ci-dessus et place le résultat dans le champ `healthData` de la création de session Samsung Health AI. Cela inclut notamment tension, glycémie, sommeil, fréquence cardiaque, SpO₂, cycle, nutrition et médicaments lorsque ces données existent et que la fonctionnalité est utilisée.

**Autres envois prouvés :** année de naissance et genre vers Health/UEP, identifiants appareil/profil et événements d'utilisation vers UEP/Insight, coordonnées précises vers les fournisseurs météo tiers, et données AI de localisation/geohash selon le parcours.

**Non prouvé :** un envoi général et automatique de toutes les mesures locales vers Summary API ou vers d'autres serveurs Samsung. Il serait incorrect de déduire « toutes les données de santé sont envoyées » à partir de la présence de ces endpoints.

## Réglages ajoutés ou étendus

| Clé | Effet |
| :--- | :--- |
| `block_health_analytics` | Étendu à Insight, en plus de Health/UEP et du worker de télémétrie |
| `block_firebase_analytics` | Étendu à la collecte automatique Firebase |
| `block_ai_health_data` | Nouveau ; bloque les trois appels de session AI/Healix |
| `block_network_logs` | Nouveau ; contourne à chaud l'intercepteur qui journalise en-têtes et corps HTTP |
| `block_precise_location` | Nouveau ; bloque les trois requêtes météo avec coordonnées |

Tous sont activés par défaut comme les autres patchs du fork et peuvent être changés dans **Paramètres → Général → Patchs Morphe**. Les gardes AI et HTTP sont évalués à chaque appel, y compris après création du client Retrofit.

## Tests d'efficacité réalisés

- **47 tests unitaires** : `python3 -m unittest discover -s scripts/tests` — succès.
- **Build** : `:patches:buildAndroid` — `BUILD SUCCESSFUL`.
- **Morphe Desktop 2.9.0**, heap 2 Go, `--verify-with-sdk` : 7 patchs, **73 classes modifiées**, **11 DEX vérifiés**, APK signé, sortie 0 en **58,1 s**.
- Ancres trouvées : Atlas 2, DiagMon 3, Health/UEP 4, Insight 6, Firebase 6, OpenTelemetry 1, AI/Healix 3, journalisation HTTP 1, localisation 3.
- `scripts/verify_patched.py` : **PASS**, dont Insight 6/6, Firebase 6, AI 3/3, HTTP 1 et localisation 3/3 ; les 20 ancres compte/synchronisation restent préservées.
- **Témoin négatif** : l'APK stock est rejeté séparément par les contrôles Insight, Firebase, AI, HTTP et localisation.
- Relecture directe des classes finales : appels runtime, `IOException`, branchement HTTP `proceed` et gardes météo présents.
- `apksigner verify --verbose` : signature **v2 valide**, un signataire.

## Limites et tests restant à faire sur appareil

Ces tests prouvent que les gardes sont présentes et que l'APK stock ne les contient pas. Ils ne prouvent pas l'absence de tout paquet réseau dans une exécution réelle. Il reste à tester sur téléphone :

1. l'ouverture et les erreurs non fatales de l'assistant AI avec `block_ai_health_data` ;
2. l'absence des requêtes AI/Insight/UEP/météo dans un journal VPN ou firewall local ;
3. le basculement à chaud des cinq réglages, y compris après une première utilisation d'AI ;
4. l'absence de corps de requête dans les logs avec `block_network_logs` ;
5. le lancement, le compte Samsung, la sauvegarde, la synchronisation Watch et les autres fonctionnalités avec les réglages actifs.

Aucun « zéro tracking » n'est garanti. Les données déjà envoyées ne sont pas effacées, les traitements côté serveur sont inconnus, et les autres applications Samsung, les services Google/Android, le système et les chemins non identifiés restent hors portée. Les ancres non reconnues sur une autre version font no-op volontairement.
