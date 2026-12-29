package de.hoko.musik

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat

/**
 * Android erlaubt den Blick auf die Wiedergabe anderer Apps nur einem Dienst mit
 * Benachrichtigungszugriff. Benachrichtigungen selbst werden nicht gelesen – sie sind im Manifest
 * komplett herausgefiltert.
 */
class PlayerService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private var watched: MediaControllerCompat? = null
    private var connected = false

    private val refresh = Runnable { MusicWidget.update(this); schedule() }
    private val tick = object : Runnable {
        override fun run() {
            MusicWidget.updateProgress(this@PlayerService)
            schedule()
        }
    }

    private val callback = object : MediaControllerCompat.Callback() {
        override fun onSessionReady() = changed()
        override fun onMetadataChanged(metadata: MediaMetadataCompat?) = changed()
        override fun onPlaybackStateChanged(state: PlaybackStateCompat?) = changed()
        override fun onShuffleModeChanged(shuffleMode: Int) = changed()
        override fun onRepeatModeChanged(repeatMode: Int) = changed()
        override fun onAudioInfoChanged(info: MediaControllerCompat.PlaybackInfo?) = changed()
        override fun onSessionDestroyed() = attach()
    }
    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { attach() }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = changed()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = changed()
    }
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = changed()
    }

    override fun onListenerConnected() {
        if (connected) return
        connected = true
        getSystemService(MediaSessionManager::class.java).addOnActiveSessionsChangedListener(sessions, Player.listener(this), handler)
        getSystemService(AudioManager::class.java).registerAudioDeviceCallback(devices, handler)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }, Context.RECEIVER_NOT_EXPORTED.takeIf { android.os.Build.VERSION.SDK_INT >= 33 } ?: 0)
        attach()
    }

    override fun onListenerDisconnected() = disconnect()

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (!connected) return
        connected = false
        getSystemService(MediaSessionManager::class.java).removeOnActiveSessionsChangedListener(sessions)
        getSystemService(AudioManager::class.java).unregisterAudioDeviceCallback(devices)
        unregisterReceiver(screen)
        watched?.unregisterCallback(callback)
        watched = null
        handler.removeCallbacksAndMessages(null)
    }

    private fun attach() {
        val c = Player.controller(this)
        if (c !== watched) {
            watched?.unregisterCallback(callback)
            watched = c
            c?.registerCallback(callback, handler)
        }
        changed()
    }

    /** Beim Liedwechsel kommen mehrere Meldungen kurz hintereinander – zu einer zusammenfassen. */
    private fun changed() {
        handler.removeCallbacks(refresh)
        if (connected) handler.postDelayed(refresh, 80)
    }

    /** Fortschritt im Sekundentakt, aber nur wenn Musik läuft und das Display an ist. */
    private fun schedule() {
        handler.removeCallbacks(tick)
        val playing = watched?.playbackState?.state == PlaybackStateCompat.STATE_PLAYING
        if (connected && playing && getSystemService(PowerManager::class.java).isInteractive) handler.postDelayed(tick, 1000)
    }
}
