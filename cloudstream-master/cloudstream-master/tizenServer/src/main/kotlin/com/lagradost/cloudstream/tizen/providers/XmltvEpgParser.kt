package com.lagradost.cloudstream.tizen.providers

import kotlinx.serialization.Serializable
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory

@Serializable
data class EpgProgramInfo(
    val title: String,
    val description: String? = null,
    val startMs: Long,
    val stopMs: Long
)

data class ChannelEpgWindow(
    val nowPlaying: EpgProgramInfo? = null,
    val upNext: EpgProgramInfo? = null
)

/**
 * Parses standard XMLTV (epg.xml) feeds safely (XXE disabled) and computes
 * Now Playing / Up Next program windows per channel id.
 */
object XmltvEpgParser {

    private val XMLTV_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
    private val XMLTV_COMPACT_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss")

    fun parse(xmlContent: String, nowMs: Long = System.currentTimeMillis()): Map<String, ChannelEpgWindow> {
        if (xmlContent.isBlank()) return emptyMap()
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isExpandEntityReferences = false
        }
        val doc = runCatching {
            factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlContent.toByteArray(Charsets.UTF_8)))
        }.getOrNull() ?: return emptyMap()

        val byChannel = linkedMapOf<String, MutableList<EpgProgramInfo>>()
        val nodes = doc.getElementsByTagName("programme")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val channelId = el.getAttribute("channel")?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val startMs = parseXmltvTimestamp(el.getAttribute("start")) ?: continue
            val stopMs = parseXmltvTimestamp(el.getAttribute("stop")) ?: continue
            if (stopMs <= startMs) continue
            val title = el.getElementsByTagName("title").item(0)?.textContent?.trim()
                ?.takeIf { it.isNotEmpty() } ?: continue
            val desc = el.getElementsByTagName("desc").item(0)?.textContent?.trim()
                ?.takeIf { it.isNotEmpty() }
            byChannel.getOrPut(channelId) { mutableListOf() }
                .add(EpgProgramInfo(title = title, description = desc, startMs = startMs, stopMs = stopMs))
        }

        val result = linkedMapOf<String, ChannelEpgWindow>()
        for ((channelId, programs) in byChannel) {
            val sorted = programs.sortedBy { it.startMs }
            val current = sorted.firstOrNull { nowMs in it.startMs until it.stopMs }
            val next = if (current != null) {
                sorted.firstOrNull { it.startMs >= current.stopMs }
            } else {
                sorted.firstOrNull { it.startMs > nowMs }
            }
            if (current != null || next != null) {
                result[channelId] = ChannelEpgWindow(nowPlaying = current, upNext = next)
            }
        }
        return result
    }

    internal fun parseXmltvTimestamp(raw: String?): Long? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            ZonedDateTime.parse(trimmed, XMLTV_FMT).toInstant().toEpochMilli()
        }.getOrElse {
            runCatching {
                val digits = trimmed.take(14)
                java.time.LocalDateTime.parse(digits, XMLTV_COMPACT_FMT)
                    .atZone(java.time.ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
        }
    }
}
