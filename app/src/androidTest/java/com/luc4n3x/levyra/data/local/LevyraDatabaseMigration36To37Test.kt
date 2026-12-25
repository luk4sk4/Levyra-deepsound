package com.luc4n3x.levyra.data.local

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.luc4n3x.levyra.domain.BatchDownloadKind
import com.luc4n3x.levyra.domain.SavedOfflineCollection
import com.luc4n3x.levyra.domain.Track
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LevyraDatabaseMigration36To37Test {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LevyraDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test
    fun remainingBatchTasksBecomeSavedCollectionsInOrder() {
        val name = "migration-36-37-test"
        helper.createDatabase(name, 36).use { db ->
            fun task(key: String, batch: String, position: Int, state: String, kind: String = "Album") = db.execSQL(
                "INSERT INTO offline_download_tasks (taskKey, trackId, payload, title, artist, state, progress, workId, error, " +
                    "createdAt, updatedAt, batchKey, batchTitle, batchKind, batchArtworkUrl, batchPosition, ownership) VALUES " +
                    "('$key', '$key', 'payload-$key', 'T', 'A', '$state', 100, 'w', '', 5, 6, '$batch', 'Jazz', '$kind', 'https://a', $position, 'MANUAL')"
            )
            task("second", "album:x", 1, "SUCCEEDED")
            task("first", "album:x", 0, "SUCCEEDED")
            task("twin", "album:x", 1, "FAILED")
            task("dropped", "album:x", 2, "CANCELLED")
            task("loose", "", 0, "SUCCEEDED")
            task("catalog", "artist:y", 0, "SUCCEEDED", kind = "Artist")
        }
        helper.runMigrationsAndValidate(name, 37, true, *LevyraDatabase.MIGRATIONS).use { db ->
            db.query("SELECT collectionKey, kind, title, artworkUrl, savedAt FROM offline_collections").use { rows ->
                assertEquals(1, rows.count)
                assertTrue(rows.moveToFirst())
                assertEquals(listOf("album:x", "Album", "Jazz", "https://a", "5"), (0..4).map(rows::getString))
            }
            db.query("SELECT position, trackId, payload FROM offline_collection_tracks ORDER BY position").use { rows ->
                val stored = generateSequence { if (rows.moveToNext()) (0..2).map(rows::getString) else null }.toList()
                assertEquals(
                    listOf(
                        listOf("0", "first", "payload-first"),
                        listOf("1", "second", "payload-second"),
                        listOf("2", "twin", "payload-twin")
                    ),
                    stored
                )
            }
        }
    }

    @Test
    fun collectionsAreForgottenOnlyWithTheirLastDownload() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, LevyraDatabase::class.java).build()
        try {
            val dao = database.offlineCollectionsDao()
            dao.replace(collection("album:kept", savedAt = 1L, "a", "b"))
            dao.replace(collection("album:gone", savedAt = 2L, "a", "z"))
            dao.replace(collection("playlist:restored", savedAt = 3L, "c"))
            database.downloadedTracksDao().insert(download("b"))
            assertTrue(dao.exists("playlist:restored"))

            assertEquals(setOf("album:kept", "album:gone"), dao.keysContaining(listOf("a")).toSet())
            dao.forgetWithoutDownloads(dao.keysContaining(listOf("a")))
            assertEquals(listOf("playlist:restored", "album:kept"), dao.all().map { it.collection.collectionKey })

            dao.replace(collection("album:kept", savedAt = 1_000_001L, "b", "a", "d"))
            val kept = dao.all().first().toSavedCollection()
            assertEquals(BatchDownloadKind.Album, kept.kind)
            assertEquals(listOf("b", "a", "d"), kept.tracks.map { it.id })

            dao.delete("album:kept")
            assertEquals(listOf("playlist:restored"), dao.all().map { it.collection.collectionKey })
        } finally {
            database.close()
        }
    }

    private fun collection(key: String, savedAt: Long, vararg ids: String) = SavedOfflineCollection(
        key = key,
        kind = if (key.startsWith("album")) BatchDownloadKind.Album else BatchDownloadKind.Playlist,
        title = key,
        artworkUrl = "",
        savedAt = savedAt,
        tracks = ids.map(::track)
    )

    private fun download(trackId: String) = DownloadEntity(
        trackId = trackId,
        title = trackId,
        artist = "Artist",
        album = "Album",
        durationMs = 1L,
        fileName = "$trackId.m4a",
        uri = "content://$trackId",
        mimeType = "audio/mp4",
        embeddedMetadata = true,
        downloadPreset = "",
        downloadQuality = "",
        savedAt = 1L
    )

    private fun track(id: String) = Track(
        id = id,
        title = id,
        artist = "Artist",
        album = "Album",
        durationMs = 1L,
        streamUrl = "https://expires",
        videoUrl = "",
        thumbnailUrl = "",
        largeThumbnailUrl = "",
        source = "test",
        moodTags = emptySet(),
        energy = 0,
        vocal = 0,
        replayScore = 0,
        cacheScore = 0,
        accentStart = 0,
        accentEnd = 0
    )
}
