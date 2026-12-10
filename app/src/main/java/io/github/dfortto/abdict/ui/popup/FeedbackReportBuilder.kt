// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.popup

import android.content.Context
import android.os.Build
import io.github.dfortto.abdict.BuildConfig
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Snapshot estritamente técnico e não sensível do aplicativo e do aparelho.
 * Nunca inclui histórico de buscas, favoritos ou nomes/títulos de dicionários pessoais.
 */
data class FeedbackDiagnosticInfo(
    val versionName: String,
    val versionCode: Int,
    val androidRelease: String,
    val androidSdkInt: Int,
    val deviceManufacturer: String,
    val deviceModel: String,
    val appLanguageTag: String,
    val importedDictionariesCount: Int,
    val totalActiveDictionariesCount: Int
)

/**
 * Construtor 100% offline de templates e URIs (`https://` do GitHub Issues e `mailto:`) para
 * relato de bugs e envio de feedback sem coleta automática nem exposição de dados pessoais.
 */
object FeedbackReportBuilder {

    /**
     * E-mail público de suporte para abertura do cliente de e-mail (`mailto:`).
     * Pode ser preenchido diretamente aqui ou via propriedade `supportEmail` no `keystore.properties` (`BuildConfig.SUPPORT_EMAIL`).
     */
    const val SUPPORT_EMAIL: String = ""

    const val GITHUB_NEW_ISSUE_BASE_URL: String = "https://github.com/DFortto/ABdict/issues/new"

    private val BUILTIN_DICTIONARY_CODES = setOf(
        "oewn_2025_en",
        "english_basic_pd",
        "lexico_pt_br"
    )

    fun resolveSupportEmail(): String =
        BuildConfig.SUPPORT_EMAIL.trim().ifEmpty { SUPPORT_EMAIL.trim() }

    fun collectDiagnostics(
        context: Context,
        dictionaries: List<DictionaryEntity>
    ): FeedbackDiagnosticInfo {
        val configuration = context.resources.configuration
        val locale: Locale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            configuration.locales[0] ?: Locale.getDefault()
        } else {
            @Suppress("DEPRECATION")
            configuration.locale ?: Locale.getDefault()
        }

        val userImportedCount = dictionaries.count { it.code !in BUILTIN_DICTIONARY_CODES }

        return FeedbackDiagnosticInfo(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            androidRelease = Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } ?: "Unknown",
            androidSdkInt = Build.VERSION.SDK_INT,
            deviceManufacturer = Build.MANUFACTURER?.trim().orEmpty().ifEmpty { "Unknown" },
            deviceModel = Build.MODEL?.trim().orEmpty().ifEmpty { "Unknown" },
            appLanguageTag = locale.toLanguageTag().ifBlank { "und" },
            importedDictionariesCount = userImportedCount,
            totalActiveDictionariesCount = dictionaries.size
        )
    }

    fun formatDeviceName(manufacturer: String, model: String): String {
        val cleanManufacturer = manufacturer.trim()
        val cleanModel = model.trim()
        return when {
            cleanManufacturer.isEmpty() -> cleanModel.ifEmpty { "Unknown" }
            cleanModel.isEmpty() -> cleanManufacturer
            cleanModel.startsWith(cleanManufacturer, ignoreCase = true) -> cleanModel
            else -> "$cleanManufacturer $cleanModel"
        }
    }

    fun buildDeviceInfoBlock(info: FeedbackDiagnosticInfo): String {
        val deviceName = formatDeviceName(info.deviceManufacturer, info.deviceModel)
        return buildString {
            appendLine("- App version: ${info.versionName} (${info.versionCode})")
            appendLine("- Android: ${info.androidRelease} (API ${info.androidSdkInt})")
            appendLine("- Device: $deviceName")
            appendLine("- App language: ${info.appLanguageTag}")
            append("- Imported dictionaries: ${info.importedDictionariesCount} (active: ${info.totalActiveDictionariesCount})")
        }
    }

    fun buildReportTemplate(info: FeedbackDiagnosticInfo): String {
        return buildString {
            appendLine("### What happened? / O que aconteceu?")
            appendLine("(Describe the issue or suggestion / Descreva o erro ou sugestão)")
            appendLine()
            appendLine()
            appendLine("### Steps to reproduce / Passos para reproduzir")
            appendLine("1. ")
            appendLine("2. ")
            appendLine()
            appendLine("### Technical Info (non-sensitive)")
            append(buildDeviceInfoBlock(info))
        }
    }

    fun buildEmailSubject(info: FeedbackDiagnosticInfo): String =
        "[ABdict Bug Report] v${info.versionName}"

    fun buildGitHubIssueTitle(info: FeedbackDiagnosticInfo): String =
        "[Bug / Feedback] v${info.versionName}: "

    fun buildGitHubIssueUrl(info: FeedbackDiagnosticInfo): String {
        val encodedTitle = encodeUrlParam(buildGitHubIssueTitle(info))
        val encodedBody = encodeUrlParam(buildReportTemplate(info))
        return "$GITHUB_NEW_ISSUE_BASE_URL?title=$encodedTitle&body=$encodedBody"
    }

    fun buildMailtoUriString(
        info: FeedbackDiagnosticInfo,
        recipientEmail: String = resolveSupportEmail()
    ): String {
        val cleanRecipient = recipientEmail.trim()
        val encodedRecipient = if (cleanRecipient.isNotEmpty()) {
            encodeUrlParam(cleanRecipient)
        } else {
            ""
        }
        val encodedSubject = encodeUrlParam(buildEmailSubject(info))
        val encodedBody = encodeUrlParam(buildReportTemplate(info))
        return "mailto:$encodedRecipient?subject=$encodedSubject&body=$encodedBody"
    }

    internal fun encodeUrlParam(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
