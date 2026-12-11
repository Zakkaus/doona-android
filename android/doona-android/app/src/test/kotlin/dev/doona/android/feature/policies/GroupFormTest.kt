package dev.doona.android.feature.policies

import androidx.lifecycle.SavedStateHandle
import dev.doona.android.engine.ErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What honk refuses in a new group's name and exit node, and the banner of a refusal, before the form is sent. */
class GroupFormTest {
    @Test
    fun `a name honk would refuse is not valid`() {
        listOf("a b", "JP(must)", "direct", "block", "routing", "a:b", "a{", "'a'", "#a", "a\tb").forEach { assertFalse(it, rvGroupNameValid(it)) }
        listOf("旅行", "kr-2", " JP ", "").forEach { assertTrue(it, rvGroupNameValid(it)) }
    }

    @Test
    fun `the exit node offers proxy nodes, not groups or honk's direct and block`() {
        val members = listOf(
            RvGroupMember("g-1", "auto", true),
            RvGroupMember("node-direct", "direct", false),
            RvGroupMember("node-block", "block", false),
            RvGroupMember("n-1", "hk 01", false),
        )
        assertEquals(listOf("n-1"), members.exitNodes().map { it.id })
    }

    @Test
    fun `the failure banner goes when the form is changed`() {
        val form = NewGroupViewModel(SavedStateHandle())
        form.failure = ErrorCode.Internal
        form.edit { name = "a" }
        assertNull(form.failure)
        assertEquals("a", form.name)
    }
}
