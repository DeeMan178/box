package com.deeman.boxes.ui.screens

import android.app.Activity
import android.content.IntentSender
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.deeman.boxes.BuildConfig
import com.deeman.boxes.auth.GoogleAuthClient
import com.deeman.boxes.auth.SignInResult
import com.deeman.boxes.auth.TokenResult
import com.deeman.boxes.core.Timestamps
import com.deeman.boxes.data.prefs.AppPreferences
import com.deeman.boxes.di.AppContainer
import com.deeman.boxes.remote.SheetGateway
import com.deeman.boxes.remote.SheetsApiException
import com.deeman.boxes.remote.SheetsNetworkException
import com.deeman.boxes.sync.SyncCoordinator
import com.deeman.boxes.sync.SyncStatus
import com.deeman.boxes.sync.SyncStatusStore
import com.deeman.boxes.ui.FormField
import com.deeman.boxes.ui.ProgressRow
import com.deeman.boxes.ui.SectionCard
import com.deeman.boxes.ui.SyncStrip
import com.deeman.boxes.ui.appViewModel
import com.deeman.boxes.ui.describeOutcome
import com.deeman.boxes.ui.findActivity
import com.deeman.boxes.ui.theme.BoxesColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val auth: GoogleAuthClient,
    private val preferences: AppPreferences,
    private val gateway: SheetGateway,
    private val syncCoordinator: SyncCoordinator,
    statusStore: SyncStatusStore,
) : ViewModel() {

    val accountEmail: StateFlow<String?> = preferences.accountEmail
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val spreadsheetId: StateFlow<String?> = preferences.spreadsheetId
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val spreadsheetTitle: StateFlow<String?> = preferences.spreadsheetTitle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val status: StateFlow<SyncStatus> = statusStore.status

    private val _linkInput = MutableStateFlow("")
    val linkInput: StateFlow<String> = _linkInput.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _consent = MutableStateFlow<IntentSender?>(null)
    val consent: StateFlow<IntentSender?> = _consent.asStateFlow()

    val isAuthConfigured: Boolean = auth.isConfigured
    val hasToken: Boolean get() = auth.cachedAccessToken() != null

    fun updateLink(value: String) {
        _linkInput.value = value
    }

    fun clearMessage() {
        _message.value = null
    }

    fun clearConsent() {
        _consent.value = null
    }

    fun signInAndAuthorize(activity: Activity) {
        viewModelScope.launch {
            _busy.value = true
            when (val result = auth.signIn(activity)) {
                is SignInResult.Success -> {
                    _message.value = "Вход выполнен: ${result.email}"
                    requestToken(activity)
                }
                is SignInResult.Failed -> _message.value = result.message
                SignInResult.NotConfigured -> _message.value = NOT_CONFIGURED_HINT
            }
            _busy.value = false
        }
    }

    fun requestToken(activity: Activity) {
        viewModelScope.launch {
            when (val result = auth.acquireAccessToken(activity)) {
                is TokenResult.Token -> {
                    _message.value = "Доступ к Google Таблицам получен"
                    syncCoordinator.requestBackgroundSync(1)
                }
                is TokenResult.ConsentRequired -> _consent.value = result.intentSender
                is TokenResult.Failed -> _message.value = result.message
                TokenResult.NotConfigured -> _message.value = NOT_CONFIGURED_HINT
            }
        }
    }

    fun onConsentFinished(granted: Boolean, activity: Activity) {
        if (granted) {
            requestToken(activity)
        } else {
            _message.value = "Доступ к таблице не предоставлен — синхронизация работать не будет"
        }
    }

    fun saveSpreadsheet(activity: Activity) {
        val raw = _linkInput.value
        val id = extractSpreadsheetId(raw)
        if (id == null) {
            _message.value = "Не удалось распознать ссылку. Вставьте ссылку Google Таблицы или её ID."
            return
        }
        viewModelScope.launch {
            _busy.value = true
            try {
                if (auth.cachedAccessToken() == null) {
                    _message.value = "Сначала нажмите «Разрешить доступ к Google Таблицам»"
                    return@launch
                }
                val meta = gateway.readMeta(id)
                preferences.setSpreadsheet(id, meta.title)
                _message.value = "Таблица подключена: ${meta.title.ifBlank { id }}"
                syncCoordinator.requestBackgroundSync(1)
            } catch (error: SheetsApiException) {
                _message.value = describeError(error)
            } catch (error: SheetsNetworkException) {
                _message.value = error.message
            } catch (error: Exception) {
                _message.value = error.message ?: "Не удалось прочитать таблицу"
            } finally {
                _busy.value = false
            }
        }
    }

    fun prepareTable() {
        val id = spreadsheetId.value
        if (id.isNullOrBlank()) {
            _message.value = "Сначала подключите таблицу"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            try {
                val result = gateway.ensureStructure(id)
                val parts = mutableListOf<String>()
                if (result.createdTabs.isNotEmpty()) parts += "созданы вкладки: ${result.createdTabs.joinToString(", ")}"
                if (result.headersWritten.isNotEmpty()) parts += "записаны заголовки: ${result.headersWritten.joinToString(", ")}"
                if (result.protectedColumnsAdded > 0) parts += "защищено служебных столбцов: ${result.protectedColumnsAdded}"
                _message.value = if (parts.isEmpty()) {
                    "Таблица уже подготовлена"
                } else {
                    "Готово: ${parts.joinToString("; ")}"
                }
                syncCoordinator.requestBackgroundSync(1)
            } catch (error: SheetsApiException) {
                _message.value = describeError(error)
            } catch (error: SheetsNetworkException) {
                _message.value = error.message
            } catch (error: Exception) {
                _message.value = error.message ?: "Не удалось подготовить таблицу"
            } finally {
                _busy.value = false
            }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            _busy.value = true
            val outcome = syncCoordinator.syncNow()
            _busy.value = false
            _message.value = describeOutcome(outcome)
        }
    }

    fun signOut() {
        viewModelScope.launch {
            auth.signOut()
            syncCoordinator.stop()
            _message.value = "Вы вышли из Google. Локальные данные сохранены."
        }
    }

    private fun describeError(error: SheetsApiException): String = when (error.statusCode) {
        401 -> "Токен доступа истёк. Нажмите «Разрешить доступ» ещё раз."
        403 -> "Нет доступа к таблице. Проверьте, что аккаунт имеет права редактора. Детали: ${error.message}"
        404 -> "Таблица не найдена. Проверьте ссылку и аккаунт."
        else -> "Ошибка Google: ${error.message}"
    }

    companion object {
        const val NOT_CONFIGURED_HINT =
            "В этой сборке не указан Google OAuth client ID. Инструкция — в README (раздел «Настройка Google Cloud»)."

        private val urlRegex = Regex("/spreadsheets/d/([a-zA-Z0-9-_]+)")
        private val idRegex = Regex("^[a-zA-Z0-9-_]{20,}$")

        fun extractSpreadsheetId(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            urlRegex.find(trimmed)?.let { return it.groupValues[1] }
            return trimmed.takeIf { idRegex.matches(it) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenConflicts: () -> Unit,
) {
    val viewModel: SettingsViewModel = appViewModel {
        SettingsViewModel(
            auth = container.auth,
            preferences = container.preferences,
            gateway = container.gateway,
            syncCoordinator = container.syncCoordinator,
            statusStore = container.statusStore,
        )
    }
    val context = LocalContext.current
    val activity = context.findActivity()
    val email by viewModel.accountEmail.collectAsStateWithLifecycle()
    val spreadsheetId by viewModel.spreadsheetId.collectAsStateWithLifecycle()
    val spreadsheetTitle by viewModel.spreadsheetTitle.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val consent by viewModel.consent.collectAsStateWithLifecycle()
    val linkInput by viewModel.linkInput.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val granted = result.resultCode == Activity.RESULT_OK
        if (activity != null) viewModel.onConsentFinished(granted, activity)
    }

    LaunchedEffect(consent) {
        val sender = consent
        if (sender != null) {
            viewModel.clearConsent()
            runCatching { consentLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
        }
    }

    LaunchedEffect(message) {
        val text = message
        if (text != null) {
            snackbarHostState.showSnackbar(text)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        containerColor = BoxesColors.Black,
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BoxesColors.Black,
                    titleContentColor = BoxesColors.TextPrimary,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("status") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SyncStrip(
                        status = status,
                        busy = busy,
                        onSync = { viewModel.syncNow() },
                        onOpenSettings = {},
                        onOpenConflicts = onOpenConflicts,
                    )
                    if (busy) ProgressRow("Выполняется запрос к Google…")
                }
            }

            item("account") {
                SectionCard(
                    title = "Аккаунт Google",
                    subtitle = "Данные хранятся в вашей Google Таблице, а не на сервере приложения.",
                ) {
                    if (!viewModel.isAuthConfigured) {
                        Text(
                            text = SettingsViewModel.NOT_CONFIGURED_HINT,
                            style = MaterialTheme.typography.bodySmall,
                            color = BoxesColors.Warning,
                        )
                    }
                    Text(
                        text = email?.takeIf { it.isNotBlank() } ?: "Вы не вошли в Google",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (email.isNullOrBlank()) {
                            Button(
                                onClick = { activity?.let { viewModel.signInAndAuthorize(it) } },
                                enabled = !busy && viewModel.isAuthConfigured,
                                modifier = Modifier.heightIn(min = 50.dp),
                            ) { Text("Войти в Google") }
                        } else {
                            Button(
                                onClick = { activity?.let { viewModel.requestToken(it) } },
                                enabled = !busy,
                                modifier = Modifier.heightIn(min = 50.dp),
                            ) { Text("Разрешить доступ к таблице") }
                            OutlinedButton(
                                onClick = { viewModel.signOut() },
                                enabled = !busy,
                                modifier = Modifier.heightIn(min = 50.dp),
                            ) { Text("Выйти") }
                        }
                    }
                    Text(
                        text = "Разрешения: приложение запрашивает только доступ к Google Таблицам " +
                            "(https://www.googleapis.com/auth/spreadsheets) — чтение и запись в ту таблицу, " +
                            "которую вы указали. Доступ к Диску, Gmail и контактам не запрашивается. " +
                            "Токен доступа живёт только в памяти приложения и не сохраняется на устройстве.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                    )
                }
            }

            item("sheet") {
                SectionCard(
                    title = "Google Таблица",
                    subtitle = "Можно указать любую свою таблицу — приложение не привязано к одной ссылке.",
                ) {
                    Text(
                        text = if (spreadsheetId.isNullOrBlank()) {
                            "Таблица не выбрана"
                        } else {
                            "Текущая: ${spreadsheetTitle?.takeIf { it.isNotBlank() } ?: spreadsheetId}\n$spreadsheetId"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FormField(
                        value = linkInput,
                        onValueChange = viewModel::updateLink,
                        label = "Ссылка или ID таблицы",
                        placeholder = "https://docs.google.com/spreadsheets/d/…",
                        keyboardType = KeyboardType.Uri,
                        supportingText = "Вставьте ссылку из адресной строки браузера.",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { activity?.let { viewModel.saveSpreadsheet(it) } },
                            enabled = !busy,
                            modifier = Modifier.heightIn(min = 50.dp),
                        ) { Text("Подключить") }
                        OutlinedButton(
                            onClick = { viewModel.prepareTable() },
                            enabled = !busy && !spreadsheetId.isNullOrBlank(),
                            modifier = Modifier.heightIn(min = 50.dp),
                        ) { Text("Подготовить таблицу") }
                    }
                    OutlinedButton(
                        onClick = { viewModel.syncNow() },
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp),
                    ) { Text("Синхронизировать сейчас") }
                    Text(
                        text = "«Подготовить таблицу» создаёт недостающие вкладки «Коробки», «Вещи», " +
                            "«Настройки», записывает заголовки в пустые первые строки и помечает служебные " +
                            "столбцы (ID, дата изменения) как предупреждение. Существующие данные не изменяются.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                    )
                    Text(
                        text = "Последняя успешная синхронизация: ${Timestamps.formatForUi(status.lastSyncAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                    )
                }
            }

            item("import") {
                SectionCard(
                    title = "Импорт старых вкладок",
                    subtitle = "Если у вас уже есть таблица, где каждая вкладка — отдельная коробка.",
                ) {
                    Text(
                        text = "Импорт выполняется только по вашей команде, исходные вкладки не изменяются " +
                            "и не удаляются. Повторный запуск не создаёт дубликаты.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                    )
                    Button(
                        onClick = onOpenImport,
                        enabled = !busy && !spreadsheetId.isNullOrBlank(),
                        modifier = Modifier.heightIn(min = 50.dp),
                    ) { Text("Открыть импорт") }
                }
            }

            item("conflicts") {
                SectionCard(
                    title = "Конфликты синхронизации",
                    subtitle = "Если таблицу и телефон изменили одновременно, приложение ничего не перезаписывает молча.",
                ) {
                    Text(
                        text = if (status.conflicts == 0) "Конфликтов нет" else "Открытых конфликтов: ${status.conflicts}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (status.conflicts == 0) BoxesColors.TextSecondary else BoxesColors.Warning,
                    )
                    OutlinedButton(
                        onClick = onOpenConflicts,
                        enabled = status.conflicts > 0,
                        modifier = Modifier.heightIn(min = 50.dp),
                    ) { Text("Разобрать конфликты") }
                }
            }

            item("about") {
                SectionCard(title = "Как это работает") {
                    Text(
                        text = "• Телефон — основной источник правды: всё, что вы меняете, сначала сохраняется " +
                            "локально (Room) и работает без интернета.\n" +
                            "• Синхронизация идёт в фоне (WorkManager) и по кнопке: изменения отправляются в " +
                            "таблицу, а изменения из таблицы загружаются на телефон.\n" +
                            "• Строка в таблице определяется по ID, а не по номеру строки — строки можно " +
                            "перемещать и сортировать.\n" +
                            "• Если вы правите таблицу вручную, меняйте только «Код», «Название», «Место " +
                            "хранения», «Примечание», «Количество», «Единица», «Подробности». Не меняйте ID, " +
                            "ID коробки и не копируйте строки с одинаковым ID.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                    )
                }
            }

            item("build") {
                SectionCard(title = "О приложении") {
                    Text("Версия ${BuildConfig.VERSION_NAME} (versionCode ${BuildConfig.VERSION_CODE})")
                    Text(
                        text = "Пакет: ${BuildConfig.APPLICATION_ID}\nПодпись: " +
                            when (BuildConfig.SIGNING_MODE) {
                                "release" -> "постоянный тестовый ключ"
                                else -> "ключ не настроен (debug-сборка)"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                    )
                    Text(
                        text = "OAuth client ID настроен: " +
                            if (viewModel.isAuthConfigured) "да" else "нет",
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                    )
                    TextButton(onClick = onBack) { Text("Закрыть") }
                }
            }
        }
    }
}
