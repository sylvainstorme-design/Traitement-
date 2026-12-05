package fr.clavierbt

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Pavé tactile, comme celui d'un PC portable :
 * - un doigt glisse : la souris bouge ;
 * - toucher brièvement : clic gauche ; deux doigts : clic droit ;
 * - deux doigts qui glissent : défilement ;
 * - toucher deux fois et garder le doigt : glisser-déposer.
 */
class TouchpadView(ctx: Context) : View(ctx) {

    /** Vitesse du curseur (1 = normale). */
    var speed = 1f

    private val d = resources.displayMetrics.density
    private val slop = 8 * d
    private val tapTime = 220L
    private val doubleTapGap = 280L

    private var downTime = 0L
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var activeId = -1
    private var moved = false
    private var maxPointers = 0
    private var lastTapUp = 0L
    private var dragging = false
    private var restX = 0f
    private var restY = 0f
    private var scrollRest = 0f
    private var lastScrollY = 0f

    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2C3E4C") }
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8FA3B2"); textAlign = Paint.Align.CENTER; textSize = 16 * d
    }
    private val dragPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E9A23B"); style = Paint.Style.STROKE; strokeWidth = 4 * d
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, 14 * d, 14 * d, bg)
        if (dragging) {
            rect.inset(2 * d, 2 * d)
            canvas.drawRoundRect(rect, 12 * d, 12 * d, dragPaint)
        }
        val lines = listOf(
            "Un doigt : déplacer la souris  ·  Toucher : clic",
            "Deux doigts : défiler  ·  Toucher à deux doigts : clic droit",
            "Toucher deux fois et garder le doigt : glisser-déposer",
        )
        val lh = hint.textSize * 1.6f
        var y = height / 2f - lh * (lines.size - 1) / 2 + hint.textSize / 3
        for (l in lines) { canvas.drawText(l, width / 2f, y, hint); y += lh }
    }

    private fun avgY(e: MotionEvent): Float {
        var s = 0f
        for (i in 0 until e.pointerCount) s += e.getY(i)
        return s / e.pointerCount
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downTime = e.eventTime
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y
                activeId = e.getPointerId(0)
                moved = false; maxPointers = 1
                restX = 0f; restY = 0f
                // Deuxième toucher juste après un clic : on commence un glisser-déposer.
                if (downTime - lastTapUp < doubleTapGap) {
                    dragging = true
                    Hid.mouseButton(Hid.LEFT, true)
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointers = maxOf(maxPointers, e.pointerCount)
                lastScrollY = avgY(e); scrollRest = 0f
            }
            MotionEvent.ACTION_POINTER_UP -> {
                // Le doigt qui guidait est parti : on suit un autre, sans saut du curseur.
                val i = e.actionIndex
                if (e.getPointerId(i) == activeId) {
                    val other = if (i == 0) 1 else 0
                    activeId = e.getPointerId(other)
                    lastX = e.getX(other); lastY = e.getY(other)
                }
                lastScrollY = avgY(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val y = avgY(e)
                    if (abs(y - downY) > slop || moved) moved = true
                    // Défilement « naturel » : les doigts poussent la page.
                    scrollRest += (y - lastScrollY) / (22 * d)
                    lastScrollY = y
                    val steps = scrollRest.toInt()
                    if (steps != 0) {
                        scrollRest -= steps
                        Hid.mouseMove(0, 0, steps)
                    }
                    val i = e.findPointerIndex(activeId)
                    if (i >= 0) { lastX = e.getX(i); lastY = e.getY(i) }
                    return true
                }
                val i = e.findPointerIndex(activeId).takeIf { it >= 0 } ?: return true
                val x = e.getX(i); val y = e.getY(i)
                if (!moved && hypot(x - downX, y - downY) > slop) moved = true
                if (moved) {
                    // Accélération : un geste rapide va plus loin, un geste lent reste précis.
                    val dx = (x - lastX) / d
                    val dy = (y - lastY) / d
                    val v = hypot(dx, dy)
                    val gain = speed * (0.9f + min(2.6f, v / 7f))
                    restX += dx * gain; restY += dy * gain
                    val ox = restX.toInt(); val oy = restY.toInt()
                    if (ox != 0 || oy != 0) {
                        restX -= ox; restY -= oy
                        Hid.mouseMove(ox, oy)
                    }
                }
                lastX = x; lastY = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val quick = e.eventTime - downTime < tapTime && !moved
                if (dragging) {
                    dragging = false
                    // Relâcher : sans avoir glissé, cela forme simplement un double-clic.
                    Hid.mouseButton(Hid.LEFT, false)
                    lastTapUp = 0L
                    invalidate()
                } else if (quick && e.actionMasked == MotionEvent.ACTION_UP) {
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (maxPointers >= 2) {
                        Hid.click(Hid.RIGHT); lastTapUp = 0L
                    } else {
                        Hid.click(Hid.LEFT); lastTapUp = e.eventTime
                    }
                } else {
                    lastTapUp = 0L
                }
                activeId = -1
            }
        }
        return true
    }
}
