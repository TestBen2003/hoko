package de.hoko.kalender.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.hoko.kalender.app
import de.hoko.kalender.core.Event
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.core.QuickEntry
import de.hoko.kalender.core.QuickParser
import de.hoko.kalender.data.CalendarInfo
import de.hoko.kalender.data.Settings
import de.hoko.kalender.data.Snapshot
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

/** Liegt als Fenster über dem Startbildschirm: Text tippen, fertig. */
class QuickAddActivity : ComponentActivity() {
    private var request by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        request = intent
        setContent {
            HokoTheme {
                val snapshot by app.store.state.collectAsStateWithLifecycle()
                Box(
                    Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Schließen") { finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    val s = snapshot
                    val i = request
                    if (s != null && i != null) key(i) {
                        QuickAddSheet(
                            s, app.store.settings,
                            day = Nav.readDay(i),
                            time = i.getStringExtra("time")?.let(LocalTime::parse),
                            showDay = i.getBooleanExtra("list", false),
                            keyboard = i.getBooleanExtra("keyboard", false),
                            onOpen = { startActivity(Nav.openEvent(this@QuickAddActivity, it)); finish() },
                            onMore = { c, e -> startActivity(Nav.editDraft(this@QuickAddActivity, c.id, e)); finish() },
                            onSave = ::save,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        request = intent
    }

    private fun save(c: CalendarInfo, e: Event) {
        val app = app
        app.store.settings.lastCalendar = c.id
        app.scope.launch {
            app.store.editEvents(c.id) { it + e }
            app.mainExecutor.execute {
                val time = if (e.allDay) "" else ", ${timeText(e.start.toLocalTime())}"
                Toast.makeText(app, "Eingetragen: ${dayTitle(e.start.toLocalDate())}$time", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }
}

fun QuickEntry.toEvent(settings: Settings): Event {
    val reminder = if (allDay) settings.defaultReminderAllDay else settings.defaultReminder
    return Event(
        uid = UUID.randomUUID().toString(),
        title = title.ifBlank { "Termin" },
        start = date.atTime(startTime ?: LocalTime.MIDNIGHT),
        end = if (allDay) endDate.plusDays(1).atStartOfDay() else endDate.atTime(endTime!!),
        allDay = allDay,
        zone = if (allDay) null else ZoneId.systemDefault(),
        location = location,
        rrule = rrule,
        reminders = listOfNotNull(reminder),
    )
}

@Composable
fun QuickAddSheet(
    s: Snapshot, settings: Settings, day: LocalDate?, time: LocalTime?, showDay: Boolean, keyboard: Boolean,
    onOpen: (Occurrence) -> Unit, onMore: (CalendarInfo, Event) -> Unit, onSave: (CalendarInfo, Event) -> Unit,
) {
    val locals = s.local
    var text by remember { mutableStateOf("") }
    var pickedDate by remember { mutableStateOf<LocalDate?>(null) }
    var pickedTime by remember { mutableStateOf(time) }
    var forceAllDay by remember { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(locals.firstOrNull { it.id == settings.lastCalendar } ?: locals.first()) }
    var dialog by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    // Erst der Text, dann gewinnt, was von Hand angetippt wurde.
    val entry = remember(text, pickedDate, pickedTime, forceAllDay) {
        var e = QuickParser(LocalDateTime.now()).parse(text, day)
        pickedDate?.let { d ->
            val length = e.date.until(e.endDate, java.time.temporal.ChronoUnit.DAYS)
            e = e.copy(date = d, endDate = d.plusDays(length))
        }
        if (forceAllDay) e = e.copy(startTime = null, endTime = null)
        else pickedTime?.takeIf { e.startTime == null || it != time }?.let { t ->
            val end = e.date.atTime(t).plusHours(1)
            e = e.copy(startTime = t, endTime = end.toLocalTime(), endDate = end.toLocalDate())
        }
        e
    }
    val submit = { if (text.isNotBlank()) onSave(calendar, entry.toEvent(settings)) }

    Surface(
        Modifier.fillMaxWidth().widthIn(max = 640.dp).statusBarsPadding().imePadding()
            .clickable(remember { MutableInteractionSource() }, null) {}, // Tippen auf das Blatt schließt nicht
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.navigationBarsPadding().padding(top = 16.dp, bottom = 12.dp)) {
            if (showDay && day != null) {
                Text(dateLong(day), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleLarge)
                val events = s.on(day)
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    if (events.isEmpty()) Text("Noch nichts eingetragen", Modifier.padding(16.dp, 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    for (o in events) EventRow(o, s, day) { onOpen(o) }
                }
            }
            OutlinedTextField(
                text, { text = it.replace("\n", " ") },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
                placeholder = { Text(if (day != null) "Zahnarzt 14:30" else "Zahnarzt morgen 14:30") },
                shape = RoundedCornerShape(16.dp),
                trailingIcon = {
                    FilledIconButton(submit, Modifier.padding(end = 6.dp), enabled = text.isNotBlank()) { Icon(Icons.Default.Check, "Speichern") }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            Text(
                preview(entry, text), Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip({ dialog = "date" }, { Text(dayTitle(entry.date).substringBefore(" · ")) }, leadingIcon = { Icon(Icons.Default.Event, null, Modifier.size(18.dp)) })
                AssistChip({ dialog = "time" }, { Text(entry.startTime?.let(::timeText) ?: "Uhrzeit") }, leadingIcon = { Icon(Icons.Default.Schedule, null, Modifier.size(18.dp)) })
                if (locals.size > 1) AssistChip({ dialog = "calendar" }, { Text(calendar.name) }, leadingIcon = { Box(Modifier.size(12.dp).background(Color(calendar.color), CircleShape)) })
                AssistChip({ onMore(calendar, entry.toEvent(settings).let { if (text.isBlank()) it.copy(title = "") else it }) }, { Text("Mehr") }, leadingIcon = { Icon(Icons.Default.Tune, null, Modifier.size(18.dp)) })
            }
        }
    }
    if (keyboard) LaunchedEffect(Unit) { focus.requestFocus() }

    when (dialog) {
        "date" -> DateDialog(entry.date, { dialog = "" }) { pickedDate = it }
        "time" -> TimeDialog(entry.startTime ?: LocalTime.of(12, 0), { dialog = "" }, onClear = { forceAllDay = true }) { pickedTime = it; forceAllDay = false }
        "calendar" -> ChoiceDialog("Kalender", locals, calendar, { it.name }, { dialog = "" }, color = { it.color }) { calendar = it }
    }
}

private fun preview(e: QuickEntry, text: String): String {
    if (text.isBlank()) return "Einfach drauflostippen: was, wann, @wo"
    val time = when {
        e.allDay && e.endDate != e.date -> "${dateShort(e.date)} – ${dateShort(e.endDate)}"
        e.allDay -> "${dayTitle(e.date)}, ganztägig"
        else -> "${dayTitle(e.date)}, ${timeText(e.startTime!!)} – ${timeText(e.endTime!!)}"
    }
    return listOfNotNull(time, e.rrule?.let(::ruleText), e.location.ifBlank { null }?.let { "@ $it" }).joinToString("  ·  ")
}
