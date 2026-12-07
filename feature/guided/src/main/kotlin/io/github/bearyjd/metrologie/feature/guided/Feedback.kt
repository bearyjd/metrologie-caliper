package io.github.bearyjd.metrologie.feature.guided

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import android.view.HapticFeedbackConstants
import android.view.View

/** Where [FeedbackEvent]s go. Implementations are cheap and must never throw. */
interface FeedbackSink {
    fun emit(event: FeedbackEvent)
    fun release() {}
}

object NoFeedback : FeedbackSink {
    override fun emit(event: FeedbackEvent) = Unit
}

/** Audible output behind an interface so it can be faked and switched off. */
interface AudioCue {
    fun tone(event: FeedbackEvent)
    fun speak(text: String)
    fun release()
}

/**
 * Haptic click on capture and confirmation (`View.performHapticFeedback`, no VIBRATE permission needed) and
 * optional audible cues. [audible] is read at emit time so a settings toggle takes effect immediately.
 * UNVERIFIED on device: haptic strength and audibility next to a running machine were not tested.
 */
class AndroidFeedback(
    private val view: View,
    private val audio: AudioCue?,
    private val audible: () -> Boolean,
    private val spokenText: (FeedbackEvent) -> String?,
) : FeedbackSink {
    override fun emit(event: FeedbackEvent) {
        runCatching {
            when (event) {
                FeedbackEvent.Captured -> view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                FeedbackEvent.Confirmed -> view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                FeedbackEvent.Conflict -> view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                is FeedbackEvent.NextItem -> Unit
            }
            if (audible() && audio != null) {
                audio.tone(event)
                (if (event is FeedbackEvent.NextItem) event.spoken else spokenText(event))?.let(audio::speak)
            }
        }
    }

    override fun release() { audio?.release() }
}

/** [ToneGenerator] beep plus [TextToSpeech]. Speech initialises asynchronously; speech before it is ready is dropped. */
class ToneAndSpeechCue(context: Context) : AudioCue {
    private val tones: ToneGenerator? = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60) }.getOrNull()
    @Volatile private var ready = false
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status -> ready = status == TextToSpeech.SUCCESS }

    override fun tone(event: FeedbackEvent) {
        val t = when (event) {
            FeedbackEvent.Captured -> ToneGenerator.TONE_PROP_BEEP
            FeedbackEvent.Confirmed -> ToneGenerator.TONE_PROP_ACK
            FeedbackEvent.Conflict -> ToneGenerator.TONE_PROP_NACK
            is FeedbackEvent.NextItem -> return
        }
        tones?.startTone(t, 150)
    }

    override fun speak(text: String) {
        if (ready) tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "guided")
    }

    override fun release() {
        tones?.release()
        tts.stop()
        tts.shutdown()
    }
}
