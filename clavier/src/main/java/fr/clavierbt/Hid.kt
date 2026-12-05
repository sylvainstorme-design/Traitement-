package fr.clavierbt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Fait passer la tablette pour un clavier Bluetooth auprès du PC (profil HID d'Android 9+).
 * Toutes les touches partent d'un seul fil d'envoi, dans l'ordre.
 */
@SuppressLint("MissingPermission")
object Hid {

    const val ID_KEYBOARD = 1
    const val ID_MEDIA = 2
    const val ID_MOUSE = 3

    // Bits des touches spéciales (octet « modificateurs » du rapport clavier).
    const val L_CTRL = 0x01
    const val L_SHIFT = 0x02
    const val L_ALT = 0x04
    const val L_WIN = 0x08
    const val R_CTRL = 0x10
    const val R_ALT = 0x40 // AltGr sous Windows en français

    // Bits du rapport « multimédia ».
    const val VOL_UP = 0x01
    const val VOL_DOWN = 0x02
    const val MUTE = 0x04
    const val PLAY_PAUSE = 0x08
    const val NEXT = 0x10
    const val PREV = 0x20

    // Boutons de la souris.
    const val LEFT = 0x01
    const val RIGHT = 0x02
    const val MIDDLE = 0x04

    /** Description envoyée au PC : clavier (avec voyants), touches multimédia et souris. */
    private val DESCRIPTOR = byteArrayOf(
        // Clavier
        0x05, 0x01, 0x09, 0x06, 0xA1.toByte(), 0x01, 0x85.toByte(), ID_KEYBOARD.toByte(),
        0x05, 0x07, 0x19, 0xE0.toByte(), 0x29, 0xE7.toByte(), 0x15, 0x00, 0x25, 0x01,
        0x75, 0x01, 0x95.toByte(), 0x08, 0x81.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x08, 0x81.toByte(), 0x01,
        0x95.toByte(), 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x91.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x03, 0x91.toByte(), 0x01,
        0x95.toByte(), 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65,
        0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81.toByte(), 0x00,
        0xC0.toByte(),
        // Multimédia (volume, lecture)
        0x05, 0x0C, 0x09, 0x01, 0xA1.toByte(), 0x01, 0x85.toByte(), ID_MEDIA.toByte(),
        0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95.toByte(), 0x06,
        0x09, 0xE9.toByte(), 0x09, 0xEA.toByte(), 0x09, 0xE2.toByte(),
        0x09, 0xCD.toByte(), 0x09, 0xB5.toByte(), 0x09, 0xB6.toByte(),
        0x81.toByte(), 0x02,
        0x95.toByte(), 0x02, 0x81.toByte(), 0x01,
        0xC0.toByte(),
        // Souris : 3 boutons, déplacement X/Y et molette
        0x05, 0x01, 0x09, 0x02, 0xA1.toByte(), 0x01, 0x85.toByte(), ID_MOUSE.toByte(),
        0x09, 0x01, 0xA1.toByte(), 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01,
        0x95.toByte(), 0x03, 0x75, 0x01, 0x81.toByte(), 0x02,
        0x95.toByte(), 0x01, 0x75, 0x05, 0x81.toByte(), 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38,
        0x15, 0x81.toByte(), 0x25, 0x7F, 0x75, 0x08, 0x95.toByte(), 0x03, 0x81.toByte(), 0x06,
        0xC0.toByte(),
        0xC0.toByte(),
    )

    enum class State { OFF, NO_PERMISSION, STARTING, READY, CONNECTING, CONNECTED, FAILED }

    @Volatile var state = State.OFF; private set
    @Volatile var host: BluetoothDevice? = null; private set
    @Volatile var capsLock = false; private set

    /** Appelé (sur le fil principal) à chaque changement d'état. */
    var onChange: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val sender = Executors.newSingleThreadExecutor()
    private val callbacks = Executors.newSingleThreadExecutor()
    private var appContext: Context? = null
    private var adapter: BluetoothAdapter? = null
    private var proxy: BluetoothHidDevice? = null
    private var connectTarget: BluetoothDevice? = null

    // État courant du clavier vu par le PC.
    private var mods = 0
    private val down = LinkedHashSet<Int>()
    @Volatile private var buttons = 0

    fun adapter(ctx: Context): BluetoothAdapter? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun set(s: State) {
        state = s
        main.post { onChange?.invoke() }
    }

    /** Déclare la tablette comme clavier. À appeler une fois Bluetooth allumé et les autorisations données. */
    fun start(ctx: Context) {
        if (proxy != null || state == State.STARTING) return
        val app = ctx.applicationContext
        appContext = app
        val a = adapter(app) ?: return set(State.FAILED)
        adapter = a
        if (!a.isEnabled) return set(State.OFF)
        set(State.STARTING)
        try {
            val asked = a.getProfileProxy(app, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, p: BluetoothProfile) {
                    proxy = p as BluetoothHidDevice
                    register()
                }

                override fun onServiceDisconnected(profile: Int) {
                    proxy = null; host = null
                    set(State.OFF)
                }
            }, BluetoothProfile.HID_DEVICE)
            // Refusé tout de suite : la tablette ne propose pas le mode clavier.
            if (!asked) set(State.FAILED)
        } catch (e: SecurityException) {
            set(State.NO_PERMISSION)
        }
    }

    private fun register() {
        val p = proxy ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Clavier BT", "Clavier de tablette", "Clavier BT",
            BluetoothHidDevice.SUBCLASS1_COMBO, DESCRIPTOR
        )
        val ok = try {
            p.registerApp(sdp, null, null, callbacks, hidCallback)
        } catch (e: SecurityException) {
            set(State.NO_PERMISSION); return
        }
        if (!ok) set(State.FAILED)
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            if (!registered) {
                host = null
                set(if (state == State.STARTING) State.FAILED else State.OFF)
                return
            }
            set(State.READY)
            // Se reconnecter tout seul au dernier PC utilisé.
            val target = connectTarget ?: pluggedDevice ?: lastHost()
            if (target != null) connect(target)
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, st: Int) {
            when (st) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device; connectTarget = null
                    saveHost(device)
                    synchronized(this@Hid) { mods = 0; down.clear() }
                    set(State.CONNECTED)
                }
                BluetoothProfile.STATE_CONNECTING -> set(State.CONNECTING)
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host == null || host == device) {
                        host = null
                        set(if (proxy != null) State.READY else State.OFF)
                    }
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val p = proxy ?: return
            when (id.toInt()) {
                ID_KEYBOARD, 0 -> p.replyReport(device, type, ID_KEYBOARD.toByte(), ByteArray(8))
                ID_MEDIA -> p.replyReport(device, type, id, ByteArray(1))
                ID_MOUSE -> p.replyReport(device, type, id, ByteArray(4))
                else -> p.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
            }
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            readLeds(data)
            proxy?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
        }

        override fun onInterruptData(device: BluetoothDevice, reportId: Byte, data: ByteArray) {
            readLeds(data)
        }
    }

    /** Le PC renvoie l'état de ses voyants (Verr. Maj = bit 2). */
    private fun readLeds(data: ByteArray) {
        val leds = data.lastOrNull()?.toInt() ?: return
        val caps = leds and 0x02 != 0
        if (caps != capsLock) {
            capsLock = caps
            main.post { onChange?.invoke() }
        }
    }

    fun connect(device: BluetoothDevice) {
        val p = proxy
        if (p == null) {
            connectTarget = device
            appContext?.let { start(it) }
            return
        }
        host?.let { if (it != device) p.disconnect(it) }
        connectTarget = device
        set(State.CONNECTING)
        if (!p.connect(device)) {
            connectTarget = null
            set(State.READY)
        }
    }

    fun disconnect() {
        val h = host ?: return
        proxy?.disconnect(h)
    }

    /** Arrête complètement (quand on quitte l'application). */
    fun stop() {
        val p = proxy
        if (p != null) {
            try {
                host?.let { p.disconnect(it) }
                p.unregisterApp()
            } catch (_: Exception) {}
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, p)
        }
        proxy = null; host = null; connectTarget = null
        set(State.OFF)
    }

    // ---- Envoi des touches ----

    private fun sendNow(id: Int, data: ByteArray) {
        val p = proxy ?: return
        val h = host ?: return
        try { p.sendReport(h, id, data) } catch (_: Exception) {}
    }

    private fun keyboardReport(m: Int, keys: Collection<Int>): ByteArray {
        val r = ByteArray(8)
        r[0] = m.toByte()
        keys.take(6).forEachIndexed { i, k -> r[2 + i] = k.toByte() }
        return r
    }

    private fun current(): ByteArray = synchronized(this) { keyboardReport(mods, down.toList()) }

    /** Modifie les touches spéciales enfoncées (Maj, Ctrl...). */
    fun setMods(m: Int) {
        synchronized(this) { mods = m }
        val r = current()
        sender.execute { sendNow(ID_KEYBOARD, r) }
    }

    fun press(usage: Int, m: Int) {
        synchronized(this) { mods = m; down.remove(usage); down.add(usage) }
        val r = current()
        sender.execute { sendNow(ID_KEYBOARD, r) }
    }

    fun release(usage: Int, m: Int) {
        synchronized(this) { mods = m; down.remove(usage) }
        val r = current()
        sender.execute { sendNow(ID_KEYBOARD, r) }
    }

    /** Relâche tout (sécurité si un doigt quitte l'écran sans qu'on le voie). */
    fun releaseAll() {
        synchronized(this) { mods = 0; down.clear() }
        val hadButtons = buttons != 0
        buttons = 0
        sender.execute {
            sendNow(ID_KEYBOARD, ByteArray(8))
            if (hadButtons) sendNow(ID_MOUSE, ByteArray(4))
        }
    }

    /** Tape une suite de touches (texte ou raccourci), chaque touche enfoncée puis relâchée. */
    fun type(strokes: List<Stroke>) {
        if (strokes.isEmpty()) return
        sender.execute {
            for (s in strokes) {
                sendNow(ID_KEYBOARD, keyboardReport(s.mods, listOf(s.usage)))
                Thread.sleep(14)
                sendNow(ID_KEYBOARD, keyboardReport(0, emptyList()))
                Thread.sleep(14)
            }
            sendNow(ID_KEYBOARD, current())
        }
    }

    // ---- Souris ----

    private fun clamp(v: Int) = v.coerceIn(-127, 127).toByte()

    /** Déplace la souris (et fait défiler avec wheel), boutons tenus conservés. */
    fun mouseMove(dx: Int, dy: Int, wheel: Int = 0) {
        var x = dx; var y = dy; var w = wheel
        val b = buttons
        sender.execute {
            // Les grands mouvements sont découpés en plusieurs rapports.
            do {
                val sx = x.coerceIn(-127, 127); val sy = y.coerceIn(-127, 127); val sw = w.coerceIn(-127, 127)
                sendNow(ID_MOUSE, byteArrayOf(b.toByte(), clamp(sx), clamp(sy), clamp(sw)))
                x -= sx; y -= sy; w -= sw
            } while (x != 0 || y != 0 || w != 0)
        }
    }

    fun mouseButton(bit: Int, pressed: Boolean) {
        buttons = if (pressed) buttons or bit else buttons and bit.inv()
        val b = buttons
        sender.execute { sendNow(ID_MOUSE, byteArrayOf(b.toByte(), 0, 0, 0)) }
    }

    fun click(bit: Int) {
        val b = buttons
        sender.execute {
            sendNow(ID_MOUSE, byteArrayOf((b or bit).toByte(), 0, 0, 0))
            Thread.sleep(30)
            sendNow(ID_MOUSE, byteArrayOf(b.toByte(), 0, 0, 0))
        }
    }

    fun media(bit: Int) {
        sender.execute {
            sendNow(ID_MEDIA, byteArrayOf(bit.toByte()))
            Thread.sleep(40)
            sendNow(ID_MEDIA, byteArrayOf(0))
        }
    }

    // ---- Dernier PC utilisé ----

    private fun prefs() = appContext?.getSharedPreferences("clavier", Context.MODE_PRIVATE)

    private fun saveHost(d: BluetoothDevice) {
        prefs()?.edit()?.putString("host", d.address)?.apply()
    }

    private fun lastHost(): BluetoothDevice? {
        val addr = prefs()?.getString("host", null) ?: return null
        val a = adapter ?: return null
        return a.bondedDevices?.firstOrNull { it.address == addr }
    }
}

/** Une touche à taper, avec ses touches spéciales. */
data class Stroke(val usage: Int, val mods: Int = 0)
