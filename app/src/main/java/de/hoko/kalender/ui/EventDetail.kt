package de.hoko.kalender.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.hoko.kalender.core.Occurrence
import de.hoko.kalender.core.Scope
import de.hoko.kalender.data.Snapshot

private val linkRegex = Regex("https?://[^\\s<>\"]+")

fun Context.openUri(uri: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
} catch (_: ActivityNotFoundException) {
    Toast.makeText(this, "Keine passende App gefunden", Toast.LENGTH_SHORT).show()
}

@Composable
fun EventDetail(o: Occurrence, s: Snapshot, onEdit: () -> Unit, onCopy: () -> Unit, onDelete: (Scope) -> Unit) {
    val context = LocalContext.current
    val c = s.calendar(o.calendarId)
    val e = o.event
    var askDelete by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text(e.title, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.headlineSmall)
        Info(Icons.Default.Schedule, whenText(o) + if (e.rrule != null) "\n" + ruleText(e.rrule) else "")
        if (e.location.isNotBlank()) Info(Icons.Default.Place, e.location) {
            context.openUri(if (e.location.startsWith("http")) e.location else "geo:0,0?q=" + Uri.encode(e.location))
        }
        for (link in (listOf(e.url) + linkRegex.findAll(e.notes).map { it.value.trimEnd('.', ',', ')') }).filter { it.isNotBlank() }.distinct().take(3))
            Info(Icons.Default.Link, link) { context.openUri(if ("://" in link) link else "https://$link") }
        val reminders = s.reminders(o)
        if (reminders.isNotEmpty()) Info(Icons.Default.Notifications, reminders.joinToString("\n") { reminderText(it, e.allDay) })
        if (e.notes.isNotBlank()) Info(Icons.AutoMirrored.Filled.Notes, e.notes)
        if (c != null) Info(null, c.name, Color(c.color))
        Row(Modifier.fillMaxWidth().padding(12.dp, 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (c?.editable == true) {
                Action(Icons.Default.Edit, "Bearbeiten", onEdit)
                Action(Icons.Default.ContentCopy, "Kopieren", onCopy)
            } else Action(Icons.Default.ContentCopy, "In meine Termine", onCopy)
            Action(Icons.Default.Share, "Teilen") {
                val text = listOf(e.title, whenText(o), e.location, e.url).filter { it.isNotBlank() }.joinToString("\n")
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
            }
            if (c?.editable == true) Action(Icons.Default.Delete, "Löschen") {
                if (e.isRecurring || e.recurrenceId != null) askDelete = true else onDelete(Scope.ALL)
            }
        }
    }
    if (askDelete) ScopeDialog(
        "Was soll gelöscht werden?", { askDelete = false },
        if (e.recurrenceId != null) listOf(Scope.THIS, Scope.ALL) else Scope.entries, onDelete,
    )
}

@Composable
private fun Info(icon: ImageVector?, text: String, dot: Color? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(20.dp, 10.dp), verticalAlignment = Alignment.Top) {
        if (icon != null) Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (dot != null) Box(Modifier.padding(4.dp).size(16.dp).background(dot, CircleShape))
        val color = if (onClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        Box(Modifier.padding(start = 16.dp, top = 1.dp)) {
            if (onClick != null) Text(text, color = color, maxLines = 3) else SelectionContainer { Text(text, color = color) }
        }
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, onClick: () -> Unit) = TextButton(onClick) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null)
        Text(label, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall)
    }
}
