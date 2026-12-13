package io.github.bearyjd.metrologie.feature.viewfinder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.bearyjd.metrologie.perception.fiducial.PageSize

/** File format of a shared board. PDF carries the exact page size, so it is the one to print. */
enum class BoardFormat { PDF, SVG }

/** Which board: the plain grid, or the ring with a blank stage for photographing a part (ADR-0013). */
enum class BoardKind { GRID, STAGE }

/** "Share printable board" rows: PDF (recommended) and SVG for A4 or Letter, through the host's share mechanism, with the printing caveat. Hidden when [onShare] is null. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShareBoardSection(onShare: ((PageSize, BoardFormat, BoardKind) -> Unit)?, modifier: Modifier = Modifier) {
    if (onShare == null) return
    var open by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).testTag("share_board"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        androidx.compose.material3.TextButton({ open = !open }, Modifier.heightIn(min = 48.dp).testTag("share_board_toggle")) {
            Text(stringResource(if (open) R.string.vf_boards_hide else R.string.vf_boards_show))
        }
        if (!open) return@Column
        Text(stringResource(R.string.vf_share_title), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(R.string.vf_share_caveat), style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("share_board_caveat"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button({ onShare(PageSize.A4, BoardFormat.PDF, BoardKind.GRID) }, Modifier.heightIn(min = 48.dp).testTag("share_board_a4_pdf")) { Text(stringResource(R.string.vf_share_a4_pdf)) }
            Button({ onShare(PageSize.LETTER, BoardFormat.PDF, BoardKind.GRID) }, Modifier.heightIn(min = 48.dp).testTag("share_board_letter_pdf")) { Text(stringResource(R.string.vf_share_letter_pdf)) }
            OutlinedButton({ onShare(PageSize.A4, BoardFormat.SVG, BoardKind.GRID) }, Modifier.heightIn(min = 48.dp).testTag("share_board_a4_svg")) { Text(stringResource(R.string.vf_share_a4_svg)) }
            OutlinedButton({ onShare(PageSize.LETTER, BoardFormat.SVG, BoardKind.GRID) }, Modifier.heightIn(min = 48.dp).testTag("share_board_letter_svg")) { Text(stringResource(R.string.vf_share_letter_svg)) }
        }
        Text(stringResource(R.string.vf_share_stage_title), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(R.string.vf_share_stage_note), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton({ onShare(PageSize.A4, BoardFormat.PDF, BoardKind.STAGE) }, Modifier.heightIn(min = 48.dp).testTag("share_stage_a4_pdf")) { Text(stringResource(R.string.vf_stage_a4_pdf)) }
            OutlinedButton({ onShare(PageSize.LETTER, BoardFormat.PDF, BoardKind.STAGE) }, Modifier.heightIn(min = 48.dp).testTag("share_stage_letter_pdf")) { Text(stringResource(R.string.vf_stage_letter_pdf)) }
        }
    }
}
