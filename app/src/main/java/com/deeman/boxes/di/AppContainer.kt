package com.deeman.boxes.di

import android.content.Context
import com.deeman.boxes.auth.GoogleAuthClient
import com.deeman.boxes.data.BoxRepository
import com.deeman.boxes.data.db.BoxesDatabase
import com.deeman.boxes.data.prefs.AppPreferences
import com.deeman.boxes.data.prefs.boxesDataStore
import com.deeman.boxes.importer.LegacyImporter
import com.deeman.boxes.remote.SheetGateway
import com.deeman.boxes.remote.SheetsApi
import com.deeman.boxes.sync.SyncCoordinator
import com.deeman.boxes.sync.SyncEngine
import com.deeman.boxes.sync.SyncScheduler
import com.deeman.boxes.sync.SyncStatusStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * Manual dependency container: one object graph for the whole app, no annotation processing and
 * no hidden magic, which keeps the project easy to extend.
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val database: BoxesDatabase by lazy { BoxesDatabase.build(appContext) }
    val preferences: AppPreferences by lazy { AppPreferences(appContext.boxesDataStore) }
    val auth: GoogleAuthClient by lazy { GoogleAuthClient(appContext, preferences) }

    private val httpClient by lazy { SheetsApi.httpClient() }
    val sheetsApi: SheetsApi by lazy { SheetsApi(httpClient, json) { auth.cachedAccessToken() } }
    val gateway: SheetGateway by lazy { SheetGateway(sheetsApi) }

    val statusStore: SyncStatusStore = SyncStatusStore()

    val syncEngine: SyncEngine by lazy {
        SyncEngine(
            db = database,
            gateway = gateway,
            prefs = preferences,
            status = statusStore,
            tokenProvider = { auth.cachedAccessToken() },
        )
    }

    val scheduler: SyncScheduler by lazy { SyncScheduler(appContext) }
    val syncCoordinator: SyncCoordinator by lazy { SyncCoordinator(syncEngine, scheduler) }
    val repository: BoxRepository by lazy { BoxRepository(database, scheduler) }
    val importer: LegacyImporter by lazy { LegacyImporter(sheetsApi, database, repository, scheduler) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start() {
        scheduler.ensurePeriodicSync()
        scope.launch {
            combine(
                database.boxDao().observePendingBoxes(),
                database.itemDao().observePendingItems(),
                database.conflictDao().observeAll(),
            ) { pendingBoxes, pendingItems, conflicts ->
                intArrayOf(pendingBoxes, pendingItems, conflicts.size)
            }.collect { counts ->
                statusStore.setCounts(pending = counts[0] + counts[1], conflicts = counts[2])
            }
        }
        scope.launch {
            preferences.lastSyncAt.collect { statusStore.setLastSync(it) }
        }
    }
}
