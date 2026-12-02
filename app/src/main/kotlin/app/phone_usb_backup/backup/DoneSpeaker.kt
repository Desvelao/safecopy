package app.phone_usb_backup.backup

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.accessibility.AccessibilityManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Says how a run ended out loud ("Say the result out loud"), in the app's language. The speech engine is started for
 * each message and shut down when it has spoken, so it holds nothing between runs. When the phone has no voice for the
 * language, nothing is said: the screen and the notification still show the result.
 */
@Singleton
class DoneSpeaker @Inject constructor(@ApplicationContext private val context: Context) {
    private var tts: TextToSpeech? = null

    /**
     * Speaks [text], unless a screen reader is on while the app is in front: it already reads the result title
     * (a live region), and saying it twice would talk over it.
     */
    fun speak(text: String) {
        val a11y = context.getSystemService(AccessibilityManager::class.java)
        if (a11y?.isTouchExplorationEnabled == true && Notifications.appVisible) return
        val locale = context.resources.configuration.locales[0]
        synchronized(this) {
            tts?.shutdown()
            var engine: TextToSpeech? = null
            engine = TextToSpeech(context) { status ->
                val e = engine ?: return@TextToSpeech
                val usable = status == TextToSpeech.SUCCESS &&
                    e.setLanguage(locale).let { it != TextToSpeech.LANG_MISSING_DATA && it != TextToSpeech.LANG_NOT_SUPPORTED }
                if (!usable) {
                    release(e)
                    return@TextToSpeech
                }
                e.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) = release(e)

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = release(e)
                    override fun onError(utteranceId: String?, errorCode: Int) = release(e)
                })
                if (e.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE) != TextToSpeech.SUCCESS) release(e)
            }
            tts = engine
        }
    }

    private fun release(e: TextToSpeech) {
        synchronized(this) {
            if (tts === e) tts = null
        }
        runCatching { e.shutdown() }
    }

    private companion object {
        const val UTTERANCE = "run-result"
    }
}
