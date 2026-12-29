package de.hoko.musik

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews

class MusicWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (Player.hasAccess(context)) NotificationListenerService.requestRebind(Player.listener(context))
        update(context)
    }
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = update(context)

    companion object {
        /** Unsichtbare Felder über dem Balken: Antippen springt an diese Stelle. */
        private val seekFields = intArrayOf(
            R.id.seek0, R.id.seek1, R.id.seek2, R.id.seek3, R.id.seek4, R.id.seek5, R.id.seek6, R.id.seek7,
            R.id.seek8, R.id.seek9, R.id.seek10, R.id.seek11, R.id.seek12, R.id.seek13, R.id.seek14, R.id.seek15,
        )

        private fun forEachWidget(context: Context, block: (AppWidgetManager, Int, Int) -> Unit) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            for (id in manager.getAppWidgetIds(ComponentName(context, MusicWidget::class.java)))
                block(manager, id, manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
        }

        fun layout(heightDp: Int) = if (heightDp >= 145) R.layout.widget_large else R.layout.widget_compact

        fun update(context: Context) {
            val access = Player.hasAccess(context)
            val track = if (access) Player.current(context) else null
            forEachWidget(context) { manager, id, height -> manager.updateAppWidget(id, build(context, height, track, access)) }
        }

        fun updateProgress(context: Context) {
            val c = Player.controller(context) ?: return update(context)
            val duration = c.metadata?.getLong(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DURATION) ?: 0
            forEachWidget(context) { manager, id, height ->
                manager.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, layout(height)).apply { progress(Player.position(c.playbackState, duration), duration) })
            }
        }

        private fun RemoteViews.progress(position: Long, duration: Long) {
            // 40 = Breite des Punkts, sonst wäre er am Liedanfang abgeschnitten
            setProgressBar(R.id.progress, 1000, if (duration > 0) 40 + (position * 960 / duration).toInt() else 0, false)
            setTextViewText(R.id.elapsed, timeText(position))
            setTextViewText(R.id.remaining, if (duration > 0) "-" + timeText(duration - position) else "")
        }

        private fun RemoteViews.toggle(id: Int, on: Boolean, look: Colors) {
            setInt(id, "setColorFilter", if (on) look.accent else 0xFFFFFFFF.toInt())
            setInt(id, "setImageAlpha", if (on) 255 else 165)
        }

        fun build(context: Context, heightDp: Int, t: Track?, access: Boolean): RemoteViews {
            val v = RemoteViews(context.packageName, layout(heightDp))
            val look = Look.get(context).colors(t?.art)
            v.setColorStateList(R.id.root, "setBackgroundTintList", ColorStateList.valueOf(look.background))
            for (id in listOf(R.id.artist, R.id.elapsed, R.id.remaining)) v.setTextColor(id, look.soft)
            v.setTextColor(R.id.device, look.accent)
            for (id in listOf(R.id.bluetooth, R.id.shuffle_dot, R.id.repeat_dot)) v.setInt(id, "setColorFilter", look.accent)
            val open = activity(context, 1, Player.openIntent(context))
            if (!access || t == null) {
                v.setTextViewText(R.id.title, if (access) "Spotify" else "Hier tippen zum Einrichten")
                v.setTextViewText(R.id.artist, if (access) "Tippe auf Play" else "Freigabe fehlt noch")
                v.setImageViewResource(R.id.art, R.drawable.art_empty)
            } else {
                v.setTextViewText(R.id.title, t.title)
                v.setTextViewText(R.id.artist, t.artist)
                if (t.art != null) v.setImageViewBitmap(R.id.art, t.art) else v.setImageViewResource(R.id.art, R.drawable.art_empty)
            }
            v.setOnClickPendingIntent(R.id.root, if (access) open else activity(context, 2, Intent(context, SetupActivity::class.java)))

            v.setTextViewText(R.id.device, (t?.device ?: "Spotify").uppercase())
            v.setViewVisibility(R.id.bluetooth, if (t?.device != null && t.device != "Spotify Connect") View.VISIBLE else View.GONE)
            // Sehr flache Zeile: lieber den Künstler zeigen als das Gerät. (0 = Höhe noch unbekannt)
            v.setViewVisibility(R.id.device_line, if (heightDp in 1..104) View.GONE else View.VISIBLE)
            if (heightDp in 1..104) {
                v.setViewLayoutWidth(R.id.art, 34f, TypedValue.COMPLEX_UNIT_DIP)
                v.setViewLayoutHeight(R.id.art, 34f, TypedValue.COMPLEX_UNIT_DIP)
            }
            v.progress(t?.position ?: 0, t?.duration ?: 0)

            val live = access && t?.live == true
            v.setImageViewResource(R.id.play, if (t?.playing == true) R.drawable.ic_pause else R.drawable.ic_play)
            v.setContentDescription(R.id.play, if (t?.playing == true) "Pause" else "Abspielen")
            v.toggle(R.id.shuffle, t?.shuffle == true, look)
            v.setViewVisibility(R.id.shuffle_dot, if (t?.shuffle == true) View.VISIBLE else View.INVISIBLE)
            val repeating = t?.repeat == Repeat.ALL || t?.repeat == Repeat.ONE
            v.setImageViewResource(R.id.repeat, if (t?.repeat == Repeat.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
            v.toggle(R.id.repeat, repeating, look)
            v.setViewVisibility(R.id.repeat_dot, if (repeating) View.VISIBLE else View.INVISIBLE)
            if (live) {
                for ((view, action) in listOf(R.id.play to "play", R.id.prev to "prev", R.id.next to "next", R.id.shuffle to "shuffle", R.id.repeat to "repeat"))
                    v.setOnClickPendingIntent(view, command(context, action))
                seekFields.forEachIndexed { i, view -> v.setOnClickPendingIntent(view, command(context, "seek$i")) }
            } else if (access) {
                // Spotify läuft nicht: aufwecken, notfalls öffnen
                v.setOnClickPendingIntent(R.id.play, activity(context, 3, Intent(context, WakeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)))
            }
            return v
        }

        /** Mitte des angetippten Feldes in Millisekunden; ganz links heißt von vorn. */
        fun seekTarget(field: Int, duration: Long) = if (field == 0) 0 else duration * (2 * field + 1) / (2 * seekFields.size)

        private fun activity(context: Context, code: Int, intent: Intent) =
            PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        private fun command(context: Context, action: String) = PendingIntent.getBroadcast(
            context, 0, Intent(context, CommandReceiver::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class CommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = Player.controller(context) ?: return MusicWidget.update(context)
        val t = c.transportControls
        val action = intent.action.orEmpty()
        when {
            action == "play" -> if (Player.current(context)?.playing == true) t.pause() else t.play()
            action == "prev" -> t.skipToPrevious()
            action == "next" -> t.skipToNext()
            action == "shuffle" -> Player.toggleShuffle(context)
            action == "repeat" -> Player.toggleRepeat(context)
            action.startsWith("seek") -> {
                val duration = c.metadata?.getLong(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_DURATION) ?: 0
                if (duration > 0) t.seekTo(MusicWidget.seekTarget(action.removePrefix("seek").toInt(), duration))
            }
        }
    }
}
