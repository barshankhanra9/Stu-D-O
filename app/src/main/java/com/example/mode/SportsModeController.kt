package com.example.mode

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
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
import kotlin.math.roundToInt

/**
 * Dedicated Sports / Action optical engine (`CameraMode.SPORTS`).
 *
 * Uses Camera2Interop to lock fast continuous autofocus (`CONTROL_AF_MODE_CONTINUOUS_PICTURE`)
 * and prioritizes motion-freeze shutter speeds (1/1000s–1/2000s clamped to hardware
 * `SENSOR_INFO_EXPOSURE_TIME_RANGE`) while auto-scaling ISO within `SENSOR_INFO_SENSITIVITY_RANGE`.
 *
 * Supports both instantaneous single-tap zero-lag photos and press-and-hold rapid bursts
 * (~10 fps, up to [MAX_BURST_FRAMES] frames) saved asynchronously on `Dispatchers.IO`.
 */
class SportsModeController(
    private val host: ModeControllerHost
) : CameraModeController {

    override val mode: CameraMode = CameraMode.SPORTS

    private val isShutterHeld = AtomicBoolean(false)
    private val activeBurstFrames = AtomicInteger(0)
    private var burstJob: Job? = null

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
        if (burstJob?.isActive == true || isShutterHeld.get()) return
        host.dispatchSportsShot(
            mediaCaptureManager = context.mediaCaptureManager,
            isBurstFrame = false,
            onCaptureStarted = {
                host.triggerHeavyClickHaptic()
                host.playShutterSound()
            },
            onCaptureFinished = {}
        )
    }

    override fun onShutterPress(context: CameraCaptureContext) {
        if (burstJob?.isActive == true) return
        isShutterHeld.set(true)
        activeBurstFrames.set(0)

        burstJob = host.scope.launch {
            val inFlightFrame = AtomicBoolean(true)
            // Fire first instant zero-lag shot immediately on press
            host.dispatchSportsShot(
                mediaCaptureManager = context.mediaCaptureManager,
                isBurstFrame = true,
                onCaptureStarted = {
                    val count = activeBurstFrames.incrementAndGet()
                    host.triggerClockTickHaptic()
                    host.playShutterSound()
                    if (isShutterHeld.get()) {
                        host.updateUiState {
                            it.copy(
                                isSportsBurstActive = true,
                                sportsBurstCount = count.coerceAtMost(MAX_BURST_FRAMES)
                            )
                        }
                    }
                },
                onCaptureFinished = {
                    inFlightFrame.set(false)
                }
            )

            // Wait hold threshold before entering continuous high-speed burst
            delay(HOLD_THRESHOLD_MS)
            if (!isShutterHeld.get()) {
                host.updateUiState {
                    it.copy(isSportsBurstActive = false, sportsBurstCount = 0)
                }
                return@launch
            }

            host.updateUiState {
                it.copy(
                    isSportsBurstActive = true,
                    sportsBurstCount = activeBurstFrames.get().coerceIn(1, MAX_BURST_FRAMES)
                )
            }

            while (isActive && isShutterHeld.get() && activeBurstFrames.get() < MAX_BURST_FRAMES) {
                if (!inFlightFrame.get()) {
                    inFlightFrame.set(true)
                    host.dispatchSportsShot(
                        mediaCaptureManager = context.mediaCaptureManager,
                        isBurstFrame = true,
                        onCaptureStarted = {
                            val nextCount = activeBurstFrames.incrementAndGet()
                            host.triggerClockTickHaptic()
                            host.playShutterSound()
                            host.updateUiState {
                                it.copy(
                                    isSportsBurstActive = true,
                                    sportsBurstCount = nextCount.coerceAtMost(MAX_BURST_FRAMES)
                                )
                            }
                        },
                        onCaptureFinished = {
                            inFlightFrame.set(false)
                        }
                    )
                }
                delay(BURST_INTERVAL_MS)
            }

            val totalCaptured = activeBurstFrames.get()
            isShutterHeld.set(false)
            host.updateUiState {
                it.copy(
                    isSportsBurstActive = false,
                    sportsBurstCount = 0,
                    userMessage = if (totalCaptured > 1) {
                        "Saved $totalCaptured burst frames"
                    } else {
                        it.userMessage
                    }
                )
            }
        }
    }

    override fun onShutterRelease() {
        val wasHolding = isShutterHeld.getAndSet(false)
        if (!wasHolding) return
        val totalCaptured = activeBurstFrames.get()
        burstJob?.cancel()
        burstJob = null
        host.updateUiState {
            it.copy(
                isSportsBurstActive = false,
                sportsBurstCount = 0,
                userMessage = if (totalCaptured > 1) {
                    "Saved $totalCaptured burst frames"
                } else {
                    it.userMessage
                }
            )
        }
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    override fun release() {
        isShutterHeld.set(false)
        burstJob?.cancel()
        burstJob = null
        host.updateUiState {
            it.copy(
                isSportsBurstActive = false,
                sportsBurstCount = 0
            )
        }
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
        private const val HOLD_THRESHOLD_MS = 180L
        private const val BURST_INTERVAL_MS = 95L // ~10.5 fps target burst cadence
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
