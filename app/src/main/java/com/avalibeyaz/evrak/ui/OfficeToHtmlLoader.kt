package com.avalibeyaz.evrak.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.avalibeyaz.evrak.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfficeToHtmlLoader(
    filePath: String,
    displayName: String,
    onBackClick: () -> Unit,
    onShareClick: () -> Unit,
    onRenameClick: (String) -> Unit = {},
    onDeleteClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    var tempHtmlPath by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(filePath) {
        LibreOfficeManager.cancelActiveConversion(context)
        withContext(Dispatchers.IO) {
            try {
                val file = File(filePath)
                if (!file.exists() || file.length() == 0L) {
                    withContext(Dispatchers.Main) {
                        loadError = FileErrorUtils.getStandardizedErrorMessage(context, "not_found")
                    }
                    return@withContext
                }

                val tempDir = File(context.filesDir, "temp_h").apply { if (!exists()) mkdirs() }
                val tempHtml = File(tempDir, "view_temp_${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(6)}.html")
                val result = DocumentConverter.convertToHtml(file, tempHtml, context)
                
                if (result is DocumentConverter.ConversionResult.Success && tempHtml.exists()) {
                    withContext(Dispatchers.Main) {
                        tempHtmlPath = tempHtml.absolutePath
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        val msg = if (result is DocumentConverter.ConversionResult.Error) result.message else context.getString(R.string.error_unknown)
                        loadError = FileErrorUtils.getStandardizedErrorMessage(context, msg)
                    }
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

    val saveOriginalLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        uri?.let {
            scope.launch(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(it)?.use { output ->
                        File(filePath).inputStream().use { input -> input.copyTo(output) }
                    }
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.save_success), Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.save_error), Toast.LENGTH_SHORT).show()
                    }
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
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                WaitScreenOverlay(
                    show = true,
                    message = stringResource(id = R.string.loading)
                )
            }
        }
    } else if (tempHtmlPath != null) {
        HtmlViewerScreen(
            filePath = tempHtmlPath!!,
            displayName = displayName,
            onBackClick = onBackClick,
            onShareClick = onShareClick,
            onSaveClick = { saveOriginalLauncher.launch(displayName) },
            originalExtension = filePath.substringAfterLast(".").uppercase(),
            originalFilePath = filePath,
            onRenameClick = onRenameClick,
            onDeleteClick = onDeleteClick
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
}
