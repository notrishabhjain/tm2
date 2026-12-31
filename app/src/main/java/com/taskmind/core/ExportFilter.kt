package com.taskmind.core

import java.time.Instant
import java.time.LocalDate

/** Which tasks an export holds. Days are India days, and both ends count. */
data class ExportFilter(
    val field: Field = Field.ADDED,
    val from: LocalDate? = null,
    val to: LocalDate? = null,
) {
    enum class Field(val label: String) { ADDED("Added"), DUE("Due"), COMPLETED("Completed") }

    val everything: Boolean get() = from == null && to == null

    fun includes(createdAt: Long, dueAt: Long?, completedAt: Long?): Boolean {
        if (everything) return true
        val at = when (field) {
            Field.ADDED -> createdAt
            Field.DUE -> dueAt
            Field.COMPLETED -> completedAt
        } ?: return false
        val day = Instant.ofEpochMilli(at).atZone(DateResolver.IST).toLocalDate()
        return (from == null || day >= from) && (to == null || day <= to)
    }

    companion object {
        /** The last [days] days, today included. */
        fun lastDays(days: Int, today: LocalDate, field: Field = Field.ADDED) =
            ExportFilter(field, today.minusDays(days - 1L), today)
    }
}
