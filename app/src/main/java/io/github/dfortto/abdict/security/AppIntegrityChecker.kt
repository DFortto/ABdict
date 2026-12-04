// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.security

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import io.github.dfortto.abdict.BuildConfig
import java.security.MessageDigest

/**
 * Origem de instalação identificada via [PackageManager].
 */
enum class InstallOrigin {
    GOOGLE_PLAY,
    F_DROID,
    LOCAL_OR_SIDELOAD
}

/**
 * Resultado da verificação de assinatura criptográfica do APK.
 */
enum class SignatureIntegrity {
    UNCONFIGURED,
    DEBUG_BUILD,
    OFFICIAL_MATCH,
    MISMATCH
}

data class AppIntegrityStatus(
    val installOrigin: InstallOrigin,
    val installerPackage: String?,
    val signatureIntegrity: SignatureIntegrity,
    val currentCertSha256: String?
)

/**
 * Verificador de autenticidade e origem de instalação do **ABdict**.
 *
 * - Consulta `packageManager.getInstallSourceInfo(packageName)` no Android 11+ (API 30+)
 *   com fallback para `getInstallerPackageName` nas APIs 26–29.
 * - Valida opcionalmente o fingerprint SHA-256 do certificado de assinatura contra
 *   [OFFICIAL_RELEASE_SHA256] quando uma keystore de release (`.jks`) estiver vinculada.
 */
object AppIntegrityChecker {

    /**
     * Fingerprint SHA-256 (em hexadecimal maiúsculo separado por `:` ou contínuo) do certificado
     * oficial de release (`.jks`). Deixe vazio enquanto nenhuma keystore `.jks` estiver configurada no projeto.
     */
    const val OFFICIAL_RELEASE_SHA256: String = ""

    private const val INSTALLER_GOOGLE_PLAY = "com.android.vending"
    private val INSTALLERS_FDROID = setOf(
        "org.fdroid.fdroid",
        "org.fdroid.fdroid.privileged"
    )

    fun inspect(context: Context): AppIntegrityStatus {
        val installerPkg = resolveInstallerPackageName(context)
        val origin = classifyInstaller(installerPkg)
        val currentSha256 = extractSigningCertSha256(context)
        val sigStatus = evaluateSignature(currentSha256)

        return AppIntegrityStatus(
            installOrigin = origin,
            installerPackage = installerPkg,
            signatureIntegrity = sigStatus,
            currentCertSha256 = currentSha256
        )
    }

    fun resolveInstallerPackageName(context: Context): String? {
        val pm = context.packageManager
        val pkgName = context.packageName
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sourceInfo = pm.getInstallSourceInfo(pkgName)
                sourceInfo.installingPackageName ?: sourceInfo.initiatingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(pkgName)
            }
        }.getOrNull()
    }

    internal fun classifyInstaller(installerPackage: String?): InstallOrigin {
        val normalized = installerPackage?.trim().orEmpty()
        return when {
            normalized == INSTALLER_GOOGLE_PLAY -> InstallOrigin.GOOGLE_PLAY
            normalized in INSTALLERS_FDROID -> InstallOrigin.F_DROID
            else -> InstallOrigin.LOCAL_OR_SIDELOAD
        }
    }

    internal fun evaluateSignature(
        currentCertSha256: String?,
        expectedReleaseSha256: String = OFFICIAL_RELEASE_SHA256,
        isDebugBuild: Boolean = BuildConfig.DEBUG
    ): SignatureIntegrity {
        if (isDebugBuild) return SignatureIntegrity.DEBUG_BUILD
        val normalizedExpected = normalizeHex(expectedReleaseSha256)
        if (normalizedExpected.isEmpty()) return SignatureIntegrity.UNCONFIGURED
        val normalizedCurrent = normalizeHex(currentCertSha256.orEmpty())
        return if (normalizedCurrent.isNotEmpty() && normalizedCurrent.equals(normalizedExpected, ignoreCase = true)) {
            SignatureIntegrity.OFFICIAL_MATCH
        } else {
            SignatureIntegrity.MISMATCH
        }
    }

    private fun extractSigningCertSha256(context: Context): String? {
        val pm = context.packageManager
        val pkgName = context.packageName
        return runCatching {
            val signature: Signature? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pkgInfo = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = pkgInfo.signingInfo
                if (signingInfo != null) {
                    if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners.firstOrNull()
                    } else {
                        signingInfo.signingCertificateHistory.firstOrNull()
                    }
                } else {
                    null
                }
            } else {
                @Suppress("DEPRECATION")
                val pkgInfo = pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                pkgInfo.signatures?.firstOrNull()
            }

            signature?.toByteArray()?.let(::sha256HexColonSeparated)
        }.getOrNull()
    }

    internal fun sha256HexColonSeparated(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(separator = ":") { b ->
            "%02X".format(b.toInt() and 0xFF)
        }
    }

    private fun normalizeHex(value: String): String =
        value.replace(":", "").replace(" ", "").trim().uppercase()
}
