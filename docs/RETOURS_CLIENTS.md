# Retours clients — FloraPin

Ce document consigne les retours utilisateurs (bugs, irritants UX et suggestions) remontés sur l'application FloraPin.

---

## 2026-12-16 — Commenter la photo d’un ami ou y réagir en plein écran

- **Type :** Demande de fonctionnalité
- **Statut :** Ouvert (à étudier)
- **Priorité :** À définir

### Retour utilisateur (reformulé)
Quand il regarde la photo d’un ami en plein écran, l’utilisateur souhaite pouvoir lui envoyer un commentaire ou ajouter une réaction à la photo sans quitter cette vue.

[Voir la capture de la photo en plein écran](retours/2026-12-16-photo-ami.jpg)

---

## 2026-12-15 — Photo limitée à une bande étroite dans le comparateur avant/après

- **Type :** Bug d’affichage signalé
- **Statut :** Correction testée sur émulateur Android 16, à confirmer sur téléphone et tablette
- **Priorité :** À définir

### Observation d’après la capture
Dans le comparateur « Originale / Améliorée » de FENet Nano V8.1, la photo occupe une étroite bande verticale au centre de l’écran. De larges zones noires de chaque côté réduisent la surface disponible pour comparer les détails de la fleur.

### Correction et vérification
Le comparateur limite le zoom aux bords de la zone disponible et conserve les proportions de la photo. Une photo verticale conserve des marges quand elle est affichée en entier. Le test `zoomedPortraitCanFillLandscapeViewport` vérifie qu’en zoomant, les deux images occupent la largeur de la vue et que le séparateur glisse au-delà des limites initiales. Le test `editorSurvivesRotationDuringAnalysisAndConfirmation` vérifie le maintien des réglages et la sauvegarde lors des rotations.

[Voir la capture fournie](retours/2026-12-15-comparateur-fenet.jpg)

---

## 2026-12-12 — Pouvoir exporter la photo d’origine hors de FloraPin

- **Type :** Demande de fonctionnalité
- **Statut :** Ouvert (à étudier)
- **Priorité :** À définir

### Retour utilisateur (reformulé)
L’utilisateur ne trouve pas comment récupérer le fichier d’origine d’une photo pour l’utiliser en dehors de FloraPin. Il souhaite pouvoir enregistrer une copie de l’image telle qu’elle a été prise, avant toute amélioration.

---

## 2026-12-12 — Aucun changement visible après un appui sur « Améliorer la photo »

- **Type :** Problème d’amélioration photo
- **Statut :** Effet très faible reproduit sur une capture. À confirmer sur le fichier original.
- **Priorité :** À définir

### Retour utilisateur (reformulé)
L’utilisateur ne voit aucune différence entre la photo d’origine et le résultat après avoir appuyé sur « Améliorer la photo ».

### Diagnostic du 12 décembre 2026

Test local des deux modèles ONNX extraits de l’APK 1.27.0 de Pieuvre Hub,
sur la partie photo de la capture (490 × 1 010 px, hors commandes). Même
découpage que sous Android, mesure avant l’encodage WebP. L’écart absolu
moyen par canal sur 255 atteint 0,29 pour Nano V8 et 0,33 pour Large V8.
Sur 86 % des pixels avec Large, aucun canal ne varie de plus d’un niveau.
Même avant la modulation d’intensité, l’écart moyen de Large reste à 0,86.
Ces chiffres mesurent le changement, sans établir la qualité de la restauration.
La capture ne permet pas de vérifier quel traitement a été appliqué sur le téléphone.

### À vérifier
Comparer le fichier original, la sortie du modèle et la version affichée dans
la galerie au même niveau de zoom. Tester les forts bougés avec plusieurs
échelles et des photos de référence nettes pour vérifier la fidélité des détails.

---

## 2026-12-11 — Aucun indicateur lors de la récupération des photos après réinstallation

- **Type :** Irritant UX / Bug d'affichage
- **Statut :** Ouvert (à traiter)
- **Priorité :** Moyenne
- **Composants concernés :** `GalleryScreen.kt`, `SyncStatusStore.kt`, `ProfileScreen.kt`, `PhotoSyncEngine.kt`, `SyncWorker.kt`

### Message utilisateur (verbatim)
> « Bonjour, je viens de réinstaller FloraPin sur mon téléphone et je me suis reconnecté à mon compte. Quand j'ai ouvert l'application, ma galerie était complètement vide et je ne savais pas si mes photos étaient perdues ou si c'était en train de charger. Il n'y a rien qui indique que la synchronisation avec le cloud est en cours ! J'ai attendu un moment sans trop savoir quoi faire avant de voir mes photos apparaître petit à petit. Ce serait vraiment rassurant d'avoir un message ou une barre de chargement pour dire que les photos sont en train d'être récupérées. »

### Résumé technique
- `SyncStatusStore` expose bien l'état `SyncOutcome.RUNNING`, mais il n'est actuellement observé que dans l'onglet Profil / Configuration (`ProfileScreen.kt`).
- `GalleryScreen.kt` n'affiche aucun bandeau ni état d'attente global pendant la première passe de synchronisation après réinstallation/connexion.
