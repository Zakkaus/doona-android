package dev.doona.android.feature.settings

import dev.doona.android.engine.Ipv6Use
import dev.doona.android.feature.model.RvAppearance
import dev.doona.android.feature.model.RvThemeMode
import kotlinx.coroutines.flow.MutableStateFlow

/** A [SettingsStore] in memory: each set lands in its flow, and [languages] stands for Android's per-app locale list. */
internal class FakeSettingsStore(
    notifyOnDrop: Boolean = true,
    appearance: RvAppearance = RvAppearance(RvThemeMode.System, accent = 0),
    tileAdded: Boolean = true,
    performanceMode: Boolean = false,
    override val shippedGeoDate: String = "2026-11-23",
    var languages: String = "",
    closeOnSwitch: Boolean = true,
) : SettingsStore {
    override val notifyOnDrop = MutableStateFlow(notifyOnDrop)
    override val subscriptionReminders = MutableStateFlow(true)
    override val appearance = MutableStateFlow(appearance)
    override val tileAdded = MutableStateFlow(tileAdded)
    override val performanceMode = MutableStateFlow(performanceMode)
    override val subscriptionInterval = MutableStateFlow(86_400)
    private val started = performanceMode

    override fun setSubscriptionInterval(seconds: Int, saved: (Boolean) -> Unit) {
        subscriptionInterval.value = seconds
        saved(true)
    }

    override fun setAppearance(appearance: RvAppearance, saved: (Boolean) -> Unit) {
        this.appearance.value = appearance
        saved(true)
    }

    override fun languageTags(): String = languages

    override fun setLanguageTags(tags: String) {
        languages = tags
    }

    override fun setNotifyOnDrop(enabled: Boolean, saved: (Boolean) -> Unit) {
        notifyOnDrop.value = enabled
        saved(true)
    }

    override fun setSubscriptionReminders(enabled: Boolean, saved: (Boolean) -> Unit) {
        subscriptionReminders.value = enabled
        saved(true)
    }

    override val closeOnSwitch = MutableStateFlow(closeOnSwitch)

    override fun setCloseOnSwitch(enabled: Boolean, saved: (Boolean) -> Unit) {
        closeOnSwitch.value = enabled
        saved(true)
    }

    override val ipv6Use = MutableStateFlow(Ipv6Use.Fallback)

    override fun setIpv6Use(use: Ipv6Use, saved: (Boolean) -> Unit) {
        ipv6Use.value = use
        saved(true)
    }

    override suspend fun performanceAtStart(): Boolean = started

    override fun setPerformanceMode(enabled: Boolean, saved: (Boolean) -> Unit) {
        performanceMode.value = enabled
        saved(true)
    }
}
