package io.github.kaptanlimonata.iz.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Version 2 (v0.2) to 3: sleep sessions move to the general `sessions` table with the same ids and times,
 * built-in trackers get their key, mood entries lose the one-per-slot constraint, and the tables for
 * instant and passive records are created. Nothing is deleted except the emptied `sleep_sessions` table.
 * Table and index definitions are copied from the schema Room generated (schemas/.../3.json).
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `trackers` ADD COLUMN `builtinKey` TEXT")
        for ((type, key) in listOf("SLEEP" to "sleep", "LOCATION" to "location", "MOOD" to "mood")) {
            db.execSQL(
                "UPDATE `trackers` SET `builtinKey` = ? WHERE `id` = (SELECT MIN(`id`) FROM `trackers` WHERE `type` = ?)",
                arrayOf<Any>(key, type),
            )
        }

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `trackerId` INTEGER NOT NULL, " +
                "`startAt` INTEGER, `endAt` INTEGER, `flagged` INTEGER NOT NULL, `note` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "`source` TEXT NOT NULL DEFAULT 'manual', `externalId` TEXT, `text` TEXT NOT NULL DEFAULT '', `value` REAL, `photo` TEXT, " +
                "FOREIGN KEY(`trackerId`) REFERENCES `trackers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_trackerId` ON `sessions` (`trackerId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_startAt` ON `sessions` (`startAt`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_sessions_endAt` ON `sessions` (`endAt`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sessions_source_externalId` ON `sessions` (`source`, `externalId`)")
        db.execSQL(
            "INSERT INTO `sessions` (`id`, `trackerId`, `startAt`, `endAt`, `flagged`, `note`, `updatedAt`) " +
                "SELECT `id`, `trackerId`, `bedAt`, `wakeAt`, `flagged`, `note`, `updatedAt` FROM `sleep_sessions`"
        )
        // The table's indices (index_sleep_sessions_trackerId, _bedAt, _wakeAt) are dropped with it.
        db.execSQL("DROP TABLE `sleep_sessions`")

        db.execSQL("DROP INDEX IF EXISTS `index_mood_entries_trackerId_epochDay_slot`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_mood_entries_trackerId_epochDay` ON `mood_entries` (`trackerId`, `epochDay`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_mood_entries_at` ON `mood_entries` (`at`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `instant_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `trackerId` INTEGER NOT NULL, " +
                "`at` INTEGER NOT NULL, `value` REAL, `note` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`trackerId`) REFERENCES `trackers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_instant_entries_trackerId_at` ON `instant_entries` (`trackerId`, `at`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `passive_samples` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `trackerId` INTEGER NOT NULL, " +
                "`startUtc` INTEGER NOT NULL, `endUtc` INTEGER NOT NULL, `zoneOffsetMin` INTEGER NOT NULL, `value` REAL, `kind` TEXT NOT NULL, " +
                "`externalId` TEXT, `lat` REAL, `lng` REAL, " +
                "FOREIGN KEY(`trackerId`) REFERENCES `trackers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_passive_samples_trackerId_startUtc` ON `passive_samples` (`trackerId`, `startUtc`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `source_cursors` (`source` TEXT NOT NULL, `lastReadUtc` INTEGER, `token` TEXT, PRIMARY KEY(`source`))"
        )
    }
}

/**
 * Version 3 (v0.3) to 4: who added each record (`addedBy`, "user" for every existing row, "system" for Health
 * Connect sessions) and the empty tables of schema 4 (tracking.md section 7). Nothing is deleted or rewritten.
 * Definitions are copied from schemas/.../4.json. The single `profile` row is kept by the code (ProfileDao): Room
 * entities cannot carry the CHECK (id = 1) of tracking.md, and a migrated table must equal a freshly created one.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf("sessions", "mood_entries", "instant_entries", "day_entries", "location_days")) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `addedBy` TEXT NOT NULL DEFAULT 'user'")
        }
        db.execSQL("UPDATE `sessions` SET `addedBy` = 'system' WHERE `source` = 'health_connect'")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_foods` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `baseKey` TEXT, `hidden` INTEGER NOT NULL DEFAULT 0, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `kcalPer100g` REAL, `aliases` TEXT NOT NULL DEFAULT '', `unitsJson` TEXT NOT NULL, `addedBy` TEXT NOT NULL DEFAULT 'user', `updatedAt` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_user_foods_baseKey` ON `user_foods` (`baseKey`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `meal_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `foodKey` TEXT, `userFoodId` INTEGER, `name` TEXT NOT NULL, `unit` TEXT NOT NULL, `quantity` REAL NOT NULL, `grams` REAL, `kcal` REAL NOT NULL, `kcalPer100g` REAL, `gramsEdited` INTEGER NOT NULL DEFAULT 0, `catalogVersion` INTEGER, `note` TEXT, `addedBy` TEXT NOT NULL DEFAULT 'user', `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`sessionId`) REFERENCES `sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`userFoodId`) REFERENCES `user_foods`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_items_sessionId` ON `meal_items` (`sessionId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_items_userFoodId` ON `meal_items` (`userFoodId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `profile` (`id` INTEGER NOT NULL, `birthDate` INTEGER, `heightCm` REAL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `place_stays` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `trackerId` INTEGER NOT NULL, `startUtc` INTEGER NOT NULL, `endUtc` INTEGER NOT NULL, `zoneOffsetMin` INTEGER, `kind` TEXT NOT NULL, `provinceCode` TEXT, `province` TEXT, `districtCode` TEXT, `district` TEXT, `passedDistricts` TEXT, `source` TEXT NOT NULL, `externalId` TEXT, `addedBy` TEXT NOT NULL DEFAULT 'user', `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`trackerId`) REFERENCES `trackers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_place_stays_trackerId_startUtc` ON `place_stays` (`trackerId`, `startUtc`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_place_stays_source_externalId` ON `place_stays` (`source`, `externalId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `passive_overrides` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `trackerId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `epochDay` INTEGER, `externalId` TEXT, `value` REAL, `startAt` INTEGER, `endAt` INTEGER, `hidden` INTEGER NOT NULL DEFAULT 0, `note` TEXT, `addedBy` TEXT NOT NULL DEFAULT 'user', `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`trackerId`) REFERENCES `trackers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_passive_overrides_trackerId_kind_epochDay_externalId` ON `passive_overrides` (`trackerId`, `kind`, `epochDay`, `externalId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `bridge_log` (`requestId` TEXT NOT NULL, `appliedAt` INTEGER NOT NULL, `tableName` TEXT NOT NULL, `rowId` INTEGER, `result` TEXT NOT NULL, `message` TEXT, PRIMARY KEY(`requestId`))"
        )
    }
}
