package com.deeman.boxes.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.deeman.boxes.core.Timestamps
import com.deeman.boxes.data.BoxRepository
import com.deeman.boxes.data.model.BoxDetails
import com.deeman.boxes.data.model.Item
import com.deeman.boxes.di.AppContainer
import com.deeman.boxes.sync.SyncCoordinator
import com.deeman.boxes.sync.SyncStatus
import com.deeman.boxes.sync.SyncStatusStore
import com.deeman.boxes.ui.ConfirmDialog
import com.deeman.boxes.ui.EmptyState
import com.deeman.boxes.ui.SyncStrip
import com.deeman.boxes.ui.StatusPill
import com.deeman.boxes.ui.appViewModel
import com.deeman.boxes.ui.describeOutcome
import com.deeman.boxes.ui.itemsLabel
import com.deeman.boxes.ui.theme.BoxesColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BoxDetailViewModel(
    private val repository: BoxRepository,
    private val syncCoordinator: SyncCoordinator,
    private val boxId: String,
    statusStore: SyncStatusStore,
) : ViewModel() {

    val details: StateFlow<BoxDetails?> = repository.observeBox(boxId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val syncStatus: StateFlow<SyncStatus> = statusStore.status

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun clearMessage() {
        _message.value = null
    }

    fun syncNow() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            val outcome = syncCoordinator.syncNow()
            _busy.value = false
            _message.value = describeOutcome(outcome)
        }
    }

    fun deleteBox(onResult: (Int) -> Unit) {
        viewModelScope.launch {
            val remaining = repository.deleteBox(boxId)
            onResult(remaining)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxDetailScreen(
    container: AppContainer,
    boxId: String,
    onBack: () -> Unit,
    onEditBox: () -> Unit,
    onAddItem: () -> Unit,
    onOpenItem: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenConflicts: () -> Unit,
) {
    val viewModel: BoxDetailViewModel = appViewModel(key = boxId) {
        BoxDetailViewModel(container.repository, container.syncCoordinator, boxId, container.statusStore)
    }
    val details by viewModel.details.collectAsStateWithLifecycle()
    val status by viewModel.syncStatus.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var menuExpanded by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<DeleteDialog?>(null) }

    LaunchedEffect(message) {
        val text = message
        if (text != null) {
            snackbarHostState.showSnackbar(text)
            viewModel.clearMessage()
        }
    }

    val box = details?.box

    Scaffold(
        containerColor = BoxesColors.Black,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = box?.title ?: "Коробка",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (box != null && box.code.isNotBlank()) {
                            Text(
                                text = "Код: ${box.code}",
                                style = MaterialTheme.typography.bodySmall,
                                color = BoxesColors.TextSecondary,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
                actions = {
                    IconButton(onClick = onEditBox) {
                        Icon(Icons.Default.Edit, contentDescription = "Изменить коробку")
                    }
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Ещё")
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("Удалить коробку") },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                val count = details?.items?.size ?: 0
                                dialog = if (count > 0) DeleteDialog.Blocked(count) else DeleteDialog.Confirm
                            },
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = BoxesColors.Black,
                    titleContentColor = BoxesColors.TextPrimary,
                ),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddItem,
                containerColor = BoxesColors.Primary,
                contentColor = BoxesColors.OnPrimary,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Вещь") },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            SyncStrip(
                status = status,
                busy = busy,
                onSync = { viewModel.syncNow() },
                onOpenSettings = onOpenSettings,
                onOpenConflicts = onOpenConflicts,
            )
            when {
                details == null -> EmptyState(
                    title = "Коробка не найдена",
                    subtitle = "Возможно, она была удалена на другом устройстве.",
                    icon = Icons.Default.Delete,
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item("header") {
                        BoxHeader(
                            title = box?.title.orEmpty(),
                            code = box?.code.orEmpty(),
                            location = box?.location.orEmpty(),
                            note = box?.note.orEmpty(),
                            itemCount = details?.items?.size ?: 0,
                            updatedAt = box?.updatedAt,
                            hasConflict = box?.hasConflict == true || details?.items?.any { it.hasConflict } == true,
                        )
                    }
                    if (details?.items.isNullOrEmpty()) {
                        item("empty") {
                            EmptyState(
                                title = "Коробка пуста",
                                subtitle = "Добавьте вещи кнопкой «Вещь» внизу экрана.",
                                icon = Icons.Default.Add,
                            )
                        }
                    } else {
                        items(items = details?.items.orEmpty(), key = { it.id }) { item ->
                            ItemRow(item = item, onClick = { onOpenItem(item.id) })
                        }
                    }
                }
            }
        }
    }

    when (val current = dialog) {
        null -> Unit
        DeleteDialog.Confirm -> ConfirmDialog(
            title = "Удалить коробку?",
            text = "Коробка «${box?.title.orEmpty()}» будет удалена, строка исчезнет из Google Таблицы " +
                "при следующей синхронизации. Вещей в коробке нет.",
            confirmLabel = "Удалить",
            dismissLabel = "Отмена",
            destructive = true,
            onConfirm = {
                dialog = null
                viewModel.deleteBox { remaining ->
                    if (remaining == 0) {
                        onBack()
                    } else {
                        scope.launch {
                            snackbarHostState.showSnackbar("В коробке ещё ${itemsLabel(remaining)} — удаление отменено")
                        }
                    }
                }
            },
            onDismiss = { dialog = null },
        )
        is DeleteDialog.Blocked -> ConfirmDialog(
            title = "Сначала освободите коробку",
            text = "В коробке «${box?.title.orEmpty()}» ${itemsLabel(current.count)}. " +
                "Вещи не удаляются автоматически: перенесите их в другую коробку или удалите по одной, " +
                "и только потом удалите саму коробку.",
            confirmLabel = "Понятно",
            dismissLabel = "Закрыть",
            onConfirm = { dialog = null },
            onDismiss = { dialog = null },
        )
    }
}

private sealed interface DeleteDialog {
    data object Confirm : DeleteDialog
    data class Blocked(val count: Int) : DeleteDialog
}

@Composable
private fun BoxHeader(
    title: String,
    code: String,
    location: String,
    note: String,
    itemCount: Int,
    updatedAt: Long?,
    hasConflict: Boolean,
) {
    Surface(
        color = BoxesColors.Surface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (location.isNotBlank()) {
                Text("Место хранения: $location", style = MaterialTheme.typography.bodyLarge)
            } else {
                Text(
                    "Место хранения не указано",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BoxesColors.TextSecondary,
                )
            }
            if (note.isNotBlank()) {
                Text(note, style = MaterialTheme.typography.bodyMedium, color = BoxesColors.TextSecondary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = itemsLabel(itemCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = BoxesColors.TextSecondary,
                )
                Text(
                    text = "· изменено ${Timestamps.formatForUi(updatedAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = BoxesColors.TextSecondary,
                )
            }
            if (code.isNotBlank()) {
                Text("Код: $code", style = MaterialTheme.typography.bodySmall, color = BoxesColors.TextSecondary)
            }
            if (hasConflict) {
                StatusPill("есть конфликт синхронизации", BoxesColors.Warning)
            }
        }
    }
}

@Composable
private fun ItemRow(item: Item, onClick: () -> Unit) {
    Surface(
        color = BoxesColors.Surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (item.quantityLabel.isNotBlank()) {
                    StatusPill(item.quantityLabel, BoxesColors.Secondary)
                }
            }
            val preview = listOf(item.details, item.note).filter { it.isNotBlank() }.joinToString(" · ")
            if (preview.isNotBlank()) {
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = BoxesColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.hasConflict) StatusPill("конфликт", BoxesColors.Warning)
        }
    }
}
