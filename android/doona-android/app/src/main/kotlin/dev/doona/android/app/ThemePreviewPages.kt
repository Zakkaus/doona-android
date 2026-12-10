package dev.doona.android.app

import dev.doona.android.feature.activity.RvActivityRoutes
import dev.doona.android.feature.activity.RvActivityScreen
import dev.doona.android.feature.connections.RvConnectionsPage
import dev.doona.android.feature.model.RvGeoData
import dev.doona.android.feature.model.RvPolicyState
import dev.doona.android.feature.policies.RvPolicyScreen
import dev.doona.android.feature.settings.RvSettingsRoutes
import dev.doona.android.feature.settings.RvSettingsScreen
import dev.doona.android.feature.settings.RvThemePreviewPage

private val ACTIVITY_PREVIEW: RvThemePreviewPage = {
    RvActivityScreen(
        ThemePreviewSample.state,
        onAction = {},
        onConnect = {},
        routes = ACTIVITY_ROUTES,
        nodes = ThemePreviewSample.nodes,
        subscriptions = ThemePreviewSample.subscriptions,
        rules = emptyList(),
        cards = ThemePreviewSample.cards,
    )
}

private val POLICY_PREVIEW: RvThemePreviewPage = {
    RvPolicyScreen(RvPolicyState(), onChange = {}, profile = ThemePreviewSample.profile)
}

private val CONNECTIONS_PREVIEW: RvThemePreviewPage = {
    RvConnectionsPage(ThemePreviewSample.connections, nowEpochMs = ThemePreviewSample.cards.nowEpochMs)
}

private val SETTINGS_PREVIEW: RvThemePreviewPage = {
    RvSettingsScreen(
        ThemePreviewSample.settings,
        version = "",
        onChange = {},
        onOpenTheme = {},
        routes = SETTINGS_ROUTES,
        geoData = RvGeoData(date = null),
    )
}

/**
 * What 主題's carousel draws in the app: the four tabs' pages on [ThemePreviewSample], in the staged look; none of their
 * taps leads anywhere.
 */
internal val APP_THEME_PREVIEW: List<RvThemePreviewPage> = listOf(ACTIVITY_PREVIEW, POLICY_PREVIEW, CONNECTIONS_PREVIEW, SETTINGS_PREVIEW)

private val ACTIVITY_ROUTES = RvActivityRoutes(
    traffic = {},
    stats = {},
    search = {},
    nodes = {},
    node = {},
    tab = {},
    mode = {},
    rule = {},
    rules = {},
    test = {},
    subscriptions = {},
    subscription = {},
    perApp = {},
    trace = {},
    diagnostics = {},
    report = {},
    addSubscription = {},
    pasteLinks = {},
)

private val SETTINGS_ROUTES = RvSettingsRoutes(
    alwaysOn = {},
    addTile = {},
    perApp = {},
    dns = {},
    effectiveConfig = {},
    report = {},
    logLevel = {},
    geoInterval = {},
    about = {},
    config = {},
    geoUpdate = {},
    checkUpdate = {},
    release = {},
    language = {},
    interval = {},
    lab = {},
    diagnostics = {},
)
