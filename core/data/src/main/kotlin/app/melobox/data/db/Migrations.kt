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

    val ALL = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
}
