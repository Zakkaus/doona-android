package dev.doona.android.buildlogic

private const val NUMBER = "(?:0|[1-9][0-9]*)"
private const val PRE_ID = "(?:$NUMBER|[0-9]*[a-zA-Z-][0-9a-zA-Z-]*)"
private val versionTag = Regex(
    """v(0|[1-9][0-9]{0,5})\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)(?:-$PRE_ID(?:\.$PRE_ID)*)?(?:\+[0-9a-zA-Z-]+(?:\.[0-9a-zA-Z-]+)*)?""",
)
private val describeSuffix = Regex("""-([0-9]+)-g([0-9a-f]+)$""")

fun apkVersion(gitRef: String?, describe: () -> String): Pair<String, Int> {
    val releaseTag = gitRef?.takeIf { it.startsWith("refs/tags/v") }?.removePrefix("refs/tags/")
    val described = releaseTag ?: describe().trim()
    val suffix = if (releaseTag == null) describeSuffix.find(described) else null
    val tag = if (suffix == null) described else described.substring(0, suffix.range.first)
    val version = versionTag.matchEntire(tag)
    if (version != null) {
        val (major, minor, patch) = version.destructured
        val code = major.toInt() * 10_000L + minor.toInt() * 100 + patch.toInt()
        if (code <= 2_100_000_000) {
            val name = tag.removePrefix("v")
            val codeInt = code.toInt().coerceAtLeast(1)
            if (suffix == null || suffix.groupValues[1] == "0") return name to codeInt
            val (count, sha) = suffix.destructured
            return "$name${if ('+' in name) "." else "+"}dev.$count.g$sha" to codeInt
        }
    }

    require(releaseTag == null) { "Unsupported APK release tag: $releaseTag" }
    return "0.0.0-dev" to 1
}
