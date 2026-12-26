package com.avalibeyaz.evrak.ui

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

@Composable
fun DocxScreen(
    filePath: String,
    displayName: String,
    editMode: Boolean,
    onBackClick: () -> Unit,
    onShareClick: () -> Unit,
    onRenameClick: (String) -> Unit,
    onDeleteClick: () -> Unit
) {
    var editing by rememberSaveable(filePath) { mutableStateOf(editMode) }
    if (editing) {
        DocumentEditor(
            filePath = filePath,
            displayName = displayName,
            onBackClick = onBackClick,
            onShareClick = onShareClick,
            initialEditMode = true,
            onEditFinished = { editing = false }
        )
    } else {
        WordToPdfLoader(
            filePath = filePath,
            displayName = displayName,
            onBackClick = onBackClick,
            onShareClick = onShareClick,
            onRenameClick = onRenameClick,
            onDeleteClick = onDeleteClick,
            onEditClick = { editing = true }
        )
    }
}
