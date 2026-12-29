package de.hoko.kalender.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.hoko.kalender.App
import de.hoko.kalender.app
import de.hoko.kalender.core.Event
import de.hoko.kalender.core.IcsFile
import de.hoko.kalender.core.IcsParser
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.core.QuickParser
import de.hoko.kalender.core.Scope
import de.hoko.kalender.core.SeriesEditor
import de.hoko.kalender.data.CalType
import de.hoko.kalender.data.CalendarInfo
import de.hoko.kalender.data.Colors
import de.hoko.kalender.data.Snapshot
import de.hoko.kalender.data.Sync
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var incoming by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            incoming = intent
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            HokoTheme {
                val s by app.store.state.collectAsStateWithLifecycle()
                Surface(Modifier.fillMaxSize()) { s?.let { MainScreen(app, it, incoming) { incoming = null } } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        incoming = intent
    }

    override fun onStart() {
        super.onStart()
        app.scope.launch { Sync.syncAll(app.store, maxAgeMinutes = 15) }
    }
}

enum class Tab(val label: String, val icon: ImageVector) {
    MONTH("Monat", Icons.Default.CalendarMonth), WEEK("Woche", Icons.Default.CalendarViewWeek),
    DAY("Tag", Icons.Default.CalendarViewDay), LIST("Liste", Icons.AutoMirrored.Filled.List)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(app: App, s: Snapshot, incoming: Intent?, startTab: Tab = Tab.MONTH, onHandled: () -> Unit) {
    val store = app.store
    var tab by remember { mutableStateOf(startTab) }
    var selected by remember { mutableStateOf(LocalDate.now()) }
    var detail by remember { mutableStateOf<Occurrence?>(null) }
    var draft by remember { mutableStateOf<Draft?>(null) }
    var calendars by remember { mutableStateOf(false) }
    var link by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf<String?>(null) }
    var import by remember { mutableStateOf<IcsFile?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val ui = rememberCoroutineScope()

    fun readFile(uri: Uri) = ui.launch {
        val file = app.scope.async { runCatching { app.contentResolver.openInputStream(uri)!!.use { IcsParser.parse(String(it.readBytes())) } } }.await()
        file.onSuccess { import = it }.onFailure { Toast.makeText(app, "Das ist keine lesbare Kalender-Datei", Toast.LENGTH_LONG).show() }
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) readFile(uri) }

    LaunchedEffect(incoming) {
        val i = incoming ?: return@LaunchedEffect
        val open = Nav.readDraft(i)
        val data = i.data
        when {
            open != null -> draft = Draft(open.first, open.second)
            i.action == Intent.ACTION_VIEW && data?.scheme?.startsWith("webcal") == true -> { link = data.toString(); calendars = true }
            i.action == Intent.ACTION_VIEW && data != null -> readFile(data)
            i.action == Intent.ACTION_SEND -> {
                val stream = IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java)
                val text = i.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                val url = Regex("(?:https?|webcals?)://\\S+").find(text)?.value
                when {
                    stream != null -> readFile(stream)
                    url != null -> { link = url; calendars = true }
                    text.isNotBlank() -> draft = Draft(
                        store.settings.lastCalendar.orEmpty(),
                        QuickParser(LocalDateTime.now()).parse(text.lineSequence().first().take(200)).toEvent(store.settings).copy(notes = text),
                    )
                }
            }
            else -> Nav.readDay(i)?.let { day ->
                draft = null; calendars = false; query = null
                selected = day
                detail = Nav.readOccurrence(i, s)
                if (detail == null && tab == Tab.LIST) tab = Tab.MONTH
            }
        }
        onHandled()
    }

    /** Ändern mit "Rückgängig" für die eigenen Kalender. */
    fun edit(message: String?, block: (Map<String, List<Event>>) -> Map<String, List<Event>>) = ui.launch {
        val before = s.events
        app.scope.async { store.editEvents(block) }.await()
        if (message != null && snackbar.showSnackbar(message, "Rückgängig", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
            val ids = s.local.map { it.id }
            app.scope.async { store.editEvents { now -> now + ids.associateWith { before[it].orEmpty() } } }.await()
        }
    }

    fun save(d: Draft, c: CalendarInfo, e: Event, scope: Scope) {
        val device = ZoneId.systemDefault()
        store.settings.lastCalendar = c.id
        val event = if (e.rrule != d.original?.event?.rrule) SeriesEditor.alignStart(e) else e
        edit(if (d.original == null) null else "Termin geändert") { all -> saveEvent(all, d.original, c.id, event, scope, device) }
        selected = event.start.toLocalDate()
        draft = null
    }

    when {
        draft != null -> {
            val d = draft!!
            key(d) { EditorScreen(s, store.settings, d, { draft = null }) { c, e, scope -> save(d, c, e, scope) } }
        }
        calendars -> CalendarsScreen(s, link, { link = null }, { calendars = false }) { pickFile.launch(arrayOf("text/calendar", "application/ics", "application/octet-stream")) }
        else -> {
            BackHandler(query != null) { query = null }
            Scaffold(
                topBar = {
                    if (query != null) SearchBar(query!!, { query = it }) { query = null }
                    else TopAppBar(
                        title = { Text(if (tab == Tab.LIST) "Nächste Termine" else if (tab == Tab.DAY) dateShort(selected) else monthTitle(YearMonth.from(selected))) },
                        actions = {
                            if (tab != Tab.LIST && selected != LocalDate.now()) IconButton({ selected = LocalDate.now() }) { Icon(Icons.Default.Today, "Zu heute") }
                            IconButton({ query = "" }) { Icon(Icons.Default.Search, "Suchen") }
                            IconButton({ calendars = true }) { Icon(Icons.Default.Tune, "Kalender & Einstellungen") }
                        },
                    )
                },
                bottomBar = {
                    if (query == null) NavigationBar {
                        for (t in Tab.entries) NavigationBarItem(tab == t, { tab = t }, { Icon(t.icon, null) }, label = { Text(t.label) })
                    }
                },
                floatingActionButton = {
                    if (query == null) FloatingActionButton({ app.startActivity(Nav.quickAdd(app, selected.takeIf { tab != Tab.LIST && it != LocalDate.now() })) }) { Icon(Icons.Default.Add, "Termin eintragen") }
                },
                snackbarHost = { SnackbarHost(snackbar) },
            ) { pad ->
                Box(Modifier.padding(pad).consumeWindowInsets(pad)) {
                    val open: (Occurrence) -> Unit = { detail = it }
                    when {
                        query != null -> AgendaView(s, query, open)
                        tab == Tab.MONTH -> MonthView(s, selected, { selected = it }, open) { app.startActivity(Nav.quickAdd(app, it)) }
                        tab == Tab.LIST -> AgendaView(s, null, open)
                        else -> key(tab) { TimeGrid(s, if (tab == Tab.WEEK) 7 else 1, selected, { selected = it }, open) { d, t -> app.startActivity(Nav.quickAdd(app, d, t)) } }
                    }
                }
            }
        }
    }

    detail?.let { o ->
        val device = ZoneId.systemDefault()
        val shown = o.event.copy(start = o.start, end = o.end, zone = if (o.allDay) null else device)
        ModalBottomSheet({ detail = null }) {
            EventDetail(
                o, s,
                onEdit = { draft = Draft(o.calendarId, shown, o); detail = null },
                onCopy = {
                    val id = if (s.calendar(o.calendarId)?.editable == true) o.calendarId else store.settings.lastCalendar.orEmpty()
                    draft = Draft(id, shown.copy(uid = UUID.randomUUID().toString(), recurrenceId = null, exDates = emptySet(), rDates = emptySet(), rrule = null))
                    detail = null
                },
                onDelete = { scope ->
                    edit("Termin gelöscht") { it + (o.calendarId to SeriesEditor.delete(it[o.calendarId].orEmpty(), o, scope)) }
                    detail = null
                },
            )
        }
    }
    import?.let { file ->
        ImportDialog(file, s, { import = null }) { target ->
            import = null
            ui.launch {
                app.scope.async {
                    if (s.calendar(target.id) == null) store.saveCalendar(target)
                    val uids = file.events.map { it.uid }.toSet()
                    // Dieselbe Datei nochmal importieren ersetzt die Termine, statt sie zu verdoppeln.
                    store.editEvents(target.id) { old -> old.filterNot { it.uid in uids } + file.events }
                }.await()
                Toast.makeText(app, "${file.events.size} Termine importiert", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/** Reine Datenänderung beim Speichern aus dem Formular, inklusive Wechsel des Kalenders. */
fun saveEvent(all: Map<String, List<Event>>, original: Occurrence?, target: String, e: Event, scope: Scope, device: ZoneId): Map<String, List<Event>> {
    if (original == null) return all + (target to all[target].orEmpty() + e)
    val source = original.calendarId
    val old = all[source].orEmpty()
    if (source == target) return all + (source to SeriesEditor.update(old, original, e, scope, device))
    val single = scope == Scope.THIS || original.event.recurrenceId != null
    if (single && (original.event.isRecurring || original.event.recurrenceId != null)) {
        val moved = e.copy(uid = UUID.randomUUID().toString(), rrule = null, recurrenceId = null, exDates = emptySet(), rDates = emptySet())
        return all + (source to SeriesEditor.delete(old, original, Scope.THIS)) + (target to all[target].orEmpty() + moved)
    }
    val updated = SeriesEditor.update(old, original, e, scope, device)
    // Bei "diesen und folgende" bekommt der neue Teil eine neue Kennung, sonst zieht die ganze Serie um.
    val known = old.map { it.uid }.toSet()
    val moving = updated.filter { it.uid !in known }.ifEmpty { updated.filter { it.uid == original.event.uid } }
    return all + (source to updated - moving.toSet()) + (target to all[target].orEmpty() + moving)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(query: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    TopAppBar(
        title = {
            TextField(
                query, onChange, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("Termine suchen") }, singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        },
        navigationIcon = { IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Suche beenden") } },
        actions = { if (query.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Default.Close, "Leeren") } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun ImportDialog(file: IcsFile, s: Snapshot, onDismiss: () -> Unit, onPick: (CalendarInfo) -> Unit) {
    val fresh = remember { CalendarInfo(name = file.name ?: "Importiert", type = CalType.LOCAL, color = Colors.next(s.calendars.map { it.color })) }
    ChoiceDialog(
        "${file.events.size} Termine importieren in …", s.local + fresh, null, { if (it === fresh) "Neuer Kalender „${it.name}“" else it.name },
        onDismiss, color = { it.color }, onPick = onPick,
    )
}
