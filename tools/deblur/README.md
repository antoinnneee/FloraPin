# Amélioration des photos

## FENet Nano V8.3

Depuis FloraPin, avec Python et le projet voisin FloraPin-Enhance contenant
`enhance/v83.py`, les données historiques et `data/flowers-ext-v1`, lancer
ou reprendre le même cycle avec la commande suivante.

```powershell
python tools/deblur/resume.py --stage 83 --run fleurs
```

Le premier lancement vérifie le SHA-256 de `nano-v8.1-suite4-resume/best.pt`
(étape 732 250), initialise un nouvel optimiseur et mesure la référence à
l’étape locale zéro. Par défaut, 50 000 étapes avec montée progressive sur
500 étapes puis décroissance cosinus. `--extra` fixe la durée à la création,
`--every` règle la validation et la sauvegarde (500 par défaut).
Une relance restaure `runs/nano-v8.3-fleurs/last.pt`. Pour un cycle distinct,
choisir un autre nom. `--dry-run` contrôle les entrées sans entraîner.

Chaque lot mélange 7 paires de l’extension lues sur disque, 2 fleurs historiques,
4 RealBlur-J et 3 SIDD-CC. Le tableau de bord `outputs/monitor/index.html`
compare le gain PSNR sur les paires dégradées d’un tirage fixe de 512 paires
de validation. Le score historique est augmenté de ce gain. Un candidat
doit aussi respecter les seuils historiques et conserver le gain initial
sur l’extension. Le jeu de test reste réservé à l’évaluation finale.

## Reprendre l’entraînement FENet

Depuis la racine de FloraPin, utiliser Python avec les dépendances de
`FloraPin-Enhance/requirements-train.txt`. Le projet voisin doit contenir
les données et sauvegardes locales. Indiquer son chemin avec `--project`
s’il est installé ailleurs.

```powershell
python tools/deblur/resume.py --model nano --stage 81 --run essai --extra 1000 --lr-scale 0.25 --every 250 --dry-run
python tools/deblur/resume.py --model nano --stage 81 --run essai --extra 1000 --lr-scale 0.25 --every 250
# Après interruption
python tools/deblur/resume.py --model nano --stage 81 --run essai --every 250
```

Le script charge `last.pt` du modèle choisi (`nano` ou `large`, version
`81` ou `82`) et conserve les poids, la moyenne mobile et l’optimiseur.
Sans `--extra`, il poursuit le cycle prévu. Sur une nouvelle copie,
`--extra` démarre un cycle cosinus supplémentaire à 25 % des taux initiaux
par défaut, avec un minimum de 0,000004. Pour prolonger la copie `suite`
depuis son dernier point de sauvegarde, lancer
`python tools/deblur/resume.py --from-run suite --run suite2 --extra 10000`.
Après interruption, reprendre avec `python tools/deblur/resume.py --run suite2`.
Sans `--from-run`, une nouvelle copie repart du modèle initial.
Les validations et sauvegardes ont lieu toutes les
500 étapes par défaut et à la fin, ici dans
`FloraPin-Enhance/runs/nano-v8.1-essai-resume`.
La simulation vérifie le chargement du modèle sans préparer les données.

## Utilisation Android

Ouvrir une photo personnelle dans la galerie, puis « Améliorer la photo ».
Le modèle **FENet Nano V9.1** est intégré dans l’application et se lance
directement hors ligne (l’ancien mode `FENet Large V8.1` a été retiré et
`Nano V9.1` remplace `Nano V8.3` : il le dépasse sur les jeux haute résolution,
le bruit capteur réel `SIDD-CC`, `Codec CID22`, les trajectoires complexes et
les 4 AUC du diagnostic tout en étant ~1,4× plus rapide par tuile). Une photo
disponible uniquement sur le serveur nécessite une connexion pour récupérer
l’original.

Le calcul s’effectue sur le téléphone. Il peut durer plusieurs minutes pour
une grande photo. Sur les grandes images, le centre apparaît en premier
pour comparer pendant que le reste de la photo est traité. Le bouton
« Appliquer » apparaît après la préparation du WebP complet.

Après le calcul, choisir « Restauration seule » pour la correction locale,
« Naturel » (par défaut) pour relever doucement les ombres ou « Sublimé »
pour renforcer également le contraste et les couleurs selon la scène.
Le curseur mélange l’original et le rendu choisi. À 0 %, l’original reste
intact et la validation est désactivée. À 100 %, le rendu est intégral.
Les ajustements repartent de la même base sans relancer FENet. Le fichier
à valider est recalculé après une courte pause du curseur.

La rotation de l’écran conserve la session, y compris les réglages, le
calcul et la sauvegarde. En paysage, les commandes défilent à côté de la
photo. Le zoom peut occuper toute la zone de comparaison. Cette session
temporaire ne survit pas à l’arrêt du processus Android.

Pincer pour zoomer et faire glisser la séparation pour comparer.
« Garder l’originale » ferme l’éditeur sans enregistrement. « Appliquer »
remplace la photo par la version WebP affichée et utilise la synchronisation
habituelle. Vérifier les détails de la fleur avant de confirmer, surtout sur
les images compressées.

### Intégration

L’export ONNX mobile de FloraPin-Enhance est inclus sans compression dans
`app/src/main/assets/models/fenet/` et lu directement dans l’APK. Le graphe
mobile (`opset 17`) élague les 4 canaux de diagnostic inutilisés à l’inférence,
supprime le remplissage redondant sur les tuiles multiples de 4 et intègre un
**court-circuit natif ONNX `If`** : lorsque `mean(alpha_core) < 0,02` (hors
bordure de 4 cellules = 16 px), la tuile est retournée telle quelle via
`Identity` sans exécuter le corps du réseau (~5–6 ms au lieu de ~65–70 ms sur
les zones déjà nettes). Les anciens fichiers téléchargés sont retirés au
démarrage dans le répertoire privé `no_backup/deblur`.

| Modèle | Source dans FloraPin-Enhance | Taille | SHA-256 |
| --- | --- | ---: | --- |
| `nano-v9.1.onnx` | `runs/nano-v9.1-suite/mobile-ee.onnx` (EMA 224k étapes cumulées, court-circuit `0,02`) | 1 702 855 octets | `9a0f8193c982d9feb8500836fae7369127a61b296ce5aaca3442ca95e635a5cc` |

L’entrée `input` et la sortie `output` ont la forme 1 × 3 × H × W
en RVB float32 normalisé entre 0 et 1. Chaque dimension utile est un
multiple de quatre ajusté à la photo, jusqu’à 240 pixels ou 128 sur les
appareils déclarés à faible mémoire. Le moteur ajoute 32 pixels de contexte
réfléchi de chaque côté (adapté au champ réceptif de `Nano V9.1`). Le rendu
conserve les dimensions après orientation, dans les limites du profil
d’enregistrement et du budget mémoire du décodage. L’ancien agrandissement ×4
a été retiré.

Pour une image de 4 000 × 3 000 pixels, la grille habituelle comporte
17 × 13 tuiles au lieu de 50 × 38. À partir de six tuiles, les une à quatre
tuiles centrales donnent l’aperçu. Ces pixels servent aussi au résultat
final. L’aperçu précède la compression WebP.

Le test instrumenté `com.florapin.app.capture.FENetSpeedTest` se lance avec
l’argument `fenetBenchmark=true`. Le journal `FENetSpeed` indique les durées
de restauration en millisecondes pour une mire de 480 × 320 pixels. Écarter
le premier passage puis prendre la médiane des trois suivants. Le test
inclut l’ouverture de la session ONNX, hors décodage et encodage.

Pour vérifier le modèle sur émulateur depuis la racine du dépôt,
lancer sous PowerShell

```powershell
.\gradlew.bat connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.florapin.app.capture.FENetTest,com.florapin.app.detail.GalleryPhotoEnhancementTest,com.florapin.app.detail.PhotoComparisonViewTest,com.florapin.app.detail.PhotoEditorRotationTest"
```

## Essai historique de défloutage sur PC

Les scripts suivants concernent les anciens modèles. Leurs sorties restent
sur le PC, en dehors des ressources de l’application.

Cet essai compare les modèles à résolution constante sur
les [quatre photos du site](../../landing/public/img/).
Les images restent sur le PC. Aucune photo de la galerie n'est modifiée.

## Reproduire

Depuis la racine du dépôt, avec Python 3.13 et un environnement dédié déjà
activé, installer les dépendances puis exécuter le script. Pour utiliser le
GPU, installer au préalable la variante de PyTorch compatible avec la machine.

```powershell
python -m pip install torch==2.7.1 numpy==2.2.6 opencv-python==4.12.0.88 pillow==11.3.0 scikit-image==0.25.2 einops==0.8.1 onnxruntime==1.23.2
python tools/deblur/compare.py
```

Le premier lancement télécharge les architectures et les poids dans
`build/deblur/` et vérifie leur SHA-256 avant chargement. Sources des modèles
[RT-Focuser](https://github.com/ReaganWu/RT-Focuser) et
[Restormer](https://github.com/swz30/Restormer) avec les
[poids de défocalisation pour une seule photo](https://huggingface.co/deepinv/Restormer/blob/main/single_image_defocus_deblurring.pth).
Le script réécrit ses résultats locaux dans `dist/deblur/`. Ouvrir
`index.html` dans ce dossier pour consulter les PNG et `mesures.csv`.

## Protocole

Sur chaque photo, on conserve un témoin et on simule quatre dégradations
avec des noyaux uniformes, horizontaux ou circulaires. Le filtrage précède
le découpage de la même zone de 256 × 256 pixels pour chaque modèle.
Un cinquième témoin montre le premier plan déjà flou des fleurs bleues.
Il n'existe pas de référence nette pour ce premier plan.

Les mesures portent sur les 224 × 224 pixels centraux en RVB après arrondi
sur 8 bits. Le CSV donne la similarité structurelle (SSIM), le rapport
signal sur bruit de crête (PSNR en dB, vide pour deux images identiques)
et l'écart absolu moyen (MAE sur 255). Sur les témoins, ces indicateurs
mesurent uniquement la fidélité à l'image fournie.

## Résultats du 12 décembre 2026

SSIM moyen sur les quatre fleurs, avec 1 pour une reproduction exacte.

| Situation | Entrée | RT-Focuser ONNX | RT-Focuser PyTorch | Restormer |
|---|---:|---:|---:|---:|
| Sans flou ajouté | 1,000 | 0,958 | 0,959 | 0,901 |
| Bougé horizontal de 5 px | 0,865 | 0,889 | 0,889 | 0,808 |
| Bougé horizontal de 11 px | 0,632 | 0,758 | 0,758 | 0,624 |
| Disque de rayon 2 px | 0,857 | 0,869 | 0,870 | 0,839 |
| Disque de rayon 4 px | 0,650 | 0,689 | 0,690 | 0,851 |

Médianes sur les 21 extraits après un passage de préchauffage, transferts
compris et hors décodage et encodage des photos. RT-Focuser ONNX FP16 prend
333 ms sur CPU avec quatre threads. Sur RTX 3050 en PyTorch FP32, RT-Focuser
prend 28 ms et Restormer 239 ms. Les matériels diffèrent entre ONNX et
PyTorch. Ces mesures ne permettent pas de prédire la latence Android.

RT-Focuser améliore le SSIM des huit cas de bougé. Restormer obtient le
meilleur score sur les quatre défocalisations de rayon 4 px, mais dégrade
la moyenne à 2 px. Sur les fleurs bleues du premier plan, il précise certains
contours et lisse les feuilles. Les détails reconstitués restent incertains.
Ces essais sur des extraits WebP ne valident ni la fidélité botanique ni
la qualité sur des photos originales de téléphone en pleine résolution.
Conserver un aperçu facultatif avec validation explicite.
