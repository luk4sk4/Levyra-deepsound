package com.luc4n3x.levyra.data

import com.luc4n3x.levyra.domain.BatchDownloadKind
import com.luc4n3x.levyra.domain.SavedOfflineCollection
import com.luc4n3x.levyra.domain.Track
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineCollectionBackupJsonTest {
    private fun track(id: String) = Track(
        id = id, title = "T$id", artist = "A", album = "Al", durationMs = 1000L, streamUrl = "",
        videoUrl = "https://www.youtube.com/watch?v=$id", thumbnailUrl = "", largeThumbnailUrl = "", source = "YouTube Music",
        moodTags = setOf("music"), energy = 60, vocal = 50, replayScore = 84, cacheScore = 78, accentStart = 1, accentEnd = 2
    )

    @Test
    fun collectionsRoundTripWithTheirOrder() {
        val saved = SavedOfflineCollection(
            key = "playlist:x", kind = BatchDownloadKind.Playlist, title = "Mix", artworkUrl = "https://img",
            savedAt = 42L, tracks = listOf(track("b"), track("a"))
        )
        val restored = OfflineCollectionBackupJson.parse(JSONArray().put(OfflineCollectionBackupJson.toJson(saved))).single()
        assertEquals(saved.copy(tracks = emptyList()), restored.copy(tracks = emptyList()))
        assertEquals(listOf("b", "a"), restored.tracks.map { it.id })
    }

    @Test
    fun entriesWithoutKeyOrTracksAreIgnored() {
        val array = JSONArray()
            .put(JSONObject().put("key", "album:x"))
            .put(JSONObject().put("title", "No key").put("tracks", JSONArray().put(TrackJson.toJson(track("a")))))
            .put("noise")
        assertTrue(OfflineCollectionBackupJson.parse(array).isEmpty())
    }
}
