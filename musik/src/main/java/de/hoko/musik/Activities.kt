package de.hoko.musik

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast

/** Einrichtung: Freigabe erteilen, Widget hinzufügen. */
class SetupActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.setup)
        findViewById<Button>(R.id.app_info).setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.access).setOnClickListener {
            val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, Player.listener(this).flattenToString())
            runCatching { startActivity(detail) }.onFailure { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        val looks = findViewById<RadioGroup>(R.id.looks)
        for (look in Look.entries) looks.addView(RadioButton(this).apply {
            id = look.ordinal + 1
            text = look.label
            isChecked = look == Look.get(context)
        })
        looks.setOnCheckedChangeListener { _, id -> Look.set(this, Look.entries[id - 1]); MusicWidget.update(this) }
        findViewById<Button>(R.id.pin).setOnClickListener {
            val m = getSystemService(AppWidgetManager::class.java)
            if (!m.isRequestPinAppWidgetSupported || !m.requestPinAppWidget(ComponentName(this, MusicWidget::class.java), null, null))
                Toast.makeText(this, "Startbildschirm lange drücken → Widgets → Hoko Musik", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        val access = Player.hasAccess(this)
        findViewById<TextView>(R.id.status).text = if (access) "✓ Freigabe erteilt" else "Freigabe fehlt noch"
        findViewById<View>(R.id.steps).visibility = if (access) View.GONE else View.VISIBLE
        findViewById<View>(R.id.pin).isEnabled = access
        val info = findViewById<TextView>(R.id.diagnosis)
        info.text = if (access) Player.diagnosis(this) else ""
        // Zufall/Wiederholen meldet Spotify erst einen Moment nach dem Verbinden.
        if (access) info.postDelayed({ info.text = Player.diagnosis(this) }, 1000)
        MusicWidget.update(this)
    }
}

/** Unsichtbar: Play drücken, obwohl Spotify nicht läuft. Klappt das Aufwecken nicht, öffnet sich Spotify. */
class WakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val audio = getSystemService(AudioManager::class.java)
        // Läuft gerade etwas anderes (Video, Podcast), würde die Play-Taste dort landen.
        if (!audio.isMusicActive) for (a in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) audio.dispatchMediaKeyEvent(KeyEvent(a, KeyEvent.KEYCODE_MEDIA_PLAY))
        Handler(Looper.getMainLooper()).postDelayed({
            if (!isFinishing) {
                if (Player.controller(this) == null) startActivity(Player.openIntent(this))
                finish()
            }
        }, 1500)
    }
}
