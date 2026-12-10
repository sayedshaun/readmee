package com.readmee.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Room entities - database layer. */

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey
    val id: String,
    val title: String,
    val author: String?,
    val filePath: String,
    val fileSize: Long,
    val addedAt: Long,
    val lastOpenedAt: Long?,
    val progress: Float,
    val language: String,
    val coverPath: String?,
    val totalChars: Long,
    val chapterCount: Int,
)

@Entity(tableName = "chapters", indices = [Index("bookId")])
data class ChapterEntity(
    @PrimaryKey
    val id: String,
    val bookId: String,
    val title: String,
    val pageNumber: Int,
    val content: String,
)

@Entity(tableName = "playback_positions")
data class PlaybackPositionEntity(
    @PrimaryKey
    val bookId: String,
    val chapterId: String,
    val characterOffset: Int,
    val percentage: Float,
    val updatedAt: Long,
)

/** Legacy table kept for schema compatibility; preferences now live in DataStore. */
@Entity(tableName = "tts_preferences")
data class TtsPreferencesEntity(
    @PrimaryKey
    val id: Int = 1,
    val voiceId: Int,
    val speed: Float,
    val language: String,
)
