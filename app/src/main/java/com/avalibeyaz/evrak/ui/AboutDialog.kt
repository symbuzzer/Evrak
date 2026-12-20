package com.avalibeyaz.evrak.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.MarqueeAnimationMode
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.IntegrationInstructions
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.avalibeyaz.evrak.BuildConfig
import com.avalibeyaz.evrak.R
import com.avalibeyaz.evrak.data.DisclaimerManager
import com.google.android.play.core.review.ReviewManagerFactory

@Composable
fun AboutDialog(
    showCelseIntegration: Boolean,
    onDismiss: () -> Unit,
    onOpenExperimental: () -> Unit = {}
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scrollState = rememberScrollState()

    var tapCount by remember { mutableIntStateOf(0) }
    var lastTapTime by remember { mutableLongStateOf(0L) }
    var currentToast by remember { mutableStateOf<Toast?>(null) }

    val handleHeaderTap = {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastTapTime > 1500) {
            tapCount = 1
        } else {
            tapCount += 1
        }
        lastTapTime = currentTime

        val remaining = 7 - tapCount
        if (remaining in 1..4) {
            currentToast?.cancel()
            val msg = context.resources.getString(R.string.experimental_steps_remaining, remaining)
            currentToast = Toast.makeText(context, msg, Toast.LENGTH_SHORT).apply { show() }
        } else if (remaining <= 0) {
            currentToast?.cancel()
            val msg = context.resources.getString(R.string.experimental_unlocked)
            currentToast = Toast.makeText(context, msg, Toast.LENGTH_SHORT).apply { show() }
            tapCount = 0
            onOpenExperimental()
        }
    }

    val supportedFormatsText = stringResource(id = R.string.about_supported_formats_list)
    val shareText = stringResource(id = R.string.share_app_text)

    val isInstalledFromPlayStore = remember {
        try {
            val installSource = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(context.packageName)
            }
            installSource == "com.android.vending"
        } catch (e: Exception) {
            false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Image(
                painter = rememberAsyncImagePainter(model = R.mipmap.ic_launcher),
                contentDescription = null,
                modifier = Modifier
                    .size(64.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = handleHeaderTap
                    )
            )
        },
        title = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "${stringResource(id = R.string.app_name)} v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp
                    ),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = handleHeaderTap
                    )
                )
                Spacer(modifier = Modifier.height(4.dp))
                val developerName = stringResource(id = R.string.about_developer_name)
                val fullText = stringResource(id = R.string.about_developed_by, developerName)
                val primaryColor = MaterialTheme.colorScheme.primary
                val annotatedString = remember(fullText, developerName, primaryColor) {
                    buildAnnotatedString {
                        val startIndex = fullText.indexOf(developerName)
                        if (startIndex >= 0) {
                            val endIndex = startIndex + developerName.length
                            append(fullText.substring(0, startIndex))
                            withStyle(
                                style = SpanStyle(
                                    fontWeight = FontWeight.Bold,
                                    color = primaryColor
                                )
                            ) {
                                append(developerName)
                            }
                            append(fullText.substring(endIndex))
                        } else {
                            append(fullText)
                        }
                    }
                }
                Text(
                    text = annotatedString,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { uriHandler.openUri("https://play.google.com/store/apps/dev?id=7151352283335148297") }
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(bottom = 16.dp)
                ) {
                    Text(
                        text = stringResource(id = R.string.about_supported_formats),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = supportedFormatsText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(animationMode = MarqueeAnimationMode.Immediately)
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                if (showCelseIntegration) {
                    AboutLinkItem(
                        icon = Icons.Default.IntegrationInstructions,
                        description = stringResource(id = R.string.about_celse_integration_desc),
                        onClick = { uriHandler.openUri("https://github.com/symbuzzer/UDE_stub#celse-uygulamas%C4%B1-ile-do%C4%9Frudan-3-parti-udf-g%C3%B6r%C3%BCnt%C3%BCleyicilerini-kullanabilmek-i%C3%A7in-gerekli-yama") }
                    )
                }

                val shareAppDesc = stringResource(id = R.string.about_share_app_desc)
                AboutLinkItem(
                    icon = Icons.Default.Share,
                    description = shareAppDesc,
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareText)
                        }
                        context.startActivity(Intent.createChooser(shareIntent, shareAppDesc))
                    }
                )

                AboutLinkItem(
                    icon = ImageVector.vectorResource(id = R.drawable.ic_whatsapp),
                    description = stringResource(id = R.string.about_contact_developer_desc),
                    onClick = { uriHandler.openUri("https://wa.me/@AvAliBEYAZ") }
                )

                if (isInstalledFromPlayStore) {
                    AboutLinkItem(
                        icon = Icons.Default.Shop,
                        description = stringResource(id = R.string.about_view_on_play_store_desc),
                        onClick = {
                            val manager = ReviewManagerFactory.create(context)
                            val prefs =
                                context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                            val reviewRequested = prefs.getBoolean("review_requested", false)
                            val playStoreUrl =
                                "https://play.google.com/store/apps/details?id=com.avalibeyaz.evrak"

                            if (reviewRequested) {
                                uriHandler.openUri(playStoreUrl)
                            } else {
                                val request = manager.requestReviewFlow()
                                request.addOnCompleteListener { task ->
                                    if (task.isSuccessful) {
                                        val reviewInfo = task.result
                                        val activity = context as? Activity
                                        if (activity != null) {
                                            val flow = manager.launchReviewFlow(activity, reviewInfo)
                                            flow.addOnCompleteListener {
                                                prefs.edit().putBoolean("review_requested", true)
                                                    .apply()
                                                uriHandler.openUri(playStoreUrl)
                                            }
                                        } else {
                                            uriHandler.openUri(playStoreUrl)
                                        }
                                    } else {
                                        uriHandler.openUri(playStoreUrl)
                                    }
                                }
                            }
                        }
                    )
                }

                AboutLinkItem(
                    icon = Icons.Default.Security,
                    description = stringResource(id = R.string.about_privacy_policy),
                    onClick = { uriHandler.openUri("https://github.com/symbuzzer/Evrak#gizlilik") }
                )

                val disclaimerAcceptedDate = remember(context) {
                    DisclaimerManager.getDisclaimerAcceptedDateFormatted(context)
                }
                val disclaimerText = if (disclaimerAcceptedDate != null) {
                    val baseText = stringResource(id = R.string.about_disclaimer)
                    val dateText = stringResource(id = R.string.disclaimer_accepted_at, disclaimerAcceptedDate)
                    buildAnnotatedString {
                        append(baseText)
                        withStyle(
                            SpanStyle(
                                fontStyle = FontStyle.Italic,
                                fontSize = MaterialTheme.typography.labelSmall.fontSize,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) {
                            append(dateText)
                        }
                    }
                } else {
                    buildAnnotatedString {
                        append(stringResource(id = R.string.about_disclaimer))
                    }
                }

                AboutLinkItem(
                    icon = Icons.Default.Gavel,
                    description = disclaimerText,
                    onClick = { uriHandler.openUri("https://github.com/symbuzzer/Evrak#sorumluluk-reddi") }
                )

                AboutLinkItem(
                    icon = Icons.AutoMirrored.Filled.Article,
                    description = stringResource(id = R.string.about_view_libraries_desc),
                    onClick = { uriHandler.openUri("https://github.com/symbuzzer/Evrak#kullan%C4%B1lan-k%C3%BCt%C3%BCphaneler-ve-lisanslar%C4%B1") }
                )

                AboutLinkItem(
                    icon = Icons.Default.Code,
                    description = stringResource(id = R.string.about_source_code_desc),
                    onClick = { uriHandler.openUri("https://github.com/symbuzzer/Evrak") }
                )
            }
        },
        confirmButton = {}
    )
}

@Composable
private fun AboutLinkItem(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit
) {
    AboutLinkItem(icon = icon, description = AnnotatedString(description), onClick = onClick)
}

@Composable
private fun AboutLinkItem(
    icon: ImageVector,
    description: AnnotatedString,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(28.dp),
            tint = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}
