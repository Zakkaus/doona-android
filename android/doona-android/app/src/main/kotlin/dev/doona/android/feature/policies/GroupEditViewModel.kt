package dev.doona.android.feature.policies

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.doona.android.engine.ErrorCode
import dev.doona.android.feature.errorCode
import dev.doona.android.feature.model.CoreNodePlaces
import dev.doona.android.feature.model.NodePlaces
import dev.doona.android.feature.passing
import dev.doona.android.feature.rereads
import dev.doona.android.honk.Group
import dev.doona.android.honk.HonkGroupConfig
import dev.doona.android.honk.HonkGroupOptions
import dev.doona.android.honk.MemberKind
import dev.doona.android.honk.NativeApi
import dev.doona.android.honk.NativeConfig
import dev.doona.android.honk.NativeGroupConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A member of the group being edited: honk's id and name, a node's flag, or a nested group. */
@Immutable
internal data class RvGroupMember(val id: String, val name: String, val group: Boolean, val flag: String? = null)

/**
 * What the group editor shows: the group's [members] as honk lists them, the nodes and other groups it can
 * take as members ([available]), the file that writes them ([source]), and the group's config as read ([read]) and as
 * changed ([draft]); null until read. Why a write or the read failed; [writing] while a
 * write runs; [done], the group's id, once honk took the change
 * (a new id after a rename), or the group is gone.
 */
@Immutable
internal data class GroupEditUiState(
    val members: List<RvGroupMember> = emptyList(),
    val available: List<RvGroupMember> = emptyList(),
    val outbounds: List<String> = emptyList(),
    val source: String? = null,
    val read: HonkGroupConfig? = null,
    val draft: HonkGroupConfig? = null,
    val writeFailure: ErrorCode? = null,
    val readFailure: ErrorCode? = null,
    val done: String? = null,
    val writing: Boolean = false,
)

/**
 * The group editor (the group page's 編輯) on honk's native API: it reads the group and `GET /groups/{id}` on [io], and
 * 套用 sends what changed as honk's PATCH. The name, the members and the exit change only where honk's
 * `mutable_config` lists them; elsewhere the page opens their file (owner, q-group-edit-scope 2026-11-26).
 * After a rename, the rules paused in the files that send to the group are written with its new name.
 */
internal class GroupEditViewModel(
    private val api: NativeApi,
    private var groupId: String,
    private val places: NodePlaces = CoreNodePlaces,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val state = MutableStateFlow(GroupEditUiState())
    val uiState: StateFlow<GroupEditUiState> = state.asStateFlow()
    private var reading: Job? = null

    /** The names the group had before the renames honk took here, which paused rules may still send to. */
    private val formerNames = mutableSetOf<String>()

    /** The draft honk took whose paused rules are still to be written: 重試 then makes that write alone. */
    private var unwritten: HonkGroupConfig? = null

    init {
        retry()
    }

    /** Reads the group again; what the user changed stays over it. */
    fun retry() = read(state.value.read?.takeIf { state.value.draft != null })

    /**
     * The write banner's 重試: a change honk could not take now is sent again; one that met a change made elsewhere, or
     * that honk may have taken, reads the group again first, keeping what the user changed. After a rename honk took,
     * the failure has already read the group, so what is left is written at once: with only the paused rules' write
     * left, that write, and the page stays when the draft was edited since.
     */
    fun retryWrite() {
        val taken = unwritten
        val read = state.value.read
        val reread = formerNames.isEmpty() && state.value.writeFailure?.rereads == true
        when {
            taken != null -> send({ it.draft == taken || it.draft == it.read }, { code -> state.update { it.copy(writeFailure = code) } }) { writePaused(taken) }
            reread && read != null && state.value.draft != null -> read(read)
            else -> apply()
        }
    }

    private fun read(before: HonkGroupConfig? = null) {
        reading?.cancel()
        reading = viewModelScope.launch { load(before) }
    }

    fun change(draft: HonkGroupConfig) = state.update { it.copy(draft = draft) }

    fun apply() {
        val read = state.value.read ?: return
        val draft = state.value.draft ?: return
        unwritten = null
        send({ true }, { failed(it, read) }) { write(read, draft) }
    }

    /** Runs [action] on [io]; once it lands the page leaves if [leaves] says so; [onFailure] hears why it did not. */
    private fun send(leaves: (GroupEditUiState) -> Boolean, onFailure: suspend (ErrorCode) -> Unit, action: suspend () -> Unit) {
        state.update { it.copy(writeFailure = null, writing = true) }
        viewModelScope.launch {
            try {
                withContext(io) { action() }
                state.update { if (leaves(it)) it.copy(done = groupId) else it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onFailure(error.errorCode())
            } finally {
                state.update { it.copy(writing = false) }
            }
        }
    }

    /** Sends the change, then renames the group in the paused rules that still send to a name it had. */
    private suspend fun write(read: HonkGroupConfig, draft: HonkGroupConfig) {
        groupId = NativeGroupConfig(api).write(groupId, read, draft)
        if (draft.name != read.name) formerNames += read.name
        if (formerNames.isNotEmpty()) writePaused(draft)
    }

    private suspend fun writePaused(taken: HonkGroupConfig) {
        unwritten = taken
        NativeConfig(api).renamePaused(formerNames, taken.name)
        formerNames.clear()
        unwritten = null
    }

    /**
     * A rename honk took stands: the page reads the renamed group again, so 重試 and 套用 write over it. Of a draft
     * honk took, only what was edited since is kept over that read.
     */
    private suspend fun failed(code: ErrorCode, read: HonkGroupConfig) {
        val renamed = formerNames.isNotEmpty()
        if (renamed) load(unwritten ?: read)
        state.update { if (code == ErrorCode.NotFound && !renamed) it.copy(done = groupId) else it.copy(writeFailure = code) }
    }

    /**
     * Reads the group; with [before], the config the draft was made on, the draft as it is when the read lands (edits made
     * while it ran included) keeps only the fields the user changed.
     */
    private suspend fun load(before: HonkGroupConfig? = null) {
        try {
            val next = withContext(io) {
                val read = HonkPolicyRead.read(api)
                val group = read.groups.firstOrNull { it.id == groupId } ?: return@withContext GroupEditUiState(done = groupId)
                val nodes = read.nodes(places)
                val loops = loopingGroups(read.groups, groupId)
                val config = NativeGroupConfig(api).read(groupId)
                val files = NativeConfig(api).config()
                GroupEditUiState(
                    members = group.members.map { RvGroupMember(it.id, it.name, it.kind == MemberKind.Group, nodes[it.id]?.place?.flag) },
                    // The groups first, as in the new group's form: after hundreds of nodes nobody would find them.
                    available = read.groups.filter { it.id !in loops }.map { RvGroupMember(it.id, it.name, true) } +
                        nodes.values.map { RvGroupMember(it.id, it.name, false, it.place.flag) },
                    outbounds = nodes.values.map { it.name } + read.groups.filter { it.id != groupId }.map { it.name },
                    source = (files.sources.firstOrNull { it.id == group.source?.sourceId } ?: files.main).path,
                    read = config,
                    draft = config,
                )
            }
            val draft = state.value.draft
            state.value = if (before == null || next.read == null || draft == null) next else next.copy(draft = kept(next.read, before, draft))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val code = error.errorCode()
            state.update { if (code.passing && it.draft != null) it.copy(writeFailure = null, readFailure = code) else GroupEditUiState(readFailure = code) }
        }
    }

    companion object {
        fun factory(api: NativeApi, groupId: String): ViewModelProvider.Factory = viewModelFactory {
            initializer { GroupEditViewModel(api, groupId) }
        }
    }
}

/** The group [id] and every group that holds it as a member, directly or through others: none of them can become its member. */
private fun loopingGroups(groups: List<Group>, id: String): Set<String> {
    val found = mutableSetOf(id)
    do {
        val holders = groups.filter { it.id !in found && it.members.any { member -> member.kind == MemberKind.Group && member.id in found } }
        found += holders.map { it.id }
    } while (holders.isNotEmpty())
    return found
}

/** [fresh] with the fields [draft] changed from [before] laid over it. */
private fun kept(fresh: HonkGroupConfig, before: HonkGroupConfig, draft: HonkGroupConfig): HonkGroupConfig {
    fun <T> pick(field: (HonkGroupConfig) -> T): T = if (field(draft) != field(before)) field(draft) else field(fresh)
    return fresh.copy(
        name = pick { it.name },
        policy = pick { it.policy },
        config = HonkGroupOptions(
            pick { it.config.defaultMemberId },
            pick { it.config.finalOutbound },
            pick { it.config.memberIds },
            pick { it.config.exit },
            pick { it.config.tcpUdpAffinity },
        ),
    )
}
