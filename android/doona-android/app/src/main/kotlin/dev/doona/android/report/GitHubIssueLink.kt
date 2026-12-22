package dev.doona.android.report

import java.net.URLEncoder

/** Builds a GitHub draft URL, without making a request or attaching a file. */
object GitHubIssueLink {
    /**
     * The new-issue form with the app, Android and phone filled in and nothing about a failure: 回報問題's link, where the
     * user says what went wrong and attaches the report.
     */
    internal fun plain(app: AppInfo, scrubber: ReportScrubber): String {
        val device = "${scrubber.metadata(app.manufacturer)} ${scrubber.metadata(app.model)}"
        return "$ISSUE_URL?template=bug_report.yml&version=${encode("doona ${app.version}")}" +
            "&android=${encode("${scrubber.metadata(app.android)} (SDK ${app.sdk})")}&device=${encode(device)}"
    }

    private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())

    private const val ISSUE_URL = "https://github.com/Zakkaus/doona-android/issues/new"
}
