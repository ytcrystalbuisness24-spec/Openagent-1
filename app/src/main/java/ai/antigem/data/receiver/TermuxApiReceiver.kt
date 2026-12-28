package ai.antigem.data.receiver

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import ai.antigem.R
import java.io.File
import java.io.FileOutputStream
import java.net.Socket
import java.util.Locale
import ai.antigem.i18n.L

class TermuxApiReceiver : BroadcastReceiver() {

    companion object {
        /**
         * The termux-api methods handled in [onReceive] (the names the termux-* commands send). The dispatcher script
         * (LocalEnvironmentManager.ensureTermuxApiDispatcher) sends only these here: keep both in step.
         */
        val BUILT_IN_METHODS = listOf(
            "Toast", "Vibrate", "Clipboard", "Torch", "TextToSpeech", "Notification", "NotificationRemove",
            "Volume", "BatteryStatus", "AudioInfo", "Brightness", "Sensor", "WifiConnectionInfo",
            "TelephonyDeviceInfo", "Location", "Share", "Download", "Wallpaper"
        )

        private const val TAG = "TermuxApiReceiver"
        private const val API_NOTIFICATION_CHANNEL_ID = "antigem_termux_api_notifications"
        private var ttsInstance: TextToSpeech? = null
        private var ttsReady = false
        // the latest text sent while the engine is still starting (QUEUE_FLUSH: a newer text replaces it)
        private var ttsPendingText: String? = null
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val apiMethod = intent.getStringExtra("api_method")
            ?: intent.getStringExtra("method")
            ?: intent.action?.substringAfterLast('.')
            ?: return

        Log.d(TAG, "Termux:API call received: $apiMethod")

        when (apiMethod.lowercase()) {
            "toast" -> handleToast(context, intent)
            "vibrate" -> handleVibrate(context, intent)
            "clipboard" -> {
                val isSet = intent.getBooleanExtra("set", false) || intent.hasExtra("text") || intent.hasExtra("clip")
                if (isSet) {
                    handleClipboardSet(context, intent)
                } else {
                    handleClipboardGet(context, intent)
                }
            }
            "clipboardset", "clipboard-set" -> handleClipboardSet(context, intent)
            "clipboardget", "clipboard-get" -> handleClipboardGet(context, intent)
            "torch" -> handleTorch(context, intent)
            "tts", "texttospeech", "tts-speak" -> handleTts(context, intent)
            "notification" -> handleNotification(context, intent)
            "notification-remove", "notificationremove" -> handleNotificationRemove(context, intent)
            "volume" -> handleVolume(context, intent)
            "batterystatus", "battery-status" -> handleBatteryStatus(context, intent)
            "audioinfo", "audio-info" -> handleAudioInfo(context, intent)
            "brightness" -> handleBrightness(context, intent)
            "sensor" -> handleSensor(context, intent)
            "wificonnectioninfo", "wifi-connectioninfo" -> handleWifiConnectionInfo(context, intent)
            "telephonydeviceinfo", "telephony-deviceinfo" -> handleTelephonyDeviceInfo(context, intent)
            "location" -> handleLocation(context, intent)
            "share" -> handleShare(context, intent)
            "download" -> handleDownload(context, intent)
            "wallpaper" -> handleWallpaper(context, intent)
            else -> {
                Log.w(TAG, "Unhandled Termux:API method: $apiMethod")
                sendSocketResponse(intent, """{"error":"Unsupported method: $apiMethod"}""")
            }
        }
    }

    private fun handleToast(context: Context, intent: Intent) {
        val text = intent.getStringExtra("text") ?: intent.getStringExtra("message") ?: intent.getStringExtra("content") ?: return
        val isShort = intent.getBooleanExtra("short", false)
        val duration = if (isShort) Toast.LENGTH_SHORT else Toast.LENGTH_LONG
        // termux-toast -b / -c / -g, with Termux:API's defaults (gray, white, middle); a bad color falls back to the default
        val background = toastColor(intent.getStringExtra("background"), Color.GRAY)
        val textColor = toastColor(intent.getStringExtra("text_color"), Color.WHITE)
        val gravity = when (intent.getStringExtra("gravity")?.trim()?.lowercase()) {
            "top" -> Gravity.TOP
            "bottom" -> Gravity.BOTTOM
            else -> Gravity.CENTER
        }
        Handler(Looper.getMainLooper()).post {
            val toast = Toast.makeText(context, text, duration)
            // styled like Termux:API does it (the app targets SDK 28, so the toast's own view is there on every Android)
            @Suppress("DEPRECATION")
            toast.view?.let { v ->
                v.background?.mutate()?.colorFilter = PorterDuffColorFilter(background, PorterDuff.Mode.SRC_IN)
                v.findViewById<TextView>(android.R.id.message)?.setTextColor(textColor)
            }
            toast.setGravity(gravity, 0, 0)
            toast.show()
        }
    }

    private fun toastColor(value: String?, default: Int): Int =
        value?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { Color.parseColor(it) }.getOrNull() } ?: default

    private fun handleVibrate(context: Context, intent: Intent) {
        val durationMs = intent.getIntExtra("duration_ms", intent.getIntExtra("duration", 1000)).toLong()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                val vibrator = vibratorManager?.defaultVibrator
                vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(durationMs)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed vibrating: ${e.message}")
        }
    }

    private fun handleClipboardSet(context: Context, intent: Intent) {
        val text = intent.getStringExtra("text") ?: intent.getStringExtra("clip") ?: return
        Handler(Looper.getMainLooper()).post {
            try {
                val targetContext = ai.antigem.MainActivity.currentInstance ?: context
                // too big for the clipboard: SafeClipboard shows the error and nothing is copied
                ai.antigem.data.clipboard.SafeClipboard.copy(targetContext, "Termux Clipboard", text)
            } catch (e: Exception) {
                Log.w(TAG, "Failed setting clipboard: ${e.message}")
            }
        }
    }

    private fun handleClipboardGet(context: Context, intent: Intent) {
        Handler(Looper.getMainLooper()).post {
            try {
                val targetContext = ai.antigem.MainActivity.currentInstance ?: context
                val clipboard = targetContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                val clip = clipboard?.primaryClip
                // a secret copied from Private Space: the terminal (and any agent in it) gets nothing
                val text = if (ai.antigem.data.privatespace.PrivateSpace.isPrivateClip(clip?.description)) {
                    ""
                } else if (clip != null && clip.itemCount > 0) {
                    clip.getItemAt(0)?.coerceToText(targetContext)?.toString() ?: ""
                } else {
                    ""
                }
                sendSocketResponse(intent, text)
            } catch (e: Exception) {
                Log.w(TAG, "Failed getting clipboard: ${e.message}")
                sendSocketResponse(intent, "")
            }
        }
    }

    private fun handleTorch(context: Context, intent: Intent) {
        val enabled = intent.getBooleanExtra("enabled", true)
        try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val flashAvailable = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                flashAvailable && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: cameraManager.cameraIdList.firstOrNull()

            if (cameraId != null) {
                cameraManager.setTorchMode(cameraId, enabled)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed controlling torch: ${e.message}")
        }
    }

    private fun handleTts(context: Context, intent: Intent) {
        val text = intent.getStringExtra("text") ?: intent.getStringExtra("message") ?: return
        Handler(Looper.getMainLooper()).post {
            if (ttsInstance == null) {
                ttsPendingText = text
                var initFailed = false
                val engine = TextToSpeech(context.applicationContext) { status ->
                    val pending = ttsPendingText
                    ttsPendingText = null
                    if (status == TextToSpeech.SUCCESS) {
                        ttsReady = true
                        ttsInstance?.language = Locale.getDefault()
                        pending?.let { ttsInstance?.speak(it, TextToSpeech.QUEUE_FLUSH, null, "termux_tts") }
                    } else {
                        initFailed = true
                        // drop the failed engine so the next call starts a new one
                        runCatching { ttsInstance?.shutdown() }
                        ttsInstance = null
                    }
                }
                // with no TTS engine installed, onInit(ERROR) runs inside the constructor, before ttsInstance is set:
                // shut that engine down here instead of keeping a dead instance
                if (initFailed) runCatching { engine.shutdown() } else ttsInstance = engine
            } else if (!ttsReady) {
                ttsPendingText = text
            } else {
                ttsInstance?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "termux_tts")
            }
        }
    }

    private fun handleNotification(context: Context, intent: Intent) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val id = intent.getIntExtra("id", 4242)
        val title = intent.getStringExtra("title") ?: L.receiver.termuxApiReceiver.termuxNotification
        val content = intent.getStringExtra("content") ?: intent.getStringExtra("text") ?: ""

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                API_NOTIFICATION_CHANNEL_ID,
                "Termux API Notifications",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            notificationManager.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(context, API_NOTIFICATION_CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(R.drawable.ic_notif_antigem)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        notificationManager.notify(id, notification)
    }

    private fun handleNotificationRemove(context: Context, intent: Intent) {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val id = intent.getIntExtra("id", 4242)
        notificationManager.cancel(id)
    }

    private fun handleVolume(context: Context, intent: Intent) {
        val streamName = intent.getStringExtra("stream")?.lowercase() ?: "music"
        val volume = intent.getIntExtra("volume", -1)
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        val streamType = when (streamName) {
            "alarm" -> AudioManager.STREAM_ALARM
            "ring" -> AudioManager.STREAM_RING
            "notification" -> AudioManager.STREAM_NOTIFICATION
            "voice_call", "call" -> AudioManager.STREAM_VOICE_CALL
            "system" -> AudioManager.STREAM_SYSTEM
            else -> AudioManager.STREAM_MUSIC
        }

        if (volume >= 0) {
            audioManager.setStreamVolume(streamType, volume, AudioManager.FLAG_SHOW_UI)
        }
    }

    private fun handleBatteryStatus(context: Context, intent: Intent) {
        try {
            val ifilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val batteryStatus = context.registerReceiver(null, ifilter)

            val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val batteryPct = if (level >= 0 && scale > 0) (level * 100 / scale.toFloat()) else -1f
            val status = batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            val plugged = batteryStatus?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            val temperature = (batteryStatus?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0

            val result = """{"percentage":$batteryPct,"is_charging":$isCharging,"plugged":$plugged,"temperature":$temperature}"""
            sendSocketResponse(intent, result)
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading battery status: ${e.message}")
        }
    }

    private fun handleAudioInfo(context: Context, intent: Intent) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val result = if (am == null) """{"error":"Audio service unavailable"}""" else """{
            "PROPERTY_OUTPUT_SAMPLE_RATE":"${am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) ?: ""}",
            "PROPERTY_OUTPUT_FRAMES_PER_BUFFER":"${am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER) ?: ""}",
            "STREAM_MUSIC_VOLUME":${am.getStreamVolume(AudioManager.STREAM_MUSIC)},
            "STREAM_MUSIC_MAXVOLUME":${am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}
        }""".trimIndent()
        sendSocketResponse(intent, result)
    }

    private fun handleBrightness(context: Context, intent: Intent) {
        val brightness = intent.getIntExtra("brightness", -1)
        val auto = intent.getBooleanExtra("auto", false)
        try {
            val cr = context.contentResolver
            if (auto) {
                android.provider.Settings.System.putInt(
                    cr, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                )
            } else if (brightness in 0..255) {
                android.provider.Settings.System.putInt(
                    cr, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                android.provider.Settings.System.putInt(
                    cr, android.provider.Settings.System.SCREEN_BRIGHTNESS, brightness
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Brightness update requires WRITE_SETTINGS: ${e.message}")
        }
    }

    private fun handleSensor(context: Context, intent: Intent) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager
        val list = sm?.getSensorList(android.hardware.Sensor.TYPE_ALL).orEmpty()
        val names = list.joinToString(",") { "\"${it.name.replace("\"", "'")}\"" }
        sendSocketResponse(intent, """{"sensors":[$names]}""")
    }

    @Suppress("DEPRECATION")
    private fun handleWifiConnectionInfo(context: Context, intent: Intent) {
        try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
            val info = wm?.connectionInfo
            val json = if (info == null) """{"error":"WiFi unavailable"}""" else """{
                "ssid":"${info.ssid.replace("\"", "")}",
                "bssid":"${info.bssid ?: ""}",
                "rssi":${info.rssi},
                "link_speed_mbps":${info.linkSpeed},
                "frequency_mhz":${info.frequency}
            }""".trimIndent()
            sendSocketResponse(intent, json)
        } catch (e: Exception) {
            sendSocketResponse(intent, """{"error":"${e.message?.replace("\"", "'") ?: "denied"}"}""")
        }
    }

    private fun handleTelephonyDeviceInfo(context: Context, intent: Intent) {
        val result = """{"manufacturer":"${Build.MANUFACTURER}","model":"${Build.MODEL}","sdk":${Build.VERSION.SDK_INT}}"""
        sendSocketResponse(intent, result)
    }

    private fun handleLocation(context: Context, intent: Intent) {
        try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
            val fineOk = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val coarseOk = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!fineOk && !coarseOk) {
                sendSocketResponse(intent, """{"error":"Location permission not granted in Android Settings"}""")
                return
            }
            @Suppress("MissingPermission")
            val loc = lm?.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                ?: lm?.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
            if (loc == null) {
                sendSocketResponse(intent, """{"error":"No cached location available"}""")
            } else {
                sendSocketResponse(intent, """{"latitude":${loc.latitude},"longitude":${loc.longitude},"altitude":${loc.altitude},"accuracy":${loc.accuracy},"provider":"${loc.provider ?: ""}"}""")
            }
        } catch (e: Exception) {
            sendSocketResponse(intent, """{"error":"${e.message?.replace("\"", "'") ?: "error"}"}""")
        }
    }

    private fun handleShare(context: Context, intent: Intent) {
        val text = intent.getStringExtra("text") ?: intent.getStringExtra("content") ?: return
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = intent.getStringExtra("content-type") ?: "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun handleDownload(context: Context, intent: Intent) {
        val url = intent.getStringExtra("url") ?: return
        runCatching {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? android.app.DownloadManager ?: return
            val req = android.app.DownloadManager.Request(android.net.Uri.parse(url))
                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            dm.enqueue(req)
        }
    }

    private fun handleWallpaper(context: Context, intent: Intent) {
        val path = intent.getStringExtra("file") ?: return
        runCatching {
            val wm = android.app.WallpaperManager.getInstance(context)
            java.io.FileInputStream(File(path)).use { wm.setStream(it) }
        }
    }

    private fun sendSocketResponse(intent: Intent, data: String) {
        val socketOutput = intent.getStringExtra("socket_output")
            ?: intent.getStringExtra("output")
            ?: intent.getStringExtra("result_file")

        if (socketOutput != null) {
            try {
                if (socketOutput.startsWith("/")) {
                    val file = File(socketOutput)
                    file.parentFile?.mkdirs()
                    FileOutputStream(file).use { it.write(data.toByteArray(Charsets.UTF_8)) }
                } else if (socketOutput.contains(":")) {
                    val host = socketOutput.substringBefore(":")
                    val port = socketOutput.substringAfter(":").toIntOrNull() ?: return
                    Socket(host, port).use { sock ->
                        sock.getOutputStream().write(data.toByteArray(Charsets.UTF_8))
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to write API response to $socketOutput: ${e.message}")
            }
        }
    }
}
