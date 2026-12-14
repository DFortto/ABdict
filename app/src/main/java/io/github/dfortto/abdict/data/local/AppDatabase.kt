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
    version = 6,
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
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
        }
    }
}
