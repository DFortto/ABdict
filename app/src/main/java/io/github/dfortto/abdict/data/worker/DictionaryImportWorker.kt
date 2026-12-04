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
import io.github.dfortto.abdict.data.repository.ImportProgress
import io.github.dfortto.abdict.domain.parser.DictionaryInputSource
import kotlinx.coroutines.flow.catch

/**
 * Worker em segundo plano (`WorkManager`) para importação e indexação FTS5 de arquivos
 * de dicionário (`.bgl` / `.tsv`), utilizando exclusivamente recursos de string internacionalizados.
 */
class DictionaryImportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        ensureNotificationChannel()
        val notification = NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.work_notification_title))
            .setContentText(applicationContext.getString(R.string.work_import_enqueued))
            .setOngoing(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification)
    }

    override suspend fun doWork(): Result {
        val uriString = inputData.getString(KEY_FILE_URI)
        val fileName = inputData.getString(KEY_FILE_NAME)

        if (uriString.isNullOrBlank() || fileName.isNullOrBlank()) {
            return Result.failure(
                workDataOf(
                    KEY_STATUS_MESSAGE to applicationContext.getString(R.string.work_import_error_open_uri)
                )
            )
        }

        val uri = Uri.parse(uriString)
        val app = applicationContext as DictionaryApplication
        val source = DictionaryInputSource {
            applicationContext.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException(
                    applicationContext.getString(R.string.work_import_error_open_uri)
                )
        }

        var failureMessage: String? = null
        var importedCount = 0

        app.repository.importDictionary(
            fileName = fileName,
            source = source,
            batchSize = BATCH_SIZE_PER_TRANSACTION
        )
            .catch { throwable ->
                val detail = throwable.localizedMessage?.takeIf { it.isNotBlank() }
                failureMessage = if (detail != null) {
                    applicationContext.getString(R.string.work_import_error_generic, detail)
                } else {
                    applicationContext.getString(R.string.work_import_error_unknown)
                }
            }
            .collect { progress ->
                when (progress) {
                    ImportProgress.ReadingMetadata -> {
                        setProgress(
                            workDataOf(
                                KEY_STATUS_MESSAGE to applicationContext.getString(R.string.work_import_reading_metadata)
                            )
                        )
                    }

                    is ImportProgress.ImportingBatch -> {
                        importedCount = progress.importedEntries
                        setProgress(
                            workDataOf(
                                KEY_STATUS_MESSAGE to applicationContext.getString(
                                    R.string.work_import_progress_batch,
                                    progress.metadata.title,
                                    progress.importedEntries
                                )
                            )
                        )
                    }

                    ImportProgress.OptimizingFtsIndex -> {
                        setProgress(
                            workDataOf(
                                KEY_STATUS_MESSAGE to applicationContext.getString(R.string.work_import_optimizing_fts)
                            )
                        )
                    }

                    is ImportProgress.Completed -> {
                        importedCount = progress.totalEntries
                    }
                }
            }

        failureMessage?.let { errorMsg ->
            return Result.failure(workDataOf(KEY_STATUS_MESSAGE to errorMsg))
        }

        val doneMessage = applicationContext.getString(
            R.string.work_import_completed,
            importedCount
        )
        return Result.success(
            workDataOf(
                KEY_STATUS_MESSAGE to doneMessage,
                KEY_IMPORTED_COUNT to importedCount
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
        const val KEY_FILE_NAME = "key_file_name"
        const val KEY_STATUS_MESSAGE = "key_status_message"
        const val KEY_IMPORTED_COUNT = "key_imported_count"
        const val UNIQUE_WORK_NAME = "dictionary_import_work"
        const val BATCH_SIZE_PER_TRANSACTION = 1_000

        private const val NOTIFICATION_CHANNEL_ID = "dictionary_import_channel"
        private const val NOTIFICATION_ID = 1001

        fun buildRequest(uri: Uri, displayName: String): OneTimeWorkRequest {
            val data: Data = workDataOf(
                KEY_FILE_URI to uri.toString(),
                KEY_FILE_NAME to displayName
            )
            return OneTimeWorkRequestBuilder<DictionaryImportWorker>()
                .setInputData(data)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        }
    }
}
