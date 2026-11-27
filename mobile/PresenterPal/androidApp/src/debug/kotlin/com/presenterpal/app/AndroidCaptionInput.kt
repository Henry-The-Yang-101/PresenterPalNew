package com.presenterpal.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Build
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
    private var audio: CaptionAudioStream? = null
    private var permissionPending = false
    private var generation = 0
    override fun isAvailable() = Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isRecognitionAvailable(context)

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
        if (Build.VERSION.SDK_INT < 33) {
            fail("Live captions require Android 13 or later.")
            return
        }
        try {
            val stream = CaptionAudioStream.open()
            audio = stream
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).also { service ->
                service.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        if (token == generation) listener?.onListening()
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        if (token == generation) submit(partialResults, isFinal = false)
                    }

                    override fun onSegmentResults(segmentResults: Bundle) {
                        if (token == generation) {
                            listener?.onListening()
                            submit(segmentResults, isFinal = true)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        if (token == generation) unsupportedStreaming()
                    }

                    override fun onEndOfSegmentedSession() {
                        if (token == generation) fail("The Android speech stream ended. Start captions to try again.")
                    }

                    override fun onError(error: Int) {
                        if (token != generation) return
                        when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> unsupportedStreaming()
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
            stream.start {
                handler.post {
                    if (token == generation) fail("The Android microphone stream stopped.")
                }
            }
            recognizer?.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, stream.source)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, CaptionAudioStream.Encoding)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, CaptionAudioStream.SampleRate)
                .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE))
        } catch (_: Exception) {
            fail("Android speech recognition could not open the microphone stream.")
        }
    }

    private fun submit(results: Bundle?, isFinal: Boolean) {
        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            ?.let { listener?.onText(it, isFinal) }
    }

    private fun unsupportedStreaming() {
        fail("This Android speech service did not keep the microphone stream open.")
    }

    private fun fail(message: String) {
        val current = listener
        stop()
        current?.onError(message)
    }

    override fun stop() {
        generation++
        listener = null
        recognizer?.destroy()
        recognizer = null
        audio?.close()
        audio = null
    }
}
