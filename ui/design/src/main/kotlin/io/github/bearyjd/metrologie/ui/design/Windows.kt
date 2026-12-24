package io.github.bearyjd.metrologie.ui.design

import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.View
import android.view.Window
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Looks at a key before the focused control does; true when the key is taken. The app sets it to the sink of the keyboard-type
 * caliper. A dialog, a sheet and a menu are windows of their own, whose keys the activity never sees, so the functions below ask it
 * there. Use them instead of the ones of Compose (`WindowsTest` in `:app` looks for the others).
 */
val LocalKeyInterceptor = staticCompositionLocalOf<(KeyEvent) -> Boolean> { { false } }

@Composable
fun Dialog(onDismissRequest: () -> Unit, properties: DialogProperties = DialogProperties(), content: @Composable () -> Unit) =
    androidx.compose.ui.window.Dialog(onDismissRequest, properties) { InterceptKeys(); content() }

@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null, title: @Composable (() -> Unit)? = null, text: @Composable (() -> Unit)? = null,
) = androidx.compose.material3.AlertDialog(onDismissRequest, { InterceptKeys(); confirmButton() }, modifier, dismissButton, title = title, text = text)

/** Opens fully: half open, a longer list leaves what is pinned at its end below the edge of the screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullBottomSheet(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) { InterceptKeys(); content() }

/** A menu has no `Window`; its keys are taken on their way to the focused entry. */
@Composable
fun DropdownMenu(expanded: Boolean, onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val intercept = LocalKeyInterceptor.current
    androidx.compose.material3.DropdownMenu(expanded, onDismissRequest, Modifier.onPreviewKeyEvent { intercept(it.nativeKeyEvent) }, content = content)
}

@Composable
private fun InterceptKeys() {
    val view = LocalView.current
    val intercept by rememberUpdatedState(LocalKeyInterceptor.current)
    DisposableEffect(view) {
        val window = generateSequence<Any>(view) { (it as? View)?.parent }.filterIsInstance<DialogWindowProvider>().firstOrNull()?.window
        val before = window?.callback
        val mine = before?.let { KeysFirst(it) { e -> intercept(e) } }
        if (mine != null) window.callback = mine
        onDispose { if (mine != null && window.callback === mine) window.callback = before }
    }
}

/** [base] with [intercept] asked first. The two methods with a body in Java are not covered by Kotlin's delegation and are passed on by hand. */
private class KeysFirst(private val base: Window.Callback, private val intercept: (KeyEvent) -> Boolean) : Window.Callback by base {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = intercept(event) || base.dispatchKeyEvent(event)
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) = base.onProvideKeyboardShortcuts(data, menu, deviceId)
    override fun onPointerCaptureChanged(hasCapture: Boolean) = base.onPointerCaptureChanged(hasCapture)
}
