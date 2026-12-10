package com.readmee.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY COALESCE(lastOpenedAt, addedAt) DESC")
    fun observeBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :bookId")
    fun observeBook(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books")
    suspend fun getAllBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :bookId")
    suspend fun getBookById(bookId: String): BookEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBook(book: BookEntity)

    @Update
    suspend fun updateBook(book: BookEntity)

    @Query("UPDATE books SET progress = :progress WHERE id = :bookId")
    suspend fun updateProgress(bookId: String, progress: Float)

    @Query("UPDATE books SET lastOpenedAt = :time WHERE id = :bookId")
    suspend fun updateLastOpened(bookId: String, time: Long)

    @Query("UPDATE books SET title = :title WHERE id = :bookId")
    suspend fun updateTitle(bookId: String, title: String)

    @Query("UPDATE books SET language = :language WHERE id = :bookId")
    suspend fun updateLanguage(bookId: String, language: String)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteBookById(bookId: String)
}

@Dao
interface ChapterDao {
    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY pageNumber ASC")
    suspend fun getChaptersForBook(bookId: String): List<ChapterEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChapters(chapters: List<ChapterEntity>)

    @Query("DELETE FROM chapters WHERE bookId = :bookId")
    suspend fun deleteChaptersForBook(bookId: String)
}

@Dao
interface PlaybackPositionDao {
    @Query("SELECT * FROM playback_positions WHERE bookId = :bookId")
    suspend fun getPosition(bookId: String): PlaybackPositionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePosition(position: PlaybackPositionEntity)

    @Query("DELETE FROM playback_positions WHERE bookId = :bookId")
    suspend fun deletePosition(bookId: String)
}
