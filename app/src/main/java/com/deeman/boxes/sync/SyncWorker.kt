package com.deeman.boxes.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.deeman.boxes.BoxesApplication

/**
 * Background sync. It never shows UI: it reuses the access token the app obtained while it was
 * in the foreground. Without a token it stops quietly and reports "нужно войти" - it does not
 * pretend that data was synchronised.
 */
class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val application = applicationContext as? BoxesApplication ?: return Result.failure()
        val engine = application.container.syncEngine
        return when (val outcome = engine.sync()) {
            is SyncOutcome.Success -> Result.success(workDataOf("result" to "ok"))
            SyncOutcome.NeedSignIn -> Result.success(workDataOf("result" to "need_sign_in"))
            SyncOutcome.NotConfigured -> Result.success(workDataOf("result" to "not_configured"))
            is SyncOutcome.StructureMissing -> Result.success(workDataOf("result" to "structure_missing"))
            is SyncOutcome.Offline -> if (runAttemptCount < 4) Result.retry() else Result.success()
            is SyncOutcome.Failure -> if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        const val TAG = "box-sync"
        const val UNIQUE_SYNC = "box-sync-once"
        const val UNIQUE_PERIODIC = "box-sync-periodic"
    }
}
