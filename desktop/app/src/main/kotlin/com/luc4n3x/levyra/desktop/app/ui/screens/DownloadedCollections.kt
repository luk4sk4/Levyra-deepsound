package com.luc4n3x.levyra.desktop.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.luc4n3x.levyra.desktop.app.ui.components.Artwork
import com.luc4n3x.levyra.desktop.app.ui.components.ArtworkHeaderBackdrop
import com.luc4n3x.levyra.desktop.app.ui.components.CollectionCard
import com.luc4n3x.levyra.desktop.app.ui.components.ShelfRow
import com.luc4n3x.levyra.desktop.app.ui.i18n.LocalStrings
import com.luc4n3x.levyra.desktop.core.model.CollectionKind
import com.luc4n3x.levyra.desktop.core.model.CollectionRef
import com.luc4n3x.levyra.desktop.core.model.Track
import com.luc4n3x.levyra.desktop.core.storage.DownloadCollection
import com.luc4n3x.levyra.desktop.core.storage.DownloadData
import com.luc4n3x.levyra.desktop.core.storage.LocalPlaylist
import com.luc4n3x.levyra.ui.i18n.LevyraStrings

internal fun LocalPlaylist.downloadRef() = CollectionRef(
    id = "local-playlist:$id",
    title = name,
    artworkUrl = artworkUrl,
    url = "",
    kind = CollectionKind.PLAYLIST
)

private fun DownloadData.playableIn(collection: DownloadCollection): List<Track> =
    recordsOf(collection).filter { it.isPlayable }.map { it.playableTrack() }

internal fun DownloadData.summaryOf(collection: DownloadCollection, strings: LevyraStrings): String {
    val ready = playableIn(collection).size
    val count = if (ready < collection.tracks.size) "$ready/${collection.tracks.size}" else strings.formatTrackCount(ready)
    return listOf(count, collection.ref.subtitle).filter(String::isNotBlank).joinToString(" · ")
}

internal fun LazyListScope.downloadCollectionShelves(
    downloads: DownloadData,
    strings: LevyraStrings,
    onOpen: (DownloadCollection) -> Unit
) {
    val (playlists, albums) = downloads.collections.partition { it.ref.kind == CollectionKind.PLAYLIST }
    listOf(strings.albumsPlain to albums, strings.playlists to playlists).forEach { (title, shelf) ->
        if (shelf.isEmpty()) return@forEach
        item(key = "download-shelf-title-$title") {
            Box(Modifier.padding(top = 12.dp, bottom = 10.dp)) { LibrarySectionTitle(title.replaceFirstChar { it.uppercase() }) }
        }
        item(key = "download-shelf-$title") {
            ShelfRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                items(shelf, key = { it.ref.id }) { collection ->
                    CollectionCard(
                        ref = collection.ref.copy(subtitle = downloads.summaryOf(collection, strings)),
                        onClick = { onOpen(collection) },
                        modifier = Modifier.width(168.dp)
                    )
                }
            }
        }
    }
    if (downloads.collections.isNotEmpty()) {
        item(key = "download-songs-title") {
            Box(Modifier.padding(top = 8.dp, bottom = 10.dp)) { LibrarySectionTitle(strings.songs) }
        }
    }
}

@Composable
internal fun DownloadCollectionHero(
    collection: DownloadCollection,
    downloads: DownloadData,
    onPlay: (List<Track>) -> Unit,
    onDownloadMissing: () -> Unit,
    onDelete: () -> Unit
) {
    val strings = LocalStrings.current
    val shared = remember(strings.languageCode) { LevyraStrings.forCode(strings.languageCode) }
    val playable = remember(downloads, collection) { downloads.playableIn(collection) }
    val pending = remember(downloads, collection) { downloads.recordsOf(collection).any { it.isActive } }
    var confirming by remember(collection.ref.id) { mutableStateOf(false) }
    ArtworkHeaderBackdrop(collection.ref.artworkUrl, Modifier.padding(bottom = 16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Artwork(url = collection.ref.artworkUrl, modifier = Modifier.size(160.dp), cornerRadius = 16.dp, iconSize = 40.dp)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    collection.ref.title,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    downloads.summaryOf(collection, shared),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onPlay(playable) }, enabled = playable.isNotEmpty()) { Text(strings.playAll) }
                    OutlinedButton(onClick = { onPlay(playable.shuffled()) }, enabled = playable.size > 1) { Text(strings.shufflePlay) }
                    if (playable.size < collection.tracks.size && !pending) {
                        OutlinedButton(onClick = onDownloadMissing) { Text(strings.downloadAction) }
                    }
                    TextButton(onClick = { confirming = true }) { Text(shared.deleteDownload, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(shared.deleteDownload) },
            text = { Text("${collection.ref.title} · ${shared.formatTrackCount(downloads.exclusiveRecordsOf(collection).size)}") },
            confirmButton = {
                Button(onClick = { confirming = false; onDelete() }) { Text(strings.downloadRemove) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(strings.downloadCancel) }
            }
        )
    }
}
