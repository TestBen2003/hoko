package de.hoko.kalender.ui

import android.appwidget.AppWidgetManager
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.hoko.kalender.App
import de.hoko.kalender.app
import de.hoko.kalender.core.Holidays
import de.hoko.kalender.core.IcsWriter
import de.hoko.kalender.data.CalType
import de.hoko.kalender.data.CalendarInfo
import de.hoko.kalender.data.Colors
import de.hoko.kalender.data.Snapshot
import de.hoko.kalender.data.Sync
import de.hoko.kalender.data.SyncWorker
import de.hoko.kalender.widget.AgendaWidget
import de.hoko.kalender.widget.CalendarWidget
import de.hoko.kalender.widget.Widgets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarsScreen(s: Snapshot, link: String?, onLinkTaken: () -> Unit, onClose: () -> Unit, onImport: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val settings = app.store.settings
    var subscribe by remember { mutableStateOf<String?>(null) }
    // Auch ein Link, der bei schon offenen Einstellungen geteilt wird, soll ankommen.
    LaunchedEffect(link) { if (link != null) { subscribe = link; onLinkTaken() } }
    var editing by remember { mutableStateOf<CalendarInfo?>(null) }
    var dialog by remember { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }
    val ui = rememberCoroutineScope()
    BackHandler(onBack = onClose)

    // Einstellungen liegen außerhalb von Compose; diese Kopien halten die Anzeige aktuell.
    var syncHours by remember { mutableIntStateOf(settings.syncHours) }
    var reminder by remember { mutableStateOf(settings.defaultReminder) }
    var reminderAllDay by remember { mutableStateOf(settings.defaultReminderAllDay) }
    var opacity by remember { mutableFloatStateOf(settings.widgetOpacity.toFloat()) }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Kalender & Einstellungen") }, navigationIcon = { IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") } })
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            SectionTitle("Meine Kalender")
            for (c in s.local) CalendarRow(c, app) { editing = c }
            Entry(Icons.Default.Add, "Neuer Kalender") { editing = CalendarInfo(name = "", type = CalType.LOCAL, color = Colors.next(s.calendars.map { it.color })) }
            Entry(Icons.Default.FileOpen, "ICS-Datei importieren", "Einmalig, ohne spätere Updates", onImport)

            SectionTitle("Abonnierte Kalender")
            val subs = s.calendars.filter { it.type == CalType.SUBSCRIPTION }
            for (c in subs) CalendarRow(c, app) { editing = c }
            Entry(Icons.Default.AddLink, "Kalender-Link abonnieren", "Aktualisiert sich von selbst") { subscribe = "" }
            if (subs.isNotEmpty()) {
                Entry(Icons.Default.Sync, if (syncing) "Wird aktualisiert …" else "Jetzt aktualisieren") {
                    if (!syncing) {
                        syncing = true
                        ui.launch { try { app.scope.async { Sync.syncAll(app.store) }.await() } finally { syncing = false } }
                    }
                }
                Entry(Icons.Default.Update, "Automatisch aktualisieren", hoursText(syncHours)) { dialog = "sync" }
            }

            SectionTitle("Feiertage")
            for (c in s.calendars.filter { it.type == CalType.HOLIDAYS }) CalendarRow(c, app) { editing = c }
            Entry(Icons.Default.Add, "Feiertage einer weiteren Region") {
                editing = CalendarInfo(name = "Feiertage", type = CalType.HOLIDAYS, color = Colors.next(s.calendars.map { it.color }))
            }

            SectionTitle("Neue Termine")
            Entry(Icons.Default.Notifications, "Erinnerung bei Terminen mit Uhrzeit", reminderText(reminder, false)) { dialog = "reminder" }
            Entry(Icons.Default.NotificationsNone, "Erinnerung bei ganztägigen Terminen", reminderText(reminderAllDay, true)) { dialog = "reminderAllDay" }

            SectionTitle("Widget")
            Entry(Icons.Default.Widgets, "Kalender-Widget hinzufügen", "Monat und nächste Termine") { pinWidget(context, CalendarWidget::class.java) }
            Entry(Icons.Default.ViewAgenda, "Listen-Widget hinzufügen", "Nur die nächsten Termine") { pinWidget(context, AgendaWidget::class.java) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Opacity, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.padding(start = 16.dp)) {
                    Text("Deckkraft des Hintergrunds: ${opacity.toInt()} %")
                    Slider(opacity, { opacity = it }, valueRange = 0f..100f, onValueChangeFinished = {
                        settings.widgetOpacity = opacity.toInt()
                        app.scope.launch { Widgets.update(app, app.store.load()) }
                    })
                }
            }
        }
    }

    when (dialog) {
        "sync" -> ChoiceDialog("Automatisch aktualisieren", listOf(1, 3, 6, 12, 24), syncHours, ::hoursText, { dialog = "" }) {
            syncHours = it; settings.syncHours = it; SyncWorker.schedule(app, it, replace = true)
        }
        "reminder" -> ChoiceDialog("Standard-Erinnerung", listOf(null) + timedReminders, reminder, { reminderText(it, false) }, { dialog = "" }) { reminder = it; settings.defaultReminder = it }
        "reminderAllDay" -> ChoiceDialog("Standard-Erinnerung", listOf(null) + allDayReminders, reminderAllDay, { reminderText(it, true) }, { dialog = "" }) { reminderAllDay = it; settings.defaultReminderAllDay = it }
    }
    subscribe?.let { key(it) { SubscribeDialog(it, Colors.next(s.calendars.map { c -> c.color })) { subscribe = null } } }
    editing?.let { CalendarDialog(it, s) { editing = null } }
}

private fun hoursText(h: Int) = if (h == 1) "Jede Stunde" else if (h == 24) "Einmal am Tag" else "Alle $h Stunden"

private fun pinWidget(context: Context, widget: Class<*>) {
    val manager = context.getSystemService(AppWidgetManager::class.java)
    if (!manager.isRequestPinAppWidgetSupported || !manager.requestPinAppWidget(ComponentName(context, widget), null, null))
        Toast.makeText(context, "Bitte über den Startbildschirm hinzufügen: lange drücken → Widgets → Hoko Kalender", Toast.LENGTH_LONG).show()
}

@Composable
private fun Entry(icon: ImageVector, title: String, sub: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.padding(start = 16.dp)) {
            Text(title)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CalendarRow(c: CalendarInfo, app: App, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.padding(3.dp).size(18.dp).background(Color(c.color), CircleShape))
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(c.name)
            val sub = when {
                c.type == CalType.HOLIDAYS -> c.region.label + if (c.special) " + besondere Tage" else ""
                c.type == CalType.SUBSCRIPTION && c.error.isNotEmpty() -> c.error
                c.type == CalType.SUBSCRIPTION -> "Aktualisiert " + DateUtils.getRelativeTimeSpanString(c.lastSync, System.currentTimeMillis(), 60_000)
                else -> null
            }
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = if (c.error.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(c.visible, { on -> app.scope.launch { app.store.saveCalendar(c.copy(visible = on)) } })
    }
}

@Composable
private fun SubscribeDialog(initial: String, color: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    var link by remember { mutableStateOf(initial) }
    var name by remember { mutableStateOf("") }
    var pickedColor by remember { mutableIntStateOf(color) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val ui = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Kalender abonnieren") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    link, { link = it; error = null }, label = { Text("Kalender-Link") }, placeholder = { Text("https://… oder webcal://…") },
                    maxLines = 3, isError = error != null, supportingText = error?.let { { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    trailingIcon = {
                        IconButton({
                            val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                            clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.let { link = it.toString().trim(); error = null }
                        }) { Icon(Icons.Default.ContentPaste, "Einfügen") }
                    },
                )
                OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") }, singleLine = true)
                ColorPicker(pickedColor) { pickedColor = it }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton({
                busy = true
                ui.launch {
                    try {
                        app.scope.async { Sync.subscribe(app.store, link, name, pickedColor) }.await()
                        onDismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = Sync.message(e)
                    } finally {
                        busy = false
                    }
                }
            }, enabled = !busy && link.isNotBlank()) { Text("Abonnieren") }
        },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text("Abbrechen") } },
    )
}

/** Anlegen und Bearbeiten aller Kalenderarten. */
@Composable
private fun CalendarDialog(initial: CalendarInfo, s: Snapshot, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    var c by remember { mutableStateOf(initial) }
    var dialog by remember { mutableStateOf("") }
    val exists = s.calendar(initial.id) != null
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        if (uri != null) app.scope.launch {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(IcsWriter.write(c.name, s.events[c.id].orEmpty()).toByteArray()) }
            }.isSuccess
            app.mainExecutor.execute { Toast.makeText(app, if (ok) "Gesichert" else "Speichern fehlgeschlagen", Toast.LENGTH_SHORT).show() }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (exists) "Kalender bearbeiten" else "Neuer Kalender") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(c.name, { c = c.copy(name = it) }, label = { Text("Name") }, singleLine = true)
                if (c.type == CalType.SUBSCRIPTION) {
                    OutlinedTextField(c.url, { c = c.copy(url = it) }, label = { Text("Link") }, maxLines = 3, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    OutlinedButton({ dialog = "remind" }) { Text(if (c.remind == null) "Keine Erinnerungen" else "Erinnern: " + reminderText(c.remind, false)) }
                    if (c.remind != null) Text("Ganztägige Termine: am Vortag um 18:00", style = MaterialTheme.typography.bodySmall)
                }
                if (c.type == CalType.HOLIDAYS) {
                    OutlinedButton({ dialog = "region" }) { Text(c.region.label) }
                    Row(Modifier.clickable { c = c.copy(special = !c.special) }, verticalAlignment = Alignment.CenterVertically) {
                        Text("Auch besondere Tage (Muttertag, Advent, Zeitumstellung …)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(c.special, { c = c.copy(special = it) })
                    }
                }
                ColorPicker(c.color) { c = c.copy(color = it) }
                if (exists && c.type == CalType.LOCAL) TextButton({ export.launch("${c.name}.ics") }) { Text("Als ICS-Datei sichern") }
                // Ein eigener Kalender muss bleiben, sonst wüsste die Schnelleingabe nicht wohin.
                if (exists && (c.type != CalType.LOCAL || s.local.size > 1)) TextButton({ dialog = "delete" }) { Text(if (c.type == CalType.SUBSCRIPTION) "Abo beenden" else "Kalender löschen", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({
                val url = if (c.type == CalType.SUBSCRIPTION) Sync.normalize(c.url) else ""
                val moved = url != initial.url
                // Sichtbarkeit u. Ä. kann sich im Hintergrund geändert haben – nur die Felder dieses Formulars übernehmen.
                val current = s.calendar(c.id) ?: c
                val new = current.copy(
                    name = c.name.trim(), color = c.color, region = c.region, special = c.special, remind = c.remind, url = url,
                    etag = if (moved) "" else current.etag, lastModified = if (moved) "" else current.lastModified,
                )
                app.scope.launch {
                    app.store.saveCalendar(new)
                    if (moved && new.type == CalType.SUBSCRIPTION) Sync.syncOne(app.store, new)
                }
                onDismiss()
            }, enabled = c.name.isNotBlank()) { Text("Speichern") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Abbrechen") } },
    )
    when (dialog) {
        "region" -> ChoiceDialog("Region", Holidays.Region.entries, c.region, { it.label }, { dialog = "" }) { c = c.copy(region = it) }
        "remind" -> ChoiceDialog("Erinnern", listOf(null) + timedReminders, c.remind, { reminderText(it, false) }, { dialog = "" }) { c = c.copy(remind = it) }
        "delete" -> AlertDialog(
            { dialog = "" }, title = { Text("„${initial.name}“ entfernen?") },
            text = { if (c.type == CalType.LOCAL) Text("Alle ${s.events[c.id].orEmpty().size} Termine darin werden gelöscht.") },
            confirmButton = { TextButton({ app.scope.launch { app.store.deleteCalendar(c.id) }; onDismiss() }) { Text("Entfernen", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ dialog = "" }) { Text("Abbrechen") } },
        )
    }
}
