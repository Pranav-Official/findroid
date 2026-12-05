package dev.jdtech.jellyfin.database

import androidx.room3.AutoMigration
import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.DeleteTable
import androidx.room3.RoomDatabase
import androidx.room3.migration.AutoMigrationSpec
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import dev.jdtech.jellyfin.models.FindroidEpisodeDto
import dev.jdtech.jellyfin.models.FindroidMediaStreamDto
import dev.jdtech.jellyfin.models.FindroidMovieDto
import dev.jdtech.jellyfin.models.FindroidSeasonDto
import dev.jdtech.jellyfin.models.FindroidSegmentDto
import dev.jdtech.jellyfin.models.FindroidShowDto
import dev.jdtech.jellyfin.models.FindroidSourceDto
import dev.jdtech.jellyfin.models.FindroidTrickplayInfoDto
import dev.jdtech.jellyfin.models.FindroidUserDataDto
import dev.jdtech.jellyfin.models.Server
import dev.jdtech.jellyfin.models.ServerAddress
import dev.jdtech.jellyfin.models.User

@Database(
    entities =
        [
            Server::class,
            ServerAddress::class,
            User::class,
            FindroidMovieDto::class,
            FindroidShowDto::class,
            FindroidSeasonDto::class,
            FindroidEpisodeDto::class,
            FindroidSourceDto::class,
            FindroidMediaStreamDto::class,
            FindroidUserDataDto::class,
            FindroidTrickplayInfoDto::class,
            FindroidSegmentDto::class,
        ],
    version = 10,
    autoMigrations =
        [
            AutoMigration(from = 2, to = 3),
            AutoMigration(from = 3, to = 4),
            AutoMigration(from = 4, to = 5, spec = ServerDatabase.TrickplayMigration::class),
            AutoMigration(from = 5, to = 6, spec = ServerDatabase.IntrosMigration::class),
            AutoMigration(from = 7, to = 8),
            AutoMigration(from = 8, to = 9, spec = ServerDatabase.ServerAddressesMigration::class),
        ],
)
@ColumnTypeConverters(Converters::class)
abstract class ServerDatabase : RoomDatabase() {
    abstract fun getServerDatabaseDao(): ServerDatabaseDao

    @DeleteTable(tableName = "trickPlayManifests") class TrickplayMigration : AutoMigrationSpec

    @DeleteTable(tableName = "intros") class IntrosMigration : AutoMigrationSpec

    class ServerAddressesMigration : AutoMigrationSpec {
        override suspend fun onPostMigrate(connection: SQLiteConnection) {
            connection.execSQL(
                """
                UPDATE servers
                SET currentServerAddressId = (
                    SELECT id FROM serverAddresses WHERE serverId = servers.id ORDER BY rowid LIMIT 1
                )
                WHERE NOT EXISTS (
                    SELECT 1 FROM serverAddresses
                    WHERE id = servers.currentServerAddressId AND serverId = servers.id
                )
                """
                    .trimIndent(),
            )
        }
    }
}

val MIGRATION_6_7 =
    object : Migration(startVersion = 6, endVersion = 7) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("DROP TABLE segments")
            connection.execSQL(
                "CREATE TABLE segments (`itemId` TEXT NOT NULL, `type` TEXT NOT NULL, `startTicks` INTEGER NOT NULL, `endTicks` INTEGER NOT NULL, PRIMARY KEY(`itemId`, `type`), FOREIGN KEY(`itemId`) REFERENCES `episodes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            )
        }
    }

val MIGRATION_9_10 =
    object : Migration(startVersion = 9, endVersion = 10) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_sources_itemId` ON `sources` (`itemId`)")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_sources_downloadId` ON `sources` (`downloadId`)")
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_mediastreams_sourceId` ON `mediastreams` (`sourceId`)",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_mediastreams_downloadId` ON `mediastreams` (`downloadId`)",
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_movies_serverId` ON `movies` (`serverId`)")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_shows_serverId` ON `shows` (`serverId`)")
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_episodes_serverId` ON `episodes` (`serverId`)",
            )
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_userdata_itemId` ON `userdata` (`itemId`)")
        }
    }
