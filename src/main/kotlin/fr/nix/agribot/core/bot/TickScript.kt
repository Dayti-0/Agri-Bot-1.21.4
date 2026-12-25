package fr.nix.agribot.core.bot

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.createCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/**
 * Déroule un programme un tick à la fois.
 *
 * Le bot s'écrit comme une suite d'instructions ordinaires : « ouvre le menu, attends, clique ».
 * À chaque [nextTick], le programme s'arrête et rend la main au jeu ; [tick] le reprend au même endroit
 * au tick suivant. Tout se passe sur le thread du jeu.
 */
class TickScript {
    private var next: Continuation<Unit>? = null
    private var failure: Throwable? = null

    val isRunning: Boolean get() = next != null

    /** Prépare le programme, qui commencera au prochain [tick]. Remplace celui qui tournait. */
    fun start(program: suspend () -> Unit) {
        stop()
        next = program.createCoroutine(Continuation(EmptyCoroutineContext) { result ->
            next = null
            failure = result.exceptionOrNull()
        })
    }

    /** À appeler depuis le programme : attend le tick suivant */
    suspend fun nextTick(): Unit = suspendCoroutine { next = it }

    /** Avance jusqu'au prochain [nextTick]. Une erreur du programme ressort ici. */
    fun tick() {
        val step = next ?: return
        next = null
        step.resume(Unit)
        rethrow()
    }

    /** Arrête le programme là où il en est, en exécutant ses blocs finally. */
    fun stop() {
        val step = next ?: return
        next = null
        step.resumeWithException(Stopped)
        // Un bloc finally ne peut pas faire attendre l'arrêt
        next = null
        if (failure === Stopped) failure = null
        rethrow()
    }

    private fun rethrow() {
        val error = failure ?: return
        failure = null
        throw error
    }

    /** Hérite de Throwable et non d'Exception, pour ne pas être attrapé par mégarde dans le programme */
    private object Stopped : Throwable("script arrêté", null, false, false) {
        private fun readResolve(): Any = Stopped
    }
}
