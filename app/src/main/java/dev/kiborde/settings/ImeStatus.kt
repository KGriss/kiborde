package dev.kiborde.settings

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** Whether Kiborde is enabled in the system settings and whether it is the current keyboard. */
data class ImeStatus(val enabled: Boolean, val selected: Boolean) {
    val ready get() = enabled && selected

    companion object {
        fun read(context: Context): ImeStatus {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            // The debug build has a different applicationId: always compare with our own package name.
            val enabled = imm.enabledInputMethodList.any { it.packageName == context.packageName }
            val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            val selected = current != null && ComponentName.unflattenFromString(current)?.packageName == context.packageName
            return ImeStatus(enabled, selected)
        }

        fun openEnableScreen(context: Context) {
            context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        fun showPicker(context: Context) {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
    }
}

/**
 * Live [ImeStatus]: refreshed on resume, when the window regains focus (the input method picker
 * is a dialog) and by a light poll while visible (the system gives no callback for these settings).
 */
@Composable
fun rememberImeStatus(): ImeStatus {
    val context = LocalContext.current
    var status by remember { mutableStateOf(ImeStatus.read(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current

    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) status = ImeStatus.read(context)
        }
        val focusListener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { status = ImeStatus.read(context) }
        lifecycle.addObserver(observer)
        view.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        onDispose {
            lifecycle.removeObserver(observer)
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
        }
    }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                status = ImeStatus.read(context)
                delay(1000)
            }
        }
    }
    return status
}
