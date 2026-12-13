package app.melobox.model

/**
 * Where a track's audio lives. The library is always split by source: MediaStore does not
 * index our own downloads, so those are tracked by the app itself.
 */
enum class TrackSource {
    /** A file on the device found by the system MediaStore. */
    MEDIASTORE,

    /** A file downloaded (and possibly transcoded) by Melobox into its own storage. */
    DOWNLOADED,

    /** An object in the user's R2 bucket that is not on the device. */
    CLOUD,

    /**
     * A track from a free-licence catalog (Jamendo, Internet Archive) the user added to the
     * library, not (or no longer) downloaded: it streams. Downloaded, it becomes [DOWNLOADED].
     */
    CATALOG,
}
