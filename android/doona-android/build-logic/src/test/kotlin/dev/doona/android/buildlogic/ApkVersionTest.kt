package dev.doona.android.buildlogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ApkVersionTest {
    @Test
    fun taggedCommitUsesTheTagWithoutTheGitSuffix() {
        assertEquals("1.2.3" to 10_203, apkVersion(null) { "v1.2.3-0-g123abcd\n" })
    }

    @Test
    fun untaggedCommitKeepsThePrereleaseTagAndAddsDistanceAndHash() {
        assertEquals("1.2.3-alpha.1+dev.30.g123abcd" to 10_203, apkVersion(null) { "v1.2.3-alpha.1-30-g123abcd\n" })
    }

    @Test
    fun noTagUsesTheFallbackAndAPositiveCode() {
        assertEquals("0.0.0-dev" to 1, apkVersion(null) { "" })
    }

    @Test
    fun releaseBuildUsesTheTriggerTagRatherThanAnotherTagOnTheSameCommit() {
        assertEquals("1.2.3" to 10_203, apkVersion("refs/tags/v1.2.3") { "v1.2.3-rc1-0-g123abcd\n" })
    }

    @Test
    fun developmentMetadataAppendsToExistingTagMetadata() {
        assertEquals("1.2.3+ci.dev.2.g123abcd" to 10_203, apkVersion(null) { "v1.2.3+ci-2-g123abcd\n" })
    }

    @Test
    fun nonSemVerDescribeTagsDoNotBreakLocalBuilds() {
        for (tag in listOf("v1.2.3rc1", "v1.2.3_beta")) {
            assertEquals("0.0.0-dev" to 1, apkVersion(null) { "$tag-2-g123abcd\n" })
        }
    }

    @Test
    fun releaseRejectsVersionComponentsThatWouldSpillIntoTheNextComponent() {
        assertEquals("1.2.99" to 10_299, apkVersion("refs/tags/v1.2.99") { "" })
        for (tag in listOf("v1.2.100", "v1.100.0", "v210000.0.1")) {
            assertThrows(IllegalArgumentException::class.java) { apkVersion("refs/tags/$tag") { "" } }
        }
    }
}
