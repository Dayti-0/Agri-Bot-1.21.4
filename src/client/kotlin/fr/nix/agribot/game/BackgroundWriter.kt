package fr.nix.agribot.game

import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Écrit les fichiers du mod l'un après l'autre, sans faire attendre le jeu. */
class BackgroundWriter : Executor {
    private val thread = Executors.newSingleThreadExecutor { task -> Thread(task, "AgriBot-fichiers").apply { isDaemon = true } }

    override fun execute(command: Runnable) {
        // Le jeu se ferme : écrire tout de suite
        if (thread.isShutdown) command.run() else thread.execute(command)
    }

    /** Termine les écritures en attente, à la fermeture du jeu */
    fun finish() {
        thread.shutdown()
        thread.awaitTermination(5, TimeUnit.SECONDS)
    }
}
