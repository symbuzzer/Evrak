package com.avalibeyaz.evrak.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import coil.compose.rememberAsyncImagePainter
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.avalibeyaz.evrak.R
import com.avalibeyaz.evrak.EvrakDateFilter
import com.avalibeyaz.evrak.data.Evrak
import com.avalibeyaz.evrak.data.evrakCacheDir
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    historyList: List<Evrak>,
    onItemClick: (Evrak) -> Unit,
    onDeleteClick: (Evrak) -> Unit,
    onRenameClick: (Evrak, String) -> Unit,
    onDeleteAllClick: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onPrintClick: (Evrak, (Boolean) -> Unit) -> Unit,
    onAboutClick: () -> Unit,
    onExperimentalClick: () -> Unit,
    onFilePicked: (Uri) -> Unit,
    folderSelectionEnabled: Boolean,
    onDisableFolderSelection: () -> Unit,
    selectedFilter: EvrakFilter,
    onFilterChange: (EvrakFilter) -> Unit,
    fileSearchEnabled: Boolean = false,
    dateFilterEnabled: Boolean = false,
    selectedDateFilter: com.avalibeyaz.evrak.EvrakDateFilter = com.avalibeyaz.evrak.EvrakDateFilter.ALL,
    onDateFilterChange: (com.avalibeyaz.evrak.EvrakDateFilter) -> Unit = {},
    historySavingEnabled: Boolean = true,
    onHistorySavingChange: (Boolean) -> Unit = {},
    onNewDocumentCreated: (filePath: String, displayName: String) -> Unit = { _, _ -> },
    onEditClick: (Evrak) -> Unit = { _ -> },
    onFileCreated: (filePath: String, displayName: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isSelectionMode by remember { mutableStateOf(false) }
    val selectedIds = remember { mutableStateListOf<Int>() }
    val selectedFileContexts = remember { mutableStateMapOf<Int, Pair<EvrakFilter, com.avalibeyaz.evrak.EvrakDateFilter>>() }
    var showDeleteSelectedConfirm by remember { mutableStateOf(false) }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }
    var showEvrakLogShareDialog by remember { mutableStateOf(false) }
    var evrakToShare by remember { mutableStateOf<Evrak?>(null) }

    var selectedEvrak by remember { mutableStateOf<Evrak?>(null) }
    var showDeleteConfirm by remember { mutableStateOf<Evrak?>(null) }
    var showRenameDialog by remember { mutableStateOf<Evrak?>(null) }
    var showNewDocumentDialog by remember { mutableStateOf(false) }
    var isExtracting by remember { mutableStateOf(false) }
    var isConverting by remember { mutableStateOf(false) }
    var conversionMessage by remember { mutableStateOf("") }
    val defaultConvertingMessage = stringResource(id = R.string.converting)
    val preparingMessage = stringResource(id = R.string.preparing)
    var isMerging by remember { mutableStateOf(false) }
    var showMergeConfirm by remember { mutableStateOf(false) }
    val mergingMessage = stringResource(id = R.string.merging)
    var isArchiving by remember { mutableStateOf(false) }
    var showArchiveConfirm by remember { mutableStateOf(false) }
    val archivingMessage = stringResource(id = R.string.archiving)
    var showFormatDialog by remember { mutableStateOf<String?>(null) }
    var conversionError by remember { mutableStateOf<String?>(null) }
    var initialUri by remember { mutableStateOf<Uri?>(null) }
    var showFolderMenu by remember { mutableStateOf(false) }

    val sheetState = rememberModalBottomSheetState()
    var showSheet by remember { mutableStateOf(false) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let { treeUri ->
            selectedEvrak?.let { evrak ->
                isExtracting = true
                scope.launch(Dispatchers.IO) {
                    try {
                        context.contentResolver.takePersistableUriPermission(
                            treeUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                        val charset = ZipUtils.determineCharset(evrak.path)
                        ZipUtils.extractZip(context, evrak.path, treeUri, charset)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, context.getString(R.string.extract_success), Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, context.getString(R.string.extract_error), Toast.LENGTH_SHORT).show()
                        }
                    } finally {
                        withContext(Dispatchers.Main) {
                            isExtracting = false
                            selectedEvrak = null
                        }
                    }
                }
            }
        }
    }

    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        uri?.let { destUri ->
            selectedEvrak?.let { evrak ->
                scope.launch(Dispatchers.IO) {
                    withContext(Dispatchers.Main) {
                        conversionMessage = defaultConvertingMessage
                        isConverting = true
                    }
                    try {
                        val tempPdf = File(context.cacheDir, "temp_main_convert.pdf")
                        val result = DocumentConverter.convert(File(evrak.path), tempPdf, context)
                        if (result is DocumentConverter.ConversionResult.Success) {
                            context.contentResolver.openOutputStream(destUri)?.use { output ->
                                tempPdf.inputStream().use { input -> input.copyTo(output) }
                            }
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, context.getString(R.string.save_success), Toast.LENGTH_SHORT).show()
                            }
                        } else if (result is DocumentConverter.ConversionResult.Error) {
                            withContext(Dispatchers.Main) {
                                conversionError = FileErrorUtils.getStandardizedErrorMessage(context, result.message)
                                Toast.makeText(context, context.getString(R.string.save_error), Toast.LENGTH_SHORT).show()
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, context.getString(R.string.save_error), Toast.LENGTH_SHORT).show()
                        }
                    } finally {
                        isConverting = false
                    }
                }
            }
        }
    }

    val saveOriginalLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        uri?.let { destUri ->
            selectedEvrak?.let { evrak ->
                scope.launch(Dispatchers.IO) {
                    try {
                        context.contentResolver.openOutputStream(destUri)?.use { output ->
                            File(evrak.path).inputStream().use { input ->
                                input.copyTo(output)
                            }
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
    }

    var isSearchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var shouldFocusSearch by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    if ((!fileSearchEnabled || historyList.isEmpty()) && isSearchOpen) {
        isSearchOpen = false
        searchQuery = ""
    }

    var isRefreshing by remember { mutableStateOf(false) }

    BackHandler(enabled = isSelectionMode) {
        isSelectionMode = false
        selectedIds.clear()
    }

    BackHandler(enabled = isSearchOpen && !isSelectionMode) {
        isSearchOpen = false
        searchQuery = ""
    }

    BackHandler(enabled = isMerging || isArchiving) { }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = object : ActivityResultContracts.OpenDocument() {
            override fun createIntent(context: Context, input: Array<String>): Intent {
                val intent = super.createIntent(context, input)
                initialUri?.let {
                    intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, it)
                }
                return intent
            }
        }
    ) { uri ->
        uri?.let { onFilePicked(it) }
    }

    fun launchFilePicker(folderUri: Uri? = null) {
        val mimeTypes = arrayOf(
            "application/pdf",
            "image/tiff",
            "image/x-tiff",
            "image/jpeg",
            "image/png",
            "image/gif",
            "image/webp",
            "image/bmp",
            "image/x-ms-bmp",
            "image/x-bmp",
            "image/heic",
            "image/heic-sequence",
            "image/avif",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-excel",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "text/csv",
            "text/comma-separated-values",
            "text/x-csv",
            "text/x-comma-separated-values",
            "application/csv",
            "application/x-csv",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/eyp",
            "application/x-udf",
            "application/udf",
            "application/vnd.udf",
            "text/html",
            "text/plain",
            "application/zip",
            "application/x-zip-compressed",
            "application/x-rar-compressed",
            "application/vnd.rar",
            "application/rar",
            "application/octet-stream"
        )
        initialUri = folderUri
        try {
            openDocumentLauncher.launch(mimeTypes)
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, context.getString(R.string.error_folder_selection_not_supported), Toast.LENGTH_LONG).show()
            onDisableFolderSelection()
            initialUri = null
            openDocumentLauncher.launch(mimeTypes)
        }
    }

    val startOfToday = remember(historyList) {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.timeInMillis
    }

    val startOfYesterday = remember(historyList, startOfToday) {
        val cal = Calendar.getInstance()
        cal.timeInMillis = startOfToday
        cal.add(Calendar.DAY_OF_YEAR, -1)
        cal.timeInMillis
    }

    val searchFiltered = remember(historyList, searchQuery) {
        if (searchQuery.isNotBlank()) {
            val trLocale = Locale.forLanguageTag("tr-TR")
            val query = searchQuery.trim().lowercase(trLocale)
            val asciiQuery = query
                .replace('ç', 'c')
                .replace('ğ', 'g')
                .replace('ı', 'i')
                .replace('ö', 'o')
                .replace('ş', 's')
                .replace('ü', 'u')

            historyList.filter { evrak ->
                val nameLower = evrak.name.lowercase(trLocale)
                if (nameLower.contains(query)) {
                    true
                } else {
                    val asciiName = nameLower
                        .replace('ç', 'c')
                        .replace('ğ', 'g')
                        .replace('ı', 'i')
                        .replace('ö', 'o')
                        .replace('ş', 's')
                        .replace('ü', 'u')
                    asciiName.contains(asciiQuery)
                }
            }
        } else {
            historyList
        }
    }

    val availableDateFilters = remember(historyList, startOfToday, startOfYesterday) {
        val filters = mutableListOf(EvrakDateFilter.ALL)
        if (historyList.any { it.dateOpened >= startOfToday }) {
            filters.add(EvrakDateFilter.TODAY)
        }
        if (historyList.any { it.dateOpened >= startOfYesterday && it.dateOpened < startOfToday }) {
            filters.add(EvrakDateFilter.YESTERDAY)
        }
        if (historyList.any { it.dateOpened < startOfYesterday }) {
            filters.add(EvrakDateFilter.PREVIOUS_DAY)
        }
        filters
    }

    val dateFiltered = remember(searchFiltered, selectedDateFilter, startOfToday, startOfYesterday) {
        when (selectedDateFilter) {
            EvrakDateFilter.ALL -> searchFiltered
            EvrakDateFilter.TODAY -> searchFiltered.filter { it.dateOpened >= startOfToday }
            EvrakDateFilter.YESTERDAY -> searchFiltered.filter { it.dateOpened >= startOfYesterday && it.dateOpened < startOfToday }
            EvrakDateFilter.PREVIOUS_DAY -> searchFiltered.filter { it.dateOpened < startOfYesterday }
        }
    }

    val availableFilters = remember(historyList) {
        val filters = mutableListOf(EvrakFilter.ALL)
        if (historyList.any { it.path.endsWith(".udf", true) }) filters.add(EvrakFilter.UDF)
        if (historyList.any { it.path.endsWith(".pdf", true) }) filters.add(EvrakFilter.PDF)
        if (historyList.any {
                val path = it.path.lowercase()
                path.endsWith(".doc") || path.endsWith(".docx") ||
                        path.endsWith(".xls") || path.endsWith(".xlsx") || path.endsWith(".csv") ||
                        path.endsWith(".ppt") || path.endsWith(".pptx")
            }) filters.add(EvrakFilter.OFFICE)
        if (historyList.any { it.path.endsWith(".tif", true) || it.path.endsWith(".tiff", true) }) filters.add(EvrakFilter.TIFF)
        if (historyList.any { it.path.endsWith(".eyp", true) }) filters.add(EvrakFilter.EYP)
        if (historyList.any {
                val path = it.path.lowercase()
                path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                        path.endsWith(".gif") || path.endsWith(".png") ||
                        path.endsWith(".webp") || path.endsWith(".bmp") ||
                        path.endsWith(".heic") || path.endsWith(".avif")
            }) filters.add(EvrakFilter.IMAGE)
        if (historyList.any {
                val path = it.path.lowercase()
                path.endsWith(".html") || path.endsWith(".htm") ||
                        path.endsWith(".txt") || path.endsWith(".evraklog") || path.endsWith(".zip") || path.endsWith(".rar")
            }) filters.add(EvrakFilter.OTHER)
        filters
    }

    val baseFiltered = remember(dateFiltered, selectedFilter) {
        when (selectedFilter) {
            EvrakFilter.ALL -> dateFiltered
            EvrakFilter.UDF -> dateFiltered.filter { it.path.endsWith(".udf", true) }
            EvrakFilter.PDF -> dateFiltered.filter { it.path.endsWith(".pdf", true) }
            EvrakFilter.OFFICE -> dateFiltered.filter {
                val path = it.path.lowercase()
                path.endsWith(".doc") || path.endsWith(".docx") ||
                        path.endsWith(".xls") || path.endsWith(".xlsx") || path.endsWith(".csv") ||
                        path.endsWith(".ppt") || path.endsWith(".pptx")
            }
            EvrakFilter.TIFF -> dateFiltered.filter { it.path.endsWith(".tif", true) || it.path.endsWith(".tiff", true) }
            EvrakFilter.EYP -> dateFiltered.filter { it.path.endsWith(".eyp", true) }
            EvrakFilter.IMAGE -> dateFiltered.filter {
                val path = it.path.lowercase()
                path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                        path.endsWith(".gif") || path.endsWith(".png") ||
                        path.endsWith(".webp") || path.endsWith(".bmp") ||
                        path.endsWith(".heic") || path.endsWith(".avif")
            }
            EvrakFilter.OTHER -> dateFiltered.filter {
                val path = it.path.lowercase()
                path.endsWith(".html") || path.endsWith(".htm") ||
                        path.endsWith(".txt") || path.endsWith(".evraklog") || path.endsWith(".zip") || path.endsWith(".rar")
            }
        }
    }

    val filteredList = remember(baseFiltered, selectedIds, selectedFileContexts, historyList, isSelectionMode, selectedFilter, selectedDateFilter) {
        if (isSelectionMode && selectedIds.isNotEmpty()) {

            val topPinnedEvraks = historyList.filter { evrak ->
                if (!selectedIds.contains(evrak.id)) return@filter false
                val context = selectedFileContexts[evrak.id]
                context != null && (context.first != selectedFilter || context.second != selectedDateFilter)
            }
            val remainingFiltered = baseFiltered.filter { !topPinnedEvraks.any { top -> top.id == it.id } }
            topPinnedEvraks + remainingFiltered
        } else {
            baseFiltered
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        if (isSelectionMode) {
                            Text(text = "${selectedIds.size}")
                        } else {
                            Text(text = stringResource(id = R.string.app_name))
                        }
                    },
                    navigationIcon = {
                        if (isSelectionMode) {
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.cancel))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(onClick = {
                                    isSelectionMode = false
                                    selectedIds.clear()
                                    selectedFileContexts.clear()
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(id = R.string.cancel))
                                }
                            }
                        }
                    },
                    actions = {
                        if (isSelectionMode) {
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = if (selectedIds.size == filteredList.size) R.string.deselect_all else R.string.select_all))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(onClick = {
                                    if (selectedIds.size == filteredList.size) {
                                        selectedIds.clear()
                                        selectedFileContexts.clear()
                                    } else {
                                        selectedIds.clear()
                                        selectedFileContexts.clear()
                                        filteredList.forEach { evrak ->
                                            selectedIds.add(evrak.id)
                                            selectedFileContexts[evrak.id] = Pair(selectedFilter, selectedDateFilter)
                                        }
                                    }
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.SelectAll,
                                        contentDescription = stringResource(id = if (selectedIds.size == filteredList.size) R.string.deselect_all else R.string.select_all)
                                    )
                                }
                            }

                            val canMerge = selectedIds.size >= 2 && selectedIds.all { id ->
                                val evrak = historyList.find { it.id == id }
                                evrak != null && PdfMerger.canMerge(evrak.path)
                            }
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.merge))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(
                                    onClick = { showMergeConfirm = true },
                                    enabled = canMerge
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PictureAsPdf,
                                        contentDescription = stringResource(id = R.string.merge)
                                    )
                                }
                            }

                            if (selectedIds.isNotEmpty()) {
                                TooltipBox(
                                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                        TooltipAnchorPosition.Above
                                    ),
                                    tooltip = {
                                        PlainTooltip {
                                            Text(stringResource(id = R.string.archive))
                                        }
                                    },
                                    state = rememberTooltipState()
                                ) {
                                    IconButton(onClick = { showArchiveConfirm = true }) {
                                        Icon(
                                            imageVector = Icons.Default.FolderZip,
                                            contentDescription = stringResource(id = R.string.archive)
                                        )
                                    }
                                }
                            }

                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.delete))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) {
                                            showDeleteSelectedConfirm = true
                                        }
                                    },
                                    enabled = selectedIds.isNotEmpty()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Delete,
                                        contentDescription = stringResource(id = R.string.delete),
                                        tint = if (selectedIds.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                    )
                                }
                            }

                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.share))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) {
                                            val selectedEvraks = selectedIds.mapNotNull { id ->
                                                filteredList.find { it.id == id } ?: historyList.find { it.id == id }
                                            }
                                            if (selectedEvraks.size == 1) {
                                                val evrak = selectedEvraks[0]
                                                selectedEvrak = evrak
                                                val path = evrak.path
                                                val isEvrakLog = path.endsWith(".evraklog", true)
                                                val isConvertible = (path.endsWith(".udf", true) ||
                                                        path.endsWith(".tiff", true) ||
                                                        path.endsWith(".tif", true) ||
                                                        path.endsWith(".docx", true) ||
                                                        path.endsWith(".doc", true) ||
                                                        path.endsWith(".xls", true) ||
                                                        path.endsWith(".xlsx", true) ||
                                                        path.endsWith(".csv", true) ||
                                                        path.endsWith(".ppt", true) ||
                                                        path.endsWith(".pptx", true) ||
                                                        path.endsWith(".html", true) ||
                                                        path.endsWith(".htm", true)) && !path.endsWith(".txt", true)

                                                if (isEvrakLog) {
                                                    evrakToShare = evrak
                                                    showEvrakLogShareDialog = true
                                                } else if (isConvertible) {
                                                    showFormatDialog = "share"
                                                } else {
                                                    shareFile(context, evrak)
                                                }
                                            } else {
                                                shareFiles(context, selectedEvraks)
                                            }
                                        }
                                    },
                                    enabled = selectedIds.isNotEmpty()
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = stringResource(id = R.string.share)
                                    )
                                }
                            }
                        } else {
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.new_document))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(onClick = { showNewDocumentDialog = true }) {
                                    Icon(
                                        Icons.Default.Add,
                                        contentDescription = stringResource(id = R.string.new_document),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.open_file))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                Box {
                                    IconButton(onClick = {
                                        if (folderSelectionEnabled) {
                                            showFolderMenu = true
                                        } else {
                                            launchFilePicker()
                                        }
                                    }) {
                                        Icon(
                                            Icons.Default.FileOpen,
                                            contentDescription = stringResource(id = R.string.open_file),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    DropdownMenu(
                                        expanded = showFolderMenu,
                                        onDismissRequest = { showFolderMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(id = R.string.downloads)) },
                                            leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                                            onClick = {
                                                showFolderMenu = false
                                                launchFilePicker(Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload"))
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(id = R.string.documents)) },
                                            leadingIcon = { Icon(Icons.Default.Description, contentDescription = null) },
                                            onClick = {
                                                showFolderMenu = false
                                                launchFilePicker(Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADocuments"))
                                            }
                                        )
                                        if (InstallUtils.isPackageInstalled(context, "com.adalet")) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(id = R.string.celse)) },
                                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                                                onClick = {
                                                    showFolderMenu = false
                                                    val launchIntent = context.packageManager.getLaunchIntentForPackage("com.adalet")
                                                    if (launchIntent != null) {
                                                        context.startActivity(launchIntent)
                                                    } else {
                                                        Toast.makeText(context, context.getString(R.string.celse_launch_failed), Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            if (fileSearchEnabled && historyList.isNotEmpty()) {
                                TooltipBox(
                                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                        TooltipAnchorPosition.Above
                                    ),
                                    tooltip = {
                                        PlainTooltip {
                                            Text(stringResource(id = R.string.search_files))
                                        }
                                    },
                                    state = rememberTooltipState()
                                ) {
                                    IconButton(onClick = {
                                        isSearchOpen = !isSearchOpen
                                        if (!isSearchOpen) {
                                            searchQuery = ""
                                        } else {
                                            shouldFocusSearch = true
                                        }
                                    }) {
                                        Icon(
                                            Icons.Default.Search,
                                            contentDescription = stringResource(id = R.string.search_files),
                                            tint = if (isSearchOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            if (historyList.isNotEmpty()) {
                                TooltipBox(
                                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                        TooltipAnchorPosition.Above
                                    ),
                                    tooltip = {
                                        PlainTooltip {
                                            Text(stringResource(id = R.string.delete))
                                        }
                                    },
                                    state = rememberTooltipState()
                                ) {
                                    IconButton(onClick = { showDeleteAllConfirm = true }) {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = stringResource(id = R.string.delete),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                            TooltipBox(
                                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                                    TooltipAnchorPosition.Above
                                ),
                                tooltip = {
                                    PlainTooltip {
                                        Text(stringResource(id = R.string.about))
                                    }
                                },
                                state = rememberTooltipState()
                            ) {
                                IconButton(onClick = onAboutClick) {
                                    Icon(Icons.Default.Info, contentDescription = stringResource(id = R.string.about))
                                }
                            }
                        }
                    }
                )
                if (fileSearchEnabled && isSearchOpen) {
                    if (shouldFocusSearch) {
                        LaunchedEffect(Unit) {
                            searchFocusRequester.requestFocus()
                            shouldFocusSearch = false
                        }
                    }
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .focusRequester(searchFocusRequester),
                        placeholder = { Text(text = stringResource(id = R.string.search_hint)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = stringResource(id = R.string.cancel),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            } else {
                                IconButton(onClick = {
                                    isSearchOpen = false
                                    searchQuery = ""
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(id = R.string.cancel),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            imeAction = ImeAction.Search
                        ),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                            }
                        )
                    )
                }
            }
        }
    ) { padding ->
        if (historyList.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 24.dp)
                ) {
                    if (historySavingEnabled) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            modifier = Modifier.size(72.dp),
                            tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(id = R.string.no_history),
                            color = MaterialTheme.colorScheme.outline
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    } else {
                        Image(
                            painter = rememberAsyncImagePainter(model = R.mipmap.ic_launcher),
                            contentDescription = null,
                            modifier = Modifier.size(96.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(id = R.string.view_only_mode_desc),
                            color = MaterialTheme.colorScheme.outline,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(id = if (historySavingEnabled) R.string.history_saving_enabled else R.string.history_saving_disabled),
                            color = MaterialTheme.colorScheme.outline,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        var showHistorySavingConfirm by remember { mutableStateOf(false) }
                        Switch(
                            checked = historySavingEnabled,
                            onCheckedChange = { checked ->
                                if (checked) {
                                    showHistorySavingConfirm = true
                                } else {
                                    onHistorySavingChange(false)
                                }
                            }
                        )
                        if (showHistorySavingConfirm) {
                            AlertDialog(
                                onDismissRequest = { showHistorySavingConfirm = false },
                                title = { Text(text = stringResource(id = R.string.history_saving_title)) },
                                text = { Text(text = stringResource(id = R.string.history_saving_confirm_message)) },
                                confirmButton = {
                                    TextButton(
                                        onClick = {
                                            onHistorySavingChange(true)
                                            showHistorySavingConfirm = false
                                        }
                                    ) {
                                        Text(text = stringResource(id = R.string.ok))
                                    }
                                },
                                dismissButton = {
                                    TextButton(
                                        onClick = {
                                            showHistorySavingConfirm = false
                                        }
                                    ) {
                                        Text(text = stringResource(id = R.string.cancel))
                                    }
                                }
                            )
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                FilterSection(
                    dateFilterEnabled = dateFilterEnabled,
                    historyList = historyList,
                    availableDateFilters = availableDateFilters,
                    selectedDateFilter = selectedDateFilter,
                    onDateFilterChange = onDateFilterChange,
                    availableFilters = availableFilters,
                    selectedFilter = selectedFilter,
                    onFilterChange = onFilterChange,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                PullToRefreshBox(
                    isRefreshing = isRefreshing,
                    onRefresh = {
                        scope.launch {
                            isRefreshing = true
                            onRefresh()
                            delay(1000)
                            isRefreshing = false
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    if (filteredList.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(64.dp),
                                    tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = if (searchQuery.isNotBlank()) {
                                        stringResource(id = R.string.no_search_results)
                                    } else {
                                        stringResource(id = R.string.no_filter_results)
                                    },
                                    color = MaterialTheme.colorScheme.outline,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                        }
                    } else {
                        EvrakLazyContent(
                            filteredList = filteredList,
                            isSelectionMode = isSelectionMode,
                            selectedIds = selectedIds,
                            onToggleSelect = { id ->
                                if (selectedIds.contains(id)) {
                                    selectedIds.remove(id)
                                    selectedFileContexts.remove(id)
                                    if (selectedIds.isEmpty()) {
                                        isSelectionMode = false
                                    }
                                } else {
                                    selectedIds.add(id)
                                    selectedFileContexts[id] = Pair(selectedFilter, selectedDateFilter)
                                }
                            },
                            onItemClick = onItemClick,
                            onLongClick = { evrak ->
                                if (!isSelectionMode) {
                                    isSelectionMode = true
                                    selectedIds.add(evrak.id)
                                    selectedFileContexts[evrak.id] = Pair(selectedFilter, selectedDateFilter)
                                }
                            },
                            onSwipe = { evrak ->
                                selectedEvrak = evrak
                                showSheet = true
                            }
                        )
                    }
                }
            }
        }
    }

    if (showSheet && (selectedEvrak != null)) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
            ) {
                Text(
                    text = selectedEvrak!!.name,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.titleMedium
                )
                HorizontalDivider()
                Spacer(modifier = Modifier.height(4.dp))

                if (selectedEvrak!!.path.endsWith(".zip", true) || selectedEvrak!!.path.endsWith(".rar", true)) {
                    OptionItem(
                        icon = Icons.Default.Unarchive,
                        label = stringResource(id = R.string.extract_archive),
                        onClick = {
                            showSheet = false
                            Toast.makeText(context, context.getString(R.string.select_extraction_location), Toast.LENGTH_LONG).show()
                            folderPickerLauncher.launch(null)
                        }
                    )
                }

                if (selectedEvrak!!.path.endsWith(".udf", true) || selectedEvrak!!.path.endsWith(".docx", true)) {
                    OptionItem(
                        icon = Icons.Default.Edit,
                        label = stringResource(id = R.string.edit),
                        onClick = {
                            showSheet = false
                            onEditClick(selectedEvrak!!)
                        }
                    )
                }

                OptionItem(
                    icon = Icons.AutoMirrored.Filled.OpenInNew,
                    label = stringResource(id = R.string.open_with),
                    onClick = {
                        showSheet = false
                        openFileWith(context, selectedEvrak!!)
                    }
                )

                OptionItem(
                    icon = Icons.Default.Share,
                    label = stringResource(id = R.string.share),
                    onClick = {
                        val path = selectedEvrak!!.path
                        val isEvrakLog = path.endsWith(".evraklog", true)
                        val isConvertible = (path.endsWith(".udf", true) ||
                                path.endsWith(".tiff", true) ||
                                path.endsWith(".tif", true) ||
                                path.endsWith(".docx", true) ||
                                path.endsWith(".doc", true) ||
                                path.endsWith(".xls", true) ||
                                path.endsWith(".xlsx", true) ||
                                path.endsWith(".csv", true) ||
                                path.endsWith(".ppt", true) ||
                                path.endsWith(".pptx", true) ||
                                path.endsWith(".html", true) ||
                                path.endsWith(".htm", true)) && !path.endsWith(".txt", true)

                        if (isEvrakLog) {
                            showSheet = false
                            evrakToShare = selectedEvrak
                            showEvrakLogShareDialog = true
                        } else if (isConvertible) {
                            showFormatDialog = "share"
                            showSheet = false
                        } else {
                            showSheet = false
                            shareFile(context, selectedEvrak!!)
                        }
                    }
                )

                OptionItem(
                    icon = Icons.Default.Save,
                    label = stringResource(id = R.string.save),
                    onClick = {
                        val path = selectedEvrak!!.path
                        val isConvertible = (path.endsWith(".udf", true) ||
                                path.endsWith(".tiff", true) ||
                                path.endsWith(".tif", true) ||
                                path.endsWith(".docx", true) ||
                                path.endsWith(".doc", true) ||
                                path.endsWith(".xls", true) ||
                                path.endsWith(".xlsx", true) ||
                                path.endsWith(".csv", true) ||
                                path.endsWith(".ppt", true) ||
                                path.endsWith(".pptx", true) ||
                                path.endsWith(".html", true) ||
                                path.endsWith(".htm", true)) && !path.endsWith(".txt", true)

                        if (isConvertible) {
                            showFormatDialog = "save"
                            showSheet = false
                        } else {
                            showSheet = false
                            saveOriginalLauncher.launch(selectedEvrak!!.name)
                        }
                    }
                )

                if (!selectedEvrak!!.path.endsWith(".zip", true) && !selectedEvrak!!.path.endsWith(".rar", true) && !selectedEvrak!!.path.endsWith(".eyp", true) && !selectedEvrak!!.path.endsWith(".evraklog", true)) {
                    OptionItem(
                        icon = Icons.Default.Print,
                        label = stringResource(id = R.string.print),
                        onClick = {
                            showSheet = false
                            onPrintClick(selectedEvrak!!) { converting ->
                                conversionMessage = preparingMessage
                                isConverting = converting
                            }
                        }
                    )
                }

                OptionItem(
                    icon = Icons.Default.Edit,
                    label = stringResource(id = R.string.rename),
                    onClick = {
                        showSheet = false
                        showRenameDialog = selectedEvrak
                    }
                )

                OptionItem(
                    icon = Icons.Default.Delete,
                    label = stringResource(id = R.string.delete),
                    color = MaterialTheme.colorScheme.error,
                    onClick = {
                        showSheet = false
                        showDeleteConfirm = selectedEvrak
                    }
                )
            }
        }
    }

    if (showDeleteConfirm != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = null },
            title = { Text(text = stringResource(id = R.string.delete)) },
            text = { Text(text = stringResource(id = R.string.confirm_delete)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteClick(showDeleteConfirm!!)
                        showDeleteConfirm = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(text = stringResource(id = R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = null }) {
                    Text(text = stringResource(id = R.string.cancel))
                }
            }
        )
    }

    if (showRenameDialog != null) {
        val initialName = showRenameDialog!!.name.substringBeforeLast(".")
        var textFieldValue by remember {
            mutableStateOf(
                TextFieldValue(
                    text = initialName,
                    selection = TextRange(0, initialName.length)
                )
            )
        }
        val focusRequester = remember { FocusRequester() }
        val keyboardController = LocalSoftwareKeyboardController.current

        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
            delay(100)
            keyboardController?.show()
        }

        AlertDialog(
            onDismissRequest = { showRenameDialog = null },
            title = { Text(text = stringResource(id = R.string.rename_title)) },
            text = {
                OutlinedTextField(
                    value = textFieldValue,
                    onValueChange = { textFieldValue = it },
                    label = { Text(text = stringResource(id = R.string.rename_hint)) },
                    maxLines = 3,
                    visualTransformation = fileNameVisualTransformation,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (textFieldValue.text.isNotBlank()) {
                            onRenameClick(showRenameDialog!!, textFieldValue.text)
                        }
                        showRenameDialog = null
                    }
                ) {
                    Text(text = stringResource(id = R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = null }) {
                    Text(text = stringResource(id = R.string.cancel))
                }
            }
        )
    }

    if (showNewDocumentDialog) {
        val newDocumentName = stringResource(id = R.string.new_document)
        val initialText = remember(showNewDocumentDialog) {
            val timestamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault()).format(Date())
            "$newDocumentName $timestamp"
        }
        var textFieldValue by remember(showNewDocumentDialog) {
            mutableStateOf(
                TextFieldValue(
                    text = initialText,
                    selection = TextRange(0, initialText.length)
                )
            )
        }
        var isUdfSelected by remember(showNewDocumentDialog) { mutableStateOf(true) }
        val focusRequester = remember { FocusRequester() }
        val keyboardController = LocalSoftwareKeyboardController.current

        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
            delay(100)
            keyboardController?.show()
        }

        AlertDialog(
            onDismissRequest = { showNewDocumentDialog = false },
            title = { Text(text = stringResource(id = R.string.create_new_document)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = textFieldValue,
                        onValueChange = { textFieldValue = it },
                        label = { Text(text = stringResource(id = R.string.document_name)) },
                        maxLines = 3,
                        visualTransformation = fileNameVisualTransformation,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    listOf(
                        true to R.string.udf_checkbox_label,
                        false to R.string.docx_checkbox_label
                    ).forEach { (isUdfOption, labelId) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isUdfSelected = isUdfOption }
                        ) {
                            Checkbox(
                                checked = isUdfSelected == isUdfOption,
                                onCheckedChange = { isUdfSelected = isUdfOption }
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(id = labelId),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val documentName = textFieldValue.text.trim()
                        if (documentName.isNotBlank()) {
                            val extension = if (isUdfSelected) ".udf" else ".docx"
                            val finalFileName = if (documentName.endsWith(extension, ignoreCase = true)) {
                                documentName
                            } else {
                                "$documentName$extension"
                            }
                            val targetFile = File(context.evrakCacheDir(), finalFileName)
                            val created = if (isUdfSelected) {
                                UdfToHtmlConverter.createEmptyUdfFile(targetFile)
                            } else {
                                DocxHtml.createEmpty(targetFile)
                            }
                            if (created) {
                                onNewDocumentCreated(targetFile.absolutePath, finalFileName)
                            }
                        }
                        showNewDocumentDialog = false
                    }
                ) {
                    Text(text = stringResource(id = R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewDocumentDialog = false }) {
                    Text(text = stringResource(id = R.string.cancel))
                }
            }
        )
    }

    if (showFormatDialog != null && selectedEvrak != null) {
        val ext = selectedEvrak!!.path.substringAfterLast(".").uppercase()
        FormatSelectionDialog(
            extension = ext,
            onDismiss = { showFormatDialog = null },
            onFormatSelected = { usePdf ->
                if (showFormatDialog == "save") {
                    if (usePdf) {
                        val newName = selectedEvrak!!.name.substringBeforeLast(".") + ".pdf"
                        savePdfLauncher.launch(newName)
                    } else {
                        saveOriginalLauncher.launch(selectedEvrak!!.name)
                    }
                } else {
                    scope.launch(Dispatchers.IO) {
                        if (usePdf) {
                            withContext(Dispatchers.Main) {
                                conversionMessage = defaultConvertingMessage
                                isConverting = true
                            }
                            try {
                                val pdfName = selectedEvrak!!.name.substringBeforeLast(".") + ".pdf"
                                val tempPdf = File(context.cacheDir, pdfName)
                                val result = DocumentConverter.convert(File(selectedEvrak!!.path), tempPdf, context)
                                if (result is DocumentConverter.ConversionResult.Success) {
                                    DocumentConverter.shareFile(context, tempPdf, "application/pdf")
                                } else if (result is DocumentConverter.ConversionResult.Error) {
                                    withContext(Dispatchers.Main) {
                                        conversionError = FileErrorUtils.getStandardizedErrorMessage(context, result.message)
                                    }
                                }
                            } finally {
                                isConverting = false
                            }
                        } else {
                            shareFile(context, selectedEvrak!!)
                        }
                    }
                }
            }
        )
    }

    if (showMergeConfirm) {
        val mergedBaseName = stringResource(id = R.string.merged_document_name)
        AlertDialog(
            onDismissRequest = { showMergeConfirm = false },
            title = { Text(text = stringResource(id = R.string.merge_pdf_title)) },
            text = { Text(text = stringResource(id = R.string.confirm_merge_pdf)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMergeConfirm = false
                        val toMerge = selectedIds.mapNotNull { id -> historyList.find { it.id == id } }
                        conversionMessage = mergingMessage
                        isMerging = true
                        isConverting = true
                        scope.launch {
                            val timestamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault()).format(Date())
                            val fileName = "$mergedBaseName $timestamp.pdf"
                            try {
                                val result = PdfMerger.merge(context, toMerge, fileName)
                                if (result is DocumentConverter.ConversionResult.Success) {
                                    selectedIds.clear()
                                    selectedFileContexts.clear()
                                    isSelectionMode = false
                                    onFileCreated(result.outputFile.absolutePath, fileName)
                                } else if (result is DocumentConverter.ConversionResult.Error) {
                                    conversionError = result.message
                                }
                            } finally {
                                isMerging = false
                                isConverting = false
                            }
                        }
                    }
                ) {
                    Text(text = stringResource(id = R.string.merge))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMergeConfirm = false }) {
                    Text(text = stringResource(id = R.string.cancel))
                }
            }
        )
    }

    if (showArchiveConfirm) {
        val archiveBaseName = stringResource(id = R.string.archived_document_name)
        AlertDialog(
            onDismissRequest = { showArchiveConfirm = false },
            title = { Text(text = stringResource(id = R.string.archive_zip_title)) },
            text = { Text(text = stringResource(id = R.string.confirm_archive_zip)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showArchiveConfirm = false
                        val toArchive = selectedIds.mapNotNull { id -> historyList.find { it.id == id } }
                        conversionMessage = archivingMessage
                        isArchiving = true
                        isConverting = true
                        scope.launch {
                            val timestamp = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault()).format(Date())
                            val fileName = "$archiveBaseName $timestamp.zip"
                            try {
                                val result = ZipArchiver.archive(context, toArchive, fileName)
                                if (result is DocumentConverter.ConversionResult.Success) {
                                    selectedIds.clear()
                                    selectedFileContexts.clear()
                                    isSelectionMode = false
                                    onFileCreated(result.outputFile.absolutePath, fileName)
                                } else if (result is DocumentConverter.ConversionResult.Error) {
                                    conversionError = result.message
                                }
                            } finally {
                                isArchiving = false
                                isConverting = false
                            }
                        }
                    }
                ) {
                    Text(text = stringResource(id = R.string.archive))
                }
            },
            dismissButton = {
                TextButton(onClick = { showArchiveConfirm = false }) {
                    Text(text = stringResource(id = R.string.cancel))
                }
            }
        )
    }

    WaitScreenOverlay(
        show = isConverting || isExtracting,
        message = if (isExtracting) stringResource(id = R.string.extracting) else conversionMessage
    )

    if (conversionError != null) {
        ErrorDialog(
            errorMessage = conversionError!!,
            onDismiss = { conversionError = null }
        )
    }

    if (showDeleteSelectedConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteSelectedConfirm = false },
            title = { Text(text = stringResource(id = R.string.delete)) },
            text = { Text(text = stringResource(id = R.string.confirm_delete_selected)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedEvraks = selectedIds.mapNotNull { id ->
                            filteredList.find { it.id == id } ?: historyList.find { it.id == id }
                        }
                        for (evrak in selectedEvraks) {
                            onDeleteClick(evrak)
                        }
                        selectedIds.clear()
                        selectedFileContexts.clear()
                        isSelectionMode = false
                        showDeleteSelectedConfirm = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(text = stringResource(id = R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelectedConfirm = false }) {
                    Text(text = stringResource(id = R.string.cancel))
                }
            }
        )
    }

    if (showDeleteAllConfirm) {
        var disableHistorySaving by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showDeleteAllConfirm = false },
            title = { Text(text = stringResource(id = R.string.delete)) },
            text = {
                Column {
                    Text(text = stringResource(id = R.string.confirm_delete_all_message))
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { disableHistorySaving = !disableHistorySaving },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = disableHistorySaving,
                            onCheckedChange = { disableHistorySaving = it }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(id = R.string.do_not_save_to_history),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteAllClick(disableHistorySaving)
                        showDeleteAllConfirm = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(text = stringResource(id = R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllConfirm = false }) {
                    Text(text = stringResource(id = R.string.cancel))
                }
            }
        )
    }

    if (showEvrakLogShareDialog && evrakToShare != null) {
        EvrakLogShareDialog(
            onDismiss = {
                showEvrakLogShareDialog = false
                evrakToShare = null
            },
            onSendToDeveloper = {
                val ev = evrakToShare
                if (ev != null) {
                    shareEvrakLogEmail(context, ev.path, ev.name)
                }
            },
            onShare = {
                val ev = evrakToShare
                if (ev != null) {
                    shareFile(context, ev)
                }
            }
        )
    }
}

private fun shareFile(context: android.content.Context, evrak: Evrak) {
    val file = File(evrak.path)
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = getMimeType(evrak.path)
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share)))
}



@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EvrakItem(
    evrak: Evrak,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    selectionIndex: Int = 0,
    onToggleSelect: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val dateText = remember(evrak.dateOpened) {
        val date = Date(evrak.dateOpened)
        val dateFormat = DateFormat.getDateFormat(context)

        val is24Hour = DateFormat.is24HourFormat(context)
        val timePattern = if (is24Hour) "HH:mm" else "h:mm a"
        val timeFormat = SimpleDateFormat(timePattern, Locale.getDefault())

        "${dateFormat.format(date)} - ${timeFormat.format(date)}"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {
                    if (isSelectionMode) {
                        onToggleSelect()
                    } else {
                        onClick()
                    }
                },
                onLongClick = {
                    if (!isSelectionMode) {
                        onLongClick()
                    }
                }
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isSelectionMode) 4.dp else 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clickable { onToggleSelect() },
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected && selectionIndex > 0) {
                        Surface(
                            modifier = Modifier.size(28.dp),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = selectionIndex.toString(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    } else {
                        Checkbox(
                            checked = false,
                            onCheckedChange = { onToggleSelect() },
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(2.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                MiddleEllipsisText(
                    text = evrak.name,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = dateText,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EvrakLazyContent(
    filteredList: List<Evrak>,
    isSelectionMode: Boolean,
    selectedIds: List<Int>,
    onToggleSelect: (Int) -> Unit,
    onItemClick: (Evrak) -> Unit,
    onLongClick: (Evrak) -> Unit,
    onSwipe: (Evrak) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(filteredList, key = { it.id }) { evrak ->
            val isSelected = selectedIds.contains(evrak.id)
            val selectionIndex = if (isSelected) selectedIds.indexOf(evrak.id) + 1 else 0
            if (isSelectionMode) {
                EvrakItem(
                    evrak = evrak,
                    isSelectionMode = true,
                    isSelected = isSelected,
                    selectionIndex = selectionIndex,
                    onToggleSelect = { onToggleSelect(evrak.id) },
                    onClick = { onItemClick(evrak) },
                    onLongClick = { onLongClick(evrak) }
                )
            } else {
                val dismissState = rememberSwipeToDismissBoxState(
                    confirmValueChange = { value ->
                        if (value != SwipeToDismissBoxValue.Settled) {
                            onSwipe(evrak)
                            false
                        } else {
                            true
                        }
                    }
                )

                SwipeToDismissBox(
                    state = dismissState,
                    backgroundContent = {
                        val direction = dismissState.dismissDirection
                        val color = when (direction) {
                            SwipeToDismissBoxValue.StartToEnd -> MaterialTheme.colorScheme.primaryContainer
                            SwipeToDismissBoxValue.EndToStart -> MaterialTheme.colorScheme.primaryContainer
                            else -> androidx.compose.ui.graphics.Color.Transparent
                        }
                        val alignment = when (direction) {
                            SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
                            SwipeToDismissBoxValue.EndToStart -> Alignment.CenterEnd
                            else -> Alignment.Center
                        }
                        val icon = Icons.Default.Menu

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(color, MaterialTheme.shapes.medium)
                                .padding(horizontal = 24.dp),
                            contentAlignment = alignment
                        ) {
                            if (direction != SwipeToDismissBoxValue.Settled) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    },
                    content = {
                        EvrakItem(
                            evrak = evrak,
                            isSelectionMode = false,
                            isSelected = false,
                            onToggleSelect = {},
                            onClick = { onItemClick(evrak) },
                            onLongClick = { onLongClick(evrak) }
                        )
                    }
                )
            }
        }
    }
}

@Composable
fun OptionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = label,
            color = color,
            style = MaterialTheme.typography.bodyLarge
        )
    }
}

private fun shareFiles(context: android.content.Context, evraks: List<Evrak>) {
    val uris = ArrayList<Uri>()
    for (evrak in evraks) {
        val file = File(evrak.path)
        if (file.exists()) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            uris.add(uri)
        }
    }
    if (uris.isEmpty()) return

    val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "*/*"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.share)))
}

@Composable
fun FilterSection(
    dateFilterEnabled: Boolean,
    historyList: List<Evrak>,
    availableDateFilters: List<com.avalibeyaz.evrak.EvrakDateFilter>,
    selectedDateFilter: com.avalibeyaz.evrak.EvrakDateFilter,
    onDateFilterChange: (com.avalibeyaz.evrak.EvrakDateFilter) -> Unit,
    availableFilters: List<EvrakFilter>,
    selectedFilter: EvrakFilter,
    onFilterChange: (EvrakFilter) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (dateFilterEnabled && historyList.isNotEmpty() && availableDateFilters.size > 1) {
            androidx.compose.foundation.lazy.LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(availableDateFilters) { dateFilter ->
                    FilterChip(
                        selected = selectedDateFilter == dateFilter,
                        onClick = { onDateFilterChange(dateFilter) },
                        label = { Text(text = stringResource(id = dateFilter.labelResId)) }
                    )
                }
            }
        }

        if (historyList.isNotEmpty() && availableFilters.size > 1) {
            androidx.compose.foundation.lazy.LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(availableFilters) { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { onFilterChange(filter) },
                        label = { Text(text = stringResource(id = filter.labelResId)) }
                    )
                }
            }
        }
    }
}

enum class EvrakFilter(val labelResId: Int) {
    ALL(R.string.filter_all),
    UDF(R.string.filter_udf),
    PDF(R.string.filter_pdf),
    OFFICE(R.string.filter_office),
    TIFF(R.string.filter_tiff),
    EYP(R.string.filter_eyp),
    IMAGE(R.string.filter_image),
    OTHER(R.string.filter_other)
}

@Composable
fun MiddleEllipsisText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified
) {
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val maxPx = with(density) { constraints.maxWidth }
        val textMeasurer = rememberTextMeasurer()

        val displayText = remember(text, style, maxPx, density) {
            if (maxPx <= 0 || maxPx == Constraints.Infinity) return@remember text

            val fullWidth = textMeasurer.measure(
                text = AnnotatedString(text),
                style = style,
                maxLines = 1
            ).size.width

            if (fullWidth <= maxPx) {
                text
            } else {
                truncateFileNameMiddle(text, style, maxPx, textMeasurer)
            }
        }

        Text(
            text = displayText,
            style = style,
            color = color,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun truncateFileNameMiddle(
    text: String,
    style: TextStyle,
    maxPx: Int,
    textMeasurer: TextMeasurer
): String {
    val lastDotIndex = text.lastIndexOf('.')
    val (baseName, ext, numSuffixChars) = if (lastDotIndex > 0 && lastDotIndex < text.length - 1) {
        val base = text.substring(0, lastDotIndex)
        val extension = text.substring(lastDotIndex)
        val suffixCount = if (base.length > 2) 2 else base.length
        Triple(base, extension, suffixCount)
    } else {
        val suffixCount = if (text.length > 3) 3 else text.length
        Triple(text, "", suffixCount)
    }

    val suffix = baseName.takeLast(numSuffixChars) + ext
    val prefixCandidateBase = baseName.dropLast(numSuffixChars)
    val ellipsis = "..."
    val targetSuffix = ellipsis + suffix

    val targetSuffixWidth = textMeasurer.measure(
        text = AnnotatedString(targetSuffix),
        style = style,
        maxLines = 1
    ).size.width

    if (targetSuffixWidth >= maxPx) {
        return targetSuffix
    }

    var low = 1
    var high = prefixCandidateBase.length
    var bestLen = 0

    while (low <= high) {
        val mid = (low + high) / 2
        val candidate = prefixCandidateBase.substring(0, mid) + targetSuffix
        val candidateWidth = textMeasurer.measure(
            text = AnnotatedString(candidate),
            style = style,
            maxLines = 1
        ).size.width

        if (candidateWidth <= maxPx) {
            bestLen = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }

    return if (bestLen > 0) {
        prefixCandidateBase.substring(0, bestLen) + targetSuffix
    } else {
        targetSuffix
    }
}