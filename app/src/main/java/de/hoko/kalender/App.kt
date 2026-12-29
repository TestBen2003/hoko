package de.hoko.kalender

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import de.hoko.kalender.data.Store
import de.hoko.kalender.data.SyncWorker
import de.hoko.kalender.notify.Reminders
import de.hoko.kalender.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application(), Configuration.Provider {
    override val workManagerConfiguration get() = Configuration.Builder().build()

    /** Für Arbeit, die ein geschlossenes Fenster überleben soll (Speichern, Aktualisieren). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store by lazy { Store(this) }

    /** Laden und Planen beim Start; Tests warten darauf. */
    lateinit var startup: Job
        private set

    override fun onCreate() {
        super.onCreate()
        Reminders.createChannel(this)
        store.onChange = { old, new ->
            Reminders.tick(this, old, new)
            Widgets.update(this, new)
        }
        startup = scope.launch {
            store.load()
            SyncWorker.schedule(this@App, store.settings.syncHours, replace = false)
        }
    }
}

val Context.app get() = applicationContext as App
