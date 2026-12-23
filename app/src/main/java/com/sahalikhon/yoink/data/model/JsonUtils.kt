package com.sahalikhon.yoink.data.model

import org.json.JSONArray
import org.json.JSONObject

/** Null-safe org.json helpers shared by the model parsers. */
internal fun JSONObject.stringOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val v = optString(key, "").trim()
    return if (v.isEmpty() || v.equals("null", ignoreCase = true)) null else v
}

internal fun JSONObject.longOrNull(key: String): Long? {
    if (!has(key) || isNull(key)) return null
    val d = optDouble(key, Double.NaN)
    return if (d.isNaN() || d.isInfinite()) null else d.toLong()
}

internal fun JSONObject.intOrNull(key: String): Int? = longOrNull(key)?.toInt()

internal fun JSONObject.boolOr(key: String, default: Boolean): Boolean =
    if (has(key) && !isNull(key)) optBoolean(key, default) else default

internal inline fun <T : Any> JSONArray?.mapObjects(transform: (JSONObject) -> T?): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) {
        val o = optJSONObject(i) ?: continue
        val v = transform(o)
        if (v != null) out.add(v)
    }
    return out
}

internal fun JSONObject.doubleOrNull(key: String): Double? =
    if (!has(key) || isNull(key)) null else optDouble(key).takeUnless { it.isNaN() }
