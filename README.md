# AgriBot

Mod Fabric pour Minecraft 1.21.4 : le bot se connecte au serveur, récolte, replante et arrose les stations, puis attend la prochaine pousse et recommence.

## Installer

1. Installer [Fabric Loader](https://fabricmc.net/use/installer/) 0.18.4 ou plus pour Minecraft 1.21.4, avec les mods Fabric API et Fabric Language Kotlin.
2. Récupérer `agribot-1.0.0.jar` : sur GitHub, onglet **Actions**, dernier « Build » réussi, fichier `agribot-mod` en bas de la page.
3. Copier le `.jar` (pas celui qui finit par `-sources`) dans le dossier `mods`.

## Utiliser

Tout se passe sur l'écran **Multijoueur**.

- **Config** : plante, boost, homes des coffres, mot de passe `/login`, stations. La molette fait défiler les stations.
- **AgriBot** : se connecte et lance le bot. Le bouton juste à gauche ajoute 10 minutes d'attente, **0** remet l'attente à zéro.
- **Stop** : arrête le bot, le minuteur et le démarrage automatique. Visible seulement quand il y a quelque chose à arrêter, aussi dans le menu pause (Échap) sous le nom **Stop AgriBot**.
- **Stats** : gains par plante, et classement des plantes par profit horaire avec le boost réglé.

Le mot de passe n'est envoyé qu'au serveur configuré. Il est enregistré en clair dans `config/agribot.json` : ne pas partager ce fichier.

## Développer

```bash
./gradlew build               # compile et lance les tests unitaires (src/test)
./gradlew runClientGameTest   # ouvre le vrai jeu et vérifie écrans, coffre et connexion sur un serveur local (src/gametest)
```

La détection des menus est décrite dans [MENU_DETECTION.md](MENU_DETECTION.md).
