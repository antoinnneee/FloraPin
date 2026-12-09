# Audit Pré-Lancement Public — FloraPin (`v1.25.0`)

> **Dernière mise à jour** — 10 décembre 2026, contrôle du lot 3 et des prérequis du premier lancement public de la version 1.26.0 (code 44).
> **Références** — Audit initial sur `d053da0`. Suivi sur `main` à `a15e8dc` (`versionCode = 40`, `versionName = "1.25.0"`) et contrôles sur le serveur en service.
> **Périmètre** : Application Android (`app/`), Backend NestJS (`backend/`), Infrastructure VPS (`deploy/`), Vitrine & pages légales (`landing/`), CI/CD & Play Store (`.github/`, `distribution/`).

---

## 1. Verdict Global : **NO-GO (en cours) pour la piste Production**

> [!CAUTION]
> **L’accès à la piste Production reste à obtenir.** Play Console confirme la publication d’un test fermé, le seuil de 12 inscrits et les 14 jours de test. Le bouton « Demander à publier en production » ouvre un questionnaire que Google doit examiner. Restent aussi la mise à jour de la déclaration Sécurité des données, la déclaration de localisation et les validations du lot 3 ci-dessous. Les sauvegardes DB/MinIO sont reportées au lot 4, en attendant le nouveau disque.

### Décisions produit actées

- **Nom de domaine** : `florapin.pattounecorp.ovh` conservé pour la V1 publique (pas de migration DNS).
- **Qualité photo V1** : profil haute qualité (Premium) offert à tous les comptes en V1 (`PREMIUM_FOR_ALL_V1 = true`).
- **Identification automatique (Pl@ntNet)** : **supprimée définitivement** ; l'identification est 100 % collaborative entre amis.
- **Réinitialisation de mot de passe** : demande par email vers `contact@florapin.pattounecorp.ovh` + génération manuelle d'un code à usage unique (48 h) dans la console d'administration en attendant l'envoi SMTP automatique.

### Tableau de bord de santé mesuré

Les résultats Android et QA design reprennent le relevé initial. Les contrôles HTTPS, les audits npm et les vérifications backend et vitrine ont été effectués le 8 décembre 2026.

| Contrôle | Résultat | Commentaire |
|---|---|---|
| **HTTPS public** | **Rétabli** | Le serveur présente le nouveau certificat Let's Encrypt de `florapin.pattounecorp.ovh`, valable jusqu'au **8 mars 2027**. La vitrine, les CGU et la politique de confidentialité renvoient `200`. L'API répond `401` sur `/api/v1/users/me` sans jeton, comme attendu. |
| **Renouvellement TLS** | **Automatisé** | Validation TLS-ALPN-01 réussie sur l'environnement de test Let's Encrypt puis en production. Le timer systemd est actif et sa première exécution a confirmé que le nouveau certificat se trouve encore hors de la fenêtre de renouvellement. |
| **Réinitialisation manuelle** | **Console déployée** | Le panneau est accessible en HTTPS, la route de génération existe dans le conteneur API actif et l'accès aux données d'administration renvoie `401` sans jeton. Restent à tester la génération et l'utilisation d'un code de bout en bout avec un compte de test. |
| **Tests unitaires Android** (`testDebugUnitTest`) | **375 / 375 passés** (62 suites) | 0 échec, 0 erreur (`+2` tests) |
| **Tests Backend** (`npm test` et `npm run test:e2e`) | **285 tests unitaires et 11 tests d'intégration réussis** | PostGIS et MinIO dans Docker, avec transferts réels par URL présignée et opérations de stockage. |
| **Lint et builds** | **Réussis** | ESLint, compilation NestJS et image Docker du backend au relevé précédent. Après le nettoyage, le build Astro sous Windows avec Node 22.23.4 génère les cinq pages restantes. |
| **Audit npm Backend** | **0 alerte** | Au départ, 59 alertes au total, dont 24 sur les dépendances de production. Les deux commandes `npm audit` et `npm audit --omit=dev` passent. |
| **Audit npm Vitrine** | **0 alerte** | Les 13 alertes initiales sont levées après migration vers Astro 7.4.14. Les deux commandes d'audit passent. |
| **Déploiement VPS des corrections npm** | **Vérifié en production le 8 décembre 2026** | Vitrine, pages légales et téléchargement Windows accessibles en HTTPS. API testée avec un compte temporaire. Photos WebP et chiffrées avec leurs miniatures, ainsi que l'ancien PUT JPEG présigné, relus à l'identique. Compte et cinq objets de test supprimés. Le build déployé a généré les six pages présentes au lancement, avant le nettoyage local. |
| **Secrets dans Git** (`git ls-files`) | **Propre** | Aucun `.env`, `.jks`, `keystore.properties` ou `google-services.json` versionné |
| **Hygiène du dépôt** | **Nettoyé et vérifié** | `.codex-remote-attachments/` et `screenshots/` sont ignorés et aucun de leurs fichiers n'est suivi. Le journal de crash JVM a été supprimé. La page du labo et ses 84 images (environ 136 Mo) ont été retirées du dépôt et du VPS. |
| **QA Design existante** (`design-qa.md`) | **Passée** (2/2) | Galerie photo-first + Fiche détail validées (0 P0/P1/P2 ouverts) |

---

## 2. Bloqueurs `CRITIQUE` (No-Go avant soumission Production)

### A. Conformité Google Play, RGPD & Vitrine publique

#### C1. Conformité Google Play UGC — recette clôturée

Le commit `a15e8dc` introduit le signalement, le blocage bilatéral, le traitement des signalements dans la console d'administration et l'acceptation des CGU à l'inscription. La page `/cgu` a été vérifiée sur le site en service. [Changelog technique](../CHANGELOG.md)

✅ **Résolu — Signalement d’une photo partagée validé le 9 décembre 2026** — Antoine a accepté la demande du compte « FloraPin — Test signalement » et signalé la photo partagée « Coquelicot — test de signalement FloraPin » depuis l’application. La première page de la file de modération recense le signalement `a3ae74ad-2fa1-4440-9197-7b55c6f64401` au statut `open`, avec le motif `inappropriate`. L’URL utilisée par « Afficher la photo signalée » renvoie bien l’image WebP (`200`). Le chiffrement de cette photo reste à confirmer. [Console FloraPin](https://florapin.pattounecorp.ovh/api/v1/admin/dashboard)

✅ **Résolu — Blocage testé le 9 décembre 2026** — Antoine confirme avoir testé le blocage d’un utilisateur dans l’application.

✅ **Résolu — CGU validées à l’inscription le 9 décembre 2026** — Antoine confirme la création d’un compte et la validation des CGU sur l’APK 1.25.3 de Pieuvre Hub. L’application exige de cocher la case des conditions d’utilisation et de la politique de confidentialité. L’API d’inscription ne reçoit pas cette acceptation. [Écran d’inscription](../app/src/main/java/com/florapin/app/auth/RegisterScreen.kt) · [Données d’inscription de l’API](../backend/src/auth/dto/auth.dto.ts)

✅ **Résolu — Recette de l’APK signé 1.25.3** — Le SHA-256 de l’APK local correspond au fichier `96` de la version Pieuvre Hub `69` (`versionCode 43`). Sur un émulateur Android 16 (API 36.1) vierge, le formulaire affiche « J’accepte les Conditions d’utilisation et la Politique de confidentialité » sous « Synchronisation cloud ». Une fois les trois champs remplis, « Créer mon compte » reste désactivé tant que la case est décochée, s’active lorsqu’elle est cochée, puis se désactive si on la décoche. Un appui sur le lien des conditions ouvre le navigateur. Le test s’est arrêté avant l’envoi du formulaire.

**Nouveau partage de test E2EE** — Le compte « FloraPin - Test photo chiffree » a partagé « Photo de test E2EE » avec Antoine. La photo et sa miniature ont été relues depuis le serveur et déchiffrées avec la clé de test. L’API a confirmé l’enregistrement de la clé enveloppée pour le destinataire. Identifiant de la photo `cdde1e7b-9b26-4621-95dc-e549ca3f91ed`.

✅ **Résolu — Signalement E2EE validé le 9 décembre 2026** — Antoine a signalé « Photo de test E2EE ». Dans la console, le signalement `f835acfa-bb34-4fdd-8ef9-7a83cc37ebd1` est ouvert, avec une clé divulguée et la mention « Preuve E2EE vérifiée » (`cryptographicallyVerified: true`). L’action « Afficher la photo signalée » renvoie l’image déchiffrée au format WebP (`200`). [Console FloraPin](https://florapin.pattounecorp.ovh/api/v1/admin/dashboard)

✅ **Résolu — Traitement en console** — Le signalement initial du coquelicot apparaît au statut résolu. La clé divulguée, le cas échéant, est supprimée lors de la résolution.

✅ **Résolu — Blocage bilatéral validé le 9 décembre 2026** — En complément du test manuel dans l’application, deux comptes de recette ont exercé l’API publique de FloraPin avec leurs propres photos chiffrées. Les partages ciblés et les partages à tous les amis figuraient dans le fil et dans « Partagées » avant le blocage. Après blocage, ils disparaissaient pour les deux comptes. Les nouvelles demandes d’amitié par identifiant, les invitations de groupe, les commentaires et les réactions étaient refusés, et les profils amis devenaient inaccessibles. Les mêmes contrôles ont réussi en inversant le compte qui bloque. Après déblocage et réacceptation de l’amitié, les anciens partages ciblés et les anciennes clés destinataires restaient révoqués. Les deux comptes de recette ont été supprimés.

---

#### C2. 🟡 Politique de confidentialité RGPD / LCEN — **Déployé et vérifié en HTTPS** *(reste uniquement la fiche Play Console)*
- **✅ Toutes les dépendances Google retirées (Firebase, polices, géocodage, localisation et mises à jour in-app)** : **FCM** (remplacé par `NotificationPollWorker`), **Firebase Crashlytics** (remplacé par le diagnostic opt-in `ProfileDiagnostics` → `POST /api/v1/diagnostics/logs`), **Google Fonts** (polices `Lora`/`Inter` embarquées localement dans `app/src/main/res/font/`, polices `Lora`/`Karla`/`IBM Plex Mono` auto-hébergées via `@fontsource` sur la vitrine), **`android.location.Geocoder`** (remplacé par l'index hors ligne GeoNames CC BY 4.0 `places-offline.bin.gz` + `RegionResolver`), **Google Play Services Location** (`play-services-location` retiré, remplacé par le récepteur GNSS matériel natif `LocationManager.GPS_PROVIDER` dans [LocationProvider.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/location/LocationProvider.kt)) et **Google Play In-App Updates** (`play-app-update` retiré, remplacé par `GET /api/v1/app-version/android` synchronisé automatiquement au déploiement/démarrage et [AppUpdateChecker.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/update/AppUpdateChecker.kt)) ne transmettent plus aucune donnée à Google.
- **✅ Page `/mentions-legales` déployée et vérifiée (HTTP 200)** ([mentions-legales.astro](file:///c:/Users/Antoine/Documents/FloraPin/landing/src/pages/mentions-legales.astro) + lien dans [Footer.astro](file:///c:/Users/Antoine/Documents/FloraPin/landing/src/components/Footer.astro)) : éditeur (**Antoine Bureau — PattouneCorp**, éditeur particulier non professionnel, France), auto-hébergement en France (OVH SAS uniquement pour le DNS), propriété intellectuelle et crédits complets (**GeoNames CC BY 4.0**, **MapTiler AG** / **OpenStreetMap ODbL** / MapLibre GL, polices SIL OFL).
- **✅ Politique de confidentialité refondue, déployée et vérifiée (HTTP 200)** ([politique-de-confidentialite.astro](file:///c:/Users/Antoine/Documents/FloraPin/landing/src/pages/politique-de-confidentialite.astro)) : responsable de traitement, mode hors ligne vs compte E2EE, diagnostic opt-in, bases légales RGPD exactes (contrat / consentement / intérêt légitime / obligation légale), auto-hébergement en France + seul prestataire externe **MapTiler AG** (Suisse, adéquation UE art. 45), durées de conservation détaillées, majorité numérique (15 ans), tous les droits RGPD + réclamation **CNIL**, zéro cookie/traceur, zéro Google Fonts, et variables CSS alignées sur [Layout.astro](file:///c:/Users/Antoine/Documents/FloraPin/landing/src/layouts/Layout.astro).
- **✅ Page `/suppression-compte` et API `/api/v1/app-version/android` déployées et vérifiées (HTTP 200)** : parcours exact (**Profil → Configuration → « Supprimer mon compte »**) en ligne et endpoint de version automatiquement initialisé sur `1.25.3` (`versionCode 43`).

**Play Console** — Brouillon *Sécurité des données* enregistré avec correction des diagnostics et rapports de plantage, précédemment déclarés éphémères. La 1.25.0 du test fermé collecte automatiquement les rapports Crashlytics. Conserver cette déclaration tant qu’elle reste distribuée, puis refléter le diagnostic volontaire en 1.26.0. L’exception applicable au chiffrement de bout en bout doit être évaluée avec les anciennes versions disponibles et les cas de modération. La déclaration justifiant le GPS précis au premier plan est enregistrée, en attente d’envoi à Google pour examen. L’échéance affichée est le 28 janvier 2027. [Aide Sécurité des données](https://support.google.com/googleplay/android-developer/answer/10787469?hl=fr) · [Aide localisation au premier plan](https://support.google.com/googleplay/android-developer/answer/17033915)

**Éléments vérifiés pour les déclarations Play**

| Parcours | Traitement à décrire |
|---|---|
| Compte facultatif | Adresse e-mail, nom affiché, identifiant de compte, avatar éventuel et interactions sociales pour fournir le service et assurer la modération. La suppression est disponible dans l’application et via la [page d’aide](https://florapin.pattounecorp.ovh/suppression-compte). |
| Carnet synchronisé et signalements | Les observations synchronisées sont chiffrées de bout en bout. Examiner séparément les avatars, les observations en clair d’anciennes versions encore distribuées et les contenus dont la clé est volontairement transmise lors d’un signalement. |
| Carte et position | Localisation au premier plan pour épingler une fleur à son emplacement et centrer la carte. La position approximative peut suffire à situer une zone, mais déplace potentiellement une observation à plusieurs rues ou sur un autre sentier. Les requêtes MapTiler transmettent l’adresse IP et la zone cartographique affichée ou téléchargée. [Fournisseur de localisation](../app/src/main/java/com/florapin/app/location/LocationProvider.kt) · [Politique de confidentialité](https://florapin.pattounecorp.ovh/politique-de-confidentialite) |
| Diagnostic | Envoi volontaire des erreurs et des informations sur l’appareil dans la version 1.26.0. Vérifier les pratiques Firebase du test fermé lorsqu’une ancienne version reste distribuée. |

**Questionnaire d’accès Production** — La fiche d’audit documente les corrections et recettes du lot 3. Le formulaire demande en plus comment les testeurs ont été recrutés, à quel point ce recrutement a été difficile, quels parcours ils ont réellement utilisés et comment leurs retours ont été recueillis. Ces éléments doivent venir des personnes qui ont organisé le test. [Tableau de bord Play Console](https://play.google.com/console/u/1/developers/7089481223548795139/app/4973554869425244179/app-dashboard)

---

#### C3. Vitrine de lancement public prête à être mise en ligne
- Les boutons du [bandeau principal](../landing/src/components/Hero.astro) et de la [section d’installation](../landing/src/components/InstallCTA.astro) pointent vers la fiche Google Play publique. Le build local valide les liens. Le 10 décembre, la fiche publique renvoie encore HTTP 404. La vitrine en service conserve le parcours de test fermé jusqu’à l’ouverture Play.
- La description française de la fiche Play a été actualisée et enregistrée comme brouillon. La fiche comporte deux captures pour téléphone, galerie et carte. [Fiche Play Console](https://play.google.com/console/u/1/developers/7089481223548795139/app/4973554869425244179/store-listings/default/edit)
- La page `flux-photo.astro` et ses **84 images** ont été retirées des sources et du site servi sur le VPS. Le contrôle HTTPS du 8 décembre a comparé le contenu des 84 anciennes URL d'images et de quatre variantes de l'URL de la page. Les 88 URL renvoient le HTML de l'accueil avec un statut `200`, conformément au repli configuré dans Caddy. L'accueil et les CGU répondent `200`. L'API répond `401` sur `/api/v1/users/me` sans jeton.

**Action restante** — Mettre en ligne la vitrine de lancement une fois la fiche Google Play accessible publiquement.

---

### B. Production, Infrastructure & Sécurité Backend

#### C4. ✅ Quotas HTTP par adresse IP — **Résolu et validé en production**

Le routeur SNI transmet l’adresse source au vhost FloraPin via PROXY protocol. Nginx remplace `X-Forwarded-For`, Caddy accepte cet en-tête depuis la passerelle Docker de l’hôte et Express fait confiance à l’adresse de Caddy. Le port Caddy est réservé à la boucle locale. [Configuration du déploiement](../deploy/DEPLOYMENT.md)

Le 9 décembre 2026, deux sources distinctes ont consommé des compteurs API séparés. Un `X-Forwarded-For` fourni par le client a débité le même compteur. Les vérifications HTTPS publiques ont confirmé les plafonds de 5 connexions et 3 inscriptions par minute, avec la même adresse source dans le vhost et le routeur SNI. Le relais ACME a négocié `acme-tls/1` pendant l’essai sur le VPS.

---

#### C5. Réinitialisation manuelle validée et App Links prêts pour la release
- ✅ **Résolu — Flux manuel complet** : [ForgotPasswordScreen.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/auth/ForgotPasswordScreen.kt) ouvre un email prérempli vers `contact@florapin.pattounecorp.ovh` (+ copie de l'adresse) et donne un accès direct à [ResetPasswordScreen.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/auth/ResetPasswordScreen.kt) pour coller le code reçu.
- ✅ **Résolu — Génération admin** : `POST /api/v1/admin/password-resets` ([admin.controller.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/admin/admin.controller.ts#L42-L48), [auth.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/auth/auth.service.ts#L150-L185)) + panneau dédié dans [dashboard.html.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/admin/dashboard.html.ts) (code 48 h, révocation des anciens jetons, copie du code / lien / réponse email).
- ✅ **Recette de l’API déployée le 10 décembre.** Création d’un compte éphémère, génération d’un code administrateur valable 48 h, réinitialisation, connexion avec le nouveau mot de passe, refus de l’ancien mot de passe et du code déjà utilisé, puis suppression du compte de recette.
- ✅ **Résolu — Sécurité logs & port SMTP** : [stub-mail.sender.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/mail/stub-mail.sender.ts) ne loggue plus les corps/jetons en production ; `SMTP_PORT` converti avec `Number(...)` dans [mail.module.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/mail/mail.module.ts#L32) ; `@Throttle` (10 req/min) ajouté sur `reset-password` et `email/verify`.
- **Mode opératoire** — Ouvrir la console avec le jeton d'administration configuré sur le serveur. Dans « Réinitialisation manuelle de mot de passe », saisir l'adresse du compte et générer un code valable 48 h. Dans l'application, ouvrir « Mot de passe oublié ? » puis « J'ai reçu un code de réinitialisation », coller le code et définir le nouveau mot de passe. Si l'application demande de déverrouiller un coffre chiffré existant, utiliser sa clé de récupération `FP-…`. [Console FloraPin](https://florapin.pattounecorp.ovh/api/v1/admin/dashboard)
- ✅ **Domaine validé dans Play Console** avec le [fichier Digital Asset Links en ligne](https://florapin.pattounecorp.ovh/.well-known/assetlinks.json) et le certificat Google Play. Le [manifeste](../app/src/main/AndroidManifest.xml) active la vérification pour les deux chemins. La 1.26.0 relaie aussi les nouveaux liens vers le [graphe de navigation](../app/src/main/java/com/florapin/app/navigation/FloraNavHost.kt) lorsque l’activité est ouverte.
- ✅ **Replis web ajoutés** pour retrouver le code dans [`/reset`](../landing/src/pages/reset.astro) et confirmer son adresse depuis [`/verify`](../landing/src/pages/verify.astro). Ils feront partie du prochain déploiement de la vitrine. L’envoi par SMTP reste une évolution distincte.

---

#### ~~C6. Endpoint Pl@ntNet (`/identify`) exposé à l'épuisement de quota~~ — ✅ **Résolu**
Intégration Pl@ntNet **supprimée intégralement** (`backend/src/identification/` supprimé, retiré de [app.module.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/app.module.ts), `PLANTNET_*` retiré de [docker-compose.yml](file:///c:/Users/Antoine/Documents/FloraPin/deploy/docker-compose.yml) et des `.env.example`, docs mises à jour).

---

#### C7. ✅ Fuite EXIF/GPS et dimensions non bornées sur `image-variants` — **Résolu**
- [client-image-variants.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/storage/client-image-variants.ts) inspecte désormais les chunks RIFF WebP bruts (`EXIF`, `XMP `, `ANIM`, `ANMF`) puis valide via `sharp` avec `failOn: 'error'` et `limitInputPixels: maxEdge * maxEdge` : rejette tout EXIF/XMP/IPTC, tout WebP animé (`pages > 1`), toute image principale > `4096 px` ou miniature > `400 px`, et impose les plafonds de taille binaire en clair comme en chiffré E2EE `FPE1` (y compris rejet d'un blob `FPE1` sans payload).
- [image-processing.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/storage/image-processing.ts) (uploads legacy et avatars) borne `limitInputPixels` à 64 Mpx et `pages: 1`.
- [Caddyfile](file:///c:/Users/Antoine/Documents/FloraPin/deploy/Caddyfile#L36-L40) restreint le proxy public MinIO (`/{$MINIO_BUCKET}/*`) à `GET`/`HEAD` (`405 Method Not Allowed` sur tout `PUT`/`POST`/`DELETE`), empêchant tout contournement direct de la validation serveur.
- Couvert par [client-image-variants.spec.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/storage/client-image-variants.spec.ts) (EXIF, XMP, WebP animé, dimensions > 4096 / > 400 px, blobs E2EE).

---

#### C8. ⏸️ Aucune sauvegarde automatisée (PostgreSQL + MinIO) — **En attente de nouveau disque**
Aucune tâche de backup hors-site n'existe encore pour les volumes `db-data` et `minio-data` ([deploy/README.md](file:///c:/Users/Antoine/Documents/FloraPin/deploy/README.md#L141-L152)). **Décision (9 décembre 2026)** : reporté jusqu'à l'ajout d'un nouveau disque sur le serveur afin de disposer de l'espace nécessaire.

---

### C. Stabilité, Crashs & Intégrité des Données Android

#### C9. ✅ Corrigé — pics mémoire pendant la compression des photos haute définition

- [ImageDecodePlan.kt](../app/src/main/java/com/florapin/app/capture/ImageDecodePlan.kt) choisit un `inSampleSize` en puissance de deux après lecture des dimensions. Le calcul borne les pixels cumulés du bitmap décodé et du bitmap de sortie à un budget adapté à la mémoire de l'application.
- [ImageCompressionEngine.kt](../app/src/main/java/com/florapin/app/capture/ImageCompressionEngine.kt) effectue la correction EXIF et le redimensionnement dans une seule transformation native. Il recycle les bitmaps à chaque encodage, décode la miniature séparément et vérifie les dimensions WebP sans allouer de pixels.
- Si un encodage manque de mémoire, l'image est réessayée avec un échantillonnage plus fort. Si elle échoue encore, le JPEG source est conservé et les autres captures du lot continuent.
- Vérifié sur émulateur Android 16 avec des JPEG d'environ 16 et 50 Mpx, des sorties à 4 000 px et des miniatures à 400 px. Les tests couvrent aussi les huit orientations EXIF, un budget réduit et la poursuite du lot après une erreur mémoire simulée.

---

#### C10. ✅ Corrigé — sauvegardes ZIP et calcul des régions en arrière-plan

- [ProfileBackup.kt](../app/src/main/java/com/florapin/app/profile/ProfileBackup.kt) ouvre les flux des documents sur `Dispatchers.IO`. Le traitement ZIP, les copies de fichiers et le nettoyage du dossier temporaire s'exécutent sur le même dispatcher. Chaque opération garde la base et le répertoire photo du compte sélectionné à l'ouverture du profil.
- [RegionResolver.kt](../app/src/main/java/com/florapin/app/geo/RegionResolver.kt) parse les huit GeoJSON à la première demande sur `Dispatchers.IO`. Un cache commun au profil, aux badges et aux libellés de lieux partage le même résolveur compilé entre les demandes concurrentes et suivantes. Les calculs géographiques et de progression s'exécutent sur `Dispatchers.Default`.
- Sur l'émulateur Android 14, les tests ont vérifié un aller-retour ZIP sans accès disque signalé sur le thread principal par StrictMode et le partage du même résolveur entre quatre chargements concurrents.

---

#### C11. Isolation des comptes et expiration de session — correctifs validés localement

- **Constat signalé le 9 décembre.** Après déconnexion et inscription d'un autre compte sur le même appareil, la galerie affichait les photos locales du compte précédent. La bibliothèque et les fichiers photo étaient partagés entre les sessions, avec un risque de synchronisation vers le nouveau compte.
- **Correctif.** La base Room, les fichiers de photos, les favoris et les curseurs de synchronisation sont séparés par compte. Une reconnexion au même compte retrouve ses données. Les travaux de synchronisation gardent l'identifiant du compte qui les a planifiés. Un rafraîchissement de jeton tardif ne peut plus rétablir les jetons d'une session précédente. Les données historiques dont l'attribution est incertaine sont conservées à l'écart de la galerie. [Stockage par compte](../app/src/main/java/com/florapin/app/data/AccountStorage.kt) · [Session Android](../app/src/main/java/com/florapin/app/network/auth/SessionManager.kt)
- **Validation locale.** Le build Android debug et les 391 tests unitaires Android et 44 tests du compagnon Windows passent. Quatre tests instrumentés passent sur émulateur, dont la conservation d'une galerie cohérente et la mise à l'écart de bibliothèques historiques incompatibles avec le compte courant.
- **APK signé de recette.** FloraPin `1.25.0` (`versionCode 40`) a été construit en release et livré dans le transfert privé Pieuvre Hub `25`. `apksigner` confirme la signature APK v2. Les 391 tests unitaires de la variante release passent et le SHA-256 du fichier transféré correspond à celui de l'APK local.
- **APK 1.25.1 au catalogue.** La même recette C11 est disponible dans les versions de FloraPin Android sur Pieuvre Hub (version `67`, fichier `94`, `versionCode 41`). Le SHA-256 publié correspond à l'APK local et la signature utilise le certificat de la 1.25.0 du catalogue. Les 391 tests unitaires release passent, ainsi que le lint release.
- **Recette validée.** Antoine confirme le correctif d'isolation des galeries sur l'APK signé FloraPin Android 1.25.1.
- **Purge locale corrigée.** L'application vérifie que le profil affiché, la session active et le compte renvoyé par le serveur correspondent. Après confirmation de la suppression, la purge utilise cet identifiant pour effacer sa base, ses photos, ses favoris, ses préférences privées et son cache. WorkManager peut reprendre l'effacement pour ce même compte. [Purge locale par compte](../app/src/main/java/com/florapin/app/data/LocalSessionDataCleaner.kt)
- **Purge testée localement.** Les 396 tests unitaires Android et les 44 tests Windows passent. Sur un émulateur Android 14 hors ligne, six tests instrumentés passent, dont deux tests de purge. Les fichiers, favoris, caches et lignes d'un second compte restent intacts, y compris si un favori ou un lien du compte supprimé pointe vers ces fichiers. Les tests unitaires vérifient aussi le refus d'une demande issue d'un profil périmé, d'une identité serveur différente ou d'un mot de passe incorrect.
- **Expiration et accès hors ligne.** Un refus de renouvellement (`401` ou `403`) efface les jetons réseau de l'appareil et ramène à la connexion avec le message « Ta session a expiré. Reconnecte-toi. ». La galerie et le vérificateur de mot de passe local sont conservés. Une coupure réseau ou une erreur serveur transitoire laisse la session locale accessible. Pour se reconnecter pendant la panne, le dernier compte connu de l'appareil peut ouvrir directement sa galerie avec le dernier mot de passe validé. [Gestion de la session](../app/src/main/java/com/florapin/app/network/auth/SessionManager.kt)
- **Parcours vérifié.** Sur un émulateur Android 14 en mode avion, l'API simulée refuse le renouvellement, puis renvoie `503` à la connexion. Le message apparaît, l'écran de connexion remplace la galerie et le mot de passe mémorisé rouvre la galerie avec sa photo locale. Le build debug, 400 tests unitaires Android, 44 tests Windows et 13 tests instrumentés passent.
- **Suivi de l'incident d'origine.** Si une synchronisation a eu lieu avant le correctif d'isolation, l'état du compte qui avait reçu les anciennes photos reste à vérifier.

---

#### C12. ✅ Résolu — résilience de la synchronisation et plafond de relances WorkManager
- **Découplage compression / sync** : [SyncWorker.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/sync/SyncWorker.kt) exécute désormais `ImageCompressionEngine.compressPending()` en best-effort au lieu d'avorter avant `SyncEngine.sync()` ; une capture défectueuse ne bloque plus la synchronisation des autres fleurs, notes, albums et partages. [SyncEngineFactory.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/sync/SyncEngineFactory.kt) garantit néanmoins qu'aucun JPEG brut ne quitte l'app (`ensureUploadableWebp`).
- **Politique de retry bornée & erreurs 4xx** : [SyncRetryPolicy.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/sync/SyncRetryPolicy.kt) plafonne les relances WorkManager à **5 tentatives** (`SyncWorker` et [ImageCompressionWorker.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/sync/ImageCompressionWorker.kt)) et renvoie `Result.failure()` immédiatement sur toute erreur HTTP `4xx` permanente (seuls `408`, `429`, `5xx` et `IOException` sont retentés).
- **Nettoyage des fichiers disparus & planification `KEEP`** : [ImageCompressionEngine.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/capture/ImageCompressionEngine.kt), [SyncEngine.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/sync/SyncEngine.kt) et [PhotoSyncEngine.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/sync/PhotoSyncEngine.kt) purgent `imagePendingUpload` dès qu'un fichier local n'existe plus (`MissingLocalImageException` / `FileNotFoundException` / HTTP 404). [SyncScheduler.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/sync/SyncScheduler.kt) utilise `ExistingWorkPolicy.KEEP` en mode automatique (`force = false`) pour ne pas interrompre une passe en cours au retour réseau.
- Couvert par [SyncRetryPolicyTest.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/test/java/com/florapin/app/sync/SyncRetryPolicyTest.kt), [SyncEngineTest.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/test/java/com/florapin/app/sync/SyncEngineTest.kt) et [PhotoSyncEngineTest.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/test/java/com/florapin/app/sync/PhotoSyncEngineTest.kt).

---

## 3. Constats `ÉLEVÉ` (Fortement recommandés avant ouverture large)

### Sécurité, Autorisations & Vie Privée (Backend & Dépendances)

| # | Constat vérifié | Emplacement | Impact & Correctif |
|---|---|---|---|
| **E1** | **✅ Résolu** — Révocation des partages au retrait d'ami | [friendships.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/friendships/friendships.service.ts#L173-L190), [shares.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/shares/shares.service.ts#L315-L330) | `remove()` purge les `shares` et clés E2EE dans les deux sens (`purgeBetween`), `sharesVisibleTo()` filtre sur les amis acceptés, et `toResponse()` masque `user.email` tant que la demande est `pending` (QR code `requestById`). |
| **E2** | **✅ Résolu** — Albums collaboratifs sécurisés | [shares.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/shares/shares.service.ts#L132-L136), [albums.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/albums/albums.service.ts#L296-L307) | Le partage externe d'un album de groupe est interdit (`ForbiddenException`) et `stripGps` est appliqué lorsque `feedIncludeGps = false` pour les autres membres. |
| **E3** | **✅ Résolu** — Écritures directes MinIO bloquées | [Caddyfile](file:///c:/Users/Antoine/Documents/FloraPin/deploy/Caddyfile#L36-L40), [client-image-variants.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/storage/client-image-variants.ts) | Le proxy public Caddy restreint `/{$MINIO_BUCKET}/*` à `GET`/`HEAD` (`405` sur tout `PUT`/`POST`/`DELETE`) ; toutes les images passent par les endpoints validés `image-variants` / `me/avatar`. |
| **E4** | **✅ Corrigé, déployé et vérifié en production** | `backend/package-lock.json` et `landing/package-lock.json` | Zéro alerte npm dans les deux projets. Les empreintes des fichiers déployés correspondent à celles du dépôt. |
| **E5** | **✅ Résolu** — Rotation atomique des refresh tokens & détection de réutilisation | [auth.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/auth/auth.service.ts#L101-L152) | `refresh()` utilise un `UPDATE ... WHERE id=$1 AND revoked_at IS NULL`, bloque les comptes suspendus, et révoque l'ensemble des sessions actives en cas de réutilisation ou de course critique parallèle (couvert par [auth.service.spec.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/auth/auth.service.spec.ts)). |
| **E6** | **✅ Durci** — Console admin sans photos privées, throttle & template restriction IP | [admin.controller.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/admin/admin.controller.ts#L27-L30), [admin.guard.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/admin/admin.guard.ts), [nginx-florapin.conf](file:///c:/Users/Antoine/Documents/FloraPin/deploy/nginx-florapin.conf#L32-L44) | `/api/v1/admin/images` supprimé (Zero-Knowledge), comparaison `timingSafeEqual`, `@Throttle` 30 req/min sur `AdminController` (10/min sur `password-resets`), bloc `location ^~ /api/v1/admin` prêt dans Nginx si restriction par IP/VPN souhaitée. |
| **E7** | **✅ Résolu** — Trafic HTTP en clair interdit dès Android 8 (API 26) | [AndroidManifest.xml](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/AndroidManifest.xml#L29), [network_security_config.xml](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/res/xml/network_security_config.xml) | Ajout de `src/main/res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`) référencé dans le manifeste (surchargé uniquement en debug). |

### Fiabilité, Scalabilité & Ops (Backend & Infra)

| # | Constat vérifié | Emplacement | Impact & Correctif |
|---|---|---|---|
| **E8** | **✅ Résolu** — Requêtes bornées, filtrées SQL & index ajoutés | [shares.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/shares/shares.service.ts#L261-L320), [friend-profile.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/friend-profile/friend-profile.service.ts#L98-L150), [feed.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/feed/feed.service.ts#L37-L115), [storage-cleanup.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/storage/storage-cleanup.service.ts#L59-L68), [schema.sql](file:///c:/Users/Antoine/Documents/FloraPin/backend/db/schema.sql) | `isVisibleTo` vérifie sans charger les fleurs (jointure ciblée pour `album`) ; `FriendProfile` filtre SQL par `targetId` et `select: ['species']` ; `feed?sort=likes` borné + validation UUID sur `before` ; `StorageCleanup` ne projette que les clés ; 4 index SQL ajoutés (`token_hash`, `notifications`, `flowers`). |
| **E9** | **✅ Résolu en production** — Port Caddy réservé à `127.0.0.1:8088` | [docker-compose.yml](file:///c:/Users/Antoine/Documents/FloraPin/deploy/docker-compose.yml#L120-L130) | Liaison explicite sur `127.0.0.1:${HTTP_PORT:-80}:80` vérifiée sur le serveur (C4). |
| **E10** | **✅ Résolu** — certificat TLS remplacé et renouvellement automatisé | [Procédure de déploiement](../deploy/DEPLOYMENT.md) | Nginx route les validations TLS-ALPN-01 de FloraPin sur le port 443 vers lego. Le timer `florapin-tls-renew.timer` lance une vérification quotidienne et le service recharge Nginx lorsque le certificat servi doit être actualisé. |
| **E11** | **✅ Résolu** — Sonde `/health`, limites RAM et rotation des logs Docker | [health.controller.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/health/health.controller.ts), [docker-compose.yml](file:///c:/Users/Antoine/Documents/FloraPin/deploy/docker-compose.yml) | Endpoint `GET /api/v1/health` (vérifie PostgreSQL `SELECT 1`, `@SkipThrottle`), `healthcheck` Docker sur `api`, `mem_limit` sur les 4 services (`db` 1 Go, `api` 768 Mo, `minio` 512 Mo, `proxy` 256 Mo) et rotation des logs (`json-file`, `10m` × 5). |

### Fiabilité, Performance & Finition Android

| # | Constat vérifié | Emplacement | Impact & Correctif |
|---|---|---|---|
| **E12** | **✅ Résolu (obsolète)** — FCM supprimé au profit de `NotificationPollWorker` | [NotificationPollWorker.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/push/NotificationPollWorker.kt) | Plus aucun SDK ni jeton FCM côté Android ; `NotificationPollWorker` vérifie `tokens.userId() == accountId && tokens.refreshToken() != null` avant toute notification. |
| **E13** | **✅ Résolu** — Résilience Keystore complète + PBKDF2 sur `Dispatchers.Default` | [EncryptedTokenStore.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/network/auth/EncryptedTokenStore.kt#L311-L330), [SessionManager.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/network/auth/SessionManager.kt) | Purge explicite de l'alias `MasterKey.DEFAULT_MASTER_KEY_ALIAS` dans `AndroidKeyStore` en cas de corruption ; dérivations PBKDF2 (`saveOfflineLogin`, `offlineLogin`, `updateOfflinePassword`) déplacées sous `withContext(Dispatchers.Default)`. |
| **E14** | **✅ Résolu** — Décodage QR ZXing hors Main Thread + insets bas | [QrScanScreen.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/friends/QrScanScreen.kt#L101-L150) | Analyse caméra exécutée sur un `Executors.newSingleThreadExecutor()` fermé dans `onDispose` ; inset inférieur de `ScanOverlay` corrigé en `WindowInsets.navigationBars`. |
| **E15** | **✅ Résolu (lifecycle)** — MapLibre `onPause`/`onStop` garantis avant `onDestroy` | [MapViewLifecycle.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/map/MapViewLifecycle.kt) | Suivi explicite des états `started`/`resumed` garantissant `onPause()` puis `onStop()` avant `onDestroy()` dans `onDispose` (prévient les crashs EGL au `popBackStack()`). |
| **E16** | **✅ Résolu** — Capture photo : timeout GPS 8 s, COARSE, anti-double-capture & `BackHandler` | [LocationProvider.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/location/LocationProvider.kt), [CaptureFlow.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/capture/CaptureFlow.kt) | Timeout GPS 8 s sans Google + gestion `COARSE`, verrouillage `if (pendingUri == null)` + `isSavingPhoto`, et `BackHandler` annulant proprement la photo en revue. |
| **E17** | **✅ Résolu** — Backup ZIP (`.thumb.webp` + soft-delete), chunking push & timeouts OkHttp | [BackupExporter.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/data/backup/BackupExporter.kt), [BackupImporter.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/data/backup/BackupImporter.kt), [NetworkModule.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/network/NetworkModule.kt), [SyncEngine.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/sync/SyncEngine.kt) | Export/import ZIP incluent `.thumb.webp` et gèrent les doublons soft-deleted ; lots push découpés par 50 (`PUSH_CHUNK_SIZE`) ; timeouts OkHttp 15 s / 30 s / 60 s adaptés à la 4G ; `SyncScheduler` utilise `KEEP` en mode auto ; couvert par [BackupRoundTripTest.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/test/java/com/florapin/app/data/backup/BackupRoundTripTest.kt). |
| **E18** | **✅ Résolu** — Messages d'erreur humains (plus de traces brutes) | [NetworkError.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/ui/components/NetworkError.kt#L112-L116), [SyncWorker.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/sync/SyncWorker.kt), [OfflineMap.kt](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/java/com/florapin/app/map/OfflineMap.kt#L133-L136) | Fallback français générique dans `networkErrorInfo` (ne fuite plus `error.message` brut), `SyncWorker` utilise `networkErrorMessage(e)`, `OfflineMap` affiche un message français propre. |

---

## 4. Constats `MOYEN` & `MINEUR` (Synthèse actionnable)

| Catégorie | Points clés vérifiés |
|---|---|
| **Confidentialité & Anti-abus Backend** | • **Fuite d'email sur QR code avant acceptation** : `POST /friendships/by-id` renvoie `user.email` dès le statut `pending` ([friendships.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/friendships/friendships.service.ts#L65-L118)) malgré le commentaire inverse.<br>• **Cooldown demande d'identification contournable** par boucle `DELETE` + `POST` ([identification-requests.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/identification-requests/identification-requests.service.ts#L70-L88)).<br>• **Pollution du catalogue global `species`** par texte libre utilisateur ([species.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/species/species.service.ts#L119-L147)) et résolution `@[uuid]` hors amis ([comments.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/comments/comments.service.ts#L186-L194)).<br>• **Soft-deletes MinIO jamais purgés** ([storage-cleanup.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/storage/storage-cleanup.service.ts#L60)) ; `NotificationsService.list` re-présigne sans revérifier la visibilité + N+1 ([notifications.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/notifications/notifications.service.ts#L147-L160)).<br>• **`@Throttle` dédié manquant** sur `DELETE /users/me`, `PATCH /users/me/email`, uploads *(fait sur `reset-password` et `email/verify` ✅)* ; oracle temporel sur `login` ; `bcryptjs` synchrone bloquant l'event loop. |
| **Base de données & Reverse-Proxy** | • **Index SQL manquants** (`password_reset_tokens(token_hash)`, `email_verification_tokens(token_hash)`, `notifications(user_id, created_at DESC)`, `flowers(owner_id, updated_at)`, `pg_trgm` sur `ILIKE`) + pas de purge des tokens expirés + pool pg non borné.<br>• **En-têtes de sécurité** (`HSTS`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`) absents sur Nginx/Caddy pour la vitrine ; `proxy_read_timeout 600s` trop élevé ; `deploy.sh` synchronise `backend/` sans `--exclude '.env'` ; images Docker non épinglées (`minio:latest`, `caddy:2-alpine`).<br>• **500 déclenchables par entrée client** : `parseCursor` sans validation UUID ([feed.service.ts](file:///c:/Users/Antoine/Documents/FloraPin/backend/src/feed/feed.service.ts#L99-L110)), `speciesId` inexistant (violation FK), `notifications.create` au lieu de `createSafe` dans likes/proposals ; limite JSON Express par défaut à 100 Ko (trop bas pour un push sync de 200 items). |
| **Android (Stockage, Perf & UX)** | • **Auto Backup Google trop large** (`allowBackup="true"` inclut la DB Room et `filesDir/photos/`) → passer à `false` ou exclure explicitement DB + photos ([backup_rules.xml](file:///c:/Users/Antoine/Documents/FloraPin/app/src/main/res/xml/backup_rules.xml)).<br>• **Clé `MAPTILER_API_KEY`** embarquée dans l'APK : restreindre les quotas/droits dans la console MapTiler avant ouverture.<br>• **Chemin erroné sur `suppression-compte.astro`** (`Profil → Configuration → Supprimer mon compte`) + prévoir un outillage admin de suppression RGPD.<br>• **Insets/Clavier cassés** : `PermissionsScreen` sans `systemBarsPadding()`, `QrScanScreen:145` utilise `statusBars` en bas au lieu de `navigationBars`, `LoginScreen` et `RegisterScreen` sans `imePadding()`/`verticalScroll()` *(corrigé sur `ForgotPasswordScreen` et `ResetPasswordScreen` ✅)*.<br>• **Icône de notification non monochrome** (`R.mipmap.ic_launcher` → bloc blanc dans la barre de statut), N+1 HTTP sur `FriendsViewModel.enrichExistingAvatars`, fuites de fichiers photos sur suppression locale/pull, `ActivityNotFoundException` non gérée sur liens externes, Room `exportSchema = false`, cibles tactiles < 48 dp (`CameraScreen`, `MapScreen`, `OfflineMap`), `hasFlashUnit()` non vérifié, incohérence tutoiement/vouvoiement (`NetworkOptionsScreen`), `"Espece non identifiee"` sans accents (`MapScreen.kt:693`), 99 % des chaînes codées en dur hors `strings.xml`. |
| **CI/CD & Dépôt** | • Ajouter `assembleRelease` (non signé) + build `landing` dans [ci.yml](file:///c:/Users/Antoine/Documents/FloraPin/.github/workflows/ci.yml).<br>• **Nettoyage effectué.** Les 7 JPG du relevé initial avaient déjà été retirés du suivi sur `a15e8dc`. Les deux dossiers sont désormais ignorés et `hs_err_pid18488.log` a été supprimé localement. |

---

## 5. Ce qui est déjà très solide (à préserver)

- **Qualité globale & tests** — 375 tests unitaires Android au relevé initial. Le backend passe ses 285 tests unitaires, ses 11 tests d'intégration sous Testcontainers et son lint.
- **Sécurité fondamentale bien construite** : `ValidationPipe` strict (`whitelist` + `forbidNonWhitelisted`), aucune injection SQL, CORS fermé par défaut, Swagger masqué en prod, `HttpLoggingInterceptor` coupé en release, Dockerfile non-root, bucket MinIO privé, `ON DELETE CASCADE` complet sur les 18 tables liées à `users`, `StubMailSender` muet sur les jetons en production.
- **Android moderne & propre** : `targetSdk = 36` (Android 16), `compileSdk = 36`, edge-to-edge en place, 17 migrations Room explicites sans `fallbackToDestructiveMigration()`, R8 + shrinkResources + `debugSymbolLevel = "FULL"`, permissions minimales (pas de `READ_MEDIA_IMAGES`).
- **Pipeline Play Store exemplaire** : Workload Identity Federation (OIDC, zéro clé JSON statique), actions épinglées par SHA, vérification stricte tag ↔ `versionName`, `jarsigner -verify`, upload automatique du `mapping.txt` R8, nettoyage `if: always()`.

---

## 6. Checklist vivante avant le clic « Publier en Production »

### Lot 0 — Décisions initiales & nettoyage immédiat ✅
- [x] Conserver `florapin.pattounecorp.ovh` pour la V1.
- [x] Officialiser le profil photo Premium pour la V1 (`PREMIUM_FOR_ALL_V1 = true`).
- [x] Supprimer intégralement l'intégration Pl@ntNet (backend, deploy, docs).
- [x] Mettre en place le reset mot de passe manuel (console admin + email prérempli + saisie du code dans l'app) et retirer le bandeau temporaire « Vérifier mon email (bientôt) ».
- [x] Ignorer `screenshots/` et `.codex-remote-attachments/`, vérifier que Git ne les suit pas et supprimer `hs_err_pid18488.log`.

### Lot 1 — Infra & Sécurité Backend (C4, C7, C8, E1–E6, E8–E11) ✅ *(hors C8 en attente de disque)*
- [x] Vérifier les quotas API par adresse source en production et réserver le port Caddy à `127.0.0.1:8088` (C4, E9).
- [x] Corriger les alertes npm, valider les tests et les builds, déployer et vérifier la vitrine, l'API et les transferts de photos en production (E4).
- [x] Rejeter EXIF/XMP/IPTC et WebP animés, borner `full` (≤ 4096 px) / `thumbnail` (≤ 400 px, ≤ 1 Mo) et `limitInputPixels` sur `image-variants` + fermer les écritures directes MinIO (`GET`/`HEAD` uniquement dans `Caddyfile`) (C7, E3).
- [x] Corriger les failles de vie privée : révoquer les `shares` au retrait d'ami, sécuriser les albums collaboratifs (`stripGps` + pas de partage externe), masquer l'email sur `requestById` tant que `pending`, vérifier la visibilité et l'amitié dans `NotificationsService.list` (E1, E2).
- [x] Refresh tokens atomiques avec détection de réutilisation (E5) ; requêtes ciblées/bornées (`isVisibleTo`, `FriendProfile`, `feed?sort=likes`, validation UUID `before`, `StorageCleanup`) + index SQL manquants (E8).
- [x] Remplacer le certificat expiré, automatiser le renouvellement avec lego et systemd, et vérifier le HTTPS public sur la vitrine et l'API (E10).
- [x] Durcir l'admin (zéro photos privées, `timingSafeEqual`, throttle 30/min, template Nginx IP/VPN) (E6), ajouter `GET /api/v1/health`, `healthcheck` API, `mem_limit` et rotation des logs Docker (E11) *(C8 backups en attente d'un nouveau disque)*.

### Lot 2 — Crashs, ANR & Sessions Android (C9–C12, E7, E12–E18) ✅
- [x] Borner la mémoire de la compression JPEG, vérifier les sorties WebP et isoler les erreurs mémoire par capture (C9).
- [x] Exécuter l'export et l'import ZIP sur `Dispatchers.IO` (C10).
- [x] Partager un cache `RegionResolver` chargé sur `Dispatchers.IO` et calculer la progression sur `Dispatchers.Default` (C10).
- [x] Gérer `.thumb.webp` et les doublons soft-deleted dans la sauvegarde ZIP (E17).
- [x] Isoler les galeries Android, les fichiers photo et leur synchronisation par compte, puis valider le changement de compte sur l'APK signé 1.25.1 (C11).
- [x] Purger les données locales du seul compte supprimé et vérifier que les autres galeries restent intactes sur émulateur (C11).
- [x] Afficher un message et rediriger vers la connexion après un refus de renouvellement. Vérifier la reconnexion hors ligne et la conservation de la galerie locale (C11).
- [x] Découpler `SyncWorker` d'une image corrompue + cap `runAttemptCount` (max 5) + `Result.failure()` sur 4xx permanents + nettoyage `imagePendingUpload` sur fichier manquant + `SyncScheduler` (`KEEP` en mode auto) (C12).
- [x] Chunking push (lots de 50) + timeouts OkHttp 4G (15 s / 30 s / 60 s) (E17).
- [x] `network_security_config.xml` strict (`cleartextTrafficPermitted="false"`) en `src/main` (E7) ; ZXing QR hors Main Thread + inset bas (E14) ; MapLibre `onPause`/`onStop` avant `onDestroy` (E15) ; anti-double-capture + `BackHandler` (E16) ; résilience Keystore + PBKDF2 sur `Dispatchers.Default` (E13) ; messages d'erreur humains dans `NetworkError`/`SyncWorker`/`OfflineMap` (E18) ; E12 obsolète suite au retrait de FCM.

### Lot 3 — Conformité Play Store UGC, RGPD & Vitrine (C1–C3, C5 final)
- [x] Signaler la photo partagée du coquelicot depuis l’application et vérifier que le signalement ouvert et sa photo sont accessibles dans la console (C1).
- [x] Tester le blocage d’un utilisateur dans l’application. Test confirmé par Antoine (C1).
- [x] Vérifier sur l’APK signé Pieuvre Hub 1.25.3 que les deux liens légaux sont visibles et que la case d’acceptation contrôle l’activation du bouton d’inscription (C1).
- [x] Confirmer la création d’un compte et la validation des CGU par Antoine sur l’APK Pieuvre Hub 1.25.3 (C1).
- [x] Signaler la nouvelle photo chiffrée, vérifier la preuve E2EE et afficher la photo déchiffrée dans la console (C1).
- [x] Confirmer le traitement en console du signalement initial du coquelicot (C1).
- [x] Confirmer à l’aide de deux comptes de recette les effets du blocage dans les deux sens sur l’API de production, en complément du test manuel dans l’application (C1).
- [x] Confirmer que la page `/cgu` est accessible en HTTPS.
- [x] Retirer Firebase Crashlytics et le plugin Google Services du projet Android et des workflows CI/Play Store (remontée de crashs assurée par le diagnostic opt-in custom) (C2).
- [x] Rédiger `/mentions-legales` (éditeur Antoine Bureau — PattouneCorp, auto-hébergement en France, crédits GeoNames CC BY 4.0 / MapTiler / OSM), refondre `/politique-de-confidentialite` (RGPD complet + CSS corrigé) et corriger `/suppression-compte` (C2).
- [x] Déployer la vitrine et le backend (pages `/mentions-legales`, `/politique-de-confidentialite`, `/suppression-compte` et `/api/v1/app-version/android` vérifiées en HTTPS 200, zéro Google Fonts) (C2).
- [x] Corriger la conservation des diagnostics et des rapports de plantage dans le brouillon *Sécurité des données* (C2).
- [ ] Aligner la déclaration *Sécurité des données* sur l’ensemble des versions effectivement distribuées et soumettre la mise à jour (C2).
- [x] Renseigner et enregistrer la déclaration Play Console sur la localisation précise au premier plan (C2).
- [ ] Envoyer les modifications Play Console à Google pour examen et vérifier leur statut.
- [ ] Soumettre la demande d’accès Production avec les réponses factuelles sur le test fermé, puis obtenir la validation de Google.
- [x] Retirer `flux-photo.astro`, `photo-lab/` et `photo-demo-*` et vérifier leur absence du build local de la vitrine (C3).
- [x] Vérifier sur le VPS que les anciennes URL du labo ne servent plus la page ni les images (C3).
- [x] Préparer et compiler les boutons d’installation vers Google Play public (C3).
- [ ] Publier la vitrine de lancement après ouverture de la fiche Play publique (C3).
- [x] Retirer Google Fonts (polices `Lora`/`Inter` embarquées localement dans l'app Android et `Lora`/`Karla`/`IBM Plex Mono` auto-hébergées via `@fontsource` sur la vitrine) (C2).
- [x] Remplacer `android.location.Geocoder` par un géocodeur 100 % hors ligne embarqué (GeoNames CC BY 4.0 : communes, lieux-dits/hameaux et repères naturels + repli `RegionResolver`) (C2).
- [x] Remplacer Google Play Services Location (`FusedLocationProviderClient`) par `LocationManager.GPS_PROVIDER` natif avec timeout 8 s et gestion `COARSE` (C2, E16).
- [x] Remplacer Google Play In-App Updates (`play-app-update`) par une vérification de version auto-hébergée (`GET /api/v1/app-version/android`, synchronisée automatiquement au déploiement/démarrage depuis `app/build.gradle.kts` et surchargeable dans la console admin) (C2).
- [x] Tester sur un compte éphémère la génération du code, son utilisation et la reconnexion via l’API déployée.
- [x] Valider le domaine, déclarer les App Links, prendre en charge les liens avec l’activité ouverte et ajouter les pages `/reset` et `/verify` (C5).
- [ ] Restreindre les quotas MapTiler (plafond gratuit sans dépassement payant + alertes email), puis valider le build **release signé** sur appareil physique.

### Lot 4 — Post-disque serveur *(à lancer après ajout du nouveau disque)*
- [ ] **Sauvegardes automatisées PostgreSQL + MinIO (C8)** : backup quotidien chiffré + test de restauration.
- [ ] **Auto-hébergement des cartes vectorielles (remplacement MapTiler)** : télécharger en une seule fois une archive officielle **PMTiles / OpenFreeMap** (France ~4 Go ou Europe de l'Ouest ~15–20 Go) et la servir depuis `https://florapin.pattounecorp.ovh/maps/...` (sans proxyfier le CDN public OpenFreeMap). Permet les téléchargements hors ligne directement depuis le serveur FloraPin, zéro clé API dans l'APK et zéro tiers externe pour les plans ; évaluer en complément les orthophotos gratuites sans clé de la **Géoplateforme IGN** (`ORTHOIMAGERY.ORTHOPHOTOS`) pour la vue Satellite en France.
