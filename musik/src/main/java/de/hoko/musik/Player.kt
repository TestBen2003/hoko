package de.hoko.musik

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import java.io.File

/** Zugriff auf die laufende Spotify-Wiedergabe. Alles hier läuft im Haupt-Thread. */
object Player {
    const val SPOTIFY = "com.spotify.music"
    private var controller: MediaControllerCompat? = null
    private var artSource: Bitmap? = null
    private var art: Bitmap? = null
    private var savedKey: String? = null

    fun hasAccess(context: Context) =
        context.getSystemService(android.app.NotificationManager::class.java).isNotificationListenerAccessGranted(listener(context))

    fun listener(context: Context) = ComponentName(context, PlayerService::class.java)

    /** Aktuelle Spotify-Sitzung oder null, wenn Spotify nicht läuft oder die Freigabe fehlt. */
    fun controller(context: Context): MediaControllerCompat? {
        val token = try {
            context.getSystemService(MediaSessionManager::class.java).getActiveSessions(listener(context))
                .firstOrNull { it.packageName == SPOTIFY }?.sessionToken
        } catch (_: SecurityException) {
            null
        }
        if (token == null) controller = null
        else if (controller?.sessionToken?.token as? MediaSession.Token != token) {
            controller = MediaControllerCompat(context.applicationContext, MediaSessionCompat.Token.fromToken(token))
        }
        return controller
    }

    fun position(s: PlaybackStateCompat?, duration: Long): Long {
        if (s == null || s.position < 0) return 0
        val passed = if (s.state == PlaybackStateCompat.STATE_PLAYING && s.lastPositionUpdateTime > 0)
            ((SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong() else 0
        return (s.position + passed).coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
    }

    fun current(context: Context): Track? {
        val c = controller(context)
        val m = c?.metadata
        val title = m?.getString(MediaMetadataCompat.METADATA_KEY_TITLE)
            ?: m?.getString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE)
        if (c == null || m == null || title.isNullOrBlank()) return last(context)
        val s = c.playbackState
        val duration = m.getLong(MediaMetadataCompat.METADATA_KEY_DURATION)
        val track = Track(
            title = title,
            artist = m.getString(MediaMetadataCompat.METADATA_KEY_ARTIST) ?: m.getString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty(),
            art = art(m.getBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadataCompat.METADATA_KEY_ART) ?: m.getBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON)),
            playing = s?.state == PlaybackStateCompat.STATE_PLAYING || s?.state == PlaybackStateCompat.STATE_BUFFERING,
            position = position(s, duration),
            duration = duration,
            shuffle = shuffle(c),
            repeat = repeat(c),
            device = device(context, c),
        )
        save(context, track)
        return track
    }

    private fun custom(c: MediaControllerCompat, match: (String, String) -> Boolean) =
        c.playbackState?.customActions?.firstOrNull { match(it.action.orEmpty(), it.name?.toString().orEmpty()) }

    private fun shuffle(c: MediaControllerCompat): Boolean? = when (c.shuffleMode) {
        PlaybackStateCompat.SHUFFLE_MODE_ALL, PlaybackStateCompat.SHUFFLE_MODE_GROUP -> true
        else -> custom(c, ActionGuess::isShuffle)?.let { ActionGuess.isOn(it.action, it.name.toString()) }
            ?: if (c.shuffleMode == PlaybackStateCompat.SHUFFLE_MODE_NONE) false else null
    }

    private fun repeat(c: MediaControllerCompat): Repeat? = when (c.repeatMode) {
        PlaybackStateCompat.REPEAT_MODE_ONE -> Repeat.ONE
        PlaybackStateCompat.REPEAT_MODE_ALL, PlaybackStateCompat.REPEAT_MODE_GROUP -> Repeat.ALL
        else -> custom(c, ActionGuess::isRepeat)?.let { ActionGuess.isOn(it.action, it.name.toString()) }?.let { if (it) Repeat.ALL else Repeat.OFF }
            ?: if (c.repeatMode == PlaybackStateCompat.REPEAT_MODE_NONE) Repeat.OFF else null
    }

    fun toggleShuffle(context: Context) {
        val c = controller(context) ?: return
        custom(c, ActionGuess::isShuffle)?.let { return c.transportControls.sendCustomAction(it, null) }
        c.transportControls.setShuffleMode(if (shuffle(c) == true) PlaybackStateCompat.SHUFFLE_MODE_NONE else PlaybackStateCompat.SHUFFLE_MODE_ALL)
    }

    fun toggleRepeat(context: Context) {
        val c = controller(context) ?: return
        custom(c, ActionGuess::isRepeat)?.let { return c.transportControls.sendCustomAction(it, null) }
        // Reihenfolge wie in Spotify: aus → alles → ein Lied → aus
        c.transportControls.setRepeatMode(
            when (repeat(c)) {
                Repeat.ALL -> PlaybackStateCompat.REPEAT_MODE_ONE
                Repeat.ONE -> PlaybackStateCompat.REPEAT_MODE_NONE
                else -> PlaybackStateCompat.REPEAT_MODE_ALL
            },
        )
    }

    /** Name des Geräts, auf dem die Musik läuft; null = Handy-Lautsprecher. */
    private fun device(context: Context, c: MediaControllerCompat): String? {
        if (c.playbackInfo?.playbackType == MediaControllerCompat.PlaybackInfo.PLAYBACK_TYPE_REMOTE) return "Spotify Connect"
        return context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER) }
            ?.productName?.toString()?.ifBlank { null }
    }

    /** Cover verkleinern und Ecken abrunden – einmal pro Lied. */
    private fun art(source: Bitmap?): Bitmap? {
        if (source == null) return null
        if (source === artSource) return art
        val size = 256
        val side = minOf(source.width, source.height)
        val square = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
        val scaled = Bitmap.createScaledBitmap(square, size, size, true).copy(Bitmap.Config.ARGB_8888, false)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        Canvas(out).drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), 22f, 22f, paint)
        artSource = source
        art = out
        return out
    }

    // Das letzte Lied bleibt stehen, auch wenn Spotify beendet wurde.
    private fun save(context: Context, t: Track) {
        val key = "${t.title}|${t.artist}|${t.art?.generationId}"
        if (key == savedKey) return
        savedKey = key
        context.getSharedPreferences("last", 0).edit().putString("title", t.title).putString("artist", t.artist).apply()
        val file = File(context.filesDir, "cover.png")
        val bitmap = t.art
        Thread {
            runCatching {
                if (bitmap == null) file.delete() else file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }.onFailure { Log.w("Player", "Cover nicht gespeichert", it) }
        }.start()
    }

    private fun last(context: Context): Track? {
        val p = context.getSharedPreferences("last", 0)
        val title = p.getString("title", null) ?: return null
        return Track(title, p.getString("artist", "").orEmpty(), BitmapFactory.decodeFile(File(context.filesDir, "cover.png").path), live = false)
    }

    fun openIntent(context: Context): Intent =
        (context.packageManager.getLaunchIntentForPackage(SPOTIFY) ?: Intent(context, SetupActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Was Spotify über sich verrät – hilft, falls Zufall oder Wiederholen nicht reagieren. */
    fun diagnosis(context: Context): String {
        val c = controller(context) ?: return "Spotify läuft gerade nicht."
        val s = c.playbackState
        return buildString {
            appendLine("Zustand ${s?.state}, Aktionen ${s?.actions}, Zufall ${c.shuffleMode}, Wiederholen ${c.repeatMode}")
            for (a in s?.customActions.orEmpty()) appendLine("• ${a.action} – ${a.name}")
        }.trim()
    }
}
