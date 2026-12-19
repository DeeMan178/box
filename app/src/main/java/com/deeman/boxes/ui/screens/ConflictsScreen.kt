package com.deeman.boxes.ui.screens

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
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.deeman.boxes.core.Timestamps
import com.deeman.boxes.data.BoxRepository
import com.deeman.boxes.data.model.ConflictInfo
import com.deeman.boxes.di.AppContainer
import com.deeman.boxes.ui.EmptyState
import com.deeman.boxes.ui.appViewModel
import com.deeman.boxes.ui.theme.BoxesColors
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ConflictsViewModel(private val repository: BoxRepository) : ViewModel() {

    val conflicts: StateFlow<List<ConflictInfo>> = repository.observeConflicts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun resolve(key: String, keepLocal: Boolean) {
        viewModelScope.launch { repository.resolveConflict(key, keepLocal) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConflictsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val viewModel: ConflictsViewModel = appViewModel { ConflictsViewModel(container.repository) }
    val conflicts by viewModel.conflicts.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = BoxesColors.Black,
        topBar = {
            TopAppBar(
                title = { Text("Конфликты") },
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
    ) { innerPadding ->
        if (conflicts.isEmpty()) {
            EmptyState(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
                title = "Конфликтов нет",
                subtitle = "Запись считается конфликтной, если её одновременно изменили на телефоне и в " +
                    "Google Таблице. Приложение ничего не перезаписывает само.",
                icon = Icons.Default.Warning,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(items = conflicts, key = { it.key }) { conflict ->
                    ConflictCard(
                        conflict = conflict,
                        onKeepLocal = { viewModel.resolve(conflict.key, keepLocal = true) },
                        onTakeRemote = { viewModel.resolve(conflict.key, keepLocal = false) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ConflictCard(conflict: ConflictInfo, onKeepLocal: () -> Unit, onTakeRemote: () -> Unit) {
    Surface(
        color = BoxesColors.Surface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (conflict.isBox) "Коробка: ${conflict.title}" else "Вещь: ${conflict.title}",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Телефон: ${Timestamps.formatForUi(conflict.localUpdatedAt)} · " +
                    "таблица: ${Timestamps.formatForUi(conflict.remoteUpdatedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = BoxesColors.TextSecondary,
            )
            ValueBlock(title = "На телефоне", values = conflict.visible(conflict.local), color = BoxesColors.Primary)
            ValueBlock(title = "В таблице", values = conflict.visible(conflict.remote), color = BoxesColors.Secondary)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onKeepLocal,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp),
                ) { Text("Оставить моё") }
                OutlinedButton(
                    onClick = onTakeRemote,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp),
                ) { Text("Взять из таблицы") }
            }
        }
    }
}

@Composable
private fun ValueBlock(title: String, values: List<Pair<String, String>>, color: androidx.compose.ui.graphics.Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = color)
        values.forEach { (label, value) ->
            Text(
                text = "$label: ${value.ifBlank { "—" }}",
                style = MaterialTheme.typography.bodySmall,
                color = BoxesColors.TextSecondary,
            )
        }
    }
}
