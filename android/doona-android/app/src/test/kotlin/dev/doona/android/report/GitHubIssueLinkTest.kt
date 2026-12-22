package dev.doona.android.report

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

class GitHubIssueLinkTest {
    private val app = AppInfo("0.1", 1, "debug", listOf("arm64-v8a"), "16", 36, "Google", "Pixel 9")

    @Test
    fun `draft includes only the template and device and version details`() {
        val uri = URI(GitHubIssueLink.plain(app, ReportScrubber(RedactionOptions())))
        assertEquals("https", uri.scheme)
        assertEquals("github.com", uri.host)
        assertEquals("/Zakkaus/doona-android/issues/new", uri.path)
        val query = query(uri)
        assertEquals(setOf("template", "version", "android", "device"), query.keys)
        assertEquals("bug_report.yml", query.getValue("template"))
        assertEquals("doona 0.1", query.getValue("version"))
        assertEquals("16 (SDK 36)", query.getValue("android"))
        assertEquals("Google Pixel 9", query.getValue("device"))
    }

    private fun query(uri: URI) = uri.rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8.name()) }
}
