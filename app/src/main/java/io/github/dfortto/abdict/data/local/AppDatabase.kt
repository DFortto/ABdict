// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.local

import android.content.Context
import androidx.room3.AutoMigration
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import io.github.dfortto.abdict.data.local.dao.DictionaryDao
import io.github.dfortto.abdict.data.local.dao.SavedWordDao
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryEntity
import io.github.dfortto.abdict.data.local.entity.DictionaryEntryFtsEntity
import io.github.dfortto.abdict.data.local.entity.SavedWordEntity
import kotlinx.coroutines.Dispatchers

@Database(
    entities = [
        DictionaryEntity::class,
        DictionaryEntryEntity::class,
        DictionaryEntryFtsEntity::class,
        SavedWordEntity::class
    ],
    version = 7,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3)
    ]
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun dictionaryDao(): DictionaryDao

    abstract fun savedWordDao(): SavedWordDao

    companion object {
        private const val DATABASE_NAME = "dictionaries_fts5.db"

        /**
         * Migração segura da versão 3 para 4: adiciona a coluna `display_order` sem apagar
         * nenhum dicionário existente e inicializa a ordem sequencial (`0, 1, 2...`).
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "ALTER TABLE dictionaries ADD COLUMN display_order INTEGER NOT NULL DEFAULT 0"
                )
                connection.execSQL(
                    """
                    UPDATE dictionaries
                    SET display_order = (
                        SELECT COUNT(*)
                        FROM dictionaries AS d2
                        WHERE d2.title < dictionaries.title
                           OR (d2.title = dictionaries.title AND d2.id < dictionaries.id)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Migração segura da versão 4 para 5: adiciona a coluna `highlight_color` à tabela
         * `saved_words` com valor padrão `'NONE'`, preservando todas as palavras salvas e dicionários.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "ALTER TABLE saved_words ADD COLUMN highlight_color TEXT NOT NULL DEFAULT 'NONE'"
                )
            }
        }

        /**
         * Migração segura da versão 5 para 6: adiciona a coluna `is_enabled` à tabela
         * `dictionaries` com valor padrão `1` (habilitado), preservando todos os dicionários e `display_order`.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "ALTER TABLE dictionaries ADD COLUMN is_enabled INTEGER NOT NULL DEFAULT 1"
                )
            }
        }

        /**
         * Migração segura da versão 6 para 7: vincula estritamente cada favorito em `saved_words`
         * ao `dictionary_id` com índice único composto `(word, dictionary_id)`, resolvendo o
         * `dictionary_id` real a partir de `dictionaries` e preservando todos os registros legados
         * (usando `-id` quando o dicionário de origem já foi removido, evitando perda de dados).
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_words_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `word` TEXT NOT NULL,
                        `dictionary_id` INTEGER NOT NULL DEFAULT 0,
                        `dictionary_title` TEXT NOT NULL,
                        `phonetic` TEXT,
                        `part_of_speech` TEXT,
                        `definition_summary` TEXT NOT NULL,
                        `saved_at` INTEGER NOT NULL,
                        `highlight_color` TEXT NOT NULL DEFAULT 'NONE'
                    )
                    """.trimIndent()
                )
                connection.execSQL(
                    """
                    INSERT OR REPLACE INTO `saved_words_new` (
                        `id`, `word`, `dictionary_id`, `dictionary_title`,
                        `phonetic`, `part_of_speech`, `definition_summary`,
                        `saved_at`, `highlight_color`
                    )
                    SELECT
                        sw.`id`,
                        sw.`word`,
                        COALESCE(
                            (SELECT d.`id` FROM `dictionaries` AS d WHERE d.`title` = sw.`dictionary_title` ORDER BY d.`id` ASC LIMIT 1),
                            -sw.`id`
                        ),
                        sw.`dictionary_title`,
                        sw.`phonetic`,
                        sw.`part_of_speech`,
                        sw.`definition_summary`,
                        sw.`saved_at`,
                        sw.`highlight_color`
                    FROM `saved_words` AS sw
                    """.trimIndent()
                )
                connection.execSQL("DROP TABLE `saved_words`")
                connection.execSQL("ALTER TABLE `saved_words_new` RENAME TO `saved_words`")
                connection.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_saved_words_word_dictionary_id` ON `saved_words` (`word`, `dictionary_id`)"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_saved_words_saved_at` ON `saved_words` (`saved_at`)"
                )
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: buildDatabase(context.applicationContext).also { instance = it }
            }
        }

        private fun buildDatabase(appContext: Context): AppDatabase {
            val dbFile = appContext.getDatabasePath(DATABASE_NAME)
            return Room.databaseBuilder<AppDatabase>(
                context = appContext,
                name = dbFile.absolutePath
            )
                .setDriver(BundledSQLiteDriver())
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
        }
    }
}
