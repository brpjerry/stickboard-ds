package dev.stickboard

import android.Manifest
import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.io.IOException
import kotlin.concurrent.thread

/** Listens to the microphone and passes on the words, using the device's speech service. */
class VoiceInput(private val context: Context, private val host: Host) {

    interface Host {
        /** New words are about to come, for wherever the caret is now. */
        fun onVoiceStart()

        /** All words since then: [done] is final, [live] can still change. Returns false to stop listening. */
        fun onHeard(done: String, live: String): Boolean

        /** [listening] or [banner] changed. */
        fun onVoiceChanged()
    }

    private val handler = Handler(Looper.getMainLooper())
    private var session: Session? = null

    /** The microphone is on. */
    val listening get() = session?.open == true

    /** What to tell the user right now: that it listens, the latest words, or what went wrong. */
    var banner: String? = null
        private set

    private val clearBanner = Runnable {
        banner = null
        host.onVoiceChanged()
    }

    /** Starts listening. With [handsFree] it stops by itself once the user has been quiet for a while. */
    fun start(handsFree: Boolean) = start(handsFree, goingOn = false)

    /** [goingOn] when it continues after a sentence, so that silence from here on is no failure. */
    private fun start(handsFree: Boolean, goingOn: Boolean) {
        if (listening) return
        cancel()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return say("Allow the microphone in the StickBoard app")
        }
        val service = SpeechServices.find(context) ?: return say(NEEDS_SETUP)
        banner = "Listening…"
        host.onVoiceStart()
        val started = Session(service, handsFree, goingOn)
        session = started
        started.listen()
        host.onVoiceChanged()
    }

    /** The user is done talking. The last words can still come in. */
    fun finish() {
        session?.finish()
    }

    /** Stops right away, and takes down any message. Words that were already passed on stay. */
    fun cancel() {
        end(null)
        handler.removeCallbacks(clearBanner)
        if (banner != null) clearBanner.run()
    }

    /** Shows [text] for a moment. */
    fun say(text: String) {
        banner = text
        handler.removeCallbacks(clearBanner)
        handler.postDelayed(clearBanner, MESSAGE_MS)
        host.onVoiceChanged()
    }

    private fun end(message: String?) {
        val ended = session ?: return
        session = null
        ended.close()
        banner = null
        if (message != null) say(message) else host.onVoiceChanged()
    }

    private inner class Session(
        private val service: SpeechServices.Found,
        private val handsFree: Boolean,
        private val goingOn: Boolean,
    ) : RecognitionListener {
        /** Listening, as opposed to waiting for the last words. */
        var open = true
            private set
        private val recognizer = SpeechRecognizer.createSpeechRecognizer(context, service.component)
        private val mic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Microphone() else null
        private var done = ""
        private var live = ""
        private val quiet = Runnable { finish() }
        private val giveUp = Runnable { if (session === this) end(null) }

        fun listen() {
            recognizer.setRecognitionListener(this)
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, SpeechServices.language())
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                // Keeps speech on the device.
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Punctuation. Google's service only adds it offline.
                request.putExtra(
                    RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY,
                )
                if (mic?.start(request) == false) return end("Can't use the microphone")
            }
            recognizer.startListening(request)
            waitForWords()
        }

        fun finish() {
            if (!open) return
            open = false
            handler.removeCallbacks(quiet)
            // With audio from us, the service finishes when that ends. Stopping it would cut off the last word.
            if (mic != null) mic.stop() else recognizer.stopListening()
            handler.postDelayed(giveUp, LAST_WORDS_MS)
            banner = (done + live).trim().ifEmpty { null }
            host.onVoiceChanged()
        }

        fun close() {
            open = false
            handler.removeCallbacks(quiet)
            handler.removeCallbacks(giveUp)
            mic?.close()
            recognizer.destroy()
        }

        private fun waitForWords() {
            handler.removeCallbacks(quiet)
            if (handsFree && open) handler.postDelayed(quiet, QUIET_MS)
        }

        private fun heard(final: String, changing: String) {
            if (session !== this) return
            val before = done + live
            if (final.isNotBlank()) done += spaced(final)
            live = if (changing.isBlank()) "" else spaced(changing)
            // Services repeat themselves in silence, which must not keep the microphone on.
            if (done + live != before) waitForWords()
            if (!host.onHeard(done, live)) return end(null)
            (done + live).trim().ifEmpty { null }?.let { banner = it }
            host.onVoiceChanged()
        }

        /** [words] as they go after [done]. */
        private fun spaced(words: String) =
            if (done.isEmpty() || done.last().isWhitespace() || words[0].isWhitespace()) words else " $words"

        override fun onPartialResults(results: Bundle) {
            // Google's service can keep the words it is least sure of apart.
            val unsure = results.getStringArrayList(UNSTABLE_TEXT)?.firstOrNull().orEmpty()
            val words = best(results) + unsure
            if (words.isNotBlank()) heard("", words)
        }

        /** A sentence is final, and the session goes on. */
        override fun onSegmentResults(results: Bundle) = heard(best(results).ifBlank { live }, "")

        override fun onEndOfSegmentedSession() {
            if (session === this) end(null)
        }

        /** The service stops here by itself, on versions of Android or services without segments. */
        override fun onResults(results: Bundle) {
            heard(best(results).ifBlank { live }, "")
            if (session !== this) return
            if (done.isBlank()) return onError(SpeechRecognizer.ERROR_NO_MATCH)
            val goOn = open
            end(null)
            if (goOn) start(handsFree, goingOn = true)
        }

        override fun onError(error: Int) {
            if (session !== this) return
            Log.w(TAG, "Speech service ${service.component.flattenToShortString()} failed with error $error")
            end(if (goingOn || (done + live).isNotBlank()) null else messageFor(error))
        }

        private fun messageFor(error: Int) = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> when {
                mic?.silenced == true -> "Another app is using the microphone"
                !service.trusted -> NEEDS_SETUP
                else -> "Didn't catch that"
            }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> NEEDS_SETUP
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                "Your language isn't downloaded: see the StickBoard app"
            else -> "Voice typing failed (error $error)"
        }

        private fun best(results: Bundle) =
            results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    /**
     * Records in this process and hands the audio to the speech service. Recording starts right away and waits
     * in the pipe, so the first word isn't lost while the service gets ready.
     */
    private inner class Microphone {
        private var source: ParcelFileDescriptor? = null

        /** When to stop recording, in uptime milliseconds. */
        @Volatile private var end = Long.MAX_VALUE

        /** Android gave us silence, as it does while another app is in a call. */
        @Volatile var silenced = false
            private set

        /** Adds the audio to [request]. Returns false if there is no microphone to record from. */
        @SuppressLint("MissingPermission") // VoiceInput.start checks it.
        @TargetApi(Build.VERSION_CODES.TIRAMISU)
        fun start(request: Intent): Boolean {
            val size = maxOf(BYTES_PER_SECOND, AudioRecord.getMinBufferSize(RATE, CHANNEL, ENCODING))
            val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, CHANNEL, ENCODING, size)
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return false
            }
            val (read, write) = ParcelFileDescriptor.createPipe()
            source = read
            request.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, ENCODING)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                // One session for as long as there is audio, however long the user pauses.
                .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            recorder.startRecording()
            thread(name = "microphone") { record(recorder, write) }
            return true
        }

        private fun record(recorder: AudioRecord, write: ParcelFileDescriptor) {
            val buffer = ByteArray(BYTES_PER_SECOND / 20)
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { out ->
                    while (SystemClock.uptimeMillis() < end) {
                        val n = recorder.read(buffer, 0, buffer.size)
                        if (n <= 0) break
                        out.write(buffer, 0, n)
                        silenced = recorder.activeRecordingConfiguration?.isClientSilenced == true
                    }
                }
            } catch (e: IOException) {
                Log.i(TAG, "The speech service stopped listening: ${e.message}")
            } finally {
                recorder.release()
            }
        }

        /** Stops a moment from now, because people let go of the button during their last word. */
        fun stop() {
            end = SystemClock.uptimeMillis() + TAIL_MS
        }

        /**
         * Stops now. Our end of the pipe closes a little later: the request that holds it may still be on its
         * way to the service. That also frees the recording thread if the service doesn't read.
         */
        fun close() {
            end = 0
            source?.let { handler.postDelayed({ it.close() }, CLOSE_DELAY_MS) }
            source = null
        }
    }

    private companion object {
        const val TAG = "StickBoard"
        const val NEEDS_SETUP = "Voice typing needs setup: see the StickBoard app"

        /** Sent by Google's service next to the results: words that follow them but may well change. */
        const val UNSTABLE_TEXT = "android.speech.extra.UNSTABLE_TEXT"
        const val MESSAGE_MS = 3000L
        const val LAST_WORDS_MS = 3000L
        const val QUIET_MS = 10_000L
        const val TAIL_MS = 250L
        const val CLOSE_DELAY_MS = 1000L
        const val RATE = 16_000
        const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT
        const val BYTES_PER_SECOND = RATE * 2
    }
}
