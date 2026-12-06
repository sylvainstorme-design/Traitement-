package fr.clavierbt

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Service « au premier plan » : sans lui, Android retire le mode clavier dès que
 * l'application passe en arrière-plan (écran éteint, autre application...), ce qui coupe la connexion.
 * Une notification permanente indique l'état et permet d'arrêter.
 */
@SuppressLint("MissingPermission")
class HidService : Service() {

    companion object {
        private const val CHANNEL = "clavier"
        private const val NOTIF_ID = 1
        private const val ACTION_STOP = "fr.clavierbt.STOP"

        fun start(ctx: Context) {
            try {
                ctx.startForegroundService(Intent(ctx, HidService::class.java))
            } catch (_: Exception) {
                // Démarrage refusé (rare) : le clavier marche quand même tant que l'application est affichée.
                Hid.start(ctx)
            }
        }

        /** Arrête tout : service, mode clavier et connexion. */
        fun stopAll(ctx: Context) {
            Hid.stop()
            ctx.stopService(Intent(ctx, HidService::class.java))
        }
    }

    private val listener: () -> Unit = { updateNotification() }

    /** Bluetooth rallumé : on redevient clavier tout seul. */
    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> Hid.start(this@HidService)
                BluetoothAdapter.STATE_OFF -> Hid.stop()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Connexion au PC", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Garde la tablette connectée au PC comme clavier"
                setShowBadge(false)
            }
        )
        Hid.listeners.add(listener)
        val f = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(btReceiver, f, RECEIVER_NOT_EXPORTED)
        else registerReceiver(btReceiver, f)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopAll(this)
            return START_NOT_STICKY
        }
        val n = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (_: Exception) {
            // Pas autorisé à passer au premier plan : on continue sans.
        }
        Hid.start(this)
        return START_STICKY
    }

    override fun onDestroy() {
        Hid.listeners.remove(listener)
        unregisterReceiver(btReceiver)
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, HidService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = when (Hid.state) {
            Hid.State.CONNECTED -> "Connecté à ${try { Hid.host?.name } catch (_: Exception) { null } ?: "l'ordinateur"}"
            Hid.State.CONNECTING -> "Connexion…"
            Hid.State.RECONNECTING -> "Connexion perdue — nouvel essai…"
            Hid.State.READY -> "Prêt, en attente du PC"
            else -> "En attente du Bluetooth"
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Clavier BT")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Arrêter", stop).build())
            .build()
    }

    private fun updateNotification() {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())
        } catch (_: Exception) {}
    }
}
