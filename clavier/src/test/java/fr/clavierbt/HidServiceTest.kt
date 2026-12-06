package fr.clavierbt

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Le service doit passer au premier plan avec une notification, sinon Android coupe le mode clavier. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HidServiceTest {

    @Test fun demarreAuPremierPlanAvecNotification() {
        val app = RuntimeEnvironment.getApplication() as Application
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        val service = Robolectric.buildService(HidService::class.java).create().startCommand(0, 1).get()
        val shadow = shadowOf(service)
        assertNotNull(shadow.lastForegroundNotification)
        assertTrue(!shadow.isForegroundStopped)
        assertEquals("Clavier BT", shadow.lastForegroundNotification.extras.getString("android.title"))
        val nm = app.getSystemService(NotificationManager::class.java)
        assertNotNull(nm.getNotificationChannel("clavier"))
    }
}
