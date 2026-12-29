package de.hoko.kalender.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.data.Snapshot
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

private val hourHeight = 56.dp
private val gutter = 40.dp
private val base = LocalDate.of(1900, 1, 1) // ein Montag

/** Tages- ([days] = 1) oder Wochenansicht ([days] = 7) mit Stundenraster. */
@Composable
fun TimeGrid(s: Snapshot, days: Int, selected: LocalDate, onSelect: (LocalDate) -> Unit, onOpen: (Occurrence) -> Unit, onAdd: (LocalDate, LocalTime?) -> Unit) {
    fun page(d: LocalDate) = (ChronoUnit.DAYS.between(base, d) / days).toInt()
    val pager = rememberPagerState(page(selected)) { 250 * 366 / days }
    val latest by rememberUpdatedState(selected)
    val scroll = rememberScrollState(with(LocalDensity.current) { (hourHeight * 7).roundToPx() })
    val now = rememberNowMinute()

    LaunchedEffect(selected) { if (page(selected) != pager.currentPage) pager.animateScrollToPage(page(selected)) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { p ->
            if (p != page(latest)) onSelect(
                if (days == 1) base.plusDays(p.toLong())
                else base.plusDays(p.toLong() * days).let { m -> if (page(LocalDate.now()) == p) LocalDate.now() else m },
            )
        }
    }
    HorizontalPager(pager, Modifier.fillMaxSize()) { p ->
        val first = base.plusDays(p.toLong() * days)
        val list = (0 until days).map { first.plusDays(it.toLong()) }
        val all = remember(s, first) { s.occurrences(first, first.plusDays(days.toLong())) }
        fun top(o: Occurrence) = o.allDay || Duration.between(o.start, o.end).toHours() >= 24
        Column {
            Row(Modifier.fillMaxWidth().padding(start = gutter)) {
                for (d in list) Column(Modifier.weight(1f).clickable { onAdd(d, null) }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(dateShort(d).take(2), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    DayNumber(d, now.toLocalDate(), true)
                    for (o in all.filter { top(it) && it.isOn(d) }) Text(
                        o.event.title,
                        Modifier.fillMaxWidth().padding(1.dp).clip(RoundedCornerShape(4.dp)).background(Color(s.color(o))).clickable { onOpen(o) }.padding(horizontal = 4.dp, vertical = 2.dp),
                        color = onEvent, fontSize = if (days == 1) 13.sp else 10.sp, lineHeight = if (days == 1) 16.sp else 12.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                    )
                }
            }
            HorizontalDivider()
            Row(Modifier.verticalScroll(scroll).padding(bottom = 88.dp)) {
                Column(Modifier.width(gutter)) {
                    for (h in 0 until 24) Text(
                        if (h == 0) "" else "$h", Modifier.height(hourHeight).fillMaxWidth().offset(y = (-8).dp).padding(end = 6.dp),
                        textAlign = TextAlign.End, fontSize = 11.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                for (d in list) DayColumn(d, all.filter { !top(it) && it.isOn(d) }, s, now, days > 1, Modifier.weight(1f), onOpen) { onAdd(d, it) }
            }
        }
    }
}

@Composable
private fun DayColumn(day: LocalDate, events: List<Occurrence>, s: Snapshot, now: LocalDateTime, narrow: Boolean, modifier: Modifier, onOpen: (Occurrence) -> Unit, onAdd: (LocalTime) -> Unit) {
    val line = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    val surface = MaterialTheme.colorScheme.surface
    BoxWithConstraints(
        modifier.height(hourHeight * 24)
            .drawBehind {
                for (h in 0..24) drawLine(line, Offset(0f, hourHeight.toPx() * h), Offset(size.width, hourHeight.toPx() * h))
                drawLine(line, Offset(0f, 0f), Offset(0f, size.height))
            }
            .pointerInput(day) { detectTapGestures { onAdd(LocalTime.of((it.y / hourHeight.toPx()).toInt().coerceIn(0, 23), 0)) } },
    ) {
        for (p in layoutColumns(events, day)) {
            val color = Color(s.color(p.occurrence))
            Column(
                Modifier.offset(x = maxWidth * p.column / p.columns, y = hourHeight * (p.from / 60f))
                    .size(maxWidth / p.columns, hourHeight * ((p.to - p.from) / 60f)).padding(1.dp)
                    .clip(RoundedCornerShape(5.dp)).background(color.copy(alpha = 0.32f).compositeOver(surface))
                    .drawBehind { drawRect(color, size = size.copy(width = 3.dp.toPx())) }
                    .clickable { onOpen(p.occurrence) }.padding(start = 5.dp, top = 2.dp, end = 2.dp),
            ) {
                val size = if (narrow) 10.sp else 13.sp
                Text(p.occurrence.event.title, fontSize = size, lineHeight = size * 1.2, overflow = TextOverflow.Ellipsis, maxLines = if (narrow) 4 else 2)
                if (!narrow && p.to - p.from >= 45) Text(
                    listOf(shortTime(p.occurrence, day), p.occurrence.event.location).filter { it.isNotBlank() }.joinToString("  ·  "),
                    fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (day == now.toLocalDate()) Box(
            Modifier.offset(y = hourHeight * ((now.hour * 60 + now.minute) / 60f)).fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.error),
        )
    }
}

class Placed(val occurrence: Occurrence, val from: Int, val to: Int) {
    var column = 0
    var columns = 1
}

/** Verteilt sich überschneidende Termine auf nebeneinanderliegende Spalten. */
fun layoutColumns(events: List<Occurrence>, day: LocalDate): List<Placed> {
    val items = events.map { o ->
        val from = if (o.firstDay < day) 0 else o.start.hour * 60 + o.start.minute
        val to = if (o.end.toLocalDate() > day) 1440 else o.end.hour * 60 + o.end.minute
        // Sehr kurze Termine bekommen eine antippbare Mindesthöhe.
        Placed(o, from.coerceAtMost(1440 - 25), maxOf(to, from + 25).coerceAtMost(1440))
    }.sortedWith(compareBy({ it.from }, { -it.to }))
    var i = 0
    while (i < items.size) {
        var end = items[i].to
        var j = i + 1
        while (j < items.size && items[j].from < end) end = maxOf(end, items[j++].to)
        val ends = ArrayList<Int>()
        for (p in items.subList(i, j)) {
            val free = ends.indexOfFirst { it <= p.from }
            p.column = if (free >= 0) free else ends.size
            if (free >= 0) ends[free] = p.to else ends += p.to
        }
        items.subList(i, j).forEach { it.columns = ends.size }
        i = j
    }
    return items
}
