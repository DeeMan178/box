package com.deeman.boxes.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.deeman.boxes.data.BoxRepository
import com.deeman.boxes.data.model.Box
import com.deeman.boxes.data.prefs.AppPreferences
import com.deeman.boxes.di.AppContainer
import com.deeman.boxes.sync.SyncCoordinator
import com.deeman.boxes.sync.SyncStatus
import com.deeman.boxes.sync.SyncStatusStore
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

class BoxListViewModel(
    repository: BoxRepository,
    private val syncCoordinator: SyncCoordinator,
    statusStore: SyncStatusStore,
    preferences: AppPreferences,
) : ViewModel() {

    val boxes: StateFlow<List<Box>> = repository.observeBoxes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val status: StateFlow<SyncStatus> = statusStore.status

    val spreadsheetTitle: StateFlow<String?> = preferences.spreadsheetTitle
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxListScreen(
    container: AppContainer,
    onOpenBox: (String) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenConflicts: () -> Unit,
    onCreateBox: () -> Unit,
) {
    val viewModel: BoxListViewModel = appViewModel {
        BoxListViewModel(container.repository, container.syncCoordinator, container.statusStore, container.preferences)
    }
    val boxes by viewModel.boxes.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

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
                title = { Text("Коробки") },
                actions = {
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Default.Search, contentDescription = "Поиск по вещам")
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Настройки")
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
                onClick = onCreateBox,
                containerColor = BoxesColors.Primary,
                contentColor = BoxesColors.OnPrimary,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Коробка") },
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
                onOpenSettings = onSettings,
                onOpenConflicts = onOpenConflicts,
            )
            if (boxes.isEmpty()) {
                EmptyState(
                    title = "Пока нет коробок",
                    subtitle = "Создайте первую коробку, укажите её код и место хранения — " +
                        "потом положите в неё вещи и находите их поиском.",
                    icon = Icons.AutoMirrored.Filled.List,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(items = boxes, key = { it.id }) { box ->
                        BoxCard(box = box, onClick = { onOpenBox(box.id) })
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxCard(box: Box, onClick: () -> Unit) {
    Surface(
        color = BoxesColors.Surface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(BoxesColors.PrimaryDim),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = box.badge.take(3),
                    style = MaterialTheme.typography.titleMedium,
                    color = BoxesColors.Primary,
                    maxLines = 1,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = box.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (box.location.isNotBlank()) {
                    Text(
                        text = "Место: ${box.location}",
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = itemsLabel(box.itemCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                    )
                    if (box.hasConflict) StatusPill("конфликт", BoxesColors.Warning)
                    if (box.dirty) StatusPill("не синхр.", BoxesColors.Secondary)
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = BoxesColors.TextSecondary,
            )
        }
    }
}
