package com.dwicao.multitimer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.dwicao.multitimer.updater.UpdateInstaller
import com.dwicao.multitimer.updater.UpdateManager
import com.dwicao.multitimer.updater.UpdateUiState
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = appRepository()
        val updateManager = appUpdateManager()
        setContent {
            MultiTimerTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    TimerAppScreen(repository, updateManager)
                }
            }
        }
    }
}

@Composable
private fun MultiTimerTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (dark) darkColorScheme() else lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimerAppScreen(repository: TimerRepository, updateManager: UpdateManager) {
    val context = LocalContext.current
    val timers by repository.timers.collectAsState()
    val updateState by updateManager.state.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var exactGranted by remember { mutableStateOf(AlarmScheduler.canScheduleExact(context)) }

    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        TimerController.syncService(context, repository.currentTimers())
        updateManager.maybeAutoCheck()
        while (true) {
            val events = repository.tick()
            events.forEach { AlertNotifier.fire(context, it) }
            val granted = AlarmScheduler.canScheduleExact(context)
            if (granted != exactGranted) exactGranted = granted
            delay(250)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Multi Timer") },
                actions = {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Check for updates") },
                                onClick = {
                                    menuExpanded = false
                                    updateManager.checkNow(manual = true)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("About") },
                                onClick = {
                                    menuExpanded = false
                                    showAbout = true
                                },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }) {
                Icon(Icons.Filled.Add, contentDescription = "New timer")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (updateState is UpdateUiState.Checking) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (!exactGranted) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Exact alarms are off",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        )
                        Text(
                            "Without this permission, timers can be delayed by " +
                                "battery saving. Grant it so finish alerts fire on time.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    Uri.parse("package:${context.packageName}"),
                                )
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier.padding(top = 8.dp),
                        ) { Text("Grant exact-alarm permission") }
                    }
                }
            }
            if (timers.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "No timers yet.\nTap + to start your first one.",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            } else {
                val sections = TimerGrouping.group(timers)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (sections.active.isNotEmpty()) {
                        item(span = { GridItemSpan(2) }, key = "header-active") {
                            Text(
                                "Active",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        items(sections.active, key = { it.id }) { timer ->
                            TimerCard(
                                timer = timer,
                                onPause = { repository.pause(timer.id) },
                                onResume = { repository.resume(timer.id) },
                                onAddMinute = { repository.addTime(timer.id, 60_000L) },
                                onRun = { repository.reset(timer.id) },
                                onReset = { repository.reset(timer.id) },
                                onDismiss = { repository.dismiss(timer.id) },
                            )
                        }
                    }
                    if (sections.finished.isNotEmpty()) {
                        item(span = { GridItemSpan(2) }, key = "header-finished") {
                            Text(
                                "Finished",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        items(sections.finished, key = { it.id }) { timer ->
                            TimerCard(
                                timer = timer,
                                onPause = { repository.pause(timer.id) },
                                onResume = { repository.resume(timer.id) },
                                onAddMinute = { repository.addTime(timer.id, 60_000L) },
                                onRun = { repository.reset(timer.id) },
                                onReset = { repository.reset(timer.id) },
                                onDismiss = { repository.dismiss(timer.id) },
                            )
                        }
                    }
                }
            }
        }
    }

    UpdateDialogs(
        updateManager = updateManager,
        state = updateState,
        showAbout = showAbout,
        onDismissAbout = { showAbout = false },
    )

    if (showCreate) {
        CreateTimerSheet(
            onDismissRequest = { showCreate = false },
            onCreate = { spec -> repository.create(spec) },
        )
    }
}

private fun formatSizeMb(bytes: Long): String =
    if (bytes <= 0) "Unknown size" else "%.1f MB".format(bytes / 1024.0 / 1024.0)

/** All updater dialogs, driven purely by [UpdateUiState]. */
@Composable
private fun UpdateDialogs(
    updateManager: UpdateManager,
    state: UpdateUiState,
    showAbout: Boolean,
    onDismissAbout: () -> Unit,
) {
    val context = LocalContext.current

    if (showAbout) {
        AlertDialog(
            onDismissRequest = onDismissAbout,
            title = { Text("Multi Timer") },
            text = { Text("Version ${updateManager.currentVersion()}") },
            confirmButton = {
                TextButton(onClick = onDismissAbout) { Text("OK") }
            },
        )
    }

    when (val s = state) {
        is UpdateUiState.Available -> AlertDialog(
            onDismissRequest = { updateManager.dismiss() },
            title = { Text("Update available — v${s.release.versionName}") },
            text = {
                Text(
                    buildString {
                        append(formatSizeMb(s.release.apkSizeBytes))
                        if (s.release.notes.isNotBlank()) {
                            append("\n\n")
                            append(s.release.notes.take(1500))
                        }
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = { updateManager.download(s.release) }) {
                    Text("Download")
                }
            },
            dismissButton = {
                TextButton(onClick = { updateManager.dismiss() }) { Text("Later") }
            },
        )

        is UpdateUiState.UpToDate -> AlertDialog(
            onDismissRequest = { updateManager.dismiss() },
            title = { Text("You're up to date") },
            text = { Text("Version ${s.currentVersion} is the latest.") },
            confirmButton = {
                TextButton(onClick = { updateManager.dismiss() }) { Text("OK") }
            },
        )

        is UpdateUiState.Error -> AlertDialog(
            onDismissRequest = { updateManager.dismiss() },
            title = { Text("Update problem") },
            text = { Text(s.message) },
            confirmButton = {
                TextButton(onClick = { updateManager.dismiss() }) { Text("OK") }
            },
        )

        is UpdateUiState.ReadyToInstall -> AlertDialog(
            onDismissRequest = { updateManager.dismiss() },
            title = { Text("Update downloaded") },
            text = {
                Text(
                    "Version ${s.release.versionName} (${formatSizeMb(s.file.length())}) " +
                        "passed checksum verification. The system installer will ask " +
                        "for confirmation before installing."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (UpdateInstaller.canInstall(context)) {
                            UpdateInstaller.openInstaller(context, s.file)
                            updateManager.dismiss()
                        } else {
                            UpdateInstaller.openInstallPermissionSettings(context)
                        }
                    }
                ) { Text("Install") }
            },
            dismissButton = {
                TextButton(onClick = { updateManager.dismiss() }) { Text("Later") }
            },
        )

        is UpdateUiState.Downloading -> Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            Card {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        "Downloading update… ${s.percent}%",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    LinearProgressIndicator(
                        progress = s.percent / 100f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                    )
                    Text(
                        "${formatSizeMb(s.downloadedBytes)} of ${formatSizeMb(s.totalBytes)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { updateManager.cancelDownload() }) {
                        Text("Cancel")
                    }
                }
            }
        }

        UpdateUiState.Verifying -> Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            Card {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator()
                    Text(
                        "Verifying download…",
                        modifier = Modifier.padding(start = 16.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }

        else -> Unit
    }
}
