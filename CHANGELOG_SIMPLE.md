# Les nouveautés de FloraPin

Ce que l'application vous apporte de nouveau, version après version — sans jargon.

> ⚠️ **Règle d'ajout (pour l'équipe, masquée sur le site).** Ce fichier est le
> changelog **public**, affiché sur la page « Nouveautés » de florapin.fr.
> Consigner chaque modification dans `CHANGELOG.md`. Ajouter ici un résumé
> **compréhensible par tout le monde** uniquement pour les changements visibles.
> - Une phrase par nouveauté, à la place de l'utilisateur : ce qu'il peut faire,
>   pas comment c'est codé.
> - Jamais de nom de fichier, de classe, d'endpoint, de table ni de numéro de
>   tâche. Pas d'anglais technique.
> - Trois rubriques seulement : **Nouveau**, **Amélioré**, **Réparé**. Ce qui
>   n'a aucun effet visible pour l'utilisateur (tests, CI, refactorisations)
>   n'est **pas** mentionné.
> - On ajoute sous « En préparation », puis on bascule dans une version datée
>   lors d'une publication, en même temps que `CHANGELOG.md`.

## En préparation

### Nouveau
- L’autocomplétion des plantes intègre désormais plus de 34 000 espèces (France et outre-mer, noms français et locaux) directement dans l’application, disponible instantanément hors ligne et sans envoyer ce que vous tapez au serveur ; la saisie libre reste possible pour tous vos noms locaux.
- Vous pouvez désormais corriger, ajouter ou retirer manuellement la localisation GPS d’une fleur depuis sa fiche détail (saisie ou collage de coordonnées, position actuelle ou suppression).

### Amélioré
- La prise de photo est désormais beaucoup plus réactive : le déclenchement part dès que vous posez le doigt sur le bouton, l’appareil photo profite du mode de capture instantanée lorsque votre téléphone le prend en charge, la photo s’affiche tout de suite sans attendre le signal GPS (la position continue de se compléter en arrière-plan) et le pré-chargement du GPS démarre dès l’ouverture de l’appareil photo.
- La localisation GPS est mieux sécurisée lors de la prise de photo : l’application ignore les positions devenues trop anciennes après une mise en veille ou un déplacement.
- Les photos sont désormais capturées et compressées en haute qualité jusqu’à 12,6 mégapixels (4 096 pixels de côté), pour une meilleure réactivité et des fichiers plus légers sans perte visible à l’écran.
- Le visionneur de photo plein écran permet désormais de masquer les contrôles d’un simple appui pour admirer la photo sans distraction, d’afficher les commentaires et les infos dans un panneau en bas tout en gardant la photo visible, de télécharger ou partager une photo directement vers une autre application, et de supprimer une seule photo d’un groupe avec possibilité d’annuler.

### Réparé
- L’autocomplétion des noms d’espèces fonctionne désormais bien sur Android (y compris hors ligne) et la liste de suggestions reste défilable au-dessus du clavier.
- Lorsque vous retirez ou changez l’espèce d’une fleur depuis un autre appareil, la modification est désormais correctement répercutée sur Android.
- Dans la galerie, l’indicateur de récupération des photos reste affiché lorsqu’une synchronisation reprend après une coupure partielle, et le glisser-pour-actualiser attend désormais la fin de la synchronisation.
- Les photos indisponibles ne laissent plus de carte blanche. Si une fiche semble en double, vous pouvez la vérifier avant de la supprimer.
- Dans la version Preview, l’application ne se ferme plus après avoir validé l’écran « Comment partages-tu ? » lors du premier lancement.
- Sur Android, l’amélioration photo utilise moins de mémoire sur les téléphones modestes, les liens vers les conditions d’utilisation et la politique de confidentialité ne provoquent plus de plantage sans navigateur, et deux libellés retrouvent leurs accents.
- Sur le site web, la page de réinitialisation de mot de passe propose un bouton « Copier » et un lien adapté à la bêta fermée, et la page de suppression de compte indique le bon chemin dans l’application.
- Sur le compagnon Windows, les photos chiffrées exportées en qualité d’origine sont désormais enregistrées directement en WebP (lisibles sans manipulation) et il est possible d’effacer l’espèce d’une fiche.

## Version 1.32.1 — 20 décembre 2026

### Réparé
- En cas d’échec de la synchronisation cloud, la date de dernière synchronisation réussie n’est plus remplacée par l’heure de la tentative échouée.
- Lorsqu’une photo reste à récupérer ou n’est plus disponible en ligne, l’application affiche un message plus clair et évite les échecs de synchronisation en boucle.
- La carte affiche désormais correctement les photos chiffrées partagées par vos amis, avec une gestion plus fluide de la mémoire.
- La restauration d’une sauvegarde ZIP préserve le chiffrement de vos fleurs et relance automatiquement le téléchargement des photos manquantes.
- Les données locales et clés de chiffrement ne sont plus incluses dans les sauvegardes automatiques du téléphone vers le cloud.
- Meilleure compatibilité avec les téléphones Android 15 et 16 récents.

## Version 1.32.0 — 20 décembre 2026

### Nouveau
- L’amélioration d’image hors ligne est désormais proposée en option expérimentale dans Profil › Configuration › Fonctionnalités expérimentales (désactivée par défaut).

### Amélioré
- L’amélioration des photos passe à la nouvelle génération (V9.1), plus efficace sur le flou et le grain, et ignore automatiquement les zones déjà nettes pour traiter les photos plus rapidement.
- Dans « Améliorer la photo », l’amélioration hors ligne démarre directement sans étape de choix de mode, et l’application est plus légère à télécharger.

## Version 1.31.0 — 19 décembre 2026

### Amélioré
- Le mode rapide d’amélioration des photos passe en V8.3 pour mieux restaurer les détails fins des photos de fleurs haute résolution.

## Version 1.30.0 — 15 décembre 2026

### Nouveau
- Dans « Améliorer la photo », choisissez « Restauration seule », « Naturel » ou « Sublimé », puis réglez l’intensité de 0 à 100 % sans attendre une nouvelle analyse.

### Réparé
- Tournez le téléphone sans perdre vos réglages ni interrompre la retouche. Le zoom des photos verticales utilise désormais toute la zone de comparaison en paysage.

## Version 1.29.0 — 15 décembre 2026

### Amélioré
- Les photos isolées s’affichent directement sur la carte. En zoomant, vous pouvez toucher les photos autour d’un groupe ou « +N » pour voir les autres.

## Version 1.28.0 — 14 décembre 2026

### Amélioré
- Sur la carte, zoomez puis touchez une fleur numérotée pour parcourir les photos du lieu sans masquer les rues. Le fond de carte peut aussi suivre le mode sombre du téléphone.

### Réparé
- Les noms de communes et de lieux-dits sont à nouveau disponibles hors ligne là où seule la région s’affichait.

## Version 1.27.0 — 14 décembre 2026

### Nouveau
- En haut du profil, touchez « Donner mon avis » pour nous envoyer une suggestion ou signaler un problème par e-mail.
- Dans « Améliorer la photo », deux modes hors ligne remplacent l’agrandissement. Essayez Nano pour réduire le grain ou Large si la photo a bougé. Zoomez pour comparer avant de choisir la version à garder.

### Amélioré
- La retouche des grandes photos est plus rapide. Vous pouvez déjà comparer le centre de l’image pendant que le téléphone termine le traitement.
- Sur l’accueil, retrouvez la recherche, le tri et l’affichage à côté du mois.
- Touchez le bandeau des nouvelles demandes pour aider vos amis, ou retrouvez toutes les demandes dans « Partagées » puis « Identification ».
- Dans « Profil », retrouvez vos amis et vos invitations sous votre photo, puis vos badges et vos dernières fleurs.
- Vous pouvez envoyer vos avis et vos demandes de récupération de mot de passe à la même adresse, pattounecorp@gmail.com.

### Réparé
- Deux fleurs photographiées au même instant restent distinctes quand vous synchronisez vos appareils.
- La synchronisation réessaie de récupérer les photos dont le téléchargement a été interrompu.
- Les retouches et la suppression du dernier mot-clé sont mieux prises en compte sur vos autres appareils.
- Après une réinstallation, la galerie indique que vos photos sont en cours de récupération et affiche les fleurs au fil du téléchargement.

## Version 1.26.0 — 10 décembre 2026

### Nouveau
- **Les mentions légales et la politique de confidentialité détaillée sont en ligne sur le site**, précisant l'auto-hébergement en France, le chiffrement de bout en bout, l'absence de traceurs et vos droits.
- **Améliorez une photo depuis la galerie.** Ouvrez la photo, faites glisser le curseur pour comparer l’avant et l’après, puis choisissez la version à garder.
- **Vos photos, notes, localisations et échanges entre amis sont désormais chiffrés de bout en bout.** Seuls vous et les amis avec qui vous partagez une fleur pouvez la voir et la lire — même le serveur ne peut plus y accéder.
- **Une clé de récupération personnelle protège votre accès.** À l'ouverture du coffre chiffré, un code unique vous permet de retrouver toutes vos fleurs sur un nouveau téléphone, sur votre ordinateur ou après un changement de mot de passe.
- **Vous pouvez désormais signaler un contenu ou bloquer un utilisateur.** Depuis les publications partagées, les commentaires ou le profil d'un ami, un menu permet de bloquer quelqu'un en un geste (et de gérer vos comptes bloqués) ou d'envoyer un signalement vérifiable par la modération.
- **Les conditions générales d'utilisation sont disponibles** sur le site et à accepter lors de la création d'un compte.

### Amélioré
- **La vitrine donne accès à FloraPin sur Google Play.**
- **L'application Android est encore plus fluide et fiable** : connexion plus réactive, scan de QR code plus fluide, sauvegardes ZIP incluant les miniatures et messages d'erreur toujours en français clair.
- **La synchronisation est plus robuste** : une photo manquante ou endommagée ne bloque plus l'envoi de vos autres fleurs et l'application évite les tentatives répétées en arrière-plan pour préserver votre batterie.
- **La notification de nouvelle version passe désormais directement par le serveur FloraPin** (avec le numéro de version et un résumé des nouveautés), sans faire appel aux services Google Play.
- **La géolocalisation utilise directement le GPS de votre téléphone**, sans
  passer par les services de localisation Google.
- **Les noms de lieux fonctionnent maintenant entièrement hors connexion**, avec
  la prise en charge des petits villages, lieux-dits, forêts, cols et sommets,
  sans envoyer vos coordonnées GPS à un service externe.
- **Les polices de l'application et du site sont désormais intégrées localement.**
  L'affichage fonctionne immédiatement sans connexion et ne fait plus appel aux
  serveurs de polices Google.
- **FloraPin vérifie automatiquement les nouvelles notifications** à l'ouverture et en arrière-plan. Android peut différer leur affichage pour économiser la batterie.
- **Le compagnon Windows passe en version 1.1.0** pour prendre en charge le chiffrement de bout en bout des photos, notes et commentaires.
- **La réinitialisation de mot de passe se fait maintenant par demande email.**
  Depuis « Mot de passe oublié », vous pouvez envoyer directement un email
  prérempli au support, puis saisir dans l'application le code à usage unique
  reçu en réponse pour choisir un nouveau mot de passe.
- **L'écran de profil est plus clair.** La mention temporaire de vérification
  d'email indisponible a été retirée tant que les emails automatiques ne sont
  pas activés.
- **La page de test de compression des photos a été retirée du site.**

### Réparé
- **Les liens reçus par e-mail ouvrent FloraPin même si l’application est déjà ouverte.** Depuis le navigateur, vous pouvez aussi retrouver votre code de réinitialisation ou confirmer votre adresse.
- **Une forte activité d’autres utilisateurs ne bloque plus vos connexions ni vos inscriptions.**
- **Votre galerie reste accessible hors ligne.** En cas de panne du serveur, reconnectez-vous au dernier compte ouvert sur cet appareil avec son dernier mot de passe validé.
- **FloraPin vous prévient quand votre session expire.** L'application ouvre l'écran de connexion et conserve vos photos locales.
- **La suppression d'un compte efface ses photos et ses données sur l'appareil.** FloraPin cible le compte que vous avez choisi de supprimer.
- **Le profil reste réactif pendant une sauvegarde ou une restauration.** Les régions utilisées pour les badges sont chargées une seule fois.
- **La compression des grandes photos utilise moins de mémoire.** FloraPin peut traiter vos prises de vue haute définition et poursuivre avec les autres photos si une image pose problème.
- **La connexion sécurisée à FloraPin fonctionne de nouveau.** Le certificat du site et de l'application se renouvelle maintenant automatiquement.

## Version 1.25.3 — 9 décembre 2026

### Amélioré
- **Le viseur peut améliorer l’image avant la prise de vue.** Activez QuickSRNet pour voir le résultat en direct lorsque votre téléphone le permet.

## Version 1.25.2 — 9 décembre 2026

### Nouveau
- **Deux nouveaux boutons dans le viseur.** Vous pouvez agrandir vos photos directement sur le téléphone ou prendre une photo avec l’application photo du fabricant et la retrouver dans FloraPin.

## Version 1.25.1 — 9 décembre 2026

### Réparé
- **Chaque compte retrouve sa propre galerie sur Android.** Quand vous changez de compte, les photos locales du compte précédent restent sur l'appareil, dans sa propre galerie.

## Version 1.25.0 — 28 juillet 2026

### Nouveau
- **Une carte hors ligne existante peut maintenant être agrandie.** FloraPin
  reconnaît les zones déjà enregistrées, évite de les télécharger une seconde
  fois et récupère uniquement les nouvelles parties lorsque vous étendez la
  zone, sans créer plusieurs cartes dans la liste.
- **FloraPin pour ordinateur se télécharge depuis le site.** Une nouvelle
  section présente le compagnon Windows et propose le fichier : décompressez-le,
  lancez FloraPin, et retrouvez toutes vos fleurs sur grand écran. Rien d'autre
  à installer.

### Amélioré
- **Le bouton d’affichage de l’accueil propose maintenant quatre présentations :
  Liste, Compact, Confort et Grande.** Le choix est mémorisé sur votre appareil.
- **Le bouton cœur garde maintenant la même largeur dans une fiche, qu’il
  affiche zéro ou plusieurs réactions.**
- **Le cœur des fiches réagit maintenant sans faire apparaître de carré
  parasite lors de l’appui.**
- **Le bouton pour solliciter une identification affiche simplement
  « 🔎 Demander » sur une seule ligne.**
- **L’écran des cartes hors ligne est plus simple.** Les détails techniques sur
  les tuiles, les niveaux de zoom et le style de carte ont été retirés ; le poids
  de chaque zone enregistrée reste affiché.
- **Le flash de l’appareil photo est plus facile à comprendre.** Son icône
  distingue clairement les modes désactivé, automatique et forcé, avec un « A »
  bien visible. Le bouton « 10× » règle directement ce zoom et le curseur marque
  maintenant un léger cran à ×1, ainsi que des mini-crans à ×2, ×3 et ×5.
- **Le choix de la photo de profil s’ouvre maintenant entièrement.** Le bouton
  permettant de sélectionner une image du téléphone est visible immédiatement.
- **Les actions et les fiches de fleurs sont plus faciles à lire.** Un cœur vide
  indique clairement une réaction non sélectionnée, la barre du bas se fond
  doucement dans le contenu et l’espace autour du bouton photo est maintenant
  régulier. Les onglets des fiches sont centrés, la partie des notes porte
  simplement le titre « Notes » et le bouton de gestion des photos affiche le
  libellé court « Ajouter ».
- **Les aperçus de l'application sur le site correspondent à la version
  actuelle**, notamment le bouton photo au centre de la barre du bas.

### Réparé
- **La liste des personnes ayant réagi à une fleur reflète immédiatement les
  ajouts et retraits lorsque vous la rouvrez, sans recharger toute la fiche.**
- **Les suggestions d’amis avec « @ » sont de nouveau accessibles dans les
  commentaires de l’écran Partagées.** Elles apparaissent au-dessus du champ,
  sans être masquées par le clavier.

## Version 1.24.0 — 26 juillet 2026

### Nouveau
- **Vous pouvez maintenant décrire le problème rencontré lorsque vous envoyez
  les journaux techniques depuis Profil › Configuration.**
- **Une nouvelle section « Pays » rassemble vos explorations géographiques.**
  L'ancien badge « Explorateur » devient « France » en conservant vos étoiles,
  et une première observation débloque désormais le badge du pays en Belgique,
  en Suisse, en Angleterre, en Irlande, en Espagne, en Italie ou au Japon. Le
  nouvel « Explorateur » progresse à travers les régions de tous ces pays.
- **FloraPin arrive sur votre ordinateur Windows.** Retrouvez toutes vos
  photos sur grand écran, rangez-les dans vos albums, aidez vos amis à
  identifier leurs fleurs et revoyez vos trouvailles sur la carte. Les photos
  se prennent toujours depuis votre téléphone.
- **Récupérez vos photos sur votre ordinateur.** Choisissez un dossier, et
  FloraPin y dépose vos images en les classant comme vous le souhaitez : par
  date, par espèce ou par album. Un petit tableau récapitulatif accompagne
  les fichiers pour ne rien perdre des espèces, des dates et des lieux.
- **Une navigation faite pour la souris et le clavier.** Sélectionnez
  plusieurs photos comme dans vos dossiers Windows, ouvrez-les en grand d'un
  double-clic, faites un clic droit pour agir sur toute une sélection, et
  agrandissez les vignettes à votre goût.

### Amélioré
- **Chaque badge pays comporte maintenant plusieurs étapes.** Explorez de
  nouvelles régions, provinces ou cantons pour gagner progressivement toutes
  les étoiles du pays, jusqu'à l'avoir entièrement parcouru, avec cinq étoiles
  au maximum.
- **FloraPin est désormais à jour pour Android 16.** L'application est adaptée à
  la dernière version du système et continuera de recevoir ses mises à jour.
- **Les onglets Accueil, Partagées et Albums présentent maintenant des
  en-têtes plus cohérents.** Retrouvez les raccourcis vers la carte, les amis et
  les notifications depuis « Partagées », ainsi qu'un accès à l'identification
  placé près de la recherche sur l'accueil.
- **La fiche d'une fleur n'a plus de mode « Modifier » séparé.** Touchez le
  crayon près du nom pour changer uniquement l'espèce, ou la ligne Photos pour
  gérer les images.
- **Vous pouvez maintenant conserver plusieurs notes pour une même fleur.**
  L'onglet Notes permet d'ajouter, corriger ou supprimer chaque observation
  séparément, tout en conservant vos anciennes notes.

### Réparé
- **Les badges d'entraide gagnent désormais le même contour renforcé que les
  autres badges dès leur première étoile.**
- **Une espèce que vous tapez vous-même rejoint aussitôt votre herbier.** Il
  fallait auparavant la choisir dans la liste proposée pour qu'elle y apparaisse.
  Et si vous corrigez le nom d'une fleur, votre herbier suit désormais la
  correction au lieu de conserver l'ancienne espèce.
- **Les noms d'espèces longs restent maintenant lisibles dans leur fiche.** Le
  libellé « Espèce » reste horizontal et le nom peut s'afficher sur quatre
  lignes avant d'être raccourci.
- **Une fleur encore inconnue propose directement de demander son identification
  à vos amis à la place de son nom.** Les mentions d'état répétées sous le titre
  ont été retirées pour alléger la fiche.

## Version 1.23.0 — 25 juillet 2026

### Amélioré
- **La fiche d'une fleur met maintenant ses photos et son identité en avant.**
  Passez facilement de l'aperçu aux notes et à la discussion, puis utilisez
  « Modifier » uniquement lorsque vous souhaitez changer les informations.

### Réparé
- **Les longs noms ne déforment plus les commentaires.** Ils sont raccourcis
  proprement afin que chaque carte reste compacte.
- **L'ouverture de la fiche d'une fleur depuis la galerie ne provoque plus de
  fermeture inattendue** dans certaines situations rares.

## Version 1.22.0 — 25 juillet 2026

### Amélioré
- **Retirer un ami demande maintenant confirmation**, afin d'éviter de mettre
  fin à une amitié par erreur.
- **FloraPin démarre plus rapidement**, car ses services internes attendent
  désormais d'être réellement nécessaires avant de se lancer.

### Réparé
- **Un même partage ne peut plus être ajouté plusieurs fois de suite.**
- **Les pseudos longs ne déforment plus la fenêtre de partage.** Le nom reste
  compact et l'action permettant de révoquer le partage reste accessible.
- **La dernière rangée reste entièrement visible lorsque vous arrivez au bas
  d'une page**, sans être cachée par la barre de navigation.
- **Une invitation d'album déjà acceptée reste clairement indiquée comme
  acceptée dans les notifications.**
- **Les photos déjà présentes dans un album collaboratif apparaissent maintenant
  lorsque vous rejoignez cet album.**

## Version 1.21.0 — 25 juillet 2026

### Nouveau
- **Vous pouvez envoyer les journaux techniques depuis Profil › Configuration**
  lorsque vous avez besoin d'aide, afin de faciliter le diagnostic du problème.
- **FloraPin demande maintenant confirmation avant de vous déconnecter**, afin
  d'éviter de fermer votre session par erreur.

### Amélioré
- **Mentionner un ami dans un commentaire est maintenant plus simple.** Saisissez
  `@` pour ouvrir la liste de vos amis, puis touchez le nom à insérer.
- **Les pseudos de vos amis sont maintenant cliquables dans les discussions**
  pour ouvrir directement leur profil.

## Version 1.20.0 — 24 juillet 2026

### Nouveau
- **Les demandes d'identification montrent maintenant la photo de la fleur dans
  les notifications.** Touchez la notification pour arriver directement sur la
  demande concernée.

### Réparé
- **Les badges terminés sont plus lisibles.** La mention « Complété » ou
  « Débloqué » n'apparaît plus deux fois sur la même carte.
- **Le viseur de l'appareil photo n'est plus assombri en haut et en bas.** Toute
  la scène reste visible pour faciliter le cadrage.
- **Le fond de l'onglet sélectionné reste bien séparé du bouton photo central.**

## Version 1.19.0 — 24 juillet 2026

### Nouveau
- **Les nouveaux commentaires se repèrent depuis l'accueil.** Une pastille 💬
  apparaît sur chaque fleur concernée et disparaît dès que vous ouvrez sa fiche.
- **La galerie propose maintenant un affichage en liste.** Chaque ligne présente
  le nom de la plante, sa date et une miniature de la photo.
- **Vous pouvez choisir la couverture d'un album.** Faites un appui long sur la
  photo souhaitée pour la placer en couverture.

### Amélioré
- **La touche Entrée confirme maintenant les champs sur une seule ligne.** Le
  clavier se ferme et une légère vibration confirme que la valeur a bien été
  prise en compte.
- **Les modes d'affichage de la galerie sont clairement différents.** Sur
  téléphone, Compacte affiche trois colonnes, Confort deux et Grande une.
- **Les commentaires sont encore plus compacts.** Le nom de l'auteur est
  davantage rapproché de son message.
- **Le nombre d'identifications est plus clair dans le profil.** Il s'affiche
  maintenant sous la forme « 1 identification » ou « 3 identifications ».
- **L'ajout à un album utilise la même icône botanique sur la fiche d'une fleur
  et dans la galerie.**
- **La page des fleurs reçues porte maintenant le titre court « Partagées ».**
- **Le nombre de commentaires est visible sur chaque fleur partagée.** L'action
  « Commenter » prend aussi un peu moins de place sous la carte.
- **Le nom de l'ami est plus discret sur les fleurs partagées.** Il apparaît
  seul, aligné à droite de la carte, et reste accessible pour ouvrir son profil.
- **Les cartes partagées ressemblent davantage aux vignettes de l'accueil.** Le
  nom de la plante est lisible directement sur la photo, et les boutons cœur et
  étoile sont plus discrets, de même taille et stables lorsque vous appuyez.
- **Vous pouvez mentionner un ami dans un commentaire avec `@`.** La liste de
  vos amis est proposée pendant la saisie ; la personne choisie est avertie
  uniquement si elle peut elle aussi consulter cette fleur. Touchez ensuite son
  `@Nom` dans la discussion pour ouvrir directement sa fiche profil.
- **Les albums prennent moins de place et leur création reste visible en haut de
  l'écran.**
- **Tous les réglages d'un album sont réunis.** Le titre, les droits de
  modification, les membres et les invitations se gèrent depuis la même feuille.
- **Les identifications les plus récentes apparaissent en premier.** Le nom de la
  personne qui demande de l'aide et le nombre de commentaires sont visibles sur
  chaque carte.
- **Le profil est plus direct.** L'ancien raccourci Herbier a été retiré au
  profit de la galerie et des albums.

### Réparé
- **Les boutons en haut de l'accueil ne se chevauchent plus.** Leurs badges et
  leurs contours restent bien séparés sur les écrans étroits.
- **La carte ne reste plus affichée après avoir quitté son écran.** Cela
  s'applique aussi à la petite carte présente dans le détail d'une fleur.

## Version 1.18.0 — 24 juillet 2026

### Amélioré
- **L'accueil donne plus de place à vos photos.** La galerie se prolonge jusqu'en
  bas de l'écran derrière une barre plus fine, arrondie autour d'un bouton photo
  central qui ne dépasse que légèrement.
- **Les actions essentielles restent accessibles en un geste.** Les demandes
  d'identification, les amis et les notifications sont réunis en haut de
  l'accueil ; la recherche, les filtres et la carte restent côte à côte.
- **Le nombre de notifications non lues est visible directement sur la cloche.**
- **Les discussions sont plus compactes.** Les commentaires occupent moins de
  hauteur afin d'en voir davantage à l'écran.
- **L'ajout de fleurs à un album est plus cohérent.** Son icône reprend maintenant
  le même album botanique avec marque-page que dans la navigation.

### Réparé
- **Le champ de commentaire reste toujours lisible.** Il conserve sa hauteur
  normale même lorsqu'une discussion contient de nombreux messages et que le
  clavier est ouvert.

## Version 1.17.0 — 23 juillet 2026

### Nouveau
- **La prise de photo propose maintenant deux modes.** Le mode Classique permet
  de photographier immédiatement avec les aides essentielles ; le mode Pro
  permet de régler finement la sensibilité, le temps de pose, la mise au point,
  la balance des blancs, l'exposition et le zoom selon les capacités du téléphone.

### Amélioré
- **Le viseur laisse davantage de place à la photo.** Les commandes deviennent
  compactes et visuelles, la mise au point est matérialisée à l'écran et les
  réglages Pro restent regroupés dans une réglette facile à parcourir.
- **Les albums sont plus faciles à reconnaître.** Un nouveau pictogramme
  botanique avec marque-page apparaît dans la navigation et sur l'écran vide.

### Réparé
- **La carte s'affiche à nouveau dans l'application installée depuis le Play Store.**

## Version 1.16.0 — 23 juillet 2026

### Amélioré
- **Votre profil et la navigation sont plus lisibles.** Les intitulés
  Configuration et Partagées reçoivent la place nécessaire pour rester complets
  sur une seule ligne dans des onglets de largeur égale, et la carte des
  identifications reprend le style des autres raccourcis avec une loupe botanique,
  directement sous les badges.
- **L'avancement de vos badges se repère au premier regard.** Les badges
  complétés reçoivent un fond vert et un sceau doré, ceux déjà commencés un vert
  plus doux, et les badges encore à débloquer restent neutres.

### Réparé
- **Vos fleurs ne peuvent plus disparaître d'un album par mégarde.** Un appui
  long sur une photo demande maintenant votre confirmation avant de la retirer
  de l'album, sans la supprimer de votre collection.
- **Le titre des notifications reste lisible.** L'action pour tout marquer comme
  lu devient une icône compacte, sans réduire le titre à deux lignes.
- **Les demandes d'amis restent lisibles sur tous les écrans.** Le nom de la
  personne et les boutons d'action ne se chevauchent plus.
- **La prise de photo ne passe plus sous les barres Android.** La visée et
  l'écran de confirmation restent entièrement visibles.

## Version 1.15.1 — 22 juillet 2026

### Amélioré
- **Cette mise à jour fiabilise l'installation de FloraPin.** Elle apporte des
  ajustements techniques aux avatars et aux libellés de localisation.

## Version 1.15.0 — 22 juillet 2026

### Nouveau
- **Vous pouvez tester plusieurs réglages avant de choisir la compression finale.**
  Le laboratoire photo combine différentes résolutions, qualités et méthodes de
  réduction — désormais jusqu'aux qualités 70 et 75 —, affiche leur poids réel
  et permet de comparer les détails à 100 %.
- **Onze compagnons botaniques peuvent maintenant devenir votre image de
  profil.** Un avatar vous est attribué tant que vous n'avez rien choisi, puis
  vous pouvez sélectionner un compagnon FloraPin ou une photo du téléphone.

### Amélioré
- **Les nouvelles photos occupent moins de place sans interrompre l'utilisation.**
  FloraPin les optimise en arrière-plan après la capture, puis les sauvegarde dans
  un format plus léger lorsque la synchronisation est activée. Pendant la bêta,
  tous les comptes profitent du profil Premium jusqu'à 4 000 px et en haute
  qualité ; le palier Standard à 3 200 px sera activé après la bêta.
- **Les albums et les fiches de fleurs utilisent maintenant les mêmes icônes que
  l'accueil.** Les actions sont plus cohérentes et plus faciles à reconnaître dans
  toute l'application.
- **La fiche d'une fleur est plus claire.** Le cœur ne se répète plus lorsqu'il
  est activé, la ville remplace les coordonnées GPS et le champ d'étiquettes
  inutilisé a été retiré.
- **La liste d'amis est plus facile à parcourir.** L'image de profil de chaque
  personne apparaît désormais à gauche de son nom, sans afficher son email.
  Les photos choisies avant cette mise à jour sont conservées.

## Version 1.14.6 — 21 juillet 2026

### Nouveau
- **Vos zones hors ligne apparaissent directement sur la carte.** Vous pouvez
  aussi toucher « Voir » pour retrouver immédiatement une zone enregistrée.
- **La carte peut maintenant fonctionner sans connexion.** Téléchargez une zone
  visible, suivez sa progression et gérez les zones conservées sur le téléphone.
- **Les photos prises à proximité sont visibles sur la fiche d'une plante.** La
  mini-carte les distingue et un appui sur leur repère ouvre la fleur associée.
- **Les notifications peuvent être supprimées d'un geste.** Balayez une ligne
  vers la droite ou vers la gauche pour la retirer de la liste.
- **L'icône FloraPin peut afficher vos notifications en attente.** Sur les
  téléphones compatibles, une petite bulle numérique apparaît à côté de l'icône.
- **Les badges expliquent maintenant comment les obtenir.** Maintenez un badge
  appuyé pour voir son objectif et les paliers à atteindre.
- **Les fleurs de vos amis ont maintenant leur fiche depuis la carte.** Depuis
  la photo en plein écran, le bouton « Détails » affiche le nom, le commentaire,
  la date et les tags de la fleur, puis permet de revenir à la photo.

### Amélioré
- **La carte laisse plus de place au contenu.** La période se choisit dans un
  petit menu et les boutons de téléchargement et de thème deviennent des icônes.
- **Il est plus facile de relier chaque photo à sa fleur sur la carte.** Les
  chemins se croisent moins et leur couleur correspond au contour de la photo.
- **Les téléchargements de carte acceptent de plus grandes zones.** Leur liste
  est plus compacte et propose automatiquement un nom géographique pertinent.
- **Les boutons de la carte sont plus lisibles.** Leur sélection est maintenant
  indiquée clairement en vert, sans ombre ni double fond sombre.
- **Le choix de synchronisation n'est plus demandé deux fois.** Il apparaît
  uniquement après la connexion et disparaît de la présentation initiale.
- **Les fleurs sans position prennent moins de place.** Leur indication tient
  maintenant sur une seule ligne dans les cartes partagées.
- **Le lieu d'une fleur partagée est maintenant facile à comprendre.** La commune,
  le village ou, à défaut, la région remplace les coordonnées GPS brutes.
- **Les groupes de fleurs s'ouvrent au bon niveau de zoom.** Un appui centre le
  groupe et agrandit immédiatement la carte jusqu'au niveau où ses fleurs se
  séparent.
- La barre de filtres des photos partagées a été rendue plus compacte pour les
  petits écrans.

### Réparé
- **La carte s'ouvre correctement avec les téléchargements hors ligne.**
- **Les nouvelles demandes et acceptations d'amis apparaissent immédiatement.**
  Il n'est plus nécessaire de quitter puis rouvrir la page Amis pour les voir.
- **Les textes et icônes des photos partagées s'affichent de nouveau correctement.**
  Les accents, étoiles, localisations et boutons de commentaire ne sont plus
  remplacés par des caractères illisibles.

## Version 1.14.5 — 11 juillet 2026

### Réparé
- **La synchronisation ne se bloque plus.** Dans certains cas, une photo prise
  hors connexion pouvait empêcher toutes les suivantes de se synchroniser
  (message d'échec récurrent). Vos fleurs remontent de nouveau normalement, et les
  appareils déjà bloqués se rétablissent tout seuls à la prochaine synchro.

## Version 1.14.4 — 11 juillet 2026

### Nouveau
- **FloraPin reste accessible sans connexion.** Après vous être connecté une
  première fois, vous pouvez rouvrir votre compte hors ligne avec votre dernier
  mot de passe.
- **L'accueil de démarrage se parcourt aussi d'un geste.** Faites glisser un
  écran vers la gauche pour passer à l'étape suivante.

### Amélioré
- **Vous choisissez chaque autorisation séparément.** Touchez directement la
  zone Caméra ou Localisation pour demander l'accès correspondant. Le GPS est
  facultatif et vous pouvez continuer sans partager votre position.

## Version 1.14.3 — 11 juillet 2026

### Nouveau
- **Toutes les notifications peuvent être marquées comme lues en une fois.** Un
  bouton dans le centre de notifications évite de devoir les ouvrir une par une.

### Amélioré
- **Le mot de passe peut être affiché pendant la saisie.** Sur la connexion et
  l'inscription, un bouton permet de vérifier le texte avant de continuer.

### Réparé
- **Les photos supprimées restent vraiment privées.** Si le serveur ne confirme
  pas encore leur suppression, FloraPin réessaie au lieu de les oublier sur le
  téléphone alors qu'un ancien partage pourrait toujours les rendre visibles.

## Version 1.14.2 — 10 juillet 2026

### Nouveau
- **Les mises à jour sont plus faciles à installer.** FloraPin vous prévient
  lorsqu'une nouvelle version est disponible et vous permet d'ouvrir directement
  sa page Play Store, ou de masquer le rappel pour cette version.

### Amélioré
- **Les fleurs proches sont beaucoup plus faciles à distinguer sur la carte.**
  Leur photo s'écarte naturellement des autres, reste reliée à sa position par
  une courbe pointillée et se déplace sans saut pendant le zoom ou le glissement.
- **La carte est plus simple à régler.** Un filtre compact choisit la période,
  les fleurs d'amis sont visibles par défaut et les fonds Clair, Satellite,
  Hybride et Hiver se choisissent directement sur la carte. Les photos d'amis
  sont reconnaissables à leur fin contour orange.
- **La galerie s'adapte vraiment à la rotation du téléphone.** En portrait, les
  commandes restent au-dessus des photos ; en paysage, elles passent dans un
  panneau latéral pour conserver de grandes images faciles à parcourir.
- **La barre d'accueil reprend pleinement l'identité FloraPin.** Le vrai logo
  accompagne le titre et les raccourcis vers l'identification, les amis et les
  notifications utilisent de nouvelles illustrations botaniques assorties.

## Version 1.14.1 — 10 juillet 2026

### Nouveau
- **Le site montre enfin l'application.** Trois écrans (la carte et ses bouquets
  de fleurs regroupées, le détail d'une fleur, le flux de vos amis) remplacent
  les cadres vides qui annonçaient des images « à venir ».

### Amélioré
- **Nouvelle police pour les titres**, dans l'application comme sur le site :
  plus classique et plus facile à lire.
- **Un aperçu s'affiche quand on partage le lien du site.** Envoyer l'adresse de
  FloraPin par message ou sur un réseau social fait maintenant apparaître une
  belle image au lieu d'un rectangle vide.
- **Installation simplifiée.** L'application s'installe uniquement depuis le Play
  Store : plus de fichier à télécharger à la main, ni d'avertissement Android sur
  les « sources inconnues ».

### Réparé
- Le lien « Mentions légales » du bas de page menait à une page inexistante.

## Version 1.14 — 9 juillet 2026

### Nouveau
- **Réglages de partage par défaut.** Choisissez une fois pour toutes avec qui
  vos fleurs sont partagées, si la position est incluse, et si les nouvelles
  fleurs doivent partir automatiquement. Les mêmes questions vous sont posées à
  la première ouverture de l'application.
- **Recherche d'un ami au moment de partager.** Au-delà des raccourcis vers vos
  derniers destinataires, un bouton « … » permet de chercher un ami par son nom
  ou son email.
- **Les photos de vos amis s'ouvrent depuis la carte.** Un appui sur la fleur
  d'un ami affiche sa photo en grand.
- **Des photos sur la carte.** En zoomant, les fleurs isolées affichent un
  aperçu rond de leur photo au lieu de l'emoji de leur espèce. Plus vous zoomez,
  plus l'aperçu grandit — sans jamais recouvrir celui d'à côté.
- **Une fleur pour les groupes.** Là où la carte regroupait plusieurs fleurs,
  une jolie fleur remplace le rond uni : ses pétales et sa couleur disent d'un
  coup d'œil s'il y en a quelques-unes ou beaucoup.

### Amélioré
- **Partage simplifié.** On partage désormais la fleur affichée, tout
  simplement : les options « un album » et « toutes mes fleurs » disparaissent.
  Les partages de ce type déjà créés restent visibles et révocables.
- **Publier auprès de vos amis** se fait maintenant par le partage « Tous mes
  amis », et non plus par un réglage séparé sur la fiche de la fleur.
- **Cartes du fil « Partagées ».** Le cœur et l'étoile passent sur la photo, et
  l'affichage est allégé.
- **Barre du bas plus lisible** : icônes plus grandes, libellés qui ne passent
  plus à la ligne, et de nouvelles illustrations botaniques à la place des
  emojis.
- **Cloche de notifications** : un simple point signale les nouveautés, sans
  chiffre.
- **Écran en paysage** : les barres se compactent pour laisser plus de place à
  vos photos.

### Réparé
- **Annuler un partage** ne fait plus remonter la liste tout en haut.

## Version 1.13 — 5 juillet 2026

### Nouveau
- **Albums collaboratifs.** Un album peut être partagé avec un groupe d'amis qui
  y ajoutent leurs propres fleurs. Vous choisissez si tous les membres peuvent
  modifier l'album ou si vous accordez ce droit personne par personne.
- **Photographier plus facilement.** L'écran de capture gagne le flash et la
  torche, la mise au point d'un simple appui sur l'écran, une grille de cadrage,
  le déclenchement par les touches de volume et un indicateur de qualité du GPS
  qui prévient *avant* la photo si la position n'est pas encore trouvée.
- **Feuilleter ses fleurs.** Depuis la fiche d'une fleur, un glissement
  horizontal passe à la suivante.
- **Annuler une suppression.** Après avoir supprimé une fleur, un message
  « Annuler » vous laisse quelques secondes pour revenir en arrière.
- **Partager la photo ailleurs.** La photo d'une fleur peut être envoyée vers
  n'importe quelle autre application.
- **Ouvrir le lieu dans Maps** ou copier les coordonnées depuis la mini-carte.
- **Mon herbier.** Un écran qui récapitule votre collection : espèces
  différentes, nombre de fleurs et regroupement par familles botaniques.
- **Des badges à débloquer.** Une grille de badges récompense votre collection
  (nombre de fleurs, espèces, saisons, régions visitées) et votre entraide
  (amis, identifications proposées et acceptées, commentaires, réactions).
- **Photo de profil.** Choisissez un avatar depuis votre galerie.
- **Profil d'un ami.** En touchant le nom d'un ami, vous voyez depuis quand vous
  êtes amis, vos amis en commun, vos espèces communes et ses fleurs.
- **Ajouter un ami par QR code**, en se croisant sur le terrain, sans échanger
  d'adresse email.
- **Relancer ses amis** sur une fleur toujours pas identifiée (une fois par
  jour).
- **Dire « Merci 🌸 »** à l'ami qui vous propose une espèce, en un appui.
- **Écran « Mes demandes »** pour suivre l'avancement de vos demandes
  d'identification et voir qui a proposé quoi.
- **Enregistrer les fleurs de vos amis** en favoris privés, consultables même
  hors connexion.
- **Mentionner un ami** dans un commentaire avec « @ », et **répondre** à un
  commentaire précis. Vos commentaires sont modifiables, et un brouillon non
  envoyé est conservé.
- **Réactions.** Un appui long sur le cœur ouvre un choix d'emojis (😍 🌸 🌹 🌼
  🪻 🔍 👍). Un appui sur le compteur affiche qui a réagi.
- **Centre de notifications.** Une cloche dans l'écran d'accueil rassemble
  toutes vos notifications, avec un point sur celles non lues.
- **Des notifications plus vivantes.** Elles disent qui fait quoi, sur quelle
  fleur, avec la photo. Vous pouvez aimer ou répondre directement depuis la
  notification, et chaque catégorie (cœurs, commentaires, amis, identification)
  peut être coupée dans les réglages Android.
- **Sauvegarde locale.** Exportez toute votre bibliothèque dans un fichier, et
  réimportez-la — entièrement hors connexion.
- **Écrans d'accueil à la première installation**, qui expliquent l'application
  et les autorisations demandées avant de les demander.
- **Tirer vers le bas pour rafraîchir**, dans la galerie, le fil des fleurs
  partagées et l'écran des fleurs à identifier.
- **Le fil des amis se charge en continu** au fil du défilement, au lieu de
  s'arrêter après quelques fleurs.
- **Modifier son nom** et **changer son mot de passe** depuis le profil.
- **Voir où en est la synchronisation** : date de la dernière réussie, erreur
  éventuelle, et un repère sur les fleurs pas encore envoyées.

### Amélioré
- **Le fil « Partagées avec moi » s'affiche en mosaïque**, sur deux colonnes.
- **Galerie plus agréable** : fleurs regroupées par mois, défilement rapide sur
  le côté, taille des vignettes réglable, sélection multiple par appui long pour
  ranger ou supprimer plusieurs fleurs d'un coup.
- **Plusieurs fleurs partagées en même temps** sont regroupées dans une seule
  carte « Marie a partagé 5 fleurs », et un trait signale ce qui est nouveau
  depuis votre dernière visite.
- **Écrans vides plus accueillants**, avec une illustration et un bouton pour
  passer à l'action.
- **Vibrations discrètes** quand vous aimez une fleur, déclenchez une photo ou
  débloquez un badge.
- **Messages d'erreur en français**, qui distinguent une absence de connexion
  d'un serveur momentanément injoignable, avec un bouton « Réessayer » quand
  cela a du sens.
- **Application lisible par les lecteurs d'écran** : les icônes ne sont plus lues
  comme des emojis, et les boutons sont plus faciles à viser.
- **Ouverture d'une fleur en douceur** : la vignette s'agrandit jusqu'à la photo.

## Version 1.12 — 4 juillet 2026

### Nouveau
- **Partager avec tout son réseau d'amis**, y compris ceux que vous ajouterez
  plus tard : ils accèdent automatiquement au partage.
- **Choisir la synchronisation cloud** juste après la connexion, sur un écran
  qui explique à quoi elle sert.

### Amélioré
- **Choix des amis plus visible** au moment de partager, et chaque partage
  existant indique clairement son destinataire.
- **Le site s'anime** : un sentier de randonnée serpente le long de la page
  jusqu'à une épingle plantée sous le logo.

### Réparé
- **Repartager une fleur au même ami** ne provoque plus d'erreur : le partage
  est simplement mis à jour.

## Version 1.11 — 4 juillet 2026

_Première version publiée sur le Google Play Store, en test fermé._

### Nouveau
- **Page publique de suppression de compte** et **page des nouveautés** sur le
  site.

### Amélioré
- **L'application ne demande plus l'accès à vos photos** : elle n'en a jamais eu
  besoin, les photos étant prises par l'appareil photo.
- **La synchronisation cloud est désactivée par défaut** : FloraPin reste
  100 % sur votre téléphone tant que vous ne l'activez pas. Les installations
  existantes gardent leur réglage.
- **Nouveau site**, aux couleurs de sous-bois, avec l'inscription à la bêta mise
  en avant.
- **Sécurité renforcée côté serveur**, et un jeton d'un compte supprimé ne peut
  plus être utilisé.

### Réparé
- **L'email de vérification** peut à nouveau être renvoyé.
- **Vos propres cœurs** s'affichent correctement après une synchronisation.

## Version 1.10 — 2 juillet 2026

### Nouveau
- **Discuter d'une fleur à identifier.** Vos amis sollicités peuvent commenter la
  fleur pour demander une précision ou une autre photo.

### Réparé
- **Déconnexions intempestives** sur le fil « Partagées avec moi » et d'autres
  écrans.

## Version 1.9 — 2 juillet 2026

### Nouveau
- **Bouton « Tout synchroniser »** dans le profil, pour envoyer et récupérer vos
  fleurs à la demande même si la synchronisation automatique est coupée.

### Amélioré
- **Le réglage de synchronisation** devient « Synchroniser automatiquement » :
  décoché, l'application reste locale jusqu'à ce que vous le demandiez.

## Version 1.8 — 2 juillet 2026

### Amélioré
- **Sécurité et fiabilité du serveur** : limites sur les envois de photos et les
  tentatives de connexion, et une fleur privée ne peut plus être aimée par une
  personne qui ne devrait pas la voir. La suppression de compte efface bien
  toutes vos images.

### Réparé
- **Notifications enfin visibles sur Android 13 et plus récent.**
- **Fleurs en double** après une synchronisation, **suppressions qui
  revenaient**, et **modifications locales écrasées** : corrigés.
- **Plus de déconnexion** lors d'une simple coupure de réseau.
- **Application plus rapide** sur les listes de fleurs et la recherche.

### Amélioré (1.8.1)
- **Commentaires sur une fleur non synchronisée** : au lieu de disparaître, la
  section explique qu'il faut se connecter et activer la synchronisation.

## Version 1.7 — 30 juin 2026

### Nouveau
- **Commentaires sur les fleurs partagées.** Chaque fleur a son fil de
  discussion. Vous supprimez vos propres messages, et le propriétaire de la
  fleur peut modérer les siens.

## Version 1.6 — 30 juin 2026

### Nouveau
- **Ma position sur la carte**, avec un bouton pour se recentrer.
- **Les fleurs de vos amis apparaissent sur la carte** quand ils ont partagé leur
  position.

## Version 1.5 — 29 juin 2026

### Nouveau
- **Choisir la synchronisation cloud dès l'inscription**, et la modifier à tout
  moment dans le profil.

## Version 1.4 — 28 juin 2026

### Nouveau
- **Pastilles de nouveautés** sur les demandes d'identification et les demandes
  d'amis en attente.
- **Voir qui propose une espèce**, et pouvoir refuser une proposition.
- **Compteur d'identifications acceptées** sur votre profil.

### Réparé
- **Albums en double** après une synchronisation.
- **Photos de fleurs invisibles** après une synchronisation depuis un autre
  téléphone.
- **Glisser entre les photos en plein écran** fonctionne à nouveau.

## Version 1.3 — 28 juin 2026

### Nouveau
- **Plusieurs photos pour une même fleur** : après une prise, ajoutez-en une
  autre, annulez, ou terminez.
- **Visionneuse plein écran avec zoom** (pincement et double appui).
- **Les fleurs de vos amis s'affichent avec toutes leurs photos.**

## Version 1.2 — 28 juin 2026

### Nouveau
- **Zoom** et **mode macro** à la prise de photo, pour les sujets très proches.

## Version 1.1 — 28 juin 2026

### Nouveau
- **Identification collaborative bouclée** : vos amis proposent une espèce, vous
  l'acceptez d'un appui et elle s'applique à la fleur.
- **9 styles de carte** au choix (Rues, Plein air, Topographique, Satellite,
  Hybride, Épuré, Clair, Dataviz, Hiver).

### Réparé
- **Demandes d'identification invisibles** chez vos amis.
- **Boutons masqués** par la barre de navigation Android sur certains téléphones.
- **Photos illisibles** après une récupération depuis un autre appareil.

## Version 1.0 — 27 juin 2026

Première version de FloraPin : un carnet botanique photo qui fonctionne sans
connexion, avec une synchronisation cloud facultative et le partage entre amis.

- **Photographier une fleur** avec sa position, et la retrouver dans une galerie
  avec recherche, tri et albums.
- **Une carte** de toutes vos fleurs géolocalisées, avec filtres par période,
  espèce et amis.
- **Un compte, des amis, un fil des fleurs partagées** avec des « j'aime ».
- **Une synchronisation cloud facultative**, désactivée par défaut : sans elle,
  tout reste sur votre téléphone.
- **Des notifications** pour ne rien manquer.
