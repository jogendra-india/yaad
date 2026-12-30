package com.example.remind.data

import java.time.OffsetDateTime

/** Rules for when a synced note may delete itself. When in doubt the answer is null: never. */
object Expiry {

    /** The server's `expires_at` as epoch millis; null when it is missing or not a date. */
    fun parse(raw: String?): Long? =
        raw?.let { runCatching { OffsetDateTime.parse(it.trim()).toInstant().toEpochMilli() }.getOrNull() }

    /**
     * Expiry of a note already on the phone after a sync replaces its content. An ordinary note
     * ([current] null) stays ordinary whatever the server sends; a temporary one follows it.
     */
    fun afterUpdate(current: Long?, incoming: Long?): Long? = if (current == null) null else incoming
}
