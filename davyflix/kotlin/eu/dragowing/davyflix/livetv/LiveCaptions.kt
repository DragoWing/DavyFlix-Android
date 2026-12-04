package eu.dragowing.davyflix.livetv

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Live Captions for Live TV: speech to text on the channel's own audio.
 *
 * The player's audio sink runs a [TeeAudioProcessor] that hands every decoded
 * PCM buffer to [sink]. While captions are on, those buffers are mixed to
 * mono 16 kHz 16-bit and written into a pipe that Android's
 * [SpeechRecognizer] reads as its audio source
 * ([RecognizerIntent.EXTRA_AUDIO_SOURCE], Android 13+), so the microphone is
 * never used. Results stream back as partial and segment results.
 *
 * Limits, shown to the viewer as a message: it needs Android 13 or newer and
 * a recognition service that accepts an app audio source (many Android TV
 * devices, NVIDIA Shield on Android 11 among them, have neither), and audio
 * passed through undecoded to an AV receiver never reaches the processor.
 */
@OptIn(markerClass = [UnstableApi::class])
class LiveCaptionEngine(
    private val context: Context,
    private val onText: (String) -> Unit,
    private val onState: (State, String?) -> Unit,
) {
    enum class State { Off, Starting, Listening, Unavailable, Failed }

    private val main = Handler(Looper.getMainLooper())

    /** Install in the player's audio sink; it does nothing while captions are off. */
    val processor: TeeAudioProcessor get() = TeeAudioProcessor(tap)

    /** The PCM tap itself, for a player shared with other screens ([LiveTvPreview.audioTap]). */
    val tap: TeeAudioProcessor.AudioBufferSink = PcmTap()

    @Volatile private var capturing = false
    private val queue = ArrayBlockingQueue<ByteArray>(64)
    private var writer: Thread? = null
    @Volatile private var output: OutputStream? = null

    private var recognizer: SpeechRecognizer? = null
    private var readSide: ParcelFileDescriptor? = null
    private var language = "nl-NL"
    private var active = false
    private var failures = 0
    private var finished = ""

    private val clearText = Runnable {
        finished = ""
        onText("")
    }

    fun start(languageTag: String) {
        stop()
        language = languageTag
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            onState(State.Unavailable, "Live Captions vereist Android 13 of nieuwer.")
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onState(State.Unavailable, "Dit apparaat heeft geen spraakherkenningsdienst.")
            return
        }
        active = true
        failures = 0
        onState(State.Starting, null)
        startWriter()
        capturing = true
        newSession()
    }

    fun stop() {
        active = false
        capturing = false
        main.removeCallbacksAndMessages(null)
        endSession()
        writer?.interrupt()
        writer = null
        queue.clear()
        finished = ""
        onText("")
        onState(State.Off, null)
    }

    private fun startWriter() {
        writer = Thread({
            try {
                while (!Thread.currentThread().isInterrupted) {
                    val chunk = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                    try {
                        output?.write(chunk)
                    } catch (e: IOException) {
                        // The recognizer closed its end; the next session brings a new pipe.
                        output = null
                    }
                }
            } catch (e: InterruptedException) {
                // Stopped.
            }
        }, "davyflix-live-captions").also {
            it.isDaemon = true
            it.start()
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun newSession() {
        if (!active) return
        endSession()
        val pipe = try {
            ParcelFileDescriptor.createPipe()
        } catch (e: IOException) {
            fail("Live Captions starten lukt niet.")
            return
        }
        readSide = pipe[0]
        output = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
        val rec = try {
            if (SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
        } catch (e: Exception) {
            fail("Spraakherkenning is niet beschikbaar.")
            return
        }
        recognizer = rec
        rec.setRecognitionListener(listener)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, OUT_RATE)
            // Keep recognising for as long as the audio source runs.
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
        }
        try {
            rec.startListening(intent)
        } catch (e: Exception) {
            fail("Spraakherkenning starten lukt niet.")
        }
    }

    private fun endSession() {
        recognizer?.let {
            try {
                it.cancel()
                it.destroy()
            } catch (e: Exception) {
                // Already gone.
            }
        }
        recognizer = null
        try {
            output?.close()
        } catch (e: IOException) {
            // Closed.
        }
        output = null
        try {
            readSide?.close()
        } catch (e: IOException) {
            // Closed.
        }
        readSide = null
    }

    private fun fail(message: String) {
        active = false
        capturing = false
        endSession()
        onState(State.Failed, message)
    }

    private fun restartSoon() {
        if (!active) return
        failures++
        if (failures > 8) {
            fail("Live Captions zijn gestopt: de spraakherkenning blijft fouten geven.")
            return
        }
        main.postDelayed({
            if (active && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) newSession()
        }, minOf(500L * failures, 5_000L))
    }

    private fun show(interim: String) {
        val tail = if (finished.length > TAIL_CHARS) "…" + finished.takeLast(TAIL_CHARS).substringAfter(' ') else finished
        onText("$tail $interim".trim())
        main.removeCallbacks(clearText)
        main.postDelayed(clearText, CLEAR_MILLIS)
    }

    private fun Bundle.firstResult(): String =
        getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            onState(State.Listening, null)
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            val words = partialResults?.firstResult().orEmpty()
            if (words.isNotBlank()) show(words)
        }

        override fun onSegmentResults(segmentResults: Bundle) {
            failures = 0
            val words = segmentResults.firstResult()
            if (words.isNotBlank()) finished = "$finished $words".trim()
            show("")
        }

        override fun onResults(results: Bundle?) {
            failures = 0
            val words = results?.firstResult().orEmpty()
            if (words.isNotBlank()) finished = "$finished $words".trim()
            show("")
            restartSoon()
        }

        override fun onEndOfSegmentedSession() {
            restartSoon()
        }

        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    fail("De spraakherkenning weigert audio uit de app. Live Captions werken niet op dit apparaat.")
                ERROR_LANGUAGE_NOT_SUPPORTED,
                ERROR_LANGUAGE_UNAVAILABLE ->
                    fail("De spraakherkenning ondersteunt deze taal niet.")
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    failures = 0
                    restartSoon()
                }
                else -> restartSoon()
            }
        }
    }

    /** Runs on the playback thread: mixes to mono 16 kHz PCM and queues it. */
    private inner class PcmTap : TeeAudioProcessor.AudioBufferSink {
        private var rate = 0
        private var channels = 0
        private var encoding = C.ENCODING_INVALID
        private var phase = 0.0
        private var sum = 0.0
        private var count = 0

        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            rate = sampleRateHz
            channels = channelCount
            this.encoding = encoding
            phase = 0.0
            sum = 0.0
            count = 0
        }

        override fun handleBuffer(buffer: ByteBuffer) {
            if (!capturing || rate <= 0 || channels <= 0) return
            if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) return
            val input = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            val frameBytes = channels * if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
            val frames = input.remaining() / frameBytes
            if (frames <= 0) return
            val step = OUT_RATE.toDouble() / rate
            val out = ByteBuffer.allocate((frames * step).toInt() * 2 + 4).order(ByteOrder.LITTLE_ENDIAN)
            repeat(frames) {
                var mono = 0.0
                repeat(channels) {
                    mono += if (encoding == C.ENCODING_PCM_FLOAT) {
                        input.float.toDouble()
                    } else {
                        input.short / 32768.0
                    }
                }
                sum += mono / channels
                count++
                phase += step
                if (phase >= 1.0) {
                    phase -= 1.0
                    val sample = (sum / count).coerceIn(-1.0, 1.0)
                    if (out.remaining() >= 2) out.putShort((sample * 32767).toInt().toShort())
                    sum = 0.0
                    count = 0
                }
            }
            if (out.position() > 0) {
                // Dropped when the recognizer falls behind; captions skip rather than lag.
                queue.offer(out.array().copyOf(out.position()))
            }
        }
    }

    private companion object {
        // SpeechRecognizer.ERROR_LANGUAGE_* (API 31), spelled out so older
        // devices that never send them need no version check.
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13
        const val OUT_RATE = 16_000
        const val TAIL_CHARS = 110
        const val CLEAR_MILLIS = 6_000L
    }
}
