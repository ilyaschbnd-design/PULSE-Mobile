package com.pccommandcenter.mobile

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.content.ComponentName

class PulseMediaNotificationListener : NotificationListenerService() {
    companion object {
        @Volatile var activePackage: String? = null
        @Volatile var activeTitle: String? = null
        @Volatile var activeController: MediaController? = null
        @Volatile var activePlaybackState: Int = PlaybackState.STATE_NONE

        fun updateFromControllers(controllers: List<MediaController>) {
            val selected = controllers.firstOrNull {
                val state = it.playbackState?.state
                state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
            } ?: controllers.firstOrNull()
            activeController = selected
            activePackage = selected?.packageName
            activeTitle = selected?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: selected?.metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            activePlaybackState = selected?.playbackState?.state ?: PlaybackState.STATE_NONE
        }

        fun clearActive() {
            activeController = null
            activePackage = null
            activeTitle = null
            activePlaybackState = PlaybackState.STATE_NONE
        }
    }

    private var sessions: MediaSessionManager? = null
    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        updateFromControllers(controllers.orEmpty())
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            sessions = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
            val component = ComponentName(this, PulseMediaNotificationListener::class.java)
            sessions?.addOnActiveSessionsChangedListener(listener, component)
            updateFromControllers(sessions?.getActiveSessions(component).orEmpty())
        } catch (_: SecurityException) {
            clearActive()
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        refreshSessions()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        super.onNotificationRemoved(sbn)
        refreshSessions()
    }

    private fun refreshSessions() {
        try {
            val component = ComponentName(this, PulseMediaNotificationListener::class.java)
            updateFromControllers(sessions?.getActiveSessions(component).orEmpty())
        } catch (_: Exception) { }
    }

    override fun onListenerDisconnected() {
        try { sessions?.removeOnActiveSessionsChangedListener(listener) } catch (_: Exception) { }
        sessions = null
        clearActive()
        super.onListenerDisconnected()
    }
}
