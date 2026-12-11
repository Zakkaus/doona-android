package dev.doona.android.buildlogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ApkVersionTest {
    @Test
    fun taggedCommitUsesTheTagWithoutTheGitSuffix() {
        assertEquals("1.2.3" to 1_020_399, apkVersion(null) { "v1.2.3-0-g123abcd\n" })
    }

    @Test
    fun untaggedCommitKeepsThePrereleaseTagAndAddsDistanceAndHash() {
        assertEquals("1.2.3-alpha.1+dev.30.g123abcd" to 1_020_301, apkVersion(null) { "v1.2.3-alpha.1-30-g123abcd\n" })
    }

    @Test
    fun noTagUsesTheFallbackAndAPositiveCode() {
        assertEquals("0.0.0-dev" to 1, apkVersion(null) { "" })
    }

    @Test
    fun releaseBuildUsesTheTriggerTagRatherThanAnotherTagOnTheSameCommit() {
        assertEquals("1.2.3" to 1_020_399, apkVersion("refs/tags/v1.2.3") { "v1.2.3-rc1-0-g123abcd\n" })
    }

    @Test
    fun developmentMetadataAppendsToExistingTagMetadata() {
        assertEquals("1.2.3+ci.dev.2.g123abcd" to 1_020_399, apkVersion(null) { "v1.2.3+ci-2-g123abcd\n" })
    }

    @Test
    fun nonSemVerDescribeTagsDoNotBreakLocalBuilds() {
        for (tag in listOf("v1.2.3rc1", "v1.2.3_beta")) {
            assertEquals("0.0.0-dev" to 1, apkVersion(null) { "$tag-2-g123abcd\n" })
        }
    }

    @Test
    fun releaseRejectsVersionComponentsThatWouldSpillIntoTheNextComponent() {
        assertEquals("1.2.99" to 1_029_999, apkVersion("refs/tags/v1.2.99") { "" })
        for (tag in listOf("v1.2.100", "v1.100.0", "v210000.0.1")) {
            assertThrows(IllegalArgumentException::class.java) { apkVersion("refs/tags/$tag") { "" } }
        }
    }

    @Test
    fun everyReleaseHasAHigherCodeThanTheOneBeforeIt() {
        val tags = listOf("v0.1.0-alpha.4", "v0.1.0-alpha.32", "v0.1.0-beta.0", "v0.1.0-rc.1", "v0.1.0-rc.32", "v0.1.0", "v0.1.1-alpha.0")
        val codes = tags.map { apkVersion("refs/tags/$it") { "" }.second }
        assertEquals(codes.sorted().distinct(), codes)
        assertEquals(10_004, codes.first()) // Every alpha up to 0.1.0-alpha.3 went out with 100 at most.
    }

    @Test
    fun releaseRejectsAPrereleaseWithoutAPlaceInTheOrder() {
        for (tag in listOf("v1.2.3-rc1", "v1.2.3-alpha", "v1.2.3-alpha.33", "v1.2.3-preview.1")) {
            assertThrows(IllegalArgumentException::class.java) { apkVersion("refs/tags/$tag") { "" } }
        }
    }
}
