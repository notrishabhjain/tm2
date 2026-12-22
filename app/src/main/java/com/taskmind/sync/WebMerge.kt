package com.taskmind.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.OffsetDateTime

/**
 * What browsers changed in one task that the phone has not read yet, field by
 * field (schema_v9.sql, v1.48): when, and the value the phone last sent.
 *
 * That last value is what makes a real merge possible. If the phone still has
 * it, the phone has not touched the field and the browser's value is taken. If
 * it does not, both sides changed the field and the later edit stands. Pure,
 * so it is tested on the JVM.
 */
class WebMerge private constructor(private val changes: Map<String, Change>) {

    private class Change(val at: Long, val was: JsonElement?)

    /** Whether to take the browser's [field], given the phone's own value and when the phone last edited the task. */
    fun take(field: String, local: String?, localUpdatedAt: Long): Boolean {
        val c = changes[field] ?: return false
        return text(c.was).orEmpty() == local.orEmpty().trim() || c.at >= localUpdatedAt
    }

    /** The same for a time: written differently by each side, so compared as an instant. */
    fun takeTime(field: String, local: Long?, localUpdatedAt: Long): Boolean {
        val c = changes[field] ?: return false
        return text(c.was)?.let(::millis) == local || c.at >= localUpdatedAt
    }

    /** The phone's tags with what the browser added and removed. Tags never conflict. */
    fun tags(local: List<String>, theirs: List<String>): List<String> {
        val c = changes["tags"] ?: return local
        val was = list(c.was)
        fun has(l: List<String>, t: String) = l.any { it.equals(t, ignoreCase = true) }
        val kept = local.filterNot { has(was, it) && !has(theirs, it) }
        return kept + theirs.filter { !has(was, it) && !has(kept, it) }
    }

    /** True when the browser added [tag], false when it removed it, null when it did neither. */
    fun tagChange(tag: String, theirs: List<String>): Boolean? {
        val c = changes["tags"] ?: return null
        val before = list(c.was).any { it.equals(tag, ignoreCase = true) }
        val after = theirs.any { it.equals(tag, ignoreCase = true) }
        return after.takeIf { it != before }
    }

    companion object {
        /**
         * The changes [row] carries, or null when it carries none - a server
         * without the column, or an edit made before it was added - and the
         * whole row has to be compared by its time instead.
         */
        fun of(row: JsonObject): WebMerge? {
            val all = row["web_changes"] as? JsonObject ?: return null
            val changes = all.mapNotNull { (field, value) ->
                val o = value as? JsonObject ?: return@mapNotNull null
                val at = text(o["at"])?.let(::millis) ?: return@mapNotNull null
                field to Change(at, o["was"])
            }.toMap()
            return if (changes.isEmpty()) null else WebMerge(changes)
        }

        private fun text(e: JsonElement?): String? =
            (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }

        private fun list(e: JsonElement?): List<String> = (e as? JsonArray).orEmpty().mapNotNull(::text)

        private fun millis(text: String): Long? = runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
    }
}
