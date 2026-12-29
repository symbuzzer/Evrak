package com.avalibeyaz.evrak.ui

import android.content.Intent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import android.webkit.JavascriptInterface
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import android.net.Uri
import androidx.core.content.FileProvider
import android.content.ActivityNotFoundException
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.avalibeyaz.evrak.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.coroutines.resume

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentEditor(
    filePath: String,
    displayName: String,
    onBackClick: () -> Unit,
    onShareClick: () -> Unit,
    onSaveClick: (() -> Unit)? = null,
    onRenameClick: (String) -> Unit = {},
    onDeleteClick: (() -> Unit)? = null,
    initialEditMode: Boolean = false,
    onEditFinished: ((saved: Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var htmlContent by remember { mutableStateOf<String?>(null) }
    var signatureInfo by remember { mutableStateOf<UdfToHtmlConverter.UdfSignatureInfo?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var isConverting by remember { mutableStateOf(false) }
    var conversionMessage by remember { mutableStateOf("") }
    val defaultConvertingMessage = stringResource(id = R.string.converting)

    var isFullScreen by rememberSaveable { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showSignatureDialog by remember { mutableStateOf(false) }
    var isPrinting by remember { mutableStateOf(false) }

    var isSearchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var currentMatch by rememberSaveable { mutableIntStateOf(0) }
    var totalMatches by rememberSaveable { mutableIntStateOf(0) }
    var hasSearched by rememberSaveable { mutableStateOf(false) }
    var showFormatDialog by remember { mutableStateOf<String?>(null) }
    var showNumberDialog by remember { mutableStateOf(false) }

    var isEditMode by rememberSaveable { mutableStateOf(initialEditMode) }
    var formatState by remember { mutableStateOf(UdfFormatState()) }
    var showEditSignatureWarningDialog by remember { mutableStateOf(false) }

    var webViewInstance by remember { mutableStateOf<ObservableWebView?>(null) }
    var initialBlocks by remember { mutableStateOf<String?>(null) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    fun discardEdit() {
        showDiscardDialog = false
        initialBlocks = null
        isEditMode = false
        onEditFinished?.invoke(false)
    }

    fun requestExitEdit() {
        val webView = webViewInstance
        if (webView == null || initialBlocks == null) {
            discardEdit()
            return
        }
        webView.evaluateJavascript(UdfToHtmlConverter.EDITED_BLOCKS_SCRIPT) { current ->
            if (current == initialBlocks) discardEdit() else showDiscardDialog = true
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            text = { Text(stringResource(id = R.string.discard_changes)) },
            confirmButton = {
                TextButton(onClick = { discardEdit() }) { Text(stringResource(id = R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) { Text(stringResource(id = R.string.cancel)) }
            }
        )
    }

    BackHandler(enabled = isFullScreen || isEditMode) {
        if (isFullScreen) {
            isFullScreen = false
        } else if (isEditMode) {
            requestExitEdit()
        }
    }

    DisposableEffect(isFullScreen) {
        val window = context.findActivity()?.window
        if (window != null) {
            val windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
            if (isFullScreen) {
                windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
                windowInsetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                windowInsetsController.show(WindowInsetsCompat.Type.systemBars())
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        onDispose {
            val w = context.findActivity()?.window
            if (w != null) {
                val controller = WindowCompat.getInsetsController(w, w.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
                w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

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

                val format = DocumentFormat.of(file)
                signatureInfo = format.signature(file)
                val convertedHtml = format.toHtml(file, context)
                if (convertedHtml.isBlank()) {
                    withContext(Dispatchers.Main) {
                        loadError = FileErrorUtils.getStandardizedErrorMessage(context, "conversion_error")
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        htmlContent = convertedHtml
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

    val saveUdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        uri?.let {
            scope.launch(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(it)?.use { output ->
                        File(filePath).inputStream().use { input -> input.copyTo(output) }
                    }
                    try {
                        val savedName = context.contentResolver.query(
                            it, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                        if (savedName != null && savedName.endsWith(".udf.udf", ignoreCase = true)) {
                            DocumentsContract.renameDocument(context.contentResolver, it, udfFileName(savedName))
                        }
                    } catch (_: Exception) {}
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
                    val pdfName = displayName.substringBeforeLast(".") + ".pdf"
                    val tempPdf = File(context.cacheDir, pdfName)
                    val result = DocumentConverter.convertUdfToPdf(File(filePath), tempPdf, context)
                    if (result is DocumentConverter.ConversionResult.Success) {
                        context.contentResolver.openOutputStream(destUri)?.use { output ->
                            tempPdf.inputStream().use { input -> input.copyTo(output) }
                        }
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context.applicationContext, R.string.save_success, Toast.LENGTH_SHORT).show()
                        }
                    } else if (result is DocumentConverter.ConversionResult.Error) {
                        withContext(Dispatchers.Main) {
                            loadError = FileErrorUtils.getStandardizedErrorMessage(context, result.message)
                            Toast.makeText(context.applicationContext, R.string.save_error, Toast.LENGTH_SHORT).show()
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

    LaunchedEffect(isEditMode, htmlContent) {
        if (htmlContent != null && webViewInstance != null) {
            val htmlToLoad = withDocumentFonts(context, if (isEditMode) prepareHtmlForEdit(htmlContent!!) else blockPageScripts(htmlContent!!))
            webViewInstance?.settings?.javaScriptEnabled = true
            webViewInstance?.isFocusable = true
            webViewInstance?.isFocusableInTouchMode = true
            webViewInstance?.loadDataWithBaseURL("https://evrak.app/", htmlToLoad, "text/html", "UTF-8", null)
            if (isEditMode) {
                webViewInstance?.requestFocus()
            }
        }
    }

    Scaffold(
        topBar = {
            if (!isFullScreen) {
                if (isEditMode) {
                    TopAppBar(
                        title = {
                            Text(
                                text = stringResource(id = R.string.edit_document),
                                style = MaterialTheme.typography.titleMedium
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { requestExitEdit() }) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(id = R.string.cancel))
                            }
                        },
                        actions = {
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.save_changes))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(onClick = {
                                    scope.launch {
                                        if (webViewInstance != null) {
                                            val editedBlocks = withContext(Dispatchers.Main) {
                                                suspendCancellableCoroutine<String?> { continuation ->
                                                    webViewInstance?.evaluateJavascript(
                                                        UdfToHtmlConverter.EDITED_BLOCKS_SCRIPT
                                                    ) { result ->
                                                        if (continuation.isActive) {
                                                            continuation.resume(result?.takeIf { it.startsWith("[") && it != "[]" })
                                                        }
                                                    }
                                                }
                                            }
                                            if (editedBlocks == null) {
                                                Toast.makeText(context.applicationContext, R.string.save_error, Toast.LENGTH_SHORT).show()
                                            } else {
                                                withContext(Dispatchers.IO) {
                                                    val file = File(filePath)
                                                    val format = DocumentFormat.of(file)
                                                    val success = format.save(file, editedBlocks)
                                                    if (success) {
                                                        val refreshedHtml = format.toHtml(file, context)
                                                        withContext(Dispatchers.Main) {
                                                            htmlContent = refreshedHtml.ifBlank { htmlContent }
                                                            signatureInfo = UdfToHtmlConverter.UdfSignatureInfo(hasSignature = false)
                                                            isEditMode = false
                                                            Toast.makeText(context.applicationContext, R.string.save_success, Toast.LENGTH_SHORT).show()
                                                            onEditFinished?.invoke(true)
                                                        }
                                                    } else {
                                                        withContext(Dispatchers.Main) {
                                                            Toast.makeText(context.applicationContext, R.string.save_error, Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }) {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = stringResource(id = R.string.save_changes),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    )
                } else {
                    TopAppBar(
                        title = {
                            MarqueeTitle(
                                title = displayName,
                                onRenameClick = onRenameClick
                            )
                        },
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
                        },
                        actions = {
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
                                    showSignatureDialog = true
                                }) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_e_signature),
                                        contentDescription = eSigTooltip,
                                        tint = if (hasSignature) Color(0xFF2E7D32) else Color(0xFFD32F2F)
                                    )
                                }
                            }
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.search_in_document))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(onClick = {
                                    isSearchOpen = !isSearchOpen
                                    if (!isSearchOpen) {
                                        searchQuery = ""
                                        hasSearched = false
                                        currentMatch = 0
                                        totalMatches = 0
                                        webViewInstance?.clearMatches()
                                    }
                                }) {
                                    Icon(
                                        Icons.Default.Search,
                                        contentDescription = stringResource(id = R.string.search_in_document),
                                        tint = if (isSearchOpen) MaterialTheme.colorScheme.primary else LocalContentColor.current
                                    )
                                }
                            }
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.full_screen))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(onClick = { isFullScreen = true }) {
                                    Icon(Icons.Default.Fullscreen, contentDescription = stringResource(id = R.string.full_screen))
                                }
                            }
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.edit))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(onClick = {
                                    if (hasSignature) {
                                        showEditSignatureWarningDialog = true
                                    } else {
                                        isEditMode = true
                                    }
                                }) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = stringResource(id = R.string.edit)
                                    )
                                }
                            }
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.more_options))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                Box {
                                    IconButton(onClick = { showMenu = true }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(id = R.string.more_options))
                                    }
                                    DropdownMenu(
                                        expanded = showMenu,
                                        onDismissRequest = { showMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(id = R.string.open_with)) },
                                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                                            onClick = {
                                                showMenu = false
                                                openFileWith(context, filePath, displayName)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(id = R.string.share)) },
                                            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                            onClick = {
                                                showMenu = false
                                                showFormatDialog = "share"
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(id = R.string.save)) },
                                            leadingIcon = { Icon(Icons.Default.Save, contentDescription = null) },
                                            onClick = {
                                                showMenu = false
                                                showFormatDialog = "save"
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(id = R.string.print)) },
                                            leadingIcon = { Icon(Icons.Default.Print, contentDescription = null) },
                                            onClick = {
                                                showMenu = false
                                                printFile(context, filePath, displayName) { converting ->
                                                    isPrinting = converting
                                                }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(id = R.string.delete), color = MaterialTheme.colorScheme.error) },
                                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                showMenu = false
                                                showDeleteConfirm = true
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }
    ) { padding ->
        if (showEditSignatureWarningDialog) {
            AlertDialog(
                onDismissRequest = { showEditSignatureWarningDialog = false },
                title = {
                    Text(text = stringResource(id = R.string.edit_warning_title))
                },
                text = {
                    Text(text = stringResource(id = R.string.edit_warning_message))
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showEditSignatureWarningDialog = false
                            isEditMode = true
                        }
                    ) {
                        Text(text = stringResource(id = R.string.continue_action))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEditSignatureWarningDialog = false }) {
                        Text(text = stringResource(id = R.string.cancel))
                    }
                }
            )
        }

        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = { Text(text = stringResource(id = R.string.delete)) },
                text = { Text(text = stringResource(id = R.string.confirm_delete)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteConfirm = false
                            if (onDeleteClick != null) {
                                onDeleteClick()
                            } else {
                                try { File(filePath).delete() } catch (_: Exception) {}
                                onBackClick()
                            }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(text = stringResource(id = R.string.delete))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text(text = stringResource(id = R.string.cancel))
                    }
                }
            )
        }

        if (showSignatureDialog) {
            val signatureDetails = signatureInfo?.signatureDetails.orEmpty()
            val signers = signatureInfo?.signers.orEmpty()
            var selectedSignatureDetail by remember { mutableStateOf<UdfToHtmlConverter.UdfSignatureDetail?>(null) }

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
                        if (signatureDetails.isEmpty() && signers.isEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = null,
                                    tint = Color(0xFFD32F2F),
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(id = R.string.no_e_signature_found),
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        } else if (signatureDetails.isNotEmpty()) {
                            signatureDetails.forEach { detail ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedSignatureDetail = detail
                                        }
                                        .padding(vertical = 4.dp, horizontal = 2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = Color(0xFF2E7D32),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = detail.name.ifBlank { stringResource(id = R.string.unknown_signature) },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        } else {
                            signers.forEach { signer ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedSignatureDetail = UdfToHtmlConverter.UdfSignatureDetail(
                                                name = signer,
                                                issuer = "",
                                                notBefore = "",
                                                notAfter = "",
                                                signatureAlgorithm = "",
                                                version = "",
                                                publicKeyAlgorithm = ""
                                            )
                                        }
                                        .padding(vertical = 4.dp, horizontal = 2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = Color(0xFF2E7D32),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = signer.ifBlank { stringResource(id = R.string.unknown_signature) },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.primary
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
                    val isEimzacimInstalled = InstallUtils.isPackageInstalled(context, "com.avalibeyaz.eimzacim")
                    val uriHandler = LocalUriHandler.current
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { showSignatureDialog = false }) {
                                Text(text = stringResource(id = R.string.back))
                            }
                            TextButton(
                                onClick = {
                                    if (isEimzacimInstalled) {
                                        try {
                                            val udfFile = File(filePath)
                                            val udfUri: Uri = FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                udfFile
                                            )
                                            val signIntent = Intent("com.avalibeyaz.evrak.action.SIGN_UDF").apply {
                                                putExtra(Intent.EXTRA_STREAM, udfUri)
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                                                setPackage("com.avalibeyaz.eimzacim")
                                            }
                                            try {
                                                context.grantUriPermission(
                                                    "com.avalibeyaz.eimzacim",
                                                    udfUri,
                                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                                )
                                            } catch (_: Exception) {}
                                            context.startActivity(signIntent)
                                            showSignatureDialog = false
                                        } catch (e: ActivityNotFoundException) {
                                            e.printStackTrace()
                                            Toast.makeText(context, R.string.error_eimzacim_activity_not_found, Toast.LENGTH_LONG).show()
                                        } catch (e: Exception) {
                                            e.printStackTrace()
                                            Toast.makeText(context, context.getString(R.string.error_with_message, e.message ?: context.getString(R.string.error_unknown)), Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                enabled = isEimzacimInstalled
                            ) {
                                Text(text = stringResource(id = R.string.sign_action))
                            }
                        }
                        if (!isEimzacimInstalled) {
                            Text(
                                text = stringResource(id = R.string.why_sign_button_disabled),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.primary,
                                    textDecoration = TextDecoration.Underline
                                ),
                                modifier = Modifier
                                    .clickable {
                                        uriHandler.openUri("https://play.google.com/store/apps/details?id=com.avalibeyaz.eimzacim")
                                    }
                                    .padding(vertical = 2.dp)
                            )
                        }
                    }
                },
                dismissButton = {}
            )

            if (selectedSignatureDetail != null) {
                val detail = selectedSignatureDetail!!
                AlertDialog(
                    onDismissRequest = { selectedSignatureDetail = null },
                    title = {
                        Text(
                            text = detail.name.ifBlank { stringResource(id = R.string.unknown_signature) },
                            style = MaterialTheme.typography.titleMedium
                        )
                    },
                    text = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (detail.issuer.isNotBlank()) {
                                SignatureDetailRow(label = stringResource(id = R.string.sig_detail_issuer), value = detail.issuer)
                            }
                            if (detail.notBefore.isNotBlank()) {
                                SignatureDetailRow(label = stringResource(id = R.string.sig_detail_not_before), value = detail.notBefore)
                            }
                            if (detail.notAfter.isNotBlank()) {
                                SignatureDetailRow(label = stringResource(id = R.string.sig_detail_not_after), value = detail.notAfter)
                            }
                            if (detail.signatureAlgorithm.isNotBlank()) {
                                SignatureDetailRow(label = stringResource(id = R.string.sig_detail_algorithm), value = detail.signatureAlgorithm)
                            }
                            if (detail.version.isNotBlank()) {
                                SignatureDetailRow(label = stringResource(id = R.string.sig_detail_version), value = detail.version)
                            }
                            if (detail.publicKeyAlgorithm.isNotBlank()) {
                                SignatureDetailRow(label = stringResource(id = R.string.sig_detail_key_info), value = detail.publicKeyAlgorithm)
                            }
                            if (detail.rawInfo.isNotBlank()) {
                                SignatureDetailRow(label = stringResource(id = R.string.sig_detail_raw_info), value = detail.rawInfo)
                            }
                            val hasAnyDetail = detail.issuer.isNotBlank() ||
                                    detail.notBefore.isNotBlank() ||
                                    detail.notAfter.isNotBlank() ||
                                    detail.signatureAlgorithm.isNotBlank() ||
                                    detail.version.isNotBlank() ||
                                    detail.publicKeyAlgorithm.isNotBlank() ||
                                    detail.rawInfo.isNotBlank()
                            if (!hasAnyDetail) {
                                Text(
                                    text = stringResource(id = R.string.sig_detail_not_found),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { selectedSignatureDetail = null }) {
                            Text(text = stringResource(id = R.string.back))
                        }
                    },
                    dismissButton = {}
                )
            }
        }

        val webViewScrollState = rememberWebViewScrollState()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
        ) {
            if (isEditMode) {
              Surface(modifier = Modifier.fillMaxWidth().zIndex(1f)) {
               Column {
                UdfFormatToolbar(
                    state = formatState,
                    onSetNumber = { showNumberDialog = true }
                ) { script ->
                    webViewInstance?.requestFocus()
                    webViewInstance?.evaluateJavascript(script, null)
                }
                UdfFontToolbar(state = formatState) { script ->
                    webViewInstance?.requestFocus()
                    webViewInstance?.evaluateJavascript(script, null)
                }
                UdfIndentSlider(
                    value = formatState.leftIndent,
                    onValueChange = { value ->
                        webViewInstance?.evaluateJavascript("udfCmd('hangingIndent', $value)", null)
                    }
                )
               }
              }
            }

            if (isSearchOpen && !isFullScreen && !isEditMode) {
                DocumentSearchBar(
                    searchQuery = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onSearch = {
                        if (searchQuery.isNotBlank()) {
                            hasSearched = true
                            webViewInstance?.findAllAsync(searchQuery)
                        }
                    },
                    onNext = {
                        webViewInstance?.findNext(true)
                    },
                    onPrevious = {
                        webViewInstance?.findNext(false)
                    },
                    onClose = {
                        isSearchOpen = false
                        searchQuery = ""
                        hasSearched = false
                        currentMatch = 0
                        totalMatches = 0
                        webViewInstance?.clearMatches()
                    },
                    currentMatch = currentMatch,
                    totalMatches = totalMatches,
                    hasSearched = hasSearched
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .weight(1f)
                    .clipToBounds(),
                contentAlignment = Alignment.Center
            ) {
                if (isLoading) {
                    WaitScreenOverlay(
                        show = true,
                        message = stringResource(id = R.string.loading)
                    )
                } else if (loadError != null) {
                    ErrorView(
                        errorMessage = loadError!!,
                        onBackClick = onBackClick
                    )
                } else if (htmlContent != null) {
                    AndroidView(
                        factory = { ctx ->
                            ObservableWebView(ctx).apply {
                                webViewInstance = this
                                isFocusable = true
                                isFocusableInTouchMode = true
                                setFindListener { activeMatchOrdinal, numberOfMatches, isDoneCounting ->
                                    if (isDoneCounting) {
                                        currentMatch = if (numberOfMatches > 0) activeMatchOrdinal + 1 else 0
                                        totalMatches = numberOfMatches
                                        hasSearched = true
                                    }
                                }
                                onScrollStateChanged = { offset, range, extent ->
                                    webViewScrollState.offset = offset
                                    webViewScrollState.range = range
                                    webViewScrollState.extent = extent
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        (view as? ObservableWebView)?.notifyScroll()
                                        if (isEditMode) {
                                            view?.evaluateJavascript(UdfToHtmlConverter.EDITOR_SCRIPT, null)
                                            view?.post {
                                                view.requestFocus()
                                                view.evaluateJavascript("window.udfStart && udfStart()") {
                                                    view.evaluateJavascript(UdfToHtmlConverter.EDITED_BLOCKS_SCRIPT) { blocks ->
                                                        initialBlocks = blocks
                                                    }
                                                    showKeyboard(view)
                                                }
                                            }
                                        } else {
                                            view?.evaluateJavascript(UdfToHtmlConverter.TAB_SCRIPT, null)
                                        }
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val uri = request?.url
                                        if (uri != null && request.hasGesture()) {
                                            val scheme = uri.scheme?.lowercase()
                                            if (scheme == "http" || scheme == "https" || scheme == "mailto" || scheme == "tel") {
                                                try {
                                                    ctx.startActivity(
                                                        Intent(Intent.ACTION_VIEW, uri)
                                                            .addCategory(Intent.CATEGORY_BROWSABLE)
                                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    )
                                                } catch (_: Exception) {}
                                            }
                                        }
                                        return true
                                    }

                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): WebResourceResponse? {
                                        if (request == null || request.isForMainFrame) return null
                                        val scheme = request.url?.scheme?.lowercase()
                                        if (scheme == "data" || scheme == "about" || scheme == "blob") return null
                                        return WebResourceResponse(
                                            "text/plain",
                                            "UTF-8",
                                            403,
                                            "Blocked",
                                            emptyMap(),
                                            ByteArrayInputStream(ByteArray(0))
                                        )
                                    }
                                }
                                var downX = 0f
                                var downY = 0f
                                val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
                                setOnTouchListener { view, event ->
                                    when (event.action) {
                                        android.view.MotionEvent.ACTION_DOWN -> {
                                            downX = event.x
                                            downY = event.y
                                            if (isEditMode && !view.hasFocus()) view.requestFocus()
                                        }
                                        android.view.MotionEvent.ACTION_UP -> {
                                            val isTap = kotlin.math.abs(event.x - downX) < slop &&
                                                kotlin.math.abs(event.y - downY) < slop &&
                                                event.eventTime - event.downTime < android.view.ViewConfiguration.getLongPressTimeout()
                                            if (isEditMode && isTap) view.postDelayed({ showKeyboard(view) }, 100)
                                        }
                                    }
                                    false
                                }
                                addJavascriptInterface(UdfEditorBridge(this) { formatState = it }, "UdfBridge")
                                addOnLayoutChangeListener { view, _, top, _, bottom, _, oldTop, _, oldBottom ->
                                    if (isEditMode && bottom - top != oldBottom - oldTop && view.hasFocus()) {
                                        (view as WebView).evaluateJavascript("window.udfReveal && udfReveal()", null)
                                    }
                                }
                                settings.apply {
                                    textZoom = 100
                                    javaScriptEnabled = true
                                    loadWithOverviewMode = true
                                    useWideViewPort = true
                                    builtInZoomControls = true
                                    displayZoomControls = false
                                    allowFileAccess = false
                                    allowContentAccess = false
                                    domStorageEnabled = false
                                    blockNetworkLoads = true
                                    mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                }
                                val initialHtml = withDocumentFonts(context, if (isEditMode) prepareHtmlForEdit(htmlContent!!) else blockPageScripts(htmlContent!!))
                                loadDataWithBaseURL("https://evrak.app/", initialHtml, "text/html", "UTF-8", null)
                            }
                        },
                        update = { webView ->
                            webView.settings.javaScriptEnabled = true
                            webView.isFocusable = true
                            webView.isFocusableInTouchMode = true
                        },
                        modifier = Modifier.fillMaxSize().clipToBounds()
                    )

                    if (!isEditMode) {
                        DraggableScrollbar(
                            adapter = webViewScrollbarAdapter(webViewScrollState, webViewInstance)
                        )
                    }
                }

                WaitScreenOverlay(
                    show = isConverting,
                    message = conversionMessage
                )

                WaitScreenOverlay(
                    show = isPrinting,
                    message = stringResource(id = R.string.preparing)
                )
            }
        }
    }

    if (showNumberDialog) {
        val initialNumber = formatState.listNumber.toString()
        var numberFieldValue by remember(formatState.listNumber) {
            mutableStateOf(TextFieldValue(initialNumber, selection = TextRange(0, initialNumber.length)))
        }
        val numberFocusRequester = remember { FocusRequester() }
        val keyboardController = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            numberFocusRequester.requestFocus()
            keyboardController?.show()
        }
        AlertDialog(
            onDismissRequest = { showNumberDialog = false },
            title = { Text(stringResource(id = R.string.set_list_number_title)) },
            text = {
                OutlinedTextField(
                    value = numberFieldValue,
                    onValueChange = { value ->
                        val digits = value.text.filter(Char::isDigit)
                        numberFieldValue = TextFieldValue(digits, selection = TextRange(digits.length))
                    },
                    label = { Text(stringResource(id = R.string.number_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.focusRequester(numberFocusRequester)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val number = numberFieldValue.text.toIntOrNull()
                    if (number != null && number > 0) {
                        webViewInstance?.requestFocus()
                        webViewInstance?.evaluateJavascript("udfCmd('numberStart', $number)", null)
                        showNumberDialog = false
                    }
                }) { Text(stringResource(id = R.string.apply)) }
            },
            dismissButton = {
                TextButton(onClick = { showNumberDialog = false }) { Text(stringResource(id = R.string.cancel)) }
            }
        )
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
                        saveUdfLauncher.launch(udfFileName(displayName))
                    }
                } else {
                    scope.launch(Dispatchers.IO) {
                        if (usePdf) {
                            withContext(Dispatchers.Main) {
                                conversionMessage = defaultConvertingMessage
                                isConverting = true
                            }
                            try {
                                val pdfName = displayName.substringBeforeLast(".") + ".pdf"
                                val tempPdf = File(context.cacheDir, pdfName)
                                val result = DocumentConverter.convertUdfToPdf(File(filePath), tempPdf, context)
                                if (result is DocumentConverter.ConversionResult.Success) {
                                    DocumentConverter.shareFile(context, tempPdf, "application/pdf")
                                } else if (result is DocumentConverter.ConversionResult.Error) {
                                    withContext(Dispatchers.Main) {
                                        loadError = FileErrorUtils.getStandardizedErrorMessage(context, result.message)
                                    }
                                }
                            } finally {
                                isConverting = false
                            }
                        } else {
                            onShareClick()
                        }
                    }
                }
            }
        )
    }
}

private fun prepareHtmlForEdit(html: String): String {
    return html.replace(
        Regex("""<meta\s+http-equiv="Content-Security-Policy"[^>]*>""", RegexOption.IGNORE_CASE),
        ""
    )
}

private data class UdfFormatState(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val align: Int = 0,
    val listType: String = "none",
    val listStyle: String = "",
    val listNumber: Int = 1,
    val leftIndent: Float = 0f,
    val font: String = "Times New Roman",
    val size: Int = 12,
    val color: String = "",
    val mark: String = ""
)

private class UdfEditorBridge(
    private val webView: WebView,
    private val onFormat: (UdfFormatState) -> Unit
) {
    @JavascriptInterface
    fun onState(json: String) {
        val state = try {
            val o = org.json.JSONObject(json)
            UdfFormatState(
                o.optBoolean("b"), o.optBoolean("i"), o.optBoolean("u"),
                o.optInt("al"), o.optString("lt"), o.optString("ls"), o.optInt("ln", 1),
                o.optDouble("li", 0.0).toFloat(),
                o.optString("f", "Times New Roman"), o.optInt("z", 12),
                o.optString("c"), o.optString("h")
            )
        } catch (_: Exception) {
            return
        }
        webView.post { onFormat(state) }
    }

    @Suppress("DEPRECATION")
    @JavascriptInterface
    fun onCaret(x: Double, top: Double, bottom: Double, documentWidth: Double, documentHeight: Double) {
        webView.post {
            val scale = webView.scale
            val margin = (24 * webView.resources.displayMetrics.density).toInt()
            val caretX = (x * scale).toInt()
            val caretTop = (top * scale).toInt()
            val caretBottom = (bottom * scale).toInt()

            var targetX = webView.scrollX
            if (caretX < targetX + margin) targetX = caretX - margin
            else if (caretX > targetX + webView.width - margin) targetX = caretX - webView.width + margin

            var targetY = webView.scrollY
            if (caretBottom > targetY + webView.height - margin) targetY = caretBottom - webView.height + margin
            if (caretTop < targetY + margin) targetY = caretTop - margin

            val maxX = ((documentWidth * scale).toInt() - webView.width).coerceAtLeast(0)
            val maxY = ((documentHeight * scale).toInt() - webView.height).coerceAtLeast(0)
            targetX = targetX.coerceIn(0, maxX)
            targetY = targetY.coerceIn(0, maxY)

            if (targetX != webView.scrollX || targetY != webView.scrollY) {
                webView.scrollTo(targetX, targetY)
            }
        }
    }
}

private fun udfFileName(name: String): String {
    return name.replace(Regex("(\\.udf)+$", RegexOption.IGNORE_CASE), "") + ".udf"
}

private fun toolbarColor(hex: String?): Color =
    if (hex.isNullOrEmpty()) Color.Unspecified else Color(android.graphics.Color.parseColor(hex))

@Composable
private fun UdfFontToolbar(
    state: UdfFormatState,
    onCommand: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolbarButton({ onCommand("udfCmd('tab')") }) { Text(stringResource(id = R.string.tab_key_label)) }
        ToolbarButton({ onCommand("udfCmd('bold')") }, state.bold) { Text(stringResource(id = R.string.bold_shortcut), fontWeight = FontWeight.Bold) }
        ToolbarButton({ onCommand("udfCmd('italic')") }, state.italic) { Text(stringResource(id = R.string.italic_shortcut), fontStyle = FontStyle.Italic) }
        ToolbarButton({ onCommand("udfCmd('underline')") }, state.underline) { Text(stringResource(id = R.string.underline_shortcut), textDecoration = TextDecoration.Underline) }
        ToolbarMenu(
            label = state.font,
            selected = state.font,
            options = listOf("Times New Roman", "Arial", "Calibri", "Cambria", "Courier New", "Georgia", "Tahoma", "Verdana").map { it to it },
            highlight = false
        ) { onCommand("udfCmd('f', '$it')") }
        ToolbarMenu(
            label = state.size.toString(),
            selected = state.size.toString(),
            options = listOf(8, 9, 10, 11, 12, 14, 16, 18, 20, 24, 28, 36, 48).map { it.toString() to it.toString() },
            highlight = false
        ) { onCommand("udfCmd('z', '$it')") }
        ToolbarMenu(
            label = stringResource(id = R.string.text_color),
            selected = null,
            labelColor = toolbarColor(state.color.takeIf { it != "#000000" }),
            options = listOf(
                stringResource(id = R.string.color_black) to "#000000",
                stringResource(id = R.string.color_red) to "#FF0000",
                stringResource(id = R.string.color_blue) to "#0000FF",
                stringResource(id = R.string.color_green) to "#008000",
                stringResource(id = R.string.color_orange) to "#FF8000",
                stringResource(id = R.string.color_purple) to "#800080",
                stringResource(id = R.string.color_gray) to "#808080"
            )
        ) { onCommand("udfCmd('c', '$it')") }
        ToolbarMenu(
            label = stringResource(id = R.string.highlight),
            selected = null,
            labelColor = toolbarColor(state.mark),
            options = listOf(
                stringResource(id = R.string.color_none) to "",
                stringResource(id = R.string.color_yellow) to "#FFFF00",
                stringResource(id = R.string.color_lime) to "#00FF00",
                stringResource(id = R.string.color_turquoise) to "#00FFFF",
                stringResource(id = R.string.color_pink) to "#FF00FF",
                stringResource(id = R.string.color_red) to "#FF0000",
                stringResource(id = R.string.color_blue) to "#0000FF"
            )
        ) { onCommand("udfCmd('h', '$it')") }
    }
}

@Composable
private fun UdfFormatToolbar(
    state: UdfFormatState,
    onSetNumber: () -> Unit,
    onCommand: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (alignment in 0..3) {
            ToolbarButton({ onCommand("udfCmd('align', $alignment)") }, state.align == alignment) { AlignmentIcon(alignment) }
        }
        ToolbarMenu(
            label = "1.",
            selected = if (state.listType == "num") state.listStyle else null,
            options = listOf(
                "Yok" to "",
                "1." to "NUMBER_TYPE_NUMBER_DOT",
                "1-" to "NUMBER_TYPE_NUMBER_TRE",
                "1)" to "NUMBER_TYPE_NUMBER_PARENTHESIS",
                "I." to "NUMBER_TYPE_ROMAN_BIG_DOT",
                "A." to "NUMBER_TYPE_CHAR_BIG_DOT",
                "a)" to "NUMBER_TYPE_CHAR_SMALL_PARENTHESIS",
                "a." to "NUMBER_TYPE_CHAR_SMALL_DOT",
                "i." to "NUMBER_TYPE_ROMAN_SMALL_DOT"
            )
        ) { onCommand("udfCmd('num', '$it')") }
        ToolbarMenu(
            label = "●",
            selected = if (state.listType == "bul") state.listStyle else null,
            options = listOf(
                "Yok" to "",
                "●" to "BULLET_TYPE_ELLIPSE",
                "■" to "BULLET_TYPE_RECTANGLE",
                "□" to "BULLET_TYPE_RECTANGLE_D"
            )
        ) { onCommand("udfCmd('bul', '$it')") }
        ToolbarButton(onSetNumber, enabled = state.listType == "num") { Text("1↗") }
        ToolbarButton({ onCommand("udfCmd('indent', -18)") }) { Text("⇤") }
        ToolbarButton({ onCommand("udfCmd('indent', 18)") }) { Text("⇥") }
    }
}

@Composable
private fun UdfIndentSlider(
    value: Float,
    onValueChange: (Float) -> Unit
) {
    var sliderValue by remember(value) {
        mutableFloatStateOf(value.coerceIn(0f, 18f))
    }

    Slider(
        value = sliderValue,
        onValueChange = { newValue ->
            sliderValue = newValue
            onValueChange(newValue)
        },
        valueRange = 0f..18f,
        steps = 17,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 36.dp)
    )
}

@Composable
private fun ToolbarButton(
    onClick: () -> Unit,
    selected: Boolean = false,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        colors = if (selected) {
            ButtonDefaults.textButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        } else {
            ButtonDefaults.textButtonColors()
        },
        modifier = Modifier.defaultMinSize(minWidth = 44.dp),
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        content()
    }
}

@Composable
private fun ToolbarMenu(
    label: String,
    selected: String?,
    options: List<Pair<String, String>>,
    highlight: Boolean = true,
    labelColor: Color = Color.Unspecified,
    onSelect: (String) -> Unit
) {
    val selectedTitle = options.firstOrNull { it.second == selected }?.first
    var expanded by remember { mutableStateOf(false) }
    Box {
        ToolbarButton({ expanded = true }, highlight && selected != null) { Text("${selectedTitle ?: label} ▾", color = labelColor) }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            properties = PopupProperties(focusable = false)
        ) {
            options.forEach { (title, value) ->
                DropdownMenuItem(
                    text = {
                        val active = value == (selected ?: "")
                        Text(
                            text = if (active) "✓ $title" else title,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@Composable
private fun AlignmentIcon(alignment: Int) {
    val color = LocalContentColor.current
    Canvas(modifier = Modifier.size(18.dp)) {
        for (line in 0..3) {
            val width = if (alignment == 3 || line % 2 == 0) size.width else size.width * 0.6f
            val x = when (alignment) {
                1 -> (size.width - width) / 2
                2 -> size.width - width
                else -> 0f
            }
            val y = size.height * (line + 0.5f) / 4
            drawLine(color, Offset(x, y), Offset(x + width, y), strokeWidth = 2.dp.toPx())
        }
    }
}

@Composable
private fun SignatureDetailRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}
private fun blockPageScripts(html: String): String =
    html.replaceFirst("<head>", "<head><meta http-equiv=\"Content-Security-Policy\" content=\"script-src 'none'\">")

private var documentFontCss: String? = null

private fun withDocumentFonts(context: android.content.Context, html: String): String {
    val css = documentFontCss ?: listOf(
        Triple("Regular", "normal", "normal"),
        Triple("Bold", "bold", "normal"),
        Triple("Italic", "normal", "italic"),
        Triple("BoldItalic", "bold", "italic")
    ).joinToString("") { (name, weight, style) ->
        try {
            val bytes = context.assets.open("unpack/user/fonts/LiberationSerif-$name.ttf").use { it.readBytes() }
            val data = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            "@font-face{font-family:'Times New Roman';font-weight:$weight;font-style:$style;src:url(data:font/ttf;base64,$data) format('truetype');}"
        } catch (_: Exception) {
            ""
        }
    }.also { documentFontCss = it }
    return html.replaceFirst("</head>", "<style>$css</style></head>")
}

private fun showKeyboard(view: android.view.View) {
    if (!view.isAttachedToWindow) return
    view.requestFocus()
    val manager = view.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
        as? android.view.inputmethod.InputMethodManager
    manager?.showSoftInput(view, 0)
}
