package dev.doona.android.feature.subscriptions

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RvFieldLabelRow
import dev.doona.android.designsystem.rv.RvMenuAnchor
import dev.doona.android.designsystem.rv.RvMenuItem
import dev.doona.android.designsystem.rv.RvTextAction

internal const val CLASH_META_AGENT = "clash.meta"
private val presets = listOf(CLASH_META_AGENT, "ClashMetaForAndroid", "mihomo", "v2rayN", "sing-box")

@Composable
internal fun RvAddUserAgentField(value: String, enabled: Boolean, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    val label = stringResource(R.string.rv_add_user_agent)
    val choose = stringResource(R.string.rv_add_agent_presets)
    val current = rvAgentOf(value)
    val entries = if (enabled) {
        listOf(agentChoice(stringResource(R.string.rv_sub_user_agent_default), current == null) { onChange("") }) +
            presets.map { agent -> agentChoice(agent, current == agent) { onChange(agent) } } +
            RvMenuItem(stringResource(R.string.rv_add_agent_custom), R.drawable.rv_sym_edit, separated = true) { focus.requestFocus() }
    } else {
        emptyList()
    }
    Column {
        RvMenuAnchor(entries) { open, _ ->
            RvFieldLabelRow(label) {
                RvTextAction(null, choose, { open?.invoke() }, enabled = enabled)
            }
        }
        RvUserAgentField(value, onChange, enabled = enabled, modifier = Modifier.focusRequester(focus))
    }
}

private fun agentChoice(label: String, selected: Boolean, onClick: () -> Unit) =
    RvMenuItem(label, if (selected) R.drawable.rv_sym_check else R.drawable.rv_sym_edit, selected = selected, onClick = onClick)
