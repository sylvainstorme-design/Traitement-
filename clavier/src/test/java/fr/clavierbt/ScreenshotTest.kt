package fr.clavierbt

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.Button
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Construit l'écran comme sur une tablette et l'enregistre en image dans build/ecrans. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {

    private fun open(): MainActivity {
        val app = RuntimeEnvironment.getApplication() as Application
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        val bt = (app.getSystemService(android.content.Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter
        shadowOf(bt).setEnabled(true)
        val ctl = Robolectric.buildActivity(MainActivity::class.java)
        // Pas de fenêtre d'aide pour la capture.
        ctl.get().getPreferences(0).edit().putBoolean("firstRun", false).putBoolean("mouse", false).commit()
        val a = ctl.setup().get()
        // Simule « connecté » pour voir la barre d'état verte.
        Hid::class.java.getDeclaredField("state").apply { isAccessible = true }.set(Hid, Hid.State.CONNECTED)
        Hid.onChange?.invoke()
        shadowOf(Looper.getMainLooper()).idle()
        return a
    }

    private fun save(a: MainActivity, name: String) {
        val root = a.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(a.resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(a.resources.displayMetrics.heightPixels, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        val dir = File("build/ecrans").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun findButton(v: View, label: String): Button? {
        if (v is Button && v.text == label) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) findButton(v.getChildAt(i), label)?.let { return it }
        return null
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi", sdk = [34])
    fun tabletteEnPaysage() {
        val a = open()
        save(a, "clavier-paysage")
        findButton(a.window.decorView, "Souris")!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        save(a, "souris-paysage")
        assertEquals("Clavier", findButton(a.window.decorView, "Clavier")?.text)
        findButton(a.window.decorView, "Clavier")!!.performClick()
    }

    private fun findKey(v: View, label: String): KeyView? {
        if (v is KeyView && v.key.label == label) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) findKey(v.getChildAt(i), label)?.let { return it }
        return null
    }

    private fun tap(v: View) {
        val t = android.os.SystemClock.uptimeMillis()
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 5f, 5f, 0))
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, 5f, 5f, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi", sdk = [34])
    fun chiffresEnCouleurAvecMaj() {
        val a = open()
        val maj = findKey(a.window.decorView, "Maj ⇧")!!
        tap(maj)
        assertEquals(KeyView.Layer.SHIFT, findKey(a.window.decorView, "&")!!.layer)
        save(a, "clavier-maj")
        tap(maj); tap(maj) // verrouillée puis relâchée
        assertEquals(KeyView.Layer.BASE, findKey(a.window.decorView, "&")!!.layer)
        tap(findKey(a.window.decorView, "AltGr")!!)
        assertEquals(KeyView.Layer.ALTGR, findKey(a.window.decorView, "à")!!.layer)
        save(a, "clavier-altgr")
    }

    @Test @Config(qualifiers = "w800dp-h1280dp-port-mdpi", sdk = [34])
    fun tabletteEnPortrait() {
        save(open(), "clavier-portrait")
    }
}
