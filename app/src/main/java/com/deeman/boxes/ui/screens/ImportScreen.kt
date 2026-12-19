package com.deeman.boxes.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.deeman.boxes.core.Timestamps
import com.deeman.boxes.data.BoxRepository
import com.deeman.boxes.data.model.ImportRun
import com.deeman.boxes.data.prefs.AppPreferences
import com.deeman.boxes.di.AppContainer
import com.deeman.boxes.importer.ImportPreview
import com.deeman.boxes.importer.ImportSummary
import com.deeman.boxes.importer.LegacyImporter
import com.deeman.boxes.remote.SheetsApiException
import com.deeman.boxes.remote.SheetsNetworkException
import com.deeman.boxes.sync.SyncCoordinator
import com.deeman.boxes.ui.ConfirmDialog
import com.deeman.boxes.ui.ProgressRow
import com.deeman.boxes.ui.SectionCard
import com.deeman.boxes.ui.appViewModel
import com.deeman.boxes.ui.theme.BoxesColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface PreviewState {
    data object Idle : PreviewState
    data object Loading : PreviewState
    data class Loaded(val preview: ImportPreview) : PreviewState
    data class Error(val message: String) : PreviewState
}

class ImportViewModel(
    private val preferences: AppPreferences,
    private val importer: LegacyImporter,
    private val repository: BoxRepository,
    private val syncCoordinator: SyncCoordinator,
) : ViewModel() {

    private val _preview = MutableStateFlow<PreviewState>(PreviewState.Idle)
    val preview: StateFlow<PreviewState> = _preview.asStateFlow()

    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected: StateFlow<Set<String>> = _selected.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _summary = MutableStateFlow<ImportSummary?>(null)
    val summary: StateFlow<ImportSummary?> = _summary.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    val runs: StateFlow<List<ImportRun>> = repository.observeImportRuns()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun clearMessage() {
        _message.value = null
    }

    fun loadPreview() {
        viewModelScope.launch {
            val spreadsheetId = preferences.currentSpreadsheetId()
            if (spreadsheetId.isNullOrBlank()) {
                _message.value = "Сначала подключите Google Таблицу в настройках"
                return@launch
            }
            _preview.value = PreviewState.Loading
            try {
                val preview = importer.preview(spreadsheetId)
                _preview.value = PreviewState.Loaded(preview)
                _selected.value = preview.tabs.filter { it.newRows > 0 }.map { it.tab }.toSet()
            } catch (error: SheetsApiException) {
                _preview.value = PreviewState.Error("Ошибка Google: ${error.message}")
            } catch (error: SheetsNetworkException) {
                _preview.value = PreviewState.Error(error.message ?: "Нет связи")
            } catch (error: Exception) {
                _preview.value = PreviewState.Error(error.message ?: "Не удалось прочитать вкладки")
            }
        }
    }

    fun toggle(tab: String) {
        val current = _selected.value
        _selected.value = if (tab in current) current - tab else current + tab
    }

    fun runImport() {
        if (_running.value) return
        viewModelScope.launch {
            val spreadsheetId = preferences.currentSpreadsheetId()
            if (spreadsheetId.isNullOrBlank()) {
                _message.value = "Сначала подключите Google Таблицу"
                return@launch
            }
            val tabs = _selected.value.toList()
            if (tabs.isEmpty()) {
                _message.value = "Выберите хотя бы одну вкладку"
                return@launch
            }
            _running.value = true
            try {
                val result = importer.run(spreadsheetId, tabs)
                _summary.value = result
                _message.value = "Импорт завершён: коробок ${result.boxesCreated}, вещей ${result.itemsCreated}"
                syncCoordinator.requestBackgroundSync(1)
                loadPreview()
            } catch (error: Exception) {
                _message.value = error.message ?: "Не удалось выполнить импорт"
            } finally {
                _running.value = false
            }
        }
    }

    fun undo(runId: String) {
        viewModelScope.launch {
            val removed = repository.undoImport(runId)
            _message.value = "Импорт отменён, помечено к удалению: $removed"
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val viewModel: ImportViewModel = appViewModel {
        ImportViewModel(container.preferences, container.importer, container.repository, container.syncCoordinator)
    }
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val running by viewModel.running.collectAsStateWithLifecycle()
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val runs by viewModel.runs.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var undoRunId by remember { mutableStateOf<String?>(null) }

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
                title = { Text("Импорт старых вкладок") },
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
            item("intro") {
                SectionCard(title = "Как это работает") {
                    Text(
                        text = "Каждая вкладка старой таблицы — например «Коробка 1» или «Ремкоробка» — " +
                            "становится коробкой, а её строки — вещами. Исходные вкладки только читаются: " +
                            "приложение ничего в них не меняет и не удаляет. Импорт запускается вручную и " +
                            "можно повторять — одинаковые строки не дублируются.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                    )
                    Button(
                        onClick = { viewModel.loadPreview() },
                        enabled = !running && preview !is PreviewState.Loading,
                        modifier = Modifier.heightIn(min = 50.dp),
                    ) { Text("Показать вкладки") }
                    if (preview is PreviewState.Loading) ProgressRow("Читаем вкладки…")
                }
            }

            when (val state = preview) {
                is PreviewState.Error -> item("error") {
                    SectionCard(title = "Не удалось прочитать таблицу") {
                        Text(state.message, color = BoxesColors.Error, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                is PreviewState.Loaded -> {
                    if (state.preview.tabs.isEmpty()) {
                        item("empty") {
                            SectionCard(title = "Нет вкладок для импорта") {
                                Text(
                                    "В таблице нет вкладок с данными, кроме служебных «Коробки», «Вещи» и «Настройки».",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BoxesColors.TextSecondary,
                                )
                            }
                        }
                    }
                    items(items = state.preview.tabs, key = { it.tab }) { tab ->
                        Surface(
                            color = BoxesColors.Surface,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .clickable { viewModel.toggle(tab.tab) }
                                    .padding(start = 8.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = tab.tab in selected,
                                    onCheckedChange = { viewModel.toggle(tab.tab) },
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(tab.tab, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "строк: ${tab.detectedRows}, новых: ${tab.newRows}, уже импортировано: ${tab.alreadyImported}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = BoxesColors.TextSecondary,
                                    )
                                    if (tab.samples.isNotEmpty()) {
                                        Text(
                                            tab.samples.joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BoxesColors.TextSecondary,
                                            maxLines = 2,
                                        )
                                    }
                                    if (!tab.headerDetected) {
                                        Text(
                                            "заголовки не распознаны — первая ячейка строки станет названием",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = BoxesColors.Warning,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (state.preview.emptyTabs.isNotEmpty()) {
                        item("emptytabs") {
                            Text(
                                "Пропущены без данных: ${state.preview.emptyTabs.joinToString(", ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = BoxesColors.TextSecondary,
                            )
                        }
                    }
                    item("run") {
                        Button(
                            onClick = { viewModel.runImport() },
                            enabled = !running && selected.isNotEmpty(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                        ) { Text("Импортировать выбранные (${selected.size})") }
                        if (running) ProgressRow("Импортируем…")
                    }
                }
                else -> Unit
            }

            summary?.let { result ->
                item("summary") {
                    SectionCard(title = "Импорт завершён") {
                        Text("Создано коробок: ${result.boxesCreated}, вещей: ${result.itemsCreated}, пропущено: ${result.skipped}")
                        Text(
                            result.perTab.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                            color = BoxesColors.TextSecondary,
                        )
                        Text(
                            "Данные сохранены локально. Отправка в Google Таблицу произойдёт при синхронизации.",
                            style = MaterialTheme.typography.bodySmall,
                            color = BoxesColors.TextSecondary,
                        )
                    }
                }
            }

            if (runs.isNotEmpty()) {
                item("history-title") {
                    Text("История импортов", style = MaterialTheme.typography.titleMedium)
                }
                items(items = runs, key = { it.id }) { run ->
                    Surface(
                        color = BoxesColors.Surface,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(Timestamps.formatForUi(run.createdAt), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "коробок: ${run.boxCount}, вещей: ${run.itemCount}, пропущено: ${run.skippedCount}",
                                style = MaterialTheme.typography.bodySmall,
                                color = BoxesColors.TextSecondary,
                            )
                            TextButton(onClick = { undoRunId = run.id }) {
                                Text("Отменить импорт", color = BoxesColors.Error)
                            }
                        }
                    }
                }
            }
        }
    }

    val pendingUndo = undoRunId
    if (pendingUndo != null) {
        ConfirmDialog(
            title = "Отменить импорт?",
            text = "Вещи, созданные этим импортом, будут помечены как удалённые и исчезнут из коробок " +
                "после синхронизации. Изменённые позже вещи тоже будут удалены — проверьте список.",
            confirmLabel = "Отменить импорт",
            dismissLabel = "Закрыть",
            destructive = true,
            onConfirm = {
                undoRunId = null
                viewModel.undo(pendingUndo)
            },
            onDismiss = { undoRunId = null },
        )
    }
}
