package de.hoko.kalender.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.hoko.kalender.core.Event
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.core.Recurrence
import de.hoko.kalender.core.Scope
import de.hoko.kalender.data.CalendarInfo
import de.hoko.kalender.data.Settings
import de.hoko.kalender.data.Snapshot
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** [original] ist null bei einem neuen Termin. [event] steht in Handy-Zeit. */
class Draft(val calendarId: String, val event: Event, val original: Occurrence? = null)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(s: Snapshot, settings: Settings, draft: Draft, onClose: () -> Unit, onSave: (CalendarInfo, Event, Scope) -> Unit) {
    val locals = s.local
    var e by remember { mutableStateOf(draft.event) }
    var calendar by remember { mutableStateOf(locals.firstOrNull { it.id == draft.calendarId } ?: locals.first()) }
    var dialog by remember { mutableStateOf("") }
    val changed = e != draft.event || calendar.id != draft.calendarId
    val lastDay = if (e.allDay) e.end.toLocalDate().minusDays(1) else e.end.toLocalDate()

    /** Neuer Beginn: das Ende wandert mit. */
    fun moveStart(d: LocalDate, t: LocalTime) {
        val start = d.atTime(if (e.allDay) LocalTime.MIDNIGHT else t)
        e = e.copy(start = start, end = start.plus(Duration.between(e.start, e.end)))
    }
    fun setAllDay(on: Boolean) {
        val days = e.start.toLocalDate().until(lastDay)
        e = if (on) e.copy(
            allDay = true, zone = null, start = e.start.toLocalDate().atStartOfDay(), end = lastDay.plusDays(1).atStartOfDay(),
            reminders = listOfNotNull(settings.defaultReminderAllDay),
        ) else {
            val hour = LocalTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0)
            val start = e.start.toLocalDate().atTime(hour)
            e.copy(allDay = false, zone = ZoneId.systemDefault(), start = start, end = start.plus(days).plusHours(1), reminders = listOfNotNull(settings.defaultReminder))
        }
    }
    fun save() {
        val final = e.copy(title = e.title.trim().ifEmpty { "Termin" }, location = e.location.trim(), notes = e.notes.trim(), url = e.url.trim())
        if (draft.original?.event?.isRecurring == true) dialog = "scope" else onSave(calendar, final, Scope.ALL)
    }
    val close = { if (changed && draft.original != null || e.title.isNotBlank() && changed) dialog = "discard" else onClose() }
    BackHandler(onBack = close)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (draft.original == null) "Neuer Termin" else "Termin bearbeiten") },
                navigationIcon = { IconButton(close) { Icon(Icons.Default.Close, "Abbrechen") } },
                actions = { Button(::save, Modifier.padding(end = 12.dp)) { Text("Speichern") } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            OutlinedTextField(
                e.title, { e = e.copy(title = it) }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), label = { Text("Titel") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            Line(Icons.Default.Schedule, "Ganztägig", onClick = { setAllDay(!e.allDay) }) { Switch(e.allDay, ::setAllDay) }
            TimeLine("Beginn", e.start.toLocalDate(), e.start.toLocalTime().takeIf { !e.allDay }, { dialog = "startDate" }, { dialog = "startTime" })
            TimeLine("Ende", lastDay, e.end.toLocalTime().takeIf { !e.allDay }, { dialog = "endDate" }, { dialog = "endTime" })
            if (draft.original?.event?.recurrenceId == null) Line(Icons.Default.Repeat, ruleText(e.rrule), onClick = { dialog = "repeat" })
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Row(Modifier.padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Notifications, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (m in e.reminders) InputChip(
                        false, { e = e.copy(reminders = e.reminders - m) }, { Text(reminderText(m, e.allDay)) },
                        trailingIcon = { Icon(Icons.Default.Close, "Entfernen", Modifier.size(16.dp)) },
                    )
                    AssistChip({ dialog = "reminder" }, { Text(if (e.reminders.isEmpty()) "Erinnerung hinzufügen" else "Weitere") }, leadingIcon = { Icon(Icons.Default.Add, null, Modifier.size(16.dp)) })
                }
            }
            Line(null, calendar.name, onClick = { dialog = "calendar" }, color = Color(calendar.color))
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Field(Icons.Default.Place, "Ort", e.location) { e = e.copy(location = it) }
            Field(Icons.AutoMirrored.Filled.Notes, "Notizen", e.notes, lines = 3) { e = e.copy(notes = it) }
            Field(Icons.Default.Link, "Link", e.url, type = KeyboardType.Uri) { e = e.copy(url = it) }
        }
    }

    when (dialog) {
        "startDate" -> DateDialog(e.start.toLocalDate(), { dialog = "" }) { moveStart(it, e.start.toLocalTime()) }
        "startTime" -> TimeDialog(e.start.toLocalTime(), { dialog = "" }) { moveStart(e.start.toLocalDate(), it) }
        "endDate" -> DateDialog(lastDay, { dialog = "" }) { d ->
            val end = if (e.allDay) d.plusDays(1).atStartOfDay() else d.atTime(e.end.toLocalTime())
            // Ende vor Beginn: den Beginn mitnehmen statt einen kaputten Termin zu speichern
            e = if (end > e.start || (!e.allDay && end == e.start)) e.copy(end = end) else e.copy(start = end.minus(Duration.between(e.start, e.end)), end = end)
        }
        "endTime" -> TimeDialog(e.end.toLocalTime(), { dialog = "" }) { t ->
            val end = e.end.toLocalDate().atTime(t)
            e = e.copy(end = if (end >= e.start) end else e.start.toLocalDate().plusDays(1).atTime(t))
        }
        "calendar" -> ChoiceDialog("Kalender", locals, calendar, { it.name }, { dialog = "" }, color = { it.color }) { calendar = it }
        "reminder" -> ChoiceDialog("Erinnern", (if (e.allDay) allDayReminders else timedReminders) - e.reminders.toSet(), null, { reminderText(it, e.allDay) }, { dialog = "" }) {
            e = e.copy(reminders = (e.reminders + it).sorted())
        }
        "repeat" -> RepeatDialog(e, { dialog = "" }) { e = e.copy(rrule = it) }
        "scope" -> ScopeDialog("Was soll geändert werden?", { dialog = "" }) {
            onSave(calendar, e.copy(title = e.title.trim().ifEmpty { "Termin" }, location = e.location.trim(), notes = e.notes.trim(), url = e.url.trim()), it)
        }
        "discard" -> AlertDialog(
            { dialog = "" }, title = { Text("Änderungen verwerfen?") },
            confirmButton = { TextButton(onClose) { Text("Verwerfen") } }, dismissButton = { TextButton({ dialog = "" }) { Text("Weiter bearbeiten") } },
        )
    }
}

@Composable
fun ScopeDialog(title: String, onDismiss: () -> Unit, scopes: List<Scope> = Scope.entries, onPick: (Scope) -> Unit) = ChoiceDialog(
    title, scopes, null,
    { when (it) { Scope.THIS -> "Nur diesen Termin"; Scope.FOLLOWING -> "Diesen und alle folgenden"; Scope.ALL -> "Alle Termine der Serie" } },
    onDismiss, onPick = onPick,
)

@Composable
private fun Line(icon: ImageVector?, text: String, onClick: () -> Unit, color: Color? = null, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (color != null) Box(Modifier.padding(4.dp).size(16.dp).background(color, CircleShape))
        Text(text, Modifier.weight(1f).padding(horizontal = 16.dp))
        trailing()
    }
}

@Composable
private fun TimeLine(label: String, date: LocalDate, time: LocalTime?, onDate: () -> Unit, onTime: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 56.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(56.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onDate) { Text(dateShort(date), style = MaterialTheme.typography.bodyLarge) }
        Spacer(Modifier.weight(1f))
        if (time != null) TextButton(onTime) { Text(timeText(time), style = MaterialTheme.typography.bodyLarge) }
    }
}

@Composable
private fun Field(icon: ImageVector, label: String, value: String, type: KeyboardType = KeyboardType.Text, lines: Int = 1, onChange: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value, onChange, Modifier.weight(1f).padding(start = 16.dp), label = { Text(label) }, singleLine = lines == 1, minLines = 1, maxLines = 8,
            keyboardOptions = KeyboardOptions(capitalization = if (type == KeyboardType.Uri) KeyboardCapitalization.None else KeyboardCapitalization.Sentences, keyboardType = type),
        )
    }
}

private enum class Freq(val rule: String, val one: String, val many: String) {
    DAILY("DAILY", "Tag", "Tage"), WEEKLY("WEEKLY", "Woche", "Wochen"), MONTHLY("MONTHLY", "Monat", "Monate"), YEARLY("YEARLY", "Jahr", "Jahre")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepeatDialog(e: Event, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val rule = remember { ruleMap(e.rrule.orEmpty()) }
    var freq by remember { mutableStateOf(Freq.entries.firstOrNull { it.rule == rule["FREQ"]?.uppercase() } ?: Freq.WEEKLY) }
    var interval by remember { mutableIntStateOf(rule["INTERVAL"]?.toIntOrNull() ?: 1) }
    var days by remember {
        mutableStateOf(rule["BYDAY"]?.takeIf { rule["FREQ"] == "WEEKLY" }?.split(',')?.mapNotNull { d -> DayOfWeek.entries.firstOrNull { it.name.startsWith(d) } }?.toSet() ?: setOf(e.start.dayOfWeek))
    }
    var until by remember { mutableStateOf(rule["UNTIL"]?.take(8)?.let { runCatching { LocalDate.parse(it, java.time.format.DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() }) }
    var count by remember { mutableStateOf(rule["COUNT"]?.toIntOrNull()) }
    var pickUntil by remember { mutableStateOf(false) }

    fun build(): String = buildString {
        append("FREQ=${freq.rule}")
        if (interval > 1) append(";INTERVAL=$interval")
        if (freq == Freq.WEEKLY && days.isNotEmpty()) append(";BYDAY=" + days.sorted().joinToString(",") { it.name.take(2) })
        // Aus fremden Kalendern übernommene Regeln wie "jeder 2. Dienstag" beibehalten
        if (freq == Freq.MONTHLY && rule["FREQ"] == "MONTHLY") for (k in listOf("BYDAY", "BYMONTHDAY", "BYSETPOS")) rule[k]?.let { append(";$k=$it") }
        count?.let { append(";COUNT=$it") } ?: until?.let { append(";UNTIL=" + Recurrence.until(it.atTime(if (e.allDay) LocalTime.MIDNIGHT else LocalTime.of(23, 59, 59)), e.allDay, if (e.allDay) null else e.zone ?: ZoneId.systemDefault())) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Wiederholen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (f in Freq.entries) FilterChip(freq == f, { freq = f }, { Text(when (f) { Freq.DAILY -> "Täglich"; Freq.WEEKLY -> "Wöchentlich"; Freq.MONTHLY -> "Monatlich"; Freq.YEARLY -> "Jährlich" }) })
                }
                Stepper(if (interval == 1) "Jede${if (freq == Freq.WEEKLY) "" else if (freq == Freq.YEARLY) "s" else "n"} ${freq.one}" else "Alle $interval ${freq.many}", interval, 1..99) { interval = it }
                if (freq == Freq.WEEKLY) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (d in DayOfWeek.entries) FilterChip(d in days, { days = if (d in days) days - d else days + d }, { Text(listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")[d.ordinal]) })
                }
                HorizontalDivider()
                Text("Endet", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(until == null && count == null, { until = null; count = null }, { Text("Nie") })
                    FilterChip(until != null && count == null, { pickUntil = true }, { Text(until?.takeIf { count == null }?.let { "Am ${dateShort(it)}" } ?: "Am Datum") })
                    FilterChip(count != null, { count = count ?: 10; until = null }, { Text("Nach Anzahl") })
                }
                count?.let { c -> Stepper("Nach $c Terminen", c, 1..999) { count = it } }
            }
        },
        confirmButton = { TextButton({ onPick(build()); onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton({ onPick(null); onDismiss() }) { Text("Nicht wiederholen") } },
    )
    if (pickUntil) DateDialog(until ?: e.start.toLocalDate().plusMonths(3), { pickUntil = false }) { until = maxOf(it, e.start.toLocalDate()); count = null }
}

@Composable
private fun Stepper(text: String, value: Int, range: IntRange, onChange: (Int) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f))
    IconButton({ onChange(value - 1) }, enabled = value > range.first) { Icon(Icons.Default.Remove, "Weniger") }
    IconButton({ onChange(value + 1) }, enabled = value < range.last) { Icon(Icons.Default.Add, "Mehr") }
}
