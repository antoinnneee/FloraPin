# Design QA — Galerie photo-first

**Source visuelle**

`C:\Users\Antoine\.codex\generated_images\019f92fd-881a-76a3-acfc-df96f6c2130e\call_KRQJeW788N5J8ge4tc37klWV.png`

**Implémentation capturée**

`C:\Users\Antoine\Documents\FloraPin\screenshots\florapin-camera-one-third.png`

**Viewport et normalisation**

- Source : `852 × 1846 px`, ratio `0,462`.
- Implémentation Android : `1080 × 2340 px`, écran émulé à `420 dpi`, soit environ `411 × 891 dp`.
- Taille CSS : sans objet pour cette interface native Jetpack Compose.
- Comparaison normalisée : l’implémentation a été réduite à `852 × 1846 px`, sans déformation, puis placée à côté de la source.
- Chrome système : les barres d’état et de navigation Android restent visibles dans la capture d’implémentation ; elles ne sont pas comptées comme dérive de l’interface.

**État comparé**

- Thème clair, galerie authentifiée.
- Juillet 2026, huit médias locaux issus des photos botaniques du projet, densité « Confort ».
- Compteurs d’identification, d’amis et de notifications à zéro dans la capture ; les badges restent conditionnels dans l’implémentation.

**Évidence plein écran**

`C:\Users\Antoine\Documents\FloraPin\screenshots\florapin-camera-height-before-after.png`

La comparaison avant/après conserve exactement le même viewport et les mêmes photos. Seule la hauteur du bouton photo et de son berceau change : l’action reste centrale et prioritaire, mais elle occupe moins de hauteur au-dessus de la barre.

**Évidence ciblée**

`C:\Users\Antoine\Documents\FloraPin\screenshots\florapin-camera-height-before-after-focus.png`

Le recadrage confirme que le bouton de `72 dp` dépasse désormais de `24 dp`, soit environ un tiers de sa taille. La mesure raster donne `64 px` de dépassement pour `189 px` de diamètre visible (`33,9 %`). Le berceau conserve `8 dp` d’espace concentrique et se raccorde à la base par deux transitions arrondies.

**Findings**

- Aucun écart P0, P1 ou P2 ne subsiste.
- [P3] La maquette emploie une icône d’appareil photo blanche ; l’implémentation conserve l’icône botanique multicolore de FloraPin. Ce choix maintient la cohérence avec les assets existants sans réduire l’affordance.
- [P3] La source utilise une typographie de mois plus éditoriale. L’implémentation conserve la typographie du thème Android afin de rester cohérente avec les autres écrans.
- Typographie : hiérarchie, poids, tailles, interlignage, troncature et lisibilité sont cohérents ; les libellés courts de navigation restent entièrement visibles.
- Espacement et rythme : quatre destinations symétriques, base fine, berceau circulaire concentrique et contenu photo prolongé jusqu’au bord inférieur de l’écran, derrière la navigation flottante.
- Couleurs : vert primaire, menthe de l’action photo et accent lavande sont cohérents avec les tokens FloraPin. Le thème sombre utilise un fond et des surfaces presque noirs, des contours adoucis et un vert clair lisible sans altérer les photos.
- Images : les sujets diffèrent volontairement, car la capture utilise de vraies images de démonstration disponibles dans le projet. Le cadrage, la netteté, les rayons et le traitement en dégradé restent fidèles à la direction visuelle.
- Copie : les libellés français sont courts, cohérents et non tronqués.
- Accessibilité : les utilitaires de tête conservent des cibles tactiles de `48 dp`; la photo centrale mesure `72 dp`; les actions disposent de descriptions sémantiques.

**Historique des itérations P0/P1/P2**

1. Premier rendu — [P1] le mode « Confort » produisait trois colonnes et réduisait trop les photos ; les légendes étaient détachées sous les images.
   - Correctifs : seuil « Confort » porté à `150 dp`, cartes photo verticales, libellés blancs superposés sur un dégradé, titre de marque en vert primaire et surface inférieure blanche.
   - Évidence après correctif : `gallery-design-qa-comparison.png` montre deux colonnes et une hiérarchie photo-first alignée avec la source.
2. Second rendu — [P2] la bottom bar restait un rectangle épais sur toute la largeur, alors que la priorité de hauteur devait être réservée à la photo.
   - Correctifs : hauteur portrait réduite de `80 dp` à `64 dp`, icônes secondaires ramenées à `28 dp`, surface native redessinée avec une remontée centrale de `30 dp`, des épaules courbes et des coins supérieurs de `22 dp`.
   - Évidence après correctif : `bottom-bar-design-qa-focus.png` montre que les quatre destinations restent sur une base fine tandis que seule la photo bénéficie du volume vertical supplémentaire.
3. Troisième rendu — [P2] la base était affinée mais le dessus du berceau conservait un plateau, ce qui donnait encore une impression trop carrée autour de la photo.
   - Correctifs : suppression complète du plateau, remplacement par deux courbes de Bézier continues avec tangentes horizontales, remontée portée à `36 dp` et demi-largeur resserrée à `58 dp`.
   - Évidence après correctif : `bottom-bar-rounded-design-qa-focus.png` montre un dôme fluide qui épouse le bouton circulaire sans angle ni rupture.
4. Quatrième rendu — aucun écart P0/P1/P2. La courbe est continue, la base reste fine et les quatre destinations conservent leur alignement.
5. Cinquième rendu — [P2] le `Scaffold` réservait encore toute la hauteur du dôme, ce qui arrêtait les photos à l’ancienne position de la barre ; l’espace blanc autour du bouton paraissait plus étroit sur les côtés qu’en haut.
   - Correctifs : le layout ne réserve plus que la base de `64 dp` plus l’inset système, tandis que le dôme est dessiné vers le haut ; le berceau extérieur est maintenant un cercle centré sur le bouton, de rayon `rayon du bouton + 8 dp`, raccordé à la base par des épaules courbes.
   - Évidence après correctif : `bottom-bar-content-qa-focus.png` montre les photos jusqu’à la nouvelle position de la base et un espacement blanc uniforme en haut et sur les côtés.
6. Sixième rendu — aucun écart P0/P1/P2. Le contenu, le berceau et le bouton photo respectent la géométrie attendue.
7. Septième rendu — [P2] malgré la remontée du dessin de la barre, le `Scaffold` transmettait toujours sa hauteur comme padding inférieur au `NavHost`, ce qui tronquait encore la galerie au-dessus de la navigation.
   - Correctif : sur les quatre routes racine, le `NavHost` n’applique plus le padding inférieur du `Scaffold`; la barre devient une vraie superposition et le contenu conserve toute la hauteur de l’écran.
   - Évidence après correctif : `bottom-bar-full-bleed-qa-focus.png` montre la troisième rangée qui se poursuit derrière le dôme et la base jusqu’au bord inférieur.
8. Huitième rendu — aucun écart P0/P1/P2. La galerie est maintenant plein écran sous la navigation flottante.
9. Neuvième rendu — aucun écart P0/P1/P2 dans la comparaison clair/sombre. Les mêmes photos sont chargées dans les deux états et la superposition de la barre reste identique.
10. Dixième rendu — [P2] le bouton photo dépassait encore d’environ deux tiers de sa hauteur, donnant trop de poids vertical à l’action centrale.
   - Correctifs : dépassement fixé à `cameraSize / 3` (`24 dp` en portrait, `16 dp` en paysage), berceau ramené à ce dépassement plus l’espace concentrique, et arc circulaire limité à la partie visible avec raccords quadratiques adoucis.
   - Évidence après correctif : `florapin-camera-height-before-after-focus.png` montre le bouton abaissé sans modifier la base, les quatre onglets ni la continuité des photos.
11. Onzième rendu — aucun écart P0/P1/P2. Le dépassement mesuré est de `33,9 %`, conforme à la cible approximative d’un tiers.

**Vérifications techniques et interactions**

- Compilation Kotlin, assemblage APK debug et tests unitaires : réussis.
- Test instrumenté de lancement de la galerie avec données Room réalistes et capture à la taille cible : réussi.
- Vérification ciblée du plein écran : huit fichiers photo locaux ont été chargés avant les captures ; aucun placeholder n’est visible en thème clair ou sombre.
- Mesure ciblée du bouton : `64 px` au-dessus de la base pour `189 px` de diamètre visible, soit `33,9 %`.
- Accès visibles vérifiés : identification, amis, notifications, carte, filtre/tri et capture centrale.
- Navigation câblée vers les routes existantes pour ces accès ; la carte revient désormais à la galerie au retour.
- Logcat Android : aucune exception fatale relevée pendant la capture.
- Limite résiduelle : ce passage QA visuel n’automatise pas un aller-retour complet sur chacune des six destinations.

**Implementation Checklist**

- [x] Action photo centrale et surélevée.
- [x] Bouton photo abaissé avec un dépassement d’environ un tiers.
- [x] Base fine avec hauteur augmentée uniquement autour de la photo.
- [x] Silhouette courbe, sans surface rectangulaire uniforme.
- [x] Espace identique entre le bouton photo et son berceau en haut et sur les côtés.
- [x] Photos prolongées jusqu’au bord inférieur, derrière toute la barre flottante.
- [x] Quatre destinations équilibrées autour de la photo.
- [x] Accès direct aux identifications, amis et notifications.
- [x] Carte placée à droite de la recherche.
- [x] Filtre, tri et densité regroupés dans le champ de recherche.
- [x] Galerie « Confort » en deux colonnes avec légendes intégrées.
- [x] Capture comparée à la maquette au même ratio.
- [x] Captures clair et sombre au même viewport, avec les mêmes photos chargées.

final result: passed

---

# Design QA — Fiche détail : espèce et identification

**Source visual truth path**

`C:\Users\Antoine\Documents\FloraPin\.codex-remote-attachments\019f9942-3037-72d3-a08e-8baddac11465\48f4478c-2f1d-4c7a-a0d4-7b36435bb30c\1-Photo-1.jpg`

**Implementation screenshot path**

- Aperçu avec espèce :
  `C:\Users\Antoine\Documents\FloraPin\screenshots\florapin-detail-species.png`
- Notes vides :
  `C:\Users\Antoine\Documents\FloraPin\screenshots\florapin-detail-notes-empty.png`
- Création d'une note :
  `C:\Users\Antoine\Documents\FloraPin\screenshots\florapin-note-dialog.png`
- Deux notes :
  `C:\Users\Antoine\Documents\FloraPin\screenshots\florapin-note-two.png`
- Édition de l'espèce :
  `C:\Users\Antoine\Documents\FloraPin\screenshots\florapin-species-dialog.png`

**Viewport et état**

- Source : `500 × 1280 px`, écran Android en thème clair, fiche détail ouverte
  sur l'onglet Aperçu.
- Implémentation : `1080 × 2400 px`, AVD `Medium_Phone_API_36.1` à `420 dpi`,
  soit environ `411 × 914 dp` avec le chrome Android.
- Taille CSS : sans objet pour cette interface native Jetpack Compose.
- États contrôlés : aperçu avec espèce, notes vides, création d'une note,
  affichage de deux notes et dialogue d'édition de l'espèce.

**Évidence plein écran et ciblée**

- La source a été ouverte à sa résolution originale. Elle montre le libellé
  « Espèce » comprimé à une lettre par ligne.
- La capture `florapin-detail-species.png` confirme que le libellé « Espèce »
  reste horizontal et que sa valeur occupe la largeur restante.
- Les captures Notes montrent le parcours complet vide → dialogue → deux cartes.
  Le dialogue d'espèce est vérifié séparément, car il constitue un état modal
  ciblé qui ne peut pas être jugé lisiblement dans la vue plein écran.

**Findings**

- Aucun écart P0, P1 ou P2 ne subsiste dans les états capturés.
- Typographie et retours : le libellé d'espèce est horizontal ; le titre, les
  cartes de notes et les dialogues restent lisibles à la densité cible.
- Espacement et rythme : les actions ciblées remplacent le bouton flottant
  global sans masquer le contenu ; les notes sont séparées en cartes régulières.
- Couleurs : les surfaces menthe, le vert primaire et les contrastes reprennent
  les tokens existants de FloraPin.
- Images et icônes : les vraies photos et les icônes botaniques existantes sont
  conservées, nettes et correctement recadrées.
- Copie : les mentions d'état demandées sont absentes ; les actions
  « Nouvelle note » et « Modifier le nom de l'espèce » sont explicites.
- Interactions : création de deux notes, affichage séparé, suppression des deux
  notes de test et ouverture/annulation de l'éditeur d'espèce vérifiées.
- Logcat : aucune exception fatale ni ANR FloraPin pendant le parcours.

**Historique de comparaison P0/P1/P2**

1. Capture source : quatre problèmes visibles ou signalés ci-dessus.
2. Correctifs appliqués et compilation/tests/lint réussis.
3. Première tentative bloquée : `emulator.exe -list-avds` ne voyait aucun profil.
4. Le chemin `ANDROID_AVD_HOME=C:\Users\Antoine\.android\avd` a permis de
   retrouver et lancer `Medium_Phone_API_36.1`.
5. Les cinq captures post-correctif ne montrent plus d'écart P0/P1/P2.

**Implementation Checklist**

- [x] Libellé « Espèce » maintenu horizontalement.
- [x] Nom long sur l'espace restant, quatre lignes maximum.
- [x] Bouton de demande d'identification à la place du titre vide.
- [x] Mentions d'état supprimées.
- [x] Mode Modification global retiré.
- [x] Notes multiples créées, affichées et supprimées.
- [x] Éditeur d'espèce accessible directement depuis le titre.
- [x] Capture Android post-correctif et comparaison visuelle.

final result: passed
