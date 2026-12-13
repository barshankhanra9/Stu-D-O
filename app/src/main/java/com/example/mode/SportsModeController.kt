package com.example.mode

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.os.SystemClock
import android.util.Log
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import com.example.model.CameraMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * Dedicated Sports / Action optical engine (`CameraMode.SPORTS`).
 *
 * Uses Camera2Interop to lock fast continuous autofocus (`CONTROL_AF_MODE_CONTINUOUS_PICTURE`)
 * and prioritizes motion-freeze shutter speeds (1/1000s–1/2000s clamped to hardware
 * `SENSOR_INFO_EXPOSURE_TIME_RANGE`) while auto-scaling ISO within `SENSOR_INFO_SENSITIVITY_RANGE`.
 *
 * Captures directly from high-resolution `ImageAnalysis` (`SportsFrameRingBuffer`):
 * - Single taps grab the latest live YUV_420_888 frame instantaneously (<15ms) with a 60ms
 *   anti-bounce cooldown and zero MediaStore/session backlog.
 * - Press-and-hold prepends up to 5 pre-capture frames (~0.4s rolling buffer) and samples
 *   live frames every 80ms (~12 FPS, up to 20 frames max), encoding asynchronously on `Dispatchers.IO`
 *   with Laplacian sharpness scoring to tag `★ BEST`.
 */
class SportsModeController(
    private val host: ModeControllerHost,
    private val elapsedTimeProvider: () -> Long = { SystemClock.elapsedRealtime() }
) : CameraModeController {

    override val mode: CameraMode = CameraMode.SPORTS

    private val isShutterHeld = AtomicBoolean(false)
    private val activeBurstFrames = AtomicInteger(0)
    private val pressStateLock = Any()
    private val burstSeqCounter = AtomicLong(0L)

    private var burstJob: Job? = null
    private var lastTapElapsedMs: Long = 0L
    private var pendingPressFrame: YuvFrameSnapshot? = null
    private var pendingPressContext: CameraCaptureContext? = null
    private var hasEnteredBurstMode: Boolean = false
    private var activeBurstGroupId: String? = null

    @Volatile
    private var cachedExposureRangeNs: Range<Long>? = null

    @Volatile
    private var cachedIsoRange: Range<Int>? = null

    @Volatile
    private var supportsManualExposure: Boolean = false

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    override fun bindUseCases(context: CameraBindContext) {
        try {
            val c2Info = Camera2CameraInfo.from(context.cameraInfo)
            cachedExposureRangeNs = c2Info.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE
            )
            cachedIsoRange = c2Info.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE
            )
            val aeModes = c2Info.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES
            )
            supportsManualExposure = cachedExposureRangeNs != null &&
                cachedIsoRange != null &&
                (aeModes == null || aeModes.contains(CaptureRequest.CONTROL_AE_MODE_OFF))
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to inspect Camera2 ranges for Sports mode: ${t.message}")
            cachedExposureRangeNs = null
            cachedIsoRange = null
            supportsManualExposure = false
        }

        val motionFreeze = computeMotionFreezeExposure(
            autoExposureNs = host.getLastAutoExposureTimeNs(),
            autoIso = host.getLastAutoIso(),
            exposureRangeNs = cachedExposureRangeNs,
            isoRange = cachedIsoRange
        )
        host.updateUiState {
            it.copy(
                sportsShutterSpeedText = motionFreeze.formattedShutterText,
                isSportsBurstActive = false,
                sportsBurstCount = 0
            )
        }

        applyMotionFreezeOptions(context.cameraControl, motionFreeze)
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun applyMotionFreezeOptions(
        cameraControl: androidx.camera.core.CameraControl?,
        motionFreeze: MotionFreezeExposure
    ) {
        val control = cameraControl ?: return
        try {
            val c2Control = Camera2CameraControl.from(control)
            val builder = CaptureRequestOptions.Builder()
                .setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )

            if (supportsManualExposure) {
                builder
                    .setCaptureRequestOption(
                        CaptureRequest.CONTROL_AE_MODE,
                        CaptureRequest.CONTROL_AE_MODE_OFF
                    )
                    .setCaptureRequestOption(
                        CaptureRequest.SENSOR_EXPOSURE_TIME,
                        motionFreeze.exposureTimeNs
                    )
                    .setCaptureRequestOption(
                        CaptureRequest.SENSOR_SENSITIVITY,
                        motionFreeze.iso
                    )
            }
            c2Control.setCaptureRequestOptions(builder.build())
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to apply Sports Camera2Interop options: ${t.message}")
        }
    }

    override fun onShutterClick(context: CameraCaptureContext) {
        if (isShutterHeld.get() || burstJob?.isActive == true) return
        val now = elapsedTimeProvider()
        if (lastTapElapsedMs > 0L && (now - lastTapElapsedMs) < SINGLE_TAP_COOLDOWN_MS) {
            return
        }
        lastTapElapsedMs = now

        val snap = host.grabLatestSportsFrame()
        host.triggerClockTickHaptic()
        host.playShutterSound()
        host.triggerSportsShutterFeedback()

        if (snap != null) {
            host.dispatchSportsSingleYuvCapture(
                mediaCaptureManager = context.mediaCaptureManager,
                snapshot = snap
            )
        } else {
            host.dispatchSportsShot(
                mediaCaptureManager = context.mediaCaptureManager,
                isBurstFrame = false,
                onCaptureStarted = {},
                onCaptureFinished = {}
            )
        }
    }

    override fun onShutterPress(context: CameraCaptureContext) {
        if (isShutterHeld.get() || burstJob?.isActive == true) return
        val now = elapsedTimeProvider()
        if (lastTapElapsedMs > 0L && (now - lastTapElapsedMs) < SINGLE_TAP_COOLDOWN_MS) {
            return
        }
        lastTapElapsedMs = now

        isShutterHeld.set(true)
        activeBurstFrames.set(0)

        // Immediately grab live frame (<15ms) and give instant visual + haptic feedback on finger-down
        val immediateFrame = host.grabLatestSportsFrame()
        host.triggerClockTickHaptic()
        host.playShutterSound()
        host.triggerSportsShutterFeedback()

        synchronized(pressStateLock) {
            pendingPressFrame?.let { host.releaseSportsFrame(it) }
            pendingPressFrame = immediateFrame
            pendingPressContext = context
            hasEnteredBurstMode = false
            activeBurstGroupId = null
        }

        burstJob = host.scope.launch {
            delay(HOLD_THRESHOLD_MS)
            if (!isShutterHeld.get()) return@launch

            val initialFrame: YuvFrameSnapshot?
            val groupId: String
            synchronized(pressStateLock) {
                if (!isShutterHeld.get()) return@launch
                hasEnteredBurstMode = true
                initialFrame = pendingPressFrame
                pendingPressFrame = null
                groupId = "burst_${System.currentTimeMillis()}_${burstSeqCounter.incrementAndGet()}"
                activeBurstGroupId = groupId
            }

            // Prepend 0.4s rolling pre-capture ring buffer (up to 5 frames before the tap)
            val preFrames = if (initialFrame != null) {
                host.drainSportsPreCaptureFrames(excludeAtOrAfterTimestampNs = initialFrame.timestampNs)
            } else {
                host.drainSportsPreCaptureFrames()
            }
            val combinedInitial = ArrayList<YuvFrameSnapshot>(preFrames.size + 1)
            combinedInitial.addAll(preFrames)
            if (initialFrame != null) {
                combinedInitial.add(initialFrame)
            }
            val initialBatch = if (combinedInitial.size > MAX_BURST_FRAMES) {
                val excess = combinedInitial.drop(MAX_BURST_FRAMES)
                excess.forEach { host.releaseSportsFrame(it) }
                combinedInitial.take(MAX_BURST_FRAMES)
            } else {
                combinedInitial
            }

            val startCount = initialBatch.size
            activeBurstFrames.set(startCount)
            host.updateUiState {
                it.copy(
                    isSportsBurstActive = true,
                    sportsBurstCount = startCount.coerceIn(1, MAX_BURST_FRAMES)
                )
            }
            host.startSportsBurstSession(
                mediaCaptureManager = context.mediaCaptureManager,
                burstGroupId = groupId,
                initialFrames = initialBatch
            )

            while (isActive && isShutterHeld.get() && activeBurstFrames.get() < MAX_BURST_FRAMES) {
                delay(BURST_INTERVAL_MS)
                if (!isActive || !isShutterHeld.get()) break

                val liveSnap = host.grabLatestSportsFrame() ?: continue
                val frameIdx = activeBurstFrames.get()
                if (frameIdx >= MAX_BURST_FRAMES) {
                    host.releaseSportsFrame(liveSnap)
                    break
                }
                val newCount = activeBurstFrames.incrementAndGet()
                host.triggerClockTickHaptic()
                host.playShutterSound()
                host.triggerSportsShutterFeedback()
                host.updateUiState {
                    it.copy(
                        isSportsBurstActive = true,
                        sportsBurstCount = newCount.coerceAtMost(MAX_BURST_FRAMES)
                    )
                }
                host.appendSportsBurstFrame(
                    mediaCaptureManager = context.mediaCaptureManager,
                    burstGroupId = groupId,
                    frameIndex = frameIdx,
                    snapshot = liveSnap
                )
            }

            // Reached MAX_BURST_FRAMES while holding: finalize cleanly
            isShutterHeld.set(false)
            finalizeActiveBurstSession()
        }
    }

    override fun onShutterRelease() {
        val wasHolding = isShutterHeld.getAndSet(false)
        val singleFrameToSave: YuvFrameSnapshot?
        val capContext: CameraCaptureContext?
        val enteredBurst: Boolean

        synchronized(pressStateLock) {
            enteredBurst = hasEnteredBurstMode
            capContext = pendingPressContext
            if (!enteredBurst) {
                singleFrameToSave = pendingPressFrame
                pendingPressFrame = null
                pendingPressContext = null
            } else {
                singleFrameToSave = null
            }
        }

        if (!wasHolding && singleFrameToSave == null && !enteredBurst) return

        burstJob?.cancel()
        burstJob = null

        if (!enteredBurst) {
            host.updateUiState {
                it.copy(isSportsBurstActive = false, sportsBurstCount = 0)
            }
            if (singleFrameToSave != null && capContext != null) {
                host.dispatchSportsSingleYuvCapture(
                    mediaCaptureManager = capContext.mediaCaptureManager,
                    snapshot = singleFrameToSave
                )
            } else if (singleFrameToSave != null) {
                host.releaseSportsFrame(singleFrameToSave)
            } else if (capContext != null) {
                host.dispatchSportsShot(
                    mediaCaptureManager = capContext.mediaCaptureManager,
                    isBurstFrame = false,
                    onCaptureStarted = {},
                    onCaptureFinished = {}
                )
            }
        } else {
            finalizeActiveBurstSession()
        }
    }

    private fun finalizeActiveBurstSession() {
        val groupId: String?
        val capCtx: CameraCaptureContext?
        synchronized(pressStateLock) {
            groupId = activeBurstGroupId
            capCtx = pendingPressContext
            activeBurstGroupId = null
            pendingPressContext = null
            hasEnteredBurstMode = false
        }
        host.updateUiState {
            it.copy(
                isSportsBurstActive = false,
                sportsBurstCount = 0
            )
        }
        if (groupId != null && capCtx != null) {
            host.finalizeSportsBurstSession(
                mediaCaptureManager = capCtx.mediaCaptureManager,
                burstGroupId = groupId
            )
        }
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    override fun release() {
        isShutterHeld.set(false)
        burstJob?.cancel()
        burstJob = null
        synchronized(pressStateLock) {
            pendingPressFrame?.let { host.releaseSportsFrame(it) }
            pendingPressFrame = null
        }
        finalizeActiveBurstSession()
        val control = host.getActiveCameraControl()
        if (control != null) {
            try {
                Camera2CameraControl.from(control).clearCaptureRequestOptions()
            } catch (_: Throwable) {}
        }
    }

    data class MotionFreezeExposure(
        val exposureTimeNs: Long,
        val iso: Int,
        val formattedShutterText: String
    )

    companion object {
        private const val TAG = "SportsModeController"
        const val MAX_BURST_FRAMES = 20
        const val SINGLE_TAP_COOLDOWN_MS = 60L
        const val HOLD_THRESHOLD_MS = 150L
        const val BURST_INTERVAL_MS = 80L // ~12.5 FPS target burst cadence
        const val TARGET_SHUTTER_FAST_NS = 500_000L // 1/2000s
        const val TARGET_SHUTTER_STANDARD_NS = 1_000_000L // 1/1000s

        fun computeMotionFreezeExposure(
            autoExposureNs: Long,
            autoIso: Int,
            exposureRangeNs: Range<Long>?,
            isoRange: Range<Int>?
        ): MotionFreezeExposure {
            val safeAutoExp = if (autoExposureNs > 0L) autoExposureNs else 16_666_666L
            val safeAutoIso = if (autoIso > 0) autoIso else 100
            val evProduct = safeAutoExp.toDouble() * safeAutoIso.toDouble()

            val minExp = exposureRangeNs?.lower ?: 100_000L
            val maxExp = exposureRangeNs?.upper ?: 1_000_000_000L
            val minIso = isoRange?.lower ?: 50
            val maxIso = isoRange?.upper ?: 3200

            val fast2000 = TARGET_SHUTTER_FAST_NS.coerceIn(minExp, maxExp)
            val fast1000 = TARGET_SHUTTER_STANDARD_NS.coerceIn(minExp, maxExp)

            val isoAt2000 = (evProduct / fast2000.coerceAtLeast(1L)).roundToInt()
            val cleanIsoCeiling = maxOf(minIso, minOf(800, (maxIso * 0.45).roundToInt()))
            val chosenExp = if (isoAt2000 <= cleanIsoCeiling) fast2000 else fast1000

            val scaledIso = (evProduct / chosenExp.coerceAtLeast(1L))
                .roundToInt()
                .coerceIn(minIso, maxIso)

            val denom = (1_000_000_000.0 / chosenExp.coerceAtLeast(1L)).roundToInt().coerceAtLeast(1)
            val formatted = if (denom >= 2) "1/${denom}s" else "${(chosenExp / 1_000_000_000.0).roundToInt()}s"

            return MotionFreezeExposure(
                exposureTimeNs = chosenExp,
                iso = scaledIso,
                formattedShutterText = formatted
            )
        }
    }
}
