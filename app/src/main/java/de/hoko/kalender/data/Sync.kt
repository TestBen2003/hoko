package de.hoko.kalender.data

import android.content.Context
import android.util.Base64
import android.net.Uri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.hoko.kalender.app
import de.hoko.kalender.core.Event
import de.hoko.kalender.core.IcsParser
import de.hoko.kalender.core.NotACalendarException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

class Download(val text: String?, val name: String?, val events: List<Event>?, val etag: String, val lastModified: String)

/** Fehler mit einer Meldung, die so angezeigt werden kann. */
class SyncException(message: String) : IOException(message)

object Sync {
    private const val MAX_BYTES = 30 * 1024 * 1024
    private val running = Mutex()

    /** Macht aus dem, was man so kopiert (webcal://, Google-Teilen-Link, ohne https), eine ladbare Adresse. */
    fun normalize(input: String): String {
        var s = input.trim().trim('<', '>', '"')
        s = Regex("(?:https?|webcals?)://\\S+", RegexOption.IGNORE_CASE).find(s)?.value ?: s
        s = s.replace(Regex("^webcals?://", RegexOption.IGNORE_CASE), "https://")
        if (!s.contains("://")) s = "https://$s"
        val uri = Uri.parse(s)
        if (uri.host == "calendar.google.com" && uri.isHierarchical) {
            uri.getQueryParameter("cid")?.let { cid ->
                val id = if ('@' in cid) cid
                else runCatching { String(Base64.decode(cid, Base64.URL_SAFE)) }.getOrNull()?.takeIf { '@' in it }
                if (id != null) return "https://calendar.google.com/calendar/ical/${Uri.encode(id)}/public/basic.ics"
            }
            uri.getQueryParameter("src")?.let {
                return "https://calendar.google.com/calendar/ical/${Uri.encode(it)}/public/basic.ics"
            }
        }
        return s
    }

    suspend fun download(url: String, etag: String = "", lastModified: String = ""): Download = withContext(Dispatchers.IO) {
        var target = URL(url)
        repeat(8) {
            val c = target.openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.instanceFollowRedirects = false // selbst folgen, auch zwischen http und https
                c.setRequestProperty("User-Agent", "HokoKalender/1.0")
                c.setRequestProperty("Accept", "text/calendar, */*;q=0.5")
                if (etag.isNotEmpty()) c.setRequestProperty("If-None-Match", etag)
                if (lastModified.isNotEmpty()) c.setRequestProperty("If-Modified-Since", lastModified)
                when (val code = c.responseCode) {
                    304 -> return@withContext Download(null, null, null, etag, lastModified)
                    301, 302, 303, 307, 308 -> {
                        val next = c.getHeaderField("Location") ?: throw SyncException("Weiterleitung ohne Ziel")
                        target = URL(target, next.replace(Regex("^webcals?://"), "https://"))
                    }
                    200 -> {
                        val text = String(c.inputStream.use(::readLimited))
                        val file = IcsParser.parse(text)
                        return@withContext Download(text, file.name, file.events, c.getHeaderField("ETag").orEmpty(), c.getHeaderField("Last-Modified").orEmpty())
                    }
                    401, 403 -> throw SyncException("Zugriff verweigert – ist der Link öffentlich?")
                    404, 410 -> throw SyncException("Unter diesem Link gibt es nichts (mehr)")
                    else -> throw SyncException("Server meldet Fehler $code")
                }
            } finally {
                c.disconnect()
            }
        }
        throw SyncException("Zu viele Weiterleitungen")
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > MAX_BYTES) throw SyncException("Kalender ist zu groß")
        }
    }

    fun message(e: Throwable): String = when (e) {
        is NotACalendarException, is SyncException -> e.message!!
        is UnknownHostException -> "Keine Verbindung oder Adresse falsch"
        is SocketTimeoutException -> "Server antwortet nicht"
        is SSLException -> "Sichere Verbindung fehlgeschlagen"
        is IOException -> if (e is java.net.MalformedURLException) "Das ist kein gültiger Link" else "Server nicht erreichbar"
        is IllegalArgumentException, is ClassCastException -> "Das ist kein gültiger Link"
        else -> "Unbekannter Fehler: ${e.message}"
    }

    /** Neues Abo anlegen. Wirft, wenn unter dem Link kein Kalender liegt. */
    suspend fun subscribe(store: Store, link: String, name: String, color: Int): CalendarInfo {
        val url = normalize(link)
        val d = download(url)
        val c = CalendarInfo(
            name = name.ifBlank { d.name ?: Uri.parse(url).host ?: "Abo" }, type = CalType.SUBSCRIPTION,
            color = color, url = url, lastSync = 1,
        )
        store.saveCalendar(c)
        store.applySync(c.id, d.text, d.events) { it.copy(etag = d.etag, lastModified = d.lastModified, lastSync = System.currentTimeMillis()) }
        return c
    }

    /** Aktualisiert alle Abos, die älter als [maxAgeMinutes] sind. Liefert false, wenn etwas schiefging. */
    suspend fun syncAll(store: Store, maxAgeMinutes: Long = 0): Boolean = running.withLock {
        val limit = System.currentTimeMillis() - maxAgeMinutes * 60_000
        coroutineScope {
            store.load().calendars.filter { it.type == CalType.SUBSCRIPTION && it.lastSync <= limit }
                .map { async { syncOne(store, it) } }.awaitAll().all { it }
        }
    }

    suspend fun syncOne(store: Store, c: CalendarInfo): Boolean = try {
        val d = download(c.url, c.etag, c.lastModified)
        store.applySync(c.id, d.text, d.events) {
            // Falls der Link inzwischen geändert wurde, gehört die Kennung nicht mehr dazu.
            if (it.url != c.url) it else it.copy(etag = d.etag, lastModified = d.lastModified, lastSync = System.currentTimeMillis(), error = "")
        }
        true
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        // Die alten Termine bleiben stehen, nur der Hinweis kommt dazu.
        store.applySync(c.id, null, null) { it.copy(error = message(e)) }
        false
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if (Sync.syncAll(applicationContext.app.store) || runAttemptCount >= 2) Result.success() else Result.retry()

    companion object {
        fun schedule(context: Context, hours: Int, replace: Boolean) {
            val request = PeriodicWorkRequest.Builder(SyncWorker::class.java, hours.toLong(), TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "sync", if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, request,
            )
        }
    }
}
