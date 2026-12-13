package com.example.mode

import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import java.util.ArrayDeque

/**
 * Compact tightly-packed YUV_420_888 snapshot detached from CameraX's ImageProxy buffer
 * so the camera pipeline can immediately recycle ImageProxy frames without blocking.
 */
class YuvFrameSnapshot internal constructor(
    var width: Int = 0,
    var height: Int = 0,
    var rotationDegrees: Int = 0,
    var isFrontCamera: Boolean = false,
    var timestampNs: Long = 0L,
    var capturedAtElapsedMs: Long = 0L,
    yCapacity: Int = 0,
    uvCapacity: Int = 0
) {
    var yPlane: ByteArray = if (yCapacity > 0) ByteArray(yCapacity) else ByteArray(0)
    var uPlane: ByteArray = if (uvCapacity > 0) ByteArray(uvCapacity) else ByteArray(0)
    var vPlane: ByteArray = if (uvCapacity > 0) ByteArray(uvCapacity) else ByteArray(0)
    var ySize: Int = 0
    var uvWidth: Int = 0
    var uvHeight: Int = 0
    var uvSize: Int = 0

    internal fun ensureCapacity(reqY: Int, reqUv: Int) {
        if (yPlane.size < reqY) {
            yPlane = ByteArray(reqY)
        }
        if (uPlane.size < reqUv) {
            uPlane = ByteArray(reqUv)
        }
        if (vPlane.size < reqUv) {
            vPlane = ByteArray(reqUv)
        }
    }

    internal fun copyFrom(other: YuvFrameSnapshot) {
        ensureCapacity(other.ySize, other.uvSize)
        width = other.width
        height = other.height
        rotationDegrees = other.rotationDegrees
        isFrontCamera = other.isFrontCamera
        timestampNs = other.timestampNs
        capturedAtElapsedMs = other.capturedAtElapsedMs
        ySize = other.ySize
        uvWidth = other.uvWidth
        uvHeight = other.uvHeight
        uvSize = other.uvSize
        if (other.ySize > 0) {
            System.arraycopy(other.yPlane, 0, yPlane, 0, other.ySize)
        }
        if (other.uvSize > 0) {
            System.arraycopy(other.uPlane, 0, uPlane, 0, other.uvSize)
            System.arraycopy(other.vPlane, 0, vPlane, 0, other.uvSize)
        }
    }
}

/**
 * Rolling ring buffer + latest-frame cache for Sports Mode zero-backlog capture.
 *
 * - Keeps 1 latest live frame continuously refreshed for instantaneous (<15ms) single taps.
 * - Maintains a 5-frame (~400ms) rolling pre-capture ring buffer sampled every ~75ms.
 * - Reuses pre-allocated byte arrays via an internal pool so RAM stays flat over time.
 */
class SportsFrameRingBuffer(
    private val maxRingFrames: Int = DEFAULT_PRE_CAPTURE_FRAMES,
    private val ringSampleIntervalMs: Long = DEFAULT_RING_INTERVAL_MS,
    private val maxPoolSize: Int = DEFAULT_MAX_POOL_SIZE
) {
    companion object {
        const val DEFAULT_PRE_CAPTURE_FRAMES = 5
        const val DEFAULT_RING_INTERVAL_MS = 75L
        const val DEFAULT_MAX_POOL_SIZE = 18
    }

    private val lock = Any()
    private val freePool = ArrayDeque<YuvFrameSnapshot>(maxPoolSize)
    private val ringBuffer = ArrayDeque<YuvFrameSnapshot>(maxRingFrames)
    private var latestSnapshot: YuvFrameSnapshot? = null
    private var lastRingPushElapsedMs: Long = 0L

    fun offerImageProxy(
        imageProxy: ImageProxy,
        isFrontCamera: Boolean,
        nowElapsedMs: Long = android.os.SystemClock.elapsedRealtime()
    ) {
        val planes = imageProxy.planes
        if (planes.size < 3) return
        val w = imageProxy.width
        val h = imageProxy.height
        if (w <= 1 || h <= 1) return

        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]

        offerRawYuvBuffers(
            width = w,
            height = h,
            rotationDegrees = imageProxy.imageInfo.rotationDegrees,
            isFrontCamera = isFrontCamera,
            timestampNs = imageProxy.imageInfo.timestamp,
            nowElapsedMs = nowElapsedMs,
            yBuffer = yPlane.buffer,
            yRowStride = yPlane.rowStride,
            yPixelStride = yPlane.pixelStride,
            uBuffer = uPlane.buffer,
            uRowStride = uPlane.rowStride,
            uPixelStride = uPlane.pixelStride,
            vBuffer = vPlane.buffer,
            vRowStride = vPlane.rowStride,
            vPixelStride = vPlane.pixelStride
        )
    }

    fun offerRawYuvBuffers(
        width: Int,
        height: Int,
        rotationDegrees: Int,
        isFrontCamera: Boolean,
        timestampNs: Long,
        nowElapsedMs: Long,
        yBuffer: ByteBuffer,
        yRowStride: Int,
        yPixelStride: Int,
        uBuffer: ByteBuffer,
        uRowStride: Int,
        uPixelStride: Int,
        vBuffer: ByteBuffer,
        vRowStride: Int,
        vPixelStride: Int
    ) {
        if (width <= 1 || height <= 1 || yPixelStride <= 0 || uPixelStride <= 0 || vPixelStride <= 0) return

        val uvW = (width + 1) / 2
        val uvH = (height + 1) / 2
        val reqY = width * height
        val reqUv = uvW * uvH

        val targetSlot = synchronized(lock) {
            obtainOrCreateSlotLocked(reqY, reqUv)
        }

        targetSlot.ensureCapacity(reqY, reqUv)
        targetSlot.width = width
        targetSlot.height = height
        targetSlot.rotationDegrees = rotationDegrees
        targetSlot.isFrontCamera = isFrontCamera
        targetSlot.timestampNs = timestampNs
        targetSlot.capturedAtElapsedMs = nowElapsedMs
        targetSlot.ySize = reqY
        targetSlot.uvWidth = uvW
        targetSlot.uvHeight = uvH
        targetSlot.uvSize = reqUv

        copyPlane(yBuffer, width, height, yRowStride, yPixelStride, targetSlot.yPlane)
        copyPlane(uBuffer, uvW, uvH, uRowStride, uPixelStride, targetSlot.uPlane)
        copyPlane(vBuffer, uvW, uvH, vRowStride, vPixelStride, targetSlot.vPlane)

        synchronized(lock) {
            val prevLatest = latestSnapshot
            latestSnapshot = targetSlot

            val shouldPushToRing = prevLatest != null &&
                (lastRingPushElapsedMs == 0L || (nowElapsedMs - lastRingPushElapsedMs) >= ringSampleIntervalMs)

            if (shouldPushToRing && prevLatest != null) {
                lastRingPushElapsedMs = nowElapsedMs
                if (ringBuffer.size >= maxRingFrames) {
                    val evicted = ringBuffer.removeFirst()
                    returnSlotLocked(evicted)
                }
                ringBuffer.addLast(prevLatest)
            } else if (prevLatest != null) {
                returnSlotLocked(prevLatest)
            }
        }
    }

    /**
     * Pure JVM-friendly helper allowing direct planar array injection in unit tests or synthetic streams.
     */
    fun offerPackedFrame(
        width: Int,
        height: Int,
        rotationDegrees: Int,
        isFrontCamera: Boolean,
        timestampNs: Long,
        nowElapsedMs: Long,
        yData: ByteArray,
        uData: ByteArray,
        vData: ByteArray
    ) {
        val uvW = (width + 1) / 2
        val uvH = (height + 1) / 2
        val reqY = width * height
        val reqUv = uvW * uvH
        if (yData.size < reqY || uData.size < reqUv || vData.size < reqUv) return

        val slot = synchronized(lock) { obtainOrCreateSlotLocked(reqY, reqUv) }
        slot.ensureCapacity(reqY, reqUv)
        slot.width = width
        slot.height = height
        slot.rotationDegrees = rotationDegrees
        slot.isFrontCamera = isFrontCamera
        slot.timestampNs = timestampNs
        slot.capturedAtElapsedMs = nowElapsedMs
        slot.ySize = reqY
        slot.uvWidth = uvW
        slot.uvHeight = uvH
        slot.uvSize = reqUv
        System.arraycopy(yData, 0, slot.yPlane, 0, reqY)
        System.arraycopy(uData, 0, slot.uPlane, 0, reqUv)
        System.arraycopy(vData, 0, slot.vPlane, 0, reqUv)

        synchronized(lock) {
            val prevLatest = latestSnapshot
            latestSnapshot = slot
            val shouldPushToRing = prevLatest != null &&
                (lastRingPushElapsedMs == 0L || (nowElapsedMs - lastRingPushElapsedMs) >= ringSampleIntervalMs)
            if (shouldPushToRing && prevLatest != null) {
                lastRingPushElapsedMs = nowElapsedMs
                if (ringBuffer.size >= maxRingFrames) {
                    val evicted = ringBuffer.removeFirst()
                    returnSlotLocked(evicted)
                }
                ringBuffer.addLast(prevLatest)
            } else if (prevLatest != null) {
                returnSlotLocked(prevLatest)
            }
        }
    }

    /**
     * Immediately clones the latest frame (<5-15ms) so caller owns an isolated snapshot
     * and returns it via [release] once background encoding finishes.
     */
    fun grabLatestFrame(): YuvFrameSnapshot? {
        synchronized(lock) {
            val current = latestSnapshot ?: return null
            val copy = obtainOrCreateSlotLocked(current.ySize, current.uvSize)
            copy.copyFrom(current)
            return copy
        }
    }

    /**
     * Drains up to [maxRingFrames] chronological pre-capture frames (~400ms history).
     * Ownership transfers to caller, which must return each snapshot via [release].
     */
    fun drainPreCaptureFrames(excludeAtOrAfterTimestampNs: Long = Long.MAX_VALUE): List<YuvFrameSnapshot> {
        synchronized(lock) {
            if (ringBuffer.isEmpty()) return emptyList()
            val result = ArrayList<YuvFrameSnapshot>(ringBuffer.size)
            while (ringBuffer.isNotEmpty()) {
                val item = ringBuffer.removeFirst()
                if (item.timestampNs < excludeAtOrAfterTimestampNs) {
                    result.add(item)
                } else {
                    returnSlotLocked(item)
                }
            }
            return result
        }
    }

    fun ringSize(): Int = synchronized(lock) { ringBuffer.size }

    fun hasLatestFrame(): Boolean = synchronized(lock) { latestSnapshot != null }

    fun release(snapshot: YuvFrameSnapshot) {
        synchronized(lock) {
            returnSlotLocked(snapshot)
        }
    }

    fun clear() {
        synchronized(lock) {
            latestSnapshot?.let { returnSlotLocked(it) }
            latestSnapshot = null
            while (ringBuffer.isNotEmpty()) {
                ringBuffer.removeFirst()
            }
            freePool.clear()
            lastRingPushElapsedMs = 0L
        }
    }

    private fun obtainOrCreateSlotLocked(reqY: Int, reqUv: Int): YuvFrameSnapshot {
        val recycled = freePool.pollLast()
        return recycled ?: YuvFrameSnapshot(yCapacity = reqY, uvCapacity = reqUv)
    }

    private fun returnSlotLocked(slot: YuvFrameSnapshot) {
        if (freePool.size < maxPoolSize) {
            freePool.addLast(slot)
        }
    }

    private fun copyPlane(
        src: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int,
        dest: ByteArray
    ) {
        val dup = src.duplicate()
        val limit = dup.limit()
        if (pixelStride == 1 && rowStride == width && limit >= width * height) {
            dup.position(0)
            dup.get(dest, 0, width * height)
            return
        }
        var dstOffset = 0
        if (pixelStride == 1) {
            for (row in 0 until height) {
                val srcOffset = row * rowStride
                if (srcOffset + width <= limit) {
                    dup.position(srcOffset)
                    dup.get(dest, dstOffset, width)
                } else {
                    val avail = (limit - srcOffset).coerceIn(0, width)
                    if (avail > 0) {
                        dup.position(srcOffset)
                        dup.get(dest, dstOffset, avail)
                    }
                }
                dstOffset += width
            }
        } else {
            for (row in 0 until height) {
                val rowOffset = row * rowStride
                for (col in 0 until width) {
                    val idx = rowOffset + col * pixelStride
                    dest[dstOffset++] = if (idx in 0 until limit) dup.get(idx) else 0
                }
            }
        }
    }
}
