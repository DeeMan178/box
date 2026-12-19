package com.deeman.boxes.sync

/**
 * Single entry point used by the UI for "sync now" and for scheduling background work.
 */
class SyncCoordinator(
    private val engine: SyncEngine,
    private val scheduler: SyncScheduler,
) {
    fun requestBackgroundSync(delaySeconds: Long = 3) = scheduler.requestSync(delaySeconds)

    /** Runs synchronously in the caller scope so the UI can show the result immediately. */
    suspend fun syncNow(): SyncOutcome = engine.sync()

    fun ensurePeriodicSync() = scheduler.ensurePeriodicSync()

    fun stop() = scheduler.cancelAll()
}
