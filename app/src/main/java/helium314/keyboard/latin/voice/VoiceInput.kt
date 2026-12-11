// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.permissions.PermissionsUtil
import helium314.keyboard.latin.utils.Log
import java.util.Locale

/**
 * In-keyboard dictation using the system [SpeechRecognizer] (on Android TV this is the
 * remote-control microphone through the platform recogniser), for devices without a voice IME.
 * The partial transcript is shown in a view the caller places in the suggestion strip; the final
 * transcript is handed to [Listener.onVoiceResult].
 */
class VoiceInput(private val context: Context, private val listener: Listener) {

    interface Listener {
        /** Called on the main thread with the final transcript. */
        fun onVoiceResult(text: String)
        /** Show or hide the live transcript view in the suggestion strip. */
        fun onVoiceStatusView(view: View?)
    }

    private var recognizer: SpeechRecognizer? = null
    private var statusView: TextView? = null
    val isListening get() = recognizer != null

    /** Starts listening, or stops if already listening. Returns false if dictation is unavailable. */
    fun toggle(locale: Locale): Boolean {
        if (isListening) {
            stop()
            return true
        }
        return start(locale)
    }

    fun stop() {
        recognizer?.apply {
            stopListening()
            cancel()
            destroy()
        }
        recognizer = null
        hideStatus()
    }

    private fun hideStatus() {
        if (statusView == null) return
        statusView = null
        listener.onVoiceStatusView(null)
    }

    private fun start(locale: Locale): Boolean {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Log.w(TAG, "no speech recognition service available")
            return false
        }
        if (!PermissionsUtil.checkAllPermissionsGranted(context, Manifest.permission.RECORD_AUDIO)) {
            VoicePermissionActivity.start(context)
            return true
        }
        val view = TextView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            gravity = Gravity.CENTER
            setSingleLine()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(Settings.getValues().mColors.get(ColorType.KEY_TEXT))
            text = context.getString(R.string.voice_listening)
        }
        statusView = view
        listener.onVoiceStatusView(view)

        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { statusView?.setText(R.string.voice_processing) }
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!text.isNullOrBlank()) statusView?.text = text
            }

            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                stop()
                if (!text.isNullOrBlank()) listener.onVoiceResult(text)
            }

            override fun onError(error: Int) {
                Log.w(TAG, "speech recognition error $error")
                val message = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.voice_nothing_heard
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.voice_no_permission
                    else -> R.string.voice_error
                }
                recognizer = null
                sr.destroy()
                val view = statusView ?: return
                view.setText(message)
                // leave the message visible briefly, then go back to suggestions
                view.postDelayed({ if (statusView === view && !isListening) hideStatus() }, 1500)
            }
        })
        recognizer = sr
        sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        })
        return true
    }

    companion object {
        private const val TAG = "VoiceInput"

        /** True if Google Voice Typing (or another shortcut IME) is enabled, or the system has a SpeechRecognizer. */
        @JvmStatic
        fun isAvailable(context: Context): Boolean {
            if (helium314.keyboard.latin.RichInputMethodManager.isInitialized()
                    && helium314.keyboard.latin.RichInputMethodManager.getInstance().isShortcutImeReady) {
                return true
            }
            return SpeechRecognizer.isRecognitionAvailable(context)
        }
    }
}
