package dev.doona.android.vpn

import dev.doona.android.BuildConfig
import dev.doona.android.engine.AppPolicy
import dev.doona.android.engine.PerApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppRoutingTest {
    private val uids = mapOf(
        "org.mozilla.firefox" to 10101,
        "com.example.chat" to 10102,
        "com.android.networkstack" to 1073,
        SELF to 10099,
    )

    private fun resolve(policy: AppPolicy, vararg packages: String) =
        ResolvedAppPolicy.resolve(PerApp(policy, packages.toSet()), SELF, uids::get)

    @Test
    fun allUsesModeNoneAndEmptyUids() {
        assertEquals(
            ResolvedAppPolicy(ResolvedAppPolicy.MODE_NONE, IntArray(0)),
            ResolvedAppPolicy.resolve(PerApp(AppPolicy.All, setOf("org.mozilla.firefox")), SELF) { error("All must not look up UIDs") },
        )
    }

    @Test
    fun exceptListedBypassesInstalledListedUidsAndExcludesSelf() {
        assertEquals(
            ResolvedAppPolicy(ResolvedAppPolicy.MODE_BYPASS_LISTED, intArrayOf(10101)),
            resolve(AppPolicy.ExceptListed, "org.mozilla.firefox", SELF, "gone.app"),
        )
    }

    @Test
    fun onlyListedIncludesInstalledListedAppsAndPrivateDnsUids() {
        assertEquals(
            ResolvedAppPolicy(ResolvedAppPolicy.MODE_PROXY_ONLY_LISTED, intArrayOf(1051, 1073, 10102)),
            resolve(AppPolicy.OnlyListed, "com.example.chat", SELF, "gone.app"),
        )
    }

    @Test
    fun onlyListedDoesNotDuplicateAnExplicitlyListedResolverUid() {
        assertEquals(
            ResolvedAppPolicy(ResolvedAppPolicy.MODE_PROXY_ONLY_LISTED, intArrayOf(1051, 1073)),
            resolve(AppPolicy.OnlyListed, "com.android.networkstack"),
        )
    }

    @Test
    fun onlyListedWithNoInstalledAppIsRefusedFailClosed() {
        assertNull(resolve(AppPolicy.OnlyListed, "gone.app", SELF))
        assertNull(resolve(AppPolicy.OnlyListed))
    }

    private companion object {
        const val SELF = BuildConfig.APPLICATION_ID
    }
}
