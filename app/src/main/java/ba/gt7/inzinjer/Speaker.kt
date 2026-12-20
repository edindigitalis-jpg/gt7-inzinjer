package ba.gt7.inzinjer

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit

/**
 * Izgovara poruke inženjera. Sa uključenim radio efektom tekst se prvo sintetizuje u WAV,
 * obradi kroz [RadioFx] i pusti preko AudioTrack-a, kao radio veza iz boxa.
 */
class Speaker(context: Context) : TextToSpeech.OnInitListener {
    private val ctx = context.applicationContext
    private val tts = TextToSpeech(ctx, this)
    @Volatile private var ready = false
    @Volatile var radioEffect = true
    @Volatile var enabled = true

    private val queue = LinkedBlockingDeque<String>()
    private val latches = ConcurrentHashMap<String, CountDownLatch>()
    @Volatile private var currentTrack: AudioTrack? = null
    @Volatile private var lastEndedAt = 0L
    @Volatile var busy = false; private set

    private val _lastMessage = MutableStateFlow("")
    val lastMessage: StateFlow<String> = _lastMessage

    /** Milisekunde od kraja zadnje poruke (0 dok govori). */
    fun idleMs(): Long = if (busy || queue.isNotEmpty()) 0 else System.currentTimeMillis() - lastEndedAt

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        val loc = listOf(Locale("bs", "BA"), Locale("hr", "HR"), Locale("sr", "RS"))
            .firstOrNull { tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE }
        if (loc != null) tts.language = loc
        tts.setSpeechRate(1.12f)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) { latches.remove(id)?.countDown() }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String) { latches.remove(id)?.countDown() }
        })
        ready = true
        worker.start()
    }

    /** @param urgent briše red čekanja i prekida trenutnu poruku (npr. BOX BOX). */
    fun say(text: String, urgent: Boolean = false) {
        if (!enabled || text.isBlank()) return
        if (urgent) {
            queue.clear()
            currentTrack?.runCatching { pause(); flush() }
            tts.stop()
            queue.offerFirst(text)
        } else {
            if (queue.size > 3) return // ne gomilaj zastarjele informacije
            queue.offer(text)
        }
    }

    private val worker = Thread({
        var n = 0
        while (true) {
            val text = try { queue.take() } catch (_: InterruptedException) { return@Thread }
            busy = true
            _lastMessage.value = text
            try {
                if (radioEffect) speakRadio(text, n++) else speakPlain(text, n++)
            } catch (_: Throwable) {
                runCatching { speakPlain(text, n++) }
            }
            busy = false
            lastEndedAt = System.currentTimeMillis()
        }
    }, "speaker").apply { isDaemon = true }

    private fun speakPlain(text: String, n: Int) {
        val id = "p$n"
        val latch = CountDownLatch(1); latches[id] = latch
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), id)
        latch.await(20, TimeUnit.SECONDS)
    }

    private fun speakRadio(text: String, n: Int) {
        val id = "r$n"
        val file = File(ctx.cacheDir, "msg.wav")
        val latch = CountDownLatch(1); latches[id] = latch
        if (tts.synthesizeToFile(text, Bundle(), file, id) != TextToSpeech.SUCCESS) { speakPlain(text, n); return }
        if (!latch.await(15, TimeUnit.SECONDS)) { speakPlain(text, n); return }
        val pcm = RadioFx.readWav(file) ?: run { speakPlain(text, n); return }
        val out = RadioFx.process(pcm.samples, pcm.sampleRate, n.toLong())
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(pcm.sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(out.size * 2)
            .build()
        currentTrack = track
        try {
            track.write(out, 0, out.size)
            track.play()
            val durMs = out.size * 1000L / pcm.sampleRate
            val end = System.currentTimeMillis() + durMs + 100
            while (System.currentTimeMillis() < end && track.playState == AudioTrack.PLAYSTATE_PLAYING) Thread.sleep(40)
        } finally {
            currentTrack = null
            runCatching { track.stop() }
            track.release()
        }
    }

    fun shutdown() { tts.stop(); tts.shutdown() }
}
