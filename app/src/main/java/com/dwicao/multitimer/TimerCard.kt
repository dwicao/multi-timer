package com.dwicao.multitimer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Compact card for the 2-column grid (~170dp wide on phones).
 * Finished timers present as reusable templates: full duration up front
 * and a Run button that resets and starts them again.
 */
@Composable
fun TimerCard(
    timer: TimerUiState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onAddMinute: () -> Unit,
    onRun: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    val finished = timer.status == TimerStatus.FINISHED
    val accent = if (timer.colorArgb == 0L) {
        MaterialTheme.colorScheme.primary
    } else {
        Color(timer.colorArgb.toInt())
    }
    val cardColors = if (finished) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    } else {
        CardDefaults.cardColors()
    }
    Card(modifier = Modifier.fillMaxWidth(), colors = cardColors) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(accent, CircleShape)
                )
                Text(
                    text = timer.name.ifBlank { "Timer" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Delete timer",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Text(
                text = if (finished) {
                    TimerFormat.durationLabel(timer.durationMs)
                } else {
                    TimerFormat.remainingTicker(timer.remainingMs)
                },
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                color = if (finished) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            LinearProgressIndicator(
                progress = timer.progress.coerceIn(0f, 1f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                color = accent,
            )
            Text(
                text = buildString {
                    append(TimerFormat.durationLabel(timer.durationMs))
                    when (timer.status) {
                        TimerStatus.PAUSED -> append(" · Paused")
                        TimerStatus.FINISHED -> append(" · Finished")
                        TimerStatus.RUNNING -> {}
                    }
                    if (timer.repeatTotal == 0L && timer.repeatsDone > 0) {
                        append(" · cycle ${timer.repeatsDone + 1}")
                    } else if (timer.repeatTotal > 1) {
                        val current = minOf(timer.repeatsDone + 1, timer.repeatTotal)
                        append(" · cycle $current/${timer.repeatTotal}")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = when {
                    finished -> onRun
                    timer.status == TimerStatus.RUNNING -> onPause
                    else -> onResume
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
            ) {
                if (finished || timer.status == TimerStatus.PAUSED) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Text(if (finished) "Run" else "Resume", modifier = Modifier.padding(start = 4.dp))
                } else {
                    // No Pause glyph in material-icons-core; text-only button.
                    Text("Pause")
                }
            }
            if (!finished) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onReset, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = "Reset timer",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    TextButton(onClick = onAddMinute) { Text("+1 min") }
                }
            }
        }
    }
}
