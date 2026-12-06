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

    enum class State { OFF, NO_PERMISSION, STARTING, READY, CONNECTING, RECONNECTING, CONNECTED, FAILED }

    @Volatile var state = State.OFF; private set
    @Volatile var host: BluetoothDevice? = null; private set
    @Volatile var capsLock = false; private set

    /** Appelé (sur le fil principal) à chaque changement d'état : l'écran... */
    var onChange: (() -> Unit)? = null
    /** ... et la notification du service. */
    val listeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    private fun notifyChange() = main.post {
        onChange?.invoke()
        listeners.forEach { it() }
    }

    private val main = Handler(Looper.getMainLooper())
    private val sender = Executors.newSingleThreadExecutor()
    private val callbacks = Executors.newSingleThreadExecutor()
    private var appContext: Context? = null
    private var adapter: BluetoothAdapter? = null
    private var proxy: BluetoothHidDevice? = null
    private var connectTarget: BluetoothDevice? = null
    @Volatile private var registered = false
    private var stopping = false
    private var userDisconnected = false
    private var registerRetries = 0
    private var reconnectTries = 0
    private val reconnectRunnable = Runnable { reconnect() }
    private val registerRunnable = Runnable { register() }

    // État courant du clavier vu par le PC.
    private var mods = 0
    private val down = LinkedHashSet<Int>()
    @Volatile private var buttons = 0

    fun adapter(ctx: Context): BluetoothAdapter? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun set(s: State) {
        state = s
        notifyChange()
    }

    /** Déclare la tablette comme clavier. À appeler une fois Bluetooth allumé et les autorisations données. */
    fun start(ctx: Context) {
        stopping = false
        if (proxy != null) {
            // Le mode clavier a pu être retiré par Android (application passée en arrière-plan) :
            // on le redemande.
            if (!registered) register()
            else if (host == null && state == State.READY && !userDisconnected) lastHost()?.let { connect(it) }
            return
        }
        if (state == State.STARTING) return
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
                    proxy = null; host = null; registered = false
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
        main.removeCallbacks(registerRunnable)
        val p = proxy ?: return
        if (registered || stopping) return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Clavier BT", "Clavier de tablette", "Clavier BT",
            BluetoothHidDevice.SUBCLASS1_COMBO, DESCRIPTOR
        )
        val ok = try {
            p.registerApp(sdp, null, null, callbacks, hidCallback)
        } catch (e: SecurityException) {
            set(State.NO_PERMISSION); return
        }
        if (!ok) retryRegister()
    }

    /** Nouvel essai d'enregistrement quelques secondes plus tard (5 essais au plus). */
    private fun retryRegister() {
        if (stopping) return
        if (registerRetries++ < 5) {
            set(State.STARTING)
            main.postDelayed(registerRunnable, 1500L * registerRetries)
        } else {
            set(State.FAILED)
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, ok: Boolean) {
            registered = ok
            if (!ok) {
                host = null
                if (stopping) { set(State.OFF); return }
                // Retiré par Android : on se réenregistre tout de suite.
                main.post { retryRegister() }
                return
            }
            registerRetries = 0
            set(State.READY)
            // Se reconnecter tout seul au dernier PC utilisé.
            val target = connectTarget ?: pluggedDevice ?: lastHost()
            if (target != null) connect(target)
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, st: Int) {
            when (st) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device; connectTarget = null
                    userDisconnected = false; reconnectTries = 0
                    main.removeCallbacks(reconnectRunnable)
                    saveHost(device)
                    synchronized(this@Hid) { mods = 0; down.clear() }
                    set(State.CONNECTED)
                }
                BluetoothProfile.STATE_CONNECTING -> if (state != State.RECONNECTING) set(State.CONNECTING)
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host == null || host == device) {
                        host = null; connectTarget = null
                        synchronized(this@Hid) { mods = 0; down.clear() }
                        buttons = 0
                        if (proxy == null || !registered) set(State.OFF)
                        else if (userDisconnected || stopping) set(State.READY)
                        else scheduleReconnect()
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
            notifyChange()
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
        userDisconnected = false; reconnectTries = 0
        main.removeCallbacks(reconnectRunnable)
        connectTarget = device
        set(State.CONNECTING)
        if (!p.connect(device)) {
            connectTarget = null
            set(State.READY)
        }
    }

    /**
     * Connexion perdue sans qu'on l'ait demandé (PC en veille, trop loin…) :
     * on réessaie, de plus en plus espacé, pendant une dizaine de minutes.
     */
    private fun scheduleReconnect() {
        main.removeCallbacks(reconnectRunnable)
        val delays = longArrayOf(1, 2, 4, 8, 15, 30)
        if (reconnectTries >= 25 || lastHost() == null) {
            set(State.READY); return
        }
        val delay = delays[minOf(reconnectTries, delays.size - 1)] * 1000
        reconnectTries++
        set(State.RECONNECTING)
        main.postDelayed(reconnectRunnable, delay)
    }

    private fun reconnect() {
        if (host != null || stopping || userDisconnected) return
        val p = proxy ?: return
        if (!registered) { register(); scheduleReconnect(); return }
        val target = lastHost() ?: return set(State.READY)
        connectTarget = target
        if (!p.connect(target)) scheduleReconnect()
    }

    /** Appelé quand on touche une touche sans être connecté : relance la connexion tout de suite. */
    fun reconnectNow() {
        if (host != null || stopping) return
        userDisconnected = false
        reconnectTries = 0
        if (proxy == null) { appContext?.let { start(it) }; return }
        if (!registered) { register(); return }
        main.removeCallbacks(reconnectRunnable)
        set(State.RECONNECTING)
        reconnect()
    }

    fun disconnect() {
        userDisconnected = true
        main.removeCallbacks(reconnectRunnable)
        val h = host ?: return set(State.READY)
        proxy?.disconnect(h)
    }

    /** Bouton « Reconnecter » : tout couper, puis redevenir clavier et se reconnecter au dernier PC. */
    fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        stop()
        set(State.RECONNECTING)
        main.postDelayed({
            userDisconnected = false; reconnectTries = 0; registerRetries = 0
            start(app)
        }, 1200)
    }

    /** Arrête complètement (quand on quitte l'application). */
    fun stop() {
        stopping = true
        main.removeCallbacks(reconnectRunnable)
        main.removeCallbacks(registerRunnable)
        val p = proxy
        if (p != null) {
            try {
                host?.let { p.disconnect(it) }
                p.unregisterApp()
            } catch (_: Exception) {}
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, p)
        }
        proxy = null; host = null; connectTarget = null; registered = false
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
