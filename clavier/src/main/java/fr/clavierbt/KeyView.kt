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

    /** Couche active : normale, Maj (chiffres...) ou AltGr. */
    enum class Layer { BASE, SHIFT, ALTGR }

    var pressedNow = false
        set(v) { field = v; invalidate() }
    var look = Look.NORMAL
        set(v) { field = v; invalidate() }
    var layer = Layer.BASE
        set(v) { if (field != v) { field = v; invalidate() } }

    /** Caractère mis en avant dans la couche active (chiffre avec Maj, @ avec AltGr...), s'il y en a un. */
    private val highlighted: String?
        get() = when (layer) {
            Layer.SHIFT -> if (key.kind == Key.Kind.CHAR) key.shift else null
            Layer.ALTGR -> key.altgr
            Layer.BASE -> null
        }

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
            highlighted != null && layer == Layer.SHIFT -> bg = Color.parseColor("#DDEFF6")
            highlighted != null -> bg = Color.parseColor("#FBEBD3")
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
        highlighted?.let { drawHighlighted(canvas, it, w, bodyH, ink); return }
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

    /** Le caractère de la couche active en grand et en couleur, le caractère normal en petit dans le coin. */
    private fun drawHighlighted(canvas: Canvas, big: String, w: Float, h: Float, ink: Int) {
        val white = ink == Color.WHITE
        main.typeface = Typeface.DEFAULT_BOLD
        main.color = when {
            white -> Color.WHITE
            layer == Layer.SHIFT -> Color.parseColor("#1F6F8B")
            else -> Color.parseColor("#B5701C")
        }
        main.textSize = min(h * 0.46f, w * 0.52f)
        val y = h * 0.56f - (main.descent() + main.ascent()) / 2
        canvas.drawText(big, w / 2, y, main)
        small.color = if (white) Color.WHITE else Color.parseColor("#7A8A96")
        small.textSize = min(h * 0.24f, w * 0.28f)
        small.typeface = Typeface.DEFAULT
        small.textAlign = Paint.Align.LEFT
        canvas.drawText(key.base ?: key.label, 6 * d, h * 0.30f, small)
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
