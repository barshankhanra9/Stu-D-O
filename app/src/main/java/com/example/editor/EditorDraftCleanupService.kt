package com.example.editor

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Ephemeral task-removal sentinel that guarantees any active paused Photo Editor draft
 * (`cacheDir/editor_draft.json`, `editor_draft_thumb.jpg`, and imported temp copy)
 * is wiped cleanly even if the user swipes the app away from Recents.
 */
class EditorDraftCleanupService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        EditorDraftManager.clearDraftFilesOnExit(applicationContext)
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }
}
