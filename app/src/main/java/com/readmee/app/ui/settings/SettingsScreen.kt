package com.readmee.app.ui.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Subject
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.readmee.app.BuildConfig
import com.readmee.app.data.model.PlaybackSpeeds
import com.readmee.app.data.model.TtsLanguage
import com.readmee.app.data.model.TtsVoice
import com.readmee.app.data.settings.SettingsRepository
import com.readmee.app.data.settings.ThemeMode
import com.readmee.app.ocr.OcrScript
import com.readmee.app.tts.ModelState
import com.readmee.app.ui.components.formatBytes
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val modelState by viewModel.modelState.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val ocrInstalled by viewModel.ocrInstalled.collectAsStateWithLifecycle()
    var confirmDeleteOcr by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var confirmDeleteModel by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom =
                    padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                Section("Appearance") {
                    Row(icon = Icons.Outlined.Brightness6, title = "Theme") {
                        val modes = ThemeMode.entries
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                            modes.forEachIndexed { i, mode ->
                                SegmentedButton(
                                    selected = settings.themeMode == mode,
                                    onClick = { viewModel.setTheme(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                                    label = {
                                        Text(
                                            when (mode) {
                                                ThemeMode.SYSTEM -> "System"
                                                ThemeMode.LIGHT -> "Light"
                                                ThemeMode.DARK -> "Dark"
                                            },
                                        )
                                    },
                                )
                            }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SwitchRow(
                            icon = Icons.Outlined.Palette,
                            title = "Wallpaper colors",
                            subtitle = "Tint the app with colors from your wallpaper",
                            checked = settings.dynamicColor,
                            onChange = viewModel::setDynamicColor,
                        )
                    }
                }
            }

            item {
                Section("Listening") {
                    Row(icon = Icons.Outlined.RecordVoiceOver, title = "Voice", subtitle = settings.voice.displayName) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 10.dp),
                        ) {
                            items(TtsVoice.entries) { voice ->
                                FilterChip(
                                    selected = settings.voice == voice,
                                    onClick = { viewModel.setVoice(voice) },
                                    label = { Text(voice.displayName) },
                                )
                            }
                        }
                    }
                    Row(icon = Icons.Outlined.Speed, title = "Speed", subtitle = PlaybackSpeeds.label(settings.speed)) {
                        Slider(
                            value = settings.speed,
                            onValueChange = { viewModel.setSpeed((it * 20).roundToInt() / 20f) },
                            valueRange = PlaybackSpeeds.MIN..PlaybackSpeeds.MAX,
                        )
                    }
                }
            }

            item {
                Section("Reading") {
                    Row(icon = Icons.Outlined.FormatSize, title = "Text size") {
                        val sizes = listOf(0.9f to "S", 1.0f to "M", 1.15f to "L", 1.3f to "XL")
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                            sizes.forEachIndexed { i, (scale, label) ->
                                SegmentedButton(
                                    selected = kotlin.math.abs(settings.textScale - scale) < 0.01f,
                                    onClick = { viewModel.setTextScale(scale) },
                                    shape = SegmentedButtonDefaults.itemShape(i, sizes.size),
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                    SwitchRow(
                        icon = Icons.AutoMirrored.Outlined.Subject,
                        title = "Follow along",
                        subtitle = "Scroll the text to the sentence being read",
                        checked = settings.autoScroll,
                        onChange = viewModel::setAutoScroll,
                    )
                    SwitchRow(
                        icon = Icons.Outlined.LightMode,
                        title = "Keep screen on",
                        subtitle = "While the player is open and playing",
                        checked = settings.keepScreenOn,
                        onChange = viewModel::setKeepScreenOn,
                    )
                }
            }

            item {
                Section("Voice model") {
                    Row(
                        icon = Icons.Outlined.Headphones,
                        title = "Supertonic 3",
                        subtitle = when (val s = modelState) {
                            ModelState.Ready -> "Installed · ${formatBytes(storage.modelBytes)} · works offline"
                            is ModelState.Downloading -> "Downloading · ${(s.progress * 100).toInt()}%"
                            is ModelState.Failed -> s.message
                            ModelState.NotDownloaded -> "Not installed — needed to listen"
                        },
                    ) {
                        when (val s = modelState) {
                            is ModelState.Downloading -> {
                                LinearProgressIndicator(
                                    progress = { s.progress },
                                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(4.dp),
                                    strokeCap = StrokeCap.Round,
                                    gapSize = 0.dp,
                                    drawStopIndicator = {},
                                )
                                TextButton(onClick = viewModel::cancelDownload) { Text("Cancel") }
                            }

                            ModelState.Ready -> TextButton(onClick = { confirmDeleteModel = true }) {
                                Text("Remove from device", color = MaterialTheme.colorScheme.error)
                            }

                            else -> TextButton(onClick = viewModel::downloadModel) { Text("Download") }
                        }
                    }
                }
            }

            item {
                Section("Scanned PDFs") {
                    val installed = ocrInstalled.isNotEmpty()
                    Row(
                        icon = Icons.Outlined.DocumentScanner,
                        title = "Text recognition",
                        subtitle = if (installed) {
                            "Installed · ${formatBytes(storage.ocrBytes)} · works offline"
                        } else {
                            "Reads scanned PDFs and finds their language by itself. Downloads the first time you add a scan (about 31 MB)."
                        },
                        below = if (installed) {
                            {
                                TextButton(onClick = { confirmDeleteOcr = true }) {
                                    Text("Remove from device", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
            }

            item {
                Section("Storage") {
                    Row(
                        icon = Icons.Outlined.Storage,
                        title = "Library",
                        subtitle = "${storage.bookCount} ${if (storage.bookCount == 1) "book" else "books"} · ${formatBytes(
                            storage.libraryBytes,
                        )}",
                    )
                }
            }

            item {
                Section("About") {
                    Row(
                        icon = Icons.Outlined.Lock,
                        title = "Private by design",
                        subtitle = "Your books are converted to speech on this device. Nothing is uploaded.",
                    )
                    Row(icon = Icons.Outlined.AutoStories, title = "ReadMee", subtitle = "Version ${BuildConfig.VERSION_NAME}")
                    Row(
                        icon = Icons.Outlined.Info,
                        title = "Open source",
                        subtitle = "Apache 2.0 · Speech by Supertonic 3 via sherpa-onnx · Text recognition by PaddleOCR",
                    )
                }
            }
        }
    }

    if (confirmDeleteOcr) {
        AlertDialog(
            onDismissRequest = { confirmDeleteOcr = false },
            title = { Text("Remove text recognition?") },
            text = { Text("It downloads again automatically the next time you add a scanned PDF.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteOcr()
                    confirmDeleteOcr = false
                }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteOcr = false }) { Text("Cancel") } },
        )
    }

    if (confirmDeleteModel) {
        AlertDialog(
            onDismissRequest = { confirmDeleteModel = false },
            title = { Text("Remove the voice?") },
            text = { Text("You'll need to download it again (${formatBytes(storage.modelBytes)}) before you can listen.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteModel()
                    confirmDeleteModel = false
                }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteModel = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            letterSpacing = 1.5.sp,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
        )
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(vertical = 6.dp)) { content() }
        }
    }
}

@Composable
private fun Row(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    below: (@Composable () -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            trailing?.invoke()
        }
        below?.let {
            Column(Modifier.padding(start = 38.dp)) { it() }
        }
    }
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    Row(icon = icon, title = title, subtitle = subtitle, trailing = { Switch(checked = checked, onCheckedChange = onChange) })
