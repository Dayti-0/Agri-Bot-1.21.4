# Architecture d'AgriBot

Le code est coupé en deux parties :

- **Le cœur** (`src/main`, paquet `fr.nix.agribot.core`) décide de tout : quand se connecter, quoi faire, que retenir. Il ne connaît pas Minecraft.
- **Le client** (`src/client`) relie le cœur au jeu et dessine l'interface.

Le cœur voit le jeu à travers une seule interface, [`Game`](../src/main/kotlin/fr/nix/agribot/core/game/Game.kt). Le vrai jeu en est une version (`MinecraftGame`), le serveur simulé des tests en est une autre (`FakeServer`). C'est ce qui permet de tester un passage complet du bot, ses erreurs et ses attentes de plusieurs heures en quelques millisecondes. `ArchitectureTest` refuse tout import de Minecraft dans le cœur.

## Le cœur

[`AgriCore`](../src/main/kotlin/fr/nix/agribot/core/AgriCore.kt) assemble les pièces. L'interface et le jeu ne passent que par lui.

| Paquet | Rôle |
| --- | --- |
| `bot` | Le bot : supervision, connexion, visite d'une station, seaux, graines, repérage des stations et des coffres |
| `walk` | À pied : ordre de visite, recherche de chemin, plan des stations |
| `farm` | Ce que le mod sait de chaque station, quand revenir, et ce que le joueur fait ou choisit lui-même |
| `chat` | Lecture du chat et réponses automatiques |
| `config` | Réglages, leur vérification, reprise de la version 1 |
| `server` | Sens des messages du serveur et des déconnexions, identification du joueur |
| `plant`, `stats` | Plantes, prix, statistiques |
| `journal`, `storage` | Journal, rapport de diagnostic, fichiers |
| `game` | La frontière avec Minecraft |

Tout se passe sur le thread du jeu. Seules l'écriture des fichiers (`BackgroundWriter`) et les requêtes à Mistral ont le leur.

### Un programme écrit d'une traite

Le bot s'écrit comme une suite d'instructions : « téléporte-toi, ouvre le menu, clique ». Ce sont des fonctions `suspend`, déroulées par [`TickScript`](../src/main/kotlin/fr/nix/agribot/core/bot/TickScript.kt) : à chaque `nextTick()`, le programme rend la main au jeu et reprend au même endroit au tick suivant. Il n'y a ni machine à états à tenir à jour, ni bibliothèque de coroutines.

Pendant chaque attente, [`Controls`](../src/main/kotlin/fr/nix/agribot/core/bot/Controls.kt) surveille ce qui se passe autour et lève une `Interruption` : déconnexion, renvoi au hub, event, pause. Les gestes du bot n'ont donc pas à s'en occuper.

SurvivalWorld est un réseau : le client passe d'un serveur à l'autre sans se déconnecter, et son inventaire arrive un peu après lui. `Game.arrivals` compte ces arrivées. En changer pendant une téléportation est normal ; à un autre moment, le joueur a été renvoyé. Le bot ne juge jamais ce qui manque dans l'inventaire juste après une arrivée.

Un réseau identifie le joueur une seule fois, à son arrivée, souvent sur un serveur réservé à cela. Le bot envoie donc `/login` quand il ouvre lui-même la connexion. Si elle était déjà ouverte, [`Identification`](../src/main/kotlin/fr/nix/agribot/core/server/Identification.kt) dit s'il reste à le faire : le serveur le demande dans le chat, ou le joueur est encore sur le premier serveur (`Game.isTransferred`) et n'a pas tapé son mot de passe.

Tout ce qui peut mal tourner remonte à `FarmBot.live()`, qui choisit la suite :

| Exception | Suite |
| --- | --- |
| `Interruption` | Selon le cas : pause, retour depuis le hub, reconnexion plus tard. Répétée sans avancer, elle espace les retours et prévient le joueur |
| `StationFailure` | Nouvel essai, puis reconnexion, puis station sautée |
| `BotFailure` | Reconnexion, de plus en plus espacée ; arrêt si `fatal` |
| `PlayerNeeded` | Pause et alerte |

Une `Session` garde la liste des stations qui restent à visiter. Elle survit aux déconnexions.

### D'une station à l'autre

Une station est un pot de fleurs, un bloc de six pixels de côté. Un `Station` des réglages est un home. S'il a des `pots`, chacun est une station à part, visitée à pied (`Station.stops`) ; sinon, le home mène devant l'unique station.

- [`Survey`](../src/main/kotlin/fr/nix/agribot/core/bot/Survey.kt) trouve les pots autour d'un home et ouvre chacun d'eux : seule une station a un menu. `AgriCore` les range ensuite dans la liste, et la mémoire de chaque station la suit grâce aux coordonnées de son pot, même si son nom change.
- [`Route`](../src/main/kotlin/fr/nix/agribot/core/walk/Route.kt) choisit l'ordre de visite le plus court. [`PathFinder`](../src/main/kotlin/fr/nix/agribot/core/walk/PathFinder.kt) cherche un chemin de case en case (A*), puis coupe au plus droit. Il ne voit du monde que des boîtes, données par `Game.terrain`.
- [`Walker`](../src/main/kotlin/fr/nix/agribot/core/bot/Walker.kt) suit ce chemin avec les touches du joueur, et s'arrête dès que le pot est assez près et visible, debout comme accroupi. Au ras de la lave ou d'un feu, il s'accroupit et repart de l'arrêt à chaque case : debout, il glisserait dedans au premier virage. Si quelque chose l'arrête en route, il évite cette case et cherche un autre chemin.
- `Controls.useItem()` vise le pot ou le coffre (`Target`) avant chaque clic, et refuse de cliquer à côté.

`Controls.home` retient le home où se trouve le bot. Dès qu'il n'en est plus sûr, après une coupure, un event ou un échec, il repasse par `/home`.

### Les coffres

Un `Chest` des réglages est un coffre posé près des stations : un bloc, le home d'où partir, et ses rôles, seaux ou graines. Un coffre lointain n'est qu'un home (`Homes`). `Settings` range les deux dans une même liste de `Depot`, les voisins d'abord : ni `Buckets` ni `Seeds` ne savent comment on y va, c'est le travail de [`ChestVisits`](../src/main/kotlin/fr/nix/agribot/core/bot/ChestVisits.kt).

- [`ChestFinder`](../src/main/kotlin/fr/nix/agribot/core/bot/ChestFinder.kt) ouvre les coffres voisins et devine leur rôle à leur contenu. Un coffre déjà dans la liste garde les rôles que le joueur lui a donnés ; sans aucun rôle, il est écarté pour de bon.
- [`ChestPicker`](../src/main/kotlin/fr/nix/agribot/core/farm/ChestPicker.kt) relie le coffre que le joueur vient d'ouvrir au bloc où il a cliqué. Les boutons de son écran (`ChestButtons`) ne font que lui parler.
- Devant un coffre inaccessible, le bot passe au suivant. Seul le manque de graines interrompt un passage.
- [`SeedLabels`](../src/main/kotlin/fr/nix/agribot/core/plant/SeedLabels.kt) lit le nom que le serveur a écrit sur une graine. Sans nom de plante reconnu, l'objet seul compte.

### Quand revenir

[`StationRecord`](../src/main/kotlin/fr/nix/agribot/core/farm/StationRecord.kt) retient des heures, pas des états : semée, récoltée, arrosée. [`Planner`](../src/main/kotlin/fr/nix/agribot/core/farm/Planner.kt) en déduit le prochain départ, avec le boost, la durée de l'eau et le redémarrage du serveur. Changer un réglage change donc aussitôt toutes les prévisions.

Une coupure peut cacher le résultat d'un clic. Le semis est donc noté avant le clic (`sowingAt`), et la visite suivante tranche : si la station refuse une nouvelle graine, c'est qu'il avait réussi. Il est alors compté une seule fois, à la bonne heure. Même principe pour une récolte.

[`FarmWatcher`](../src/main/kotlin/fr/nix/agribot/core/farm/FarmWatcher.kt) remplit la même mémoire quand c'est le joueur qui travaille : le bot sait ainsi ce qu'il n'a pas à refaire.

### Réglages et fichiers

`Settings` est immuable : une modification crée une copie, passée à `AgriCore.save()`, qui la vérifie et l'enregistre. `JsonStore` relit un fichier valeur par valeur : une valeur absente ou impossible est remplacée seule. Le mot de passe et la clé API sont dans `Secrets`, un fichier à part, jamais copié ni écrit dans un journal.

## Le client

| Fichier | Rôle |
| --- | --- |
| `AgriBotClient` | Point d'entrée : relie le cœur aux événements du jeu |
| `game/MinecraftGame` | Le jeu vu et commandé par le bot |
| `game/MinecraftTerrain` | Les blocs autour du joueur : ce qui l'arrête, ce qui le blesse, les pots de fleurs, les coffres |
| `mixin/MinecraftClientAccessor` | Accès au clic droit du jeu |
| `mixin/ClientPlayerEntityMixin` | Empêche le joueur de courir pendant que le bot marche |
| `ui/kit` | Éléments d'interface : blocs, boutons, champs, zone qui défile |
| `ui/panel` | Le panneau et ses pages |
| `ui/Hud`, `ui/Notices`, `ui/Keys` | Bandeau, alertes, touches |
| `ui/ScreenButtons`, `ui/ChestButtons` | Boutons ajoutés aux menus du jeu et à l'écran d'un coffre |

### L'interface

Une page décrit ses blocs dans `build()`. Chaque bloc reçoit sa largeur et décide de sa hauteur, à chaque image. Les boutons et les textes relisent leur valeur au même moment : il n'y a rien à rafraîchir à la main. Une page qui doit changer de blocs le dit avec `version()`.

`status()` résume ce que fait le mod. Le panneau, le bandeau et la liste des serveurs affichent ce même résumé.

### Textes

Le cœur ne produit que des `Msg` : une clé et des valeurs. L'interface les traduit avec `fr_fr.json` et `en_us.json`. `LanguageFilesTest` vérifie que les deux langues ont les mêmes clés, que chaque clé utilisée existe et qu'aucune n'est oubliée.

## Tests

| Commande | Ce qui est vérifié |
| --- | --- |
| `./gradlew test` | Le cœur, sur un serveur simulé et avec une horloge qui avance à la demande |
| `./gradlew test -Pendurance=200` | Pareil, avec vingt fois plus de tirages au hasard |
| `./gradlew runClientGameTest` | Le vrai client : interface à la souris et au clavier, bot sur un serveur Minecraft local |
| `./gradlew runProductionGameTest` | Les mêmes tests avec le jar livré, dans un client installé comme celui d'un joueur |

Le test d'endurance (`EnduranceTest`) fait vivre une ferme pendant six jours et déclenche des incidents au hasard : coupures, redémarrages, renvois au hub, events, captchas, menus qui ne s'ouvrent pas. À la fin, chaque récolte et chaque semis doit être compté exactement une fois, et aucun seau ne doit manquer.

Le test des terrains (`RoughGroundTest`) construit au hasard des fermes en U pleines de trous, de marches, de murs, de barrières et de lave. Le bot doit atteindre chaque station où un joueur prudent irait, sans tomber ni se brûler.

Le joueur simulé marche, glisse, saute et tombe comme dans le jeu (`FakeBody`), au milieu des blocs que chaque test pose (`FakeWorld`).

Le serveur local (`FarmServer`) imite l'identification, au hub ou sur un serveur à part, le captcha, le hub et son menu, le passage d'un serveur à l'autre, les homes, les coffres et les stations, qui sont de vrais pots de fleurs. `Horseshoe` y construit une ferme en U, avec ses coffres. Il ne remplace pas un essai sur le vrai serveur : si celui-ci change ses menus ou ses messages, seul un essai le montrera.

Les captures d'écran des tests sont dans `build/run/*/screenshots`, et dans les fichiers de chaque « Build » sur GitHub.

## Ajouter...

**Un réglage** : une propriété avec sa valeur par défaut dans `Settings.kt`, sa vérification dans `SettingsRepair.kt`, une ligne dans la page voulue, et les textes `clé` et `clé.hint` dans les deux langues.

**Une plante** : une ligne dans `Plants.kt`. L'identifiant est enregistré dans les fichiers du joueur : ne jamais le changer.

**Une nouvelle version de Minecraft** : les versions dans `gradle.properties`. Seuls `src/client` et `src/gametest` peuvent demander des corrections.
