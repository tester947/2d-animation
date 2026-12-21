package com.polyform.studio.io

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Records dialogue with the phone's own offline text-to-speech engine, one WAV per line,
 * with a pitch and speed per character (children higher, grandparents slower...).
 * Returns mono 16-bit PCM at [RATE] so lines can be mixed into the video's soundtrack.
 */
class DialogueVoice(private val context: Context) {
    data class Request(val key: String, val text: String, val language: String, val pitch: Float, val rate: Float)

    companion object { const val RATE = 44_100 }

    /** Synthesizes every request; lines that fail are left out. Returns null if no TTS engine is available. */
    suspend fun synthesize(requests: List<Request>): Map<String, ShortArray>? {
        if (requests.isEmpty()) return emptyMap()
        val ready = CompletableDeferred<Boolean>()
        var tts: TextToSpeech? = null
        tts = TextToSpeech(context.applicationContext) { status -> ready.complete(status == TextToSpeech.SUCCESS) }
        try {
            if (withTimeoutOrNull(30_000) { ready.await() } != true) return null
            val engine = tts
            val done = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) { utteranceId?.let { done[it]?.complete(true) } }
                @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { utteranceId?.let { done[it]?.complete(false) } }
                override fun onError(utteranceId: String?, errorCode: Int) { utteranceId?.let { done[it]?.complete(false) } }
            })
            val dir = File(context.cacheDir, "voices").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val out = LinkedHashMap<String, ShortArray>()
            requests.forEachIndexed { i, r ->
                val locale = when (r.language.lowercase()) { "te" -> Locale("te", "IN"); "hi" -> Locale("hi", "IN"); "ta" -> Locale("ta", "IN"); else -> Locale.US }
                if (engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) engine.language = locale else engine.language = Locale.US
                engine.setPitch(r.pitch.coerceIn(0.5f, 2f))
                engine.setSpeechRate(r.rate.coerceIn(0.5f, 1.6f))
                val id = "line_$i"
                val file = File(dir, "$id.wav")
                val d = CompletableDeferred<Boolean>().also { done[id] = it }
                if (engine.synthesizeToFile(r.text, Bundle(), file, id) != TextToSpeech.SUCCESS) return@forEachIndexed
                val ok = withTimeoutOrNull(30_000) { d.await() } == true
                if (ok && file.length() > 44) readWav(file)?.let { out[r.key] = it }
            }
            return out
        } finally {
            runCatching { tts?.shutdown() }
        }
    }

    /** Reads a PCM WAV file and converts it to mono 16-bit at [RATE]. */
    private fun readWav(f: File): ShortArray? {
        val bytes = f.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 12 || String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null
        var pos = 12
        var channels = 1; var rate = 22_050; var bits = 16
        var data: Pair<Int, Int>? = null
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4); val size = bb.getInt(pos + 4)
            val body = pos + 8
            if (id == "fmt ") { channels = bb.getShort(body + 2).toInt(); rate = bb.getInt(body + 4); bits = bb.getShort(body + 14).toInt() }
            if (id == "data") { data = body to minOf(if (size < 0) bytes.size - body else size, bytes.size - body); break }
            pos = body + size + (size and 1)
        }
        val (start, len) = data ?: return null
        if (bits != 16 || channels < 1) return null
        val frames = len / (2 * channels)
        val mono = FloatArray(frames) { i -> var s = 0f; for (c in 0 until channels) s += bb.getShort(start + (i * channels + c) * 2); s / channels }
        val outLen = (frames.toLong() * RATE / rate).toInt()
        return ShortArray(outLen) { i ->
            val src = i * rate.toDouble() / RATE
            val a = src.toInt().coerceAtMost(frames - 1); val b2 = (a + 1).coerceAtMost(frames - 1); val t = (src - a).toFloat()
            (mono[a] * (1 - t) + mono[b2] * t).toInt().coerceIn(-32768, 32767).toShort()
        }
    }
}

/** Places recorded lines on a silent track at their start frames. */
object SoundtrackMixer {
    fun mix(totalFrames: Int, fps: Int, clips: List<Pair<Int, ShortArray>>): ShortArray {
        val n = (totalFrames.toLong() * DialogueVoice.RATE / fps).toInt()
        val acc = IntArray(n)
        for ((frame, pcm) in clips) {
            val at = (frame.toLong() * DialogueVoice.RATE / fps).toInt()
            for (i in pcm.indices) { val j = at + i; if (j in 0 until n) acc[j] += pcm[i].toInt() }
        }
        // Soft fade in/out of each clip edge is unnecessary for TTS; just clamp.
        return ShortArray(n) { acc[it].coerceIn(-32768, 32767).toShort() }
    }
}
