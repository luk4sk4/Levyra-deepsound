package com.luc4n3x.levyra.data

import com.luc4n3x.levyra.domain.SavedOfflineCollection
import com.luc4n3x.levyra.domain.batchDownloadKindOf
import org.json.JSONArray
import org.json.JSONObject

internal object OfflineCollectionBackupJson {
    fun toJson(collection: SavedOfflineCollection): JSONObject = JSONObject()
        .put("key", collection.key)
        .put("kind", collection.kind.name)
        .put("title", collection.title)
        .put("artworkUrl", collection.artworkUrl)
        .put("savedAt", collection.savedAt)
        .put("tracks", JSONArray().apply { collection.tracks.forEach { put(TrackJson.toJson(it)) } })

    fun parse(array: JSONArray): List<SavedOfflineCollection> = (0 until array.length()).mapNotNull { index ->
        val json = array.optJSONObject(index) ?: return@mapNotNull null
        val key = json.optString("key").trim()
        val tracks = json.optJSONArray("tracks")
            ?.let { tracks -> (0 until tracks.length()).mapNotNull { tracks.optJSONObject(it)?.let(TrackJson::fromJson) } }
            .orEmpty()
        if (key.isBlank() || tracks.isEmpty()) return@mapNotNull null
        SavedOfflineCollection(
            key = key,
            kind = batchDownloadKindOf(json.optString("kind")),
            title = json.optString("title"),
            artworkUrl = json.optString("artworkUrl"),
            savedAt = json.optLong("savedAt"),
            tracks = tracks
        )
    }.distinctBy { it.key }
}
