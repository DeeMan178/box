package com.deeman.boxes.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.deeman.boxes.data.BoxRepository
import com.deeman.boxes.data.model.BoxOption
import com.deeman.boxes.di.AppContainer
import com.deeman.boxes.ui.ConfirmDialog
import com.deeman.boxes.ui.FormField
import com.deeman.boxes.ui.StatusPill
import com.deeman.boxes.ui.appViewModel
import com.deeman.boxes.ui.theme.BoxesColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ItemFormState(
    val boxId: String = "",
    val name: String = "",
    val quantity: String = "",
    val unit: String = "",
    val details: String = "",
    val note: String = "",
    val loaded: Boolean = false,
    val hasConflict: Boolean = false,
    val isExisting: Boolean = false,
) {
    val isValid: Boolean get() = name.isNotBlank() && boxId.isNotBlank()
}

class ItemEditViewModel(
    private val repository: BoxRepository,
    private val itemId: String?,
    preselectedBoxId: String?,
) : ViewModel() {

    val boxes: StateFlow<List<BoxOption>> = repository.observeBoxOptions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _form = MutableStateFlow(
        ItemFormState(
            boxId = preselectedBoxId.orEmpty(),
            loaded = itemId == null,
            isExisting = itemId != null,
        ),
    )
    val form: StateFlow<ItemFormState> = _form

    private val _deleted = MutableStateFlow(false)
    val deleted: StateFlow<Boolean> = _deleted

    init {
        if (itemId != null) {
            viewModelScope.launch {
                repository.getItem(itemId)?.let { item ->
                    _form.value = ItemFormState(
                        boxId = item.boxId,
                        name = item.name,
                        quantity = item.quantity,
                        unit = item.unit,
                        details = item.details,
                        note = item.note,
                        loaded = true,
                        hasConflict = item.hasConflict,
                        isExisting = true,
                    )
                } ?: run { _form.value = _form.value.copy(loaded = true) }
            }
        } else {
            viewModelScope.launch {
                boxes.collect { options ->
                    if (_form.value.boxId.isBlank() && options.isNotEmpty()) {
                        _form.value = _form.value.copy(boxId = options.first().id)
                    }
                }
            }
        }
    }

    fun update(transform: (ItemFormState) -> ItemFormState) {
        _form.value = transform(_form.value)
    }

    fun save(onSaved: () -> Unit) {
        val current = _form.value
        if (!current.isValid) return
        viewModelScope.launch {
            if (itemId == null) {
                repository.createItem(
                    boxId = current.boxId,
                    name = current.name,
                    quantity = current.quantity,
                    unit = current.unit,
                    details = current.details,
                    note = current.note,
                )
            } else {
                repository.updateItem(
                    id = itemId,
                    boxId = current.boxId,
                    name = current.name,
                    quantity = current.quantity,
                    unit = current.unit,
                    details = current.details,
                    note = current.note,
                )
            }
            onSaved()
        }
    }

    fun delete(onDeleted: () -> Unit) {
        val id = itemId ?: return
        viewModelScope.launch {
            repository.deleteItem(id)
            _deleted.value = true
            onDeleted()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemEditScreen(
    container: AppContainer,
    itemId: String?,
    preselectedBoxId: String?,
    onBack: () -> Unit,
    onOpenBox: (String) -> Unit,
) {
    val viewModel: ItemEditViewModel = appViewModel(key = itemId ?: "new-item-$preselectedBoxId") {
        ItemEditViewModel(container.repository, itemId, preselectedBoxId)
    }
    val form by viewModel.form.collectAsStateWithLifecycle()
    val boxes by viewModel.boxes.collectAsStateWithLifecycle()
    var showDeleteDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = BoxesColors.Black,
        topBar = {
            TopAppBar(
                title = { Text(if (itemId == null) "Новая вещь" else "Вещь") },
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
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (form.hasConflict) {
                StatusPill("Есть конфликт: проверьте «Настройки → Конфликты»", BoxesColors.Warning)
            }
            FormField(
                value = form.name,
                onValueChange = { value -> viewModel.update { it.copy(name = value) } },
                label = "Название вещи",
                placeholder = "Скотч, удлинитель, гирлянда",
                supportingText = "Поиск идёт по названию, примечанию, подробностям и количествам.",
            )
            BoxPicker(
                options = boxes,
                selectedId = form.boxId,
                onSelect = { id -> viewModel.update { it.copy(boxId = id) } },
            )
            if (boxes.isEmpty()) {
                Text(
                    "Сначала создайте коробку — вещь всегда лежит в какой-то коробке.",
                    style = MaterialTheme.typography.bodySmall,
                    color = BoxesColors.Warning,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FormField(
                    value = form.quantity,
                    onValueChange = { value -> viewModel.update { it.copy(quantity = value) } },
                    label = "Количество",
                    keyboardType = KeyboardType.Text,
                    modifier = Modifier.weight(1f),
                )
                FormField(
                    value = form.unit,
                    onValueChange = { value -> viewModel.update { it.copy(unit = value) } },
                    label = "Единица",
                    placeholder = "шт, м, упак",
                    modifier = Modifier.weight(1f),
                )
            }
            FormField(
                value = form.details,
                onValueChange = { value -> viewModel.update { it.copy(details = value) } },
                label = "Подробности",
                singleLine = false,
                minLines = 3,
                placeholder = "Прозрачный, 48 мм, новый",
            )
            FormField(
                value = form.note,
                onValueChange = { value -> viewModel.update { it.copy(note = value) } },
                label = "Примечание",
                singleLine = false,
                minLines = 2,
            )
            Button(
                onClick = { viewModel.save(onBack) },
                enabled = form.isValid && form.loaded,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp),
            ) {
                Text(if (itemId == null) "Добавить вещь" else "Сохранить")
            }
            if (itemId != null) {
                TextButton(
                    onClick = { onOpenBox(form.boxId) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = form.boxId.isNotBlank(),
                ) {
                    Text("Открыть коробку")
                }
                TextButton(
                    onClick = { showDeleteDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Удалить вещь", color = BoxesColors.Error)
                }
            }
        }
    }

    if (showDeleteDialog) {
        ConfirmDialog(
            title = "Удалить вещь?",
            text = "«${form.name.ifBlank { "Без названия" }}» будет удалена из коробки и из Google Таблицы.",
            confirmLabel = "Удалить",
            dismissLabel = "Отмена",
            destructive = true,
            onConfirm = {
                showDeleteDialog = false
                viewModel.delete(onBack)
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}

@Composable
private fun BoxPicker(options: List<BoxOption>, selectedId: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selected = options.firstOrNull { it.id == selectedId }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Коробка", style = MaterialTheme.typography.labelMedium, color = BoxesColors.TextSecondary)
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                Text(
                    text = selected?.label ?: "Выберите коробку",
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(option.label)
                                Text(
                                    text = "  (${option.itemCount})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BoxesColors.TextSecondary,
                                )
                            }
                        },
                        onClick = {
                            onSelect(option.id)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}
