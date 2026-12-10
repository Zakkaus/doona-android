package dev.doona.android.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import dev.doona.android.feature.background.BackgroundSystem
import dev.doona.android.feature.background.Oem
import dev.doona.android.feature.background.OemLaunch
import dev.doona.android.feature.background.detectOem
import dev.doona.android.feature.background.launchOrder
import dev.doona.android.vpn.VpnLog

/** What 背景執行 hands to Android from [activity]: the battery exemption, the maker's screens and the VPN settings. */
internal class ActivityBackgroundSystem(private val activity: Activity) : BackgroundSystem {
    override val oem: Oem = detectOem(Build.MANUFACTURER, Build.BRAND)

    override fun batteryUnrestricted(): Boolean =
        activity.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(activity.packageName)

    override fun requestBatteryExemption() {
        val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}"))
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        // An app already exempt gets no dialog from the request, so the system's list of optimised apps, where the user can take it back, opens instead.
        if (batteryUnrestricted()) startFirst(list, appDetails()) else startFirst(request, list, appDetails())
    }

    override fun openMakerSettings() {
        startFirst(*launchOrder(oem).map { it.toIntent() }.toTypedArray())
    }

    override fun openVpnSettings() {
        tryStart(Intent(Settings.ACTION_VPN_SETTINGS))
    }

    private fun OemLaunch.toIntent(): Intent = when (this) {
        is OemLaunch.Component -> Intent().setComponent(ComponentName(pkg, cls))
        is OemLaunch.Action -> Intent(action).addCategory(Intent.CATEGORY_DEFAULT).putExtra("packageName", activity.packageName)
        OemLaunch.AppDetails -> appDetails()
    }

    private fun appDetails() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))

    /** Starts the first of [intents] that opens: the order is the preference, each one being absent or refused on some systems. */
    private fun startFirst(vararg intents: Intent) {
        for (intent in intents) if (tryStart(intent)) return
    }

    /** Starts [intent]; false where no screen answers it or the system refuses it (a maker's activity that is not exported). */
    private fun tryStart(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        VpnLog.warn("background: screen not found (${e.javaClass.simpleName})")
        false
    } catch (e: SecurityException) {
        VpnLog.warn("background: screen refused (${e.javaClass.simpleName})")
        false
    }
}
