package com.luc4n3x.levyra.ui.library

import com.luc4n3x.levyra.domain.BatchDownloadKind
import com.luc4n3x.levyra.domain.DownloadOwnership
import com.luc4n3x.levyra.domain.DownloadedTrack
import com.luc4n3x.levyra.domain.LibrarySort
import com.luc4n3x.levyra.domain.Playlist
import com.luc4n3x.levyra.domain.SavedOfflineCollection
import com.luc4n3x.levyra.domain.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineCollectionsTest {
    private val songA = track("a", "Alpha", "Queen")
    private val songB = track("b", "Bravo", "Queen feat. David Bowie")
    private val songC = track("c", "Charlie", "Muse")
    private val downloads = listOf(
        download(1L, songA, savedAt = 10L),
        download(2L, songB, savedAt = 30L),
        download(3L, songC, savedAt = 20L, ownership = DownloadOwnership.SMART_OFFLINE)
    )
    private val items = downloads.map { LibraryOfflineItem("download:${it.id}", it.toLibraryTrack(), it) }

    @Test
    fun noDownloadsMeansNoCollections() {
        assertEquals(OfflineCollections.Empty, buildOfflineCollections(emptyList(), emptyList(), listOf(songA), listOf(songA)))
    }

    @Test
    fun artistsGroupByLeadArtistAndSortBySize() {
        val artists = buildOfflineCollections(items, emptyList(), emptyList(), emptyList()).artists
        assertEquals(listOf("Queen", "Muse"), artists.map { it.title })
        assertEquals(listOf("download:1", "download:2"), artists.first().keys())
    }

    @Test
    fun mixesCoverRecentFavoritesMostPlayedAndSmartOffline() {
        val mixes = buildOfflineCollections(items, emptyList(), favorites = listOf(songC), mostPlayed = listOf(songB, songA)).mixes
        val byMix = mixes.associateBy { it.mix }
        assertEquals(listOf("download:2", "download:3", "download:1"), byMix.getValue(OfflineMix.Recent).keys())
        assertEquals(listOf("download:3"), byMix.getValue(OfflineMix.Favorites).keys())
        assertEquals(listOf("download:2", "download:1"), byMix.getValue(OfflineMix.MostPlayed).keys())
        assertEquals(listOf("download:3"), byMix.getValue(OfflineMix.SmartOffline).keys())
    }

    @Test
    fun emptyMixesAreLeftOut() {
        val mixes = buildOfflineCollections(items.take(1), emptyList(), emptyList(), emptyList()).mixes
        assertEquals(listOf(OfflineMix.Recent), mixes.map { it.mix })
    }

    @Test
    fun playlistsKeepOnlyDownloadedTracksMatchedByIdOrText() {
        val renamedId = track("other-id", "Charlie", "Muse")
        val playlists = listOf(
            playlist("p1", "Road trip", listOf(songB, track("missing", "Nope", "Nobody"), renamedId)),
            playlist("p2", "Nothing offline", listOf(track("x", "X", "Y"))),
            playlist("p3", "Hidden", listOf(songA), hidden = true)
        )
        val result = buildOfflineCollections(items, playlists, emptyList(), emptyList()).playlists
        assertEquals(listOf("Road trip"), result.map { it.title })
        assertEquals(listOf("download:2", "download:3"), result.single().keys())
    }

    @Test
    fun textMatchSkipsRecordingsWithAnotherLength() {
        val live = track("live", "Alpha", "Queen").copy(durationMs = 420_000L)
        val withLive = listOf(download(9L, live, savedAt = 5L)) + downloads
        val liveItems = withLive.map { LibraryOfflineItem("download:${it.id}", it.toLibraryTrack(), it) }
        val studioFavorite = track("studio-elsewhere", "Alpha", "Queen")
        val favorites = buildOfflineCollections(liveItems, emptyList(), listOf(studioFavorite), emptyList())
            .mixes.single { it.mix == OfflineMix.Favorites }
        assertEquals(listOf("download:1"), favorites.keys())
    }

    @Test
    fun sameArtistSpelledTwiceIsOneRail() {
        val shouting = download(8L, track("q", "Delta", "QUEEN"), savedAt = 1L)
        val mixed = (downloads + shouting).map { LibraryOfflineItem("download:${it.id}", it.toLibraryTrack(), it) }
        val artists = buildOfflineCollections(mixed, emptyList(), emptyList(), emptyList()).artists
        assertEquals(artists.map { it.key }.distinct(), artists.map { it.key })
        assertEquals(3, artists.first { it.key == "artist:queen" }.keys().size)
    }

    @Test
    fun findReturnsAnyCollectionByKey() {
        val collections = buildOfflineCollections(items, emptyList(), emptyList(), emptyList())
        assertTrue(collections.find("mix:Recent")?.mix == OfflineMix.Recent)
        assertEquals("Muse", collections.find("artist:muse")?.title)
        assertNull(collections.find(null))
        assertNull(collections.find("artist:unknown"))
    }

    @Test
    fun savedAlbumKeepsItsOrderAndReportsMissingTracks() {
        val missing = track("m", "Missing", "Queen")
        val album = saved("album:x", BatchDownloadKind.Album, "Jazz", listOf(songB, missing, songA))
        val result = buildOfflineCollections(items, emptyList(), emptyList(), emptyList(), listOf(album)).albums.first { it.saved }
        assertEquals(listOf("download:2", "download:1"), result.keys())
        assertEquals(listOf("Bravo", "Missing", "Alpha"), result.entries.map { it.track.title })
        assertEquals(listOf(missing), result.missing)
        assertEquals("Queen", result.subtitle)
    }

    @Test
    fun olderDownloadsStillFormAlbumsUnlessASavedOneCoversThem() {
        val untracked = buildOfflineCollections(items, emptyList(), emptyList(), emptyList()).albums
        assertEquals(listOf("Album"), untracked.map { it.title })
        assertEquals(listOf("download:1", "download:2"), untracked.single().keys())
        val album = saved("album:x", BatchDownloadKind.Album, "Album", listOf(songB, songA))
        val covered = buildOfflineCollections(items, emptyList(), emptyList(), emptyList(), listOf(album)).albums
        assertEquals(listOf("album:x"), covered.map { it.key })
    }

    @Test
    fun placeholderAlbumNamesNeverBecomeAlbums() {
        val loose = listOf(songA, songB).mapIndexed { index, song -> download(20L + index, song.copy(album = "YouTube Music"), savedAt = 1L) }
        val looseItems = loose.map { LibraryOfflineItem("download:${it.id}", it.toLibraryTrack(), it) }
        assertTrue(buildOfflineCollections(looseItems, emptyList(), emptyList(), emptyList()).albums.isEmpty())
    }

    @Test
    fun downloadedPlaylistsFollowTheLiveOneAndHideWithIt() {
        val snapshot = saved("playlist:p1", BatchDownloadKind.Playlist, "Old name", listOf(songA))
        val remote = saved("playlist:pl-online", BatchDownloadKind.Playlist, "Online mix", listOf(songC))
        val live = playlist("P1", "New name", listOf(songB, songA))
        val shown = buildOfflineCollections(items, listOf(live), emptyList(), emptyList(), listOf(snapshot, remote)).playlists
        assertEquals(setOf("New name", "Online mix"), shown.map { it.title }.toSet())
        assertEquals(listOf("download:2", "download:1"), shown.single { it.title == "New name" }.keys())
        val hidden = buildOfflineCollections(items, listOf(live.copy(hidden = true)), emptyList(), emptyList(), listOf(snapshot)).playlists
        assertTrue(hidden.isEmpty())
    }

    @Test
    fun deletingACollectionSparesTracksOtherDownloadedCollectionsNeed() {
        val album = saved("album:x", BatchDownloadKind.Album, "Jazz", listOf(songA, songB))
        val mix = saved("playlist:y", BatchDownloadKind.Playlist, "Party", listOf(songB, songC))
        val collections = buildOfflineCollections(items, emptyList(), emptyList(), emptyList(), listOf(album, mix))
        assertEquals(listOf("download:1"), collections.deletableItems(collections.find("album:x")!!).map { it.key })
    }

    @Test
    fun deletingACollectionSparesTracksAHiddenPlaylistNeeds() {
        val album = saved("album:x", BatchDownloadKind.Album, "Jazz", listOf(songA, songB))
        val hidden = playlist("p1", "Private", listOf(songB), hidden = true)
        val collections = buildOfflineCollections(items, listOf(hidden), emptyList(), emptyList(), listOf(album, saved("playlist:p1", BatchDownloadKind.Playlist, "Private", listOf(songB))))
        assertTrue(collections.playlists.isEmpty())
        assertEquals(listOf("download:1"), collections.deletableItems(collections.find("album:x")!!).map { it.key })
    }

    @Test
    fun restoredCollectionsStayVisibleWithoutTheirFiles() {
        val album = saved("album:x", BatchDownloadKind.Album, "Jazz", listOf(songA, songB)).copy(savedAt = 7L)
        val own = playlist("p1", "Road trip", listOf(songC))
        val result = buildOfflineCollections(emptyList(), listOf(own, playlist("p2", "Never downloaded", listOf(songC))), emptyList(), emptyList(),
            listOf(album, saved("playlist:p1", BatchDownloadKind.Playlist, "Road trip", listOf(songC))))
        assertEquals(listOf(songA, songB), result.albums.single().missing)
        assertEquals(7L, result.albums.single().savedAt)
        assertEquals(listOf("Road trip"), result.playlists.map { it.title })
        assertTrue(result.mixes.isEmpty() && result.artists.isEmpty())
    }

    @Test
    fun aSavedAlbumKeepsOlderDownloadsOfTheSameAlbum() {
        val album = saved("album:x", BatchDownloadKind.Album, "Album", listOf(songB))
        val shown = buildOfflineCollections(items, emptyList(), emptyList(), emptyList(), listOf(album)).albums.single()
        assertEquals(listOf("download:2", "download:1"), shown.keys())
        assertTrue(shown.missing.isEmpty())
    }

    @Test
    fun songsAlreadyOnTheDeviceAreNotReportedAsMissing() {
        val own = playlist("p1", "Mixed", listOf(songA, track("local:external:7", "My recording", "Me")))
        val shown = buildOfflineCollections(items, listOf(own), emptyList(), emptyList()).playlists.single()
        assertEquals(listOf(songA), shown.entries.map { it.track })
    }

    @Test
    fun collectionsAreSearchedAndSorted() {
        val jazz = saved("album:x", BatchDownloadKind.Album, "Jazz", listOf(songA))
        val absolution = saved("album:y", BatchDownloadKind.Album, "Absolution", listOf(songC))
        val albums = buildOfflineCollections(items, emptyList(), emptyList(), emptyList(), listOf(jazz, absolution)).albums
        fun titles(query: String, sort: LibrarySort) =
            filterOfflineCollections(albums, query, sort, sort.defaultDirection).map { it.title }
        assertEquals(listOf("Absolution", "Jazz"), titles("", LibrarySort.Title))
        assertEquals(listOf("Absolution", "Jazz"), titles("", LibrarySort.Recent))
        assertEquals(listOf("Jazz"), titles("alpha", LibrarySort.Title))
        assertEquals(listOf("Absolution"), titles("muse", LibrarySort.Title))
    }

    private fun OfflineCollection.keys(): List<String> = items.map { it.key }

    private fun saved(key: String, kind: BatchDownloadKind, title: String, tracks: List<Track>) =
        SavedOfflineCollection(key = key, kind = kind, title = title, artworkUrl = "", savedAt = 0L, tracks = tracks)

    private fun download(id: Long, track: Track, savedAt: Long, ownership: DownloadOwnership = DownloadOwnership.MANUAL) = DownloadedTrack(
        id = id,
        trackId = track.id,
        title = track.title,
        artist = track.artist,
        album = track.album,
        durationMs = track.durationMs,
        fileName = "${track.id}.m4a",
        uri = "content://${track.id}",
        mimeType = "audio/mp4",
        embeddedMetadata = true,
        savedAt = savedAt,
        ownership = ownership
    )

    private fun playlist(id: String, name: String, tracks: List<Track>, hidden: Boolean = false) = Playlist(
        id = id,
        name = name,
        coverUrl = "",
        tracks = tracks,
        createdAt = 0L,
        updatedAt = 0L,
        hidden = hidden
    )

    private fun track(id: String, title: String, artist: String) = Track(
        id = id,
        title = title,
        artist = artist,
        album = "Album",
        durationMs = 180_000L,
        streamUrl = "",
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
