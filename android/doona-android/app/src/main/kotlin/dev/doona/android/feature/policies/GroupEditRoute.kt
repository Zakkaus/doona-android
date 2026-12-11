package dev.doona.android.feature.policies

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.SavedStateHandleSaveableApi
import androidx.lifecycle.viewmodel.compose.saveable
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.doona.android.R
import dev.doona.android.app.afterSwitch
import dev.doona.android.app.localNetwork
import dev.doona.android.app.nativeApi
import dev.doona.android.app.saveMode
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.RvActionHaptic
import dev.doona.android.feature.RvRejectHaptic
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.model.RV_BLOCK
import dev.doona.android.feature.model.RV_DIRECT
import dev.doona.android.feature.model.text
import dev.doona.android.feature.rereads
import dev.doona.android.feature.settings.changeBanner
import dev.doona.android.feature.settings.readBanner
import dev.doona.android.honk.GroupCapabilities
import dev.doona.android.honk.HonkGroupConfig
import dev.doona.android.honk.HonkGroupCreate
import dev.doona.android.honk.HonkGroupOptions
import dev.doona.android.honk.HonkGroupPolicy
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeCatalog
import dev.doona.android.honk.NativeGroupConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The group editor in the app, on honk's group [groupId]: it leaves ([onDone] with the group's id, new after a rename)
 * once honk took the change; 名稱 and 成員 change in place where honk takes them, else open the file that writes them
 * ([onOpenSource] with its path); 新增成員 ([onAddMember]) and 預設, 全部不可用時 and 出口節點 ([onPick]) open their page,
 * which changes this editor's draft ([GroupMembersRoute], [GroupOptionRoute]).
 */
@Composable
internal fun GroupEditRoute(
    groupId: String,
    onBack: () -> Unit,
    onDone: (String) -> Unit,
    onOpenSource: (String) -> Unit,
    onPick: (RvGroupOption) -> Unit,
    onAddMember: () -> Unit,
) {
    GroupEditRoute(editor(groupId), onBack, onOpenSource, onDone, onPick, onAddMember)
}

/** The group editor on a given [viewModel], for a caller (a test) that makes its own. */
@Composable
internal fun GroupEditRoute(
    viewModel: GroupEditViewModel,
    onBack: () -> Unit,
    onOpenSource: (String) -> Unit = {},
    onDone: (String) -> Unit = { onBack() },
    onPick: (RvGroupOption) -> Unit = {},
    onAddMember: () -> Unit = {},
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(ui.done) { ui.done?.let(onDone) }
    // 儲存 is felt once honk took it (a group gone meanwhile leaves the same way, unfelt); a refused write rejects.
    val applied = rememberSaveable { booleanArrayOf(false) }
    RvActionHaptic(ui.done) { _, now -> HapticFeedbackType.Confirm.takeIf { now != null && applied[0] } }
    RvRejectHaptic(ui.writeFailure)
    val read = ui.read
    val draft = ui.draft
    val name = draft?.name?.trim().orEmpty()
    // One page from the first wait on: the title alone, over a failed first read's banner, until the group is read; a
    // read again that failed for a passing reason is its banner over the group being edited.
    RvGroupEditPage(
        draft?.name.orEmpty(),
        draft?.let { ui.members(it) }.orEmpty(),
        read,
        draft,
        viewModel::change,
        onBack = onBack,
        onApply = {
            applied[0] = true
            viewModel.apply()
        },
        onOpenSource = { ui.source?.let(onOpenSource) },
        onPick = onPick,
        banner = ui.writeFailure?.let { changeBanner(stringResource(R.string.rv_config_apply_failed), it, viewModel::retryWrite) } ?: ui.readFailure?.let { readBanner(it, viewModel::retry) },
        onName = draft?.let { d -> { it: String -> viewModel.change(d.copy(name = it)) } }?.takeIf { read?.writes("name") == true },
        nameError = when {
            read == null || name == read.name -> null
            ui.available.any { it.group && it.name == name } -> stringResource(R.string.rv_group_name_taken)
            !rvGroupNameValid(name) -> stringResource(R.string.rv_group_name_invalid)
            else -> null
        },
        available = ui.available,
        onMembers = draft?.let { d -> { ids: List<String> -> viewModel.change(d.withMembers(ids)) } }?.takeIf { read?.writes("member_ids") == true },
        onAddMember = onAddMember,
        busy = ui.writing,
    )
}

/**
 * 新增群組, from 策略's 新增: the editor on [NewGroupViewModel]'s draft, with 策略's profile for what it can hold. Its
 * pickers are [GroupMembersRoute] and [GroupOptionRoute] with no group id; [onConfig] opens 設定檔. It leaves ([onBack])
 * once honk took the new group, which 策略 reads as it comes back.
 */
@Composable
internal fun GroupNewRoute(onBack: () -> Unit, onPick: (RvGroupOption) -> Unit, onAddMember: () -> Unit, onConfig: () -> Unit) =
    GroupNewRoute(policies(), nativeApi(), onBack, onPick, onAddMember, onConfig)

/** 新增群組 on a given 策略 [policies] and honk [api] (called on [io]), for a caller (a test) that makes its own. */
@Composable
internal fun GroupNewRoute(
    policies: PoliciesViewModel,
    api: NativeApi,
    onBack: () -> Unit,
    onPick: (RvGroupOption) -> Unit,
    onAddMember: () -> Unit,
    onConfig: () -> Unit,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    val model: NewGroupViewModel = viewModel()
    LaunchedEffect(Unit) { model.readCapability(api, io) }
    LaunchedEffect(model.done) { if (model.done) onBack() }
    // As 儲存: felt once honk took the group; a refused one rejects.
    RvActionHaptic(model.done) { _, now -> HapticFeedbackType.Confirm.takeIf { now } }
    RvRejectHaptic(model.failure)
    // Until 策略's profile is read, the page is its title alone; the form then fades in under it.
    val new = newGroup(policies)
    val create: () -> Unit = { new?.let { model.create(api, it.request(), io) } }
    // A change honk may have taken, or that met one made elsewhere, reads 策略 again before another try.
    val retry = {
        if (model.failure?.rereads == true) {
            model.failure = null
            policies.load()
        } else {
            create()
        }
    }
    RvGroupEditPage(
        new?.name.orEmpty(), new?.members.orEmpty(), new?.draft, new?.draft, new?.onChange ?: {}, onBack,
        onApply = create,
        onOpenSource = onConfig, onPick = onPick,
        banner = model.failure?.let { changeBanner(stringResource(R.string.rv_group_create_failed), it, retry) },
        onName = new?.onName,
        nameError = when {
            new?.taken == true -> stringResource(R.string.rv_group_name_taken)
            new?.invalid == true -> stringResource(R.string.rv_group_name_invalid)
            else -> null
        },
        available = new?.available.orEmpty(), onMembers = new?.onMembers, onAddMember = onAddMember, creating = true,
        canCreate = model.canCreate, busy = model.creating,
    )
}

/** 新增成員 of the editor of group [groupId], or of 新增群組 when it is null: it changes that editor's draft. */
@Composable
internal fun GroupMembersRoute(groupId: String?, onBack: () -> Unit) =
    if (groupId != null) GroupMembersRoute(editor(groupId), null, onBack) else GroupMembersRoute(null, policies(), onBack)

/** 新增成員 on the given existing group's [editor], or else 新增群組's on [policies], for a caller (a test) that makes its own. */
@Composable
internal fun GroupMembersRoute(editor: GroupEditViewModel?, policies: PoliciesViewModel?, onBack: () -> Unit) {
    // Until the draft is read (a restored page), the page is its title alone; the list fades in under it.
    val group = groupDraft(editor, policies)
    RvGroupMembersPage(group?.available, group?.members, group?.onMembers ?: {}, onBack)
}

/** The picker of [option] for the editor of group [groupId], or of 新增群組 when it is null, on that editor's draft. */
@Composable
internal fun GroupOptionRoute(groupId: String?, option: RvGroupOption, onBack: () -> Unit) =
    if (groupId != null) GroupOptionRoute(editor(groupId), null, option, onBack) else GroupOptionRoute(null, policies(), option, onBack)

/** The picker of [option] on the given existing group's [editor], or else 新增群組's on [policies], for a caller (a test) that makes its own. */
@Composable
internal fun GroupOptionRoute(editor: GroupEditViewModel?, policies: PoliciesViewModel?, option: RvGroupOption, onBack: () -> Unit) {
    // Until the draft is read (a restored page), the page is its title alone; the choices fade in under it.
    val group = groupDraft(editor, policies)
    val exits = group?.exits?.takeIf { option == RvGroupOption.Exit }
    RvGroupOptionPage(option, exits ?: group?.members.orEmpty(), group?.draft, group?.onChange ?: {}, onBack, exits?.map { it.name } ?: group?.outbounds.orEmpty())
}

@Composable
private fun editor(groupId: String): GroupEditViewModel = viewModel(factory = GroupEditViewModel.factory(nativeApi(), groupId))

@Composable
private fun policies(): PoliciesViewModel = viewModel(factory = PoliciesViewModel.factory(nativeApi(), localNetwork(), afterSwitch(), saveMode()))

/**
 * 新增群組's draft, kept among 策略's ViewModels so 新增群組 and its pickers, each a page of its own, change one draft;
 * 策略's 新增 starts it afresh ([reset]). In [saved], so a process that dies on 新增群組 brings the draft back with it.
 * 建立 sends it ([create]) once honk says it takes new groups ([canCreate]).
 */
@OptIn(SavedStateHandleSaveableApi::class)
internal class NewGroupViewModel(saved: SavedStateHandle) : ViewModel() {
    var name by saved.saveable { mutableStateOf("") }
    var ids by saved.saveable { mutableStateOf(emptyList<String>()) }
    var kind by saved.saveable { mutableStateOf(RvGroupPolicyKind.Selector.kind) }
    var default by saved.saveable { mutableStateOf<String?>(null) }
    var final by saved.saveable { mutableStateOf<String?>(null) }
    var exit by saved.saveable { mutableStateOf<String?>(null) }

    var canCreate by mutableStateOf(false)
        private set
    var creating by mutableStateOf(false)
        private set
    var done by mutableStateOf(false)
        private set

    /** Why honk did not take the group last sent. */
    var failure by mutableStateOf<ErrorCode?>(null)
    private var sending: Job? = null

    /** Asks honk whether it takes a new group; no while it does not answer. */
    suspend fun readCapability(api: NativeApi, io: CoroutineDispatcher) {
        canCreate = withContext(io) { runCatching { NativeCatalog(api).canCreateGroups() }.getOrDefault(false) }
    }

    fun create(api: NativeApi, group: HonkGroupCreate, io: CoroutineDispatcher) {
        if (creating) return
        creating = true
        failure = null
        sending = viewModelScope.launch {
            try {
                withContext(io) { NativeGroupConfig(api).createGroup(group) }
                // [creating] stays on while the page leaves, so one draft is sent once.
                done = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error.errorCode()
                creating = false
            }
        }
    }

    /** Applies [change] to the form; the banner of the group last refused goes with it. */
    fun edit(change: NewGroupViewModel.() -> Unit) {
        failure = null
        change()
    }

    fun reset() {
        sending?.cancel()
        creating = false
        done = false
        failure = null
        name = ""
        ids = emptyList()
        kind = RvGroupPolicyKind.Selector.kind
        default = null
        final = null
        exit = null
    }
}

/**
 * What an editor and its pickers work on: its [members], what can be [available] to add, the [draft], how a change of
 * it and of the members lands, the [outbounds] 全部不可用時 lists and [exits], 出口節點's choices.
 */
private class RvGroupDraft(
    val members: List<RvGroupMember>,
    val available: List<RvGroupMember>,
    val draft: HonkGroupConfig,
    val onChange: (HonkGroupConfig) -> Unit,
    val onMembers: (List<String>) -> Unit,
    val outbounds: List<String>,
    val exits: List<RvGroupMember>,
    val name: String = "",
    val onName: ((String) -> Unit)? = null,
    val taken: Boolean = false,
    val invalid: Boolean = false,
) {
    /** 新增群組's draft as the group honk is to create. */
    fun request() = HonkGroupCreate(name.trim(), draft.policy, draft.config.memberIds, draft.config.exit, draft.config.defaultMemberId, draft.config.finalOutbound)
}

/** The nodes 出口節點 can name: honk takes a proxy node there, not a group or its builtin direct and block. */
internal fun List<RvGroupMember>.exitNodes() = filterNot { it.group || it.name == RV_DIRECT || it.name == RV_BLOCK }

/** [name] as honk writes a group's name into the configuration: not blank or reserved, and one word without quotes, braces, colons or comments. */
internal fun rvGroupNameValid(name: String): Boolean {
    val word = name.trim()
    return word.isEmpty() || (word !in RESERVED_GROUP_NAMES && word.none { it.isWhitespace() || it.isISOControl() || it in "{}():#'\"" })
}

private val RESERVED_GROUP_NAMES = setOf("direct", "block", "routing", "must_rules", "control_plane_routing", "asis", "must_direct")

/** [editor]'s draft, or else 新增群組's on [policies]; null until it is read. */
@Composable
private fun groupDraft(editor: GroupEditViewModel?, policies: PoliciesViewModel?): RvGroupDraft? {
    if (editor == null) return newGroup(checkNotNull(policies))
    val ui by editor.uiState.collectAsStateWithLifecycle()
    val draft = ui.draft ?: return null
    return RvGroupDraft(ui.members(draft), ui.available, draft, editor::change, { editor.change(draft.withMembers(it)) }, ui.outbounds, ui.available.exitNodes())
}

/** 新增群組's draft on [policies]' profile, which it reads (again, after the process was restored) until it has one. */
@Composable
private fun newGroup(policies: PoliciesViewModel): RvGroupDraft? {
    val new: NewGroupViewModel = viewModel()
    val ui by policies.uiState.collectAsStateWithLifecycle()
    val profile = ui.profile
    LaunchedEffect(profile == null) { if (profile == null) policies.load() }
    if (profile == null) return null
    val groups = listOfNotNull(profile.main) + profile.groups
    val all = groups.map { RvGroupMember(it.id, it.name.text(), true) } + profile.nodes.map { RvGroupMember(it.id, it.name, false, it.place.flag) }
    val byId = all.associateBy { it.id }
    val members = new.ids.mapNotNull(byId::get)
    val options = HonkGroupOptions(new.default, new.final, members.map { it.id }, new.exit)
    // 出口節點 is open where honk takes the group at all.
    val writes = GroupCapabilities(canSelect = false, canOverride = false, mutableConfig = if (new.canCreate) listOf("exit") else emptyList())
    val draft = HonkGroupConfig(HonkGroupPolicy(new.kind, new.kind), options, capabilities = writes)
    return RvGroupDraft(
        members,
        all,
        draft,
        onChange = {
            new.edit {
                kind = it.policy.kind
                default = it.config.defaultMemberId
                final = it.config.finalOutbound
                exit = it.config.exit
            }
        },
        onMembers = { selected ->
            new.edit {
                ids = selected
                default = default?.takeIf { it in selected }
            }
        },
        outbounds = all.map { it.name },
        exits = all.exitNodes(),
        name = new.name,
        onName = { new.edit { name = it } },
        taken = groups.any { it.name.text() == new.name.trim() },
        invalid = !rvGroupNameValid(new.name),
    )
}

/** The editor's members in [draft]'s order, as this state knows them. */
private fun GroupEditUiState.members(draft: HonkGroupConfig): List<RvGroupMember> {
    val known = (members + available).associateBy { it.id }
    return draft.config.memberIds.mapNotNull(known::get)
}

/** [this] draft with the members [ids], 預設 cleared if its member left. */
private fun HonkGroupConfig.withMembers(ids: List<String>) = copy(config = config.copy(memberIds = ids, defaultMemberId = config.defaultMemberId?.takeIf { it in ids }))
