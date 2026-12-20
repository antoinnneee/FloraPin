FloraPin — Optimiseur & Prévisualisation PMTiles (v1.0.0)
=========================================================

Outil local autonome (Python 3.10+, bibliothèque standard uniquement, MapLibre GL JS inclus)
pour simuler, prévisualiser Avant/Après et ré-encoder des archives vectorielles PMTiles v3.

Prérequis
---------
- Python 3.10 ou supérieur dans le PATH (https://www.python.org)

Utilisation rapide (Windows)
----------------------------
1. (Optionnel) Lancer `download-france.bat` pour télécharger l'extrait France métropolitaine
   Protomaps (z0–z14, ~4,5 Go) dans le dossier `data\france.pmtiles` via `bin\pmtiles.exe`.
   Vous pouvez aussi déposer n'importe quel fichier `.pmtiles` v3 dans `data\` ou le choisir
   via « Parcourir… ».
2. Double-cliquer sur `launch.bat` : ouvre http://127.0.0.1:8765 dans votre navigateur.
3. Ajuster les sliders (zoom max, apparition & taille min. des bâtiments, précision extent,
   simplification Douglas-Peucker, compression gzip, langues, tags 3D/métadonnées) et
   comparer en direct la carte Original vs Optimisé grâce au rideau glissant.
4. Cliquer sur « Optimiser le .pmtiles » pour générer l'archive PMTiles v3 ré-encodée.

Utilisation rapide (Linux / macOS)
----------------------------------
  ./launch.sh
  (ou : python3 server.py)
