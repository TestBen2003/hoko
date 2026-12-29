package de.hoko.kalender.core

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Übersetzt TZID-Angaben – auch die Windows-Namen aus Outlook-Links – in echte Zeitzonen. */
object Zones {
    private val windows = mapOf(
        "W. Europe Standard Time" to "Europe/Berlin",
        "Central Europe Standard Time" to "Europe/Budapest",
        "Central European Standard Time" to "Europe/Warsaw",
        "Romance Standard Time" to "Europe/Paris",
        "GMT Standard Time" to "Europe/London",
        "Greenwich Standard Time" to "Atlantic/Reykjavik",
        "GTB Standard Time" to "Europe/Bucharest",
        "FLE Standard Time" to "Europe/Kiev",
        "E. Europe Standard Time" to "Europe/Chisinau",
        "Turkey Standard Time" to "Europe/Istanbul",
        "Russian Standard Time" to "Europe/Moscow",
        "Israel Standard Time" to "Asia/Jerusalem",
        "Egypt Standard Time" to "Africa/Cairo",
        "South Africa Standard Time" to "Africa/Johannesburg",
        "Morocco Standard Time" to "Africa/Casablanca",
        "Arab Standard Time" to "Asia/Riyadh",
        "Arabian Standard Time" to "Asia/Dubai",
        "Iran Standard Time" to "Asia/Tehran",
        "Pakistan Standard Time" to "Asia/Karachi",
        "India Standard Time" to "Asia/Kolkata",
        "SE Asia Standard Time" to "Asia/Bangkok",
        "China Standard Time" to "Asia/Shanghai",
        "Singapore Standard Time" to "Asia/Singapore",
        "Taipei Standard Time" to "Asia/Taipei",
        "Tokyo Standard Time" to "Asia/Tokyo",
        "Korea Standard Time" to "Asia/Seoul",
        "AUS Eastern Standard Time" to "Australia/Sydney",
        "E. Australia Standard Time" to "Australia/Brisbane",
        "W. Australia Standard Time" to "Australia/Perth",
        "New Zealand Standard Time" to "Pacific/Auckland",
        "Eastern Standard Time" to "America/New_York",
        "US Eastern Standard Time" to "America/Indianapolis",
        "Central Standard Time" to "America/Chicago",
        "Mountain Standard Time" to "America/Denver",
        "US Mountain Standard Time" to "America/Phoenix",
        "Pacific Standard Time" to "America/Los_Angeles",
        "Alaskan Standard Time" to "America/Anchorage",
        "Hawaiian Standard Time" to "Pacific/Honolulu",
        "Atlantic Standard Time" to "America/Halifax",
        "E. South America Standard Time" to "America/Sao_Paulo",
        "Argentina Standard Time" to "America/Buenos_Aires",
        "(UTC+01:00) Amsterdam, Berlin, Bern, Rome, Stockholm, Vienna" to "Europe/Berlin",
        "Coordinated Universal Time" to "UTC",
    )

    private val guesses = listOf(
        "Europe/Berlin", "Europe/London", "Europe/Athens", "America/New_York", "America/Chicago",
        "America/Denver", "America/Los_Angeles", "America/Halifax", "Australia/Sydney", "Pacific/Auckland",
    )

    fun byName(tzid: String): ZoneId? {
        val name = tzid.trim().trim('"')
        if (name.isEmpty()) return null
        windows[name]?.let { return ZoneId.of(it) }
        parse(name)?.let { return it }
        // "/mozilla.org/20050126_1/Europe/Berlin" und Ähnliches
        val parts = name.split('/').filter { it.isNotEmpty() }
        for (n in 3 downTo 2) if (parts.size > n - 1) parse(parts.takeLast(n).joinToString("/"))?.let { return it }
        return null
    }

    /** Für selbst definierte Zeitzonen: passende echte Zone zu Winter-/Sommerzeit-Abstand suchen. */
    fun byOffsets(standard: ZoneOffset, daylight: ZoneOffset?): ZoneId {
        if (daylight == null || daylight == standard) return standard
        val jan = LocalDateTime.of(2024, 1, 15, 12, 0)
        val jul = LocalDateTime.of(2024, 7, 15, 12, 0)
        return guesses.map { ZoneId.of(it) }.firstOrNull {
            setOf(it.rules.getOffset(jan), it.rules.getOffset(jul)) == setOf(standard, daylight) &&
                it.rules.getStandardOffset(jan.toInstant(ZoneOffset.UTC)) == standard
        } ?: standard
    }

    private fun parse(id: String) = runCatching { ZoneId.of(id) }.getOrNull()
}
