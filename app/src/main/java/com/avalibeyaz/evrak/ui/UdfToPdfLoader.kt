package com.avalibeyaz.evrak.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.avalibeyaz.evrak.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UdfToPdfLoader(
    filePath: String,
    displayName: String,
    onBackClick: () -> Unit,
    onShareClick: () -> Unit,
    onRenameClick: (String) -> Unit = {},
    onDeleteClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tempPdfPath by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isConverting by remember { mutableStateOf(false) }
    var conversionMessage by remember { mutableStateOf("") }
    val defaultConvertingMessage = stringResource(id = R.string.converting)
    var showFormatDialog by remember { mutableStateOf<String?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var signatureInfo by remember { mutableStateOf<UdfToHtmlConverter.UdfSignatureInfo?>(null) }
    var showSignatureDialog by remember { mutableStateOf(false) }

    LaunchedEffect(filePath) {
        withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                if (!file.exists() || file.length() == 0L) {
                    withContext(Dispatchers.Main) {
                        loadError = FileErrorUtils.getStandardizedErrorMessage(context, "not_found")
                    }
                    return@withContext
                }

                signatureInfo = UdfToHtmlConverter.readUdfSignatureInfo(file)

                val tempDir = File(context.filesDir, "temp_v").apply { if (!exists()) mkdirs() }
                val tempPdf = File(tempDir, "view_udf_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(6)}.pdf")

                val success = try {
                    kotlinx.coroutines.withTimeout(60000) {
                        val result = DocumentConverter.convertUdfToPdf(file, tempPdf, context)
                        if (result is DocumentConverter.ConversionResult.Success) {
                            true
                        } else {
                            val msg = if (result is DocumentConverter.ConversionResult.Error) result.message else "Conversion failed"
                            withContext(Dispatchers.Main) {
                                loadError = FileErrorUtils.getStandardizedErrorMessage(context, msg)
                            }
                            false
                        }
                    }
                } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                    val timeoutMsg = FileErrorUtils.getStandardizedErrorMessage(context, "timeout")
                    withContext(Dispatchers.Main) {
                        loadError = timeoutMsg
                    }
                    false
                }

                if (success && tempPdf.exists()) {
                    tempPdfPath = tempPdf.absolutePath
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    loadError = FileErrorUtils.getStandardizedErrorMessage(context, e)
                }
            } finally {
                withContext(Dispatchers.Main) {
                    isLoading = false
                }
            }
        }
    }

    val saveUdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        uri?.let {
            scope.launch(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(it)?.use { output ->
                        File(filePath).inputStream().use { input -> input.copyTo(output) }
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context.applicationContext, R.string.save_success, Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context.applicationContext, R.string.save_error, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        uri?.let { destUri ->
            scope.launch(Dispatchers.IO) {
                withContext(Dispatchers.Main) {
                    conversionMessage = defaultConvertingMessage
                    isConverting = true
                }
                try {
                    tempPdfPath?.let { path ->
                        context.contentResolver.openOutputStream(destUri)?.use { output ->
                            File(path).inputStream().use { input -> input.copyTo(output) }
                        }
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context.applicationContext, R.string.save_success, Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context.applicationContext, R.string.save_error, Toast.LENGTH_SHORT).show()
                    }
                } finally {
                    isConverting = false
                }
            }
        }
    }

    if (isLoading) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { MarqueeTitle(title = displayName, onRenameClick = onRenameClick) },
                    navigationIcon = {
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                TooltipAnchorPosition.Above
                            ),
                            tooltip = {
                                PlainTooltip {
                                    Text(stringResource(id = R.string.back))
                                }
                            },
                            state = rememberTooltipState()
                        ) {
                            IconButton(onClick = onBackClick) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(id = R.string.back))
                            }
                        }
                    }
                )
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                WaitScreenOverlay(
                    show = true,
                    message = stringResource(id = R.string.loading)
                )
            }
        }
    } else if (tempPdfPath != null) {
        PdfViewerScreen(
            filePath = tempPdfPath!!,
            displayName = displayName,
            onBackClick = onBackClick,
            onShareClick = { showFormatDialog = "share" },
            onSaveClick = { showFormatDialog = "save" },
            onRenameClick = onRenameClick,
            onDeleteClick = onDeleteClick,
            originalFilePath = filePath,
            extraActions = {
                val hasSignature = signatureInfo?.hasSignature == true
                val eSigTooltip = stringResource(id = R.string.e_signature)
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                        TooltipAnchorPosition.Above
                    ),
                    tooltip = {
                        PlainTooltip {
                            Text(eSigTooltip)
                        }
                    },
                    state = rememberTooltipState()
                ) {
                    IconButton(onClick = {
                        if (hasSignature) {
                            showSignatureDialog = true
                        } else {
                            Toast.makeText(
                                context.applicationContext,
                                R.string.document_not_signed,
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_e_signature),
                            contentDescription = eSigTooltip,
                            tint = if (hasSignature) Color(0xFF2E7D32) else Color(0xFFD32F2F)
                        )
                    }
                }
            }
        )
    } else {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { MarqueeTitle(title = displayName, onRenameClick = onRenameClick) },
                    navigationIcon = {
                        TooltipBox(
                            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                TooltipAnchorPosition.Above
                            ),
                            tooltip = {
                                PlainTooltip {
                                    Text(stringResource(id = R.string.back))
                                }
                            },
                            state = rememberTooltipState()
                        ) {
                            IconButton(onClick = onBackClick) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(id = R.string.back))
                            }
                        }
                    }
                )
            }
        ) { padding ->
            Box(modifier = Modifier.padding(padding)) {
                ErrorView(
                    errorMessage = loadError ?: stringResource(id = R.string.error_unknown),
                    onBackClick = onBackClick
                )
            }
        }
    }

    if (showFormatDialog != null) {
        FormatSelectionDialog(
            extension = "UDF",
            onDismiss = { showFormatDialog = null },
            onFormatSelected = { usePdf ->
                if (showFormatDialog == "save") {
                    if (usePdf) {
                        val newName = displayName.substringBeforeLast(".") + ".pdf"
                        savePdfLauncher.launch(newName)
                    } else {
                        saveUdfLauncher.launch(displayName)
                    }
                } else {
                    scope.launch(Dispatchers.IO) {
                        if (usePdf) {
                            tempPdfPath?.let { path ->
                                DocumentConverter.shareFile(context, File(path), "application/pdf")
                            }
                        } else {
                            onShareClick()
                        }
                    }
                }
            }
        )
    }

    if (showSignatureDialog) {
        val signers = signatureInfo?.signers.orEmpty()
        AlertDialog(
            onDismissRequest = { showSignatureDialog = false },
            title = {
                Text(text = stringResource(id = R.string.e_signatures_title))
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (signers.isEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = Color(0xFF2E7D32),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "ALİ BEYAZ",
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    } else {
                        signers.forEach { signer ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color(0xFF2E7D32),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = signer,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(id = R.string.signature_warning),
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSignatureDialog = false }) {
                    Text(text = stringResource(id = R.string.ok))
                }
            }
        )
    }

    WaitScreenOverlay(
        show = isConverting,
        message = conversionMessage
    )
}
