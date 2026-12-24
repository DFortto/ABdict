// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.ui.popup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.dfortto.abdict.R
import io.github.dfortto.abdict.data.local.entity.DictionaryEntity
import io.github.dfortto.abdict.feature.copy.CopyAutoLookupFeatureProvider
import kotlinx.coroutines.delay

/**
 * Diálogo Material 3 para relato de bugs e feedback 100% offline.
 * Nenhum dado é enviado automaticamente: a ação escolhida apenas abre o navegador externo,
 * o cliente de e-mail ou copia os metadados técnicos não sensíveis para a área de transferência.
 */
@Composable
fun AbdictFeedbackDialog(
    dictionaries: List<DictionaryEntity>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val previewLabel = stringResource(R.string.feedback_preview_label)
    val infoCopiedText = stringResource(R.string.feedback_info_copied)
    val errorNoBrowserText = stringResource(R.string.feedback_error_no_browser)
    val errorNoEmailAppText = stringResource(R.string.feedback_error_no_email_app)
    val diagnosticInfo = remember(context, dictionaries) {
        FeedbackReportBuilder.collectDiagnostics(context, dictionaries)
    }
    val deviceInfoBlock = remember(diagnosticInfo) {
        FeedbackReportBuilder.buildDeviceInfoBlock(diagnosticInfo)
    }

    var copiedState by remember { mutableStateOf(false) }

    LaunchedEffect(copiedState) {
        if (copiedState) {
            delay(2400L)
            copiedState = false
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            shadowElevation = 20.dp,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            ),
            modifier = Modifier
                .widthIn(max = 390.dp)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 22.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BugReport,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = stringResource(R.string.feedback_dialog_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.feedback_dialog_privacy_notice),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.feedback_preview_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(modifier = Modifier.height(6.dp))

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = deviceInfoBlock,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = {
                            val url = FeedbackReportBuilder.buildGitHubIssueUrl(diagnosticInfo)
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching {
                                context.startActivity(intent)
                                onDismiss()
                            }.onFailure {
                                Toast.makeText(
                                    context,
                                    errorNoBrowserText,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.feedback_action_github))
                    }

                    FilledTonalButton(
                        onClick = {
                            val recipient = FeedbackReportBuilder.resolveSupportEmail()
                            val subject = FeedbackReportBuilder.buildEmailSubject(diagnosticInfo)
                            val body = FeedbackReportBuilder.buildReportTemplate(diagnosticInfo)
                            val mailtoUri = Uri.parse(
                                FeedbackReportBuilder.buildMailtoUriString(diagnosticInfo, recipient)
                            )
                            val emailIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
                                if (recipient.isNotBlank()) {
                                    putExtra(Intent.EXTRA_EMAIL, arrayOf(recipient))
                                }
                                putExtra(Intent.EXTRA_SUBJECT, subject)
                                putExtra(Intent.EXTRA_TEXT, body)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching {
                                context.startActivity(emailIntent)
                                onDismiss()
                            }.onFailure {
                                Toast.makeText(
                                    context,
                                    errorNoEmailAppText,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Email,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = stringResource(R.string.feedback_action_email))
                    }

                    OutlinedButton(
                        onClick = {
                            CopyAutoLookupFeatureProvider.get().markInternalCopy(deviceInfoBlock)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(
                                ClipData.newPlainText(
                                    previewLabel,
                                    deviceInfoBlock
                                )
                            )
                            copiedState = true
                            Toast.makeText(
                                context,
                                infoCopiedText,
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = if (copiedState) Icons.Default.Check else Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                if (copiedState) R.string.feedback_info_copied else R.string.feedback_action_copy_info
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(text = stringResource(R.string.about_close_button))
                    }
                }
            }
        }
    }
}
