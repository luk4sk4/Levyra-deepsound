package com.luc4n3x.levyra.ui.library

import androidx.compose.runtime.Immutable
import com.luc4n3x.levyra.data.locallibrary.LOCAL_MEDIA_TRACK_ID_PREFIX
import com.luc4n3x.levyra.data.locallibrary.downloadArtworkModel
import com.luc4n3x.levyra.domain.BatchDownloadKind
import com.luc4n3x.levyra.domain.DownloadOwnership
import com.luc4n3x.levyra.domain.LibrarySort
import com.luc4n3x.levyra.domain.LibrarySortDirection
import com.luc4n3x.levyra.domain.Playlist
import com.luc4n3x.levyra.domain.SavedOfflineCollection
import com.luc4n3x.levyra.domain.Track
import com.luc4n3x.levyra.domain.batchDownloadKey
import com.luc4n3x.levyra.domain.items
import com.luc4n3x.levyra.domain.playableTracks

internal enum class OfflineMix { Recent, Favorites, MostPlayed, SmartOffline }

internal enum class OfflineCollectionKind { Album, Playlist, Mix, Artist }

@Immutable
internal data class OfflineEntry(val track: Track, val item: LibraryOfflineItem?)

@Immutable
internal data class OfflineCollection(
    val key: String,
    val kind: OfflineCollectionKind,
    val title: String,
    val entries: List<OfflineEntry>,
    val subtitle: String = "",
    val coverUrl: String = "",
    val mix: OfflineMix? = null,
    val saved: Boolean = false,
    val addedAt: Long = 0L
) {
    val items: List<LibraryOfflineItem> = entries.mapNotNull { it.item }
    val missing: List<Track> = entries.filter { it.item == null }.map { it.track }
    val covers: List<String> = items.distinctBy { it.download.album to it.download.artist }
        .map { it.offlineArtwork }.filter(String::isNotBlank).take(COVER_TILES)
    val durationMs: Long = items.sumOf { it.download.durationMs.coerceAtLeast(0L) }
    val sizeBytes: Long = items.sumOf { it.download.sizeBytes }
    val savedAt: Long = items.maxOfOrNull { it.download.savedAt } ?: addedAt
}

@Immutable
internal data class OfflineCollections(
    val albums: List<OfflineCollection> = emptyList(),
    val playlists: List<OfflineCollection> = emptyList(),
    val mixes: List<OfflineCollection> = emptyList(),
    val artists: List<OfflineCollection> = emptyList(),
    val hiddenPlaylists: List<OfflineCollection> = emptyList()
) {
    fun of(kind: OfflineCollectionKind): List<OfflineCollection> = when (kind) {
        OfflineCollectionKind.Album -> albums
        OfflineCollectionKind.Playlist -> playlists
        OfflineCollectionKind.Mix -> mixes
        OfflineCollectionKind.Artist -> artists
    }

    fun find(key: String?): OfflineCollection? =
        key?.let { wanted -> OfflineCollectionKind.entries.firstNotNullOfOrNull { kind -> of(kind).firstOrNull { it.key == wanted } } }

    fun deletableItems(collection: OfflineCollection): List<LibraryOfflineItem> {
        val sharedKeys = (albums + playlists + hiddenPlaylists)
            .filter { it.saved && it.key != collection.key }
            .flatMapTo(hashSetOf()) { other -> other.items.map { it.key } }
        return collection.items.filterNot { it.key in sharedKeys }
    }

    fun matching(query: String): OfflineCollections {
        val wanted = normalizeLibraryText(query)
        return OfflineCollections(
            albums = albums.filter { it.named(wanted) },
            playlists = playlists.filter { it.named(wanted) },
            artists = artists.filter { it.named(wanted) }
        )
    }

    companion object {
        val Empty = OfflineCollections()
    }
}

internal val LibraryOfflineItem.offlineArtwork: String
    get() = downloadArtworkModel(
        download.uri,
        download.artworkUrl.ifBlank { track.largeThumbnailUrl.ifBlank { track.thumbnailUrl } }
    )

internal fun LibraryOfflineItem.displayTrack(): Track =
    offlineArtwork.takeIf(String::isNotBlank)?.let { track.copy(thumbnailUrl = it, largeThumbnailUrl = "") } ?: track

private fun OfflineCollection.named(wanted: String): Boolean =
    normalizeLibraryText(title).contains(wanted) || normalizeLibraryText(subtitle).contains(wanted)

private const val OFFLINE_RECENT_LIMIT = 50
private const val COVER_TILES = 4
private const val MIN_DERIVED_ALBUM_TRACKS = 2

internal fun buildOfflineCollections(
    items: List<LibraryOfflineItem>,
    playlists: List<Playlist>,
    favorites: List<Track>,
    mostPlayed: List<Track>,
    saved: List<SavedOfflineCollection> = emptyList()
): OfflineCollections {
    if (items.isEmpty() && saved.isEmpty()) return OfflineCollections.Empty
    val byTrackId = HashMap<String, LibraryOfflineItem>()
    val byText = HashMap<Pair<String, String>, MutableList<LibraryOfflineItem>>()
    items.forEach { item ->
        item.download.trackId.trim().takeIf(String::isNotBlank)?.let { byTrackId.putIfAbsent(it, item) }
        byText.getOrPut(normalizeLibraryText(item.download.title) to normalizeLibraryText(item.download.artist)) { mutableListOf() }.add(item)
    }
    fun match(track: Track): LibraryOfflineItem? =
        track.id.trim().takeIf(String::isNotBlank)?.let(byTrackId::get)
            ?: byText[normalizeLibraryText(track.title) to normalizeLibraryText(track.artist)]
                ?.firstOrNull { sameRecordingLength(it.track, track) }
    fun entriesOf(tracks: List<Track>): List<OfflineEntry> =
        tracks.map { OfflineEntry(it, match(it)) }
            .filterNot { it.item == null && it.track.id.startsWith(LOCAL_MEDIA_TRACK_ID_PREFIX) }
            .distinctBy { it.item?.key ?: "track:${libraryTrackKey(it.track)}" }
    fun downloadedOnly(tracks: List<Track>): List<OfflineEntry> = entriesOf(tracks).filter { it.item != null }

    val savedAlbums = saved.filter { it.kind == BatchDownloadKind.Album }
        .map { album ->
            OfflineCollection(
                key = album.key,
                kind = OfflineCollectionKind.Album,
                title = album.title,
                entries = entriesOf(album.tracks),
                subtitle = leadArtist(album.tracks),
                coverUrl = album.artworkUrl,
                saved = true,
                addedAt = album.savedAt
            )
        }

    val knownTracks = saved.flatMap { it.tracks }.associateBy { it.id }
    val albumOrder = compareBy<LibraryOfflineItem>(
        { it.download.album.lowercase() },
        { (knownTracks[it.download.trackId] ?: it.track).discNumber.takeIf { disc -> disc > 0 } ?: Int.MAX_VALUE },
        { (knownTracks[it.download.trackId] ?: it.track).trackNumber.takeIf { number -> number > 0 } ?: Int.MAX_VALUE },
        { it.download.savedAt },
        { it.download.id }
    )
    val savedAlbumItems = savedAlbums.flatMapTo(hashSetOf()) { album -> album.items.map { it.key } }
    val looseByAlbum = items
        .filter { it.key !in savedAlbumItems && it.download.album.isNotBlank() && !isGenericAlbumName(it.download.album) }
        .groupBy { normalizeLibraryText(it.download.album) to normalizeLibraryText(leadArtist(it.download.artist)) }
        .mapValues { (_, members) -> members.sortedWith(albumOrder) }
    fun albumName(album: OfflineCollection) = normalizeLibraryText(album.title) to normalizeLibraryText(album.subtitle)
    val completedAlbums = savedAlbums.map { album ->
        album.copy(entries = album.entries + looseByAlbum[albumName(album)].orEmpty().map { OfflineEntry(it.track, it) })
    }
    val savedAlbumNames = savedAlbums.mapTo(hashSetOf(), ::albumName)
    val derivedAlbums = looseByAlbum
        .filter { (name, members) -> members.size >= MIN_DERIVED_ALBUM_TRACKS && name !in savedAlbumNames }
        .map { (name, ordered) ->
            OfflineCollection(
                key = "album-tag:${name.second}|${name.first}",
                kind = OfflineCollectionKind.Album,
                title = ordered.first().download.album.trim(),
                entries = ordered.map { OfflineEntry(it.track, it) },
                subtitle = leadArtist(ordered.first().download.artist)
            )
        }

    val savedByKey = saved.associateBy { it.key }
    val ownPlaylistKeys = playlists.mapTo(hashSetOf()) { it.offlineKey() }
    val (hiddenPlaylists, ownPlaylists) = playlists
        .map { playlist ->
            val snapshot = savedByKey[playlist.offlineKey()]
            playlist.hidden to OfflineCollection(
                key = playlist.offlineKey(),
                kind = OfflineCollectionKind.Playlist,
                title = playlist.name,
                entries = entriesOf(playlist.items().flatMap { it.playableTracks() }),
                coverUrl = playlist.coverUrl,
                saved = snapshot != null,
                addedAt = snapshot?.savedAt ?: 0L
            )
        }
        .partition { (hidden, _) -> hidden }
        .let { (hidden, shown) -> hidden.map { it.second } to shown.map { it.second } }
    val remotePlaylists = saved
        .filter { it.kind == BatchDownloadKind.Playlist && it.key !in ownPlaylistKeys }
        .map { playlist ->
            OfflineCollection(
                key = playlist.key,
                kind = OfflineCollectionKind.Playlist,
                title = playlist.title,
                entries = entriesOf(playlist.tracks),
                coverUrl = playlist.artworkUrl,
                saved = true,
                addedAt = playlist.savedAt
            )
        }

    val mixes = buildList {
        add(OfflineMix.Recent to items.sortedByDescending { it.download.savedAt }.take(OFFLINE_RECENT_LIMIT).map { OfflineEntry(it.track, it) })
        add(OfflineMix.Favorites to downloadedOnly(favorites))
        add(OfflineMix.MostPlayed to downloadedOnly(mostPlayed))
        add(
            OfflineMix.SmartOffline to items.filter { it.download.ownership == DownloadOwnership.SMART_OFFLINE }
                .map { OfflineEntry(it.track, it) }
        )
    }.filter { (_, entries) -> entries.isNotEmpty() }
        .map { (mix, entries) -> OfflineCollection("mix:${mix.name}", OfflineCollectionKind.Mix, "", entries, mix = mix) }

    val artists = items
        .groupBy { item -> normalizeLibraryText(leadArtist(item.download.artist)) }
        .filterKeys(String::isNotBlank)
        .map { (key, matched) ->
            OfflineCollection(
                key = "artist:$key",
                kind = OfflineCollectionKind.Artist,
                title = leadArtist(matched.first().download.artist),
                entries = matched.sortedWith(albumOrder).map { OfflineEntry(it.track, it) }
            )
        }
        .sortedWith(compareByDescending<OfflineCollection> { it.items.size }.thenBy { normalizeLibraryText(it.title) })

    val savedFirst = compareByDescending<OfflineCollection> { it.saved }.thenByDescending { it.savedAt }
    return OfflineCollections(
        albums = (completedAlbums + derivedAlbums).sortedByDescending { it.savedAt },
        playlists = (ownPlaylists + remotePlaylists).filter { it.saved || it.items.isNotEmpty() }.sortedWith(savedFirst),
        mixes = mixes,
        artists = artists,
        hiddenPlaylists = hiddenPlaylists
    )
}

internal fun filterOfflineCollections(
    collections: List<OfflineCollection>,
    query: String,
    sort: LibrarySort,
    direction: LibrarySortDirection
): List<OfflineCollection> {
    val wanted = normalizeLibraryText(query)
    val filtered = if (wanted.isBlank()) collections else collections.filter { collection ->
        collection.named(wanted) || collection.items.any { normalizeLibraryText(it.download.title).contains(wanted) }
    }
    val order: Comparator<OfflineCollection> = when (sort) {
        LibrarySort.Recent -> libraryValueOrder(direction) { it.savedAt }
        LibrarySort.Title, LibrarySort.Album -> libraryTextOrder(direction) { it.title }
        LibrarySort.Artist -> libraryTextOrder(direction) { it.subtitle.ifBlank { it.title } }
        LibrarySort.Duration -> libraryValueOrder(direction) { it.durationMs }
    }
    return filtered.sortedWith(order.thenBy { normalizeLibraryText(it.title) }.thenBy { it.key })
}

private fun Playlist.offlineKey(): String = batchDownloadKey(BatchDownloadKind.Playlist, id, name)

private fun leadArtist(artist: String): String = splitLibraryArtists(artist).firstOrNull().orEmpty()

private fun leadArtist(tracks: List<Track>): String {
    val albumArtist = tracks.firstNotNullOfOrNull { it.albumArtist.trim().takeIf(String::isNotBlank) }
    return albumArtist ?: tracks.groupingBy { leadArtist(it.artist) }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
}

private fun sameRecordingLength(downloaded: Track, candidate: Track): Boolean {
    val a = downloaded.durationMs
    val b = candidate.durationMs
    return a <= 0L || b <= 0L || kotlin.math.abs(a - b) <= OFFLINE_DURATION_TOLERANCE_MS
}

private const val OFFLINE_DURATION_TOLERANCE_MS = 5_000L
