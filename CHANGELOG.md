# Nouveautés

## 2.2.0

### Nouveau

- **Des coffres à côté des stations.** Le bot y va à pied, sans `/home` : il y range ses seaux du matin, les y reprend l'après-midi, et y prend ses graines. Un seul coffre peut servir aux deux.
- **Ils se trouvent tout seuls.** « Repérer les stations » ouvre aussi les coffres voisins et reconnaît ceux des seaux et des graines. « Repérer les coffres », dans la page Coffres, ne cherche qu'eux.
- **Ou vous les choisissez**, avec les boutons « Seaux » et « Graines » à gauche d'un coffre ouvert près des stations.
- **Graines reconnues à leur nom.** Neuf plantes partagent les graines de blé. Quand le serveur a écrit le nom de la plante sur une graine, le bot ne la confond plus avec une autre.

### Changé

- Les coffres qui ont leur propre home servent quand ceux des stations ne suffisent pas. Rien ne change si vous n'en avez pas d'autres.
- Un coffre vidé par un entonnoir n'est jamais choisi tout seul pour les seaux, et son écran vous prévient.
- S'il reste des seaux en trop le matin, parce qu'aucun coffre n'a pu les prendre, le journal le dit.

## 2.1.1

### Corrigé

- Le bot renvoyait `/login` et le mot de passe alors que vous étiez déjà identifié : quand vous le démarriez en pleine partie, quand il prenait la main pendant que vous jouiez, et après un renvoi au hub. Il ne l'envoie plus qu'en se connectant, ou si le serveur le redemande. Le journal dit ce qu'il a fait.
- Quand le serveur d'identification mettait deux secondes ou plus à envoyer le joueur au hub, le bot s'y croyait déjà à la ferme, puis recommençait son arrivée. Il attend maintenant le passage au hub.

## 2.1.0

### Nouveau

- **Un seul home pour des stations voisines.** Donnez son nom dans la page Stations : le bot repère les pots de fleurs autour, puis fait toutes les stations à pied, par le chemin le plus court. Dans une ferme en U, il part d'un bout et suit le U jusqu'à l'autre. Les homes devenus inutiles quittent la liste, sans rien perdre de ce que le mod savait de leurs stations.
- **Plan des stations** vu du dessus : un clic en fait sauter une, un autre la remet.

### Changé

- Le bot vise le pot de fleurs avant chaque clic, même quand s'accroupir déplace son regard.

### Corrigé

- Un semis dont une coupure avait caché le résultat pouvait manquer dans les statistiques.

## 2.0.1

### Corrigé

- Cliquer sur une plante faisait remonter la page Culture. Dans tout le panneau, une page ne bouge plus sous la souris quand on clique.

## 2.0.0

Refonte complète. Les réglages et les statistiques de la version 1 sont repris au premier lancement.

### Nouveau

- **Panneau unique** en neuf pages, ouvert avec J : accueil, stations, culture, coffres, connexion, réponses, statistiques, journal, options. Il remplace les écrans de configuration, de statistiques et de réponses.
- **Bandeau en jeu** : ce que fait le bot, et le temps avant le prochain départ.
- **Suivi de chaque station** : pousse, eau et dernière visite, gardés d'un lancement du jeu à l'autre. Ce que vous faites à la main y est noté aussi : le bot ne le refait pas.
- **Pause** qui rend la main et reprend à la même station.
- **Actions seules** : visiter une station, régler ou remplir les seaux, prendre des graines.
- **Alertes** : bulle, son et fenêtre qui clignote quand le bot a besoin de vous.
- **Journal** lisible en jeu, écrit aussi dans un fichier, et rapport à copier pour un signalement.
- Heures du redémarrage, délais, limites et prix des plantes réglables depuis le panneau.
- Traduction en anglais.

### Changé

- « Démarrer » attend la prochaine récolte si tout pousse encore. « Tout visiter » garde l'ancien comportement.
- Le délai avant le départ se choisit sur l'accueil. Il remplace les boutons « +10 min » et « 0 » de la liste des serveurs.
- Les boutons de test (« Matin », « Aprem », « /eau », « Planter ») deviennent des actions à la demande, sur l'accueil.
- L'eau se compte station par station. Seules celles qui en manqueraient avant la récolte sont arrosées.
- Une station qui échoue est d'abord réessayée sur place, sans quitter le serveur. Si elle finit par être sautée, le mod vous prévient.
- Des déconnexions répétées espacent les retours du bot, qui vous prévient.
- Un captcha est laissé au joueur : le bot l'appelle et attend, au lieu de se déconnecter pour l'éviter.
- Les réponses automatiques sont désactivées au départ, sauf si la version 1 avait déjà une clé. Elles commencent par `[auto]`, et ne répondent jamais à la question « tu es un bot ? ».
- Le bot prévient dix secondes avant de prendre la main, et ne sort jamais de lui-même le joueur d'un autre monde.
- Les réglages sont enregistrés dès qu'ils changent.
- Fabric API 0.119.4 et Fabric Language Kotlin 1.13.8 sont les versions minimales, vérifiées au lancement.

### Corrigé

- Les graines en réserve dans l'inventaire n'étaient jamais utilisées : le bot retournait au coffre dès que la barre d'objets était vide.
- Le nombre de seaux à garder, réglable seulement dans le fichier, n'était presque jamais respecté. Au coffre de secours, seaux pleins et vides pouvaient être échangés.
- L'eau était comptée depuis la fin du passage, pas depuis l'arrosage de chaque station.
- Les statistiques comptaient chaque station visitée, même sans récolte.
- Un message du serveur contenant « téléportation », par exemple la demande d'un autre joueur, suffisait à lancer la pause de deux heures.
- La raison d'une déconnexion disparaissait avec son écran, et le bot insistait même avec un compte banni.
- Le mod installé normalement ne trouvait pas le clic droit du jeu et en utilisait une imitation incomplète.
- Le mode de test des réponses restait actif d'un lancement à l'autre : le mod n'écoutait alors que les messages commençant par `msg:`.
- La prochaine récolte se décalait d'une heure les nuits de changement d'heure.
- Une erreur du bot pouvait faire planter le jeu.
- La liste des stations ne défilait pas avec un pavé tactile, et un bouton de test perdait les réglages en cours de saisie.

### Sécurité

- Le mot de passe et la clé API ont leur propre fichier, réservé au propriétaire là où le système le permet. Ils ne sont plus copiés dans une sauvegarde.
- Ils sont aussi retirés du rapport à copier et de tous les journaux du mod.

## 1.0.0

Première version.
