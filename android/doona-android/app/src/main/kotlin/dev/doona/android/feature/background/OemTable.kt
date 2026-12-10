package dev.doona.android.feature.background

import androidx.annotation.StringRes
import dev.doona.android.R

/** The phone makers whose systems stop a background VPN by their own rules, as [detectOem] tells them apart. */
internal enum class Oem(@StringRes val system: Int, @StringRes val open: Int, @StringRes vararg val steps: Int) {
    Xiaomi(R.string.rv_bg_oem_xiaomi, R.string.rv_bg_open_autostart, R.string.rv_bg_xiaomi_1, R.string.rv_bg_xiaomi_2, R.string.rv_bg_xiaomi_3),
    Oppo(R.string.rv_bg_oem_oppo, R.string.rv_bg_open_autostart, R.string.rv_bg_oppo_1, R.string.rv_bg_oppo_2, R.string.rv_bg_oppo_3),
    Vivo(R.string.rv_bg_oem_vivo, R.string.rv_bg_open_autostart, R.string.rv_bg_vivo_1, R.string.rv_bg_vivo_2, R.string.rv_bg_vivo_3),
    Huawei(R.string.rv_bg_oem_huawei, R.string.rv_bg_open_autostart, R.string.rv_bg_huawei_1, R.string.rv_bg_huawei_2, R.string.rv_bg_huawei_3),
    Honor(R.string.rv_bg_oem_honor, R.string.rv_bg_open_autostart, R.string.rv_bg_huawei_1, R.string.rv_bg_huawei_2, R.string.rv_bg_huawei_3),
    Samsung(R.string.rv_bg_oem_samsung, R.string.rv_bg_open_battery, R.string.rv_bg_samsung_1, R.string.rv_bg_samsung_2, R.string.rv_bg_samsung_3),
    Meizu(R.string.rv_bg_oem_meizu, R.string.rv_bg_open_autostart, R.string.rv_bg_meizu_1, R.string.rv_bg_meizu_2, R.string.rv_bg_meizu_3),
    Asus(R.string.rv_bg_oem_asus, R.string.rv_bg_open_autostart, R.string.rv_bg_asus_1, R.string.rv_bg_asus_2, R.string.rv_bg_other_1),
    Transsion(R.string.rv_bg_oem_transsion, R.string.rv_bg_open_autostart, R.string.rv_bg_transsion_1, R.string.rv_bg_huawei_2, R.string.rv_bg_transsion_3),
    Other(R.string.rv_bg_oem_other, R.string.rv_bg_open_app, R.string.rv_bg_other_1, R.string.rv_bg_other_2, R.string.rv_bg_other_3),
}

/**
 * The maker of this phone by its `Build.MANUFACTURER` or, for a sub-brand sold under another maker's name, its
 * `Build.BRAND`: Xiaomi with Redmi and POCO, OPPO with realme and OnePlus, vivo with iQOO, Transsion with Tecno,
 * Infinix and itel. Honor is told first, since its older phones can name Huawei as the manufacturer.
 * [Oem.Other] for any other.
 */
internal fun detectOem(manufacturer: String?, brand: String?): Oem {
    val names = listOfNotNull(manufacturer, brand).map { it.trim().lowercase() }
    return OEM_NAMES.firstOrNull { (_, tokens) -> names.any { name -> tokens.any { name.contains(it) } } }?.first ?: Oem.Other
}

private val OEM_NAMES: List<Pair<Oem, List<String>>> = listOf(
    Oem.Xiaomi to listOf("xiaomi", "redmi", "poco"),
    Oem.Oppo to listOf("oppo", "realme", "oneplus"),
    Oem.Vivo to listOf("vivo", "iqoo"),
    Oem.Honor to listOf("honor"),
    Oem.Huawei to listOf("huawei"),
    Oem.Samsung to listOf("samsung"),
    Oem.Meizu to listOf("meizu"),
    Oem.Asus to listOf("asus"),
    Oem.Transsion to listOf("transsion", "tecno", "infinix", "itel"),
)

/** One screen to try, in the order of [launchOrder]: an activity by component, one by action, or the app's own settings page. */
internal sealed interface OemLaunch {
    /** A maker's activity that is not exported by an action: its package and class. */
    data class Component(val pkg: String, val cls: String) : OemLaunch

    /** A maker's intent action, which its settings app answers. */
    data class Action(val action: String) : OemLaunch

    /** Android's own page for this app, which every system has: the last resort. */
    data object AppDetails : OemLaunch
}

/** Huawei's screens, which Honor's phones from before its own system have too. */
private val HUAWEI_SCREENS = listOf(
    OemLaunch.Component("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
    OemLaunch.Component("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
    OemLaunch.Component("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
)

/**
 * The maker's autostart or battery screens, newest first as dontkillmyapp.com lists them by system version; a build
 * answers some and not others, so each is tried in turn until one opens. [Oem.Other] has none.
 */
private val OEM_SCREENS: Map<Oem, List<OemLaunch>> = mapOf(
    Oem.Xiaomi to listOf(
        OemLaunch.Component("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        OemLaunch.Action("miui.intent.action.OP_AUTO_START"),
        OemLaunch.Component("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
    ),
    Oem.Oppo to listOf(
        OemLaunch.Component("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
        OemLaunch.Component("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
        OemLaunch.Component("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"),
        OemLaunch.Component("com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity"),
        OemLaunch.Component("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
        OemLaunch.Component("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
    ),
    Oem.Vivo to listOf(
        OemLaunch.Component("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
        OemLaunch.Component("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
        OemLaunch.Component("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
        OemLaunch.Component("com.vivo.abe", "com.vivo.applicationbehaviorengine.ui.ExcessivePowerManagerActivity"),
    ),
    Oem.Huawei to HUAWEI_SCREENS,
    Oem.Honor to listOf(
        OemLaunch.Component("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
    ) + HUAWEI_SCREENS,
    Oem.Samsung to listOf(
        OemLaunch.Component("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.usage.CheckableAppListActivity"),
        OemLaunch.Component("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
        OemLaunch.Component("com.samsung.android.sm_cn", "com.samsung.android.sm.ui.battery.BatteryActivity"),
    ),
    Oem.Meizu to listOf(
        OemLaunch.Action("com.meizu.safe.security.SHOW_APPSEC"),
        OemLaunch.Component("com.meizu.safe", "com.meizu.safe.powerui.PowerAppPermissionActivity"),
    ),
    Oem.Asus to listOf(
        OemLaunch.Component("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity"),
        OemLaunch.Component("com.asus.mobilemanager", "com.asus.mobilemanager.powersaver.PowerSaverSettings"),
        OemLaunch.Component("com.asus.mobilemanager", "com.asus.mobilemanager.entry.FunctionActivity"),
    ),
    Oem.Transsion to listOf(
        OemLaunch.Component("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
        OemLaunch.Component("com.transsion.phonemanager", "com.itel.autobootmanager.activity.AutoBootMgrActivity"),
    ),
    Oem.Other to emptyList(),
)

/** The screens to try for [oem], in order; the app's own settings page is always the last, so there is always one that opens. */
internal fun launchOrder(oem: Oem): List<OemLaunch> = OEM_SCREENS.getValue(oem) + OemLaunch.AppDetails
