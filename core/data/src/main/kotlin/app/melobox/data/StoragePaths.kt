package app.melobox.data

/**
 * File locations that other parts of the build depend on. The backup rules in
 * app/src/main/res/xml exclude these paths; BackupRulesTest keeps them in sync.
 */
object StoragePaths {
    /** Directory for downloaded music inside app-specific storage on each volume. */
    const val MUSIC_DIR = "music"

    /** Name of the DataStore with Keystore-encrypted cloud keys. */
    const val CREDENTIALS_DATASTORE_NAME = "credentials"

    /**
     * Cover images of cloud tracks, one file per artwork row id, under noBackupFilesDir: never
     * backed up (they are re-read from the bucket), so the backup rules need no entry.
     */
    const val ARTWORK_DIR = "artwork"

    /** Where DataStore puts it, relative to filesDir. */
    const val CREDENTIALS_DATASTORE_PATH = "datastore/$CREDENTIALS_DATASTORE_NAME.preferences_pb"
}
