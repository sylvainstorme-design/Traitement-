package fr.clavierbt

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.min

/** Dessin d'une touche : caractère principal, Maj en haut à gauche, AltGr en bas à droite. */
class KeyView(ctx: Context, val key: Key) : View(ctx) {

    enum class Look { NORMAL, ONCE, LOCK }

    var pressedNow = false
        set(v) { field = v; invalidate() }
    var look = Look.NORMAL
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val rect = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#9AA8B3") }
    private val main = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG)

    private val special = key.kind == Key.Kind.ACTION || key.kind == Key.Kind.MOD

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = 7 * d
        val bg: Int
        var ink = Color.parseColor("#14212B")
        when {
            pressedNow || look == Look.LOCK -> { bg = Color.parseColor("#1F6F8B"); ink = Color.WHITE }
            look == Look.ONCE -> bg = Color.parseColor("#BFE0EC")
            special -> bg = Color.parseColor("#DCE3E8")
            else -> bg = Color.WHITE
        }
        val lift = if (pressedNow) 0f else 2 * d
        rect.set(0f, lift, w, h)
        canvas.drawRoundRect(rect, r, r, shadow)
        rect.set(0f, if (pressedNow) lift else 0f, w, h - lift)
        fill.color = bg
        canvas.drawRoundRect(rect, r, r, fill)

        val bodyH = h - lift
        main.color = ink
        if (special || key.kind == Key.Kind.LETTER || (key.shift == null && key.altgr == null)) {
            // Libellé centré, réduit s'il est trop large.
            main.typeface = if (special) Typeface.DEFAULT else Typeface.DEFAULT_BOLD
            main.textSize = if (special) min(bodyH * 0.30f, w * 0.34f) else min(bodyH * 0.40f, w * 0.50f)
            val maxW = w - 8 * d
            val tw = main.measureText(key.label)
            if (tw > maxW) main.textSize *= maxW / tw
            val y = bodyH / 2 - (main.descent() + main.ascent()) / 2
            canvas.drawText(key.label, w / 2, y, main)
            if (key.kind == Key.Kind.LETTER && key.altgr != null) drawAltGr(canvas, w, bodyH, ink)
            return
        }
        // Touche à plusieurs caractères : comme sur un clavier AZERTY imprimé.
        main.typeface = Typeface.DEFAULT_BOLD
        main.textSize = min(bodyH * 0.36f, w * 0.40f)
        canvas.drawText(key.label, w * 0.36f, bodyH * 0.82f, main)
        key.shift?.let {
            small.color = if (ink == Color.WHITE) ink else Color.parseColor("#3D4E5B")
            small.textSize = min(bodyH * 0.28f, w * 0.30f)
            small.typeface = Typeface.DEFAULT_BOLD
            small.textAlign = Paint.Align.LEFT
            canvas.drawText(it, 6 * d, bodyH * 0.36f, small)
        }
        drawAltGr(canvas, w, bodyH, ink)
    }

    private fun drawAltGr(canvas: Canvas, w: Float, h: Float, ink: Int) {
        val t = key.altgr ?: return
        small.color = if (ink == Color.WHITE) ink else Color.parseColor("#B5701C")
        small.textSize = min(h * 0.26f, w * 0.32f)
        small.typeface = Typeface.DEFAULT
        small.textAlign = Paint.Align.RIGHT
        canvas.drawText(t, w - 6 * d, h * 0.86f, small)
    }
}
