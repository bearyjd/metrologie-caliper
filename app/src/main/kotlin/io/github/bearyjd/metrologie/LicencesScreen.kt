package io.github.bearyjd.metrologie

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.ui.design.LargeTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The app's licence, where its source is, and the licences of the libraries in it. The build writes the text (`licencePage<Variant>`). */
@Composable
internal fun LicencesScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val uris = LocalUriHandler.current
    val address = stringResource(R.string.source_address)
    val noBrowser = stringResource(R.string.licences_no_browser)
    val text by produceState<List<String>?>(emptyList()) {
        value = withContext(Dispatchers.IO) { runCatching { paragraphs(context.assets.open("licences.txt").use { it.readBytes().decodeToString() }) }.getOrNull() }
    }
    LazyColumn(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            LargeTitle(stringResource(R.string.nav_licences))
            Text(stringResource(R.string.licences_app, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.licences_source, address), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            // The browser opens it; the app itself has no network access.
            TextButton(onClick = { runCatching { uris.openUri(address) }.onFailure { Toast.makeText(context, noBrowser, Toast.LENGTH_LONG).show() } }) { Text(stringResource(R.string.licences_open)) }
        }
        val shown = text
        if (shown == null) item { Text(stringResource(R.string.licences_unreadable), style = MaterialTheme.typography.bodyMedium) }
        else items(shown) { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Split at blank lines, so that only what is on the screen is laid out. */
internal fun paragraphs(text: String): List<String> = text.split(Regex("\\n[ \\t]*\\n")).map { it.trim('\n') }.filter { it.isNotBlank() }
