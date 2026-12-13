package io.github.bearyjd.metrologie.assist

import android.content.Context
import io.github.bearyjd.metrologie.feature.projects.PhoneAssist

/** foss and airgap: no online assist, no network code (ADR-0014). */
@Suppress("UNUSED_PARAMETER")
fun phoneAssistFor(context: Context): PhoneAssist? = null
