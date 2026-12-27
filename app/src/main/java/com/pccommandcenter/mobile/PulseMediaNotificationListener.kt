package com.pccommandcenter.mobile

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.service.notification.NotificationListenerService
import android.content.ComponentName

class PulseMediaNotificationListener : NotificationListenerService() {
    companion object {
        @Volatile var activePackage: String? = null
        @Volatile var activeTitle: String? = null
        @Volatile var activeController: MediaController? = null
    }

    private var sessions: MediaSessionManager? = null
    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        updateActiveSession(controllers.orEmpty())
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            sessions = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
            val component = ComponentName(this, PulseMediaNotificationListener::class.java)
            sessions?.addOnActiveSessionsChangedListener(listener, component)
            updateActiveSession(sessions?.getActiveSessions(component).orEmpty())
        } catch (_: SecurityException) {
            activePackage = null
            activeTitle = null
            activeController = null
        }
    }

    override fun onListenerDisconnected() {
        try { sessions?.removeOnActiveSessionsChangedListener(listener) } catch (_: Exception) { }
        sessions = null
        activeController = null
        activePackage = null
        activeTitle = null
        super.onListenerDisconnected()
    }

    private fun updateActiveSession(controllers: List<MediaController>) {
        val selected = controllers.firstOrNull {
            val state = it.playbackState?.state
            state == android.media.session.PlaybackState.STATE_PLAYING ||
                state == android.media.session.PlaybackState.STATE_BUFFERING
        } ?: controllers.firstOrNull()
        activeController = selected
        activePackage = selected?.packageName
        activeTitle = selected?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
    }
}
