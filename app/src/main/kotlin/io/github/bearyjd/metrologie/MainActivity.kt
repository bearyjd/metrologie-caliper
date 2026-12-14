package io.github.bearyjd.metrologie

import android.annotation.SuppressLint
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val vm: SessionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // "High contrast text" system setting; the key is not a public constant (UNVERIFIED on device).
        val highContrast = runCatching { Settings.Secure.getInt(contentResolver, "high_text_contrast_enabled", 0) == 1 }.getOrDefault(false)
        setContent { AppRoot(highContrast, vm) }
    }

    /** Foreground only: the activity receives keys just while it is visible. Everything else is the sink's concern. */
    // androidx.core.app.ComponentActivity marks dispatchKeyEvent @RestrictTo (for its key-event dispatcher); overriding it
    // is plain Activity API and the only hook that sees every key before the focused view.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = vm.onKeyEvent(event) || super.dispatchKeyEvent(event)

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        vm.setTopResumed(isTopResumedActivity)
    }

    override fun onStart() { super.onStart(); vm.setForeground(true) }
    override fun onStop() { vm.setForeground(false); super.onStop() }
}
