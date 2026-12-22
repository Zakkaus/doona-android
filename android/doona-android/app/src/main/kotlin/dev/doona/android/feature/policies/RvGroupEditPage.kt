package dev.doona.android.feature.policies

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.doona.android.R
import dev.doona.android.designsystem.rv.LocalFrameInsets
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.RvActionHint
import dev.doona.android.designsystem.rv.RvAddRow
import dev.doona.android.designsystem.rv.RvBannerSlot
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvChevron
import dev.doona.android.designsystem.rv.RvConfirmSheet
import dev.doona.android.designsystem.rv.RvEmptyCaption
import dev.doona.android.designsystem.rv.RvFieldInputOptions
import dev.doona.android.designsystem.rv.RvFlag
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvIconDisc
import dev.doona.android.designsystem.rv.RvItems
import dev.doona.android.designsystem.rv.RvLargeTitle
import dev.doona.android.designsystem.rv.RvNotice
import dev.doona.android.designsystem.rv.RvPageHeader
import dev.doona.android.designsystem.rv.RvPrimaryButton
import dev.doona.android.designsystem.rv.RvRadioRow
import dev.doona.android.designsystem.rv.RvRemoveButton
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvScrollPage
import dev.doona.android.designsystem.rv.RvSearchField
import dev.doona.android.designsystem.rv.RvSectionTitle
import dev.doona.android.designsystem.rv.RvSettingsNavRow
import dev.doona.android.designsystem.rv.RvSettingsRadioCard
import dev.doona.android.designsystem.rv.RvSize
import dev.doona.android.designsystem.rv.RvSkeletonFade
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvSwitchRow
import dev.doona.android.designsystem.rv.RvTextField
import dev.doona.android.designsystem.rv.rememberRvRowWindow
import dev.doona.android.designsystem.rv.rvRowsTop
import dev.doona.android.feature.model.RV_BLOCK
import dev.doona.android.feature.model.RV_DIRECT
import dev.doona.android.feature.nodes.ui.rvNodeTitle
import dev.doona.android.honk.HonkGroupConfig
import dev.doona.android.honk.HonkGroupPolicy

/** The policies the editor offers, honk's `kind` each with the label the templates use and a glyph. */
internal enum class RvGroupPolicyKind(val kind: String, @param:StringRes val label: Int, @param:DrawableRes val glyph: Int) {
    Selector("selector", R.string.policy_kind_selector, R.drawable.rv_sym_touch_app),
    UrlTest("urltest", R.string.policy_kind_urltest, R.drawable.rv_sym_bolt),
    LoadBalance("loadbalance", R.string.policy_kind_loadbalance, R.drawable.rv_sym_call_split),
    Fallback("fallback", R.string.policy_kind_fallback, R.drawable.rv_sym_arrow_downward),
    Score("score", R.string.policy_kind_score, R.drawable.rv_sym_speed),
}

/** Which of the group's options a picker sets: `default` (a member's id), `final` (an outbound's name) or `exit` (a node's). */
internal enum class RvGroupOption { Default, Final, Exit }

/**
 * The group editor, in the rule editor's grammar: the large title; 名稱 and 成員, edited in place through [onName] and
 * [onMembers] where honk takes them, else opened in the file that writes them ([onOpenSource]); 策略, honk's five
 * policies as radio rows, 新增成員 opening its page ([onAddMember]); 選項 with 預設, 全部不可用時 and 出口節點, each opening its
 * picker ([onPick]), and UDP 跟隨 TCP's switch; and 套用 at the
 * bottom, on once something changed, asking first when the members change. A [banner] (a write honk did not take, a
 * failed read) heads the page. A [read] with no revision is a group not yet written: 新增群組, whose 建立 is on with a name
 * and a member while [canCreate]. While [busy], honk is taking the change. Before the first read ([read] and [draft] null; [creating] says which title) the page
 * is its title, under it a failed read's [banner] alone, and the form fades in under the same title once read.
 */
@Composable
internal fun RvGroupEditPage(
    name: String,
    members: List<RvGroupMember>,
    read: HonkGroupConfig?,
    draft: HonkGroupConfig?,
    onChange: (HonkGroupConfig) -> Unit,
    onBack: () -> Unit,
    onApply: () -> Unit,
    onOpenSource: () -> Unit,
    onPick: (RvGroupOption) -> Unit,
    banner: RvNotice? = null,
    onName: ((String) -> Unit)? = null,
    nameError: String? = null,
    available: List<RvGroupMember> = emptyList(),
    onMembers: ((List<String>) -> Unit)? = null,
    onAddMember: () -> Unit = {},
    creating: Boolean = read != null && read.revision == null,
    canCreate: Boolean = false,
    busy: Boolean = false,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(if (creating) R.string.rv_group_new else R.string.rv_group_edit_title)
    var replacing by rememberSaveable { mutableStateOf(false) }
    RvScrollPage(
        title,
        insets,
        onBack = onBack,
        bottomAction = if (read == null || draft == null) null else ({ ApplyButton(read, draft, name, members, nameError, creating, canCreate, busy, { replacing = true }, onApply) }),
    ) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        RvBannerSlot(banner)
        // Before the first read the title stands alone, over a failed read's banner; the form fades in under it.
        RvSkeletonFade(read == null || draft == null, {}) {
            if (read != null && draft != null) {
                Column(Modifier.fillMaxWidth()) {
                    NameSection(name, onName, nameError, creating, onOpenSource)
                    RvSectionTitle(stringResource(R.string.rv_group_edit_policy), Modifier.padding(horizontal = RvSpace.gutter))
                    RvGutter { PolicyCard(draft.policy.kind) { onChange(draft.copy(policy = policy(read, it))) } }
                    RvSectionTitle(stringResource(R.string.rv_group_edit_members), Modifier.padding(horizontal = RvSpace.gutter))
                    RvGutter { MembersCard(members, available, onMembers, onAddMember) }
                    if (onName == null || onMembers == null) RvFootnote(stringResource(R.string.rv_group_edit_in_source))
                    RvSectionTitle(stringResource(R.string.rv_group_edit_options), Modifier.padding(horizontal = RvSpace.gutter))
                    RvGutter { OptionsCard(members, read, draft, onChange, onPick) }
                }
            }
        }
    }
    RvConfirmSheet(
        visible = replacing,
        title = stringResource(R.string.rv_group_members_replace_title),
        body = stringResource(R.string.rv_group_members_replace_body),
        confirm = stringResource(R.string.rv_policy_apply),
        dismiss = stringResource(R.string.rv_cancel),
        onConfirm = {
            replacing = false
            onApply()
        },
        onDismiss = { replacing = false },
    )
}

/**
 * 套用, on once [draft] differs from [read] with a name and no name error; a change of the members asks first
 * ([onReplace]) and needs a member left. A new group's is 建立, on with a name, no name error and a member while
 * [canCreate]; named and with no member (all removed, for a group that has some), a line over it says why it is off.
 */
@Composable
private fun ApplyButton(
    read: HonkGroupConfig,
    draft: HonkGroupConfig,
    name: String,
    members: List<RvGroupMember>,
    nameError: String?,
    creating: Boolean,
    canCreate: Boolean,
    busy: Boolean,
    onReplace: () -> Unit,
    onApply: () -> Unit,
) {
    val replaces = draft.config.memberIds != read.config.memberIds
    val changed = if (creating) canCreate && members.isNotEmpty() else draft != read && (members.isNotEmpty() || !replaces)
    val ready = changed && name.isNotBlank() && nameError == null
    val noMember = (creating || replaces) && name.isNotBlank() && nameError == null && members.isEmpty()
    RvActionHint(if (noMember) stringResource(R.string.rv_group_needs_member) else null)
    RvPrimaryButton(stringResource(if (creating) R.string.rv_list_create else R.string.rv_policy_apply), if (replaces) onReplace else onApply, enabled = ready, busy = busy)
}

/** 名稱, edited in place through [onName] where honk takes it, then the row that opens the file that writes the group. */
@Composable
private fun NameSection(name: String, onName: ((String) -> Unit)?, nameError: String?, creating: Boolean, onOpenSource: () -> Unit) {
    RvGutter {
        RvTextField(
            value = name,
            onValueChange = onName ?: {},
            label = stringResource(R.string.rv_group_edit_name),
            error = nameError,
            input = RvFieldInputOptions(enabled = onName != null),
        )
    }
    Spacer(Modifier.height(RvSpace.cardGap))
    RvGutter {
        RvCard { RvSettingsNavRow(stringResource(if (creating) R.string.rv_config_title else R.string.rv_config_edit_source), R.drawable.rv_sym_edit, onOpenSource) }
    }
}

/** 成員: each member, removable through [onMembers] where honk takes them, then 新增成員 while any is left to add. */
@Composable
private fun MembersCard(members: List<RvGroupMember>, available: List<RvGroupMember>, onMembers: ((List<String>) -> Unit)?, onAddMember: () -> Unit) {
    val window = rememberRvRowWindow()
    RvCard(Modifier.rvRowsTop(window)) {
        // A member added or removed grows in or shrinks out where it stands, as a list's row does.
        RvItems(members, { it.id }, window = window) { member -> MemberRow(member, onMembers?.let { change -> { change(members.filterNot { it.id == member.id }.map { it.id }) } }) }
        RvAddRow(stringResource(R.string.rv_group_edit_add_member), onAddMember.takeIf { onMembers != null && members.size < available.size })
    }
}

/**
 * 新增成員, the editor's page of the [available] groups and nodes not yet among [members]: a tap adds it ([onMembers]
 * with the new list) and goes back ([onBack]); the search field leaves those whose name holds what is typed. Until they are read (null) the page is its title, the list fading in under it.
 */
@Composable
internal fun RvGroupMembersPage(available: List<RvGroupMember>?, members: List<RvGroupMember>?, onMembers: (List<String>) -> Unit, onBack: () -> Unit) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val add = stringResource(R.string.rv_group_edit_add_member)
    var query by rememberSaveable { mutableStateOf("") }
    RvScrollPage(add, insets, onBack = onBack) { block ->
        RvPageHeader(add, block, insets, control = { RvSearchField(null, query, { query = it }, Modifier.fillMaxWidth()) })
        RvSkeletonFade(available == null || members == null, {}) {
            if (available != null && members != null) {
                val memberIds = remember(members) { members.mapTo(HashSet()) { it.id } }
                val search = query.trim()
                val found = available.filter { it.id !in memberIds && it.name.contains(search, ignoreCase = true) }
                RvGutter {
                    if (found.isEmpty()) {
                        RvEmptyCaption(stringResource(R.string.rv_group_no_match), stringResource(R.string.rv_conn_none_line))
                    } else {
                        val window = rememberRvRowWindow()
                        RvCard(Modifier.rvRowsTop(window)) {
                            RvItems(found, { it.id }, window = window, folds = emptySet()) { member ->
                                RvRow({ MemberMark(member) }, member.title(), null, onClick = {
                                    onMembers(members.map { it.id } + member.id)
                                    onBack()
                                }, titleKeepWords = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The picker of [option]: 未設定 and the group's members for 預設; 未設定, 直連, 拒絕 and the [outbounds] for
 * 全部不可用時; 未設定 and the [outbounds] (the nodes) for 出口節點; as radio rows in one card. A tap sets it in [draft]
 * and goes back ([onBack]). Until the [draft] is read (null) the page is its title, the choices fading in under it.
 */
@Composable
internal fun RvGroupOptionPage(
    option: RvGroupOption,
    members: List<RvGroupMember>,
    draft: HonkGroupConfig?,
    onChange: (HonkGroupConfig) -> Unit,
    onBack: () -> Unit,
    outbounds: List<String>,
) {
    val insets = LocalFrameInsets.current ?: WindowInsets.systemBars
    val title = stringResource(
        when (option) {
            RvGroupOption.Default -> R.string.rv_group_edit_default
            RvGroupOption.Final -> R.string.rv_group_edit_final
            RvGroupOption.Exit -> R.string.rv_group_edit_exit
        },
    )
    RvScrollPage(title, insets, onBack = onBack) { titleBlock ->
        RvLargeTitle(title, titleBlock, insets)
        RvSkeletonFade(draft == null, {}) { if (draft != null) OptionChoices(option, members, draft, onChange, onBack, outbounds) }
    }
}

/** [RvGroupOptionPage]'s choices of [option] on the read [draft], in one card. */
@Composable
private fun OptionChoices(option: RvGroupOption, members: List<RvGroupMember>, draft: HonkGroupConfig, onChange: (HonkGroupConfig) -> Unit, onBack: () -> Unit, outbounds: List<String>) {
    val chosen = when (option) {
        RvGroupOption.Default -> draft.config.defaultMemberId
        RvGroupOption.Final -> draft.config.finalOutbound
        RvGroupOption.Exit -> draft.config.exit
    }
    // 預設 names a member by id, 全部不可用時 and 出口節點 an outbound by name.
    val choices: List<Pair<String?, RvGroupMember?>> = remember(option, members, outbounds) {
        listOf(null to null) + when (option) {
            RvGroupOption.Default -> members.map { it.id to it }
            RvGroupOption.Final -> (listOf(RV_DIRECT, RV_BLOCK) + outbounds).distinct().map { it to null }
            RvGroupOption.Exit -> outbounds.distinct().map { it to null }
        }
    }
    val window = rememberRvRowWindow()
    RvGutter {
        RvSettingsRadioCard(Modifier.rvRowsTop(window)) {
            RvItems(choices, { it.first ?: Unit }, window = window, folds = emptySet()) { (value, member) ->
                val label = when {
                    value == null -> stringResource(R.string.rv_group_edit_unset)
                    member != null -> member.title()
                    option == RvGroupOption.Final && value == RV_DIRECT -> stringResource(R.string.mode_direct)
                    option == RvGroupOption.Final && value == RV_BLOCK -> stringResource(R.string.rv_policy_reject)
                    else -> value
                }
                val pick = {
                    onChange(
                        when (option) {
                            RvGroupOption.Default -> draft.copy(config = draft.config.copy(defaultMemberId = value))
                            RvGroupOption.Final -> draft.copy(config = draft.config.copy(finalOutbound = value))
                            RvGroupOption.Exit -> draft.copy(config = draft.config.copy(exit = value))
                        },
                    )
                    onBack()
                }
                RvRadioRow({ ChoiceMark(value, members) }, label, value == chosen, titleKeepWords = false, onSelect = pick)
            }
        }
    }
}

/** The policies `tcp_udp_affinity` has an effect on: honk's selector and loadbalance ignore it. */
private val UDP_AFFINITY_KINDS = setOf(RvGroupPolicyKind.UrlTest, RvGroupPolicyKind.Fallback, RvGroupPolicyKind.Score).map { it.kind }

/**
 * 預設, 全部不可用時 and 出口節點, each opening its picker ([onPick]); 出口節點 only where honk takes it. Then UDP 跟隨 TCP,
 * where honk takes it and the policy heeds it; on again, it is what [read] had unless that was off.
 */
@Composable
private fun OptionsCard(members: List<RvGroupMember>, read: HonkGroupConfig, draft: HonkGroupConfig, onChange: (HonkGroupConfig) -> Unit, onPick: (RvGroupOption) -> Unit) {
    RvCard {
        val default = members.firstOrNull { it.id == draft.config.defaultMemberId }?.name
        RvRow({ RvIconDisc(R.drawable.rv_sym_check) }, stringResource(R.string.rv_group_edit_default), default ?: stringResource(R.string.rv_group_edit_unset), onClick = { onPick(RvGroupOption.Default) }) { RvChevron() }
        RvRow({ RvIconDisc(R.drawable.rv_sym_directions) }, stringResource(R.string.rv_group_edit_final), outboundName(draft.config.finalOutbound), onClick = { onPick(RvGroupOption.Final) }) { RvChevron() }
        val pickExit = { onPick(RvGroupOption.Exit) }.takeIf { read.writes("exit") }
        // A group not yet written (no revision) has no exit to show until honk takes one.
        val exit = if (read.revision == null && pickExit == null) RV_NO_VALUE else draft.config.exit ?: stringResource(R.string.rv_group_edit_unset)
        RvRow({ RvIconDisc(R.drawable.rv_sym_vpn_lock) }, stringResource(R.string.rv_group_edit_exit), exit, onClick = pickExit) { if (pickExit != null) RvChevron() }
        if (read.writes("tcp_udp_affinity") && draft.policy.kind in UDP_AFFINITY_KINDS) {
            val restored = if (read.config.tcpUdpAffinity == false) true else read.config.tcpUdpAffinity
            RvSwitchRow(R.drawable.rv_sym_link, stringResource(R.string.rv_group_edit_udp_affinity), draft.config.tcpUdpAffinity != false, stringResource(R.string.rv_group_edit_udp_affinity_sub)) { on ->
                onChange(draft.copy(config = draft.config.copy(tcpUdpAffinity = if (on) restored else false)))
            }
        }
    }
}

/** The five policies as radio rows, each with its glyph. */
@Composable
private fun PolicyCard(kind: String, onPolicy: (RvGroupPolicyKind) -> Unit) {
    RvSettingsRadioCard {
        RvGroupPolicyKind.entries.forEach { p ->
            RvRadioRow(p.glyph, stringResource(p.label), p.kind == kind) { onPolicy(p) }
        }
    }
}

@Composable
private fun MemberRow(member: RvGroupMember, remove: (() -> Unit)?) {
    val subtitle = stringResource(if (member.group) R.string.rv_group_edit_member_group else R.string.rv_group_member_node)
    RvRow({ MemberMark(member) }, member.title(), subtitle, titleKeepWords = false) {
        RvRemoveButton(stringResource(R.string.rv_list_remove, member.name), remove)
    }
}

/** The member's row title: a node's drops the emoji its flag draws, as every node row's does. */
@Composable
private fun RvGroupMember.title(): String = if (group) name else rvNodeTitle(name, null)

@Composable
private fun MemberMark(member: RvGroupMember) = if (member.group) RvIconDisc(R.drawable.rv_sym_account_tree) else RvFlag(member.flag, RvSize.rowDisc)

/** A choice's mark: a member's, 直連's arrow, 拒絕's block, or nothing set. */
@Composable
private fun ChoiceMark(value: String?, members: List<RvGroupMember>) {
    val member = members.firstOrNull { it.id == value || it.name == value }
    when {
        member != null -> MemberMark(member)
        value == RV_DIRECT -> RvIconDisc(R.drawable.rv_sym_arrow_right_alt)
        value == RV_BLOCK -> RvIconDisc(R.drawable.rv_sym_block)
        else -> RvIconDisc(R.drawable.rv_sym_check)
    }
}

/** `final` as the page says it: 直連, 拒絕, the outbound's name, or 未設定. */
@Composable
private fun outboundName(value: String?): String = when (value) {
    null -> stringResource(R.string.rv_group_edit_unset)
    RV_DIRECT -> stringResource(R.string.mode_direct)
    RV_BLOCK -> stringResource(R.string.rv_policy_reject)
    else -> value
}

/** [kind] as honk's policy: the one read keeps the word its file writes; another is written as honk names it. */
private fun policy(read: HonkGroupConfig, kind: RvGroupPolicyKind): HonkGroupPolicy =
    if (read.policy.kind == kind.kind) read.policy else HonkGroupPolicy(kind.kind, kind.kind)
