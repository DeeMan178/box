package com.deeman.boxes.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.deeman.boxes.BoxesApplication
import com.deeman.boxes.core.Timestamps
import com.deeman.boxes.di.AppContainer
import com.deeman.boxes.sync.SyncPhase
import com.deeman.boxes.sync.SyncStatus
import com.deeman.boxes.ui.theme.BoxesColors
import com.deeman.boxes.sync.SyncOutcome

@Composable
inline fun <reified T : ViewModel> appViewModel(key: String? = null, crossinline create: () -> T): T {
    val factory = viewModelFactory { initializer<T> { create() } }
    return if (key == null) viewModel(factory = factory) else viewModel(key = key, factory = factory)
}

fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return if (this is Activity) this else null
}

@Composable
fun rememberContainer(): AppContainer {
    val context = LocalContext.current
    return remember(context) { (context.applicationContext as BoxesApplication).container }
}

@Composable
fun EmptyState(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = BoxesColors.TextSecondary, modifier = Modifier.size(48.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(
            subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = BoxesColors.TextSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun SectionCard(
    title: String? = null,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = BoxesColors.Surface,
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = BoxesColors.TextSecondary)
            }
            content()
        }
    }
}

@Composable
fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardType: KeyboardType = KeyboardType.Text,
    supportingText: String? = null,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        modifier = modifier.fillMaxWidth(),
        singleLine = singleLine,
        minLines = minLines,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        supportingText = supportingText?.let { { Text(it) } },
        shape = RoundedCornerShape(14.dp),
    )
}

@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.16f),
        shape = RoundedCornerShape(50),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    dismissLabel: String,
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (destructive) BoxesColors.Error else BoxesColors.Primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(dismissLabel) }
        },
        containerColor = BoxesColors.SurfaceHigh,
    )
}

@Composable
fun ProgressRow(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = BoxesColors.Primary,
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, color = BoxesColors.TextSecondary)
    }
}

/** Text + colour for the sync strip; derived from engine state and the number of pending edits. */
data class SyncChip(val text: String, val color: Color, val hint: String? = null)

fun syncChip(status: SyncStatus): SyncChip {
    val lastSync = Timestamps.formatForUi(status.lastSyncAt)
    return when {
        status.conflicts > 0 -> SyncChip(
            text = "Конфликтов: ${status.conflicts} — нужно решение",
            color = BoxesColors.Warning,
            hint = "Открыть",
        )
        status.phase == SyncPhase.SYNCING -> SyncChip("Синхронизация…", BoxesColors.Primary)
        status.phase == SyncPhase.NEED_SIGN_IN -> SyncChip(
            text = "Нужен доступ к Google Таблицам",
            color = BoxesColors.Warning,
            hint = "Настроить",
        )
        status.phase == SyncPhase.NOT_CONFIGURED -> SyncChip(
            text = "Таблица не выбрана",
            color = BoxesColors.Warning,
            hint = "Настроить",
        )
        status.phase == SyncPhase.STRUCTURE_MISSING -> SyncChip(
            text = status.message ?: "Таблица не подготовлена",
            color = BoxesColors.Warning,
            hint = "Настроить",
        )
        status.phase == SyncPhase.ERROR -> SyncChip(
            text = status.message ?: "Ошибка синхронизации",
            color = BoxesColors.Error,
            hint = "Повторить",
        )
        status.pending > 0 -> SyncChip(
            text = "Ожидает отправки: ${status.pending}",
            color = BoxesColors.Secondary,
            hint = "Отправить",
        )
        status.phase == SyncPhase.OK -> SyncChip("Синхронизировано · $lastSync", BoxesColors.Primary)
        else -> SyncChip("Локальные данные · синхронизация не запускалась", BoxesColors.TextSecondary)
    }
}

fun describeOutcome(outcome: SyncOutcome): String = when (outcome) {
    is SyncOutcome.Success -> buildString {
        append("Синхронизировано")
        if (outcome.fetched > 0) append(": получено ${outcome.fetched}")
        if (outcome.pushed > 0) append(", отправлено ${outcome.pushed}")
        if (outcome.deleted > 0) append(", удалено ${outcome.deleted}")
        if (outcome.conflicts > 0) append(". Конфликтов: ${outcome.conflicts}")
        if (outcome.ignoredRows > 0) append(". Пропущено строк: ${outcome.ignoredRows}")
    }
    SyncOutcome.NeedSignIn -> "Нужно войти в Google и разрешить доступ к таблице (Настройки)"
    SyncOutcome.NotConfigured -> "Сначала выберите Google Таблицу в настройках"
    is SyncOutcome.StructureMissing ->
        "В таблице нет вкладок: ${outcome.missing.joinToString(", ")}. Нажмите «Подготовить таблицу» в настройках."
    is SyncOutcome.Offline -> outcome.message
    is SyncOutcome.Failure -> outcome.message
}

@Composable
fun VSpace(height: Int) = Spacer(Modifier.height(height.dp))

@Composable
fun HSpace(width: Int) = Spacer(Modifier.width(width.dp))

@Composable
fun RowLabelValue(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = BoxesColors.TextSecondary)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Normal)
    }
}

@Composable
fun InfoLine(text: String, color: Color = BoxesColors.TextSecondary) {
    Box(modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp)) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = color)
    }
}

/** Russian pluralisation helper: 1 вещь, 2 вещи, 5 вещей. */
fun plural(count: Int, one: String, few: String, many: String): String {
    val mod10 = count % 10
    val mod100 = count % 100
    val word = when {
        mod10 == 1 && mod100 != 11 -> one
        mod10 in 2..4 && mod100 !in 12..14 -> few
        else -> many
    }
    return "$count $word"
}

fun itemsLabel(count: Int): String = plural(count, "вещь", "вещи", "вещей")

fun boxesLabel(count: Int): String = plural(count, "коробка", "коробки", "коробок")
