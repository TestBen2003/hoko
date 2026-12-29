package de.hoko.musik

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color

/** [soft] ist für Nebentexte, [accent] für alles, was gerade eingeschaltet ist. */
data class Colors(val background: Int, val soft: Int, val accent: Int)

/** Farbe des Widgets, wählbar in der App. */
enum class Look(val label: String) {
    COVER("Passend zum Lied (aus dem Cover)"), LILAC("Blaugrau"), GREY("Grau"), BLACK("Schwarz");

    fun colors(cover: Bitmap?): Colors = when (this) {
        // Auf bunten Farben wäre Grün kaum zu lesen, deshalb dort Weiß.
        COVER -> Colors(cover?.let(CoverColor::pick) ?: LILAC_BACKGROUND, SOFT_WHITE, Color.WHITE)
        LILAC -> Colors(LILAC_BACKGROUND, SOFT_WHITE, Color.WHITE)
        GREY -> Colors(0xFF3A3D40.toInt(), 0xFFC4C7C9.toInt(), GREEN)
        BLACK -> Colors(Color.BLACK, 0xFFB3B3B3.toInt(), GREEN)
    }

    companion object {
        private const val LILAC_BACKGROUND = 0xFF9091B0.toInt()
        private const val SOFT_WHITE = 0xE6FFFFFF.toInt()
        private const val GREEN = 0xFF1ED760.toInt()
        private fun prefs(context: Context) = context.getSharedPreferences("look", 0)
        fun get(context: Context) = entries.firstOrNull { it.name == prefs(context).getString("look", null) } ?: COVER
        fun set(context: Context, look: Look) = prefs(context).edit().putString("look", look.name).apply()
    }
}

/** Sucht die prägende Farbe eines Covers und macht sie so dunkel, dass weiße Schrift lesbar bleibt. */
object CoverColor {
    private const val BUCKETS = 12

    fun pick(cover: Bitmap): Int {
        val n = 32
        val small = Bitmap.createScaledBitmap(cover, n, n, true)
        val pixels = IntArray(n * n).also { small.getPixels(it, 0, n, 0, 0, n, n) }
        // Je Farbton-Gruppe: Gewicht, R, G, B. Die letzte Gruppe sammelt Grautöne.
        val sums = Array(BUCKETS + 1) { DoubleArray(4) }
        val hsv = FloatArray(3)
        for (p in pixels) {
            if (Color.alpha(p) < 200) continue // abgerundete Ecken
            Color.colorToHSV(p, hsv)
            val grey = hsv[1] < 0.12f || hsv[2] < 0.12f
            // Kräftige Farben zählen mehr als große blasse Flächen.
            val weight = if (grey) 0.12 else 0.2 + hsv[1] * hsv[2]
            val s = sums[if (grey) BUCKETS else (hsv[0] / 360f * BUCKETS).toInt().coerceAtMost(BUCKETS - 1)]
            s[0] += weight; s[1] += weight * Color.red(p); s[2] += weight * Color.green(p); s[3] += weight * Color.blue(p)
        }
        val best = sums.maxBy { it[0] }
        if (best[0] == 0.0) return Color.DKGRAY
        return readable(Color.rgb((best[1] / best[0]).toInt(), (best[2] / best[0]).toInt(), (best[3] / best[0]).toInt()))
    }

    /** Abdunkeln bis Kontrast 3:1 zu Weiß – so viel hat auch das Original-Widget. */
    fun readable(color: Int): Int {
        var c = color
        while (1.05 / (Color.luminance(c) + 0.05) < 3.0)
            c = Color.rgb((Color.red(c) * 0.95).toInt(), (Color.green(c) * 0.95).toInt(), (Color.blue(c) * 0.95).toInt())
        return c
    }
}
