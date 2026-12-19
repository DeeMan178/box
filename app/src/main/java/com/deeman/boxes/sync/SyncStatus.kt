package com.deeman.boxes.sync

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class SyncPhase {
    IDLE,
    SYNCING,
    OK,
    ERROR,
    NEED_SIGN_IN,
    NOT_CONFIGURED,
    STRUCTURE_MISSING,
}

data class SyncStatus(
    val phase: SyncPhase = SyncPhase.IDLE,
    val message: String? = null,
    val lastSyncAt: Long? = null,
    val pending: Int = 0,
    val conflicts: Int = 0,
)

/** Process-wide sync state, observed by the UI and updated by the sync engine and the worker. */
class SyncStatusStore {
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status.asStateFlow()

    fun setPhase(phase: SyncPhase, message: String? = null) = _status.update { it.copy(phase = phase, message = message) }

    fun setCounts(pending: Int, conflicts: Int) = _status.update { it.copy(pending = pending, conflicts = conflicts) }

    fun setLastSync(at: Long?) = _status.update { it.copy(lastSyncAt = at) }

    fun setMessage(message: String?) = _status.update { it.copy(message = message) }

    fun applyOutcome(outcome: SyncOutcome, lastSyncAt: Long?) {
        _status.update { current ->
            when (outcome) {
                is SyncOutcome.Success -> current.copy(
                    phase = SyncPhase.OK,
                    message = null,
                    lastSyncAt = lastSyncAt ?: current.lastSyncAt,
                )
                SyncOutcome.NeedSignIn -> current.copy(
                    phase = SyncPhase.NEED_SIGN_IN,
                    message = "Нужно войти в Google и разрешить доступ к таблице",
                )
                SyncOutcome.NotConfigured -> current.copy(
                    phase = SyncPhase.NOT_CONFIGURED,
                    message = "Таблица не выбрана",
                )
                is SyncOutcome.StructureMissing -> current.copy(
                    phase = SyncPhase.STRUCTURE_MISSING,
                    message = "В таблице нет вкладок: ${outcome.missing.joinToString(", ")}",
                )
                is SyncOutcome.Offline -> current.copy(phase = SyncPhase.ERROR, message = outcome.message)
                is SyncOutcome.Failure -> current.copy(phase = SyncPhase.ERROR, message = outcome.message)
            }
        }
    }
}
