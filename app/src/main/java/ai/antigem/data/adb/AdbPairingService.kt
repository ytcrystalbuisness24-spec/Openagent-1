package ai.antigem.data.adb

import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat

/**
 * Keeps the process and the pairing notification alive while the user is in Developer options;
 * the code typed into the notification's reply box comes back here as [ACTION_CODE].
 */
class AdbPairingService : Service() {
    private var attemptId: String? = null
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val id = intent?.getStringExtra(EXTRA_ATTEMPT)
        if (intent?.action == ACTION_START && id != null) {
            val notification = IntentCompat.getParcelableExtra(intent, EXTRA_NOTIFICATION, Notification::class.java)
                ?: AdbConnectManager.pairingNotification(this, id)
            try {
                ServiceCompat.startForeground(
                    this,
                    AdbConnectManager.PAIRING_NOTIFICATION_ID,
                    notification,
                    if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
                )
            } catch (e: RuntimeException) {
                AdbConnectManager.pairingServiceStartFailed(id, e)
                stopSelfResult(startId)
                return START_NOT_STICKY
            }
            if (AdbConnectManager.attachPairingService(id) { stopSelfResult(lastStartId) }) {
                attemptId = id
            } else {
                stopSelfResult(startId)
            }
        } else if (id == attemptId && AdbConnectManager.isPairingAttempt(id)) {
            when (intent?.action) {
                ACTION_STOP -> AdbConnectManager.stopPairing()
                ACTION_CODE -> RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(AdbConnectManager.KEY_PAIRING_CODE)
                    ?.let { AdbConnectManager.submitPairingCode(it.toString()) }
            }
        } else if (!AdbConnectManager.isPairingAttempt(attemptId)) {
            stopSelfResult(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        attemptId?.let(AdbConnectManager::pairingServiceDestroyed)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "ai.antigem.adb.START_PAIRING"
        const val ACTION_STOP = "ai.antigem.adb.STOP_PAIRING"
        const val ACTION_CODE = "ai.antigem.adb.PAIRING_CODE"
        const val EXTRA_ATTEMPT = "attempt"
        const val EXTRA_NOTIFICATION = "notification"
    }
}
