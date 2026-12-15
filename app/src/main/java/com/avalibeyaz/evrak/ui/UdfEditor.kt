package com.avalibeyaz.evrak.ui

import android.content.Intent
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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
fun UdfEditor(
    filePath: String,
    displayName: String,
    onBackClick: () -> Unit,
    onShareClick: () -> Unit,
    onSaveClick: (() -> Unit)? = null,
    onRenameClick: (String) -> Unit = {},
    onDeleteClick: (() -> Unit)? = null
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

    var isFullScreen by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showSignatureDialog by remember { mutableStateOf(false) }
    var isPrinting by remember { mutableStateOf(false) }

    var isSearchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var currentMatch by remember { mutableIntStateOf(0) }
    var totalMatches by remember { mutableIntStateOf(0) }
    var hasSearched by remember { mutableStateOf(false) }
    var webViewInstance by remember { mutableStateOf<ObservableWebView?>(null) }
    var showFormatDialog by remember { mutableStateOf<String?>(null) }

    var isEditMode by remember { mutableStateOf(false) }
    var showEditSignatureWarningDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = isFullScreen || isEditMode) {
        if (isFullScreen) {
            isFullScreen = false
        } else if (isEditMode) {
            isEditMode = false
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

                signatureInfo = UdfToHtmlConverter.readUdfSignatureInfo(file)
                val convertedHtml = UdfToHtmlConverter.convertUdfToHtml(file, context)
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

    LaunchedEffect(isEditMode) {
        if (htmlContent != null && webViewInstance != null) {
            val htmlToLoad = if (isEditMode) prepareHtmlForEdit(htmlContent!!) else htmlContent!!
            webViewInstance?.settings?.javaScriptEnabled = isEditMode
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
                            IconButton(onClick = { isEditMode = false }) {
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
                                                    val success = UdfToHtmlConverter.updateUdfFileWithBlocks(file, editedBlocks)
                                                    if (success) {
                                                        val refreshedHtml = UdfToHtmlConverter.convertUdfToHtml(file, context)
                                                        withContext(Dispatchers.Main) {
                                                            htmlContent = refreshedHtml.ifBlank { htmlContent }
                                                            signatureInfo = UdfToHtmlConverter.UdfSignatureInfo(hasSignature = false)
                                                            isEditMode = false
                                                            Toast.makeText(context.applicationContext, R.string.save_success, Toast.LENGTH_SHORT).show()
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

        val webViewScrollState = rememberWebViewScrollState()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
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
                    .weight(1f),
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
                                            view?.evaluateJavascript("document.body.contentEditable = 'true'; document.designMode = 'on';", null)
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
                                settings.apply {
                                    javaScriptEnabled = isEditMode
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
                                val initialHtml = if (isEditMode) prepareHtmlForEdit(htmlContent!!) else htmlContent!!
                                loadDataWithBaseURL("https://evrak.app/", initialHtml, "text/html", "UTF-8", null)
                            }
                        },
                        update = { webView ->
                            webView.settings.javaScriptEnabled = isEditMode
                            webView.isFocusable = true
                            webView.isFocusableInTouchMode = true
                            if (isEditMode) {
                                webView.evaluateJavascript("document.body.contentEditable = 'true'; document.designMode = 'on';", null)
                            } else {
                                webView.evaluateJavascript("document.body.contentEditable = 'false'; document.designMode = 'off';", null)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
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
                        if (onSaveClick != null) {
                            onSaveClick()
                        } else {
                            saveUdfLauncher.launch(displayName)
                        }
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
    var result = html
    result = result.replace(
        Regex("""<meta\s+http-equiv="Content-Security-Policy"[^>]*>""", RegexOption.IGNORE_CASE),
        ""
    )
    if (!result.contains("contenteditable", ignoreCase = true)) {
        result = result.replace("<body", "<body contenteditable=\"true\"", ignoreCase = true)
        result = result.replace("class=\"udf-page\"", "class=\"udf-page\" contenteditable=\"true\"", ignoreCase = true)
        result = result.replace("class='udf-page'", "class='udf-page' contenteditable='true'", ignoreCase = true)
    }
    return result
}