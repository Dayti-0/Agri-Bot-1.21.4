# AgriBot

Mod Fabric pour Minecraft 1.21.4 qui s'occupe des stations de croissance de SurvivalWorld : il se connecte, récolte, replante, arrose, puis attend la prochaine récolte et recommence.

![L'accueil du panneau](docs/images/accueil.jpg)

| Culture | Statistiques |
| --- | --- |
| ![Boost, eau, prix et liste des plantes](docs/images/culture.jpg) | ![Profit des derniers passages et détail par plante](docs/images/statistiques.jpg) |

## Installer

1. Installer [Fabric Loader](https://fabricmc.net/use/installer/) 0.18.4 ou plus récent pour **Minecraft 1.21.4**.
2. Mettre dans le dossier `mods` : [Fabric API](https://modrinth.com/mod/fabric-api) 0.119.4 ou plus récent, [Fabric Language Kotlin](https://modrinth.com/mod/fabric-language-kotlin) 1.13.8 ou plus récent, et le `.jar` d'AgriBot.

Le `.jar` du mod se trouve sur GitHub : onglet **Actions**, dernier « Build » réussi, fichier `agribot` en bas de la page. Prendre celui qui ne finit pas par `-sources`.

**Vous veniez de la version 1 ?** Remplacez l'ancien `.jar`. Les réglages, le mot de passe, les stations et les statistiques sont repris au premier lancement. Les anciens fichiers restent en place ; la page Options propose de les supprimer, car ils contiennent le mot de passe en clair.

## Premiers pas

Le panneau s'ouvre avec la touche **J** en jeu, ou avec le bouton **AgriBot** de la liste des serveurs et du menu de pause. Chaque réglage est enregistré dès qu'il change.

1. **Stations** : le nom du home de chaque station, dans l'ordre de visite. « Ajouter une série » crée d'un coup `station1` à `station12`. Des stations côte à côte ? [Un seul home suffit](#des-stations-côte-à-côte).
2. **Culture** : la plante, le boost et la durée de l'eau.
3. **Coffres** : ceux des seaux et des graines. Posés près des stations, [le bot les trouve et y va à pied](#des-coffres-près-des-stations). Ailleurs, chacun a son propre home.
4. **Connexion** : le mot de passe de `/login`.
5. **Accueil** : « Démarrer ».

S'il manque quelque chose, l'accueil le dit et mène à la bonne page.

## Utiliser le bot

| Bouton | Effet |
| --- | --- |
| Démarrer | Commence tout de suite s'il y a du travail. Si tout pousse encore, attend la prochaine récolte. |
| Tout visiter | Visite toutes les stations, même celles qui poussent encore. |
| Programmer | Démarre après le délai choisi. |
| Récolter maintenant | N'attend pas la fin du compte à rebours. |
| Pause | Vous rend la main sans rien oublier. « Reprendre » continue à la même station. |
| Arrêter | Arrête le bot. Ce qui pousse dans chaque station reste connu. |

Bot arrêté et joueur sur le serveur, l'accueil propose aussi des actions seules : visiter une station en cliquant dessus, régler les seaux, les remplir, prendre des graines.

Pendant que le bot travaille, le jeu peut rester en arrière-plan. Un bandeau dans un coin de l'écran dit ce qu'il fait et quand il repart :

![Le bandeau pendant une récolte](docs/images/bandeau.jpg)

Deux autres touches, sans affectation au départ, démarrent et mettent en pause le bot : Options, Commandes, AgriBot.

### Des stations côte à côte

Pour des stations voisines, disposées en U par exemple, un seul home suffit : le bot va de l'une à l'autre à pied.

1. En jeu, créez un home près des stations, là où l'on peut marcher.
2. Bot arrêté et joueur sur le serveur, ouvrez la page **Stations**, écrivez le nom de ce home et cliquez sur « Repérer les stations ».

Le bot s'y téléporte et cherche les pots de fleurs jusqu'à 24 blocs autour de lui. Il ouvre chacun d'eux pour savoir si c'est une station, puis passe voir où mènent les autres homes de la liste. Ceux qui menaient aux mêmes stations quittent la liste : vous pouvez les supprimer sur le serveur pour libérer de la place. Ce que le mod savait de chaque station est gardé.

![Le plan d'une ferme en U, dans la page Stations](docs/images/stations.jpg)

- Le plan de la page Stations les montre vues du dessus, dans l'ordre de visite. Cliquez sur l'une d'elles pour que le bot la saute.
- Le bot contourne les murs, les clôtures, les trous, l'eau et ce qui blesse. Il monte et descend une marche d'un bloc.
- Il ne court jamais, et s'il doit passer au ras de la lave ou d'un feu, il s'accroupit.
- Après avoir ajouté ou déplacé une station, cliquez sur « Repérer à nouveau ».
- Une station isolée garde son propre home.

### Des coffres près des stations

Posez à côté des stations un coffre pour les seaux et un pour les graines, ou un seul pour les deux. Le bot y va à pied, sans `/home`. Le matin, il y range les seaux qu'il a en trop ; l'après-midi, il les y reprend.

**Le bot les trouve seul.** « Repérer les stations » ouvre aussi les coffres et les tonneaux à moins de 8 blocs du home ou d'une station. Celui qui contient des seaux devient le coffre à seaux, celui qui contient des graines le coffre à graines. Si aucun ne contient de seaux, le coffre vide le plus proche les recevra. Pour ne chercher que les coffres : page **Coffres**, « Repérer les coffres ».

**Ou vous les choisissez.** Ouvrez un coffre : à sa gauche, cliquez sur « Seaux » ou sur « Graines ». Les boutons apparaissent jusqu'à 24 blocs d'une station repérée, ou du dernier home où vous êtes allé.

![Les boutons à gauche d'un coffre](docs/images/coffre.jpg)

- La page Coffres montre la liste. Un coffre sans aucun rôle est ignoré, même quand le bot cherche à nouveau.
- Un entonnoir sous un coffre le vide : le bot n'y retrouverait pas ses seaux. Choisissez plutôt le coffre que cet entonnoir remplit.
- Plusieurs plantes se sèment avec le même objet, des graines de blé par exemple. Si le serveur a écrit le nom de la plante dessus, le bot ne prend que la bonne.
- Les coffres qui ont leur propre home servent encore, quand les coffres voisins ne suffisent pas ou ne sont pas accessibles.

### Ce qu'il fait tout seul

- Il récolte les stations prêtes en même temps pendant un seul passage. Une station décalée a son propre passage.
- Il arrose seulement si l'eau ne tient pas jusqu'à la récolte, et revient arroser entre deux récoltes s'il le faut.
- Il évite le redémarrage quotidien du serveur, et garde un seul seau sur lui le matin si vous le voulez.
- Il tient compte de ce que vous faites à la main : il ne refait pas une station que vous venez de récolter et de semer.
- Si vous jouez déjà sur le serveur, il continue avec votre connexion, sans renvoyer `/login`.

### Quand quelque chose se passe mal

| Situation | Réaction |
| --- | --- |
| Connexion coupée, redémarrage | Il revient et reprend à la station où il en était. |
| Renvoi au hub | Il retourne sur le serveur de jeu et reprend. |
| Déconnexions ou renvois répétés | Il espace ses retours et vous prévient. |
| Serveur injoignable | Il réessaie, de moins en moins souvent. |
| Une station échoue | Nouvel essai, puis reconnexion, puis il la saute et vous prévient. |
| Un pot de fleurs a disparu, ou un mur le cache | Pareil, et le journal dit lequel. |
| Event qui téléporte tout le monde | Il se déconnecte et revient plus tard. |
| Captcha | Il vous appelle et attend votre réponse. |
| Compte connecté ailleurs | Il se met en pause. |
| Plus de graines | Il s'arrête et vous prévient. |
| Un coffre à seaux inaccessible | Il essaie le suivant, puis travaille avec les seaux qu'il a. |
| Vous êtes dans un autre monde | Il vous prévient et attend que vous en sortiez. |

## Réponses automatiques

Cette fonction est désactivée au départ. Avec une clé API [Mistral](https://console.mistral.ai/), le mod répond aux joueurs qui vous parlent, pendant les minutes qui suivent chaque arrivée du bot.

- Les messages des autres joueurs sont alors envoyés à Mistral.
- Chaque réponse commence par `[auto]`, sauf si vous retirez cette marque.
- À la question « tu es un bot ? », le mod ne répond jamais : il vous appelle.
- Le banc d'essai montre ce qu'il répondrait, sans rien envoyer sur le serveur.

## Fichiers et confidentialité

Tout est dans `config/agribot/` :

| Fichier | Contenu |
| --- | --- |
| `settings.json` | Réglages, y compris les textes du serveur reconnus par le mod |
| `secrets.json` | Mot de passe et clé API, **en clair** : ne partagez jamais ce fichier |
| `memory.json` | Ce qui pousse dans chaque station, et depuis quand |
| `stats.json` | Statistiques |
| `journal.log` | Ce que le mod a fait |

Le mot de passe n'est envoyé qu'au serveur configuré, une fois par connexion, sauf si le serveur le redemande. Il est retiré des journaux et des rapports. La clé API peut aussi venir de la variable d'environnement `MISTRAL_API_KEY`.

Un fichier modifié à la main peut contenir une erreur : seule la valeur impossible est remplacée. Un fichier illisible est gardé sous le nom `.corrompu`, et la dernière sauvegarde le remplace.

## En cas de problème

Ne gardez pas de boussole dans la barre d'objets : c'est à elle que le bot reconnaît le hub.

La page **Journal** raconte ce que le mod a fait et pourquoi. « Copier un rapport » rassemble les versions, les réglages et les dernières lignes, sans le mot de passe ni la clé, à coller dans un [signalement](https://github.com/Dayti-0/Agri-Bot-1.21.4/issues).

Si le serveur change le texte d'un message, par exemple « Votre Station de Croissance est déjà pleine d'eau », corrigez-le dans la partie `serverTexts` de `settings.json`, jeu fermé.

## Développer

Il faut Java 21.

```bash
./gradlew build                   # compile et teste le cœur du bot, sans Minecraft
./gradlew runClientGameTest       # teste dans le vrai client, sur un serveur local
./gradlew runProductionGameTest   # pareil, avec le jar livré
```

Les tests en jeu ne contactent jamais le vrai serveur. L'organisation du code est décrite dans [docs/architecture.md](docs/architecture.md), et les nouveautés dans [CHANGELOG.md](CHANGELOG.md).

## Licence

[CC0 1.0](LICENSE) : domaine public.
