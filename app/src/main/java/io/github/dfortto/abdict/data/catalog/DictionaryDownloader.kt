// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.catalog

import io.github.dfortto.abdict.data.SafeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import kotlin.coroutines.coroutineContext

/**
 * Downloader HTTP robusto para catálogos e pacotes de dicionários (incluindo redirecionamentos
 * encadeados entre hosts diferentes no Hugging Face CDN, `freedict.org` e `reader-dict.com`).
 *
 * - Desativa redirecionamentos automáticos do [HttpURLConnection] e trata manualmente até 10
 *   redirecionamentos HTTP (`301`, `302`, `303`, `307`, `308`), resolvendo `Location` relativo ou
 *   absoluto via `URL(currentUrl, location)`.
 * - Envia `User-Agent: ABdict-Android` em todos os saltos.
 * - Lê `Content-Length` da resposta final `200 OK` para reportar progresso real de download.
 * - Registra a URL completa no Logcat em erros HTTP (`>= 400`) e lança mensagem limpa sem truncar.
 */
class DictionaryDownloader(
    private val connectionOpener: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) {

    suspend fun downloadText(
        urlString: String,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = DEFAULT_TEXT_READ_TIMEOUT_MS,
        acceptHeader: String = "*/*"
    ): String = withContext(Dispatchers.IO) {
        val connection = openConnectionFollowingRedirects(
            initialUrl = urlString,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            acceptHeader = acceptHeader
        )
        try {
            coroutineContext.ensureActive()
            connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun downloadToFile(
        downloadUrl: String,
        destinationFile: File,
        expectedSizeBytes: Long = 0L,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = DOWNLOAD_READ_TIMEOUT_MS,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): File = withContext(Dispatchers.IO) {
        val connection = openConnectionFollowingRedirects(
            initialUrl = downloadUrl,
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
            acceptHeader = "*/*"
        )
        try {
            // Lê o Content-Length da resposta final 200 OK após todos os redirecionamentos
            val contentLength = connection.contentLengthLong.takeIf { it > 0L } ?: expectedSizeBytes
            destinationFile.parentFile?.mkdirs()

            val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
            var totalRead = 0L
            var lastReportedBytes = 0L

            BufferedInputStream(connection.inputStream, DOWNLOAD_BUFFER_SIZE).use { input ->
                FileOutputStream(destinationFile).use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        totalRead += read
                        if (totalRead - lastReportedBytes >= PROGRESS_REPORT_STEP_BYTES ||
                            (contentLength > 0L && totalRead >= contentLength)
                        ) {
                            lastReportedBytes = totalRead
                            onProgress(totalRead, contentLength)
                        }
                    }
                }
            }

            onProgress(totalRead, if (contentLength > 0L) contentLength else totalRead)
            destinationFile
        } finally {
            connection.disconnect()
        }
    }

    internal suspend fun openConnectionFollowingRedirects(
        initialUrl: String,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = DOWNLOAD_READ_TIMEOUT_MS,
        acceptHeader: String = "*/*"
    ): HttpURLConnection {
        var currentUrl = initialUrl
        var redirects = 0

        while (redirects <= MAX_REDIRECTS) {
            coroutineContext.ensureActive()
            val parsedUrl = URL(currentUrl)
            val connection = connectionOpener(parsedUrl).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                // Segue redirecionamentos manualmente para suportar mudanças de host/CDN
                // (ex.: huggingface.co -> cdn-lfs / cas-bridge / xethub).
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", acceptHeader)
            }

            val code = connection.responseCode
            if (code in REDIRECT_CODES) {
                val location = connection.getHeaderField("Location")?.trim()
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    SafeLog.w("Download HTTP $code redirect sem cabeçalho Location para URL: $currentUrl")
                    throw IOException("HTTP $code redirect without Location header ($currentUrl)")
                }
                currentUrl = URL(parsedUrl, location).toString()
                redirects++
                continue
            }

            if (code >= 400 || code !in 200..299) {
                val reason = runCatching { connection.responseMessage?.trim().orEmpty() }.getOrDefault("")
                connection.disconnect()
                SafeLog.w(
                    "Falha HTTP $code${if (reason.isNotEmpty()) " ($reason)" else ""} " +
                        "ao baixar URL final: $currentUrl (origem: $initialUrl)"
                )
                val cleanMessage = buildString {
                    append("HTTP ").append(code)
                    if (reason.isNotEmpty()) {
                        append(" (").append(reason).append(')')
                    }
                    append(" — ").append(currentUrl)
                }
                throw IOException(cleanMessage)
            }

            return connection
        }

        SafeLog.w("Excedido limite de $MAX_REDIRECTS redirecionamentos para URL: $initialUrl (última: $currentUrl)")
        throw IOException("Too many redirects ($MAX_REDIRECTS) for $initialUrl")
    }

    companion object {
        const val USER_AGENT = "ABdict-Android"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val DEFAULT_TEXT_READ_TIMEOUT_MS = 20_000
        const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
        const val MAX_REDIRECTS = 10
        private const val DOWNLOAD_BUFFER_SIZE = 16 * 1024
        private const val PROGRESS_REPORT_STEP_BYTES = 48L * 1024L

        val REDIRECT_CODES: Set<Int> = setOf(
            HttpURLConnection.HTTP_MOVED_PERM, // 301
            HttpURLConnection.HTTP_MOVED_TEMP, // 302
            HttpURLConnection.HTTP_SEE_OTHER,  // 303
            307,
            308
        )
    }
}
