package fr.nix.agribot.core.farm

import fr.nix.agribot.core.storage.JsonStore
import java.time.Clock

/**
 * Tient à jour la mémoire de la ferme et l'enregistre à chaque changement :
 * une coupure du jeu ne fait perdre au plus que l'action en cours.
 */
class FarmLedger(private val store: JsonStore<FarmMemory>, private val clock: Clock) {
    var memory: FarmMemory = store.load()
        private set

    /** Le bot travaillait quand le jeu a été fermé, et n'a pas été relancé depuis */
    var wasInterrupted: Boolean = memory.running
        private set

    fun station(name: String): StationRecord = memory.stations[name] ?: StationRecord()

    fun sowing(name: String) = updateStation(name) { it.copy(sowingAt = clock.millis()) }

    fun seedRefused(name: String) = updateStation(name) { it.copy(sowingAt = 0) }

    fun planted(name: String, plant: String, at: Long = clock.millis()) =
        updateStation(name) { it.copy(plant = plant, sowingAt = 0, plantedAt = at, notReadyAt = 0, failedAt = 0) }

    fun harvested(name: String, at: Long = clock.millis()) = updateStation(name) { it.copy(harvestedAt = at, notReadyAt = 0, failedAt = 0) }

    fun watered(name: String) = updateStation(name) { it.copy(wateredAt = clock.millis(), failedAt = 0) }

    fun notReady(name: String) = updateStation(name) { it.copy(notReadyAt = clock.millis(), failedAt = 0) }

    fun failed(name: String) = updateStation(name) { it.copy(failedAt = clock.millis()) }

    fun setRunning(running: Boolean) {
        wasInterrupted = false
        update { it.copy(running = running) }
    }

    /** Suit une station renommée ou supprimée dans les réglages */
    fun renameStations(before: List<String>, after: List<String>) = update { memory ->
        val renamed = if (before.size == after.size) before.zip(after).filter { (old, new) -> old != new && old !in after && new !in before }.toMap() else emptyMap()
        val stations = memory.stations.mapKeys { (name, _) -> renamed[name] ?: name }.filterKeys { it in after }
        memory.copy(stations = stations)
    }

    /** Oublie tout ce qui est connu des stations */
    fun forgetStations() = update { it.copy(stations = emptyMap()) }

    private fun updateStation(name: String, change: (StationRecord) -> StationRecord) =
        update { it.copy(stations = it.stations + (name to change(station(name)))) }

    private fun update(change: (FarmMemory) -> FarmMemory) {
        val next = change(memory)
        if (next == memory) return
        memory = next
        store.save(next)
    }
}
