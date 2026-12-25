package com.luc4n3x.levyra.data.local

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import com.luc4n3x.levyra.data.TrackPayloadCodec
import com.luc4n3x.levyra.domain.SavedOfflineCollection
import com.luc4n3x.levyra.domain.batchDownloadKindOf
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "offline_collections")
data class OfflineCollectionEntity(
    @PrimaryKey val collectionKey: String,
    val kind: String,
    val title: String,
    val artworkUrl: String,
    val savedAt: Long
)

@Entity(
    tableName = "offline_collection_tracks",
    primaryKeys = ["collectionKey", "position"],
    foreignKeys = [
        ForeignKey(
            entity = OfflineCollectionEntity::class,
            parentColumns = ["collectionKey"],
            childColumns = ["collectionKey"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["trackId"])]
)
data class OfflineCollectionTrackEntity(
    val collectionKey: String,
    val position: Int,
    val trackId: String,
    val payload: String
)

data class OfflineCollectionRow(
    @Embedded val collection: OfflineCollectionEntity,
    @Relation(parentColumn = "collectionKey", entityColumn = "collectionKey")
    val tracks: List<OfflineCollectionTrackEntity>
) {
    fun toSavedCollection(): SavedOfflineCollection = SavedOfflineCollection(
        key = collection.collectionKey,
        kind = batchDownloadKindOf(collection.kind),
        title = collection.title,
        artworkUrl = collection.artworkUrl,
        savedAt = collection.savedAt,
        tracks = tracks.sortedBy { it.position }.mapNotNull { TrackPayloadCodec.decode(it.payload) }
    )
}

@Dao
interface OfflineCollectionsDao {
    @Transaction
    @Query("SELECT * FROM offline_collections ORDER BY savedAt DESC")
    fun observeAll(): Flow<List<OfflineCollectionRow>>

    @Transaction
    @Query("SELECT * FROM offline_collections ORDER BY savedAt DESC")
    suspend fun all(): List<OfflineCollectionRow>

    @Insert
    suspend fun insert(collection: OfflineCollectionEntity)

    @Insert
    suspend fun insertTracks(tracks: List<OfflineCollectionTrackEntity>)

    @Query("DELETE FROM offline_collections WHERE collectionKey = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM offline_collections")
    suspend fun clear()

    @Query(
        """
        DELETE FROM offline_collections
        WHERE collectionKey IN (:keys)
          AND collectionKey NOT IN (
            SELECT batchKey FROM offline_download_tasks
            WHERE state IN ('QUEUED','RUNNING','PAUSED','RETRYING','FAILED')
          )
          AND collectionKey NOT IN (
            SELECT t.collectionKey FROM offline_collection_tracks AS t
            INNER JOIN downloaded_tracks AS d ON d.trackId = t.trackId
          )
        """
    )
    suspend fun forgetWithoutDownloads(keys: List<String>)

    @Query("SELECT DISTINCT collectionKey FROM offline_collection_tracks WHERE trackId IN (:trackIds)")
    suspend fun keysContaining(trackIds: List<String>): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM offline_collections WHERE collectionKey = :key)")
    suspend fun exists(key: String): Boolean

    @Transaction
    suspend fun replaceAll(collections: List<SavedOfflineCollection>) {
        clear()
        collections.forEach { replace(it) }
    }

    @Transaction
    suspend fun replace(collection: SavedOfflineCollection) {
        delete(collection.key)
        insert(
            OfflineCollectionEntity(
                collectionKey = collection.key,
                kind = collection.kind.name,
                title = collection.title,
                artworkUrl = collection.artworkUrl,
                savedAt = collection.savedAt
            )
        )
        insertTracks(
            collection.tracks.mapIndexed { index, track ->
                OfflineCollectionTrackEntity(
                    collectionKey = collection.key,
                    position = index,
                    trackId = track.id,
                    payload = TrackPayloadCodec.encode(track.copy(streamUrl = "", videoStreamUrl = ""))
                )
            }
        )
    }
}
