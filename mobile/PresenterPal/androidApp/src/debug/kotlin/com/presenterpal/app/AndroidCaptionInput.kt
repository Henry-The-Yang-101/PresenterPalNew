package com.presenterpal.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.presenterpal.app.captions.CaptionListener
import com.presenterpal.app.captions.CaptionSource

/** Experimental Android speech capture. The system service may perform recognition online. */
internal class AndroidCaptionInput(
    private val context: Context,
    private val requestPermission: () -> Unit,
) : CaptionSource {
    private val handler = Handler(Looper.getMainLooper())
    private var listener: CaptionListener? = null
    private var recognizer: SpeechRecognizer? = null
    private var permissionPending = false
    private var generation = 0
    private val restart = Runnable { listen() }

    override fun isAvailable() = SpeechRecognizer.isRecognitionAvailable(context)

    override fun start(listener: CaptionListener) {
        stop()
        this.listener = listener
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            openRecognizer()
        } else if (!permissionPending) {
            permissionPending = true
            requestPermission()
        }
    }

    fun onPermissionResult(granted: Boolean) {
        permissionPending = false
        if (listener == null) return
        if (granted) openRecognizer() else fail("Allow microphone access to use live captions.")
    }

    private fun openRecognizer() {
        val token = generation
        try {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).also { service ->
                service.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        if (token == generation) listener?.onListening()
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        if (token == generation) submit(partialResults)
                    }

                    override fun onResults(results: Bundle?) {
                        if (token != generation) return
                        submit(results)
                        restartAfterUtterance()
                    }

                    override fun onError(error: Int) {
                        if (token != generation) return
                        when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> restartAfterUtterance()
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> fail("Allow microphone access to use live captions.")
                            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                fail("The Android speech service needs a working network connection.")
                            else -> fail("Android speech recognition stopped (error $error). Try starting captions again.")
                        }
                    }

                    override fun onBeginningOfSpeech() = Unit
                    override fun onEndOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })
            }
            listen()
        } catch (_: RuntimeException) {
            fail("Android speech recognition is unavailable on this device.")
        }
    }

    private fun listen() {
        val service = recognizer ?: return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        try {
            service.startListening(intent)
        } catch (_: RuntimeException) {
            fail("Android speech recognition could not start.")
        }
    }

    private fun submit(results: Bundle?) {
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            ?.takeIf(String::isNotBlank)?.let { listener?.onText(it) }
    }

    private fun restartAfterUtterance() {
        handler.removeCallbacks(restart)
        handler.postDelayed(restart, 350)
    }

    private fun fail(message: String) {
        val current = listener
        stop()
        current?.onError(message)
    }

    override fun stop() {
        generation++
        listener = null
        handler.removeCallbacks(restart)
        recognizer?.destroy()
        recognizer = null
    }
}
