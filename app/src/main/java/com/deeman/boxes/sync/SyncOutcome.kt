package com.deeman.boxes.sync

sealed interface SyncOutcome {

    data class Success(
        val fetched: Int,
        val pushed: Int,
        val deleted: Int,
        val conflicts: Int,
        val ignoredRows: Int,
    ) : SyncOutcome

    data object NeedSignIn : SyncOutcome

    data object NotConfigured : SyncOutcome

    data class StructureMissing(val missing: List<String>) : SyncOutcome

    data class Offline(val message: String) : SyncOutcome

    data class Failure(val message: String) : SyncOutcome
}
