package com.deeman.boxes.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.deeman.boxes.data.BoxRepository
import com.deeman.boxes.data.model.BoxOption
import com.deeman.boxes.data.model.SearchHit
import com.deeman.boxes.di.AppContainer
import com.deeman.boxes.ui.EmptyState
import com.deeman.boxes.ui.StatusPill
import com.deeman.boxes.ui.appViewModel
import com.deeman.boxes.ui.theme.BoxesColors
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModel(repository: BoxRepository) : ViewModel() {

    private val queryState = MutableStateFlow("")
    private val boxFilterState = MutableStateFlow<String?>(null)

    val query: StateFlow<String> = queryState.asStateFlow()
    val boxFilter: StateFlow<String?> = boxFilterState.asStateFlow()

    val boxes: StateFlow<List<BoxOption>> = repository.observeBoxOptions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val results: StateFlow<List<SearchHit>> = combine(queryState, boxFilterState) { query, boxId ->
        query to boxId
    }.flatMapLatest { (query, boxId) ->
        repository.search(query, boxId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onQueryChange(value: String) {
        queryState.value = value
    }

    fun onBoxFilterChange(boxId: String?) {
        boxFilterState.value = boxId
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val viewModel: SearchViewModel = appViewModel { SearchViewModel(container.repository) }
    val query by viewModel.query.collectAsStateWithLifecycle()
    val boxFilter by viewModel.boxFilter.collectAsStateWithLifecycle()
    val boxes by viewModel.boxes.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Scaffold(
        containerColor = BoxesColors.Black,
        topBar = {
            TopAppBar(
                title = { Text("Поиск по всем коробкам") },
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
                .fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = viewModel::onQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    placeholder = { Text("Например: скотч") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onQueryChange("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Очистить")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                BoxFilter(
                    boxes = boxes,
                    selectedId = boxFilter,
                    onChange = viewModel::onBoxFilterChange,
                )
                Text(
                    text = if (query.isBlank()) "Всего вещей: ${results.size}" else "Найдено: ${results.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = BoxesColors.TextSecondary,
                )
            }

            when {
                results.isEmpty() && query.isBlank() -> EmptyState(
                    title = "Что ищем?",
                    subtitle = "Введите название вещи — например «скотч» или «удлинитель». " +
                        "Поиск работает по всем коробкам и не учитывает регистр.",
                    icon = Icons.Default.Search,
                )
                results.isEmpty() -> EmptyState(
                    title = "Ничего не найдено",
                    subtitle = "Попробуйте другое слово, часть слова или снимите фильтр по коробке.",
                    icon = Icons.Default.Search,
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(items = results, key = { it.itemId }) { hit ->
                        SearchResultRow(hit = hit, onClick = { onOpenItem(hit.itemId) })
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxFilter(boxes: List<BoxOption>, selectedId: String?, onChange: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selected = boxes.firstOrNull { it.id == selectedId }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(
                text = selected?.let { "Коробка: ${it.label}" } ?: "Все коробки",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Все коробки") },
                onClick = {
                    onChange(null)
                    expanded = false
                },
            )
            boxes.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        onChange(option.id)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchResultRow(hit: SearchHit, onClick: () -> Unit) {
    Surface(
        color = BoxesColors.Surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Place,
                contentDescription = null,
                tint = BoxesColors.Primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(hit.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = hit.boxLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = BoxesColors.Primary,
                )
                if (hit.boxLocation.isNotBlank()) {
                    Text(
                        text = hit.boxLocation,
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                    )
                }
                val preview = listOf(hit.note, hit.details).filter { it.isNotBlank() }.joinToString(" · ")
                if (preview.isNotBlank()) {
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = BoxesColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (hit.quantityLabel.isNotBlank()) {
                StatusPill(hit.quantityLabel, BoxesColors.Secondary)
            }
        }
    }
}
