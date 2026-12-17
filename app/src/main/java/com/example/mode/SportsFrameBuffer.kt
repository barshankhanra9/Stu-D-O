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
    uvCapacity: Int = 0,
    preferPackedNv21Uv: Boolean = false
) {
    var yPlane: ByteArray = if (yCapacity > 0) ByteArray(yCapacity) else ByteArray(0)
    var uPlane: ByteArray = if (!preferPackedNv21Uv && uvCapacity > 0) ByteArray(uvCapacity) else ByteArray(0)
    var vPlane: ByteArray = if (!preferPackedNv21Uv && uvCapacity > 0) ByteArray(uvCapacity) else ByteArray(0)
    var packedNv21Uv: ByteArray = if (preferPackedNv21Uv && uvCapacity > 0) ByteArray(uvCapacity * 2) else ByteArray(0)
    var hasPackedNv21Uv: Boolean = false
    var ySize: Int = 0
    var uvWidth: Int = 0
    var uvHeight: Int = 0
    var uvSize: Int = 0

    internal fun ensureCapacity(reqY: Int, reqUv: Int, preferPackedNv21: Boolean = false) {
        if (yPlane.size < reqY) {
            yPlane = ByteArray(reqY)
        }
        if (preferPackedNv21) {
            val reqPackedUv = reqUv * 2
            if (packedNv21Uv.size < reqPackedUv) {
                packedNv21Uv = ByteArray(reqPackedUv)
            }
        } else {
            if (uPlane.size < reqUv) {
                uPlane = ByteArray(reqUv)
            }
            if (vPlane.size < reqUv) {
                vPlane = ByteArray(reqUv)
            }
        }
    }

    internal fun copyFrom(other: YuvFrameSnapshot) {
        val packed = other.hasPackedNv21Uv
        ensureCapacity(other.ySize, other.uvSize, preferPackedNv21 = packed)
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
        hasPackedNv21Uv = packed
        if (other.ySize > 0) {
            System.arraycopy(other.yPlane, 0, yPlane, 0, other.ySize)
        }
        if (other.uvSize > 0) {
            if (packed) {
                System.arraycopy(other.packedNv21Uv, 0, packedNv21Uv, 0, other.uvSize * 2)
            } else {
                System.arraycopy(other.uPlane, 0, uPlane, 0, other.uvSize)
                System.arraycopy(other.vPlane, 0, vPlane, 0, other.uvSize)
            }
        }
    }
}

/**
 * Rolling ring buffer + latest-frame cache for Sports Mode zero-backlog capture.
 *
 * - Keeps 1 latest live frame continuously refreshed for instantaneous (<30ms) single taps.
 * - Maintains a 5-frame (~400ms) rolling pre-capture ring buffer sampled every ~75ms.
 * - Bulk-copies YUV_420_888 planes via native ByteBuffer/arraycopy transfers and packs NV21 UV
 *   directly to avoid slow pixel-by-pixel JNI ByteBuffer loops even at 12.5MP (4080x3072).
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
        private const val LARGE_FRAME_Y_THRESHOLD_BYTES = 4_000_000
        private const val LARGE_FRAME_MAX_FREE_SLOTS = 8
    }

    private val lock = Any()
    private val freePool = ArrayDeque<YuvFrameSnapshot>(maxPoolSize)
    private val ringBuffer = ArrayDeque<YuvFrameSnapshot>(maxRingFrames)
    private var latestSnapshot: YuvFrameSnapshot? = null
    private var lastRingPushElapsedMs: Long = 0L

    // Thread-local scratch arrays so multi-megapixel UV planes are read with 1 bulk JNI call per plane
    private val uScratchLocal = ThreadLocal<ByteArray>()
    private val vScratchLocal = ThreadLocal<ByteArray>()
    private val yRowScratchLocal = ThreadLocal<ByteArray>()

    fun offerImageProxy(
        imageProxy: ImageProxy,
        isFrontCamera: Boolean,
        nowElapsedMs: Long = android.os.SystemClock.elapsedRealtime(),
        skipRingHistory: Boolean = false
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
            vPixelStride = vPlane.pixelStride,
            skipRingHistory = skipRingHistory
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
        vPixelStride: Int,
        skipRingHistory: Boolean = false
    ) {
        if (width <= 1 || height <= 1 || yPixelStride <= 0 || uPixelStride <= 0 || vPixelStride <= 0) return

        val uvW = (width + 1) / 2
        val uvH = (height + 1) / 2
        val reqY = width * height
        val reqUv = uvW * uvH

        val targetSlot = synchronized(lock) {
            obtainOrCreateSlotLocked(reqY, reqUv, preferPackedNv21Uv = true)
        }

        targetSlot.ensureCapacity(reqY, reqUv, preferPackedNv21 = true)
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
        targetSlot.hasPackedNv21Uv = true

        copyYPlaneBulk(yBuffer, width, height, yRowStride, yPixelStride, targetSlot.yPlane)
        packUvPlanesToNv21Bulk(
            uBuffer = uBuffer,
            uRowStride = uRowStride,
            uPixelStride = uPixelStride,
            vBuffer = vBuffer,
            vRowStride = vRowStride,
            vPixelStride = vPixelStride,
            uvWidth = uvW,
            uvHeight = uvH,
            destNv21Uv = targetSlot.packedNv21Uv
        )

        synchronized(lock) {
            val prevLatest = latestSnapshot
            latestSnapshot = targetSlot

            val shouldPushToRing = !skipRingHistory &&
                prevLatest != null &&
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

        val slot = synchronized(lock) { obtainOrCreateSlotLocked(reqY, reqUv, preferPackedNv21Uv = false) }
        slot.ensureCapacity(reqY, reqUv, preferPackedNv21 = false)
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
        slot.hasPackedNv21Uv = false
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
     * Immediately clones the latest frame (<30ms even at 12.5MP) so caller owns an isolated snapshot
     * and returns it via [release] once background encoding finishes.
     */
    fun grabLatestFrame(): YuvFrameSnapshot? {
        synchronized(lock) {
            val current = latestSnapshot ?: return null
            val copy = obtainOrCreateSlotLocked(
                reqY = current.ySize,
                reqUv = current.uvSize,
                preferPackedNv21Uv = current.hasPackedNv21Uv
            )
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
            latestSnapshot = null
            while (ringBuffer.isNotEmpty()) {
                ringBuffer.removeFirst()
            }
            freePool.clear()
            lastRingPushElapsedMs = 0L
        }
    }

    private fun obtainOrCreateSlotLocked(
        reqY: Int,
        reqUv: Int,
        preferPackedNv21Uv: Boolean
    ): YuvFrameSnapshot {
        val recycled = freePool.pollLast()
        return recycled ?: YuvFrameSnapshot(
            yCapacity = reqY,
            uvCapacity = reqUv,
            preferPackedNv21Uv = preferPackedNv21Uv
        )
    }

    private fun returnSlotLocked(slot: YuvFrameSnapshot) {
        val poolLimit = if (slot.yPlane.size >= LARGE_FRAME_Y_THRESHOLD_BYTES) {
            minOf(maxPoolSize, LARGE_FRAME_MAX_FREE_SLOTS)
        } else {
            maxPoolSize
        }
        if (freePool.size < poolLimit) {
            freePool.addLast(slot)
        }
    }

    private fun ensureThreadLocalScratch(local: ThreadLocal<ByteArray>, requiredSize: Int): ByteArray {
        val existing = local.get()
        if (existing != null && existing.size >= requiredSize) {
            return existing
        }
        val created = ByteArray(requiredSize)
        local.set(created)
        return created
    }

    private fun copyYPlaneBulk(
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
            val rowSpan = (width - 1) * pixelStride + 1
            val rowBuf = ensureThreadLocalScratch(yRowScratchLocal, rowSpan)
            for (row in 0 until height) {
                val rowOffset = row * rowStride
                val avail = (limit - rowOffset).coerceIn(0, rowSpan)
                if (avail > 0) {
                    dup.position(rowOffset)
                    dup.get(rowBuf, 0, avail)
                }
                var col = 0
                var srcIdx = 0
                while (col < width) {
                    dest[dstOffset++] = if (srcIdx < avail) rowBuf[srcIdx] else 0
                    srcIdx += pixelStride
                    col++
                }
            }
        }
    }

    private fun packUvPlanesToNv21Bulk(
        uBuffer: ByteBuffer,
        uRowStride: Int,
        uPixelStride: Int,
        vBuffer: ByteBuffer,
        vRowStride: Int,
        vPixelStride: Int,
        uvWidth: Int,
        uvHeight: Int,
        destNv21Uv: ByteArray
    ) {
        val vDup = vBuffer.duplicate()
        val uDup = uBuffer.duplicate()
        val vLimit = vDup.limit()
        val uLimit = uDup.limit()

        val vReadBytes = if (vLimit > 0) minOf(vLimit, (uvHeight - 1) * vRowStride + (uvWidth - 1) * vPixelStride + 1) else 0
        val uReadBytes = if (uLimit > 0) minOf(uLimit, (uvHeight - 1) * uRowStride + (uvWidth - 1) * uPixelStride + 1) else 0

        val vBytes = ensureThreadLocalScratch(vScratchLocal, maxOf(1, vReadBytes))
        val uBytes = ensureThreadLocalScratch(uScratchLocal, maxOf(1, uReadBytes))

        if (vReadBytes > 0) {
            vDup.position(0)
            vDup.get(vBytes, 0, vReadBytes)
        }
        if (uReadBytes > 0) {
            uDup.position(0)
            uDup.get(uBytes, 0, uReadBytes)
        }

        // Fast-path when V buffer already carries interleaved NV21 [V0, U0, V1, U1, ...] with matching stride
        if (vPixelStride == 2 && uPixelStride == 2 && vRowStride == uRowStride) {
            val rowInterleavedBytes = uvWidth * 2
            val isInterleavedNv21 = vReadBytes >= 2 &&
                uReadBytes >= 1 &&
                vBytes[1] == uBytes[0] &&
                (vReadBytes < 4 || uReadBytes < 3 || vBytes[3] == uBytes[2]) &&
                vRowStride >= rowInterleavedBytes

            if (isInterleavedNv21) {
                if (vRowStride == rowInterleavedBytes && vReadBytes >= uvHeight * rowInterleavedBytes) {
                    System.arraycopy(vBytes, 0, destNv21Uv, 0, uvHeight * rowInterleavedBytes)
                    return
                }
                var outIdx = 0
                for (r in 0 until uvHeight) {
                    val srcRowStart = r * vRowStride
                    val rowAvail = (vReadBytes - srcRowStart).coerceIn(0, rowInterleavedBytes)
                    if (rowAvail > 0) {
                        System.arraycopy(vBytes, srcRowStart, destNv21Uv, outIdx, rowAvail)
                    }
                    if (rowAvail < rowInterleavedBytes) {
                        val lastVIdx = srcRowStart + (uvWidth - 1) * 2
                        val lastUIdx = r * uRowStride + (uvWidth - 1) * 2
                        if (rowAvail == rowInterleavedBytes - 1 && lastUIdx < uReadBytes) {
                            destNv21Uv[outIdx + rowInterleavedBytes - 1] = uBytes[lastUIdx]
                        } else if (lastVIdx >= vReadBytes) {
                            java.util.Arrays.fill(destNv21Uv, outIdx + rowAvail, outIdx + rowInterleavedBytes, 128.toByte())
                        }
                    }
                    outIdx += rowInterleavedBytes
                }
                return
            }
        }

        // General primitive ByteArray pack (zero JNI calls in loop)
        var outIdx = 0
        if (vPixelStride == 1 && uPixelStride == 1) {
            for (r in 0 until uvHeight) {
                val vRow = r * vRowStride
                val uRow = r * uRowStride
                for (c in 0 until uvWidth) {
                    val vi = vRow + c
                    val ui = uRow + c
                    destNv21Uv[outIdx++] = if (vi < vReadBytes) vBytes[vi] else 128.toByte()
                    destNv21Uv[outIdx++] = if (ui < uReadBytes) uBytes[ui] else 128.toByte()
                }
            }
        } else {
            for (r in 0 until uvHeight) {
                var vi = r * vRowStride
                var ui = r * uRowStride
                for (c in 0 until uvWidth) {
                    destNv21Uv[outIdx++] = if (vi in 0 until vReadBytes) vBytes[vi] else 128.toByte()
                    destNv21Uv[outIdx++] = if (ui in 0 until uReadBytes) uBytes[ui] else 128.toByte()
                    vi += vPixelStride
                    ui += uPixelStride
                }
            }
        }
    }
}
