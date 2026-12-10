package dev.doona.android.engine

/** The upstream subscription response, not the status of the honk management API call. */
data class SubscriptionFetchDetails(val stage: SubscriptionFetchStage?, val httpStatus: Int?)

enum class SubscriptionFetchStage(val wire: String) {
    AssetTooLarge("asset_too_large"),
    BootstrapUnavailable("bootstrap_unavailable"),
    ConnectionFailed("connection_failed"),
    ContentEncodingRejected("content_encoding_rejected"),
    DownloadTimeout("download_timeout"),
    HttpFailed("http_failed"),
    HttpNotFound("http_not_found"),
    HttpStatusRejected("http_status_rejected"),
    InvalidSource("invalid_source"),
    ParseFailed("parse_failed"),
    RedirectDowngrade("redirect_downgrade"),
    ResolutionFailed("resolution_failed"),
    RouteBlocked("route_blocked"),
    TlsFailed("tls_failed"),
    ;

    internal companion object {
        fun fromWire(wire: String): SubscriptionFetchStage? = entries.firstOrNull { it.wire == wire }
    }
}
