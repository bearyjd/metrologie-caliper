package io.github.bearyjd.metrologie

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // "High contrast text" system setting; the key is not a public constant (UNVERIFIED on device).
        val highContrast = runCatching { Settings.Secure.getInt(contentResolver, "high_text_contrast_enabled", 0) == 1 }.getOrDefault(false)
        setContent { AppRoot(highContrast) }
    }
}
