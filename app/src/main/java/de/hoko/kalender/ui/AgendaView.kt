package de.hoko.kalender.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.data.Snapshot
import java.time.LocalDate

/** Die nächsten Termine; mit [query] eine Suche von einem Jahr zurück bis zwei Jahre voraus. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AgendaView(s: Snapshot, query: String?, onOpen: (Occurrence) -> Unit) {
    val now = rememberNowMinute()
    val today = now.toLocalDate()
    var months by remember { mutableLongStateOf(6) }
    var past by remember { mutableLongStateOf(0) }
    val state = rememberLazyListState()

    val groups: List<Pair<LocalDate, List<Occurrence>>> = remember(s, query, now, months, past) {
        val words = query?.lowercase()?.split(' ')?.filter { it.isNotBlank() }
        val from = if (words != null) today.minusYears(1) else today.minusMonths(past)
        val to = if (words != null) today.plusYears(2) else today.plusMonths(months)
        s.occurrences(from, to).filter { o ->
            when {
                words == null -> past > 0 || o.allDay || o.end > now
                words.isEmpty() -> false
                else -> "${o.event.title} ${o.event.location} ${o.event.notes}".lowercase().let { t -> words.all { it in t } }
            }
        }.groupBy { maxOf(it.firstDay, from) }.toSortedMap().toList()
    }
    // Beim Blättern ans Ende kommen weitere Monate dazu.
    val atEnd by remember { derivedStateOf { state.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 3 } } }
    LaunchedEffect(atEnd, months, query) { if (atEnd && query == null && months < 60) months += 6 }

    // Bei der Suche gleich an die Stelle springen, an der die Zukunft beginnt.
    LaunchedEffect(query) {
        if (query != null) state.scrollToItem(groups.takeWhile { it.first < today }.sumOf { it.second.size + 1 })
    }

    if (groups.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                when { query == null -> "Keine Termine in Sicht"; query.isBlank() -> "Titel, Ort oder Notiz eingeben"; else -> "Nichts gefunden" },
                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = 88.dp)) {
        if (query == null && past < 24) item(key = "past") {
            TextButton({ past += 3 }, Modifier.padding(horizontal = 4.dp)) { Text("Frühere Termine zeigen") }
        }
        for ((day, events) in groups) {
            stickyHeader(key = "tag-$day") {
                SectionTitle(dayTitle(day), Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface), highlight = day == today)
            }
            items(events) { o -> EventRow(o, s, day) { onOpen(o) } }
        }
    }
}
