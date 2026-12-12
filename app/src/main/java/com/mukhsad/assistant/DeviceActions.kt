package com.mukhsad.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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

    fun call(number: String): Boolean = try {
        val action = if (allowed(Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL
                     else Intent.ACTION_DIAL
        context.startActivity(Intent(action, Uri.fromParts("tel", number, null)))
        true
    } catch (e: Exception) { false }

    // Returns the app's label and the intent that opens it, or null
    fun findApp(wanted: String): Pair<String, Intent>? {
        val pm = context.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(main, 0).map {
            it.loadLabel(pm).toString() to it.activityInfo.packageName
        }
        val w = wanted.replace(" ", "")
        fun key(label: String) = CommandParser.normalize(label).replace(" ", "")
        val match = apps.firstOrNull { key(it.first) == w }
            ?: apps.firstOrNull { w.length >= 3 && key(it.first).contains(w) }
            ?: return null
        val intent = pm.getLaunchIntentForPackage(match.second) ?: return null
        return match.first to intent
    }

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
