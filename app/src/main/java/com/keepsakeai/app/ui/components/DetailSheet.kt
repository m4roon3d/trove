package com.keepsakeai.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.keepsakeai.app.ui.theme.LocalFlow

/**
 * How trove opens things: a sheet that rises to about half the screen (photo, summary, main buttons),
 * swipe up for everything, swipe down to go back to exactly where you were. Back steps one page at a time.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailSheet(
    onDismiss: () -> Unit,
    onBack: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val c = LocalFlow.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = c.base,
        contentColor = c.text,
        scrimColor = Color.Black.copy(alpha = if (c.dark) 0.55f else 0.32f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = c.muted) },
        contentWindowInsets = { WindowInsets(0) },
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
    ) {
        BackHandler { onBack() }
        // Room for the status bar only once the sheet is pulled all the way up.
        val full = state.currentValue == SheetValue.Expanded
        Box(Modifier.fillMaxSize()) {
            content(if (full) Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding() else Modifier.fillMaxSize().navigationBarsPadding())
        }
    }
}
