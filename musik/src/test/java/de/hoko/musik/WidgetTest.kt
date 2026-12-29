package de.hoko.musik

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** Bilder landen in musik/build/screenshots. */
@RunWith(RobolectricTestRunner::class)
class WidgetTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val art = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF7A5CC8.toInt()) }
    private val track = Track("Nummer unterdrückt", "Beispielband", art, true, 187_000, 214_000, false, Repeat.ALL, "Galaxy Buds")

    private fun render(t: Track?, access: Boolean, w: Int, h: Int, name: String): View {
        val density = app.resources.displayMetrics.density
        val parent = FrameLayout(app)
        val v = MusicWidget.build(app, h, t, access).apply(app, parent)
        parent.addView(v)
        parent.measure(View.MeasureSpec.makeMeasureSpec((w * density).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((h * density).toInt(), View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        val b = Bitmap.createBitmap(parent.width, parent.height, Bitmap.Config.ARGB_8888)
        parent.draw(Canvas(b))
        File("build/screenshots").apply { mkdirs() }.let { File(it, "$name.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 100, o) } }
        // Nichts darf abgeschnitten sein.
        for (id in listOf(R.id.art, R.id.artist, R.id.play, R.id.elapsed)) v.findViewById<View>(id).let {
            val visible = android.graphics.Rect()
            assertTrue(name, it.getLocalVisibleRect(visible))
            assertEquals("$name ${app.resources.getResourceEntryName(id)}", it.height, visible.height())
        }
        return v
    }

    @Test fun groessen() {
        val v = render(track, true, 347, 111, "zeile_breit")
        assertEquals("3:07", v.findViewById<TextView>(R.id.elapsed).text.toString())
        assertEquals("-0:27", v.findViewById<TextView>(R.id.remaining).text.toString())
        assertEquals("GALAXY BUDS", v.findViewById<TextView>(R.id.device).text.toString())
        render(track, true, 275, 95, "zeile_schmal")
        render(track.copy(shuffle = true, repeat = Repeat.ONE, playing = false, device = null), true, 347, 180, "gross")
        Look.set(app, Look.GREY)
        render(track, true, 347, 111, "zeile_grau")
        render(null, false, 347, 111, "einrichten")
    }

    @Test fun farbeAusDemCover() {
        fun cover(main: Int, rest: Int) = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(rest); Canvas(this).drawRect(0f, 0f, 256f, 110f, android.graphics.Paint().apply { color = main })
        }
        val hsv = FloatArray(3)
        fun hue(c: Int) = android.graphics.Color.colorToHSV(c, hsv).let { hsv[0] }
        // Rot auf weißem Grund bleibt rot, nicht grau oder rosa
        val red = CoverColor.pick(cover(0xFFC02020.toInt(), -1))
        assertTrue(hue(red) < 15 || hue(red) > 345)
        for (c in listOf(-1, 0xFFFFFF00.toInt(), 0xFF80FFFF.toInt(), 0xFF000000.toInt())) {
            val bg = CoverColor.pick(cover(c, c))
            assertTrue(1.05 / (android.graphics.Color.luminance(bg) + 0.05) >= 3.0)
        }
        assertEquals(0xFF9091B0.toInt(), CoverColor.readable(0xFF9091B0.toInt()))
        Look.set(app, Look.COVER)
        render(track.copy(art = cover(0xFFC02020.toInt(), -1)), true, 347, 111, "cover_rot")
        render(track.copy(art = cover(0xFFE0C040.toInt(), 0xFF202020.toInt())), true, 347, 111, "cover_gelb")
    }

    /** Launcher rechnen dp in Felder um: (dp + 30) / 70, aufgerundet. Das Widget muss in eine Zeile passen. */
    @Test fun passtInEineZeile() {
        val ns = "http://schemas.android.com/apk/res/android"
        val x = app.resources.getXml(R.xml.widget)
        while (x.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) x.next()
        fun cells(name: String) = Math.ceil((x.getAttributeValue(ns, name).removeSuffix("dip").removeSuffix("dp").toDouble() + 30) / 70).toInt()
        assertEquals(1, cells("minHeight")); assertEquals(1, cells("minResizeHeight"))
        assertEquals(4, cells("minWidth")); assertEquals(3, cells("minResizeWidth"))
        render(track, true, 275, 111, "zeile_vier_felder")
    }

    @Test fun zeiten() {
        assertEquals("0:00", timeText(-5)); assertEquals("0:09", timeText(9_999)); assertEquals("1:02:03", timeText(3_723_000))
        assertEquals(0L, MusicWidget.seekTarget(0, 160_000)); assertEquals(85_000L, MusicWidget.seekTarget(8, 160_000))
    }

    @Test fun knoepfeErraten() {
        assertTrue(ActionGuess.isShuffle("TOGGLE_SHUFFLE", "")); assertTrue(ActionGuess.isRepeat("x", "Wiederholen aktivieren"))
        assertFalse(ActionGuess.isShuffle("ADD_TO_COLLECTION", "Zu Lieblingssongs"))
        assertEquals(true, ActionGuess.isOn("TURN_SHUFFLE_OFF", "")); assertEquals(true, ActionGuess.isOn("x", "Shuffle deaktivieren"))
        assertEquals(false, ActionGuess.isOn("x", "Shuffle aktivieren")); assertNull(ActionGuess.isOn("TOGGLE_SHUFFLE", "Shuffle"))
    }
}
