package app.melobox.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.melobox.model.TrackSource

fun inMemoryDatabase(): MeloboxDatabase =
    Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MeloboxDatabase::class.java)
        .allowMainThreadQueries()
        .build()

private var nextMediaStoreId = 1L

fun track(
    title: String,
    artist: String? = null,
    album: String? = null,
    albumArtist: String? = null,
    trackNumber: Int? = null,
    discNumber: Int? = null,
    available: Boolean = true,
) = TrackEntity(
    source = TrackSource.MEDIASTORE,
    mediaStoreId = nextMediaStoreId++,
    title = title,
    artist = artist,
    albumArtist = albumArtist,
    album = album,
    trackNumber = trackNumber,
    discNumber = discNumber,
    durationMs = 180_000,
    dateAdded = 0,
    dateModified = 0,
    available = available,
)
