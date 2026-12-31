package com.avalibeyaz.evrak

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.avalibeyaz.evrak.ui.*
import com.avalibeyaz.evrak.ui.theme.EvrakTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File

class DocumentActivity : AppCompatActivity() {
    private val viewModel: MainViewModel by viewModels()
    private var currentIntentState by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        android.webkit.WebView.enableSlowWholeDocumentDraw()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        lifecycleScope.launch(Dispatchers.IO) {
            LibreOfficeManager.init(applicationContext)
        }

        currentIntentState = if (savedInstanceState == null) intent else null

        setContent {
            val activeIntent = currentIntentState
            val context = androidx.compose.ui.platform.LocalContext.current
            var isDisclaimerAccepted by remember {
                mutableStateOf(com.avalibeyaz.evrak.data.DisclaimerManager.isDisclaimerAccepted(context))
            }

            EvrakTheme {
                if (!isDisclaimerAccepted) {
                    DisclaimerDialog(
                        onAccept = {
                            isDisclaimerAccepted = true
                        },
                        onDecline = {
                            finish()
                        }
                    )
                } else {
                    val navController = rememberNavController()
                    var documentError by remember { mutableStateOf<String?>(null) }
                    var isProcessingIntent by remember(activeIntent) { mutableStateOf(activeIntent != null) }

                    LaunchedEffect(activeIntent) {
                        if (activeIntent == null) {
                            isProcessingIntent = false
                            return@LaunchedEffect
                        }

                        val filePathExtra = activeIntent.getStringExtra("file_path") ?: ""
                        val displayNameExtra = activeIntent.getStringExtra("display_name") ?: ""
                        val editModeExtra = activeIntent.getBooleanExtra("edit_mode", false)
                        val uriExtra: Uri? = activeIntent.documentUri()

                        if ((uriExtra != null && isDirectoryUri(uriExtra)) || (filePathExtra.isNotEmpty() && File(filePathExtra).isDirectory)) {
                            finish()
                            return@LaunchedEffect
                        }

                        val isExternal = activeIntent.isExternalOpenIntent()

                        if (filePathExtra.isNotEmpty()) {
                            if (isExternal) {
                                showOpenedWithEvrakToast()
                            }
                            viewModel.ensureEvrak(filePathExtra, displayNameExtra) { evrak ->
                                setDocumentTaskDescription(evrak.name)
                                isProcessingIntent = false
                                navController.navigate("viewer/${Uri.encode(evrak.path)}/${Uri.encode(evrak.name)}?editMode=$editModeExtra") {
                                    popUpTo(navController.graph.startDestinationId) { inclusive = true }
                                }
                            }
                        } else if (uriExtra != null) {
                            try {
                                contentResolver.takePersistableUriPermission(
                                    uriExtra,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            } catch (_: Exception) {}

                            viewModel.openDocument(
                                uri = uriExtra,
                                resolver = contentResolver,
                                onError = { error ->
                                    documentError = error
                                    isProcessingIntent = false
                                },
                                onOpened = { evrak ->
                                    if (isExternal) {
                                        showOpenedWithEvrakToast()
                                    }
                                    setDocumentTaskDescription(evrak.name)
                                    isProcessingIntent = false
                                    navController.navigate("viewer/${Uri.encode(evrak.path)}/${Uri.encode(evrak.name)}") {
                                        popUpTo(navController.graph.startDestinationId) { inclusive = true }
                                    }
                                }
                            )
                        } else {
                            isProcessingIntent = false
                            finish()
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = "document_processor"
                    ) {
                        composable("document_processor") {
                            WaitScreenOverlay(
                                show = isProcessingIntent,
                                message = stringResource(id = R.string.loading)
                            )
                        }
                        composable(
                            route = "viewer/{filePath}/{displayName}?forceText={forceText}&editMode={editMode}",
                            arguments = listOf(
                                navArgument("filePath") { type = NavType.StringType },
                                navArgument("displayName") { type = NavType.StringType },
                                navArgument("forceText") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                },
                                navArgument("editMode") {
                                    type = NavType.BoolType
                                    defaultValue = false
                                }
                            )
                        ) { backStackEntry ->
                            val filePath = backStackEntry.arguments?.getString("filePath") ?: ""
                            val displayName = backStackEntry.arguments?.getString("displayName") ?: ""
                            val forceText = backStackEntry.arguments?.getBoolean("forceText") ?: false
                            val editMode = backStackEntry.arguments?.getBoolean("editMode") ?: false

                            val onBackSafe = {
                                val historySavingEnabled = getSharedPreferences("evrak_prefs", android.content.Context.MODE_PRIVATE).getBoolean("history_saving_enabled", true)
                                if (!historySavingEnabled && filePath.isNotEmpty()) {
                                    try { File(filePath).delete() } catch (_: Exception) {}
                                }
                                if (backStackEntry.lifecycle.currentState == androidx.lifecycle.Lifecycle.State.RESUMED) {
                                    if (!navController.popBackStack()) {
                                        if (!historySavingEnabled) {
                                            finishAndRemoveTask()
                                        } else {
                                            finish()
                                        }
                                    }
                                }
                            }

                            val onRenameSafe: (String) -> Unit = { newName ->
                                viewModel.renameDocument(filePath, displayName, newName) { updated ->
                                    setDocumentTaskDescription(updated.name)
                                    navController.navigate("viewer/${Uri.encode(updated.path)}/${Uri.encode(updated.name)}?forceText=$forceText") {
                                        popUpTo("viewer/${Uri.encode(filePath)}/${Uri.encode(displayName)}?forceText=$forceText") { inclusive = true }
                                    }
                                }
                            }

                            LaunchedEffect(filePath, displayName) {
                                if (displayName.isNotEmpty()) {
                                    setDocumentTaskDescription(displayName)
                                }
                                viewModel.ensureEvrak(filePath, displayName) { _ -> }
                            }

                            DocumentViewerContent(
                                filePath = filePath,
                                displayName = displayName,
                                forceText = forceText,
                                editMode = editMode,
                                onBack = onBackSafe,
                                onShare = { shareFile(filePath) },
                                onRename = onRenameSafe,
                                onTryAsText = {
                                    navController.navigate("viewer/${Uri.encode(filePath)}/${Uri.encode(displayName)}?forceText=true") {
                                        popUpTo("viewer/${Uri.encode(filePath)}/${Uri.encode(displayName)}") { inclusive = true }
                                    }
                                },
                                onEntryClick = { entryPath, entryName ->
                                    viewModel.ensureEvrak(entryPath, entryName) { evrak ->
                                        setDocumentTaskDescription(evrak.name)
                                        navController.navigate("viewer/${Uri.encode(evrak.path)}/${Uri.encode(evrak.name)}")
                                    }
                                },
                                viewModel = viewModel
                            )
                        }
                    }

                    if (documentError != null) {
                        ErrorDialog(
                            errorMessage = documentError!!,
                            viewModel = viewModel,
                            onDismiss = {
                                documentError = null
                                if (navController.currentDestination?.route == "document_processor") {
                                    finish()
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        currentIntentState = intent
    }

    private fun isDirectoryUri(uri: Uri): Boolean {
        try {
            if (uri.scheme == "file") {
                val path = uri.path
                if (path != null && File(path).isDirectory) {
                    return true
                }
            }
            val mimeType = try { contentResolver.getType(uri) } catch (_: Exception) { null }
            if (mimeType == android.provider.DocumentsContract.Document.MIME_TYPE_DIR || mimeType?.startsWith("vnd.android.cursor.dir") == true) {
                return true
            }
            val docFile = androidx.documentfile.provider.DocumentFile.fromSingleUri(this, uri)
            if (docFile?.isDirectory == true) {
                return true
            }
        } catch (_: Exception) {}
        return false
    }

    private fun setDocumentTaskDescription(title: String) {
        val taskTitle = "${getString(R.string.app_name)} - $title"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setTaskDescription(
                ActivityManager.TaskDescription.Builder()
                    .setLabel(taskTitle)
                    .build()
            )
        } else {
            @Suppress("DEPRECATION")
            setTaskDescription(ActivityManager.TaskDescription(taskTitle))
        }
    }

    private fun shareFile(filePath: String) {
        val file = File(filePath)
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(
            this,
            "$packageName.fileprovider",
            file
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = getMimeType(filePath)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.share)))
    }
}

@Composable
private fun DocumentViewerContent(
    filePath: String,
    displayName: String,
    forceText: Boolean,
    editMode: Boolean = false,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onRename: (String) -> Unit,
    onTryAsText: () -> Unit,
    onEntryClick: (String, String) -> Unit,
    viewModel: MainViewModel
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val onDelete = {
        viewModel.ensureEvrak(filePath, displayName) { evrak ->
            viewModel.deleteEvrak(evrak)
        }
        try { File(filePath).delete() } catch (_: Exception) {}
        context.findActivity()?.finishAndRemoveTask() ?: onBack()
    }

    val isPdf = filePath.endsWith(".pdf", ignoreCase = true)
    val isTiff = filePath.endsWith(".tif", ignoreCase = true) ||
            filePath.endsWith(".tiff", ignoreCase = true)
    val isImage = filePath.endsWith(".png", true) ||
            filePath.endsWith(".jpg", true) ||
            filePath.endsWith(".jpeg", true) ||
            filePath.endsWith(".gif", true) ||
            filePath.endsWith(".webp", true) ||
            filePath.endsWith(".bmp", true) ||
            filePath.endsWith(".heic", true) ||
            filePath.endsWith(".avif", true)

    val isOffice = filePath.endsWith(".docx", true) ||
            filePath.endsWith(".doc", true)

    val isExcel = filePath.endsWith(".xlsx", true) ||
            filePath.endsWith(".xls", true)

    val isCsv = filePath.endsWith(".csv", true)

    val isPowerPoint = filePath.endsWith(".pptx", true) ||
            filePath.endsWith(".ppt", true)

    val isUdf = filePath.endsWith(".udf", true)

    val isHtml = filePath.endsWith(".html", true) ||
            filePath.endsWith(".htm", true)

    val isText = filePath.endsWith(".txt", ignoreCase = true) || filePath.endsWith(".evraklog", ignoreCase = true)

    val isZip = filePath.endsWith(".zip", ignoreCase = true)
    val isRar = filePath.endsWith(".rar", ignoreCase = true)
    val isEyp = filePath.endsWith(".eyp", ignoreCase = true)

    when {
        forceText || isText -> {
            TextViewerScreen(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onDeleteClick = onDelete
            )
        }
        isPdf -> {
            PdfViewerScreen(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onDeleteClick = onDelete
            )
        }
        isTiff -> {
            TiffToPdfLoader(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onDeleteClick = onDelete
            )
        }
        isImage -> {
            ImageViewerScreen(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onDeleteClick = onDelete
            )
        }
        isOffice -> {
            if (filePath.endsWith(".docx", true)) {
                DocxScreen(filePath, displayName, editMode, onBack, onShare, onRename, onDelete)
            } else {
                WordToPdfLoader(
                    filePath = filePath,
                    displayName = displayName,
                    onBackClick = onBack,
                    onShareClick = onShare,
                    onRenameClick = onRename,
                    onDeleteClick = onDelete
                )
            }
        }
        isCsv -> {
            CsvViewerScreen(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onDeleteClick = onDelete
            )
        }
        isExcel -> {
            OfficeToHtmlLoader(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onDeleteClick = onDelete
            )
        }
        isPowerPoint -> {
            WordToPdfLoader(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onDeleteClick = onDelete
            )
        }
        isUdf -> {
            DocumentEditor(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onDeleteClick = onDelete,
                initialEditMode = editMode
            )
        }
        isHtml -> {
            HtmlViewerScreen(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onDeleteClick = onDelete
            )
        }
        isZip || isEyp -> {
            ZipViewerScreen(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onEntryClick = onEntryClick,
                onDeleteClick = onDelete
            )
        }
        isRar -> {
            RarViewerScreen(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onRenameClick = onRename,
                onEntryClick = onEntryClick,
                onDeleteClick = onDelete
            )
        }
        else -> {
            UnsupportedViewerScreen(
                filePath = filePath,
                displayName = displayName,
                onBackClick = onBack,
                onShareClick = onShare,
                onTryAsTextClick = onTryAsText
            )
        }
    }
}
