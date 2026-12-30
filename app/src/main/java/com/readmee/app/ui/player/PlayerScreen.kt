package com.readmee.app.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.readmee.app.data.model.Book
import com.readmee.app.data.model.PlaybackSpeeds
import com.readmee.app.data.model.TtsVoice
import com.readmee.app.playback.PlayerState
import com.readmee.app.playback.PlayerStatus
import com.readmee.app.playback.SleepTimer
import com.readmee.app.text.LanguageDetector
import com.readmee.app.tts.ModelState
import com.readmee.app.tts.TextChunker
import com.readmee.app.ui.components.BookCover
import com.readmee.app.ui.components.EqualizerIcon
import com.readmee.app.ui.components.formatClock
import com.readmee.app.ui.components.formatDuration
import com.readmee.app.ui.library.VoiceSetupCard
import com.readmee.app.ui.theme.ReadingTextStyle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private enum class Sheet { Chapters, Speed, Voice, Sleep }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(viewModel: PlayerViewModel, onBack: () -> Unit) {
    val state by viewModel.player.collectAsStateWithLifecycle()
    val book by viewModel.book.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val modelState by viewModel.modelState.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<Sheet?>(null) }

    val active = state.bookId == viewModel.bookId
    LaunchedEffect(active, state.isPlaying, state.status) { if (!active) viewModel.ensureLoaded() }

    // Keep the screen awake while listening, if the user asked for it.
    val view = LocalView.current
    val keepOn = settings.keepScreenOn && active && state.isPlaying
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close player", modifier = Modifier.size(30.dp))
                    }
                },
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            book?.title.orEmpty(),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (active && state.chapters.size > 1) {
                            Text(
                                "Chapter ${state.chapterIndex + 1} of ${state.chapters.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (active && state.chapters.size > 1) {
                        IconButton(onClick = { sheet = Sheet.Chapters }) {
                            Icon(Icons.AutoMirrored.Rounded.FormatListBulleted, contentDescription = "Chapters")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            when {
                !active && state.isPlaying -> book?.let { InactiveBook(it, viewModel::listenHere) }

                !active || state.status == PlayerStatus.Loading || state.chapterText.isEmpty() -> {
                    if (state.status == PlayerStatus.Error && !active) {
                        ErrorMessage(state.error ?: "This book can't be played.")
                    } else {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    }
                }

                else -> Column(Modifier.fillMaxSize()) {
                    ReadingView(
                        state = state,
                        textScale = settings.textScale,
                        autoScroll = settings.autoScroll,
                        onTap = viewModel::playFrom,
                        modifier = Modifier.weight(1f),
                    )
                    ControlPanel(
                        state = state,
                        modelState = modelState,
                        onDownloadModel = viewModel::downloadModel,
                        onPlayPause = viewModel::togglePlayPause,
                        onSkip = viewModel::skipPassage,
                        onPrevChapter = viewModel::previousChapter,
                        onNextChapter = viewModel::nextChapter,
                        onScrub = viewModel::seekToChunk,
                        onOpenSheet = { sheet = it },
                    )
                }
            }
        }
    }

    when (sheet) {
        Sheet.Chapters -> ChaptersSheet(state, onSelect = {
            viewModel.seekToChapter(it)
            sheet = null
        }, onDismiss = { sheet = null })

        Sheet.Speed -> SpeedSheet(state.speed, viewModel::setSpeed, onDismiss = { sheet = null })

        Sheet.Voice -> VoiceSheet(state.voice, onSelect = viewModel::setVoice, onDismiss = { sheet = null })

        Sheet.Sleep -> SleepSheet(
            current = state.sleepTimer,
            onMinutes = {
                viewModel.setSleepTimer(it)
                sheet = null
            },
            onChapterEnd = {
                viewModel.setSleepAtChapterEnd()
                sheet = null
            },
            onCancel = {
                viewModel.cancelSleepTimer()
                sheet = null
            },
            onDismiss = { sheet = null },
        )

        null -> Unit
    }
}

// ---------------------------------------------------------------------------
// Follow-along text
// ---------------------------------------------------------------------------

@Composable
private fun ReadingView(state: PlayerState, textScale: Float, autoScroll: Boolean, onTap: (Int) -> Unit, modifier: Modifier = Modifier) {
    val text = state.chapterText
    val paragraphs = remember(text) { TextChunker.paragraphs(text) }
    val chunk = state.currentChunk
    val listState = rememberLazyListState()
    var following by remember { mutableStateOf(true) }
    val latestOnTap by rememberUpdatedState(onTap)
    val density = LocalDensity.current

    val userScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) following = false
                return Offset.Zero
            }
        }
    }

    val layouts = remember(state.chapterIndex) { HashMap<Int, TextLayoutResult>() }

    val landedChapter = remember { intArrayOf(-1) }

    LaunchedEffect(state.chapterIndex, chunk, following, autoScroll) {
        // New chapter (or first open): land on the current passage instantly, no long scroll.
        if (landedChapter[0] != state.chapterIndex) {
            landedChapter[0] = state.chapterIndex
            val target = if (autoScroll && chunk != null) chunk.paragraph + 1 else 0
            listState.scrollToItem(target)
            if (target > 0) {
                withFrameNanos { }
                val info = listState.layoutInfo
                listState.scrollBy(-(info.viewportEndOffset - info.viewportStartOffset) * 0.22f)
            }
            following = true // set last: changing it restarts this effect
            return@LaunchedEffect
        }
        // Follow the voice: glide so the spoken sentence sits in the upper third of the view.
        if (!following || !autoScroll || chunk == null) return@LaunchedEffect
        val target = chunk.paragraph + 1 // item 0 is the chapter heading
        val info = listState.layoutInfo
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        val anchor = viewport * 0.22f
        val item = info.visibleItemsInfo.firstOrNull { it.index == target }
        if (item == null) {
            listState.animateScrollToItem(target, -anchor.toInt())
            return@LaunchedEffect
        }
        val layout = layouts[chunk.paragraph]
        val para = paragraphs.getOrNull(chunk.paragraph)
        val (top, bottom) = if (layout != null && para != null) {
            val len = layout.layoutInput.text.length
            val first = layout.getLineForOffset((chunk.start - para.start).coerceIn(0, len))
            val last = layout.getLineForOffset((chunk.end - para.start - 1).coerceIn(0, len))
            item.offset + layout.getLineTop(first) to item.offset + layout.getLineBottom(last)
        } else {
            item.offset.toFloat() to (item.offset + item.size).toFloat()
        }
        val comfortable = top >= viewport * 0.08f && bottom <= viewport * 0.8f
        if (!comfortable) {
            listState.animateScrollBy(top - anchor, tween(durationMillis = 700, easing = FastOutSlowInEasing))
        }
    }

    val baseStyle = ReadingTextStyle.copy(
        fontSize = ReadingTextStyle.fontSize * textScale,
        lineHeight = ReadingTextStyle.lineHeight * textScale,
    )
    val highlight = MaterialTheme.colorScheme.tertiaryContainer
    val titleIsFirst = remember(state.chapterIndex, text) { titleOpensText(state) }
    val titleStyle = MaterialTheme.typography.headlineMedium.copy(
        fontSize = MaterialTheme.typography.headlineMedium.fontSize * textScale,
        lineHeight = MaterialTheme.typography.headlineMedium.lineHeight * textScale,
    )
    val textColor = MaterialTheme.colorScheme.onSurface
    val fade = MaterialTheme.colorScheme.background

    Box(modifier) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(with(density) { (baseStyle.fontSize.toPx() * 0.9f).toDp() }),
            modifier = Modifier.fillMaxSize().nestedScroll(userScroll),
        ) {
            item(key = "heading-${state.chapterIndex}") {
                ChapterHeading(state)
            }
            itemsIndexed(paragraphs, key = { _, p -> "${state.chapterIndex}-${p.index}" }) { _, p ->
                val range = if (chunk != null && chunk.paragraph == p.index) {
                    (chunk.start - p.start) until (chunk.end - p.start)
                } else {
                    null
                }
                val paragraphText = remember(text, p.start, p.end) { text.substring(p.start, p.end) }
                val tap = remember(p.start) { { offset: Int -> latestOnTap(p.start + offset) } }
                val onLayout = remember(layouts, p.index) { { l: TextLayoutResult -> layouts[p.index] = l } }
                val color by animateColorAsState(
                    if (range != null) textColor else textColor.copy(alpha = 0.78f),
                    animationSpec = tween(400),
                    label = "paragraph",
                )
                val isTitle = p.index == 0 && titleIsFirst
                ParagraphText(
                    text = paragraphText,
                    highlight = range,
                    highlightColor = highlight,
                    style = if (isTitle) titleStyle.copy(color = color) else baseStyle.copy(color = color),
                    onTap = tap,
                    onLayout = onLayout,
                )
            }
        }
        // Soft fades at both edges.
        Box(
            Modifier.fillMaxWidth().height(18.dp).align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(fade, fade.copy(alpha = 0f)))),
        )
        Box(
            Modifier.fillMaxWidth().height(28.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(fade.copy(alpha = 0f), fade))),
        )
        AnimatedVisibility(
            visible = !following && autoScroll,
            enter = fadeIn() + scaleIn(initialScale = 0.9f),
            exit = fadeOut() + scaleOut(targetScale = 0.9f),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
        ) {
            Surface(
                onClick = { following = true },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 4.dp,
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Back to current", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** Titles that carry their own number ("Chapter 3", "III. The Machine", "2: Home") need no "Chapter n" label. */
private val numberedTitle = Regex(
    """^(?:(?:chapter|chapitre|kapitel|cap[ií]tulo|capitolo|hoofdstuk|rozdzia[łl]|глава|розділ|part|partie|teil|parte|book|livre|buch|libro)\b|[0-9]+[.:)\s]|[IVXLC]+[.:)]\s|第)""",
    RegexOption.IGNORE_CASE,
)

/** True when the chapter text opens with its own title, which is then styled as the heading. */
private fun titleOpensText(state: PlayerState): Boolean {
    val title = state.currentChapter?.title?.trim() ?: return false
    return state.chapterText.substringBefore("\n\n").trim().equals(title, ignoreCase = true)
}

@Composable
private fun ChapterHeading(state: PlayerState) {
    val chapter = state.currentChapter ?: return
    val duration = formatDuration(chapterSeconds(state, state.chapterIndex))
    val label = if (state.chapters.size > 1 && !numberedTitle.containsMatchIn(chapter.title.trim())) {
        "Chapter ${state.chapterIndex + 1} · $duration"
    } else {
        duration
    }
    Column(Modifier.padding(top = 20.dp)) {
        Text(
            label.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            letterSpacing = 1.6.sp,
        )
        if (!titleOpensText(state)) {
            Spacer(Modifier.height(10.dp))
            Text(chapter.title, style = MaterialTheme.typography.headlineMedium)
        }
    }
}

/** A paragraph that draws a rounded highlight behind the spoken sentence and reports taps. */
@Composable
private fun ParagraphText(
    text: String,
    highlight: IntRange?,
    highlightColor: Color,
    style: TextStyle,
    onTap: (Int) -> Unit,
    onLayout: (TextLayoutResult) -> Unit,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val haptics = LocalHapticFeedback.current
    val radius = with(LocalDensity.current) { 6.dp.toPx() }
    val padH = with(LocalDensity.current) { 3.dp.toPx() }

    // Crossfade from the previous sentence to the new one instead of jumping.
    var shown by remember { mutableStateOf(highlight) }
    var previous by remember { mutableStateOf<IntRange?>(null) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(highlight) {
        if (highlight == shown) return@LaunchedEffect
        previous = shown
        shown = highlight
        fade.snapTo(0f)
        fade.animateTo(1f, tween(durationMillis = 320, easing = FastOutSlowInEasing))
        previous = null
    }

    Text(
        text = text,
        style = style,
        onTextLayout = {
            layout = it
            onLayout(it)
        },
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                val l = layout ?: return@drawBehind
                val p = fade.value
                previous?.let {
                    drawHighlight(l, it, text.length, highlightColor.copy(alpha = highlightColor.alpha * (1f - p)), radius, padH)
                }
                shown?.let { drawHighlight(l, it, text.length, highlightColor.copy(alpha = highlightColor.alpha * p), radius, padH) }
            }
            .pointerInput(text) {
                detectTapGestures { pos ->
                    val l = layout ?: return@detectTapGestures
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onTap(l.getOffsetForPosition(pos))
                }
            },
    )
}

private fun DrawScope.drawHighlight(l: TextLayoutResult, range: IntRange, length: Int, color: Color, radius: Float, padH: Float) {
    if (range.isEmpty() || color.alpha <= 0.001f) return
    val start = range.first.coerceIn(0, length)
    val end = (range.last + 1).coerceIn(start, length)
    if (end <= start) return
    val firstLine = l.getLineForOffset(start)
    val lastLine = l.getLineForOffset(max(start, end - 1))
    for (line in firstLine..lastLine) {
        val ls = max(start, l.getLineStart(line))
        val le = min(end, l.getLineEnd(line, visibleEnd = true))
        if (le <= ls) continue
        val x1 = l.getHorizontalPosition(ls, usePrimaryDirection = true)
        val x2 = l.getHorizontalPosition(le, usePrimaryDirection = true)
        val lineTop = l.getLineTop(line)
        val lineHeight = l.getLineBottom(line) - lineTop
        // Hug the glyphs like a highlighter, leaving air between lines.
        val top = lineTop + lineHeight * 0.1f
        val bottom = lineTop + lineHeight * 0.94f
        drawRoundRect(
            color = color,
            topLeft = Offset(min(x1, x2) - padH, top),
            size = Size(abs(x2 - x1) + padH * 2, bottom - top),
            cornerRadius = CornerRadius(radius, radius),
        )
    }
}

private fun abs(v: Float) = kotlin.math.abs(v)

// ---------------------------------------------------------------------------
// Controls
// ---------------------------------------------------------------------------

@Composable
private fun ControlPanel(
    state: PlayerState,
    modelState: ModelState,
    onDownloadModel: () -> Unit,
    onPlayPause: () -> Unit,
    onSkip: (Int) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onScrub: (Int) -> Unit,
    onOpenSheet: (Sheet) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 12.dp),
        ) {
            if (modelState !is ModelState.Ready) {
                VoiceSetupCard(modelState, onDownloadModel, Modifier.padding(top = 8.dp, bottom = 12.dp))
            }
            AnimatedVisibility(visible = state.status == PlayerStatus.Error) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp),
                ) {
                    Text(state.error.orEmpty(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp))
                }
            }

            Scrubber(state, onScrub)

            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onPrevChapter, enabled = state.chapters.isNotEmpty()) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous chapter", modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = { onSkip(-1) }, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Rounded.FastRewind, contentDescription = "Previous sentence", modifier = Modifier.size(30.dp))
                }
                PlayPauseButton(state, onPlayPause)
                IconButton(onClick = { onSkip(1) }, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Rounded.FastForward, contentDescription = "Next sentence", modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = onNextChapter, enabled = state.chapterIndex < state.chapters.size - 1) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next chapter", modifier = Modifier.size(30.dp))
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(Icons.Outlined.Speed, PlaybackSpeeds.label(state.speed), Modifier.weight(1f)) { onOpenSheet(Sheet.Speed) }
                PillButton(Icons.Outlined.RecordVoiceOver, state.voice.displayName, Modifier.weight(1f)) { onOpenSheet(Sheet.Voice) }
                SleepPill(state.sleepTimer, Modifier.weight(1f)) { onOpenSheet(Sheet.Sleep) }
            }
        }
    }
}

@Composable
private fun Scrubber(state: PlayerState, onScrub: (Int) -> Unit) {
    val count = state.chunks.size
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val value = if (dragging) dragValue else state.chunkIndex.toFloat()
    val max = (count - 1).coerceAtLeast(1).toFloat()

    Slider(
        value = value.coerceIn(0f, max),
        onValueChange = {
            dragging = true
            dragValue = it
        },
        onValueChangeFinished = {
            onScrub(dragValue.roundToInt())
            dragging = false
        },
        valueRange = 0f..max,
        enabled = count > 1,
        colors = SliderDefaults.colors(
            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
        modifier = Modifier.fillMaxWidth().height(36.dp),
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
        val shownIndex = if (dragging) dragValue.roundToInt() else state.chunkIndex
        val chapterLength = state.currentChapter?.length ?: 0
        val pct = if (chapterLength > 0) (state.chunks.getOrNull(shownIndex)?.start ?: 0) * 100 / chapterLength else 0
        val preparing = state.status == PlayerStatus.Buffering || state.status == PlayerStatus.Loading
        Text(
            if (preparing) "Preparing voice…" else "$pct% of chapter",
            style = MaterialTheme.typography.labelMedium,
            color = if (preparing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            "${formatDuration(state.remainingSeconds(inChapterOnly = true))} left in chapter",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlayPauseButton(state: PlayerState, onClick: () -> Unit) {
    val playing = state.isPlaying
    val corner by animateDpAsState(if (playing) 26.dp else 40.dp, spring(dampingRatio = 0.6f), label = "corner")
    val haptics = LocalHapticFeedback.current
    Box(contentAlignment = Alignment.Center) {
        FilledIconButton(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            },
            shape = RoundedCornerShape(corner),
            modifier = Modifier.size(80.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Icon(
                if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (playing) "Pause" else "Play",
                modifier = Modifier.size(40.dp),
            )
        }
    }
}

@Composable
private fun PillButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, active: Boolean = false, onClick: () -> Unit) {
    val container by animateColorAsState(
        if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        label = "pill",
    )
    Surface(onClick = onClick, shape = CircleShape, color = container, modifier = modifier.height(40.dp)) {
        Row(
            Modifier.padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SleepPill(timer: SleepTimer?, modifier: Modifier, onClick: () -> Unit) {
    var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(timer) {
        while (timer is SleepTimer.At) {
            now = android.os.SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    val label = when (timer) {
        is SleepTimer.At -> formatClock(timer.endsAtElapsed - now)
        SleepTimer.EndOfChapter -> "Chapter"
        null -> "Sleep"
    }
    PillButton(Icons.Outlined.Bedtime, label, modifier, active = timer != null, onClick = onClick)
}

// ---------------------------------------------------------------------------
// Other states
// ---------------------------------------------------------------------------

@Composable
private fun InactiveBook(book: Book, onListen: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BookCover(book, Modifier.width(180.dp).aspectRatio(2f / 3f), elevation = 12.dp, titleSize = 20.sp)
        Spacer(Modifier.height(28.dp))
        Text(book.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        book.author?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (book.progress > 0f) {
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { book.progress },
                modifier = Modifier.width(160.dp).height(4.dp),
                strokeCap = StrokeCap.Round,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        Spacer(Modifier.height(28.dp))
        Button(onClick = onListen, contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp)) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (book.progress > 0f) "Resume this book" else "Start listening")
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Another book is playing; it will be paused.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorMessage(message: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------------------
// Sheets
// ---------------------------------------------------------------------------

private fun chapterSeconds(state: PlayerState, index: Int): Long {
    val chars = state.chapters.getOrNull(index)?.length ?: 0
    return (chars / (LanguageDetector.charsPerSecond(state.language) * state.speed)).toLong()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 16.dp)) { content() }
    }
}

@Composable
private fun SheetTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(horizontal = 24.dp, vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        subtitle?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ChaptersSheet(state: PlayerState, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    PlayerSheet(onDismiss) {
        SheetTitle(
            "Contents",
            "${state.chapters.size} chapters · ${formatDuration(
                state.chapters.indices.sumOf {
                    chapterSeconds(state, it)
                },
            )}",
        )
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = (state.chapterIndex - 2).coerceAtLeast(0))
        LazyColumn(state = listState, modifier = Modifier.heightIn(max = 520.dp)) {
            itemsIndexed(state.chapters, key = { _, c -> c.id }) { index, chapter ->
                val current = index == state.chapterIndex
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(index) }
                        .background(if (current) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent)
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(36.dp)) {
                        if (current) {
                            EqualizerIcon(animating = state.isPlaying, size = 16.dp)
                        } else {
                            Text(
                                "${index + 1}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        chapter.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        formatDuration(chapterSeconds(state, index)),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SpeedSheet(speed: Float, onChange: (Float) -> Unit, onDismiss: () -> Unit) {
    PlayerSheet(onDismiss) {
        SheetTitle("Playback speed", "Pitch stays natural at every speed.")
        Text(
            PlaybackSpeeds.label(speed),
            style = MaterialTheme.typography.displaySmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                onChange(((speed - 0.05f) * 20).roundToInt() / 20f)
            }) { Text("–", style = MaterialTheme.typography.titleLarge) }
            Slider(
                value = speed,
                onValueChange = { onChange((it * 20).roundToInt() / 20f) },
                valueRange = PlaybackSpeeds.MIN..PlaybackSpeeds.MAX,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = {
                onChange(((speed + 0.05f) * 20).roundToInt() / 20f)
            }) { Text("+", style = MaterialTheme.typography.titleLarge) }
        }
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(horizontal = 24.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            PlaybackSpeeds.presets.forEach { preset ->
                FilterChip(
                    selected = kotlin.math.abs(preset - speed) < 0.01f,
                    onClick = { onChange(preset) },
                    label = { Text(PlaybackSpeeds.label(preset)) },
                )
            }
        }
    }
}

@Composable
private fun VoiceSheet(current: TtsVoice, onSelect: (TtsVoice) -> Unit, onDismiss: () -> Unit) {
    PlayerSheet(onDismiss) {
        SheetTitle("Voice", "Tap a voice to hear it.")
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
            listOf("Female" to TtsVoice.entries.filter { it.isFemale }, "Male" to TtsVoice.entries.filter { !it.isFemale })
                .forEach { (group, voices) ->
                    item(key = group) {
                        Text(
                            group.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            letterSpacing = 1.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 24.dp, top = 12.dp, bottom = 4.dp),
                        )
                    }
                    voices.forEach { voice ->
                        item(key = voice.name) {
                            SelectableRow(selected = voice == current, onClick = { onSelect(voice) }) {
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (voice == current) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHighest
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        voice.displayName.take(1),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (voice ==
                                            current
                                        ) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                                Spacer(Modifier.width(16.dp))
                                Text(voice.displayName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
        }
    }
}

@Composable
private fun SleepSheet(
    current: SleepTimer?,
    onMinutes: (Int) -> Unit,
    onChapterEnd: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    PlayerSheet(onDismiss) {
        SheetTitle("Sleep timer", "Playback fades out gently, then pauses.")
        listOf(5, 10, 15, 30, 45, 60).forEach { minutes ->
            SelectableRow(selected = current is SleepTimer.At && current.durationMs == minutes * 60_000L, onClick = {
                onMinutes(minutes)
            }) {
                Text("$minutes minutes", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            }
        }
        SelectableRow(selected = current == SleepTimer.EndOfChapter, onClick = onChapterEnd) {
            Text("End of chapter", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        }
        if (current != null) {
            SelectableRow(selected = false, onClick = onCancel) {
                Text(
                    "Turn off",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SelectableRow(
    selected: Boolean,
    onClick: () -> Unit,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp)
            .widthIn(min = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
        if (selected) Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
    }
}
