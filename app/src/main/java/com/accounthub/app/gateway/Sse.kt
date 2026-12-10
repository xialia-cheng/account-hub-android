package com.accounthub.app.gateway

import kotlinx.serialization.json.JsonObject
import okio.BufferedSource
import java.io.IOException

internal data class SseFrame(val event: String? = null, val data: String, val id: String? = null) {
    val isPing: Boolean get() = event == "ping"

    fun encode(): String = buildString {
        id?.let { append("id: ").appendLine(it) }
        event?.let { append("event: ").appendLine(it) }
        data.lineSequence().forEach { append("data: ").appendLine(it) }
        appendLine()
    }

    companion object {
        fun json(json: JsonObject, event: String? = null) = SseFrame(event, json.toString())
    }
}

internal class SseReader(private val source: BufferedSource) {
    fun read(): SseFrame? {
        var event: String? = null
        var id: String? = null
        val data = mutableListOf<String>()
        var chars = 0
        while (!source.exhausted()) {
            val line = source.readUtf8LineStrict(1024L * 1024)
            if (line.startsWith(':')) continue
            if (line.isEmpty()) {
                if (data.isNotEmpty()) return SseFrame(event, data.joinToString("\n"), id)
                event = null
                id = null
                chars = 0
                continue
            }
            chars += line.length + 1
            if (chars > 2 * 1024 * 1024) throw IOException("SSE frame too large")
            val field = line.substringBefore(':')
            val value = line.substringAfter(':', "").removePrefix(" ")
            when (field) {
                "event" -> event = value
                "data" -> data += value
                "id" -> id = value
            }
        }
        if (data.isNotEmpty()) throw IOException("Incomplete SSE event")
        return null
    }
}
