package com.dwicao.multitimer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TimerCard(
    timer: TimerUiState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onAddMinute: () -> Unit,
    onRestart: () -> Unit,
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
        Row(modifier = Modifier.padding(16.dp)) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(72.dp)
                    .background(accent, MaterialTheme.shapes.extraSmall)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = timer.name.ifBlank { "Timer" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete timer")
                    }
                }
                Text(
                    text = if (finished) "Finished" else TimerFormat.remainingTicker(timer.remainingMs),
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (finished) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                )
                LinearProgressIndicator(
                    progress = timer.progress.coerceIn(0f, 1f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    color = accent,
                )
                Text(
                    text = buildString {
                        append(TimerFormat.durationLabel(timer.durationMs))
                        when (timer.status) {
                            TimerStatus.PAUSED -> append(" · Paused")
                            TimerStatus.FINISHED -> append(" · Done")
                            TimerStatus.RUNNING -> {}
                        }
                        if (timer.repeatTotal == 0L && timer.repeatsDone > 0) {
                            append(" · cycle ${timer.repeatsDone + 1}")
                        } else if (timer.repeatTotal > 1) {
                            val current = minOf(timer.repeatsDone + 1, timer.repeatTotal)
                            append(" · cycle $current/${timer.repeatTotal}")
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (finished) {
                        Button(onClick = onRestart) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Text("Restart", modifier = Modifier.padding(start = 4.dp))
                        }
                    } else if (timer.status == TimerStatus.RUNNING) {
                        // No Pause glyph in material-icons-core; text-only button.
                        Button(onClick = onPause) {
                            Text("Pause")
                        }
                    } else {
                        Button(onClick = onResume) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Text("Resume", modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                    if (!finished) {
                        OutlinedButton(onClick = onReset) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Text("Reset", modifier = Modifier.padding(start = 4.dp))
                        }
                        OutlinedButton(onClick = onAddMinute) { Text("+1 min") }
                    }
                }
            }
        }
    }
}
