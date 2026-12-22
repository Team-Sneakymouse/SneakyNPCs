package com.danidipp.sneakynpcs.content

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject

/** Something wrong in an NPC document: where (`rows[2].offers[4].price`) and what. */
data class Problem(val path: String, val message: String) {
    override fun toString() = if (path.isEmpty()) message else "$path: $message"
}

/** What reading a document found: [errors] make the document unreadable, [remarks] are only reported. */
internal class Findings {
    val errors = mutableListOf<Problem>()
    val remarks = mutableListOf<Problem>()
}

/**
 * One JSON object of a document at [path]. Every read names its key and answers null when the key is absent, null or
 * blank; a value of another type or out of range is an error, and answers null too. [done] remarks on the keys nothing
 * asked for, [doneExact] refuses empty ones too.
 */
internal class Fields(private val json: JsonObject, val path: String, private val findings: Findings) {
    private val known = HashSet<String>()
    private val ignored = HashSet<String>()

    fun at(key: String) = if (path.isEmpty()) key else "$path.$key"
    fun error(key: String, message: String) { findings.errors += Problem(at(key), message) }
    fun remark(key: String, message: String) { findings.remarks += Problem(at(key), message) }
    /** An error or remark about the object itself. */
    fun error(message: String) { findings.errors += Problem(path, message) }

    private fun value(key: String): JsonElement? {
        known += key
        return json.get(key)?.takeUnless { it.isJsonNull }
    }

    fun has(key: String) = value(key) != null

    fun text(key: String): String? {
        val value = value(key) ?: return null
        if (!isText(value)) return null.also { error(key, "must be text") }
        return value.asString.takeIf { it.isNotBlank() }
    }

    fun requiredText(key: String): String {
        val value = value(key)
        return text(key) ?: "".also { if (value == null || isText(value)) error(key, "is required") }
    }

    fun flag(key: String): Boolean? {
        val value = value(key) ?: return null
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isBoolean) return null.also { error(key, "must be true or false") }
        return value.asBoolean
    }

    fun number(key: String): Double? {
        val value = value(key) ?: return null
        if (!isNumber(value) || !value.asDouble.isFinite()) return null.also { error(key, "must be a number") }
        return value.asDouble
    }

    fun whole(key: String, range: LongRange = 0L..Long.MAX_VALUE): Long? {
        number(key) ?: return null
        val whole = runCatching { json.get(key).asBigDecimal.longValueExact() }.getOrNull()
            ?: return null.also { error(key, "must be a whole number") }
        if (whole !in range) {
            val limits = if (range.last >= Int.MAX_VALUE) "at least ${range.first}" else "${range.first} to ${range.last}"
            return null.also { error(key, "must be $limits, not $whole") }
        }
        return whole
    }

    fun int(key: String, range: IntRange = 0..Int.MAX_VALUE): Int? = whole(key, range.first.toLong()..range.last.toLong())?.toInt()

    /** The value of a key that must be there: [read] it, or [otherwise] with an error (the document is then unreadable). */
    fun <T : Any> required(key: String, otherwise: T, read: (String) -> T?): T {
        if (!has(key)) return otherwise.also { error(key, "is required") }
        return read(key) ?: otherwise
    }

    fun obj(key: String): Fields? {
        val value = value(key) ?: return null
        return (value as? JsonObject)?.let { Fields(it, at(key), findings) } ?: null.also { error(key, "must be an object") }
    }

    private fun list(key: String): List<JsonElement>? {
        val value = value(key) ?: return null
        return (value as? JsonArray)?.toList() ?: null.also { error(key, "must be a list") }
    }

    fun texts(key: String): List<String>? = list(key)?.mapIndexedNotNull { i, entry ->
        if (isText(entry)) entry.asString else null.also { error("$key[$i]", "must be text") }
    }

    /** A text or a list of texts. */
    fun textOrTexts(key: String): List<String> =
        if (value(key) is JsonArray) texts(key) ?: emptyList() else listOfNotNull(text(key))

    fun wholes(key: String, entries: IntRange): List<Int>? = list(key)?.mapIndexedNotNull { i, entry ->
        entry.takeIf(::isNumber)?.let { runCatching { it.asBigDecimal.intValueExact() }.getOrNull() }?.takeIf { it in entries }
            ?: null.also { error("$key[$i]", "must be a whole number from ${entries.first} to ${entries.last}") }
    }

    fun objects(key: String): List<Fields>? = list(key)?.mapIndexedNotNull { i, entry ->
        (entry as? JsonObject)?.let { Fields(it, at("$key[$i]"), findings) } ?: null.also { error("$key[$i]", "must be an object") }
    }

    /** The entries of an object that maps names to objects. */
    fun objectsByName(key: String): Map<String, Fields> {
        val map = obj(key) ?: return emptyMap()
        return map.json.keySet().toList().mapNotNull { name -> map.obj(name)?.let { name to it } }.toMap()
    }

    /** Keys that are for editors only. */
    fun ignore(vararg keys: String) {
        known += keys
        ignored += keys
    }

    fun done() = json.keySet().filterNot { it in known }.forEach { remark(it, "unknown key, ignored") }

    /**
     * [done] for objects where a key that is there but empty (null or blank text) may have been meant to restrict or cost
     * something: that is an error, not a key left out. [mayBeEmpty] are the keys where it can't.
     */
    fun doneExact(vararg mayBeEmpty: String) {
        for ((key, value) in json.entrySet()) {
            if (key !in known || key in ignored || key in mayBeEmpty) continue
            val empty = value.isJsonNull || isText(value) && value.asString.isBlank()
            if (empty && findings.errors.none { it.path == at(key) }) error(key, "is empty; give it a value or leave the key out")
        }
        done()
    }

    private fun isNumber(value: JsonElement) = value.isJsonPrimitive && value.asJsonPrimitive.isNumber
    private fun isText(value: JsonElement) = value.isJsonPrimitive && value.asJsonPrimitive.isString
}
