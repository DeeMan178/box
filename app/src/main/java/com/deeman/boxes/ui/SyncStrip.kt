package com.deeman.boxes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.deeman.boxes.sync.SyncPhase
import com.deeman.boxes.sync.SyncStatus
import com.deeman.boxes.ui.theme.BoxesColors

/**
 * Always-visible sync state: "синхронизировано", "ожидает отправки", "ошибка", "нужен вход".
 * Tapping the action runs a manual sync or opens the settings/conflicts screen.
 */
@Composable
fun SyncStrip(
    status: SyncStatus,
    busy: Boolean,
    onSync: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenConflicts: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val chip = syncChip(status)
    Surface(color = BoxesColors.Surface, modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(chip.color),
            )
            Text(
                text = chip.text,
                style = MaterialTheme.typography.bodySmall,
                color = BoxesColors.TextSecondary,
                modifier = Modifier.weight(1f),
            )
            if (chip.hint != null) {
                TextButton(
                    onClick = {
                        when {
                            status.conflicts > 0 -> onOpenConflicts()
                            status.phase == SyncPhase.NEED_SIGN_IN ||
                                status.phase == SyncPhase.NOT_CONFIGURED ||
                                status.phase == SyncPhase.STRUCTURE_MISSING -> onOpenSettings()
                            else -> onSync()
                        }
                    },
                ) {
                    Text(chip.hint, style = MaterialTheme.typography.labelLarge)
                }
            }
            IconButton(onClick = onSync, enabled = !busy) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = BoxesColors.Primary,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Синхронизировать",
                        tint = BoxesColors.TextSecondary,
                    )
                }
            }
        }
    }
}
