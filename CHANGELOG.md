# Nouveautés

## 2.0.0

Refonte complète. Les réglages et les statistiques de la version 1 sont repris au premier lancement.

### Nouveau

- **Panneau unique** en neuf pages, ouvert avec J : accueil, stations, culture, coffres, connexion, réponses, statistiques, journal, options. Il remplace les écrans de configuration, de statistiques et de réponses.
- **Bandeau en jeu** : ce que fait le bot, et le temps avant le prochain départ.
- **Mode assistant** : minuteurs, rappels et statistiques quand vous jouez vous-même. Il n'agit jamais dans le jeu.
- **Suivi de chaque station** : pousse, eau et dernière visite, gardés d'un lancement du jeu à l'autre et mis à jour aussi quand vous récoltez à la main.
- **Pause** qui rend la main et reprend à la même station.
- **Actions seules** : visiter une station, régler ou remplir les seaux, prendre des graines.
- **Alertes** : bulle, son et fenêtre qui clignote quand le bot a besoin de vous.
- **Journal** lisible en jeu, écrit aussi dans un fichier, et rapport à copier pour un signalement.
- Heures du redémarrage, délais, limites et prix des plantes réglables depuis le panneau.
- Traduction en anglais.

### Changé

- « Démarrer » attend la prochaine récolte si tout pousse encore. « Tout visiter » garde l'ancien comportement.
- Le délai avant le départ se choisit sur l'accueil. Il remplace les boutons « +10 min » et « 0 » de la liste des serveurs.
- L'eau n'est versée que si elle ne tient pas jusqu'à la récolte.
- Une station qui échoue plusieurs fois est sautée au lieu de bloquer les suivantes.
- Des déconnexions répétées espacent les retours du bot, qui vous prévient.
- Un captcha est laissé au joueur : le bot l'appelle et attend.
- Les réponses automatiques sont désactivées au départ, commencent par `[auto]`, et ne répondent jamais à la question « tu es un bot ? ».
- Le bot prévient dix secondes avant de prendre la main, et ne sort jamais de lui-même le joueur d'un autre monde.
- Les réglages sont enregistrés dès qu'ils changent.
- Fabric Loader 0.18.4, Fabric API 0.119.4 et Fabric Language Kotlin 1.13.8 sont les versions minimales, vérifiées au lancement.

### Corrigé

- Le clic droit du bot ne fonctionnait pas avec le mod installé normalement : il cherchait la fonction du jeu sous son nom de développement.
- Un dépôt au coffre mélangeait seaux pleins et vides, et le nombre de seaux réglé n'était pas toujours respecté.
- Les statistiques comptaient chaque station visitée, même sans récolte.
- Les graines en réserve n'étaient jamais utilisées, et le bot retournait sans fin au coffre à graines.
- L'eau était comptée depuis la fin du passage, pas depuis l'arrosage de chaque station.
- Un message contenant « téléportation » dans le chat pouvait arrêter le bot.
- Un message `msg` reçu lançait le mode de test des réponses automatiques.
- La raison d'une déconnexion était perdue, et le bot insistait même sur un compte banni.
- Les minuteurs se décalaient au changement d'heure.
- Une erreur du bot pouvait faire planter le jeu.
- Défiler avec un pavé tactile ou essayer un bouton effaçait les réglages en cours de saisie.

### Sécurité

- Le mot de passe et la clé API ont leur propre fichier, réservé au propriétaire là où le système le permet, sans copie de sauvegarde.
- Ils sont retirés des journaux et des rapports.
- Une réponse écrite par l'IA ne peut jamais devenir une commande.

## 1.0.0

Première version.
