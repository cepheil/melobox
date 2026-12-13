package app.melobox.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * The user's own data about a track, kept apart from [TrackEntity] on purpose: library sync
 * rewrites track rows wholesale and must never wipe it. Future per-track user data (play count,
 * last played) belongs here too.
 *
 * The app is the source of truth: values are never read from or written to file tags.
 */
@Entity(
    tableName = "track_user_data",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["track_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class TrackUserDataEntity(
    @PrimaryKey @ColumnInfo(name = "track_id") val trackId: Long,
    val favorite: Boolean = false,
    /** Epoch milliseconds when [favorite] last changed; orders the Favorites list. */
    @ColumnInfo(name = "favorite_changed_at") val favoriteChangedAt: Long,
    /**
     * "Don't like": left out of shuffle and "play all" (a track played directly still plays).
     * Never true together with [favorite]: marking one clears the other. Added in v5.
     */
    @ColumnInfo(defaultValue = "0") val disliked: Boolean = false,
    /** Epoch milliseconds when [disliked] last changed; orders the "Don't like" list. */
    @ColumnInfo(name = "disliked_changed_at", defaultValue = "0") val dislikedChangedAt: Long = 0,
)
