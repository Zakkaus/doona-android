package dev.doona.android.honk

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal const val UPSTREAMS_PATH = "/api/v1/x-honk/dns/upstreams"

/**
 * `GET /x-honk/dns/upstreams` as honk answers it for the files of the `GET /config` body [config]: each line of their
 * `dns.upstream` blocks at its span, in name order.
 */
internal fun declaredUpstreams(config: String): String {
    val read = Json.parseToJsonElement(config).jsonObject
    val upstreams = read.getValue("sources").jsonArray.map { it.jsonObject }.flatMap { source ->
        fun text(key: String) = source.getValue(key).jsonPrimitive.content
        val content = text("content")
        val lines = content.lines()
        daeBlock(content, "dns", "upstream")?.mapNotNull { index ->
            val code = daeCode(lines[index]).ifEmpty { return@mapNotNull null }
            val start = lines[index].substringBefore(code).encodeToByteArray().size + 1
            code.substringBefore(':').trim() to buildJsonObject {
                put("source_id", text("id"))
                put("content_sha256", text("content_sha256"))
                putJsonObject("span") {
                    put("start_line", index + 1)
                    put("start_column", start)
                    put("end_line", index + 1)
                    put("end_column", start + code.encodeToByteArray().size)
                }
            }
        }.orEmpty()
    }
    return buildJsonObject {
        put("generation_id", read.getValue("generation_id"))
        put(
            "upstreams",
            JsonArray(
                upstreams.sortedBy { it.first }.map { (name, at) ->
                    buildJsonObject {
                        put("name", name)
                        put("scheme", "udp")
                        put("host", JsonNull)
                        put("port", JsonNull)
                        put("path_present", false)
                        put("source", at)
                    }
                },
            ),
        )
    }.toString()
}
