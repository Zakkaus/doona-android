package dev.doona.android.feature.model

/**
 * What honk records and how much of it it keeps (`/runtime/settings`). honk holds these in memory only: a restart or a
 * configuration activation puts the modes back to auto and the limits back to their maximum.
 */
internal data class RvRecording(val flows: RvRecorder, val logs: RvRecorder, val dns: RvRecorder, val retentionSeconds: Int)

/** One recorder: whether the configuration [allowed] it, its [mode], whether it records now, and how many [records] it keeps. */
internal data class RvRecorder(val allowed: Boolean, val mode: RvRecordingMode, val active: Boolean, val records: Int)

internal enum class RvRecorderKind { Flows, Logs, Dns }

internal enum class RvRecordingMode { Auto, On, Off }

/** A limit of a [recorder], with the values the page offers. */
internal enum class RvRecordingLimit(val recorder: RvRecorderKind, val choices: List<Int>) {
    FlowRecords(RvRecorderKind.Flows, listOf(256, 512, 1024)),
    Retention(RvRecorderKind.Flows, listOf(60, 120, 300)),
    LogRecords(RvRecorderKind.Logs, listOf(128, 256, 512)),
    DnsRecords(RvRecorderKind.Dns, listOf(128, 256, 512)),
}

/** One change to the recording settings. */
internal sealed interface RvRecordingWrite {
    data class Mode(val recorder: RvRecorderKind, val mode: RvRecordingMode) : RvRecordingWrite

    data class Limit(val limit: RvRecordingLimit, val value: Int) : RvRecordingWrite
}
