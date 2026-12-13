package com.mukhsad.assistant

import android.Manifest
import android.app.KeyguardManager
import android.telecom.TelecomManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DeviceActions(private val context: Context) {

    private fun allowed(p: String) =
        context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun flashlight(on: Boolean): Boolean = try {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.first {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        cm.setTorchMode(id, on)
        true
    } catch (e: Exception) { false }

    fun appNames(): List<String> {
        val pm = context.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(main, 0).map {
            CommandParser.normalize(it.loadLabel(pm).toString())
        }
    }

    fun contactNames(): List<String> {
        if (!allowed(Manifest.permission.READ_CONTACTS)) return emptyList()
        val names = linkedSetOf<String>()
        context.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME), null, null, null
        )?.use { c ->
            while (c.moveToNext() && names.size < 600) {
                c.getString(0)?.let { names.add(CommandParser.normalize(it)) }
            }
        }
        return names.filter { it.isNotBlank() }
    }

    // Returns name and number, or null
    fun findContact(wanted: String): Pair<String, String>? {
        if (!allowed(Manifest.permission.READ_CONTACTS)) return null
        var best: Pair<String, String>? = null
        var bestScore = 0
        context.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                val number = c.getString(1) ?: continue
                val n = CommandParser.normalize(name)
                val score = when {
                    n == wanted -> 3
                    n.startsWith("$wanted ") -> 2
                    " $n ".contains(" $wanted ") -> 1
                    else -> 0
                }
                if (score > bestScore) { best = name to number; bestScore = score }
            }
        }
        return best
    }

    // Works from the background and on the lock screen
    fun call(number: String): Boolean = try {
        val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        telecom.placeCall(Uri.fromParts("tel", number, null), null)
        true
    } catch (e: Exception) { false }

    fun isLocked() =
        (context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

    // Android only lets a background app open screens with "display over other apps"
    fun canOpenScreens() = Settings.canDrawOverlays(context)

    // Returns the app's label and the intent that opens it, or null
    fun findApp(wanted: String): Pair<String, Intent>? {
        val pm = context.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(main, 0).map {
            it.loadLabel(pm).toString() to it.activityInfo.packageName
        }
        var w = wanted.replace(" ", "")
        if (w in setOf("whatsup", "whatsapps", "whatsapp", "watsapp", "whatssapp", "whatsap",
                "whatsapp")) w = "whatsapp"
        if (w == "ticktock") w = "tiktok"
        fun key(label: String) = CommandParser.normalize(label).replace(" ", "")
        val match = apps.firstOrNull { key(it.first) == w }
            ?: apps.firstOrNull { w.length >= 3 && key(it.first).contains(w) }
            ?: return null
        val intent = pm.getLaunchIntentForPackage(match.second) ?: return null
        return match.first to intent
    }

    fun open(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) { false }

    private val audio get() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun volume(up: Boolean) {
        val direction = if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        repeat(2) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        }
    }

    fun media(action: String) {
        val code = when (action) {
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            else -> KeyEvent.KEYCODE_MEDIA_PLAY
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    fun alarm(hour: Int?, minute: Int) = open(
        if (hour == null) Intent(AlarmClock.ACTION_SHOW_ALARMS)
        else Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute))

    fun timer(seconds: Int?): Boolean {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
        if (seconds != null) intent.putExtra(AlarmClock.EXTRA_LENGTH, seconds)
        return open(intent)
    }

    fun home() = open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))

    fun camera() = open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))

    fun navigate(place: String) =
        open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))))

    // Opens the message screen; the user presses send
    fun message(number: String) =
        open(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))

    fun search(query: String) = open(Intent(Intent.ACTION_VIEW,
        Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))))

    fun networkSettings(wifi: Boolean) = open(Intent(
        if (wifi) Settings.ACTION_WIFI_SETTINGS else Settings.ACTION_WIRELESS_SETTINGS))

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun status(hausa: Boolean): String {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val time = SimpleDateFormat("h:mm a", Locale.US).format(Date())
        val online = isOnline()
        return if (hausa)
            "Lokaci $time. Baturi kashi $level cikin ɗari. Intanet ${if (online) "yana aiki" else "babu"}."
        else
            "It is $time. Battery is at $level percent. You are ${if (online) "online" else "offline"}."
    }
}
