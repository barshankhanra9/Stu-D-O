package com.example.mode

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import com.example.R
import com.example.data.MediaCaptureManager
import com.example.model.CameraFilter
import com.example.model.CameraMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

class TimelapseModeController(
    private val host: ModeControllerHost
) : CameraModeController {

    override val mode: CameraMode = CameraMode.TIMELAPSE

    private var timerJob: Job? = null
    private var captureJob: Job? = null
    private val encoderMutex = Mutex()
    private var encoderSession: TimelapseMp4Encoder? = null
    private var outputTempFile: File? = null
    private var activeMediaCaptureManager: MediaCaptureManager? = null

    override fun bindUseCases(context: CameraBindContext) {
        host.clearProSettingsFromCamera()
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        val state = host.currentUiState
        if (state.isTimelapseEncoding) return

        if (state.isTimelapseRecording) {
            stopAndFinalizeTimelapse()
        } else {
            startTimelapse(context.mediaCaptureManager)
        }
    }

    override fun onShutterRelease() = Unit

    override fun release() {
        cancelWithoutSaving()
    }

    fun hasActiveRecording(): Boolean =
        host.currentUiState.isTimelapseRecording || encoderSession != null

    fun gracefulStopAndSave(): Boolean {
        if (!hasActiveRecording() || host.currentUiState.isTimelapseEncoding) return false
        stopAndFinalizeTimelapse()
        return true
    }

    private fun startTimelapse(mediaCaptureManager: MediaCaptureManager) {
        if (!mediaCaptureManager.hasSufficientStorage()) {
            host.showUserMessage("Insufficient storage space for timelapse")
            return
        }
        activeMediaCaptureManager = mediaCaptureManager
        host.triggerHaptic()
        host.playShutterSound()

        val tempDir = File(host.appContext.cacheDir, "timelapse_tmp").apply { mkdirs() }
        val tempFile = File(tempDir, "tl_${System.currentTimeMillis()}.mp4")
        outputTempFile = tempFile

        host.updateUiState {
            it.copy(
                isTimelapseRecording = true,
                timelapseElapsedSeconds = 0L,
                timelapseFramesCaptured = 0,
                isTimelapseEncoding = false
            )
        }

        // Elapsed wall-clock timer (ticks every 1s)
        timerJob?.cancel()
        timerJob = host.scope.launch {
            while (isActive && host.currentUiState.isTimelapseRecording) {
                delay(1000L)
                if (host.currentUiState.isTimelapseRecording) {
                    host.updateUiState {
                        it.copy(timelapseElapsedSeconds = it.timelapseElapsedSeconds + 1L)
                    }
                }
            }
        }

        // Frame interval acquisition & 30 FPS MediaCodec encoding loop
        captureJob?.cancel()
        captureJob = host.scope.launch {
            while (isActive && host.currentUiState.isTimelapseRecording) {
                val intervalMs = host.currentUiState.timelapseIntervalSeconds.coerceIn(1, 10) * 1000L
                val rawFrame = withContext(Dispatchers.Main) {
                    host.captureLatestFrameBitmap()
                }
                if (rawFrame != null) {
                    val activeFilter = host.currentUiState.selectedFilter
                    val encodedCount = withContext(Dispatchers.Default) {
                        encoderMutex.withLock {
                            try {
                                val encoder = encoderSession ?: createEncoderForFirstFrame(
                                    frame = rawFrame,
                                    outputFile = tempFile
                                ).also { encoderSession = it }
                                val filtered = applyOptionalFilter(rawFrame, activeFilter)
                                try {
                                    encoder.encodeFrame(filtered)
                                } finally {
                                    if (filtered !== rawFrame && !filtered.isRecycled) {
                                        filtered.recycle()
                                    }
                                }
                                encoder.frameCount
                            } catch (e: Throwable) {
                                Log.e(TAG, "Failed encoding timelapse frame", e)
                                -1
                            } finally {
                                if (!rawFrame.isRecycled) rawFrame.recycle()
                            }
                        }
                    }
                    if (encodedCount > 0) {
                        host.updateUiState {
                            it.copy(timelapseFramesCaptured = encodedCount)
                        }
                    }
                }
                delay(intervalMs)
            }
        }
    }

    private fun stopAndFinalizeTimelapse() {
        timerJob?.cancel()
        timerJob = null
        captureJob?.cancel()
        captureJob = null
        host.triggerHaptic()
        host.playShutterSound()

        val manager = activeMediaCaptureManager ?: MediaCaptureManager(host.appContext)
        host.updateUiState {
            it.copy(
                isTimelapseRecording = false,
                isTimelapseEncoding = true
            )
        }

        val encToFinish = encoderSession
        encoderSession = null
        val tempFile = outputTempFile
        outputTempFile = null
        val displayName = "StuDO_TL_${System.currentTimeMillis()}.mp4"

        com.example.data.AppCaptureSaveCoordinator.launchNonCancellableSave("timelapse_finalize") {
            var savedUri: android.net.Uri? = null
            var outWidth = 0
            var outHeight = 0
            try {
                val result = encoderMutex.withLock {
                    if (encToFinish != null) {
                        outWidth = encToFinish.width
                        outHeight = encToFinish.height
                        encToFinish.finish()
                    } else {
                        0
                    }
                }

                if (result > 0 && tempFile != null && tempFile.exists() && tempFile.length() > 0L) {
                    val durationMs = (result * 1000L) / TARGET_FPS
                    savedUri = withContext(Dispatchers.IO) {
                        manager.saveVideoFileToGallery(
                            sourceFile = tempFile,
                            filenamePrefix = "StuDO_TL_",
                            durationMs = durationMs,
                            width = outWidth,
                            height = outHeight
                        )
                    }
                    if (savedUri != null) {
                        com.example.data.AppCaptureSaveCoordinator.notifyMediaCommitted(
                            uri = savedUri,
                            isVideo = true,
                            displayName = displayName,
                            width = outWidth,
                            height = outHeight,
                            message = host.appContext.getString(R.string.timelapse_saved)
                        )
                    }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Failed finalizing timelapse MP4", e)
            } finally {
                try {
                    tempFile?.delete()
                } catch (_: Throwable) {}
            }

            withContext(Dispatchers.Main) {
                host.updateUiState {
                    it.copy(
                        isTimelapseRecording = false,
                        isTimelapseEncoding = false,
                        timelapseElapsedSeconds = 0L,
                        timelapseFramesCaptured = 0
                    )
                }
                if (savedUri != null) {
                    host.onExternalMediaSaved(
                        uri = savedUri,
                        isVideo = true,
                        displayName = displayName,
                        message = host.appContext.getString(R.string.timelapse_saved)
                    )
                } else {
                    host.showUserMessage("Timelapse cancelled (no frames recorded)")
                }
            }
        }
    }

    private fun cancelWithoutSaving() {
        timerJob?.cancel()
        timerJob = null
        captureJob?.cancel()
        captureJob = null
        val encToRelease = encoderSession
        encoderSession = null
        val fileToDelete = outputTempFile
        outputTempFile = null
        if (encToRelease != null || fileToDelete != null) {
            com.example.data.AppCaptureSaveCoordinator.applicationScope.launch(Dispatchers.Default) {
                encoderMutex.withLock {
                    try {
                        encToRelease?.abort()
                    } catch (_: Throwable) {}
                    try {
                        fileToDelete?.delete()
                    } catch (_: Throwable) {}
                }
            }
            host.updateUiState {
                it.copy(
                    isTimelapseRecording = false,
                    isTimelapseEncoding = false,
                    timelapseElapsedSeconds = 0L,
                    timelapseFramesCaptured = 0
                )
            }
        }
    }

    private fun createEncoderForFirstFrame(frame: Bitmap, outputFile: File): TimelapseMp4Encoder {
        val maxDim = 1280
        val w = frame.width.coerceAtLeast(16)
        val h = frame.height.coerceAtLeast(16)
        val scale = minOf(1f, maxDim.toFloat() / maxOf(w, h).toFloat())
        val targetW = ((w * scale).toInt() / 16 * 16).coerceIn(320, 1280)
        val targetH = ((h * scale).toInt() / 16 * 16).coerceIn(240, 1280)
        return TimelapseMp4Encoder(
            outputFile = outputFile,
            width = targetW,
            height = targetH,
            fps = TARGET_FPS
        )
    }

    private fun applyOptionalFilter(source: Bitmap, filter: CameraFilter): Bitmap {
        val cm = filter.toAndroidColorMatrix() ?: return source
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    companion object {
        private const val TAG = "TimelapseController"
        const val TARGET_FPS = 30
        val INTERVAL_OPTIONS_SECONDS = listOf(1, 2, 5, 10)
    }
}

/**
 * Pure Kotlin MediaCodec (H.264/AVC) + MediaMuxer 30 FPS MP4 encoder for Timelapse frames.
 */
private class TimelapseMp4Encoder(
    outputFile: File,
    val width: Int,
    val height: Int,
    private val fps: Int = 30
) {
    private val mimeType = MediaFormat.MIMETYPE_VIDEO_AVC
    private val codec: MediaCodec
    private val muxer: MediaMuxer
    private val chosenColorFormat: Int
    private var trackIndex = -1
    private var muxerStarted = false
    private val bufferInfo = MediaCodec.BufferInfo()
    private val frameDurationUs = 1_000_000L / fps.coerceAtLeast(1)
    private var lastWrittenPtsUs = -1L
    private var lastBitmapCopy: Bitmap? = null

    var frameCount: Int = 0
        private set

    init {
        val (codecInfo, colorFmt) = selectEncoderAndColorFormat(mimeType)
        chosenColorFormat = colorFmt
        codec = if (codecInfo != null) {
            MediaCodec.createByCodecName(codecInfo.name)
        } else {
            MediaCodec.createEncoderByType(mimeType)
        }

        val format = MediaFormat.createVideoFormat(mimeType, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, chosenColorFormat)
            val bitrate = (width * height * 6).coerceIn(2_000_000, 12_000_000)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    fun encodeFrame(bitmap: Bitmap) {
        val scaled = scaleCenterCrop(bitmap, width, height)
        try {
            lastBitmapCopy?.let { if (!it.isRecycled) it.recycle() }
            lastBitmapCopy = scaled.copy(Bitmap.Config.ARGB_8888, false)
            queueBitmapFrame(scaled, frameCount)
            frameCount++
            drainEncoder(endOfStream = false)
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    fun finish(): Int {
        if (frameCount == 0) {
            abort()
            return 0
        }
        // Ensure at least 2 encoded frames so MP4 players always have a valid duration
        if (frameCount == 1) {
            val hold = lastBitmapCopy
            if (hold != null && !hold.isRecycled) {
                queueBitmapFrame(hold, frameCount)
                frameCount++
                drainEncoder(endOfStream = false)
            }
        }
        lastBitmapCopy?.let { if (!it.isRecycled) it.recycle() }
        lastBitmapCopy = null

        val inputIdx = codec.dequeueInputBuffer(10_000L)
        if (inputIdx >= 0) {
            val eosPts = frameCount * frameDurationUs
            codec.queueInputBuffer(inputIdx, 0, 0, eosPts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
        drainEncoder(endOfStream = true)

        try {
            codec.stop()
        } catch (_: Throwable) {}
        try {
            codec.release()
        } catch (_: Throwable) {}
        try {
            if (muxerStarted) muxer.stop()
        } catch (_: Throwable) {}
        try {
            muxer.release()
        } catch (_: Throwable) {}
        return frameCount
    }

    fun abort() {
        lastBitmapCopy?.let { if (!it.isRecycled) it.recycle() }
        lastBitmapCopy = null
        try { codec.stop() } catch (_: Throwable) {}
        try { codec.release() } catch (_: Throwable) {}
        try { if (muxerStarted) muxer.stop() } catch (_: Throwable) {}
        try { muxer.release() } catch (_: Throwable) {}
    }

    private fun queueBitmapFrame(bmp: Bitmap, index: Int) {
        val inputIndex = codec.dequeueInputBuffer(20_000L)
        if (inputIndex < 0) return

        val ptsUs = index * frameDurationUs
        val argb = IntArray(width * height)
        bmp.getPixels(argb, 0, width, 0, 0, width, height)

        val inputImage = try {
            codec.getInputImage(inputIndex)
        } catch (_: Throwable) {
            null
        }

        if (inputImage != null && inputImage.planes.size >= 3) {
            writeArgbToImagePlanes(argb, width, height, inputImage)
            // Compute total buffer capacity written (codec reads full frame size from image)
            val bufferSize = width * height * 3 / 2
            codec.queueInputBuffer(inputIndex, 0, bufferSize, ptsUs, 0)
        } else {
            val inputBuffer = codec.getInputBuffer(inputIndex) ?: return
            inputBuffer.clear()
            val yuvBytes = ByteArray(width * height * 3 / 2)
            @Suppress("DEPRECATION")
            val semiPlanar = chosenColorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            encodeArgbToYuv420(argb, width, height, yuvBytes, semiPlanar = semiPlanar)
            val toWrite = minOf(yuvBytes.size, inputBuffer.remaining())
            inputBuffer.put(yuvBytes, 0, toWrite)
            codec.queueInputBuffer(inputIndex, 0, toWrite, ptsUs, 0)
        }
    }

    private fun drainEncoder(endOfStream: Boolean) {
        val timeoutUs = if (endOfStream) 10_000L else 2_000L
        var eosIterations = 0
        while (true) {
            val outIndex = codec.dequeueOutputBuffer(bufferInfo, timeoutUs)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++eosIterations > 25) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                }
                outIndex >= 0 -> {
                    val encodedData: ByteBuffer? = codec.getOutputBuffer(outIndex)
                    if (encodedData != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0) {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        encodedData.position(bufferInfo.offset)
                        encodedData.limit(bufferInfo.offset + bufferInfo.size)
                        if (bufferInfo.presentationTimeUs <= lastWrittenPtsUs) {
                            bufferInfo.presentationTimeUs = lastWrittenPtsUs + frameDurationUs
                        }
                        lastWrittenPtsUs = bufferInfo.presentationTimeUs
                        muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun scaleCenterCrop(src: Bitmap, dstW: Int, dstH: Int): Bitmap {
        if (src.width == dstW && src.height == dstH && src.config == Bitmap.Config.ARGB_8888) {
            return src
        }
        val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val srcRatio = src.width.toFloat() / src.height.toFloat().coerceAtLeast(1f)
        val dstRatio = dstW.toFloat() / dstH.toFloat().coerceAtLeast(1f)
        val srcRect = if (srcRatio > dstRatio) {
            val cropW = (src.height * dstRatio).toInt().coerceIn(1, src.width)
            val left = (src.width - cropW) / 2
            Rect(left, 0, left + cropW, src.height)
        } else {
            val cropH = (src.width / dstRatio).toInt().coerceIn(1, src.height)
            val top = (src.height - cropH) / 2
            Rect(0, top, src.width, top + cropH)
        }
        canvas.drawBitmap(src, srcRect, Rect(0, 0, dstW, dstH), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    private fun writeArgbToImagePlanes(argb: IntArray, w: Int, h: Int, image: android.media.Image) {
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixStride = vPlane.pixelStride

        for (y in 0 until h) {
            val rowOff = y * w
            val yOutRow = y * yRowStride
            val uvRow = y shr 1
            val uOutRow = uvRow * uRowStride
            val vOutRow = uvRow * vRowStride
            for (x in 0 until w) {
                val px = argb[rowOff + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val yVal = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                yBuf.put(yOutRow + x * yPixStride, yVal.toByte())
                if ((y and 1) == 0 && (x and 1) == 0) {
                    val uvCol = x shr 1
                    val uVal = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val vVal = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val uIdx = uOutRow + uvCol * uPixStride
                    val vIdx = vOutRow + uvCol * vPixStride
                    if (uIdx < uBuf.limit()) uBuf.put(uIdx, uVal.toByte())
                    if (vIdx < vBuf.limit()) vBuf.put(vIdx, vVal.toByte())
                }
            }
        }
    }

    private fun encodeArgbToYuv420(
        argb: IntArray,
        w: Int,
        h: Int,
        out: ByteArray,
        semiPlanar: Boolean
    ) {
        val frameSize = w * h
        var yIdx = 0
        var uIdx = frameSize
        var vIdx = frameSize + frameSize / 4
        var uvInterleavedIdx = frameSize

        for (y in 0 until h) {
            for (x in 0 until w) {
                val px = argb[y * w + x]
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val yVal = (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255)
                out[yIdx++] = yVal.toByte()
                if ((y and 1) == 0 && (x and 1) == 0) {
                    val uVal = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    val vVal = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255)
                    if (semiPlanar) {
                        if (uvInterleavedIdx + 1 < out.size) {
                            out[uvInterleavedIdx++] = uVal.toByte()
                            out[uvInterleavedIdx++] = vVal.toByte()
                        }
                    } else {
                        if (uIdx < out.size) out[uIdx++] = uVal.toByte()
                        if (vIdx < out.size) out[vIdx++] = vVal.toByte()
                    }
                }
            }
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        private fun selectEncoderAndColorFormat(mime: String): Pair<MediaCodecInfo?, Int> {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            val encoders = list.filter { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
            }
            for (info in encoders) {
                val caps = try {
                    info.getCapabilitiesForType(mime)
                } catch (_: Throwable) {
                    null
                } ?: continue
                val fmts = caps.colorFormats
                if (fmts.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)) {
                    return info to MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                }
                if (fmts.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)) {
                    return info to MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                }
                if (fmts.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar)) {
                    return info to MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                }
            }
            return null to MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        }
    }
}
