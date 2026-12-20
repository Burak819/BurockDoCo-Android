package com.burock.doco.engine

import org.json.JSONArray
import org.json.JSONObject

// org.json answers "null" (the word) or 0 for missing values; these answer null.

fun JSONObject.text(key: String): String? = (opt(key) as? String)?.takeIf { it.isNotBlank() }

fun JSONObject.number(key: String): Double? = (opt(key) as? Number)?.toDouble()

fun JSONObject.child(key: String): JSONObject? = opt(key) as? JSONObject

fun JSONObject.list(key: String): List<Any?> = (opt(key) as? JSONArray)?.toList().orEmpty()

fun JSONArray.toList(): List<Any?> = (0 until length()).map { index -> opt(index).takeIf { it != JSONObject.NULL } }
