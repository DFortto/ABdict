// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.dfortto.abdict.DictionaryApplication
import io.github.dfortto.abdict.R
import io.github.dfortto.abdict.data.SafeLog
import io.github.dfortto.abdict.data.repository.DictionaryRepository
import io.github.dfortto.abdict.data.repository.ImportProgress
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import io.github.dfortto.abdict.ui.DictionaryViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch

/**
 * Worker em segundo plano (`WorkManager`) para importação e indexação FTS5 em streaming
 * (transações de 1.000 verbetes) tanto de arquivos escolhidos pelo usuário (`.bgl`, `.ld2`,
 * `.tar.bz2`, `.ifo`, `.tsv`, `.tsv.gz`) quanto do dicionário integrado em `assets/default_dict/`.
 */
class DictionaryImportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        ensureNotificationChannel()
        val isBuiltIn = inputData.getBoolean(KEY_IS_BUILTIN_MIGRATION, false)
        val contentText = if (isBuiltIn) {
            applicationContext.getString(R.string.builtin_dict_indexing_start)
        } else {
            applicationContext.getString(R.string.work_import_enqueued)
        }
        val notification = NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.work_notification_title))
            .setContentText(contentText)
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
    }

    override suspend fun doWork(): Result {
        val isBuiltIn = inputData.getBoolean(KEY_IS_BUILTIN_MIGRATION, false)
        return try {
            runImport()
        } catch (cancellation: CancellationException) {
            // Interrupção pelo sistema/usuário: o repositório já limpou os dados parciais.
            SafeLog.w("Importação interrompida (cancelada pelo WorkManager).")
            throw cancellation
        } catch (throwable: Throwable) {
            // Qualquer falha inesperada (inclusive fora do pipeline de importação) vira resultado
            // controlado com mensagem detalhada, nunca uma falha silenciosa sem diagnóstico.
            SafeLog.e("Falha inesperada no DictionaryImportWorker.", throwable)
            failureResult(throwable, isBuiltIn)
        }
    }

    private fun describe(throwable: Throwable): String {
        val detail = throwable.localizedMessage?.takeIf { it.isNotBlank() }
        val label = throwable.javaClass.simpleName.ifBlank { "Error" }
        return applicationContext.getString(
            R.string.work_import_error_generic,
            if (detail != null) "$label: $detail" else label
        )
    }

    private fun failureResult(throwable: Throwable, isBuiltIn: Boolean): Result {
        // Dicionário integrado: tenta novamente automaticamente (backoff do WorkManager) antes de desistir.
        if (isBuiltIn && runAttemptCount < MAX_BUILTIN_ATTEMPTS - 1) {
            return Result.retry()
        }
        return Result.failure(
            workDataOf(
                KEY_STATUS_MESSAGE to describe(throwable),
                KEY_IS_BUILTIN_MIGRATION to isBuiltIn
            )
        )
    }

    private suspend fun runImport(): Result {
        val assetPath = inputData.getString(KEY_ASSET_PATH)
        val uriString = inputData.getString(KEY_FILE_URI)
        val fileName = inputData.getString(KEY_FILE_NAME)
        val isBuiltIn = inputData.getBoolean(KEY_IS_BUILTIN_MIGRATION, false)

        if (fileName.isNullOrBlank() || (assetPath.isNullOrBlank() && uriString.isNullOrBlank())) {
            return Result.failure(
                workDataOf(
                    KEY_STATUS_MESSAGE to applicationContext.getString(R.string.work_import_error_open_uri),
                    KEY_IS_BUILTIN_MIGRATION to isBuiltIn
                )
            )
        }

        val app = applicationContext as DictionaryApplication
        val source: DictionaryInputSource = if (!assetPath.isNullOrBlank()) {
            DictionaryInputSource {
                applicationContext.assets.open(assetPath)
            }
        } else {
            val uri = Uri.parse(uriString!!)
            DictionaryInputSource {
                applicationContext.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException(
                        applicationContext.getString(R.string.work_import_error_open_uri)
                    )
            }
        }

        var failure: Throwable? = null
        var importedCount = 0
        var estimatedTotal = 0

        app.repository.importDictionary(
            fileName = fileName,
            source = source,
            batchSize = BATCH_SIZE_PER_TRANSACTION,
            replaceExistingByCode = isBuiltIn
        )
            .catch { throwable ->
                SafeLog.e("Erro durante a importação de '$fileName'.", throwable)
                failure = throwable
            }
            .collect { progress ->
                when (progress) {
                    ImportProgress.ReadingMetadata -> {
                        val msg = if (isBuiltIn) {
                            applicationContext.getString(R.string.builtin_dict_indexing_start)
                        } else {
                            applicationContext.getString(R.string.work_import_reading_metadata)
                        }
                        setProgress(
                            workDataOf(
                                KEY_STATUS_MESSAGE to msg,
                                KEY_IMPORTED_COUNT to 0,
                                KEY_TOTAL_ESTIMATED to 0,
                                KEY_IS_BUILTIN_MIGRATION to isBuiltIn
                            )
                        )
                    }

                    is ImportProgress.ImportingBatch -> {
                        importedCount = progress.importedEntries
                        estimatedTotal = progress.metadata.estimatedEntryCount ?: 0
                        val msg = if (isBuiltIn) {
                            if (estimatedTotal > 0) {
                                applicationContext.getString(
                                    R.string.builtin_dict_indexing_progress_total,
                                    importedCount,
                                    estimatedTotal
                                )
                            } else {
                                applicationContext.getString(
                                    R.string.builtin_dict_indexing_progress,
                                    importedCount
                                )
                            }
                        } else {
                            applicationContext.getString(
                                R.string.work_import_progress_batch,
                                progress.metadata.title,
                                importedCount
                            )
                        }
                        setProgress(
                            workDataOf(
                                KEY_STATUS_MESSAGE to msg,
                                KEY_IMPORTED_COUNT to importedCount,
                                KEY_TOTAL_ESTIMATED to estimatedTotal,
                                KEY_IS_BUILTIN_MIGRATION to isBuiltIn
                            )
                        )
                    }

                    ImportProgress.OptimizingFtsIndex -> {
                        val msg = if (isBuiltIn) {
                            applicationContext.getString(R.string.builtin_dict_indexing_optimizing)
                        } else {
                            applicationContext.getString(R.string.work_import_optimizing_fts)
                        }
                        setProgress(
                            workDataOf(
                                KEY_STATUS_MESSAGE to msg,
                                KEY_IMPORTED_COUNT to importedCount,
                                KEY_TOTAL_ESTIMATED to estimatedTotal,
                                KEY_IS_BUILTIN_MIGRATION to isBuiltIn
                            )
                        )
                    }

                    is ImportProgress.Completed -> {
                        importedCount = progress.totalEntries
                    }
                }
            }

        failure?.let { throwable ->
            return failureResult(throwable, isBuiltIn)
        }

        if (isBuiltIn) {
            if (importedCount <= 0) {
                runCatching { app.repository.deleteBuiltInDictionary() }
                return failureResult(
                    IllegalStateException("Built-in dictionary asset produced zero entries"),
                    isBuiltIn
                )
            }
            // A limpeza do dicionário legado nunca deve invalidar uma importação bem-sucedida.
            runCatching { app.repository.purgeLegacyStarterDictionaries() }
                .onFailure { SafeLog.w("Falha ao remover dicionário legado.", it) }
            DictionaryViewModel.markBuiltInDictionarySeeded(
                context = applicationContext,
                code = DictionaryRepository.BUILTIN_DICTIONARY_CODE
            )
        }

        val doneMessage = if (isBuiltIn) {
            applicationContext.getString(R.string.builtin_dict_indexing_completed, importedCount)
        } else {
            applicationContext.getString(R.string.work_import_completed, importedCount)
        }

        return Result.success(
            workDataOf(
                KEY_STATUS_MESSAGE to doneMessage,
                KEY_IMPORTED_COUNT to importedCount,
                KEY_TOTAL_ESTIMATED to estimatedTotal,
                KEY_IS_BUILTIN_MIGRATION to isBuiltIn
            )
        )
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                applicationContext.getString(R.string.work_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val KEY_FILE_URI = "key_file_uri"
        const val KEY_ASSET_PATH = "key_asset_path"
        const val KEY_FILE_NAME = "key_file_name"
        const val KEY_STATUS_MESSAGE = "key_status_message"
        const val KEY_IMPORTED_COUNT = "key_imported_count"
        const val KEY_TOTAL_ESTIMATED = "key_total_estimated"
        const val KEY_IS_BUILTIN_MIGRATION = "key_is_builtin_migration"

        const val UNIQUE_WORK_NAME = "dictionary_import_work"
        const val UNIQUE_BUILTIN_WORK_NAME = "abdict_builtin_dictionary_import"
        const val BATCH_SIZE_PER_TRANSACTION = 1_000
        private const val MAX_BUILTIN_ATTEMPTS = 3

        private const val NOTIFICATION_CHANNEL_ID = "dictionary_import_channel"
        private const val NOTIFICATION_ID = 1001

        fun buildRequest(uri: Uri, displayName: String): OneTimeWorkRequest {
            val data: Data = workDataOf(
                KEY_FILE_URI to uri.toString(),
                KEY_FILE_NAME to displayName,
                KEY_IS_BUILTIN_MIGRATION to false
            )
            return OneTimeWorkRequestBuilder<DictionaryImportWorker>()
                .setInputData(data)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        }

        fun buildBuiltInAssetRequest(
            assetPath: String = DictionaryRepository.BUILTIN_DICTIONARY_ASSET_PATH,
            displayName: String = DictionaryRepository.BUILTIN_DICTIONARY_FILE_NAME
        ): OneTimeWorkRequest {
            val data: Data = workDataOf(
                KEY_ASSET_PATH to assetPath,
                KEY_FILE_NAME to displayName,
                KEY_IS_BUILTIN_MIGRATION to true
            )
            return OneTimeWorkRequestBuilder<DictionaryImportWorker>()
                .setInputData(data)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        }
    }
}
