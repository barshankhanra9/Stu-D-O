package com.example.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLSurfaceView
import android.util.Log
import android.view.Surface
import androidx.core.content.ContextCompat
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGL10

data class RecordedGlVideo(
    val file: File,
    val durationMs: Long,
    val width: Int,
    val height: Int
)

/**
 * Custom GLSurfaceView EGLConfigChooser that requests RGBA8888 + EGL_RECORDABLE_ANDROID (0x3142)
 * when supported by the device GPU, cleanly falling back to RGBA8888 so preview works on all devices/emulators.
 */
class RecordableEglConfigChooser : GLSurfaceView.EGLConfigChooser {

    override fun chooseConfig(
        egl: EGL10,
        display: javax.microedition.khronos.egl.EGLDisplay
    ): javax.microedition.khronos.egl.EGLConfig {
        val recordableSpec = intArrayOf(
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 8,
            EGL10.EGL_DEPTH_SIZE, 0,
            EGL10.EGL_STENCIL_SIZE, 0,
            EGL10.EGL_RENDERABLE_TYPE, 4, // EGL_OPENGL_ES2_BIT
            EGL_RECORDABLE_ANDROID, 1,
            EGL10.EGL_NONE
        )
        chooseSingle(egl, display, recordableSpec)?.let { return it }

        val fallbackSpec = intArrayOf(
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 8,
            EGL10.EGL_RENDERABLE_TYPE, 4,
            EGL10.EGL_NONE
        )
        return chooseSingle(egl, display, fallbackSpec)
            ?: throw IllegalStateException("No compatible RGBA8888 OpenGL ES 2.0 EGLConfig found")
    }

    private fun chooseSingle(
        egl: EGL10,
        display: javax.microedition.khronos.egl.EGLDisplay,
        attribs: IntArray
    ): javax.microedition.khronos.egl.EGLConfig? {
        val numConfig = IntArray(1)
        if (!egl.eglChooseConfig(display, attribs, null, 0, numConfig) || numConfig[0] <= 0) {
            return null
        }
        val configs = arrayOfNulls<javax.microedition.khronos.egl.EGLConfig>(numConfig[0])
        if (!egl.eglChooseConfig(display, attribs, configs, configs.size, numConfig)) {
            return null
        }
        return configs.firstOrNull()
    }

    companion object {
        private const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}

/**
 * Pure Kotlin OpenGL ES -> MediaCodec (H.264/AVC) + AudioRecord (AAC) -> MediaMuxer (MP4) recorder.
 * Drives a secondary EGLSurface bound to MediaCodec's input Surface directly on the renderer's GLThread,
 * ensuring zero cross-context texture copies and identical framing to the live viewfinder.
 */
class GlVideoRecorder(
    context: Context,
    private val outputFile: File,
    rawWidth: Int,
    rawHeight: Int,
    private val fps: Int = 30,
    initialAudioEnabled: Boolean = true,
    private val onError: (String) -> Unit = {}
) {
    val width: Int = ((rawWidth / 16) * 16).coerceIn(480, 1920)
    val height: Int = ((rawHeight / 16) * 16).coerceIn(480, 1920)

    private val hasAudioPermission = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    @Volatile
    var isAudioMuted: Boolean = !initialAudioEnabled

    @Volatile
    var isPaused: Boolean = false
        private set

    private val started = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)

    private var videoCodec: MediaCodec? = null
    private var codecInputSurface: Surface? = null
    private var audioCodec: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var audioThread: Thread? = null

    private var muxer: MediaMuxer? = null
    private val muxerLock = Object()
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private var expectAudioTrack = false
    private val pendingVideoSamples = ArrayDeque<QueuedSample>()
    private val pendingAudioSamples = ArrayDeque<QueuedSample>()

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var encoderEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var savedDrawSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var savedReadSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var startTimestampNs: Long = -1L
    private var pauseEnteredNs: Long = -1L
    private var accumulatedPauseNs: Long = 0L
    private var lastVideoPtsNs: Long = -1L
    private var lastAudioPtsUs: Long = -1L
    private var videoFramesEncoded: Int = 0
    private val minFrameDeltaNs = 1_000_000_000L / fps.coerceAtLeast(15)

    private val videoBufferInfo = MediaCodec.BufferInfo()
    private val audioBufferInfo = MediaCodec.BufferInfo()

    private class QueuedSample(
        val data: ByteArray,
        val info: MediaCodec.BufferInfo
    )

    fun start(): Boolean {
        if (!started.compareAndSet(false, true)) return true
        return try {
            outputFile.parentFile?.mkdirs()

            val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                val bitRate = (width * height * 5).coerceIn(3_500_000, 14_000_000)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val vCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            vCodec.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = vCodec.createInputSurface()
            vCodec.start()
            videoCodec = vCodec
            codecInputSurface = surface

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            if (hasAudioPermission) {
                setupAudioPipeline()
            }
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start GlVideoRecorder", t)
            onError(t.message ?: "Unable to initialize video recorder")
            releaseResourcesQuietly()
            false
        }
    }

    private fun setupAudioPipeline() {
        try {
            val minBuf = AudioRecord.getMinBufferSize(
                AUDIO_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return

            @Suppress("MissingPermission")
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.CAMCORDER,
                AUDIO_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, AUDIO_BUFFER_SIZE * 2)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                return
            }

            val audioFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                AUDIO_SAMPLE_RATE,
                1
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BIT_RATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, AUDIO_BUFFER_SIZE * 2)
            }
            val aCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            aCodec.configure(audioFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aCodec.start()

            audioRecord = recorder
            audioCodec = aCodec
            expectAudioTrack = true

            recorder.startRecording()
            audioThread = Thread({
                pumpAudioLoop(recorder, aCodec)
            }, "StuDO-GlAudio").apply { start() }
        } catch (t: Throwable) {
            Log.w(TAG, "Audio capture unavailable; recording video-only MP4", t)
            expectAudioTrack = false
            try { audioRecord?.release() } catch (_: Throwable) {}
            try { audioCodec?.release() } catch (_: Throwable) {}
            audioRecord = null
            audioCodec = null
        }
    }

    fun setPaused(paused: Boolean) {
        if (isPaused == paused || stopped.get()) return
        val nowNs = System.nanoTime()
        if (paused) {
            pauseEnteredNs = nowNs
            isPaused = true
        } else {
            if (pauseEnteredNs > 0L) {
                accumulatedPauseNs += (nowNs - pauseEnteredNs).coerceAtLeast(0L)
            }
            pauseEnteredNs = -1L
            isPaused = false
        }
    }

    /**
     * Called on the GLThread inside onDrawFrame BEFORE rendering the recording pass.
     * Binds MediaCodec's EGLSurface as the active EGL draw surface.
     */
    fun beginGlCodecFrame(): Boolean {
        if (!started.get() || stopped.get() || isPaused) return false
        val surface = codecInputSurface ?: return false
        val currentDisplay = EGL14.eglGetCurrentDisplay()
        val currentContext = EGL14.eglGetCurrentContext()
        if (currentDisplay == EGL14.EGL_NO_DISPLAY || currentContext == EGL14.EGL_NO_CONTEXT) {
            return false
        }

        if (encoderEglSurface == EGL14.EGL_NO_SURFACE || currentContext != eglContext || currentDisplay != eglDisplay) {
            releaseCodecEglSurfaceOnly()
            val config = resolveCurrentEglConfig(currentDisplay, currentContext) ?: return false
            val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
            val eglSurf = EGL14.eglCreateWindowSurface(currentDisplay, config, surface, surfaceAttribs, 0)
            if (eglSurf == null || eglSurf == EGL14.EGL_NO_SURFACE) {
                Log.e(TAG, "eglCreateWindowSurface failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
                return false
            }
            eglDisplay = currentDisplay
            eglContext = currentContext
            encoderEglSurface = eglSurf
        }

        savedDrawSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        savedReadSurface = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)

        if (!EGL14.eglMakeCurrent(eglDisplay, encoderEglSurface, encoderEglSurface, eglContext)) {
            Log.e(TAG, "eglMakeCurrent(codec) failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
            return false
        }
        return true
    }

    /**
     * Called on the GLThread AFTER drawing the composited/shaded frame into MediaCodec's EGLSurface.
     * Stamps presentation timestamp, swaps buffers to MediaCodec, restores the viewfinder EGLSurface,
     * and drains encoded NAL packets into MediaMuxer.
     */
    fun endGlCodecFrame(rawTimestampNs: Long = System.nanoTime()) {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || encoderEglSurface == EGL14.EGL_NO_SURFACE) return

        try {
            drainVideoEncoderLocked(endOfStream = false)

            if (startTimestampNs < 0L) {
                startTimestampNs = rawTimestampNs
            }
            var adjustedNs = rawTimestampNs - startTimestampNs - accumulatedPauseNs
            if (lastVideoPtsNs >= 0L && adjustedNs <= lastVideoPtsNs) {
                adjustedNs = lastVideoPtsNs + minFrameDeltaNs
            }
            lastVideoPtsNs = adjustedNs
            videoFramesEncoded++

            EGLExt.eglPresentationTimeANDROID(eglDisplay, encoderEglSurface, adjustedNs)
            EGL14.eglSwapBuffers(eglDisplay, encoderEglSurface)
        } finally {
            if (savedDrawSurface != EGL14.EGL_NO_SURFACE && savedReadSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, savedDrawSurface, savedReadSurface, eglContext)
            }
        }
    }

    /**
     * Releases EGLSurface on GLThread when GLSurfaceView tears down before external stop.
     */
    fun releaseGlSurfaceOnGlThread() {
        releaseCodecEglSurfaceOnly()
    }

    /**
     * Finalizes video + audio streams, flushes MediaMuxer, and returns [RecordedGlVideo] if valid.
     * Safe to call from a background coroutine dispatcher.
     */
    fun stopAndFinalize(): RecordedGlVideo? {
        if (!started.get()) return null
        if (!stopped.compareAndSet(false, true)) return null

        // If currently paused, finalize pause accounting before calculating duration
        if (isPaused && pauseEnteredNs > 0L) {
            accumulatedPauseNs += (System.nanoTime() - pauseEnteredNs).coerceAtLeast(0L)
            pauseEnteredNs = -1L
            isPaused = false
        }

        // 1. Signal end-of-stream for audio thread & join
        try {
            audioRecord?.stop()
        } catch (_: Throwable) {}
        try {
            audioThread?.join(1_500L)
        } catch (_: InterruptedException) {}
        audioThread = null

        // 2. Signal end-of-stream for H.264 Surface input
        synchronized(muxerLock) {
            try {
                videoCodec?.signalEndOfInputStream()
            } catch (_: Throwable) {}
            drainVideoEncoderLocked(endOfStream = true)
            drainAudioEncoderLocked(endOfStream = true)
        }

        val durationMs = if (lastVideoPtsNs > 0L) {
            (lastVideoPtsNs / 1_000_000L).coerceAtLeast(0L)
        } else {
            ((videoFramesEncoded * 1000L) / fps.coerceAtLeast(1))
        }

        val hadFrames = videoFramesEncoded > 0
        releaseResourcesQuietly()

        return if (hadFrames && outputFile.exists() && outputFile.length() > 0L) {
            RecordedGlVideo(
                file = outputFile,
                durationMs = durationMs,
                width = width,
                height = height
            )
        } else {
            try { outputFile.delete() } catch (_: Throwable) {}
            null
        }
    }

    fun cancelAndDelete() {
        stopped.set(true)
        try { audioRecord?.stop() } catch (_: Throwable) {}
        try { audioThread?.join(600L) } catch (_: InterruptedException) {}
        audioThread = null
        releaseResourcesQuietly()
        try { outputFile.delete() } catch (_: Throwable) {}
    }

    private fun pumpAudioLoop(recorder: AudioRecord, codec: MediaCodec) {
        val pcmBuffer = ByteArray(AUDIO_BUFFER_SIZE)
        while (!stopped.get()) {
            val readBytes = try {
                recorder.read(pcmBuffer, 0, pcmBuffer.size)
            } catch (_: Throwable) {
                break
            }
            if (readBytes <= 0) {
                if (stopped.get()) break
                continue
            }
            if (isPaused) {
                continue
            }
            if (isAudioMuted) {
                pcmBuffer.fill(0, 0, readBytes)
            }

            val inputIndex = try {
                codec.dequeueInputBuffer(10_000L)
            } catch (_: Throwable) {
                -1
            }
            if (inputIndex >= 0) {
                val inputBuf = codec.getInputBuffer(inputIndex)
                if (inputBuf != null) {
                    inputBuf.clear()
                    val count = minOf(readBytes, inputBuf.remaining())
                    inputBuf.put(pcmBuffer, 0, count)
                    val ptsUs = computeAdjustedAudioPtsUs()
                    codec.queueInputBuffer(inputIndex, 0, count, ptsUs, 0)
                }
            }
            synchronized(muxerLock) {
                drainAudioEncoderLocked(endOfStream = false)
            }
        }

        // Send EOS to AAC encoder
        try {
            val eosIndex = codec.dequeueInputBuffer(10_000L)
            if (eosIndex >= 0) {
                val ptsUs = computeAdjustedAudioPtsUs()
                codec.queueInputBuffer(eosIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            synchronized(muxerLock) {
                drainAudioEncoderLocked(endOfStream = true)
            }
        } catch (_: Throwable) {}
    }

    private fun computeAdjustedAudioPtsUs(): Long {
        val nowNs = System.nanoTime()
        if (startTimestampNs < 0L) {
            startTimestampNs = nowNs
        }
        var ptsUs = ((nowNs - startTimestampNs - accumulatedPauseNs) / 1_000L).coerceAtLeast(0L)
        if (lastAudioPtsUs >= 0L && ptsUs <= lastAudioPtsUs) {
            ptsUs = lastAudioPtsUs + 1_000L
        }
        lastAudioPtsUs = ptsUs
        return ptsUs
    }

    private fun drainVideoEncoderLocked(endOfStream: Boolean) {
        val codec = videoCodec ?: return
        val timeoutUs = if (endOfStream) 10_000L else 0L
        var eosRetries = 0
        while (true) {
            val outIndex = try {
                codec.dequeueOutputBuffer(videoBufferInfo, timeoutUs)
            } catch (_: Throwable) {
                break
            }
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++eosRetries > 30) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (videoTrackIndex < 0) {
                            videoTrackIndex = muxer?.addTrack(codec.outputFormat) ?: -1
                            maybeStartMuxerLocked(force = endOfStream)
                        }
                    }
                }
                outIndex >= 0 -> {
                    val encoded = codec.getOutputBuffer(outIndex)
                    val isConfig = (videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (encoded != null && !isConfig && videoBufferInfo.size > 0) {
                        encoded.position(videoBufferInfo.offset)
                        encoded.limit(videoBufferInfo.offset + videoBufferInfo.size)
                        synchronized(muxerLock) {
                            if (!muxerStarted) {
                                if (videoTrackIndex < 0) {
                                    videoTrackIndex = muxer?.addTrack(codec.outputFormat) ?: -1
                                    maybeStartMuxerLocked(force = endOfStream)
                                }
                            }
                            if (muxerStarted && videoTrackIndex >= 0) {
                                muxer?.writeSampleData(videoTrackIndex, encoded, videoBufferInfo)
                            } else if (pendingVideoSamples.size < 90) {
                                val bytes = ByteArray(videoBufferInfo.size)
                                encoded.get(bytes)
                                val copyInfo = MediaCodec.BufferInfo().apply {
                                    set(0, bytes.size, videoBufferInfo.presentationTimeUs, videoBufferInfo.flags)
                                }
                                pendingVideoSamples.addLast(QueuedSample(bytes, copyInfo))
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((videoBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun drainAudioEncoderLocked(endOfStream: Boolean) {
        val codec = audioCodec ?: return
        val timeoutUs = if (endOfStream) 8_000L else 0L
        var eosRetries = 0
        while (true) {
            val outIndex = try {
                codec.dequeueOutputBuffer(audioBufferInfo, timeoutUs)
            } catch (_: Throwable) {
                break
            }
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++eosRetries > 20) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audioTrackIndex < 0) {
                            audioTrackIndex = muxer?.addTrack(codec.outputFormat) ?: -1
                            maybeStartMuxerLocked(force = endOfStream)
                        }
                    }
                }
                outIndex >= 0 -> {
                    val encoded = codec.getOutputBuffer(outIndex)
                    val isConfig = (audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                    if (encoded != null && !isConfig && audioBufferInfo.size > 0) {
                        encoded.position(audioBufferInfo.offset)
                        encoded.limit(audioBufferInfo.offset + audioBufferInfo.size)
                        synchronized(muxerLock) {
                            if (muxerStarted && audioTrackIndex >= 0) {
                                muxer?.writeSampleData(audioTrackIndex, encoded, audioBufferInfo)
                            } else if (pendingAudioSamples.size < 160) {
                                val bytes = ByteArray(audioBufferInfo.size)
                                encoded.get(bytes)
                                val copyInfo = MediaCodec.BufferInfo().apply {
                                    set(0, bytes.size, audioBufferInfo.presentationTimeUs, audioBufferInfo.flags)
                                }
                                pendingAudioSamples.addLast(QueuedSample(bytes, copyInfo))
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((audioBufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun maybeStartMuxerLocked(force: Boolean) {
        if (muxerStarted) return
        val m = muxer ?: return
        val videoReady = videoTrackIndex >= 0
        val audioReady = !expectAudioTrack || audioTrackIndex >= 0 || force
        if (videoReady && audioReady) {
            if (force && expectAudioTrack && audioTrackIndex < 0) {
                expectAudioTrack = false
            }
            m.start()
            muxerStarted = true
            while (pendingVideoSamples.isNotEmpty() && videoTrackIndex >= 0) {
                val sample = pendingVideoSamples.removeFirst()
                m.writeSampleData(videoTrackIndex, ByteBuffer.wrap(sample.data), sample.info)
            }
            while (pendingAudioSamples.isNotEmpty() && audioTrackIndex >= 0) {
                val sample = pendingAudioSamples.removeFirst()
                m.writeSampleData(audioTrackIndex, ByteBuffer.wrap(sample.data), sample.info)
            }
        }
    }

    private fun resolveCurrentEglConfig(
        display: EGLDisplay,
        context: EGLContext
    ): EGLConfig? {
        val configIdArr = IntArray(1)
        if (EGL14.eglQueryContext(display, context, EGL14.EGL_CONFIG_ID, configIdArr, 0)) {
            val idAttribs = intArrayOf(
                EGL14.EGL_CONFIG_ID, configIdArr[0],
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val num = IntArray(1)
            if (EGL14.eglChooseConfig(display, idAttribs, 0, configs, 0, 1, num, 0) && num[0] > 0) {
                return configs[0]
            }
        }
        val fallbackAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val num = IntArray(1)
        if (EGL14.eglChooseConfig(display, fallbackAttribs, 0, configs, 0, 1, num, 0) && num[0] > 0) {
            return configs[0]
        }
        return null
    }

    private fun releaseCodecEglSurfaceOnly() {
        if (eglDisplay != EGL14.EGL_NO_DISPLAY && encoderEglSurface != EGL14.EGL_NO_SURFACE) {
            try {
                EGL14.eglDestroySurface(eglDisplay, encoderEglSurface)
            } catch (_: Throwable) {}
        }
        encoderEglSurface = EGL14.EGL_NO_SURFACE
    }

    private fun releaseResourcesQuietly() {
        try { audioRecord?.release() } catch (_: Throwable) {}
        audioRecord = null

        try { audioCodec?.stop() } catch (_: Throwable) {}
        try { audioCodec?.release() } catch (_: Throwable) {}
        audioCodec = null

        try { videoCodec?.stop() } catch (_: Throwable) {}
        try { videoCodec?.release() } catch (_: Throwable) {}
        videoCodec = null

        try { codecInputSurface?.release() } catch (_: Throwable) {}
        codecInputSurface = null

        synchronized(muxerLock) {
            try {
                if (muxerStarted) muxer?.stop()
            } catch (_: Throwable) {}
            try {
                muxer?.release()
            } catch (_: Throwable) {}
            muxer = null
            muxerStarted = false
            pendingVideoSamples.clear()
            pendingAudioSamples.clear()
        }
    }

    companion object {
        private const val TAG = "GlVideoRecorder"
        private const val EGL_RECORDABLE_ANDROID = 0x3142
        private const val AUDIO_SAMPLE_RATE = 44_100
        private const val AUDIO_BIT_RATE = 128_000
        private const val AUDIO_BUFFER_SIZE = 2048
    }
}
