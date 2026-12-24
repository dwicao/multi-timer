package com.dwicao.multitimer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.util.UUID

private val PresetsMinutes = listOf(1L, 5L, 10L, 15L, 25L, 45L, 60L)

private val PaletteArgb: List<Long> = listOf(
    0xFF6750A4L, 0xFF006A6AL, 0xFFB3261EL, 0xFF8F4C00L,
    0xFF0061A0L, 0xFF5D4037L, 0xFF455A64L, 0xFF7B1FA2L,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateTimerSheet(
    onDismissRequest: () -> Unit,
    onCreate: (TimerSpecData) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState()
    var name by remember { mutableStateOf("") }
    var hours by remember { mutableStateOf("0") }
    var minutes by remember { mutableStateOf("5") }
    var seconds by remember { mutableStateOf("0") }
    var repeatTotal by remember { mutableLongStateOf(1L) }
    var infinite by remember { mutableStateOf(false) }
    var colorArgb by remember { mutableLongStateOf(PaletteArgb.first()) }

    val totalMs = ((hours.toLongOrNull() ?: 0L) * 3600 +
        (minutes.toLongOrNull() ?: 0L) * 60 +
        (seconds.toLongOrNull() ?: 0L)) * 1000L
    val valid = totalMs in 1_000L..(99L * 3600 * 1000)

    ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("New multi timer", style = MaterialTheme.typography.headlineSmall)

            PresetsMinutes.chunked(4).forEach { rowPresets ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowPresets.forEach { preset ->
                        FilterChip(
                            selected = totalMs == preset * 60_000L,
                            onClick = {
                                val totalSec = preset * 60
                                hours = (totalSec / 3600).toString()
                                minutes = ((totalSec % 3600) / 60).toString()
                                seconds = "0"
                            },
                            label = { Text("${preset}m") },
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DurationField("Hours", hours, { hours = it }, Modifier.weight(1f))
                DurationField("Minutes", minutes, { minutes = it }, Modifier.weight(1f))
                DurationField("Seconds", seconds, { seconds = it }, Modifier.weight(1f))
            }
            if (!valid) {
                Text(
                    "Set a duration of at least 1 second (max 99 hours).",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Colour", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PaletteArgb.forEach { argb ->
                    val selected = argb == colorArgb
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(Color(argb.toInt()), CircleShape)
                            .border(
                                width = if (selected) 3.dp else 0.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                                shape = CircleShape,
                            )
                            .clickable { colorArgb = argb }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Repeat forever", style = MaterialTheme.typography.titleSmall)
                Switch(checked = infinite, onCheckedChange = { infinite = it })
            }
            if (!infinite) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Repeat count:", style = MaterialTheme.typography.bodyMedium)
                    listOf(1L, 2L, 3L, 5L, 10L).forEach { count ->
                        FilterChip(
                            selected = repeatTotal == count,
                            onClick = { repeatTotal = count },
                            label = { Text(count.toString()) },
                        )
                    }
                }
            }

            Button(
                onClick = {
                    onCreate(
                        TimerSpecData(
                            id = UUID.randomUUID().toString(),
                            name = name.trim().ifBlank { TimerFormat.durationLabel(totalMs) },
                            durationMs = totalMs,
                            colorArgb = colorArgb,
                            repeatTotal = if (infinite) 0L else repeatTotal,
                            soundUri = null,
                        )
                    )
                    onDismissRequest()
                },
                enabled = valid,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
            ) {
                Text("Start timer · ${TimerFormat.durationLabel(totalMs)}")
            }
        }
    }
}

@Composable
private fun DurationField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onValueChange(v.filter { it.isDigit() }.take(2)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
