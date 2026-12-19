package com.deeman.boxes.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.deeman.boxes.data.BoxRepository
import com.deeman.boxes.di.AppContainer
import com.deeman.boxes.ui.FormField
import com.deeman.boxes.ui.appViewModel
import com.deeman.boxes.ui.theme.BoxesColors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class BoxFormState(
    val code: String = "",
    val name: String = "",
    val location: String = "",
    val note: String = "",
    val loaded: Boolean = false,
) {
    val isValid: Boolean get() = code.isNotBlank() || name.isNotBlank()
}

class BoxEditViewModel(
    private val repository: BoxRepository,
    private val boxId: String?,
) : ViewModel() {

    private val _form = MutableStateFlow(BoxFormState(loaded = boxId == null))
    val form: StateFlow<BoxFormState> = _form

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving

    init {
        if (boxId != null) {
            viewModelScope.launch {
                repository.getBox(boxId)?.let { box ->
                    _form.value = BoxFormState(
                        code = box.code,
                        name = box.name,
                        location = box.location,
                        note = box.note,
                        loaded = true,
                    )
                } ?: run { _form.value = _form.value.copy(loaded = true) }
            }
        }
    }

    fun update(transform: (BoxFormState) -> BoxFormState) {
        _form.value = transform(_form.value)
    }

    fun save(onSaved: () -> Unit) {
        val current = _form.value
        if (!current.isValid || _saving.value) return
        _saving.value = true
        viewModelScope.launch {
            if (boxId == null) {
                repository.createBox(current.code, current.name, current.location, current.note)
            } else {
                repository.updateBox(boxId, current.code, current.name, current.location, current.note)
            }
            _saving.value = false
            onSaved()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxEditScreen(
    container: AppContainer,
    boxId: String?,
    onBack: () -> Unit,
) {
    val viewModel: BoxEditViewModel = appViewModel(key = boxId ?: "new-box") {
        BoxEditViewModel(container.repository, boxId)
    }
    val form by viewModel.form.collectAsStateWithLifecycle()
    val saving by viewModel.saving.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = BoxesColors.Black,
        topBar = {
            TopAppBar(
                title = { Text(if (boxId == null) "Новая коробка" else "Изменить коробку") },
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
            FormField(
                value = form.code,
                onValueChange = { value -> viewModel.update { it.copy(code = value) } },
                label = "Код или номер",
                placeholder = "1, 2, Ремкоробка",
                supportingText = "Короткая подпись для быстрого поиска. Обязательно либо код, либо название.",
            )
            FormField(
                value = form.name,
                onValueChange = { value -> viewModel.update { it.copy(name = value) } },
                label = "Название",
                placeholder = "Инструменты, Ёлочные украшения",
            )
            FormField(
                value = form.location,
                onValueChange = { value -> viewModel.update { it.copy(location = value) } },
                label = "Место хранения",
                placeholder = "Гараж, полка 2 / кладовка",
            )
            FormField(
                value = form.note,
                onValueChange = { value -> viewModel.update { it.copy(note = value) } },
                label = "Примечание",
                singleLine = false,
                minLines = 3,
            )
            Text(
                text = "Коробка хранится в Google Таблице на вкладке «Коробки». Каждая коробка имеет " +
                    "постоянный ID, поэтому строки можно свободно перемещать.",
                style = MaterialTheme.typography.bodySmall,
                color = BoxesColors.TextSecondary,
            )
            Button(
                onClick = { viewModel.save(onBack) },
                enabled = form.isValid && !saving && form.loaded,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp),
            ) {
                Text(if (boxId == null) "Создать коробку" else "Сохранить")
            }
        }
    }
}
