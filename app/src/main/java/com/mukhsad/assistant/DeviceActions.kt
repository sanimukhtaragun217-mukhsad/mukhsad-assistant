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
import android.content.ContentUris
import android.os.Build
import android.os.BatteryManager
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup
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

    private fun apps(): List<Pair<String, String>> {
        val pm = context.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(main, 0).map {
            it.loadLabel(pm).toString() to it.activityInfo.packageName
        }
    }

    fun appNames(): List<String> = apps().map { Match.spoken(it.first) }.filter { it.isNotBlank() }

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

    fun canReadContacts() = allowed(Manifest.permission.READ_CONTACTS)

    // Returns name and number of the closest contact, or null
    fun findContact(wanted: String): Pair<String, String>? {
        if (!canReadContacts()) return null
        val all = mutableListOf<Pair<String, String>>()
        context.contentResolver.query(
            Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0) ?: continue
                val number = c.getString(1) ?: continue
                all.add(name to number)
            }
        }
        return Match.best(wanted, all, 0.6) { listOf(CommandParser.normalize(it.first)) }
    }

    fun callerName(number: String): String? = try {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) { null }

    // Songs or videos on the phone, as title and address
    fun media(video: Boolean): List<Pair<String, Uri>> {
        val permission = if (Build.VERSION.SDK_INT < 33) Manifest.permission.READ_EXTERNAL_STORAGE
            else if (video) Manifest.permission.READ_MEDIA_VIDEO
            else Manifest.permission.READ_MEDIA_AUDIO
        if (!allowed(permission)) return emptyList()
        val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val list = mutableListOf<Pair<String, Uri>>()
        context.contentResolver.query(base, arrayOf("_id", "title"), null, null,
            "date_added DESC")?.use { c ->
            while (c.moveToNext()) {
                val title = c.getString(1) ?: continue
                list.add(title to ContentUris.withAppendedId(base, c.getLong(0)))
            }
        }
        return list
    }

    // Returns the title that was opened, or null
    fun findMedia(wanted: String, video: Boolean): Pair<String, Intent>? {
        val found = Match.best(wanted, media(video), 0.55) {
            listOf(CommandParser.normalize(it.first))
        } ?: return null
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(found.second, if (video) "video/*" else "audio/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return found.first to intent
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
        val match = Match.best(wanted, apps(), 0.62) {
            listOf(Match.spoken(it.first), CommandParser.normalize(it.first))
        } ?: return null
        val intent = context.packageManager.getLaunchIntentForPackage(match.second) ?: return null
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

    fun mediaKey(action: String) {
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

    fun panel(kind: String) = open(Intent(when (kind) {
        "wifi" -> if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI
                  else Settings.ACTION_WIFI_SETTINGS
        "data" -> if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                  else Settings.ACTION_WIRELESS_SETTINGS
        "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
        "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
        "hotspot" -> Settings.ACTION_WIRELESS_SETTINGS
        "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
        else -> Settings.ACTION_SETTINGS
    }))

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
