package app.melobox.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Every schema step. Each one is covered by MigrationTest against the exported schemas. */
object Migrations {

    /** v2: the cloud scanner remembers which bucket objects it has already read. */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `cloud_object` (`key` TEXT NOT NULL, `etag` TEXT NOT NULL, " +
                    "`size` INTEGER NOT NULL, `last_modified` INTEGER NOT NULL, `track_id` INTEGER, PRIMARY KEY(`key`))",
            )
        }
    }

    /** v3: the download queue. */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `download_task` (`track_id` INTEGER NOT NULL, `state` TEXT NOT NULL, " +
                    "`bytes_done` INTEGER NOT NULL, `bytes_total` INTEGER NOT NULL, `error` TEXT, `added_at` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`track_id`), FOREIGN KEY(`track_id`) REFERENCES `track`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
        }
    }

    /** v4: download quality and history (finished rows stay, state DONE). */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `download_task` ADD COLUMN `quality` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `download_task` ADD COLUMN `finished_at` INTEGER")
            db.execSQL("ALTER TABLE `download_task` ADD COLUMN `result_bytes` INTEGER")
            db.execSQL("ALTER TABLE `download_task` ADD COLUMN `result_format` TEXT")
        }
    }

    /** v5: "Don't like" next to Favorites. */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `track_user_data` ADD COLUMN `disliked` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `track_user_data` ADD COLUMN `disliked_changed_at` INTEGER NOT NULL DEFAULT 0")
        }
    }

    /** v6: internet radio — starred ("My stations") and recently played stations. */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `radio_station` (`uuid` TEXT NOT NULL, `name` TEXT NOT NULL, `url` TEXT NOT NULL, " +
                    "`codec` TEXT, `bitrate` INTEGER, `country` TEXT, `country_code` TEXT, `state` TEXT, `tags` TEXT, `favicon` TEXT, " +
                    "`hls` INTEGER NOT NULL, `starred` INTEGER NOT NULL, `starred_at` INTEGER NOT NULL, `played_at` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`uuid`))",
            )
        }
    }

    /** v7: tracks added from free-licence catalogs — licence, links, format. */
    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `catalog_track` (`track_id` INTEGER NOT NULL, `catalog_id` TEXT NOT NULL, `license_url` TEXT, " +
                    "`page_url` TEXT, `stream_url` TEXT NOT NULL, `download_url` TEXT, `artwork_url` TEXT, `format` TEXT NOT NULL, " +
                    "PRIMARY KEY(`track_id`), FOREIGN KEY(`track_id`) REFERENCES `track`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_catalog_track_catalog_id` ON `catalog_track` (`catalog_id`)")
        }
    }

    /** v8: playlists read from Melobox/collection.json in the cloud (read-only on the phone). */
    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `cloud_playlist` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `cloud_id` TEXT NOT NULL, " +
                    "`name` TEXT NOT NULL, `source` TEXT NOT NULL, `kind` TEXT, `position` INTEGER NOT NULL)",
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_cloud_playlist_cloud_id` ON `cloud_playlist` (`cloud_id`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `cloud_playlist_item` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `playlist_id` INTEGER NOT NULL, " +
                    "`position` INTEGER NOT NULL, `title` TEXT NOT NULL, `artist` TEXT, `album` TEXT, `duration_ms` INTEGER, `cloud_key` TEXT, " +
                    "FOREIGN KEY(`playlist_id`) REFERENCES `cloud_playlist`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_cloud_playlist_item_playlist_id_position` ON `cloud_playlist_item` (`playlist_id`, `position`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_cloud_playlist_item_cloud_key` ON `cloud_playlist_item` (`cloud_key`)")
        }
    }

    /**
     * v9: several storages in several collections. Cloud keys get the storage code in front
     * ("<storage>/<path>", see CloudKeys); what was there belongs to the one storage the phone
     * had, [CloudKeys.LEGACY]. Cloud playlists know their collection.
     */
    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val legacy = "'" + app.melobox.data.cloud.CloudKeys.LEGACY + "/'"
            db.execSQL("UPDATE track SET cloud_key = $legacy || cloud_key WHERE cloud_key IS NOT NULL")
            db.execSQL("UPDATE cloud_object SET `key` = $legacy || `key`")
            db.execSQL("UPDATE cloud_playlist_item SET cloud_key = $legacy || cloud_key WHERE cloud_key IS NOT NULL")
            db.execSQL("ALTER TABLE `cloud_playlist` ADD COLUMN `collection` TEXT NOT NULL DEFAULT ''")
            db.execSQL("UPDATE cloud_playlist SET collection = '${app.melobox.data.cloud.CloudKeys.LEGACY}'")
            db.execSQL("DROP INDEX IF EXISTS `index_cloud_playlist_cloud_id`")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_cloud_playlist_collection_cloud_id` ON `cloud_playlist` (`collection`, `cloud_id`)")
        }
    }

    val ALL = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
}
