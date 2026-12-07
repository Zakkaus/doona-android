package dev.doona.android.prototype.rv.settings

import androidx.compose.runtime.Composable
import dev.doona.android.feature.model.RvAppearance
import dev.doona.android.feature.model.RvDnsUpstream
import dev.doona.android.feature.model.RvGeoData
import dev.doona.android.feature.model.RvGeoInterval
import dev.doona.android.feature.model.RvPolicyState
import dev.doona.android.feature.model.RvSettingsState
import dev.doona.android.feature.model.RvThemeMode
import dev.doona.android.feature.report.RvReportPreview
import dev.doona.android.feature.settings.RvAboutVersions
import dev.doona.android.feature.settings.RvLogLevel
import dev.doona.android.feature.settings.RvSettingsRoutes
import dev.doona.android.feature.settings.RvSettingsScreen
import dev.doona.android.feature.settings.RvThemePreviewPage
import dev.doona.android.feature.settings.RvUpdate
import dev.doona.android.prototype.rv.RvActivityScreenSample
import dev.doona.android.prototype.rv.connections.RvConnectionsPage
import dev.doona.android.prototype.rv.data.RvData
import dev.doona.android.prototype.rv.policy.RvPolicyData
import dev.doona.android.prototype.rv.policy.RvPolicyScreenSample
import dev.doona.android.prototype.rv.rvSampleActivity
import java.time.LocalDate

private val SAMPLE_ACTIVITY_PREVIEW: RvThemePreviewPage = { RvActivityScreenSample(rvSampleActivity(), onAction = {}, onConnect = {}) }
private val SAMPLE_POLICY_PREVIEW: RvThemePreviewPage = { RvPolicyScreenSample(RvPolicyState(), onChange = {}) }
private val SAMPLE_CONNECTIONS_PREVIEW: RvThemePreviewPage = { RvConnectionsPage(RvPolicyData.connections) }
private val SAMPLE_SETTINGS_PREVIEW: RvThemePreviewPage = { RvSettingsScreenSample(rvSampleSettings(), onChange = {}, onOpenTheme = {}) }

/** 主題's carousel in the sandbox and the tests: the four tabs on the sample, as the approved screens show them. */
internal val RV_SAMPLE_THEME_PREVIEW: List<RvThemePreviewPage> =
    listOf(SAMPLE_ACTIVITY_PREVIEW, SAMPLE_POLICY_PREVIEW, SAMPLE_CONNECTIONS_PREVIEW, SAMPLE_SETTINGS_PREVIEW)

internal fun rvSampleAppearance() = RvAppearance(RvThemeMode.System, accent = 0)

/** The settings page as [RvData] has it, with the sample's 每週 schedule (honk's default is 每天). */
internal fun rvSampleSettings() = RvSettingsState(
    notifyOnDrop = true,
    perApp = RvPerAppData.saved,
    appearance = rvSampleAppearance(),
    dns = RvDnsUpstream.Cloudflare,
    geoInterval = RvGeoInterval.Weekly,
)

/** The sample's data: the copy the APK ships. */
internal val RV_SAMPLE_GEO_SHIPPED: LocalDate = LocalDate.of(2026, 11, 20)

/** The sample's newer data, as an update leaves it. */
internal val RV_SAMPLE_GEO_NEWER: LocalDate = LocalDate.of(2026, 11, 24)

/** The sample's versions: the app at the build files' 0.1.0, honk at the core's pinned daeuniverse/honk revision. */
internal val rvSampleVersions = RvAboutVersions(app = "0.1.0", honk = "8919784")

/** The sample's report: the app of [rvSampleVersions], the sample data's counts, the last 200 events, 2 crashes. */
internal val rvSampleReport = RvReportPreview(
    "0.1.0",
    "Pixel 8 / Android 15",
    nodes = RvData.nodes.size,
    subscriptions = RvData.subscriptions.size,
    rules = RvData.RULES,
    events = 200,
    crashes = 2,
)

/** 設定 on the sample: the GeoIP/GeoSite copy the APK ships unless [geo] says otherwise. The page takes it as a parameter. */
@Composable
internal fun RvSettingsScreenSample(
    state: RvSettingsState,
    onChange: (RvSettingsState) -> Unit,
    onOpenTheme: () -> Unit,
    onTab: (Int) -> Unit = {},
    routes: RvSettingsRoutes = rvSettingsRoutes(),
    configRev: Int? = null,
    update: RvUpdate = RvUpdate.Idle,
    logLevel: RvLogLevel = RvLogLevel.Info,
    geo: RvGeoData = RvGeoData(RV_SAMPLE_GEO_SHIPPED),
) = RvSettingsScreen(state, rvSampleVersions.app, onChange, onOpenTheme, onTab, routes, configRev?.toLong(), geo, update, logLevel = logLevel)

/** The sample's newer release. */
internal const val RV_SAMPLE_RELEASE = "0.2.0"
