package de.hoko.kalender.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.data.Snapshot
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

private val base = YearMonth.of(1900, 1)
private const val PAGES = 250 * 12

@Composable
fun MonthView(s: Snapshot, selected: LocalDate, onSelect: (LocalDate) -> Unit, onOpen: (Occurrence) -> Unit, onAdd: (LocalDate) -> Unit) {
    fun page(d: LocalDate) = ChronoUnit.MONTHS.between(base, YearMonth.from(d)).toInt().coerceIn(0, PAGES - 1)
    val pager = rememberPagerState(page(selected)) { PAGES }
    val today = rememberNowMinute().toLocalDate()
    val latest by rememberUpdatedState(selected)

    LaunchedEffect(selected) { if (page(selected) != pager.currentPage) pager.animateScrollToPage(page(selected)) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { p ->
            val m = base.plusMonths(p.toLong())
            if (m != YearMonth.from(latest)) onSelect(if (m == YearMonth.now()) LocalDate.now() else m.atDay(1))
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            for (d in listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So"))
                Text(d, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalPager(pager, Modifier.weight(1.35f).fillMaxWidth()) { p ->
            MonthGrid(s, base.plusMonths(p.toLong()), selected, today, onSelect, onAdd)
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 88.dp)) {
            item { SectionTitle(dayTitle(selected), highlight = selected == today) }
            val events = s.on(selected)
            if (events.isEmpty()) item {
                TextButton({ onAdd(selected) }, Modifier.padding(horizontal = 4.dp)) { Text("Nichts geplant – Termin eintragen") }
            }
            items(events) { o -> EventRow(o, s, selected) { onOpen(o) } }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MonthGrid(s: Snapshot, month: YearMonth, selected: LocalDate, today: LocalDate, onSelect: (LocalDate) -> Unit, onAdd: (LocalDate) -> Unit) {
    val first = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val end = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).plusDays(1)
    val weeks = (ChronoUnit.DAYS.between(first, end) / 7).toInt()
    val all = remember(s, month) { s.occurrences(first, end) }
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
        val rows = (((maxHeight / weeks) - 28.dp) / 15.dp).toInt().coerceAtLeast(0)
        Column {
            for (w in 0 until weeks) Row(Modifier.weight(1f)) {
                for (i in 0 until 7) {
                    val day = first.plusDays(w * 7L + i)
                    val events = all.filter { it.isOn(day) }
                    Column(
                        Modifier.weight(1f).fillMaxHeight().padding(1.dp).clip(RoundedCornerShape(8.dp))
                            .then(if (day == selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)) else Modifier)
                            .combinedClickable(
                                onClick = { if (day == selected) onAdd(day) else onSelect(day) },
                                onLongClick = { onSelect(day); onAdd(day) }, onLongClickLabel = "Termin eintragen",
                            )
                            .semantics { contentDescription = "${dateLong(day)}, ${events.size} Termine" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        DayNumber(day, today, YearMonth.from(day) == month)
                        val shown = if (events.size > rows) events.take((rows - 1).coerceAtLeast(0)) else events
                        for (o in shown) Chip(o, s)
                        if (events.size > shown.size) Text("+${events.size - shown.size}", fontSize = 9.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
fun DayNumber(day: LocalDate, today: LocalDate, active: Boolean) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.padding(top = 2.dp, bottom = 1.dp).size(22.dp).then(if (day == today) Modifier.background(c.primary, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            day.dayOfMonth.toString(), fontSize = 12.sp, lineHeight = 14.sp, fontWeight = if (day == today) FontWeight.Bold else FontWeight.Normal,
            color = when {
                day == today -> c.onPrimary
                !active -> c.outline
                day.dayOfWeek == DayOfWeek.SUNDAY -> c.error
                else -> c.onSurface
            },
        )
    }
}

@Composable
private fun Chip(o: Occurrence, s: Snapshot) {
    val color = Color(s.color(o))
    val solid = o.allDay || o.isMultiDay
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 1.dp).padding(bottom = 1.dp).height(14.dp).clip(RoundedCornerShape(3.dp))
            .background(if (solid) color else color.copy(alpha = 0.28f)).padding(horizontal = 3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            o.event.title, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
            color = if (solid) onEvent else MaterialTheme.colorScheme.onSurface, style = TextStyle(fontSize = 9.5.sp, lineHeight = 12.sp),
        )
    }
}
