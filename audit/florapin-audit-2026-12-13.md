# FloraPin — Contre-audit du 13 décembre 2026

**Décision recommandée — poursuivre le test fermé et différer l’ouverture publique.** Deux mécanismes peuvent confondre des observations distinctes. Les corriger et démontrer la conservation des données sur deux installations est prioritaire, même si Google ouvre la production.

Ce rapport complète [l’audit initial](florapin-prelaunch-audit.md). Le décompte historique de 44 cases cochées sur 51 décrit les travaux du 10 décembre. Il ne mesure ni les risques nouveaux ni la conformité du déploiement actuel.

## Suivi des corrections locales du 13 décembre

**Sauvegarde hors site (C8).** Le [service dédié](../deploy/backup/README.md)
a été testé avec Restic et rclone sur un dépôt local isolé. Les quatre objets
fictifs et leurs références ont été restaurés dans une base et un bucket distincts.
Le service a été installé sur le VPS par le réseau local. Le démarrage du
conteneur, les permissions et la résolution de PostgreSQL et MinIO ont été
vérifiés sans redémarrage de l’application. Le minuteur reste désactivé.
*Mise à jour du 18 décembre 2026.* Sur le VPS, `/florapin` a été exclu du
montage partagé `/data/googleDrive` (`--filter "- /florapin/**" --filter "- /florapin"`
dans `rclone-gdrive.service`, laissant `valou` intact) et monté séparément sur
`/data/googleDrive-florapin` via `rclone-gdrive-florapin.service` en `0700`
(`--allow-other --default-permissions --umask 077`, cache dédié
`/data/.rclone-cache-florapin`). L’accès est vérifié autorisé pour `meow-server`
et `root`, et refusé pour `valou`, `leo`, `paco` et `camera-tapo`. Contrainte
relevée : Docker Snap isole son espace de montage et voit un `tmpfs` vide à la
place du montage `fuse.rclone`. La version adaptée de `deploy/backup/` est
déployée sur le VPS : `bin/restic` tourne sur l’hôte avec garde-fou `findmnt`
(`fuse.rclone`) et contrôle de mode (`0700`), `export.py` reste isolé dans le
conteneur sans accès à la clé, et `florapin-backup.timer` reste désactivé.
Restent à faire : saisir le mot de passe Restic hors chat (copie hors VPS et
hors Drive), initialiser le dépôt, vérifier une première sauvegarde chiffrée
sur l’interface Drive et un essai de restauration, revoir la politique de
confidentialité et les durées de conservation, puis activer le minuteur.

Les constats et sorties de simulation plus bas décrivent l’état **avant correction**. Les corrections suivantes sont présentes dans les sources locales. Le serveur public et les versions déjà installées n’ont pas été modifiés.

| Point | État après modification | À confirmer |
|---|---|---|
| S1 et S2 | Room 20 conserve les anciennes clés et attribue un UUID aux nouvelles captures. Le backend sépare deux réutilisations d’un numéro à des dates différentes. La synchronisation ne supprime plus de fiche par date et interrompt une association ambiguë. | Livrer le backend avant le client. Vérifier deux installations physiques et une reprise après perte de réponse. Deux anciens clients ayant envoyé le même numéro à la même milliseconde restent impossibles à distinguer par ces seuls champs. |
| S3 | Curseur PostgreSQL calculé avant lecture, inclusif. Test réussi avec une transaction concurrente réelle validée après le premier delta. | Surveiller la taille des deltas en présence de transactions longues. |
| S4 à S6 | File persistante par compte pour les médias incomplets, relecture des URL, cache par contenu, mise à jour des photos secondaires et suppression des tags vides après déchiffrement. Tests de régression ajoutés. | Essai de coupure, restauration, retouche puis export ZIP sur deux appareils avec photos chiffrées. |
| W1 et W2 | Les deux pages sont distinctes dans le build local. Le [contrôle de version](../deploy/README.md#déploiement-automatisé-deploysh) retrouve la 1.26.0 (44) en Alpha. | Déployer sur demande, vérifier les liens web et l’API publique. Le statut du workflow ne garantit pas la fin de l’examen Google. |
| Dépendances | Les deux audits npm, complets et hors développement, ne signalent plus d’alerte pour les deux projets. Compilation Astro et optimisation SVG testées avec la surcharge de css-what. | Retirer la surcharge quand la chaîne Astro intègre la version corrigée. |

Validation des correctifs effectuée localement avec 428 tests JVM debug, 23 tests ciblés sur émulateur API 36.1 (dont migrations depuis les schémas 1 et 12), 316 tests unitaires backend et 12 tests d’intégration. Les huit pages Astro ont été générées. Les résultats release du rapport initial sont antérieurs à ces changements.

## Périmètre et méthode

- Arbre de travail `feat/avis-utilisateur`, base `8849ae9`, Android 1.27.0 (46), y compris les modifications locales en cours sur la galerie, les partages, les photos et le contact. Le code a évolué pendant les contrôles. Les résultats se rapportent aux exécutions indiquées.
- Comparaison avec la [version Play](https://play.google.com/console/u/1/developers/7089481223548795139/app/4973554869425244179/releases/overview), le site et l’API publics. La 1.26.0 (44) est active en Alpha depuis le 11 décembre, la 1.25.0 (40) est inactive. Le journal local indique une diffusion distincte de la 1.27.0 sur Pieuvre Hub le 12 décembre.
- Relecture ciblée Android, NestJS, SQL, déploiement et site. Tests locaux, deux simulations sur les services NestJS compilés avec dépôts en mémoire, lectures HTTPS sans compte ni code de récupération. Aucun envoi de données de test au serveur public. Aucune perte réelle chez un utilisateur n’est établie.
- **P0** — risque de destruction ou de confusion de données à lever avant diffusion élargie. **P1** — défaut fonctionnel à traiter avant ouverture. **P2** — suivi de qualité. Les conditions externes sont suivies séparément.

## Risques de conservation des données

### P0 · S1 — Deux appareils peuvent utiliser la même identité de capture

**Reproduit côté service avec des données fictives.** L’[identifiant Room](../app/src/main/java/com/florapin/app/data/FlowerEntity.kt#L23) est un compteur local. Les deux chemins de [création Android](../app/src/main/java/com/florapin/app/data/FlowerMappers.kt#L33) envoient sa valeur décimale, y compris [avec chiffrement](../app/src/main/java/com/florapin/app/data/FlowerMappers.kt#L82). Le [push](../backend/src/sync/sync.service.ts#L69) l’utilise comme identifiant client unique [par propriétaire](../backend/db/schema.sql#L247).

Dans la simulation, la fiche A du 10 décembre avait l’identifiant client `1`. Une autre capture du 11 décembre, même compte et même numéro local, a reçu l’identifiant serveur de A, la date de A et sa destination d’envoi. Le [service de création](../backend/src/flowers/flowers.service.ts#L149) interprète le second envoi comme une reprise. Le [client](../app/src/main/java/com/florapin/app/sync/SyncEngine.kt#L90) peut ensuite purger une ligne locale distincte ou envoyer la nouvelle image sur [la fiche existante](../backend/src/flowers/flowers.service.ts#L223). La simulation s’est arrêtée avant tout transfert d’image.

**Correction et recette.** Persister un UUID par capture dès sa création hors ligne. Conserver la même clé lors des reprises. Le [contrat](../backend/src/sync/dto/sync.dto.ts#L16) accepte déjà une chaîne. Prévoir une transition pour les anciens numéros et les requêtes déjà parties sans accusé de réception. En cas d’identité ambiguë, conserver les fichiers et signaler le conflit. Tester deux bases vierges avec le même compte, deux créations hors ligne, l’envoi dans les deux ordres, une réponse perdue et une réinstallation. Vérifier deux fiches, deux photos lisibles et aucun doublon après reprise.

### P0 · S2 — Une date identique peut déclencher une suppression distante

**Reproduit avec le moteur Android et une API simulée.** Deux fiches A et B de même date mais avec des identifiants et des URL distincts ont laissé une seule ligne locale et déclenché un appel de suppression de B. Le [DAO](../app/src/main/java/com/florapin/app/data/FlowerDao.kt#L65) recherche une fiche locale active avec fichier à la même milliseconde. Si elle a un autre identifiant serveur, le [pull](../app/src/main/java/com/florapin/app/sync/SyncEngine.kt#L209) demande la suppression de la fiche distante reçue. Aucune comparaison des images ni des identités de capture. Avec la restauration actuelle, la première fiche téléchargée avec succès peut déjà satisfaire ce critère au passage de la suivante.

**Correction et recette.** Retirer la suppression automatique fondée sur la date. Réconcilier par une identité stable, conserver les deux en cas de doute. Injecter deux fiches distinctes de même `takenAt` et deux contenus différents dans un test local, avec puis sans fichier en cache. Attendre deux lignes et zéro appel de suppression. Conserver également les tests de reprise après réponse perdue.

### P1 · S3 — Une modification concurrente peut échapper aux synchronisations suivantes

**Reproduit en mémoire.** Le [service de synchronisation](../backend/src/sync/sync.service.ts#L38) lit les changements, puis les suppressions, puis fixe `serverTime`. Android [enregistre ce curseur](../app/src/main/java/com/florapin/app/sync/SyncEngine.kt#L223). Une création insérée après la première lecture et horodatée à la valeur du curseur a donné zéro résultat sur deux appels consécutifs. Le filtre strict `MoreThan` l’exclut au second passage. Elle reste sur le serveur et peut réapparaître après une nouvelle modification ou une restauration complète.

**Correction et recette.** Garantir une borne de lecture cohérente en base, avec reprise idempotente couvrant aussi les transactions validées tardivement et les égalités d’horodatage. Tester sur Postgres deux transactions entrelacées, pour création, édition et suppression. Contrôler aussi les suppressions pendant une première restauration sans curseur.

### P1 · S4 — Une restauration peut rester incomplète après une coupure

**Reproduit avec deux synchronisations entrantes simulées.** Après un échec de téléchargement, le second delta vide a laissé le chemin vide. Une seule tentative au total. [ImageCacher](../app/src/main/java/com/florapin/app/sync/ImageCacher.kt#L35) renvoie `null` en cas d’erreur. Le [pull](../app/src/main/java/com/florapin/app/sync/SyncEngine.kt#L218) conserve alors une URL présignée, termine la progression et avance le curseur. Le [test actuel](../app/src/test/java/com/florapin/app/sync/SyncEngineTest.kt#L411) vérifie ce repli. Sans nouveau changement distant, la fiche n’est plus renvoyée par le delta. L’[export ZIP](../app/src/main/java/com/florapin/app/data/backup/BackupExporter.kt#L72) n’embarque que les fichiers présents. Une fiche visible ne garantit donc pas une photo disponible hors ligne ou dans le ZIP.

**Correction et recette.** Suivre durablement les téléchargements manquants par compte, renouveler les URL et détailler les échecs dans le bilan. Interrompre le transfert de la deuxième photo sur trois, relancer sans modifier la fiche, couper le réseau et vérifier les trois fichiers puis leur présence dans l’archive.

### P1 · S5 — Une image remplacée reste ancienne sur un autre appareil

**Reproduit avec deux versions simulées de la même fiche.** Après réception de la seconde URL et d’une date de modification plus récente, le moteur a conservé le premier chemin sans rappeler le téléchargeur. [Enregistrer une retouche](../app/src/main/java/com/florapin/app/detail/GalleryPhotoEnhancement.kt#L104) programme son envoi pour une fiche déjà synchronisée. Le serveur change la clé de l’image. À réception, [la fusion](../app/src/main/java/com/florapin/app/data/FlowerMappers.kt#L163) conserve le chemin existant et [le téléchargement](../app/src/main/java/com/florapin/app/sync/SyncEngine.kt#L229) s’arrête si ce chemin est renseigné. Même stratégie pour les [photos supplémentaires](../app/src/main/java/com/florapin/app/sync/PhotoSyncEngine.kt#L163). [L’affichage](../app/src/main/java/com/florapin/app/data/FlowerEntity.kt#L135) donne priorité à ce fichier. Le cache réutilise aussi tout fichier non vide du même identifiant.

**Correction et recette.** Transmettre une révision stable du média, indépendante du renouvellement de signature de l’URL. Mettre à jour fichier et miniature ensemble après téléchargement vérifié, sans écraser une édition locale en attente. Sur deux appareils, remplacer successivement la couverture et une image secondaire, synchroniser puis comparer hors ligne. Vérifier également l’absence de nouveau transfert si seule la signature change.

### P1 · S6 — La suppression du dernier tag ne se propage pas correctement

**Reproduit avec le moteur Android.** Après réception de la liste vide, la ligne locale portait encore le tag « iris ». Le [décodeur](../app/src/main/java/com/florapin/app/crypto/FlowerCryptoMapper.kt#L122) peut renvoyer une liste vide légitime. Lors d’une mise à jour, [la fusion](../app/src/main/java/com/florapin/app/data/FlowerMappers.kt#L180) remplace toute liste vide par les anciens tags locaux. Un second appareil peut donc continuer à trouver la fiche sous un tag retiré puis le renvoyer lors de sa prochaine édition.

**Correction et recette.** Distinguer une liste explicitement vidée d’une donnée absente ou indéchiffrable. Tester une fiche avec un seul tag, le supprimer sur A, synchroniser B, éditer une note sur B et vérifier que le tag ne revient sur aucun appareil. Couvrir les fiches historiques et chiffrées.

## Publication et exploitation

| Priorité | Observation vérifiée le 13 décembre | Condition de clôture |
|---|---|---|
| P1 · W1 | [Réinitialisation](https://florapin.pattounecorp.ovh/reset) et [confirmation](https://florapin.pattounecorp.ovh/verify) renvoient HTTP 200 avec **exactement le HTML de l’accueil**. L’association de domaine est servie pour `com.florapin.app`. Les pages [reset](../landing/src/pages/reset.astro) et [verify](../landing/src/pages/verify.astro) existent dans le build local. | Après déploiement autorisé, vérifier le bon titre, les états sans code et code invalide, puis un lien de recette avec et sans application installée. Garder la saisie manuelle du code. |
| P1 · W2 | [Accueil](https://florapin.pattounecorp.ovh/) et [API de version](https://florapin.pattounecorp.ovh/api/v1/app-version/android) annoncent 1.25.3 (43 côté API). Les pages légales publiques indiquent encore l’ancien contact. Le [site local](../landing/src/version.json) indique 1.26.0 et le [build Android](../app/build.gradle.kts#L81) 1.27.0. | Définir la version réellement téléchargeable par le public visé. Le [déploiement](../deploy/deploy.sh#L142) reprend la version Gradle et le [client](../app/src/main/java/com/florapin/app/update/AppUpdateChecker.kt#L39) compare les codes. Éviter d’annoncer la 46 aux testeurs Play qui n’ont accès qu’à la 44. Aligner aussi les adresses de contact. |
| P1 · Exploitation | La [santé API](https://florapin.pattounecorp.ovh/api/v1/health), les CGU, les mentions légales, la politique de confidentialité et la page de suppression répondent en HTTPS 200. Le précédent audit reportait la sauvegarde PostgreSQL et MinIO. Aucune restauration récente démontrée ici. | Restaurer la base et les objets d’une même sauvegarde chiffrée dans un environnement isolé. Vérifier les liens fiche, photo, miniature et la lecture par un compte de test. |
| P2 · Dépendances | Le registre npm signale 1 paquet de gravité modérée dans le backend (`protobufjs`) et 4 dans la vitrine (chaîne `astro`, `svgo`, `css-select`, `css-what`), y compris hors développement. Zéro alerte haute ou critique dans ces deux relevés. | Actualiser les verrous de manière contrôlée, puis refaire tests et builds. Ces nombres comptent des paquets. L’exposition en production n’est pas démontrée, notamment pour le site statique. |
| P2 · Photo | Le [retour du 12 décembre](../docs/RETOURS_CLIENTS.md) relève une différence très faible sur une capture floue. Les tests fonctionnels ne mesurent pas la qualité du résultat. | Comparer les modèles sur des originaux représentatifs, en distinguant bruit et flou de bougé. Confirmer le résultat avant remplacement et tester l’export des originaux séparément. |

### Conditions externes

- Le [tableau de bord Play](https://play.google.com/console/u/1/developers/7089481223548795139/app/4973554869425244179/app-dashboard) et la [décision du 10 décembre](https://mail.google.com/mail/u/?authuser=pattounecorp%40gmail.com#all/1a260962c690a551) confirment que la première demande a été examinée. Google exige 14 jours supplémentaires avec au moins 12 testeurs. Le relevé du 13 décembre indique 12 inscrits et 2 jours continus. Nouvelle demande au plus tôt le 24 décembre vers 16 h 33, heure de Paris, sous réserve du compteur Play et de l’activité réelle des testeurs. Aucun accord automatique.
- La [vue de publication](https://play.google.com/console/u/1/developers/7089481223548795139/app/4973554869425244179/publishing) indique une dernière publication le 11 décembre. Vérifier explicitement les réponses « Sécurité des données » et localisation au regard des versions actives. L’état global seul ne permet pas de les valider.
- Maintenir les liens de test fermé jusqu’à ouverture de la fiche publique. Valider les plafonds et alertes MapTiler ainsi que le GPS, la mémoire et les performances sur téléphone réel signé. L’outil local PMTiles ne démontre pas la mise en service des cartes auto-hébergées.

## Contrôles exécutés

| Périmètre | Contrôle local | Résultat |
|---|---|---|
| Android release | `testReleaseUnitTest lintRelease` | 424 tests réussis, 72 suites, aucun ignoré. Lint sans erreur, 127 avertissements et une suggestion. |
| Android debug | `lint testDebugUnitTest assembleDebugAndroidTest assembleDebug` | 424 tests réussis, 72 suites, aucun ignoré. Les deux APK ont été générés. Lint sans erreur, 127 avertissements et une suggestion. |
| Backend | `npm run lint`, `npm run build`, `npm test -- --runInBand` | ESLint et compilation réussis, 313 tests réussis sur 39 suites. |
| Intégration | `npm run test:e2e` | 11 tests réussis avec PostGIS et MinIO dans Docker. |
| Site | Build Astro | 8 pages générées sous Node 22.23.4. Le Node 22.23.2 installé par défaut est refusé par Astro. |
| Dépendances | `npm audit` et `npm audit --omit=dev` | Les quatre commandes remontent les alertes P2 ci-dessus. |

Les commandes Android sont des tâches de `./gradlew` à la racine. Les commandes npm s’exécutent dans `backend/` ou `landing/` avec les dépendances présentes. Les premiers essais debug ont échoué pendant le remaniement de `SharedFeedScreen` puis de `SharedHeaderAction`. Ces références ont changé en cours d’audit. Malgré un incident du cache incrémental Kotlin, la relance complète a abouti. Les résultats debug et release couvrent pour l’essentiel les mêmes tests et ne s’additionnent pas.

### Tests instrumentés sur Android 16

Profil temporaire API 36.1 créé avec les paramètres matériels de `Medium_Phone_API_36.1` et un espace de données vierge. La copie de l’AVD habituel manquait d’espace pour l’installation. Deux démarrages instrumentés sur le profil neuf ont ensuite été interrompus par Android (`BIND APPLICATION ANR`). Les essais par groupes ont permis d’exécuter les 31 tests ciblés. Ces interruptions sous charge justifient un contrôle à froid sur téléphone réel avant de conclure à un défaut de la version distribuée.

| Groupe | Résultat |
|---|---|
| FENet, enregistrement ou abandon de la retouche, comparaison | 11/11 réussis |
| Migrations Room, anciennes bibliothèques, nettoyage de session et préférences de synchronisation | 10/10 réussis après relance |
| Avis en thèmes clair et sombre, capture et navigation sociale | 10/10 réussis à la relance. Au premier passage, le [scénario de la bannière d’identification](../app/src/androidTest/java/com/florapin/app/navigation/SocialNavigationTest.kt#L67) n’a trouvé aucune hiérarchie Compose. Il a ensuite réussi seul puis avec les neuf autres tests. |

### Rejouer les quatre observations Android

Une sonde JVM temporaire chargée par Gradle hors du dépôt a utilisé le véritable moteur Android et les doubles de [SyncEngineTest](../app/src/test/java/com/florapin/app/sync/SyncEngineTest.kt). Elle vérifiait la présence des anomalies. Elle est distincte des 424 tests du projet. Les opérations ci-dessous utilisent des chemins fictifs, sans accès réseau.

1. Reprendre [le test de restauration progressive](../app/src/test/java/com/florapin/app/sync/SyncEngineTest.kt#L353). Créer B par copie de A en changeant uniquement son identifiant et son URL. Donner à A le tag « iris ». Renvoyer `/$id` depuis le cache simulé et relever les identifiants transmis à `FakeFlowersApi.delete`. Le premier appel à `pull()` a laissé une ligne et demandé la suppression de B (S2).
2. Pour A, renvoyer une URL différente, une date de modification plus récente et une liste vide de tags. Après le second `pull()`, un seul appel au cache au total, chemin `/a` inchangé (S5) et tag « iris » conservé (S6).
3. Avec un autre DAO vierge, renvoyer A et faire échouer le cache avec `null`. Au second appel, renvoyer une liste vide. Une seule tentative sur les deux appels, chemin final vide (S4).

### Rejouer les deux simulations de service

Dans `backend/`, après `npm run build`, exécuter ce JavaScript avec Node.js depuis ce répertoire. Les classes de service sont celles du build. Les lectures, le stockage et la sérialisation des fiches sont simulés. Ce contrôle isole le comportement observé et ne remplace pas un test de concurrence PostgreSQL ou un essai chiffré sur deux appareils.

```js
const { SyncService } = require('./dist/sync/sync.service')
const { FlowersService } = require('./dist/flowers/flowers.service')

async function simulate() {
  const a = { ownerId: 'test', id: 'A', clientId: '1', imageKey: 'image-A',
    takenAt: '2026-12-10T10:00:00Z' }
  const flowers = Object.assign(Object.create(FlowersService.prototype), {
    flowers: { findOne: async ({ where }) =>
      a.ownerId === where.ownerId && a.clientId === where.clientId ? a : null },
    storage: { presignUpload: async key => ({ key }) },
    toResponse: async row => row
  })
  const push = new SyncService(null, flowers)
  const [b] = await push.push('test', [{ localId: '1', takenAt: '2026-12-11T11:00:00Z' }])
  console.log(b.flower.id, b.flower.takenAt, b.upload.key)

  let inserted
  const pull = new SyncService({
    find: async ({ where, withDeleted }) => {
      if (withDeleted) return []
      const rows = inserted && inserted.updatedAt > where.updatedAt.value ? [inserted] : []
      if (!inserted) inserted = { id: 'B', updatedAt: new Date() }
      return rows
    }
  }, { toResponseMany: async rows => rows })
  const first = await pull.pull('test', new Date(0))
  const second = await pull.pull('test', new Date(first.serverTime))
  console.log(first.flowers.length, second.flowers.length)
}
simulate().catch(error => { console.error(error.message); process.exitCode = 1 })
```

Sortie observée le 13 décembre, avec la cible fictive de A et deux listes vides pour B.

```text
A 2026-12-10T10:00:00Z image-A
0 0
```

## Ordre de traitement proposé

1. Empêcher toute suppression ou réaffectation ambiguë (S1 et S2), puis prouver la restauration des sauvegardes. Inclure les versions Android déjà installées dans la transition.
2. Fermer les écarts de synchronisation S3 à S6 avec tests de non-régression et essais sur deux installations. Vérifier les fichiers hors ligne et le ZIP, en plus de l’état affiché.
3. Vérifier les pages et la version réellement servies après déploiement autorisé, traiter les dépendances, terminer la recette physique et les déclarations Play. Documenter les usages et les retours du test fermé avant une nouvelle demande.

Hors vérification directe dans cette passe — appareil physique signé, accès système au VPS, restauration réelle des sauvegardes serveur, paramètres du compte MapTiler, nouvelle recette de modération en production et contenu détaillé des déclarations Google. Les tests de décembre déjà consignés dans le rapport initial restent historiques.
