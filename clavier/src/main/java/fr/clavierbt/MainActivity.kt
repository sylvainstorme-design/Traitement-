package fr.clavierbt

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

@SuppressLint("MissingPermission", "ClickableViewAccessibility")
class MainActivity : Activity() {

    private val ink = Color.parseColor("#14212B")
    private val accent = Color.parseColor("#1F6F8B")

    private lateinit var statusDot: View
    private lateinit var statusText: TextView
    private lateinit var capsText: TextView
    private lateinit var input: EditText
    private lateinit var keyboardPane: View
    private lateinit var mousePane: View
    private lateinit var modeButton: Button
    private val keyViews = ArrayList<KeyView>()

    /** État de chaque touche spéciale : relâchée, active pour la prochaine touche, verrouillée, tenue. */
    private enum class Mod { OFF, ONCE, LOCK, HELD }
    private val modState = HashMap<Int, Mod>()
    private val usedWhileHeld = HashSet<Int>()
    private var lastWarn = 0L

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> HidService.start(this@MainActivity)
                BluetoothAdapter.STATE_OFF -> Hid.stop()
            }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(build())
        Hid.onChange = { refreshStatus() }
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(btReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(btReceiver, filter)
        refreshStatus()
        if (hasPermissions()) ensureBluetooth() else askPermissions()
        if (getPreferences(MODE_PRIVATE).getBoolean("firstRun", true)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("firstRun", false).apply()
            showHelp()
        }
    }

    override fun onDestroy() {
        unregisterReceiver(btReceiver)
        Hid.onChange = null
        // On ne coupe pas la connexion : le service la garde. « Arrêter » dans la notification pour tout couper.
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        // Retour dans l'application : on vérifie que le mode clavier est toujours actif.
        if (hasPermissions() && Hid.adapter(this)?.isEnabled == true) HidService.start(this)
        refreshStatus()
    }

    override fun onPause() {
        super.onPause()
        Hid.releaseAll()
        modState.clear(); usedWhileHeld.clear(); refreshKeys()
    }

    /** « Retour » met l'application de côté sans couper la connexion. */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }

    // ---------- Autorisations et Bluetooth ----------

    private val neededPermissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        else emptyArray()

    private fun hasPermissions() =
        neededPermissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun askPermissions() = requestPermissions(
        if (Build.VERSION.SDK_INT >= 33) neededPermissions + Manifest.permission.POST_NOTIFICATIONS
        else neededPermissions, 1
    )

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (hasPermissions()) ensureBluetooth() else refreshStatus()
    }

    private fun ensureBluetooth() {
        val a = Hid.adapter(this)
        if (a == null) { refreshStatus(); return }
        if (!a.isEnabled) {
            startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), 2)
        } else {
            HidService.start(this)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == 2 && Hid.adapter(this)?.isEnabled == true) HidService.start(this)
        refreshStatus()
    }

    // ---------- Construction de l'écran ----------

    private fun rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        stroke?.let { setStroke(dp(1), it) }
    }

    private fun barButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; textSize = 15f; isAllCaps = false
        setTextColor(Color.WHITE)
        background = rounded(Color.parseColor("#2C3E4C"), 10)
        setPadding(dp(16), 0, dp(16), 0)
        minHeight = 0; minimumHeight = 0
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(40))
            .apply { marginStart = dp(8) }
    }

    private fun build(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E6EBEF"))
            isFocusableInTouchMode = true // évite que le clavier de la tablette s'ouvre tout seul
        }

        // Barre d'état
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ink)
            setPadding(dp(14), dp(8), dp(10), dp(8))
        }
        statusDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginEnd = dp(10) }
        }
        statusText = TextView(this).apply {
            textSize = 17f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        capsText = TextView(this).apply {
            text = "VERR. MAJ"; textSize = 13f; setTextColor(ink); typeface = Typeface.DEFAULT_BOLD
            background = rounded(Color.parseColor("#E9A23B"), 6)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            visibility = View.GONE
        }
        bar.addView(statusDot); bar.addView(statusText); bar.addView(capsText)
        modeButton = barButton("Souris") { setMouseMode(!mouseMode) }
        bar.addView(modeButton)
        bar.addView(barButton("⟳ Reconnecter") { refreshConnection() })
        bar.addView(barButton("Ordinateur…") { showDevices() })
        bar.addView(barButton("Aide") { showHelp() })
        root.addView(bar)

        // Zone de texte : écrire ou dicter avec le clavier de la tablette, puis envoyer d'un coup.
        val textRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(4))
        }
        input = EditText(this).apply {
            hint = "Écrire ou dicter un texte ici, puis « Envoyer »"
            textSize = 16f; setTextColor(ink)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 3
            background = rounded(Color.WHITE, 10, Color.parseColor("#C5D0D8"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val send = Button(this).apply {
            text = "Envoyer"; textSize = 16f; isAllCaps = false
            setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
            background = rounded(accent, 10)
            setPadding(dp(20), 0, dp(20), 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(46))
                .apply { marginStart = dp(8) }
            setOnClickListener { sendText() }
        }
        textRow.addView(input); textRow.addView(send)
        root.addView(textRow)

        // Raccourcis
        val shortcuts = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(4), dp(8), dp(6))
        }
        fun chip(label: String, action: () -> Unit) = shortcuts.addView(TextView(this).apply {
            text = label; textSize = 14f; setTextColor(accent); typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = rounded(Color.WHITE, 18, Color.parseColor("#C5D0D8"))
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) }
            setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (checkConnected()) action()
            }
        })
        fun combo(label: String, usage: Int, mods: Int) = chip(label) { Hid.type(listOf(Stroke(usage, mods))) }
        combo("Copier", 0x06, Hid.L_CTRL)
        combo("Coller", 0x19, Hid.L_CTRL)
        combo("Couper", 0x1B, Hid.L_CTRL)
        combo("Annuler", 0x1A, Hid.L_CTRL)
        combo("Rétablir", 0x1C, Hid.L_CTRL)
        combo("Tout sélect.", 0x14, Hid.L_CTRL)
        combo("Enregistrer", 0x16, Hid.L_CTRL)
        combo("Rechercher", 0x09, Hid.L_CTRL)
        combo("Démarrer", 0x00, Hid.L_WIN)
        combo("Bureau", 0x07, Hid.L_WIN)
        combo("Explorateur", 0x08, Hid.L_WIN)
        combo("Alt+Tab", 0x2B, Hid.L_ALT)
        combo("Fermer (Alt+F4)", 0x3D, Hid.L_ALT)
        combo("Ctrl+Alt+Suppr", 0x4C, Hid.L_CTRL or Hid.L_ALT)
        chip("Volume −") { Hid.media(Hid.VOL_DOWN) }
        chip("Volume +") { Hid.media(Hid.VOL_UP) }
        chip("Muet") { Hid.media(Hid.MUTE) }
        chip("Lecture/Pause") { Hid.media(Hid.PLAY_PAUSE) }
        chip("Précédent") { Hid.media(Hid.PREV) }
        chip("Suivant") { Hid.media(Hid.NEXT) }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(shortcuts)
        })

        // Zone du bas : clavier et/ou pavé tactile
        val area = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val kb = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#C9D3DA"))
            setPadding(dp(4), dp(4), dp(4), dp(6))
            isMotionEventSplittingEnabled = true
        }
        Layout.rows.forEachIndexed { i, row ->
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                isMotionEventSplittingEnabled = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, if (i == 0) 0.7f else 1f
                )
            }
            for (k in row) {
                val v = KeyView(this, k)
                v.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, k.weight)
                    .apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
                v.contentDescription = k.label
                v.setOnTouchListener { view, e -> onKeyTouch(view as KeyView, e) }
                keyViews.add(v)
                line.addView(v)
            }
            kb.addView(line)
        }
        keyboardPane = kb
        mousePane = buildMousePane()
        area.addView(mousePane); area.addView(kb)
        root.addView(area)
        setMouseMode(getPreferences(MODE_PRIVATE).getBoolean("mouse", false))
        return root
    }

    private fun buildMousePane(): View {
        val pane = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#C9D3DA"))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            isMotionEventSplittingEnabled = true
        }
        val pad = TouchpadView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            speed = getPreferences(MODE_PRIVATE).getFloat("speed", 1f)
            setOnTouchListener { _, e ->
                // Prévenir si rien n'est connecté, sans bloquer le geste.
                if (e.actionMasked == MotionEvent.ACTION_DOWN) checkConnected()
                false
            }
        }
        pane.addView(pad)

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            isMotionEventSplittingEnabled = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72))
                .apply { topMargin = dp(8) }
        }
        // Boutons à tenir : on peut garder « Clic gauche » enfoncé et déplacer avec un autre doigt.
        fun mouseKey(label: String, bit: Int, weight: Float) = buttons.addView(
            KeyView(this, Key(label, kind = Key.Kind.ACTION)).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight)
                    .apply { setMargins(dp(3), 0, dp(3), 0) }
                contentDescription = label
                setOnTouchListener { v, e ->
                    val k = v as KeyView
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            if (checkConnected()) { k.pressedNow = true; Hid.mouseButton(bit, true) }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (k.pressedNow) {
                            k.pressedNow = false; Hid.mouseButton(bit, false)
                        }
                    }
                    true
                }
            })
        mouseKey("Clic gauche", Hid.LEFT, 2f)
        mouseKey("Clic milieu", Hid.MIDDLE, 1f)
        mouseKey("Clic droit", Hid.RIGHT, 2f)

        val speeds = listOf(0.6f to "Lente", 1f to "Normale", 1.6f to "Rapide")
        fun speedLabel() = "Vitesse : " + (speeds.firstOrNull { it.first == pad.speed }?.second ?: "Normale")
        buttons.addView(Button(this).apply {
            text = speedLabel(); textSize = 14f; isAllCaps = false; setTextColor(accent)
            background = rounded(Color.WHITE, 7, Color.parseColor("#C5D0D8"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.3f)
                .apply { setMargins(dp(3), 0, dp(3), 0) }
            setOnClickListener {
                val i = speeds.indexOfFirst { it.first == pad.speed }
                pad.speed = speeds[(i + 1) % speeds.size].first
                getPreferences(MODE_PRIVATE).edit().putFloat("speed", pad.speed).apply()
                text = speedLabel()
            }
        })
        pane.addView(buttons)
        return pane
    }

    private var mouseMode = false

    private fun setMouseMode(on: Boolean) {
        Hid.releaseAll()
        modState.clear(); usedWhileHeld.clear(); refreshKeys()
        mouseMode = on
        getPreferences(MODE_PRIVATE).edit().putBoolean("mouse", on).apply()
        applyLayout()
    }

    /**
     * Paysage : le clavier OU le pavé tactile occupe toute la place.
     * Portrait : il y a assez de hauteur pour le pavé tactile au-dessus d'un clavier de taille normale.
     */
    private fun applyLayout() {
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val both = portrait && !mouseMode
        mousePane.visibility = if (mouseMode || both) View.VISIBLE else View.GONE
        keyboardPane.visibility = if (mouseMode) View.GONE else View.VISIBLE
        mousePane.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        keyboardPane.layoutParams = if (both)
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                dp((resources.configuration.screenWidthDp * 0.6f).toInt()))
        else LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        modeButton.text = if (mouseMode) "Clavier" else if (portrait) "Souris seule" else "Souris"
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLayout()
    }

    // ---------- Touches ----------

    private fun currentMods() = modState.filterValues { it != Mod.OFF }.keys.fold(0) { acc, b -> acc or b }

    private fun onKeyTouch(v: KeyView, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (!checkConnected()) return true
                v.pressedNow = true
                keyDown(v.key)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!v.pressedNow) return true
                v.pressedNow = false
                keyUp(v.key)
            }
        }
        return true
    }

    private fun keyDown(k: Key) {
        if (k.kind == Key.Kind.MOD) {
            val bit = k.mod
            modState[bit] = when (modState[bit] ?: Mod.OFF) {
                Mod.OFF -> { usedWhileHeld.remove(bit); Mod.HELD }
                Mod.ONCE -> Mod.LOCK
                Mod.LOCK, Mod.HELD -> Mod.OFF
            }
            Hid.setMods(currentMods())
        } else {
            Hid.press(k.usage, currentMods())
            modState.filterValues { it == Mod.HELD }.keys.forEach { usedWhileHeld.add(it) }
        }
        refreshKeys()
    }

    private fun keyUp(k: Key) {
        if (k.kind == Key.Kind.MOD) {
            val bit = k.mod
            if (modState[bit] == Mod.HELD) {
                // Tenue pendant une autre touche : on la relâche. Simple appui : active pour la touche suivante.
                modState[bit] = if (bit in usedWhileHeld) Mod.OFF else Mod.ONCE
            }
            Hid.setMods(currentMods())
        } else {
            for ((bit, s) in modState.entries.toList()) if (s == Mod.ONCE) modState[bit] = Mod.OFF
            Hid.release(k.usage, currentMods())
        }
        refreshKeys()
    }

    private fun refreshKeys() {
        // Couche active : AltGr, ou Maj (Verr. Maj du PC inverse Maj, comme sur un vrai clavier français).
        val altgr = (modState[Hid.R_ALT] ?: Mod.OFF) != Mod.OFF
        val shift = ((modState[Hid.L_SHIFT] ?: Mod.OFF) != Mod.OFF) != Hid.capsLock
        val layer = when {
            altgr -> KeyView.Layer.ALTGR
            shift -> KeyView.Layer.SHIFT
            else -> KeyView.Layer.BASE
        }
        for (v in keyViews) {
            v.layer = layer
            if (v.key.kind != Key.Kind.MOD) continue
            v.look = when (modState[v.key.mod]) {
                Mod.ONCE, Mod.HELD -> KeyView.Look.ONCE
                Mod.LOCK -> KeyView.Look.LOCK
                else -> KeyView.Look.NORMAL
            }
        }
    }

    private fun checkConnected(): Boolean {
        if (Hid.state == Hid.State.CONNECTED) return true
        // Comme un vrai clavier : appuyer sur une touche relance la connexion au dernier PC.
        Hid.reconnectNow()
        val now = System.currentTimeMillis()
        if (now - lastWarn > 2500) {
            lastWarn = now
            val msg = if (Hid.state == Hid.State.RECONNECTING) "Reconnexion au PC en cours…"
                else "Pas encore connecté à un ordinateur : touchez « Ordinateur… »"
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
        return false
    }

    private fun sendText() {
        val text = input.text.toString()
        if (text.isEmpty() || !checkConnected()) return
        val (strokes, skipped) = Layout.strokesFor(text)
        Hid.type(strokes)
        input.setText("")
        input.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
        if (skipped > 0) {
            Toast.makeText(this, "$skipped caractère(s) impossible(s) à taper ont été ignorés.", Toast.LENGTH_LONG).show()
        }
    }

    // ---------- État et fenêtres ----------

    private fun refreshStatus() {
        val adapter = Hid.adapter(this)
        val (color, msg) = when {
            adapter == null -> "#D9534F" to "Cette tablette n'a pas de Bluetooth"
            !hasPermissions() -> "#D9534F" to "Autorisation « Appareils à proximité » nécessaire"
            !adapter.isEnabled -> "#D9534F" to "Bluetooth éteint"
            else -> when (Hid.state) {
                Hid.State.CONNECTED -> "#3FB96B" to "Connecté à ${Hid.host?.name ?: "l'ordinateur"}"
                Hid.State.CONNECTING -> "#E9A23B" to "Connexion…"
                Hid.State.RECONNECTING -> "#E9A23B" to "Connexion perdue — reconnexion automatique…"
                Hid.State.READY -> "#E9A23B" to "Prêt — touchez « Ordinateur… » pour vous connecter"
                Hid.State.STARTING -> "#E9A23B" to "Préparation…"
                Hid.State.NO_PERMISSION -> "#D9534F" to "Autorisation Bluetooth refusée"
                Hid.State.FAILED -> "#D9534F" to "Mode clavier refusé par la tablette (voir Aide)"
                Hid.State.OFF -> "#8A99A6" to "Arrêté"
            }
        }
        statusDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(Color.parseColor(color))
        }
        statusText.text = msg
        capsText.visibility = if (Hid.state == Hid.State.CONNECTED && Hid.capsLock) View.VISIBLE else View.GONE
        refreshKeys()
    }

    /** Coupe et relance tout : mode clavier et connexion au dernier PC. */
    private fun refreshConnection() {
        if (!hasPermissions()) { showDevices(); return }
        if (Hid.adapter(this)?.isEnabled != true) { ensureBluetooth(); return }
        Toast.makeText(this, "Reconnexion au PC…", Toast.LENGTH_SHORT).show()
        Hid.refresh(this)
    }

    private fun showDevices() {
        if (!hasPermissions()) {
            AlertDialog.Builder(this)
                .setMessage("L'application a besoin de l'autorisation « Appareils à proximité » pour utiliser le Bluetooth.")
                .setPositiveButton("Autoriser") { _, _ ->
                    if (shouldShowRequestPermissionRationale(neededPermissions[0])) {
                        askPermissions()
                    } else {
                        // Refusée définitivement : il faut passer par les réglages d'Android.
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                    }
                }
                .setNegativeButton("Annuler", null).show()
            return
        }
        val adapter = Hid.adapter(this) ?: return
        if (!adapter.isEnabled) { ensureBluetooth(); return }
        HidService.start(this)

        val devices: List<BluetoothDevice> = (adapter.bondedDevices ?: emptySet()).sortedWith(
            compareBy<BluetoothDevice> {
                if (it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER) 0 else 1
            }.thenBy { it.name ?: "" }
        )
        val names = devices.map { d ->
            val pc = d.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER
            val connected = Hid.host?.address == d.address
            (if (pc) "💻 " else "• ") + (d.name ?: d.address) + (if (connected) "   ✓ connecté" else "")
        }.toTypedArray()

        val b = AlertDialog.Builder(this)
            .setTitle(if (devices.isEmpty()) "Aucun ordinateur associé" else "Choisir l'ordinateur")
            .setPositiveButton("Associer un nouveau PC") { _, _ -> pairNew() }
            .setNeutralButton("Fermer", null)
        if (devices.isEmpty()) {
            b.setMessage("Touchez « Associer un nouveau PC » et suivez les étapes.")
        } else {
            b.setItems(names) { _, i -> Hid.connect(devices[i]) }
        }
        if (Hid.state == Hid.State.CONNECTED) b.setNegativeButton("Déconnecter") { _, _ -> Hid.disconnect() }
        b.show()
    }

    private fun pairNew() {
        HidService.start(this)
        try {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180))
        } catch (_: Exception) {}
        val name = Hid.adapter(this)?.name ?: "la tablette"
        AlertDialog.Builder(this)
            .setTitle("Associer un nouveau PC")
            .setMessage(
                "La tablette est visible pendant 3 minutes sous le nom « $name ».\n\n" +
                "Sur le PC Windows :\n" +
                "1. Ouvrez Paramètres › Bluetooth et appareils.\n" +
                "2. Cliquez sur « Ajouter un appareil », puis « Bluetooth ».\n" +
                "3. Choisissez « $name » dans la liste.\n" +
                "4. Si un code s'affiche, vérifiez qu'il est le même sur les deux écrans et acceptez des deux côtés.\n\n" +
                "Le voyant en haut passe au vert quand c'est connecté.\n\n" +
                "Si la tablette était déjà associée à ce PC avant d'installer cette application, " +
                "supprimez-la d'abord dans le Bluetooth du PC, puis refaites l'association."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showHelp() {
        AlertDialog.Builder(this)
            .setTitle("Utiliser la tablette comme clavier")
            .setMessage(
                "PREMIÈRE FOIS\n" +
                "Touchez « Ordinateur… » puis « Associer un nouveau PC », et suivez les étapes sur le PC.\n\n" +
                "ENSUITE\n" +
                "Ouvrez simplement l'application : elle se reconnecte toute seule au dernier PC. " +
                "Sinon, « Ordinateur… » puis touchez le nom du PC.\n\n" +
                "LE CLAVIER\n" +
                "• Il est en AZERTY : le PC doit être réglé sur le clavier « Français ».\n" +
                "• Maj, Ctrl, Alt, AltGr, Win : un appui les active pour la touche suivante, " +
                "deux appuis les verrouillent, un troisième les relâche. Vous pouvez aussi les tenir avec un doigt.\n" +
                "• Caractères orange : touche AltGr (par ex. AltGr + à = @, AltGr + E = €).\n" +
                "• Laissez le doigt sur une touche pour la répéter.\n\n" +
                "SOURIS\n" +
                "Tablette en hauteur : le pavé tactile est au-dessus du clavier. En largeur : " +
                "le bouton « Souris » remplace le clavier par un pavé tactile : un doigt déplace, " +
                "toucher = clic, deux doigts = défiler, toucher à deux doigts = clic droit, " +
                "toucher deux fois et garder le doigt = glisser-déposer. « Clavier » pour revenir.\n\n" +
                "ZONE DE TEXTE\n" +
                "Écrivez ou dictez (micro du clavier de la tablette) un texte, puis « Envoyer » : il est tapé sur le PC.\n\n" +
                "EN CAS DE PROBLÈME\n" +
                "• La connexion se coupe : l'application se reconnecte toute seule, et toucher une touche relance aussi la connexion. " +
                "Laissez la notification « Clavier BT » active : c'est elle qui garde la connexion quand l'écran s'éteint. " +
                "Sur le PC, ouvrez le Gestionnaire de périphériques › Bluetooth › votre adaptateur › Propriétés › Gestion de l'alimentation " +
                "et décochez « Autoriser l'ordinateur à éteindre ce périphérique pour économiser l'énergie ».\n" +
                "• Pour tout arrêter : « Arrêter » dans la notification.\n" +
                "• Rien ne s'écrit : vérifiez que le voyant est vert et que le curseur est bien dans une zone de texte sur le PC.\n" +
                "• Mauvais caractères : réglez le clavier du PC en « Français (France) ».\n" +
                "• « Mode clavier refusé par la tablette » : certaines marques désactivent cette fonction d'Android ; " +
                "redémarrez la tablette et réessayez.\n" +
                "• Il faut Android 9 ou plus récent."
            )
            .setPositiveButton("OK", null)
            .show()
    }
}
