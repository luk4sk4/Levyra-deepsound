package com.luc4n3x.levyra.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luc4n3x.levyra.data.ArtworkPalette
import com.luc4n3x.levyra.domain.DownloadedTrack
import com.luc4n3x.levyra.domain.Track
import com.luc4n3x.levyra.ui.artwork.rememberArtworkPalette
import com.luc4n3x.levyra.ui.components.LevyraBackButton
import com.luc4n3x.levyra.ui.components.LevyraExpressiveIconButton
import com.luc4n3x.levyra.ui.components.LevyraUtilityBackdrop
import com.luc4n3x.levyra.ui.components.LevyraUtilitySeed
import com.luc4n3x.levyra.ui.i18n.LevyraPersonalCollectionCatalog
import com.luc4n3x.levyra.ui.i18n.LocalLevyraStrings
import com.luc4n3x.levyra.ui.i18n.formatLibraryBytes
import com.luc4n3x.levyra.ui.i18n.formatLibraryDuration
import com.luc4n3x.levyra.ui.i18n.offlineQueueCopy
import com.luc4n3x.levyra.ui.levyraTabContentBottomPadding
import com.luc4n3x.levyra.ui.selection.listBottomPadding
import com.luc4n3x.levyra.ui.selection.rememberTrackSelectionState
import com.luc4n3x.levyra.ui.selection.resolveSelected
import com.luc4n3x.levyra.ui.selection.trackSelectionKey
import com.luc4n3x.levyra.ui.theme.LevyraInk
import com.luc4n3x.levyra.ui.theme.LevyraIsDefaultSkin
import com.luc4n3x.levyra.ui.theme.LevyraIsPureBlack
import com.luc4n3x.levyra.viewmodel.LevyraUiState
import com.luc4n3x.levyra.viewmodel.LibraryViewModel

private const val MISSING_TRACK_ALPHA = 0.55f

@Composable
internal fun OfflineCollectionScreen(
    collection: OfflineCollection,
    deletable: List<LibraryOfflineItem>,
    state: LevyraUiState,
    viewModel: LibraryViewModel,
    backEnabled: Boolean,
    onDelete: (List<DownloadedTrack>) -> Unit,
    onClose: () -> Unit
) {
    val strings = LocalLevyraStrings.current
    val collectionStrings = LevyraPersonalCollectionCatalog.forCode(strings.code)
    val selection = rememberTrackSelectionState()
    var confirmDelete by rememberSaveable(collection.key) { mutableStateOf(false) }
    var playlistTargets by remember(collection.key) { mutableStateOf<List<Track>>(emptyList()) }
    val tracks = remember(collection) { collection.entries.map { it.track } }
    val itemByTrack = remember(collection) { collection.entries.associate { it.track.id to it.item } }
    val downloadedIds = remember(collection) { collection.entries.filter { it.item != null }.mapTo(hashSetOf()) { it.track.id } }
    val downloads = remember(collection) { collection.items.map { it.download } }
    val selectableIds = remember(tracks) { tracks.map(::trackSelectionKey) }
    val selectedTracks = remember(tracks, selection.selectedIds) { selection.resolveSelected(tracks, ::trackSelectionKey) }
    val pendingDownloads = collection.missing.count { downloadProgressFor(it, state) != null }
    fun removeCollection() {
        confirmDelete = false
        viewModel.forgetOfflineCollection(collection.key)
        if (deletable.isNotEmpty()) onDelete(deletable.map { it.download })
        onClose()
    }

    LaunchedEffect(selectableIds) { selection.retainAvailable(selectableIds) }
    BackHandler(enabled = backEnabled && !selection.isActive) { onClose() }
    BackHandler(enabled = backEnabled && selection.isActive) { selection.exit() }

    Surface(color = LevyraInk, modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (LevyraIsDefaultSkin && !LevyraIsPureBlack) {
                val palette by rememberArtworkPalette(
                    paletteKey = "offline:${collection.key}",
                    artworkUrl = collection.covers.firstOrNull().orEmpty().ifBlank { collection.coverUrl },
                    fallback = ArtworkPalette(LevyraUtilitySeed.toArgb(), LevyraUtilitySeed.toArgb())
                )
                LevyraUtilityBackdrop(accent = Color(palette.start), strength = 0.8f)
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = selection.listBottomPadding(levyraTabContentBottomPadding(state.currentTrack != null))
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "offline-top-bar") {
                    OfflineCollectionTopBar(
                        onClose = onClose,
                        onQueue = { viewModel.addTracksToQueue(collection.items.map { it.track }.ifEmpty { tracks }) },
                        onDelete = { if (deletable.isEmpty()) removeCollection() else confirmDelete = true }.takeIf {
                            collection.kind == OfflineCollectionKind.Album || collection.kind == OfflineCollectionKind.Playlist
                        }
                    )
                }
                item(key = "offline-collection-hero") { OfflineCollectionHero(collection) }
                item(key = "offline-collection-actions") {
                    PersonalCollectionActions(
                        tracks = tracks,
                        downloadedIds = downloadedIds,
                        selectionActive = selection.isActive,
                        playLabel = strings.play,
                        shuffleLabel = strings.shuffle,
                        downloadLabel = collectionStrings.downloadAll,
                        onPlay = { ordered, first ->
                            val files = ordered.mapNotNull { itemByTrack[it.id]?.download }
                            if (files.isEmpty()) viewModel.playFrom(ordered, first) else viewModel.playDownloads(files, shuffled = false)
                        },
                        onDownload = { viewModel.downloadOfflineCollection(collection) }
                    )
                }
                if (collection.missing.isNotEmpty()) {
                    personalCollectionOfflineItem(collection.items.size, collection.entries.size, pendingDownloads, collectionStrings)
                }
                itemsIndexed(
                    collection.entries,
                    key = { _, entry -> "offline-entry-${entry.item?.key ?: libraryTrackKey(entry.track)}" },
                    contentType = { _, _ -> "offline-entry" }
                ) { index, entry ->
                    val track = entry.track
                    val item = entry.item
                    val key = trackSelectionKey(track)
                    val playingId = item?.download?.trackId?.ifBlank { null } ?: track.id
                    val album = collection.kind == OfflineCollectionKind.Album
                    val shown = remember(entry, album) {
                        val base = item?.copy(track = track)?.displayTrack() ?: track
                        if (album) base.copy(album = "") else base
                    }
                    Row(modifier = Modifier.animateItem(), verticalAlignment = Alignment.CenterVertically) {
                        if (album) {
                            Text(
                                "${index + 1}",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                modifier = Modifier.width(28.dp)
                            )
                        }
                        LibraryTrackRow(
                            track = shown,
                            selected = selection.isSelected(key),
                            selectionActive = selection.isActive,
                            isCurrent = playingId == state.currentTrack?.id,
                            isPlaying = state.isPlaying && playingId == state.currentTrack?.id,
                            isFavorite = track.id in state.favoriteIds,
                            isDownloaded = item != null,
                            downloadProgress = if (item == null) downloadProgressFor(track, state) else null,
                            onClick = {
                                when {
                                    selection.isActive -> selection.toggle(key)
                                    item != null -> viewModel.playDownloaded(item.download, downloads)
                                    else -> viewModel.playFrom(listOf(track), track)
                                }
                            },
                            onLongClick = { selection.start(key) },
                            onFavorite = { viewModel.toggleFavorite(track) },
                            onDownload = { viewModel.exportTrack(track) },
                            onQueue = { viewModel.addToQueue(track) },
                            onAddToPlaylist = { playlistTargets = listOf(track) },
                            onDeleteDownload = item?.let { stored -> { onDelete(listOf(stored.download)) } },
                            modifier = Modifier.weight(1f).alpha(if (item == null) MISSING_TRACK_ALPHA else 1f)
                        )
                    }
                }
            }

            PersonalCollectionSelectionBar(
                selection = selection,
                selectableIds = selectableIds,
                selectedTracks = selectedTracks,
                onPlayNext = viewModel::playTracksNext,
                onAddToQueue = viewModel::addTracksToQueue,
                onAddToPlaylist = { playlistTargets = it },
                onFavorite = viewModel::toggleFavorites,
                onDownload = { viewModel.exportTracks(it, collection.title) }
            )
        }
    }

    PersonalCollectionPlaylistDialog(
        tracks = playlistTargets,
        state = state,
        onDismiss = { playlistTargets = emptyList() },
        onAdd = { viewModel.addTracksToPlaylist(it, playlistTargets) },
        onCreate = { viewModel.createPlaylistWithTracks(it, playlistTargets) },
        onComplete = {
            playlistTargets = emptyList()
            selection.exit()
        }
    )
    PersonalCollectionDeleteDownloadsDialog(
        visible = confirmDelete,
        downloads = deletable.map { it.download },
        cancelLabel = strings.cancel,
        deleteLabel = strings.delete,
        strings = collectionStrings,
        onDismiss = { confirmDelete = false },
        onConfirm = ::removeCollection
    )
}

@Composable
internal fun CloseWhenGone(present: Boolean, onGone: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(present) {
        if (shown && !present) onGone()
        shown = present
    }
}

@Composable
private fun OfflineCollectionTopBar(onClose: () -> Unit, onQueue: () -> Unit, onDelete: (() -> Unit)?) {
    val strings = LocalLevyraStrings.current
    val collectionStrings = LevyraPersonalCollectionCatalog.forCode(strings.code)
    var menuExpanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        LevyraBackButton(onClick = onClose, contentDescription = strings.back)
        Spacer(Modifier.weight(1f))
        Box {
            LevyraExpressiveIconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = strings.more)
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(
                    text = { Text(strings.addToQueue) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null) },
                    onClick = { menuExpanded = false; onQueue() }
                )
                if (onDelete != null) {
                    val danger = MaterialTheme.colorScheme.error
                    DropdownMenuItem(
                        text = { Text(collectionStrings.removeDownloads, color = danger) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = danger) },
                        onClick = { menuExpanded = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun OfflineCollectionHero(collection: OfflineCollection) {
    val strings = LocalLevyraStrings.current
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        OfflineCollectionCover(
            collection,
            if (collection.kind == OfflineCollectionKind.Artist) CircleShape else MaterialTheme.shapes.extraLarge,
            Modifier.size(208.dp)
        )
        Text(
            offlineCollectionTitle(collection, strings, offlineQueueCopy(strings.code)),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = colors.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp).widthIn(max = 520.dp).semantics { heading() }
        )
        if (collection.subtitle.isNotBlank()) {
            Text(
                collection.subtitle,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            collection.partialLabel.takeIf { collection.items.isEmpty() } ?: listOf(
                strings.formatTrackCount(collection.items.size),
                strings.formatLibraryDuration(collection.durationMs),
                strings.formatLibraryBytes(collection.sizeBytes)
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
