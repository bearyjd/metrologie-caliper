package io.github.bearyjd.metrologie.assist

import android.content.Context
import io.github.bearyjd.metrologie.feature.projects.PhoneAssist

/** arcore flavour: the opt-in online lookup (Gemini, Claude or OpenAI key) (ADR-0014). */
fun phoneAssistFor(context: Context): PhoneAssist? = OnlinePhoneAssist(context)
