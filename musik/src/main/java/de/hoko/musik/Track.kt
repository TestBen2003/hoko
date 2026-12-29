package de.hoko.musik

import android.graphics.Bitmap

enum class Repeat { OFF, ALL, ONE }

/** Was das Widget anzeigt. [shuffle]/[repeat] sind null, wenn Spotify den Zustand nicht verrät. */
data class Track(
    val title: String,
    val artist: String,
    val art: Bitmap? = null,
    val playing: Boolean = false,
    val position: Long = 0,
    val duration: Long = 0,
    val shuffle: Boolean? = null,
    val repeat: Repeat? = null,
    val device: String? = null,
    /** false: Spotify läuft nicht, gezeigt wird das zuletzt gehörte Lied. */
    val live: Boolean = true,
)

fun timeText(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    val h = s / 3600
    val m = s / 60 % 60
    val sec = (s % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$sec" else "$m:$sec"
}

/**
 * Manche Player bieten Zufall und Wiederholen nur als eigene Knöpfe mit frei gewählten Namen an.
 * Hier wird aus Kennung und Beschriftung geraten, was gemeint ist.
 */
object ActionGuess {
    private val shuffleWords = listOf("shuffle", "zufall", "smart_shuffle")
    private val repeatWords = listOf("repeat", "wiederhol", "loop")
    // Der Knopf nennt, was er TUT: "ausschalten" heißt, es ist gerade an.
    private val offWords = listOf("disable", "turn_off", "turn off", "deaktiv", "ausschalt", "_off", "stop_")
    private val onWords = listOf("enable", "turn_on", "turn on", "aktivier", "einschalt", "_on")

    fun isShuffle(id: String, name: String) = has(id, name, shuffleWords)
    fun isRepeat(id: String, name: String) = has(id, name, repeatWords)

    fun isOn(id: String, name: String): Boolean? = when {
        has(id, name, offWords) -> true
        has(id, name, onWords) -> false
        else -> null
    }

    private fun has(id: String, name: String, words: List<String>) = "$id $name".lowercase().let { t -> words.any { it in t } }
}
