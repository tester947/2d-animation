package com.polyform.studio.io

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.FileDescriptor

/**
 * Encodes bitmaps into an H.264 MP4 with the device's hardware (or software) encoder.
 * Frames are converted to YUV 4:2:0 through the codec's flexible Image API, so it works
 * whatever planar/semi-planar layout the encoder uses.
 */
class VideoEncoder(
    fd: FileDescriptor, private val width: Int, private val height: Int, private val fps: Int,
    /** Optional mono 16-bit PCM soundtrack; it is encoded to AAC and muxed with the video. */
    audioPcm: ShortArray? = null, audioRate: Int = 44_100,
) {
    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private val muxer = MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var muxerStarted = false
    private var frameIndex = 0L
    private val argb = IntArray(width * height)
    private var audioTrack = -1
    private var audioFormat: MediaFormat? = null
    private val audioSamples = mutableListOf<Pair<ByteArray, MediaCodec.BufferInfo>>()

    init {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, (width * height * fps * 0.15f).toInt().coerceIn(2_000_000, 20_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        if (audioPcm != null && audioPcm.isNotEmpty()) runCatching { encodeAudio(audioPcm, audioRate) }.onFailure { audioFormat = null; audioSamples.clear() }
    }

    /** Encodes the whole soundtrack to AAC up front; the samples are written once the muxer starts. */
    private fun encodeAudio(pcm: ShortArray, rate: Int) {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val info = MediaCodec.BufferInfo()
            var pos = 0
            var inputDone = false
            while (true) {
                if (!inputDone) {
                    val idx = enc.dequeueInputBuffer(10_000)
                    if (idx >= 0) {
                        val buf = enc.getInputBuffer(idx)!!
                        buf.clear()
                        val n = minOf((buf.capacity() / 2), 1024, pcm.size - pos)
                        val ptsUs = pos * 1_000_000L / rate
                        if (n <= 0) {
                            enc.queueInputBuffer(idx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true
                        } else {
                            val bb = java.nio.ByteBuffer.allocate(n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                            for (i in 0 until n) bb.putShort(pcm[pos + i])
                            buf.put(bb.array())
                            enc.queueInputBuffer(idx, 0, n * 2, ptsUs, 0)
                            pos += n
                        }
                    }
                }
                val out = enc.dequeueOutputBuffer(info, 10_000)
                when {
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> audioFormat = enc.outputFormat
                    out >= 0 -> {
                        val ob = enc.getOutputBuffer(out)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                            val bytes = ByteArray(info.size)
                            ob.position(info.offset); ob.get(bytes)
                            audioSamples += bytes to MediaCodec.BufferInfo().also { it.set(0, info.size, info.presentationTimeUs, info.flags) }
                        }
                        enc.releaseOutputBuffer(out, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
        } finally {
            runCatching { enc.stop() }; runCatching { enc.release() }
        }
    }

    private fun startMuxer() {
        track = muxer.addTrack(codec.outputFormat)
        audioFormat?.let { audioTrack = muxer.addTrack(it) }
        muxer.start(); muxerStarted = true
        if (audioTrack >= 0) {
            for ((bytes, info) in audioSamples) muxer.writeSampleData(audioTrack, java.nio.ByteBuffer.wrap(bytes), info)
            audioSamples.clear()
        }
    }

    private fun pts(i: Long) = i * 1_000_000L / fps

    fun addFrame(bmp: Bitmap) {
        val src = if (bmp.width != width || bmp.height != height) Bitmap.createScaledBitmap(bmp, width, height, true) else bmp
        src.getPixels(argb, 0, width, 0, 0, width, height)
        if (src !== bmp) src.recycle()
        encodeArgb()
    }

    /** Adds a frame of tightly packed RGBA bytes (as the Godot stage sends them). */
    fun addFrameRgba(rgba: ByteArray, w: Int, h: Int) {
        if (w == width && h == height && rgba.size >= w * h * 4) {
            var j = 0
            for (i in 0 until w * h) {
                argb[i] = (0xFF shl 24) or ((rgba[j].toInt() and 0xFF) shl 16) or ((rgba[j + 1].toInt() and 0xFF) shl 8) or (rgba[j + 2].toInt() and 0xFF)
                j += 4
            }
            encodeArgb()
        } else {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(rgba))
            addFrame(bmp)
            bmp.recycle()
        }
    }

    private fun encodeArgb() {
        var idx: Int
        do { idx = codec.dequeueInputBuffer(10_000); if (idx < 0) drain(false) } while (idx < 0)
        val image = codec.getInputImage(idx) ?: error("Encoder gave no input image")
        val planes = image.planes
        val y = planes[0]; val u = planes[1]; val v = planes[2]
        val yBuf = y.buffer; val uBuf = u.buffer; val vBuf = v.buffer
        for (row in 0 until height) {
            val yRow = row * y.rowStride
            val cRow = row / 2
            for (col in 0 until width) {
                val c = argb[row * width + col]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                yBuf.put(yRow + col * y.pixelStride, (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255).toByte())
                if (row % 2 == 0 && col % 2 == 0) {
                    uBuf.put(cRow * u.rowStride + (col / 2) * u.pixelStride, (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte())
                    vBuf.put(cRow * v.rowStride + (col / 2) * v.pixelStride, (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte())
                }
            }
        }
        codec.queueInputBuffer(idx, 0, width * height * 3 / 2, pts(frameIndex++), 0)
        drain(false)
    }

    private fun drain(end: Boolean) {
        while (true) {
            val out = codec.dequeueOutputBuffer(info, if (end) 10_000 else 0)
            when {
                out == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!end) return
                out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> startMuxer()
                out >= 0 -> {
                    val buf = codec.getOutputBuffer(out)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && muxerStarted) {
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buf, info)
                    }
                    codec.releaseOutputBuffer(out, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    fun finish() {
        var idx: Int
        do { idx = codec.dequeueInputBuffer(10_000); if (idx < 0) drain(false) } while (idx < 0)
        codec.queueInputBuffer(idx, 0, 0, pts(frameIndex), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        drain(true)
        release()
    }

    fun release() {
        runCatching { codec.stop() }; runCatching { codec.release() }
        if (muxerStarted) runCatching { muxer.stop() }
        runCatching { muxer.release() }
    }
}
