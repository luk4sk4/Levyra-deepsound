package com.luc4n3x.levyra.ui.library

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.luc4n3x.levyra.MainActivity
import com.luc4n3x.levyra.data.LevyraBackupManager
import com.luc4n3x.levyra.data.local.DownloadEntity
import com.luc4n3x.levyra.data.local.LevyraDatabase
import com.luc4n3x.levyra.domain.BatchDownloadKind
import com.luc4n3x.levyra.domain.Playlist
import com.luc4n3x.levyra.domain.SavedOfflineCollection
import com.luc4n3x.levyra.domain.Track
import com.luc4n3x.levyra.domain.batchDownloadKey
import com.luc4n3x.levyra.player.AndroidAutoLibrary
import com.luc4n3x.levyra.player.queue.PersistentQueueEngine
import com.luc4n3x.levyra.ui.LocalAnimationsEnabled
import com.luc4n3x.levyra.ui.i18n.LevyraStrings
import com.luc4n3x.levyra.ui.i18n.LocalLevyraStrings
import com.luc4n3x.levyra.ui.theme.LevyraTheme
import com.luc4n3x.levyra.viewmodel.LevyraViewModel
import com.luc4n3x.levyra.viewmodel.LibraryViewModel
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineCollectionsDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val database = LevyraDatabase.get(context)
    private val strings = LevyraStrings.forCode("en")
    private val files = mutableListOf<File>()

    @Before
    fun setUp() = runBlocking {
        listOf("Closing", "Opening").forEach { database.downloadedTracksDao().insert(download(it)) }
        database.offlineCollectionsDao().replace(
            SavedOfflineCollection(
                key = ALBUM_KEY,
                kind = BatchDownloadKind.Album,
                title = "Device album",
                artworkUrl = "",
                savedAt = System.currentTimeMillis(),
                tracks = listOf(track("Opening"), track("Interlude"), track("Closing"))
            )
        )
    }

    @After
    fun tearDown() {
        runBlocking {
            val dao = database.downloadedTracksDao()
            dao.all().filter { it.trackId.startsWith(TRACK_PREFIX) }.forEach { dao.deleteById(it.id) }
            database.offlineCollectionsDao().delete(ALBUM_KEY)
        }
        files.forEach(File::delete)
    }

    @Test
    fun downloadedAlbumOpensInItsOrderWithTheMissingTrack() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[LevyraViewModel::class.java]
                val library = LibraryViewModel(model)
                activity.setContentView(ComposeView(activity).apply {
                    setContent {
                        val state by library.state.collectAsStateWithLifecycle()
                        CompositionLocalProvider(LocalAnimationsEnabled provides false, LocalLevyraStrings provides strings) {
                            LevyraTheme { LevyraLibraryScreen(library, state, onOpenDownloads = {}) }
                        }
                    }
                }, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
            click(strings.offline)
            click("Device album")
            await("The album did not open") { find("Interlude") != null || scrollForward() }
            val tops = listOf("Opening", "Interlude", "Closing").map { title ->
                await("Missing $title") { find(title) != null || scrollForward() }
                android.graphics.Rect().also { requireNotNull(find(title)).getBoundsInScreen(it) }.top
            }
            assertEquals(tops.sorted(), tops)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            await("Back did not return to the shelves") { find("Interlude") == null }
            assertNull(find("Interlude"))
        }
    }

    @Test
    fun downloadingAnOwnPlaylistSavesItAndCancellingForgetsIt() {
        val dao = database.offlineCollectionsDao()
        val playlist = Playlist("levyra-device", "Device playlist", "", listOf(track("Unheard"), track("Opening")), createdAt = 0L, updatedAt = 0L)
        val key = batchDownloadKey(BatchDownloadKind.Playlist, playlist.id, playlist.name)
        fun saved() = runBlocking { dao.all() }.firstOrNull { it.collection.collectionKey == key }?.toSavedCollection()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun onModel(block: (LevyraViewModel) -> Unit) = scenario.onActivity { block(ViewModelProvider(it)[LevyraViewModel::class.java]) }
            try {
                onModel { it.exportPlaylist(playlist.copy(tracks = listOf(track("Unheard")))) }
                await("The playlist was not saved") { saved()?.tracks?.map { it.title } == listOf("Unheard") }
                onModel { it.cancelBatchDownload(key) }
                await("A cancelled playlist without files stayed") { saved() == null }
                assertTrue(runBlocking { database.offlineDownloadTasksDao().batchTasks(key) }.isEmpty())

                await("The playlist was not saved again") {
                    onModel { it.exportPlaylist(playlist) }
                    saved()?.tracks?.map { it.title } == listOf("Unheard", "Opening")
                }
                onModel { it.cancelBatchDownload(key) }
                await("The queue did not stop") { runBlocking { database.offlineDownloadTasksDao().batchTasks(key) }.isEmpty() }
                assertEquals("Device playlist", saved()?.title)
            } finally {
                onModel { it.forgetOfflineCollection(key) }
                await("The playlist was not forgotten") { saved() == null }
            }
        }
    }

    @Test
    fun aRestoredBackupKeepsDownloadedCollections() = runBlocking {
        val backup = File.createTempFile("collections-", ".levyra", context.cacheDir).also(files::add)
        val manager = LevyraBackupManager(context)
        manager.exportTo(Uri.fromFile(backup))
        database.offlineCollectionsDao().delete(ALBUM_KEY)
        manager.restoreFrom(Uri.fromFile(backup))
        val restored = database.offlineCollectionsDao().all().first { it.collection.collectionKey == ALBUM_KEY }.toSavedCollection()
        assertEquals("Device album", restored.title)
        assertEquals(listOf("Opening", "Interlude", "Closing"), restored.tracks.map { it.title })
    }

    @Test
    fun theCarQueuesTheWholeDownloadedAlbum() {
        val auto = AndroidAutoLibrary(context)
        try {
            val album = runBlocking { auto.children(AndroidAutoLibrary.ID_DOWNLOADS, 0, 50) }
                .first { it.mediaId == AndroidAutoLibrary.ID_OFFLINE_COLLECTION_PREFIX + ALBUM_KEY }
            assertTrue(album.mediaMetadata.isBrowsable == true)
            val songs = runBlocking { auto.children(album.mediaId, 0, 50) }
            assertEquals(listOf("Opening", "Closing"), songs.map { it.mediaMetadata.title.toString() })
            val selected = runBlocking { auto.playableSelection(listOf(songs[1]), 0) }
            assertEquals(Uri.fromFile(files[0]), selected.localConfiguration?.uri)
            val queue = PersistentQueueEngine.get(context).state.value
            assertEquals(listOf("Opening", "Closing"), queue.tracks.map { it.title })
            assertEquals(1, queue.currentIndex)
        } finally {
            auto.close()
            runBlocking { PersistentQueueEngine.get(context).restore(emptyList(), -1, 0L) }
        }
    }

    private fun nodes(node: AccessibilityNodeInfo? = instrumentation.uiAutomation.rootInActiveWindow): Sequence<AccessibilityNodeInfo> =
        if (node == null) emptySequence()
        else sequenceOf(node) + (0 until node.childCount).asSequence().flatMap { nodes(node.getChild(it)) }

    private fun find(label: String): AccessibilityNodeInfo? =
        nodes().firstOrNull { it.text?.toString() == label || it.contentDescription?.toString() == label }

    private fun scrollForward(): Boolean {
        nodes().filter { it.isScrollable }.lastOrNull()?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
        return false
    }

    private fun click(label: String) {
        await("Missing $label") { find(label) != null }
        var node = requireNotNull(find(label))
        while (!node.isClickable && node.parent != null) node = node.parent
        assertTrue("Could not press $label", node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15_000L
        while (!condition()) {
            assertTrue(message, SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(250)
        }
    }

    private fun download(title: String): DownloadEntity {
        val file = File.createTempFile("collection-", ".wav", context.cacheDir).apply { writeBytes(silentWav()) }.also(files::add)
        return DownloadEntity(
            trackId = trackId(title),
            title = title,
            artist = "Levyra",
            album = "Device album",
            durationMs = TRACK_MS,
            fileName = file.name,
            uri = Uri.fromFile(file).toString(),
            mimeType = "audio/wav",
            embeddedMetadata = false,
            downloadPreset = "",
            downloadQuality = "",
            savedAt = System.currentTimeMillis()
        )
    }

    private fun trackId(title: String) = TRACK_PREFIX + title

    private fun track(title: String) = Track(
        id = trackId(title),
        title = title,
        artist = "Levyra",
        album = "Device album",
        durationMs = TRACK_MS,
        streamUrl = "",
        videoUrl = "https://www.youtube.com/watch?v=${trackId(title)}",
        thumbnailUrl = "",
        largeThumbnailUrl = "",
        source = "YouTube Music",
        moodTags = emptySet(),
        energy = 0,
        vocal = 0,
        replayScore = 0,
        cacheScore = 0,
        accentStart = 0,
        accentEnd = 0
    )

    private fun silentWav(): ByteArray {
        val dataBytes = (SAMPLE_RATE * TRACK_MS / 1_000L).toInt() * 2
        return ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + dataBytes); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(SAMPLE_RATE)
            putInt(SAMPLE_RATE * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(dataBytes)
        }.array()
    }

    private companion object {
        const val ALBUM_KEY = "album:levyra-device-album"
        const val TRACK_PREFIX = "LvyDevice"
        const val SAMPLE_RATE = 48_000
        const val TRACK_MS = 2_000L
    }
}
