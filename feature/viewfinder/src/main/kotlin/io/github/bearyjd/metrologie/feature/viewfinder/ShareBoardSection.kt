package io.github.bearyjd.metrologie.feature.viewfinder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.perception.fiducial.PageSize

/** "Share printable board" row: A4 or Letter SVG through the host's share mechanism, with the printing caveat. Hidden when [onShare] is null. */
@Composable
internal fun ShareBoardSection(onShare: ((PageSize) -> Unit)?, modifier: Modifier = Modifier) {
    if (onShare == null) return
    Column(modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).testTag("share_board"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.vf_share_title), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(R.string.vf_share_caveat), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("share_board_caveat"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ onShare(PageSize.A4) }, Modifier.heightIn(min = 48.dp).testTag("share_board_a4")) { Text(stringResource(R.string.vf_share_a4)) }
            OutlinedButton({ onShare(PageSize.LETTER) }, Modifier.heightIn(min = 48.dp).testTag("share_board_letter")) { Text(stringResource(R.string.vf_share_letter)) }
        }
    }
}
