package app.melobox.data.cloud

/**
 * A cloud file in the library is "<storage code>/<path in the storage>": `track.cloud_key`,
 * `cloud_object.key` and `cloud_playlist_item.cloud_key` all hold it, so the same path in two
 * storages is two files. Storage codes are 8 characters of [a-z0-9] (no '/').
 */
object CloudKeys {
    /** The storage a phone was connected to before collections (schema v8 and older). */
    const val LEGACY = "legacy00"

    fun of(store: String, key: String) = "$store/$key"

    /** "" when [qualified] has no storage part. */
    fun store(qualified: String) = qualified.substringBefore('/', "")

    fun key(qualified: String) = qualified.substringAfter('/', qualified)
}
