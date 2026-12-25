package io.github.bearyjd.metrologie

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            LargeTitle(stringResource(R.string.nav_licences))
            Text(stringResource(R.string.licences_app, BuildConfig.VERSION_NAME), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.licences_source, address), Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp), style = MaterialTheme.typography.bodyMedium)
            // The browser opens it; the app itself has no network access.
            TextButton(modifier = Modifier.padding(horizontal = 4.dp), onClick = { runCatching { uris.openUri(address) }.onFailure { Toast.makeText(context, noBrowser, Toast.LENGTH_LONG).show() } }) { Text(stringResource(R.string.licences_open)) }
        }
        val shown = text
        if (shown == null) item { Text(stringResource(R.string.licences_unreadable), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium) }
        else items(shown) { p ->
            val title = isTitle(p)
            Text(p, if (title) Modifier.padding(horizontal = 16.dp).semantics { heading() } else Modifier.padding(horizontal = 16.dp), style = if (title) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodySmall)
        }
    }
}

/** The titles the build writes (`LicenceTexts.page`), so that a screen reader can jump between them. */
internal fun isTitle(paragraph: String): Boolean = paragraph.startsWith("FROM ") || paragraph.startsWith("LICENCE TEXT: ") ||
    (paragraph.length < 60 && paragraph.trimStart() == paragraph && paragraph.any(Char::isLetter) && paragraph == paragraph.uppercase())

/** Split at blank lines, so that only what is on the screen is laid out. */
internal fun paragraphs(text: String): List<String> = text.split(Regex("\\n[ \\t]*\\n")).map { it.trim('\n') }.filter { it.isNotBlank() }
