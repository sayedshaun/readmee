package com.readmee.app.ui.components

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.readmee.app.data.model.Book
import com.readmee.app.ui.theme.CoverPalette
import com.readmee.app.ui.theme.CoverShape
import com.readmee.app.ui.theme.SerifFamily
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val coverCache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** A book's cover: the EPUB's cover image or PDF's first page, else a generated cloth-bound cover. */
@SuppressLint("ProduceStateDoesNotAssignValue") // It does; lint misses the assignment.
@Composable
fun BookCover(book: Book, modifier: Modifier = Modifier, elevation: Dp = 6.dp, titleSize: TextUnit = 15.sp) {
    val path = book.coverPath
    val image by produceState(initialValue = path?.let { coverCache.get(it) }, path) {
        if (path == null || value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (!File(path).exists()) {
                    null
                } else {
                    BitmapFactory.decodeFile(path)?.asImageBitmap()?.also { coverCache.put(path, it) }
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .shadow(elevation, CoverShape, clip = false)
            .clip(CoverShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        val bitmap = image
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            GeneratedCover(book.title, book.author, titleSize)
        }
        // Spine highlight and edge, as on a real hardback.
        Box(
            Modifier
                .fillMaxHeight()
                .width(7.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Black.copy(alpha = 0.18f), Color.White.copy(alpha = 0.10f), Color.Transparent),
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .border(0.5.dp, Color.Black.copy(alpha = 0.08f), CoverShape),
        )
    }
}

@Composable
private fun GeneratedCover(title: String, author: String?, titleSize: TextUnit) {
    val base = CoverPalette[abs(title.hashCode()) % CoverPalette.size]
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(base, lerp(base, Color.Black, 0.35f)),
                ),
            ),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .fillMaxWidth(0.35f)
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.55f)),
            )
            Spacer(Modifier.weight(0.3f))
            Text(
                text = title,
                color = Color.White.copy(alpha = 0.95f),
                fontFamily = SerifFamily,
                fontWeight = FontWeight.Medium,
                fontSize = titleSize,
                lineHeight = titleSize * 1.25f,
                textAlign = TextAlign.Center,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            if (!author.isNullOrBlank()) {
                Text(
                    text = author.uppercase(),
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = (titleSize.value * 0.55f).sp,
                    letterSpacing = 1.2.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
            }
            Box(
                Modifier
                    .fillMaxWidth(0.35f)
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.55f)),
            )
        }
    }
}

private fun lerp(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = 1f,
)
