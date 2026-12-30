package com.readmee.app.ui.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.readmee.app.data.model.Book
import com.readmee.app.pdf.ImportStage
import com.readmee.app.playback.PlayerState
import com.readmee.app.service.ImportEvent
import com.readmee.app.service.ImportProgress
import com.readmee.app.service.describe
import com.readmee.app.text.LanguageDetector
import com.readmee.app.tts.ModelState
import com.readmee.app.ui.components.BookCover
import com.readmee.app.ui.components.EqualizerIcon
import com.readmee.app.ui.components.formatBytes
import com.readmee.app.ui.components.formatDuration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(viewModel: LibraryViewModel, onAddPdf: () -> Unit, onOpenBook: (String) -> Unit, onOpenSettings: () -> Unit) {
    val books by viewModel.books.collectAsStateWithLifecycle()
    val modelState by viewModel.modelState.collectAsStateWithLifecycle()
    val importProgress by viewModel.importProgress.collectAsStateWithLifecycle()
    val player by viewModel.player.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val gridState = rememberLazyGridState()
    val fabExpanded by remember { derivedStateOf { gridState.firstVisibleItemIndex == 0 } }

    var actionsFor by remember { mutableStateOf<Book?>(null) }
    var renaming by remember { mutableStateOf<Book?>(null) }
    var deleting by remember { mutableStateOf<Book?>(null) }

    LaunchedEffect(Unit) {
        viewModel.importEvents.collect { event ->
            when (event) {
                is ImportEvent.Imported -> {
                    val result = snackbar.showSnackbar(
                        message = "“${event.title}” is ready",
                        actionLabel = "Listen",
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) onOpenBook(event.bookId)
                }

                is ImportEvent.Failed -> snackbar.showSnackbar(
                    message = "Couldn't import “${event.fileName}”. ${event.message}",
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                )
            }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text("Library") },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            )
        },
        floatingActionButton = {
            if (!books.isNullOrEmpty() || importProgress != null) {
                ExtendedFloatingActionButton(
                    onClick = onAddPdf,
                    expanded = fabExpanded,
                    icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                    text = { Text("Add book") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.semantics { contentDescription = "Add book" },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val list = books ?: return@Scaffold
        if (list.isEmpty() && importProgress == null) {
            EmptyLibrary(
                modelState = modelState,
                onAddPdf = onAddPdf,
                onDownloadModel = viewModel::downloadModel,
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }

        val hero = remember(list, player.bookId) {
            list.firstOrNull { it.id == player.bookId }
                ?: list.firstOrNull { it.lastOpenedAt != null && it.progress < 0.995f }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            state = gridState,
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom =
                    padding.calculateBottomPadding() + 96.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (modelState !is ModelState.Ready) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "model") {
                    VoiceSetupCard(modelState, viewModel::downloadModel)
                }
            }
            importProgress?.let { progress ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "import") {
                    ImportCard(progress)
                }
            }
            hero?.let { book ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "hero") {
                    ContinueListeningCard(
                        book = book,
                        player = player,
                        onOpen = { onOpenBook(book.id) },
                        onLongPress = { actionsFor = book },
                        onPlayPause = { viewModel.playOrPause(book.id) },
                    )
                }
            }
            val gridBooks = if (hero != null && list.size == 1) emptyList() else list
            if (gridBooks.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp)) {
                        Text("All books", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        Text(
                            "${list.size} ${if (list.size == 1) "book" else "books"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(gridBooks, key = { it.id }) { book ->
                BookTile(
                    book = book,
                    isCurrent = book.id == player.bookId,
                    isPlaying = book.id == player.bookId && player.isPlaying,
                    speed = player.speed,
                    onClick = { onOpenBook(book.id) },
                    onLongClick = { actionsFor = book },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }

    actionsFor?.let { book ->
        BookActionsSheet(
            book = book,
            isPlaying = book.id == player.bookId && player.isPlaying,
            onDismiss = { actionsFor = null },
            onPlay = {
                viewModel.playOrPause(book.id)
                actionsFor = null
            },
            onRename = {
                renaming = book
                actionsFor = null
            },
            onDelete = {
                deleting = book
                actionsFor = null
            },
        )
    }

    renaming?.let { book ->
        var title by rememberSaveable(book.id) { mutableStateOf(book.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.rename(book.id, title)
                        renaming = null
                    },
                    enabled = title.isNotBlank(),
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }

    deleting?.let { book ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Remove this book?") },
            text = { Text("“${book.title}” and your listening position will be removed from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(book.id)
                    deleting = null
                }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------------------
// Continue listening
// ---------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ContinueListeningCard(book: Book, player: PlayerState, onOpen: () -> Unit, onLongPress: () -> Unit, onPlayPause: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val loaded = player.bookId == book.id
    val playing = loaded && player.isPlaying
    val progress = if (loaded) player.bookProgress else book.progress
    val subtitle = when {
        loaded && player.currentChapter != null && player.chapters.size > 1 ->
            "Chapter ${player.chapterIndex + 1} of ${player.chapters.size} · ${player.currentChapter?.title}"

        else -> book.author ?: "${(progress * 100).toInt()}% listened"
    }
    val remaining = if (loaded) player.remainingSeconds() else estimateSeconds(book, 1f - progress, player.speed)

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .combinedClickable(
                onClick = onOpen,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress()
                },
                onLongClickLabel = "Book options",
            ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(book, Modifier.width(92.dp).aspectRatio(2f / 3f), titleSize = 11.sp)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (loaded && player.isPlaying) "NOW PLAYING" else "CONTINUE LISTENING",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.4.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    book.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledIconButton(
                        onClick = onPlayPause,
                        modifier = Modifier.size(48.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) {
                        Icon(
                            if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playing) "Pause" else "Resume",
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                            strokeCap = StrokeCap.Round,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${formatDuration(remaining)} left",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Grid tile
// ---------------------------------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookTile(
    book: Book,
    isCurrent: Boolean,
    isPlaying: Boolean,
    speed: Float,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
                onLongClickLabel = "Book options",
            ),
    ) {
        Box {
            BookCover(book, Modifier.fillMaxWidth().aspectRatio(2f / 3f))
            if (isCurrent) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) { EqualizerIcon(animating = isPlaying, size = 14.dp) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            book.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        val status = when {
            book.progress >= 0.995f -> "Finished"
            book.progress > 0f -> "${(book.progress * 100).toInt().coerceAtLeast(1)}%"
            book.lastOpenedAt == null -> "New"
            else -> "Not started"
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                status,
                style = MaterialTheme.typography.labelMedium,
                color = if (status == "New") MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (status == "New") FontWeight.SemiBold else FontWeight.Medium,
            )
            if (book.totalChars > 0) {
                Text(
                    " · ${formatDuration(estimateSeconds(book, 1f, speed))}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (book.progress > 0f && book.progress < 0.995f) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { book.progress },
                modifier = Modifier.fillMaxWidth().height(3.dp),
                strokeCap = StrokeCap.Round,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

private fun estimateSeconds(book: Book, fraction: Float, speed: Float): Long {
    val cps = LanguageDetector.charsPerSecond(book.language.ifEmpty { "en" }) * speed.coerceAtLeast(0.5f)
    return (book.totalChars * fraction / cps).toLong()
}

// ---------------------------------------------------------------------------
// Cards: voice setup, import progress
// ---------------------------------------------------------------------------

@Composable
fun VoiceSetupCard(state: ModelState, onDownload: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Headphones, contentDescription = null)
                Spacer(Modifier.width(12.dp))
                Text("Set up the voice", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "A one-time download of the natural voice. After that, ReadMee works fully offline — your books never leave your phone.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            when (state) {
                is ModelState.Downloading -> {
                    LinearProgressIndicator(
                        progress = { state.progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        strokeCap = StrokeCap.Round,
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.6f),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (state.bytesTotal >
                            0
                        ) {
                            "${(state.progress * 100).toInt()}% · ${formatBytes(state.bytesDone)} of ${formatBytes(state.bytesTotal)}"
                        } else {
                            "Downloading…"
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                }

                is ModelState.Failed -> {
                    Text(state.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onDownload) { Text("Try again") }
                }

                else -> Button(onClick = onDownload) {
                    Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Download voice")
                }
            }
        }
    }
}

@Composable
private fun ImportCard(progress: ImportProgress) {
    val stage = progress.stage
    val animated by animateFloatAsState(progress.progress.coerceIn(0f, 1f), tween(450), label = "import")
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(stage::class, transitionSpec = {
                    fadeIn(tween(220)) togetherWith fadeOut(tween(220))
                }, label = "stage") { kind ->
                    Icon(
                        when (kind) {
                            ImportStage.DownloadingOcr::class -> Icons.Outlined.CloudDownload
                            ImportStage.Recognizing::class -> Icons.Outlined.DocumentScanner
                            else -> Icons.AutoMirrored.Outlined.MenuBook
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    progress.fileName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    buildString {
                        append(stage.describe(progress.progress))
                        if (progress.queued > 0) append(" · ${progress.queued} more waiting")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                if (stage == ImportStage.Chapters) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        strokeCap = StrokeCap.Round,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        gapSize = 0.dp,
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { animated },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        strokeCap = StrokeCap.Round,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Empty state
// ---------------------------------------------------------------------------

@Composable
private fun EmptyLibrary(modelState: ModelState, onAddPdf: () -> Unit, onDownloadModel: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier
                .size(112.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(52.dp),
            )
        }
        Spacer(Modifier.height(28.dp))
        Text(
            "Listen to any book",
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            "Add a PDF or EPUB — even a scanned book — and ReadMee reads it to you in a natural voice, right on your phone.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = onAddPdf,
            shape = RoundedCornerShape(28.dp),
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 16.dp),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Text("Add a book", style = MaterialTheme.typography.titleMedium)
        }
        AnimatedVisibility(visible = modelState !is ModelState.Ready, enter = fadeIn(), exit = fadeOut()) {
            VoiceSetupCard(modelState, onDownloadModel, Modifier.padding(top = 32.dp).widthIn(max = 420.dp))
        }
        Spacer(Modifier.height(36.dp))
        Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Feature(Icons.Outlined.Lock, "Private and offline", "Text and speech are processed on your device.")
            Feature(
                Icons.AutoMirrored.Outlined.TextSnippet,
                "Follow along",
                "The sentence being read is highlighted. Tap any line to jump there.",
            )
            Feature(
                Icons.Outlined.DocumentScanner,
                "Scans and EPUBs too",
                "Scanned pages are recognized on your phone; EPUBs open instantly.",
            )
            Feature(Icons.Rounded.Bookmark, "Never lose your place", "Every book resumes exactly where you stopped.")
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, body: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp).size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------------------------------------------------------------------
// Long-press actions
// ---------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookActionsSheet(
    book: Book,
    isPlaying: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(book, Modifier.width(48.dp).aspectRatio(2f / 3f), elevation = 2.dp, titleSize = 7.sp)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        book.author,
                        if (book.chapterCount >
                            0
                        ) {
                            "${book.chapterCount} chapters"
                        } else {
                            null
                        },
                        formatBytes(book.fileSize),
                    )
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        SheetAction(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (isPlaying) "Pause" else "Listen", onClick = onPlay)
        SheetAction(Icons.Outlined.Edit, "Rename", onClick = onRename)
        SheetAction(Icons.Outlined.DeleteOutline, "Remove from library", destructive = true, onClick = onDelete)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, destructive: Boolean = false, onClick: () -> Unit) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    ListItem(
        headlineContent = { Text(label, color = color) },
        leadingContent = { Icon(icon, contentDescription = null, tint = color) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp),
    )
}
