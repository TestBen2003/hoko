package de.hoko.kalender.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.edit
import de.hoko.kalender.core.Event
import de.hoko.kalender.core.Holidays
import de.hoko.kalender.core.IcsParser
import de.hoko.kalender.core.IcsWriter
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.core.Recurrence
import de.hoko.kalender.core.occurrenceOrder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class CalType { LOCAL, SUBSCRIPTION, HOLIDAYS }

data class CalendarInfo(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: CalType,
    val color: Int,
    val visible: Boolean = true,
    // Abos
    val url: String = "",
    val etag: String = "",
    val lastModified: String = "",
    val lastSync: Long = 0,
    val error: String = "",
    /** Abos: Erinnerung für alle Termine (Minuten vorher), null = keine. */
    val remind: Int? = null,
    // Feiertage
    val region: Holidays.Region = Holidays.Region.DE,
    val special: Boolean = false,
) {
    val editable get() = type == CalType.LOCAL

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("type", type.name).put("color", color)
        .put("visible", visible).put("url", url).put("etag", etag).put("lastModified", lastModified)
        .put("lastSync", lastSync).put("error", error).putOpt("remind", remind)
        .put("region", region.name).put("special", special)

    companion object {
        fun fromJson(o: JSONObject) = CalendarInfo(
            o.getString("id"), o.getString("name"), CalType.valueOf(o.getString("type")), o.getInt("color"),
            o.optBoolean("visible", true), o.optString("url"), o.optString("etag"), o.optString("lastModified"),
            o.optLong("lastSync"), o.optString("error"), if (o.has("remind")) o.getInt("remind") else null,
            runCatching { Holidays.Region.valueOf(o.getString("region")) }.getOrDefault(Holidays.Region.DE),
            o.optBoolean("special"),
        )
    }
}

/** Unveränderlicher Stand aller Kalender. */
class Snapshot(val calendars: List<CalendarInfo>, val events: Map<String, List<Event>>) {
    private val byId = calendars.associateBy { it.id }
    private val cache = ConcurrentHashMap<Triple<LocalDate, LocalDate, ZoneId>, List<Occurrence>>()

    fun calendar(id: String) = byId[id]
    fun color(o: Occurrence) = byId[o.calendarId]?.color ?: 0xFF888888.toInt()
    val local get() = calendars.filter { it.editable }

    /** Sichtbare Vorkommen, die [from] (inkl.) bis [to] (exkl.) berühren, sortiert. */
    fun occurrences(from: LocalDate, to: LocalDate): List<Occurrence> {
        val zone = ZoneId.systemDefault()
        if (cache.size > 60) cache.clear()
        return cache.getOrPut(Triple(from, to, zone)) {
            calendars.filter { it.visible }.flatMap { c ->
                val events = if (c.type == CalType.HOLIDAYS) Holidays.events(from, to, c.region, c.special) else events[c.id].orEmpty()
                Recurrence.expand(c.id, events, from, to, zone)
            }.sortedWith(occurrenceOrder)
        }
    }

    /** Erinnerungen in Minuten vor Beginn. Bei Abos gilt die Einstellung des Kalenders, ganztägige (Müllabfuhr!) am Vorabend um 18 Uhr. */
    fun reminders(o: Occurrence): List<Int> {
        val c = byId[o.calendarId] ?: return emptyList()
        if (c.editable) return o.event.reminders
        return listOfNotNull(c.remind?.let { if (o.allDay) 360 else it })
    }

    fun on(day: LocalDate) = occurrences(day, day.plusDays(1))
}

class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var syncHours: Int
        get() = p.getInt("syncHours", 3)
        set(v) = p.edit { putInt("syncHours", v) }
    /** Vorbelegte Erinnerung für neue Termine mit Uhrzeit; null = keine. */
    var defaultReminder: Int?
        get() = p.getInt("defaultReminder", 30).takeIf { it != NONE }
        set(v) = p.edit { putInt("defaultReminder", v ?: NONE) }
    var defaultReminderAllDay: Int?
        get() = p.getInt("defaultReminderAllDay", NONE).takeIf { it != NONE }
        set(v) = p.edit { putInt("defaultReminderAllDay", v ?: NONE) }
    var lastCalendar: String?
        get() = p.getString("lastCalendar", null)
        set(v) = p.edit { putString("lastCalendar", v) }
    /** Deckkraft des Widget-Hintergrunds in Prozent. */
    var widgetOpacity: Int
        get() = p.getInt("widgetOpacity", 90)
        set(v) = p.edit { putInt("widgetOpacity", v) }

    private companion object { const val NONE = Int.MIN_VALUE }
}

/**
 * Jeder Kalender ist eine ICS-Datei im privaten App-Speicher, dazu eine JSON-Liste mit Namen,
 * Farben und Links. Alles wird einmal geladen und dann im Speicher gehalten.
 */
class Store(context: Context) {
    val settings = Settings(context)
    private val dir = File(context.filesDir, "calendars").apply { mkdirs() }
    private val index = AtomicFile(File(dir, "calendars.json"))
    private val mutex = Mutex()
    private val _state = MutableStateFlow<Snapshot?>(null)
    val state: StateFlow<Snapshot?> = _state

    var onChange: (old: Snapshot, new: Snapshot) -> Unit = { _, _ -> }

    suspend fun load(): Snapshot = _state.value ?: mutex.withLock { loadLocked() }

    private fun loadLocked(): Snapshot {
        _state.value?.let { return it }
        val snapshot = if (index.baseFile.exists()) {
            val list = JSONArray(String(index.readFully())).let { a -> (0 until a.length()).map { CalendarInfo.fromJson(a.getJSONObject(it)) } }
            Snapshot(list, list.filter { it.type != CalType.HOLIDAYS }.associate { it.id to readEvents(it) })
        } else {
            val list = listOf(
                CalendarInfo(name = "Meine Termine", type = CalType.LOCAL, color = Colors.palette[0]),
                CalendarInfo(name = "Feiertage", type = CalType.HOLIDAYS, color = Colors.palette[3], special = true),
            )
            writeIndex(list)
            Snapshot(list, emptyMap())
        }
        _state.value = snapshot
        return snapshot
    }

    private fun file(id: String) = AtomicFile(File(dir, "$id.ics"))

    private fun readEvents(c: CalendarInfo): List<Event> {
        val f = file(c.id)
        if (!f.baseFile.exists()) return emptyList()
        return try {
            IcsParser.parse(String(f.readFully())).events
        } catch (e: Exception) {
            Log.e("Store", "Kalender ${c.id} nicht lesbar", e)
            // Nicht beim nächsten Speichern überschreiben: beschädigte Datei beiseitelegen.
            f.baseFile.copyTo(File(dir, "${c.id}.defekt"), overwrite = true)
            emptyList()
        }
    }

    private fun AtomicFile.write(text: String) {
        val out = startWrite()
        try {
            out.write(text.toByteArray())
            finishWrite(out)
        } catch (e: Exception) {
            failWrite(out)
            throw e
        }
    }

    private fun writeIndex(list: List<CalendarInfo>) = index.write(JSONArray(list.map { it.toJson() }).toString())

    private suspend fun change(block: (Snapshot) -> Snapshot): Snapshot {
        val (old, new) = mutex.withLock {
            val old = loadLocked()
            val new = block(old)
            _state.value = new
            old to new
        }
        onChange(old, new)
        return new
    }

    /** Termine eigener Kalender ändern (auch mehrere Kalender in einem Schritt). */
    suspend fun editEvents(block: (Map<String, List<Event>>) -> Map<String, List<Event>>) = change { s ->
        val events = block(s.events)
        for ((id, list) in events) if (list != s.events[id]) {
            s.calendar(id)?.let { file(id).write(IcsWriter.write(it.name, list)) }
        }
        Snapshot(s.calendars, events)
    }

    suspend fun editEvents(calendarId: String, block: (List<Event>) -> List<Event>) =
        editEvents { it + (calendarId to block(it[calendarId].orEmpty())) }

    suspend fun saveCalendar(c: CalendarInfo) = change { s ->
        val list = if (s.calendar(c.id) != null) s.calendars.map { if (it.id == c.id) c else it } else s.calendars + c
        writeIndex(list)
        Snapshot(list, s.events)
    }

    suspend fun deleteCalendar(id: String) = change { s ->
        val list = s.calendars.filterNot { it.id == id }
        writeIndex(list)
        file(id).delete()
        Snapshot(list, s.events - id)
    }

    /** Ergebnis einer Aktualisierung übernehmen; [ics] ist null, wenn sich nichts geändert hat oder es einen Fehler gab. */
    suspend fun applySync(id: String, ics: String?, events: List<Event>?, update: (CalendarInfo) -> CalendarInfo) = change { s ->
        // Währenddessen gelöscht? Dann nichts wiederbeleben.
        if (s.calendar(id) == null) return@change s
        if (ics != null) file(id).write(ics)
        val list = s.calendars.map { if (it.id == id) update(it) else it }
        writeIndex(list)
        Snapshot(list, if (events != null) s.events + (id to events) else s.events)
    }
}

object Colors {
    val palette = listOf(
        0xFF3F7DE8, 0xFF1E9E8A, 0xFF4CA64C, 0xFFE0564A, 0xFFE8893A, 0xFFD9A514,
        0xFF9A62D8, 0xFFD6569C, 0xFF5B6BC9, 0xFF2E9CC7, 0xFF8D6E63, 0xFF6F7C87,
    ).map { it.toInt() }

    /** Nächste noch nicht benutzte Farbe. */
    fun next(used: List<Int>) = palette.firstOrNull { it !in used } ?: palette[used.size % palette.size]
}
