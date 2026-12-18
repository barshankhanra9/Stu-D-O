package com.example.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Process-wide singleton coordinator for capture processing and MediaStore commits.
 * Runs all save pipelines on an un-cancellable Application-scoped CoroutineScope
 * so minimizing the app immediately after shutter tap never aborts in-flight writes.
 */
object AppCaptureSaveCoordinator {

    class SaveToken internal constructor(val id: Long) {
        internal val released = AtomicBoolean(false)
    }

    data class CommittedMediaEvent(
        val eventId: Long,
        val uri: Uri,
        val isVideo: Boolean,
        val displayName: String,
        val width: Int = 0,
        val height: Int = 0,
        val sizeBytes: Long = 0L,
        val rawUri: Uri? = null,
        val message: String? = null,
        val timestampMs: Long = System.currentTimeMillis()
    )

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val appContextRef = AtomicReference<Context?>(null)
    private val activeSaveCount = AtomicInteger(0)
    private val tokenGenerator = AtomicLong(0L)
    private val eventIdGenerator = AtomicLong(0L)

    private val _inFlightSaveCount = MutableStateFlow(0)
    val inFlightSaveCount: StateFlow<Int> = _inFlightSaveCount.asStateFlow()

    private val _committedMediaEvents = MutableSharedFlow<CommittedMediaEvent>(extraBufferCapacity = 32)
    val committedMediaEvents: SharedFlow<CommittedMediaEvent> = _committedMediaEvents.asSharedFlow()

    private val _lastCommittedMedia = MutableStateFlow<CommittedMediaEvent?>(null)
    val lastCommittedMedia: StateFlow<CommittedMediaEvent?> = _lastCommittedMedia.asStateFlow()

    fun init(context: Context) {
        appContextRef.compareAndSet(null, context.applicationContext)
    }

    fun getAppContext(): Context? = appContextRef.get()

    fun currentPendingSaveCount(): Int = activeSaveCount.get().coerceAtLeast(0)

    fun hasPendingSaves(): Boolean = currentPendingSaveCount() > 0

    fun beginExternalSave(): SaveToken {
        val count = activeSaveCount.incrementAndGet().coerceAtLeast(1)
        _inFlightSaveCount.value = count
        return SaveToken(tokenGenerator.incrementAndGet())
    }

    fun completeExternalSave(token: SaveToken?) {
        if (token == null) return
        if (token.released.compareAndSet(false, true)) {
            val remaining = activeSaveCount.decrementAndGet().coerceAtLeast(0)
            if (activeSaveCount.get() < 0) {
                activeSaveCount.compareAndSet(-1, 0)
            }
            _inFlightSaveCount.value = remaining
        }
    }

    fun launchNonCancellableSave(
        label: String = "capture_save",
        onFinished: (() -> Unit)? = null,
        block: suspend CoroutineScope.() -> Unit
    ): Job {
        val token = beginExternalSave()
        return applicationScope.launch {
            try {
                withContext(NonCancellable) {
                    block()
                }
            } finally {
                completeExternalSave(token)
                try {
                    onFinished?.invoke()
                } catch (_: Throwable) {}
            }
        }
    }

    fun notifyMediaCommitted(
        uri: Uri,
        isVideo: Boolean,
        displayName: String,
        width: Int = 0,
        height: Int = 0,
        sizeBytes: Long = 0L,
        rawUri: Uri? = null,
        message: String? = null
    ): CommittedMediaEvent {
        val event = CommittedMediaEvent(
            eventId = eventIdGenerator.incrementAndGet(),
            uri = uri,
            isVideo = isVideo,
            displayName = displayName,
            width = width,
            height = height,
            sizeBytes = sizeBytes,
            rawUri = rawUri,
            message = message,
            timestampMs = System.currentTimeMillis()
        )
        _lastCommittedMedia.value = event
        _committedMediaEvents.tryEmit(event)
        return event
    }

    internal fun resetForTesting() {
        activeSaveCount.set(0)
        _inFlightSaveCount.value = 0
        _lastCommittedMedia.value = null
    }
}
